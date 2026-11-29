package org.evoionosp.abstrak.presentation.bookdetails.components

import android.content.ClipboardManager
import android.widget.Magnifier
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Real text measuring, for where a tap lands and whether a description needs Show more. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp", shadows = [NoOpMagnifier::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookAboutTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<String>()
    private var primary = Color.Unspecified

    private val recordingUriHandler =
        object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }

    private fun show(
        description: String,
        uriHandler: UriHandler = recordingUriHandler,
    ) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                primary = MaterialTheme.colorScheme.primary
                CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                    BookAbout(description = description)
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    /** The description's text, which holds its links. */
    private fun description(): SemanticsNodeInteraction =
        composeRule.onNode(hasText("Read the fables", substring = true), useUnmergedTree = true)

    private fun layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        description()
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.first()
    }

    /** A real tap (or long press) on the description, a couple of letters into [word]. */
    private fun tapOn(
        word: String,
        long: Boolean = false,
    ) {
        val layout = layout()
        val at =
            layout
                .getBoundingBox(
                    layout.layoutInput.text.text
                        .indexOf(word) + 2,
                ).center
        description().performTouchInput { if (long) longClick(at) else click(at) }
        composeRule.waitForIdle()
    }

    private val expanded get() = composeRule.onAllNodesWithText(string(R.string.book_details_show_less)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a tap on the HTML's link opens its address, and does nothing else`() {
        show(LINKED)
        tapOn("the fables")
        assertEquals(listOf("https://example.com/fables"), opened)
        assertTrue(!expanded)
    }

    @Test
    fun `a tap on an address written out in the text opens it`() {
        show(LINKED)
        tapOn("https://example.org/notes")
        assertEquals(listOf("https://example.org/notes"), opened)
    }

    @Test
    fun `a tap elsewhere on the description opens nothing`() {
        show(LINKED)
        tapOn("Another")
        tapOn("More")
        tapOn("nothing")
        assertEquals(emptyList<String>(), opened)
        assertTrue(!expanded)
    }

    @Test
    fun `a javascript link isn't a link`() {
        show(LINKED)
        tapOn("script")
        assertEquals(emptyList<String>(), opened)
        assertEquals(listOf("https://example.com/fables", "https://example.org/notes"), links().map { it.url })
    }

    @Test
    fun `with nothing on the device to open a link, a tap does nothing rather than crash`() {
        show(
            LINKED,
            uriHandler =
                object : UriHandler {
                    override fun openUri(uri: String): Unit = throw IllegalArgumentException("Can't open $uri.")
                },
        )
        tapOn("the fables")
        description().assertExists()
    }

    @Test
    fun `TalkBack reaches each link, a node it can focus and activate and a link in the text it reads`() {
        show(LINKED)
        val linkNodes =
            composeRule.onAllNodes(
                hasClickAction() and hasParent(hasText("Read the fables", substring = true)),
                useUnmergedTree = true,
            )
        val nodes = linkNodes.fetchSemanticsNodes()
        assertEquals(2, nodes.size)
        nodes.forEach { node ->
            assertTrue(node.config.contains(SemanticsActions.RequestFocus))
            assertTrue(node.config.contains(SemanticsActions.OnClick))
        }
        linkNodes[0].assert(hasClickAction())
        nodes[0].config[SemanticsActions.OnClick].action?.invoke()
        assertEquals(listOf("https://example.com/fables"), opened)
    }

    @Test
    fun `links are drawn in the page's primary color, underlined`() {
        show(LINKED)
        links().forEach { link ->
            assertEquals(primary, link.styles?.style?.color)
            assertEquals(TextDecoration.Underline, link.styles?.style?.textDecoration)
        }
    }

    @Test
    fun `a long press selects the description, to copy`() {
        show(LINKED)
        tapOn("nothing", long = true)
        description().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        val copied =
            composeRule.activity
                .getSystemService(ClipboardManager::class.java)
                .primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue("copied \"$copied\"", copied.isNotBlank() && copied in layout().layoutInput.text.text)
        // the selection took the long press: nothing opened
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `Show more and Show less still work, a selection made or not`() {
        show(LONG_LINKED)
        val showMore = string(R.string.book_details_show_more)
        composeRule.onNodeWithText(showMore).performTouchInput { click() }
        composeRule.waitForIdle()
        assertTrue(expanded)
        composeRule.onNodeWithText(string(R.string.book_details_show_less)).performTouchInput { click() }
        composeRule.waitForIdle()
        assertTrue(!expanded)
        // with part of the description selected, a tap on Show more still expands it
        tapOn("Another", long = true)
        composeRule.onNodeWithText(showMore).performTouchInput { click() }
        composeRule.waitForIdle()
        assertTrue(expanded)
    }

    /** Measured on the raw HTML, five short paragraphs would be one line, needing no Show more. */
    @Test
    fun `Show more is measured on the text as it's drawn`() {
        show("<p>Read the fables</p><p>Two</p><p>Three</p><p>Four</p><p>Five</p>")
        composeRule.onNodeWithText(string(R.string.book_details_show_more)).assertExists()
        assertTrue(layout().hasVisualOverflow)
    }

    @Test
    fun `a short description needs no Show more`() {
        show("<p>Read the fables <a href=\"https://example.com/fables\">online</a>.</p>")
        composeRule.onNodeWithText(string(R.string.book_details_show_more)).assertDoesNotExist()
        assertTrue(!layout().hasVisualOverflow)
    }

    private fun links(): List<LinkAnnotation.Url> {
        val text = description().fetchSemanticsNode().config[SemanticsProperties.Text].single()
        return text.getLinkAnnotations(0, text.length).map { it.item as LinkAnnotation.Url }
    }

    private companion object {
        /**
         * A line each, the links lines apart: Compose gives every link at least a 48dp touch target,
         * so a tap on the line next to one may open it.
         */
        const val LINKED =
            "<p>Read <a href=\"https://example.com/fables\">the fables</a> online.</p>" +
                "<p>A line with no links at all.</p><p>Another plain line here.</p>" +
                "<p>The notes are at https://example.org/notes.</p><p>More plain words.</p>" +
                "<p>Still nothing to tap.</p><p>Not this <a href=\"javascript:alert(1)\">script</a>.</p>"
        val LONG_LINKED = LINKED + List(12) { "<p>Fable $it, with its moral.</p>" }.joinToString("")
    }
}

/** Robolectric's Magnifier has no surface to draw into, so closing the one a selection opens would crash. */
@Implements(Magnifier::class)
class NoOpMagnifier {
    @Implementation
    fun show(
        sourceCenterX: Float,
        sourceCenterY: Float,
    ) = Unit

    @Implementation
    fun show(
        sourceCenterX: Float,
        sourceCenterY: Float,
        magnifierCenterX: Float,
        magnifierCenterY: Float,
    ) = Unit

    @Implementation
    fun update() = Unit

    @Implementation
    fun dismiss() = Unit
}
