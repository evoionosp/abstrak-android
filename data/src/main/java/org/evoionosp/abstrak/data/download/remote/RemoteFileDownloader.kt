package org.evoionosp.abstrak.data.download.remote
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.network.AUTHORIZATION_HEADER
import org.evoionosp.abstrak.data.network.LocalNetworkAccessException
import org.evoionosp.abstrak.data.network.bearer
import timber.log.Timber

sealed interface DownloadOutcome {
    data class Success(
        val bytesWritten: Long,
        val totalBytes: Long?,
        val resumed: Boolean,
    ) : DownloadOutcome

    data class Failed(
        val error: DownloadError,
    ) : DownloadOutcome
}

sealed interface DownloadError {
    data object Auth : DownloadError

    data object Forbidden : DownloadError

    data class Http(
        val code: Int,
    ) : DownloadError

    data object LocalNetworkBlocked : DownloadError

    data object Network : DownloadError

    /** The file couldn't be written: the storage is full or failing. */
    data object Storage : DownloadError
}

data class ResumeValidators(
    val etag: String?,
    val lastModified: String?,
)

class RemoteFileDownloader
    @Inject
    constructor(
        @Named("downloadHttpClient") private val httpClient: Call.Factory,
        @Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) {
        /** Continues what [destFile] has of the file, or starts over when the server's file isn't the same any more. */
        suspend fun download(
            url: String,
            destFile: File,
            accessToken: String,
            resumeValidators: ResumeValidators? = null,
            onProgress: suspend (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
            onHeaders: suspend (etag: String?, lastModified: String?) -> Unit = { _, _ -> },
        ): DownloadOutcome =
            withContext(ioDispatcher) {
                destFile.parentFile?.mkdirs()
                val target = Target(url, destFile, accessToken, onProgress, onHeaders)
                val partialLength = destFile.takeIf { it.exists() }?.length() ?: 0L
                fetch(target, Partial(partialLength, resumeValidators))
                    ?: fetch(target, Partial(length = 0L, validators = null))
                    ?: DownloadOutcome.Failed(DownloadError.Network)
            }

        private class Target(
            val url: String,
            val file: File,
            val accessToken: String,
            val onProgress: suspend (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
            val onHeaders: suspend (etag: String?, lastModified: String?) -> Unit,
        )

        /** What's on the device of the file already, with what the server called that version. */
        private class Partial(
            val length: Long,
            val validators: ResumeValidators?,
        )

        /** One request for what's missing after [partial]; null when that can't be continued. */
        private suspend fun fetch(
            target: Target,
            partial: Partial,
        ): DownloadOutcome? {
            val request =
                try {
                    buildRequest(target, partial)
                } catch (exception: IllegalArgumentException) {
                    currentCoroutineContext().ensureActive()
                    Timber.e("A download's request can't be built (%s)", exception.causeClasses())
                    return DownloadOutcome.Failed(DownloadError.Network)
                }
            val call = httpClient.newCall(request)
            val response =
                try {
                    executeCancellable(call)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: LocalNetworkAccessException) {
                    currentCoroutineContext().ensureActive()
                    return DownloadOutcome.Failed(DownloadError.LocalNetworkBlocked)
                } catch (exception: IOException) {
                    currentCoroutineContext().ensureActive()
                    Timber.d("A download failed to connect (%s)", exception.causeClasses())
                    return DownloadOutcome.Failed(DownloadError.Network)
                }
            return response.use {
                try {
                    cancellingWithCaller(call) { receive(target, partial, response) }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: StorageWriteException) {
                    currentCoroutineContext().ensureActive()
                    Timber.w("A download couldn't be written to storage (%s)", exception.causeClasses())
                    DownloadOutcome.Failed(DownloadError.Storage)
                } catch (exception: IOException) {
                    currentCoroutineContext().ensureActive()
                    Timber.d("A download was cut off (%s)", exception.causeClasses())
                    DownloadOutcome.Failed(DownloadError.Network)
                }
            }
        }

        /** Runs [block], whose reads of [call]'s body block, so that a cancelled caller ends them. */
        private suspend fun <T> cancellingWithCaller(
            call: Call,
            block: suspend () -> T,
        ): T =
            coroutineScope {
                val watchdog =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            runCatching { call.cancel() }
                        }
                    }
                try {
                    block()
                } finally {
                    watchdog.cancel()
                }
            }

        private suspend fun receive(
            target: Target,
            partial: Partial,
            response: Response,
        ): DownloadOutcome? {
            if (response.code == RANGE_NOT_SATISFIABLE && partial.length > 0) {
                val isComplete =
                    response.rangeCompleteSize() == partial.length && matchesIfRange(partial.validators, response)
                if (!isComplete) return null
                target.onProgress(partial.length, partial.length)
                return DownloadOutcome.Success(partial.length, partial.length, resumed = true)
            }
            if (!response.isSuccessful) return DownloadOutcome.Failed(response.toError())
            val isRange = response.code == PARTIAL_CONTENT
            if (isRange && response.rangeStart() != partial.length) return null
            val resuming = isRange && partial.length > 0
            // A server ignoring If-Range would splice two versions of a changed file: start over instead.
            if (resuming && contradicts(partial.validators, response)) return null
            if (!resuming && !discardPartial(target.file)) return DownloadOutcome.Failed(DownloadError.Storage)
            if (resuming) {
                target.onHeaders(partial.validators?.etag, partial.validators?.lastModified)
            } else {
                target.onHeaders(response.header(ETAG_HEADER), response.header(LAST_MODIFIED_HEADER))
            }
            val startOffset = if (resuming) partial.length else 0L
            val total = response.totalBytes(startOffset)
            val written = copyBody(target, response, startOffset, total)
            if (target.file.length() != written) {
                target.file.delete()
                return DownloadOutcome.Failed(DownloadError.Network)
            }
            if (total != null && written != total) return DownloadOutcome.Failed(DownloadError.Network)
            return DownloadOutcome.Success(written, total, resumed = resuming)
        }

        /** Writes the body to the file after its first [startOffset] bytes, and returns how long that makes it. */
        private suspend fun copyBody(
            target: Target,
            response: Response,
            startOffset: Long,
            total: Long?,
        ): Long {
            var written = startOffset
            var lastEmitMillis = 0L
            toStorage { FileOutputStream(target.file, startOffset > 0).buffered() }.use { sink ->
                response.body.byteStream().use { source ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        toStorage { sink.write(buffer, 0, read) }
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMillis >= PROGRESS_THROTTLE_MILLIS) {
                            lastEmitMillis = now
                            target.onProgress(written, total)
                        }
                    }
                }
                toStorage { sink.flush() }
            }
            target.onProgress(written, total)
            return written
        }

        private fun discardPartial(file: File): Boolean {
            if (file.delete() || !file.exists()) return true
            Timber.w("A download's incompatible partial file couldn't be removed")
            return false
        }

        private fun buildRequest(
            target: Target,
            partial: Partial,
        ): Request =
            Request
                .Builder()
                .url(target.url)
                .header(AUTHORIZATION_HEADER, bearer(target.accessToken))
                .header(ACCEPT_ENCODING_HEADER, IDENTITY_ENCODING)
                .apply {
                    if (partial.length > 0) {
                        header(RANGE_HEADER, "bytes=${partial.length}-")
                        ifRangeValue(partial.validators)?.let { header(IF_RANGE_HEADER, it) }
                    }
                }.get()
                .build()

        private fun contradicts(
            stored: ResumeValidators?,
            response: Response,
        ): Boolean {
            val storedEtag = stored?.etag?.takeIf { it.isNotBlank() }
            val etag = response.header(ETAG_HEADER)?.takeIf { it.isNotBlank() }
            if (storedEtag != null && etag != null) return storedEtag != etag
            val storedModified = stored?.lastModified?.takeIf { it.isNotBlank() }
            val modified = response.header(LAST_MODIFIED_HEADER)?.takeIf { it.isNotBlank() }
            return storedModified != null && modified != null && storedModified != modified
        }

        private fun matchesIfRange(
            stored: ResumeValidators?,
            response: Response,
        ): Boolean {
            val validator = ifRangeValue(stored) ?: return false
            val header =
                if (stored?.etag?.takeUnless { it.startsWith(WEAK_ETAG_PREFIX) } == validator) {
                    ETAG_HEADER
                } else {
                    LAST_MODIFIED_HEADER
                }
            return response.header(header) == validator && !contradicts(stored, response)
        }

        private fun ifRangeValue(validators: ResumeValidators?): String? {
            val etag = validators?.etag?.takeIf { it.isNotBlank() }
            if (etag != null && !etag.startsWith(WEAK_ETAG_PREFIX)) return etag
            return validators?.lastModified?.takeIf { it.isNotBlank() }
        }

        private suspend fun executeCancellable(call: Call): Response =
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                try {
                    continuation.resume(call.execute()) { _, response, _ -> response.close() }
                } catch (exception: Exception) {
                    if (!continuation.isCompleted) continuation.resumeWith(Result.failure(exception))
                }
            }

        /** Runs a write to the download's file, so a full or failing disk isn't taken for the network. */
        private inline fun <T> toStorage(write: () -> T): T =
            try {
                write()
            } catch (exception: IOException) {
                throw StorageWriteException(exception)
            }

        private fun Response.toError(): DownloadError =
            when (code) {
                401 -> DownloadError.Auth
                403 -> DownloadError.Forbidden
                else -> DownloadError.Http(code)
            }

        private fun Response.totalBytes(startOffset: Long): Long? {
            if (code == PARTIAL_CONTENT) {
                header(CONTENT_RANGE_HEADER)
                    ?.substringAfterLast('/')
                    ?.toLongOrNull()
                    ?.takeIf { it > 0 }
                    ?.let { return it }
                return null
            }
            val length = body.contentLength().takeIf { it >= 0 } ?: return null
            return length + startOffset
        }

        private fun Response.rangeCompleteSize(): Long? =
            header(CONTENT_RANGE_HEADER)
                ?.substringAfterLast('/')
                ?.toLongOrNull()
                ?.takeIf { it >= 0 }

        private fun Response.rangeStart(): Long? =
            header(CONTENT_RANGE_HEADER)
                ?.substringAfter("$CONTENT_RANGE_UNIT ", "")
                ?.substringBefore('-')
                ?.toLongOrNull()
                ?.takeIf { it >= 0 }

        private companion object {
            const val RANGE_HEADER = "Range"
            const val IF_RANGE_HEADER = "If-Range"
            const val ETAG_HEADER = "ETag"
            const val LAST_MODIFIED_HEADER = "Last-Modified"
            const val CONTENT_RANGE_HEADER = "Content-Range"
            const val CONTENT_RANGE_UNIT = "bytes"
            const val ACCEPT_ENCODING_HEADER = "Accept-Encoding"
            const val IDENTITY_ENCODING = "identity"
            const val WEAK_ETAG_PREFIX = "W/"
            const val PARTIAL_CONTENT = 206
            const val RANGE_NOT_SATISFIABLE = 416
            const val BUFFER_SIZE = 8_192
            const val PROGRESS_THROTTLE_MILLIS = 500L
        }
    }

private class StorageWriteException(
    cause: IOException,
) : IOException(cause)
