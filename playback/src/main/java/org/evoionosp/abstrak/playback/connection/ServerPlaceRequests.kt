package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import timber.log.Timber

/** Asks the server where a book is, for a book that starts, or plays on after a long pause, and waits only so long. */
internal class ServerPlaceRequests(
    private val scope: CoroutineScope,
    private val connectivityObserver: ConnectivityObserver,
    private val getValidSession: GetValidSessionUseCase,
    private val resolveResumePosition: ResolveResumePositionUseCase,
) {
    /** How long Play waits for an answer now: not at all while the server is out of reach. */
    fun waitMillis(): Long = resolveResumePosition.serverWaitMillis()

    /** The server's place of [audiobookId], asked for in the background; null offline, where there's no asking. */
    fun ask(audiobookId: String): Deferred<PlaybackProgress?>? {
        if (!connectivityObserver.isConnected()) return null
        return scope.async {
            try {
                val session = getValidSession() ?: return@async null
                resolveResumePosition.fromServer(session.baseUrl, session.accessToken, audiobookId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Asking the server where book %s is failed", audiobookId)
                null
            }
        }
    }

    /** The server's answer, none included, as it came in time. */
    class InTime(
        val place: PlaybackProgress?,
    )

    /** What [answer] says when it comes within [waitMillis]; null when it doesn't. */
    suspend fun inTime(answer: Deferred<PlaybackProgress?>): InTime? =
        withTimeoutOrNull(waitMillis()) { InTime(answer.await()) }

    /** Where a book resumes from: [place], and the server's answer still on its way when it came too late. */
    class ResumePlace(
        val place: PlaybackProgress,
        val later: Deferred<PlaybackProgress?>?,
    )

    /**
     * Where [audiobook] resumes: the device's place, [devicePlace] or its own record, or the server's newer one when it
     * answers in time. Offline, or with the server out of reach, the device's at once.
     */
    suspend fun resumePlace(
        audiobook: Audiobook,
        devicePlace: PlaybackProgress?,
    ): ResumePlace {
        val answer = ask(audiobook.id)
        try {
            val onDevice = devicePlace ?: resolveResumePosition.onDevice(audiobook)
            answer ?: return ResumePlace(onDevice, later = null)
            val inTime = inTime(answer) ?: return ResumePlace(onDevice, later = answer)
            return ResumePlace(ProgressMerge.newest(onDevice, inTime.place) ?: onDevice, later = null)
        } catch (e: CancellationException) {
            answer?.cancel()
            throw e
        }
    }
}
