package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.bookdetails.components.BookAbout
import org.evoionosp.abstrak.presentation.bookdetails.components.BookCredits
import org.evoionosp.abstrak.presentation.bookdetails.components.BookInfoChips
import org.evoionosp.abstrak.presentation.bookdetails.components.missingDetails

/** What the page says of the book under its actions, the same in both orientations but for the space at the sides. */
internal fun LazyListScope.bookDetailsItems(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    horizontalPadding: Dp,
) {
    val sides = PaddingValues(horizontal = horizontalPadding)
    val aboutModifier = Modifier.fillMaxWidth().padding(sides).padding(top = 20.dp)
    item(key = "chips", contentType = "chips") {
        BookInfoChips(
            state = state,
            onChaptersClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.CHAPTERS)) },
            onBookmarksClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.BOOKMARKS)) },
            modifier = Modifier.padding(top = 16.dp),
            contentPadding = sides,
        )
    }
    if (state.authors.isNotEmpty() || state.info.narrators.isNotEmpty()) {
        item(key = "credits", contentType = "credits") {
            BookCredits(
                authors = state.authors,
                narrators = state.info.narrators,
                modifier = Modifier.padding(top = 20.dp),
                contentPadding = sides,
            )
        }
    }
    state.info.description?.let { description ->
        item(key = "about", contentType = "about") { BookAbout(description = description, modifier = aboutModifier) }
    }
    missingDetails(
        state = state,
        onRetry = { onAction(BookDetailsAction.Retry) },
        modifier = aboutModifier,
    )
}
