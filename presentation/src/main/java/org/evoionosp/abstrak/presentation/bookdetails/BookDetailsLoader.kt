package org.evoionosp.abstrak.presentation.bookdetails

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController

/** How the page's reads from the server stand. */
internal data class DetailsLoad(
    /** The details aren't on the device, and the server couldn't send them. */
    val hasFailed: Boolean = false,
    /** Why the server can't be asked now; null while it can, and until that's known. */
    val offline: Offline? = null,
)

/**
 * Brings the details of the [book] on the page from the server ([refreshDetail]), the listener's place and bookmarks
 * alongside ([refreshAlongside]): as the page opens, when the catalog finds a newer version of the book, and when the
 * server comes back in reach or the device online while details are missing or out of date. One read at a time: a
 * signal during one is followed up after it, a recovery once at most, so a stalled answer can't keep a load going.
 */
internal class BookDetailsLoader(
    private val scope: CoroutineScope,
    private val book: StateFlow<ShownBook>,
    private val reachability: ServerReachability,
    private val availability: StateFlow<CatalogAvailability>,
    private val snackbar: SnackbarController,
    private val refreshDetail: suspend () -> DomainResult<Unit>,
    private val refreshAlongside: () -> Unit,
    /** Whether the device answered for the book as its page opened: then the first frame can say its details can't come. */
    isBookRead: Boolean,
) {
    private val offline: Offline?
        get() = availability.value.offline()
    private val _load =
        MutableStateFlow(
            DetailsLoad(
                hasFailed =
                    isBookRead && book.value.detail == null && (offline != null || reachability.isUnreachable()),
                offline = offline,
            ),
        )
    val load: StateFlow<DetailsLoad> = _load.asStateFlow()
    private var loading: Job? = null

    /** What came during the read going on, for it to follow up. */
    private var hasCatalogChanged = false
    private var hasServerRecovered = false

    /** Whether the read going on already follows a recovery up. */
    private var isFollowingRecovery = false

    fun start() {
        scope.launch { reachability.backInReach.collect { recover(networkReturned = false) } }
        load()
        scope.launch {
            availability.map { it.offline() }.distinctUntilChanged().collect { now ->
                if (load.value.offline != null && now == null) recover(networkReturned = true)
                _load.update { it.copy(offline = now) }
            }
        }
    }

    /** The user's retry: it tries the server even while it's out of reach, once and briefly. */
    fun retry() = load(asked = true)

    /** The catalog dates the book anew: its details are read again, unless they are of that version. */
    fun onCatalogChanged() {
        if (!book.value.hasNewerVersion || offline != null) return
        if (loading?.isActive == true) hasCatalogChanged = true else load(withAlongside = false)
    }

    private fun recover(networkReturned: Boolean) {
        if (!book.value.needsDetail || offline != null) return
        if (loading?.isActive == true) {
            if (networkReturned) isFollowingRecovery = false
            // the request's own headers can signal recovery before its body times out
            if (!isFollowingRecovery) hasServerRecovered = true
        } else if (networkReturned || !reachability.isUnreachable()) {
            load(withAlongside = networkReturned)
        }
    }

    private fun load(
        asked: Boolean = false,
        withAlongside: Boolean = true,
    ) {
        if (asked) {
            loading?.cancel()
        } else if (loading?.isActive == true) {
            return
        }
        hasCatalogChanged = false
        hasServerRecovered = false
        isFollowingRecovery = false
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                var isLoaded = read(asked, withAlongside)
                while (offline == null && (hasNewerVersionToRead() || hasRecoveryToFollow(isLoaded))) {
                    isFollowingRecovery = !hasNewerVersionToRead()
                    hasCatalogChanged = false
                    hasServerRecovered = false
                    isLoaded = read(asked = false, withAlongside = false)
                }
            }
        // set before it runs: a signal can come from within its first request
        loading = job
        job.start()
    }

    private fun hasNewerVersionToRead(): Boolean = hasCatalogChanged && book.value.hasNewerVersion

    /** A read that went through is on the device already, even if the page hasn't seen it yet. */
    private fun hasRecoveryToFollow(isLoaded: Boolean): Boolean =
        hasServerRecovered && !isLoaded && book.value.needsDetail

    /** Whether the read went through. */
    private suspend fun read(
        asked: Boolean,
        withAlongside: Boolean,
    ): Boolean {
        offline?.let {
            if (!hasDetail()) {
                ShownErrors.warning(it.name, BOOK_DETAILS)
                _load.update { load -> load.copy(hasFailed = true) }
            }
            return false
        }
        // with the server out of reach the page says so at once, and asks anyway
        val isHopeless = !asked && !hasDetail() && reachability.isUnreachable()
        if (isHopeless) ShownErrors.error("SERVER_UNREACHABLE", BOOK_DETAILS)
        _load.update { it.copy(hasFailed = isHopeless) }
        if (withAlongside) refreshAlongside()
        val result = if (asked) AskedByUser.run(refreshDetail) else refreshDetail()
        if (result is DomainResult.Failure && !hasDetail()) {
            ShownErrors.error(result.error.name, BOOK_DETAILS)
            _load.update { it.copy(hasFailed = true) }
            if (asked) result.error.retryMessage()?.let { snackbar.error(it) }
        }
        return result is DomainResult.Success
    }

    private fun hasDetail(): Boolean = book.value.detail != null

    /** What a failed retry says; nothing where the local network's own prompt or the session's end says it. */
    private fun CatalogError.retryMessage(): Int? =
        when (this) {
            CatalogError.NETWORK -> R.string.error_server_unreachable
            CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.error_network
            CatalogError.LOCAL_NETWORK_ACCESS, CatalogError.AUTH -> null
            else -> R.string.error_unknown
        }

    private fun CatalogAvailability.offline(): Offline? =
        when {
            !isKnown || isOnline -> null
            isOfflineMode -> Offline.OFFLINE_MODE
            else -> Offline.NO_CONNECTION
        }

    private companion object {
        const val BOOK_DETAILS = "Book Details"
    }
}
