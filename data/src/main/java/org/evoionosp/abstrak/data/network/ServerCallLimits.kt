package org.evoionosp.abstrak.data.network
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import okhttp3.OkHttpClient
import okhttp3.Request
import org.evoionosp.abstrak.domain.server.AskedByUser
import retrofit2.Invocation

/**
 * How long a request to the server may take before it's let go, by what it asks for. Downloads aren't requests to the
 * API: they keep the clients' own connect and read limits, with no limit on the whole call, as a long download isn't a
 * stuck one. Covers and streaming have clients of their own ([ManagedOkHttpClients]), with their own limits.
 */
class ServerCallLimits(
    /** A small answer: a book's progress or details, `/me`, the library list, a save, a sign-in or a token refresh. */
    val small: CallLimit,
    /** A whole library's books, the one request marked [LibrarySyncCall]. */
    val librarySync: CallLimit,
    /** Any request the user waits on (`AskedByUser`) while the server is out of reach: one short try. */
    val askedWhileUnreachable: CallLimit,
    /** A cover: a few dozen kilobytes, so a cover that hasn't come in 15 s isn't coming. */
    val cover: CallLimit = CallLimit(connectMillis = 10_000L, readMillis = 10_000L, callMillis = 15_000L),
    /** Streaming a track: a small answer's limits to connect and for each read, and none on the whole call. */
    val stream: CallLimit = CallLimit(connectMillis = 10_000L, readMillis = 10_000L, callMillis = 0L),
) {
    /**
     * A small answer is a few kilobytes (a few hundred for a heavy `/me`) and connecting takes a few round trips: 20 s
     * in all is ample over a slow mobile link to a slow server, and a server that doesn't answer is let go then.
     * Audiobookshelf builds a library's whole list before it sends a byte, and sends it uncompressed: a minute for the
     * first byte, and 5 minutes in all, enough for some 30 MB (a 10,000-book library) over a 1 Mbit/s link. A server
     * just found out of reach that answers at all answers a small request within 5 s, so the user waits no longer.
     */
    @Inject
    constructor() : this(
        small = CallLimit(connectMillis = 10_000L, readMillis = 10_000L, callMillis = 20_000L),
        librarySync = CallLimit(connectMillis = 10_000L, readMillis = 60_000L, callMillis = 300_000L),
        askedWhileUnreachable =
            CallLimit(AskedByUser.SHORT_TRY_MILLIS, AskedByUser.SHORT_TRY_MILLIS, AskedByUser.SHORT_TRY_MILLIS),
    )
}

/** [readMillis] bounds each wait for bytes, writes included; [callMillis] the whole call, retries included, 0 none. */
data class CallLimit(
    val connectMillis: Long,
    val readMillis: Long,
    val callMillis: Long,
)

/** Marks the request that brings a whole library's books: it gets [ServerCallLimits.librarySync]. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class LibrarySyncCall

/** The service method a request to the API was made from; null for anything else (downloads, streaming, covers). */
internal val Request.apiMethod: Method?
    get() = tag(Invocation::class.java)?.method()

internal fun OkHttpClient.limitedTo(limit: CallLimit): OkHttpClient =
    newBuilder()
        .connectTimeout(limit.connectMillis, TimeUnit.MILLISECONDS)
        .readTimeout(limit.readMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(limit.readMillis, TimeUnit.MILLISECONDS)
        .callTimeout(limit.callMillis, TimeUnit.MILLISECONDS)
        .build()
