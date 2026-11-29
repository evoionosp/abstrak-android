package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric for Android's HTML parser, which Compose's fromHtml uses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DescriptionTextTest {
    private val styles = TextLinkStyles(style = SpanStyle(color = Color.Red, textDecoration = TextDecoration.Underline))
    private val opened = mutableListOf<String>()

    private fun text(description: String) = descriptionText(description, styles) { opened += it }

    private fun AnnotatedString.links(): List<Pair<String, String>> =
        getLinkAnnotations(0, length).map { range ->
            text.substring(range.start, range.end) to (range.item as LinkAnnotation.Url).url
        }

    @Test
    fun `HTML keeps its paragraphs, line breaks and lists, each item a line after a bullet`() {
        val text = text("<p>Volume 7 of 12.<br />(Summary by Chip)</p><ul><li>One &amp; two</li><li>Three</li></ul><p>After.</p>")
        assertEquals("Volume 7 of 12.\n(Summary by Chip)\n\u2022 One & two\n\u2022 Three\nAfter.", text.text)
        assertEquals("\u2022 first\n\u2022 second", text("<ol><li value=\"3\">first</li><li>second</li></ol>").text)
    }

    @Test
    fun `HTML keeps its bold and italics`() {
        val text = text("<p><b>Bold</b> and <i>italic</i>, <strong>strong</strong> and <em>em</em></p>")
        assertEquals("Bold and italic, strong and em", text.text)

        fun styled(word: String) = text.spanStyles.single { text.text.substring(it.start, it.end) == word }.item
        assertEquals(FontWeight.Bold, styled("Bold").fontWeight)
        assertEquals(FontWeight.Bold, styled("strong").fontWeight)
        assertEquals(FontStyle.Italic, styled("italic").fontStyle)
        assertEquals(FontStyle.Italic, styled("em").fontStyle)
    }

    @Test
    fun `runs of blank lines close up to one, and spaces around line breaks go`() {
        assertEquals("A\n\nB", text("<p>A</p><p></p><p></p><br><br><br><p>B</p>").text)
        assertEquals("A\n\nB", text("<div>A</div><div><br></div><div>B</div>").text)
        assertEquals("spaced out", text("  <p>  spaced   out  </p>  ").text)
        assertEquals("A\n\nB", text("A\n\n\n\n  B  ").text)
    }

    @Test
    fun `entities read as their characters, decoded once`() {
        assertEquals(
            "It\u2019s 1\u20132 \u2014 caf\u00E9\u2026 \u2019 \u2014",
            text("<p>It&rsquo;s 1&ndash;2 &mdash; caf&eacute;&hellip; &#8217; &#x2014;</p>").text,
        )
        // an escaped entity stays an entity, and an unknown one stays as written
        assertEquals("&lt; and &unknown;", text("<p>&amp;lt; and &unknown;</p>").text)
    }

    @Test
    fun `plain text stays as written, its paragraphs and line breaks kept`() {
        // a description cached before descriptions were kept as HTML, or a server's plain version
        val plain = "Dating back to the 6th century BC.\n\nThis is volume 7 of 12.\n(Summary by Chip)"
        assertEquals(plain, text(plain).text)
        assertEquals("a < b and c > d", text("a < b and c > d").text)
        // entities in it are decoded, its line breaks still kept
        assertEquals("Tom & Jerry\nSecond line", text("Tom &amp; Jerry\nSecond line").text)
    }

    @Test
    fun `an http or https link in the HTML is a link, any other scheme plain text`() {
        val text =
            text(
                "<p>See <a href=\"https://example.com/a\">the site</a>, <a href='javascript:alert(1)'>this</a>, " +
                    "<a href=\"intent://x#Intent;end\">app</a>, <a href=\"file:///sdcard/x\">file</a>, " +
                    "<a href=\"content://x/y\">content</a>, <a href=\"mailto:a@b.c\">mail</a>, " +
                    "<a href=\" JavaScript:alert(1)\">sneaky</a> and <a href=\"  HTTP://Example.com/b \">old</a>.</p>",
            )
        assertEquals("See the site, this, app, file, content, mail, sneaky and old.", text.text)
        assertEquals(listOf("the site" to "https://example.com/a", "old" to "HTTP://Example.com/b"), text.links())
    }

    @Test
    fun `an address written out in the text is a link, in HTML or plain text, once`() {
        assertEquals(
            listOf(
                "https://github.com/IDPF/epub3-samples/tree/main/30/moby-dick-mo/OPS" to
                    "https://github.com/IDPF/epub3-samples/tree/main/30/moby-dick-mo/OPS",
            ),
            text("<p>Source: https://github.com/IDPF/epub3-samples/tree/main/30/moby-dick-mo/OPS</p>").links(),
        )
        assertEquals(
            listOf("https://librivox.org/aesop" to "https://librivox.org/aesop"),
            text("Read more at https://librivox.org/aesop. Thanks!").links(),
        )
        // an address that is a link's own text is that one link
        assertEquals(
            listOf("https://example.com" to "https://example.com"),
            text("<a href=\"https://example.com\">https://example.com</a>").links(),
        )
    }

    @Test
    fun `every link is drawn in the styles given, and a tap hands over its address`() {
        val text = text("<p><a href=\"https://example.com/a\">the site</a> or https://example.org/b</p>")
        val links = text.getLinkAnnotations(0, text.length).map { it.item as LinkAnnotation.Url }
        assertEquals(2, links.size)
        links.forEach { link ->
            assertEquals(styles, link.styles)
            link.linkInteractionListener!!.onClick(link)
        }
        assertEquals(listOf("https://example.com/a", "https://example.org/b"), opened)
    }

    @Test
    fun `a written address leaves out the punctuation after it, and a bracket it doesn't open`() {
        fun urls(text: String) = findWebLinks(text).map { it.url }
        assertEquals(listOf("https://example.com"), urls("see https://example.com."))
        assertEquals(listOf("https://example.com/a?b=1&c=2#d"), urls("at https://example.com/a?b=1&c=2#d, then"))
        assertEquals(listOf("https://en.wikipedia.org/wiki/Fable_(genre)"), urls("(https://en.wikipedia.org/wiki/Fable_(genre))."))
        assertEquals(listOf("https://example.com/a"), urls("[https://example.com/a]"))
        assertEquals(listOf("https://example.com/a"), urls("\u201Chttps://example.com/a\u201D\u2026"))
        assertEquals(listOf("HTTP://EXAMPLE.COM/A"), urls("HTTP://EXAMPLE.COM/A!"))
        assertEquals(listOf("https://a.com", "http://b.org/x"), urls("a https://a.com b http://b.org/x c"))
        // where each one is
        val text = "see https://example.com."
        assertEquals(4..22, findWebLinks(text).single().range)
    }

    @Test
    fun `only http and https addresses with a host are links`() {
        assertEquals(
            emptyList<WebLink>(),
            findWebLinks("javascript:alert(1) ftp://x.y mailto:a@b.c www.example.com xhttps://example.com https:// https://-x"),
        )
        assertTrue(isWebAddress("https://example.com"))
        assertTrue(isWebAddress("HTTP://example.com/a b".substringBefore(' ')))
        assertFalse(isWebAddress("https://"))
        assertFalse(isWebAddress("https://exa mple.com"))
        assertFalse(isWebAddress("javascript:alert(1)"))
        assertFalse(isWebAddress("intent://x#Intent;end"))
        assertFalse(isWebAddress("file:///sdcard/x"))
        assertFalse(isWebAddress("content://x/y"))
        assertFalse(isWebAddress("https:/example.com"))
    }
}
