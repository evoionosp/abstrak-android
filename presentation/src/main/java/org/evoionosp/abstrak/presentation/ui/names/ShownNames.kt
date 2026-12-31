package org.evoionosp.abstrak.presentation.ui.names

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.domain.audiobook.ShownNames
import org.evoionosp.abstrak.playback.LocalizedNames
import org.evoionosp.abstrak.presentation.R

/** What to show for a book's, an author's or a chapter's name, whether the server has one or not. */
@Composable
fun shownNames(): ShownNames {
    val context = LocalContext.current
    // another language is another configuration: what's drawn with the names is drawn again
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { LocalizedNames(context) }
}

@Composable
fun shownLibraryName(name: String?): String = name ?: stringResource(R.string.unnamed_library)
