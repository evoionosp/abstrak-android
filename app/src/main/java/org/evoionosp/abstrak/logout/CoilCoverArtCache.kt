package org.evoionosp.abstrak.logout
import android.content.Context
import coil.imageLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.session.CoverArtCache
import timber.log.Timber

@Singleton
class CoilCoverArtCache
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : CoverArtCache {
        override suspend fun clear() {
            withContext(ioDispatcher) {
                val imageLoader = context.imageLoader
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            }
        }

        /** From Coil's disk cache, where a cover the app showed is kept under its address. */
        override suspend fun cachedCover(coverUrl: String): ByteArray? {
            if (coverUrl.isBlank()) return null
            return withContext(ioDispatcher) {
                try {
                    val diskCache = context.imageLoader.diskCache ?: return@withContext null
                    diskCache.openSnapshot(coverUrl)?.use { snapshot ->
                        diskCache.fileSystem.read(snapshot.data) { readByteArray() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Reading a cover from the image cache failed")
                    null
                }
            }
        }
    }
