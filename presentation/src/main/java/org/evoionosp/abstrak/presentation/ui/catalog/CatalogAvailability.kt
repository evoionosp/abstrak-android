package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel

/**
 * [isOnline] means connected with offline mode off; [isOfflineMode] tells the user's choice from a lost
 * network. [downloadedBookIds] holds books with at least one track downloaded. Until [isKnown], none of them has
 * been read: nothing is grayed out, and no sync status is drawn.
 */
@Immutable
data class CatalogAvailability(
    val isOnline: Boolean = true,
    val isOfflineMode: Boolean = false,
    val downloadedBookIds: Set<String> = emptySet(),
    val isKnown: Boolean = true,
) {
    fun isPlayable(book: AudiobookUiModel): Boolean =
        book.hasAudio && (!isKnown || isOnline || book.id in downloadedBookIds)

    companion object {
        /** Before the network, offline mode and the downloads are read. */
        val Unknown = CatalogAvailability(isKnown = false)
    }
}

/** The app shell provides the live availability; the default has every audiobook available. */
val LocalCatalogAvailability = compositionLocalOf { CatalogAvailability() }
