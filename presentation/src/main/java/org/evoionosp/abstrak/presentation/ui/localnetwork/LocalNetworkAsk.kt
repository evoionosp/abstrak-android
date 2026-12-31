package org.evoionosp.abstrak.presentation.ui.localnetwork

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess

/** Asks Android for local network access for a view model, one dialog at a time, and keeps what Android answers. */
class LocalNetworkAsk(
    private val access: LocalNetworkAccess,
    private val scope: CoroutineScope,
) {
    private val _dialogs = Channel<Unit>(Channel.BUFFERED)

    /** Each ask for Android's dialog, for the screen to show. */
    val dialogs: Flow<Unit> = _dialogs.receiveAsFlow()
    private val _settingsRequests = Channel<Unit>(Channel.CONFLATED)

    /** Each time the screen is to open the app's settings, as Android won't show its dialog. */
    val settingsRequests: Flow<Unit> = _settingsRequests.receiveAsFlow()
    private var pendingAnswer: CompletableDeferred<LocalNetworkAnswer>? = null

    /** Shows Android's dialog, unless it's up already, and waits for its answer. */
    suspend fun ask(): LocalNetworkAnswer {
        pendingAnswer?.let { return it.await() }
        val answer = CompletableDeferred<LocalNetworkAnswer>().also { pendingAnswer = it }
        _dialogs.send(Unit)
        return answer.await()
    }

    /** Android answered its dialog: a no is kept whether or not anything still waits for it. */
    fun onAnswer(answer: LocalNetworkAnswer) {
        access.recheck()
        val pending = pendingAnswer
        pendingAnswer = null
        scope.launch {
            if (!answer.granted) access.setAndroidWontAsk(!answer.willAskAgain)
            pending?.complete(answer)
        }
    }

    fun openSettings() {
        _settingsRequests.trySend(Unit)
    }

    /**
     * The app is on screen again: the user may have changed access in its settings, and a "won't ask" kept from before
     * is forgotten once [androidWouldAsk] again.
     */
    fun onResumed(androidWouldAsk: Boolean) {
        access.recheck()
        if (androidWouldAsk) scope.launch { access.forgetStaleWontAsk() }
    }
}
