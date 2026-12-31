package org.evoionosp.abstrak.presentation.ui.localnetwork
import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import timber.log.Timber

/**
 * How Android answered its local network dialog. [wouldAskBefore] and [willAskAgain] are whether it would show the
 * dialog again, before the ask and after: once it won't, it turns an ask down itself, without a word, and only the app's
 * settings can grant access. [answeredWithoutDialog]: it just did, as the app didn't know it wouldn't ask.
 */
data class LocalNetworkAnswer(
    val granted: Boolean,
    val wouldAskBefore: Boolean,
    val willAskAgain: Boolean,
    val answeredWithoutDialog: Boolean = false,
) {
    companion object {
        /** Android turns an ask down on its own well within this; a person dismissing its dialog takes longer. */
        private const val ANSWERED_ON_ITS_OWN_MILLIS = 500L

        /**
         * Reads Android's answer from whether it would ask again before the ask and after ([willAskNow]), and how soon
         * it came. A no that leaves it as unwilling as before ([isSilentNo]) is either its own, once it won't ask, or a
         * dialog dismissed with Back, after which it asks again. One that came at once is the former; a slower one is
         * taken for it only the second time in a row ([silentNoBefore]).
         */
        internal fun read(
            granted: Boolean,
            wouldAskBefore: Boolean,
            willAskNow: Boolean,
            silentNoBefore: Boolean,
            answeredWithinMillis: Long,
        ): LocalNetworkAnswer {
            val silentNo = isSilentNo(granted, wouldAskBefore, willAskNow)
            val withoutDialog = silentNo && answeredWithinMillis < ANSWERED_ON_ITS_OWN_MILLIS
            return LocalNetworkAnswer(
                granted = granted,
                wouldAskBefore = wouldAskBefore,
                willAskAgain = willAskNow || (silentNo && !withoutDialog && !silentNoBefore),
                answeredWithoutDialog = withoutDialog,
            )
        }

        internal fun isSilentNo(
            granted: Boolean,
            wouldAskBefore: Boolean,
            willAskNow: Boolean,
        ) = !granted && !wouldAskBefore && !willAskNow
    }
}

/**
 * Asks Android for local network access with its dialog, and hands [onAnswer] what it said. Before Android 17, which
 * has no such permission, every app has access: the answer is a yes at once.
 */
@Composable
fun rememberLocalNetworkAccessRequest(onAnswer: (LocalNetworkAnswer) -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val currentOnAnswer by rememberUpdatedState(onAnswer)
    // kept through a configuration change, as the answer comes back to the activity that follows
    var wouldAskBefore by rememberSaveable { mutableStateOf(false) }
    var silentNoBefore by rememberSaveable { mutableStateOf(false) }
    var askedAtMillis by rememberSaveable { mutableLongStateOf(0L) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val willAskNow = activity?.willAskForLocalNetworkAccess() == true
            val answeredWithinMillis = SystemClock.elapsedRealtime() - askedAtMillis
            Timber.d("Android answered the local network ask in %d ms", answeredWithinMillis)
            val answer =
                LocalNetworkAnswer.read(
                    granted,
                    wouldAskBefore,
                    willAskNow,
                    silentNoBefore,
                    answeredWithinMillis,
                )
            silentNoBefore = LocalNetworkAnswer.isSilentNo(granted, wouldAskBefore, willAskNow)
            currentOnAnswer(answer)
        }
    return remember(launcher, activity) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                wouldAskBefore = activity?.willAskForLocalNetworkAccess() == true
                askedAtMillis = SystemClock.elapsedRealtime()
                launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            } else {
                currentOnAnswer(LocalNetworkAnswer(granted = true, wouldAskBefore = false, willAskAgain = false))
            }
        }
    }
}

/**
 * Reads whether Android would show its local network dialog now. Read as the app comes on screen, it tells a "won't
 * ask" answer kept from before that no longer holds, as after access was granted and taken back in the app's settings
 * while the app was away: Android stops the app on a revoke, so the grant was never seen.
 */
@Composable
fun rememberAndroidWouldAsk(): () -> Boolean {
    val activity = LocalActivity.current
    return remember(activity) { { activity?.willAskForLocalNetworkAccess() == true } }
}

/** Forgets Android's "won't ask", kept from before, now that it would ask again ([rememberAndroidWouldAsk]). */
internal suspend fun LocalNetworkAccess.forgetStaleWontAsk() {
    if (!androidWontAsk.first()) return
    Timber.i("Android would ask for local network access again: its earlier answer is forgotten")
    setAndroidWontAsk(false)
}

private fun Activity.willAskForLocalNetworkAccess(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
        shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)

/** Opens the app's page in the system settings, where its permissions are. */
fun Context.openAppSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Timber.w(e, "No app opens the app's settings page")
    }
}
