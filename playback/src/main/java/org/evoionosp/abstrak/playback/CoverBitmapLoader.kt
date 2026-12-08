package org.evoionosp.abstrak.playback
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.SessionStore

/** What the session's artwork (the notification's, the lock screen's, a car's) is loaded from. */
class SessionArtwork
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val httpClients: ManagedOkHttpClients,
        private val coverArtCache: CoverArtCache,
        private val connectivityObserver: ConnectivityObserver,
        private val serverReachability: ServerReachability,
    ) {
        @OptIn(UnstableApi::class)
        fun bitmapLoader(
            context: Context,
            scope: CoroutineScope,
        ): BitmapLoader {
            val covers = sessionStore.authorized(OkHttpDataSource.Factory(httpClients.coverCallFactory))
            return CoverBitmapLoader(
                scope = scope,
                onDevice = coverArtCache::cachedCover,
                mayAskServer = { connectivityObserver.isConnected() && !serverReachability.isUnreachable() },
                fromServer =
                    DataSourceBitmapLoader
                        .Builder(context)
                        .setDataSourceFactory(DefaultDataSource.Factory(context, covers))
                        .build(),
            )
        }
    }

/**
 * A cover from the device's copy (Coil's disk cache, which the app filled as it showed the cover), and from the server
 * only when the device has none and the server can be asked: online, and in reach. The last cover loaded is kept, as
 * Media3's `CacheBitmapLoader` keeps it, but not one that failed, so it's tried again once the server can be asked.
 * Its calls come on the session's thread.
 */
@OptIn(UnstableApi::class)
internal class CoverBitmapLoader(
    private val scope: CoroutineScope,
    private val onDevice: suspend (coverUrl: String) -> ByteArray?,
    private val mayAskServer: () -> Boolean,
    private val fromServer: BitmapLoader,
) : BitmapLoader {
    private var last: Pair<Uri, ListenableFuture<Bitmap>>? = null

    override fun supportsMimeType(mimeType: String): Boolean = fromServer.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = fromServer.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        last?.let { (lastUri, bitmap) -> if (lastUri == uri && !bitmap.hasFailed()) return bitmap }
        return load(uri).also { last = uri to it }
    }

    private fun load(uri: Uri): ListenableFuture<Bitmap> {
        if (uri.scheme !in SERVED) return fromServer.loadBitmap(uri)
        val bitmap = SettableFuture.create<Bitmap>()
        scope.launch {
            try {
                val cover = onDevice(uri.toString())
                when {
                    cover != null -> bitmap.setFuture(fromServer.decodeBitmap(cover))
                    mayAskServer() -> bitmap.setFuture(fromServer.loadBitmap(uri))
                    else -> bitmap.setException(CoverNotOnDeviceException())
                }
            } catch (e: CancellationException) {
                bitmap.cancel(false)
                throw e
            } catch (e: Exception) {
                bitmap.setException(e)
            }
        }
        return bitmap
    }

    private fun ListenableFuture<*>.hasFailed(): Boolean = isDone && runCatching { Futures.getDone(this) }.isFailure

    private companion object {
        val SERVED = setOf("http", "https")
    }
}

/** The device has no copy of a cover, and the server can't be asked for it now: offline, or out of reach. */
internal class CoverNotOnDeviceException :
    IOException("No copy of the cover on the device, and the server can't be asked now")
