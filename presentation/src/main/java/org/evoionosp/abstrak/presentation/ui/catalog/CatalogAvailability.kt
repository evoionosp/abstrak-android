package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel

/**
 * Which catalog books can be opened right now. Offline (no network, or offline mode on) only books
 * with at least one downloaded track can play, so the others show grayed out like ebooks.
 *
 * @property isOnline Whether the app has a network to use: connected, and offline mode off.
 * @property isOfflineMode Whether the user turned offline mode on, rather than the network being gone.
 * @property downloadedBookIds The books with at least one track downloaded.
 */
@Immutable
data class CatalogAvailability(
    val isOnline: Boolean = true,
    val isOfflineMode: Boolean = false,
    val downloadedBookIds: Set<String> = emptySet(),
) {
    /** Whether [book] can be opened: an audiobook that streams while online, or is at least partly downloaded. */
    fun isPlayable(book: AudiobookUiModel): Boolean = book.hasAudio && (isOnline || book.id in downloadedBookIds)
}

/** The app shell provides the live availability; the default has every audiobook available. */
val LocalCatalogAvailability = compositionLocalOf { CatalogAvailability() }
