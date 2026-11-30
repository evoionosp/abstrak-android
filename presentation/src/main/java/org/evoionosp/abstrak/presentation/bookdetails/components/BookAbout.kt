package org.evoionosp.abstrak.presentation.bookdetails.components

import android.content.ActivityNotFoundException
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R

private const val COLLAPSED_LINES = 4

/**
 * The book's description ([descriptionText]: its HTML's bold, paragraphs and lists, or plain text
 * as written): a few lines, and the rest behind Show more. Whether it needs Show more is measured
 * as it's laid out, on the text as it's drawn, so the button is there from its first frame and
 * nothing under it shifts a frame later (as it would while the page scrolls past). A long press
 * selects the description to copy it; its http and https links open in the browser on a tap.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookAbout(
    description: String,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyMedium
    val linkStyles = BookAboutDefaults.linkStyles()
    val uriHandler = LocalUriHandler.current
    val text =
        remember(description, linkStyles, uriHandler) {
            descriptionText(description, linkStyles) { url -> uriHandler.openIfAble(url) }
        }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val maxWidth = constraints.maxWidth
        val overflows =
            remember(text, style, maxWidth) {
                measurer
                    .measure(
                        text = text,
                        style = style,
                        maxLines = COLLAPSED_LINES,
                        constraints = Constraints(maxWidth = maxWidth),
                    ).hasVisualOverflow
            }
        Column(modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
            Text(
                text = stringResource(R.string.book_details_about),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            // the description alone: Show more stays a plain button, which a selection doesn't take a tap from
            SelectionContainer {
                Text(
                    text = text,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (overflows) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(
                        text =
                            stringResource(
                                if (expanded) R.string.book_details_show_less else R.string.book_details_show_more,
                            ),
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** Opens [url] in the browser. With nothing on the device to open it, a tap does nothing rather than crash. */
private fun UriHandler.openIfAble(url: String) {
    try {
        openUri(url)
    } catch (_: IllegalArgumentException) {
        // Compose's handler says so this way when no app takes the address
    } catch (_: ActivityNotFoundException) {
        // and older ones this way
    }
}

internal object BookAboutDefaults {
    /** Links in the page's primary color, underlined, so they read as links on any cover's colors. */
    @Composable
    fun linkStyles(): TextLinkStyles {
        val primary = MaterialTheme.colorScheme.primary
        return remember(primary) {
            val link = SpanStyle(color = primary, textDecoration = TextDecoration.Underline)
            val active = link.copy(background = primary.copy(alpha = ACTIVE_LINK_BACKGROUND_ALPHA))
            TextLinkStyles(style = link, focusedStyle = active, hoveredStyle = active, pressedStyle = active)
        }
    }

    /** Behind a link that is pressed, focused or under the pointer. */
    private const val ACTIVE_LINK_BACKGROUND_ALPHA = 0.12f
}
