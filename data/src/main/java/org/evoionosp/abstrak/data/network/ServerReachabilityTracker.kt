package org.evoionosp.abstrak.data.network
import android.os.SystemClock
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Response
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.ServerReachability
import timber.log.Timber

/**
 * Follows every request of both clients ([eventListenerFactory]): one that times out or can't connect makes the server
 * unreachable for [UNREACHABLE_FOR_MILLIS], and any answer from it, or the network coming back (offline mode turned off
 * included), makes it reachable again. A request cancelled by its caller, offline mode's, one turned away for the want
 * of local network access and a failed secure connection say nothing of whether the server answers. A cover's
 * headers restore reachability, but only a completed cover response can confirm that recovery in [answers].
 */
@Singleton
class ServerReachabilityTracker internal constructor(
    connectivityObserver: ConnectivityObserver,
    ioDispatcher: CoroutineDispatcher,
    private val elapsedMillis: () -> Long,
) : ServerReachability {
    @Inject
    constructor(
        connectivityObserver: ConnectivityObserver,
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ) : this(connectivityObserver, ioDispatcher, SystemClock::elapsedRealtime)

    /** The outage and the cover retry keep separate deadlines once cover headers restore reachability. */
    private data class Reachability(
        val unreachableUntil: Long = 0L,
        val coverRetryAt: Long = unreachableUntil,
    )

    private val reachable = Reachability()
    private val reachability = AtomicReference(reachable)

    private val _backInReach = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val backInReach: Flow<Unit> = _backInReach.asSharedFlow()
    private val _answers =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val answers: Flow<Unit> = _answers.asSharedFlow()
    private val _outOfReachLapsed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val outOfReachLapsed: Flow<Unit> = _outOfReachLapsed.asSharedFlow()

    /** Each time the server went out of reach, or its minute out of reach was extended: the minute is waited out. */
    private val outOfReach = Channel<Unit>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private open inner class ReachabilityListener : EventListener() {
        override fun responseHeadersEnd(
            call: Call,
            response: Response,
        ) {
            reached()
            _answers.tryEmit(Unit)
        }

        override fun callFailed(
            call: Call,
            ioe: IOException,
        ) {
            if (ioe.meansUnreachable(call.isCanceled())) unreachable()
        }
    }

    private inner class CoverReachabilityListener : ReachabilityListener() {
        private var successful = false
        private var contentLength = -1L
        private var bodyRead = false

        override fun responseHeadersEnd(
            call: Call,
            response: Response,
        ) {
            successful = response.isSuccessful
            contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            bodyRead = false
            reached(awaitCover = true)
        }

        override fun responseBodyEnd(
            call: Call,
            byteCount: Long,
        ) {
            bodyRead = byteCount > 0 && (contentLength < 0 || contentLength == byteCount)
        }

        override fun callEnd(call: Call) {
            if (successful && bodyRead && !call.isCanceled() && reached()) _answers.tryEmit(Unit)
        }
    }

    private val listener = ReachabilityListener()

    /** For the API and auth clients: what their requests come to tells whether the server answers. */
    val eventListenerFactory: EventListener.Factory = EventListener.Factory { listener }

    // Headers end the wait for the server, but a cover needs its body before another cover can rely on that answer.
    val coverEventListenerFactory: EventListener.Factory = EventListener.Factory { CoverReachabilityListener() }

    init {
        scope.launch {
            connectivityObserver
                .observe()
                .distinctUntilChanged()
                .filter { it }
                .collect { reached() }
        }
        scope.launch { for (started in outOfReach) awaitLapse() }
    }

    /** Waits for the outage's cover retry deadline, even if cover headers have already restored reachability. */
    private suspend fun awaitLapse() {
        while (true) {
            val current = reachability.get()
            val until = current.coverRetryAt
            if (until == 0L) return
            val left = until - elapsedMillis()
            if (left > 0) {
                delay(left)
            } else if (reachability.compareAndSet(current, reachable)) {
                if (current.unreachableUntil != 0L) Timber.i("The server's minute out of reach is up")
                _outOfReachLapsed.tryEmit(Unit)
                return
            }
        }
    }

    override fun isUnreachable(): Boolean = elapsedMillis() < reachability.get().unreachableUntil

    /** Returns whether this answer ended an outage or confirmed the one that cover headers had ended. */
    private fun reached(awaitCover: Boolean = false): Boolean {
        val now = elapsedMillis()
        val previous =
            reachability.getAndUpdate {
                when {
                    !awaitCover -> reachable
                    it.unreachableUntil == 0L -> it
                    else -> it.copy(unreachableUntil = 0L)
                }
            }
        val wasUnreachable = previous.unreachableUntil > now
        if (wasUnreachable) {
            Timber.i("The server answers again")
            _backInReach.tryEmit(Unit)
        }
        return previous.coverRetryAt != 0L
    }

    private fun unreachable() {
        val now = elapsedMillis()
        val previous = reachability.getAndSet(Reachability(unreachableUntil = now + UNREACHABLE_FOR_MILLIS))
        if (previous.unreachableUntil <= now) Timber.i("The server is out of reach")
        outOfReach.trySend(Unit)
    }

    companion object {
        /**
         * Long enough that the waits right after a timeout (the next Play, the next book opened) skip the server, short
         * enough that a server back up with no request to see it is waited for again within a minute.
         */
        const val UNREACHABLE_FOR_MILLIS = 60_000L
    }
}

/**
 * A timeout (the socket's, or the call's limit) or a connection that couldn't be made. A call's own limit ends it
 * cancelled, but as an [InterruptedIOException]; a call its caller cancelled ends with another exception.
 */
internal fun IOException.meansUnreachable(isCanceled: Boolean): Boolean =
    when {
        this is InterruptedIOException -> {
            true
        }

        isCanceled -> {
            false
        }

        else -> {
            this is ConnectException || this is NoRouteToHostException || this is UnknownHostException ||
                this is PortUnreachableException
        }
    }
