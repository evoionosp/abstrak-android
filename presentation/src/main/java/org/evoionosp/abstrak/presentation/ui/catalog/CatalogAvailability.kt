package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel

/**
 * [isOnline] means connected with offline mode off; [isOfflineMode] tells the user's choice from a lost
 * network. [downloadedBookIds] holds books with at least one track downloaded.
 */
@Immutable
data class CatalogAvailability(
    val isOnline: Boolean = true,
    val isOfflineMode: Boolean = false,
    val downloadedBookIds: Set<String> = emptySet(),
) {
    fun isPlayable(book: AudiobookUiModel): Boolean = book.hasAudio && (isOnline || book.id in downloadedBookIds)
}

/** The app shell provides the live availability; the default has every audiobook available. */
val LocalCatalogAvailability = compositionLocalOf { CatalogAvailability() }
