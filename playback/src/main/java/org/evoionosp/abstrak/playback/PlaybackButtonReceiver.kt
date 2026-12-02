package org.evoionosp.abstrak.playback
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import timber.log.Timber

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PlaybackButtonEntryPoint {
    fun restoreLastBook(): RestoreLastBookUseCase
}

/**
 * Media3's media button receiver, which a headset's or car's play reaches while the app isn't running: it starts the
 * playback service, which resumes the last book. It starts it only when there's a last book to resume, since a service
 * started this way that doesn't play at once is stopped by Android, and the app with it.
 */
@OptIn(UnstableApi::class)
class PlaybackButtonReceiver internal constructor(
    private val lastBook: (Context) -> RestoreLastBookUseCase,
) : MediaButtonReceiver() {
    constructor() : this({ context ->
        EntryPointAccessors
            .fromApplication(
                context.applicationContext,
                PlaybackButtonEntryPoint::class.java,
            ).restoreLastBook()
    })

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        // Media3 acts on a play key's first press only, and so does this
        if (intent?.isFirstPlayPress() != true) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                handle(context, intent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "A media button's play couldn't be handled")
            } finally {
                pending.finish()
            }
        }
    }

    internal suspend fun handle(
        context: Context,
        intent: Intent,
    ) {
        if (lastBook(context)()?.canStartAtOnce == true) {
            handleIntentAndMaybeStartTheService(context, intent)
        } else {
            Timber.i("No last book to resume for a media button: the playback service stays stopped")
        }
    }

    private fun Intent.isFirstPlayPress(): Boolean {
        if (action != Intent.ACTION_MEDIA_BUTTON) return false
        val key = IntentCompat.getParcelableExtra(this, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
        return key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0 && key.keyCode in PLAY_KEYS
    }

    private companion object {
        val PLAY_KEYS =
            setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)
    }
}
