package org.evoionosp.abstrak.presentation.ui.nowplaying
import android.content.Context
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.ui.cover.prepareCoverColorsOnDevice
import org.evoionosp.abstrak.presentation.ui.image.CoverArt

/** The mini player's cover, which a first frame finds decoded at this size. */
internal val MINI_PLAYER_COVER_SIZE = 56.dp

/**
 * Whether the mini player can draw the book in the player in full, from the device alone: Now Playing's state read
 * (its view model says so), the cover decoded, and the cover's colors when the player takes them from it. The splash
 * waits for it, so the mini player's first frame is final.
 */
@Singleton
class NowPlayingReadiness
    @Inject
    constructor(
        private val playbackConnection: PlaybackConnection,
        private val appSettingsStore: AppSettingsStore,
        @ApplicationContext private val context: Context,
        @param:Named("default") private val defaultDispatcher: CoroutineDispatcher,
    ) {
        private val loadedFor = MutableStateFlow<String?>(null)

        /** From Now Playing's view model: its state is read in full for [audiobookId], or for no book (null). */
        fun onStateLoaded(audiobookId: String?) {
            loadedFor.value = audiobookId
        }

        /** Returns once the book in the player can draw in full, at once when there's none. */
        suspend fun awaitFirstFrame() {
            val (audiobook, _) =
                combine(playbackConnection.playbackState, loadedFor) { playback, loaded ->
                    playback.audiobook to loaded
                }.first { (book, loaded) -> book == null || book.id == loaded }
            if (audiobook == null) return
            val settings = appSettingsStore.settings.first()
            val cover = CoverArt(url = audiobook.coverUrl, title = audiobook.title, author = audiobook.author)
            coroutineScope {
                launch { decodeCoverOnDevice(cover.url) }
                if (settings.useCoverTheme) {
                    launch { prepareCoverColorsOnDevice(context, cover, settings, defaultDispatcher) }
                }
            }
        }

        /** Puts the device's copy of the cover in the memory cache as the mini player asks for it, so it draws at once. */
        private suspend fun decodeCoverOnDevice(url: String) {
            if (url.isBlank()) return
            val sizePx = (MINI_PLAYER_COVER_SIZE.value * context.resources.displayMetrics.density).roundToInt()
            Coil.imageLoader(context).execute(
                ImageRequest
                    .Builder(context)
                    .data(url)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .size(sizePx)
                    // as its cropping image asks for it
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
                    .build(),
            )
        }
    }
