package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.fromHtml

internal data class WebLink(
    val range: IntRange,
    val url: String,
)

// a tag starts with a letter (or /letter) right after '<', so "a < b" in plain text stays text
private val HTML_TAG = Regex("""</?[a-zA-Z][^>]*>""")
private val HTML_ENTITY = Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);""")

// lists as lines that start with a bullet, as Compose draws no bullets of its own
private val LIST_ITEM_START = Regex("""(?i)<li(\s[^>]*)?>""")
private val LIST_ITEM_END = Regex("""(?i)</li\s*>""")
private val LIST_START = Regex("""(?i)<(ul|ol)(\s[^>]*)?>""")
private val LIST_END = Regex("""(?i)</(ul|ol)\s*>""")

private val SPACES_AROUND_LINE_BREAK = Regex("""[ \t\u00A0]*\n[ \t\u00A0]*""")
private val BLANK_LINES = Regex("""\n{3,}""")

private val WEB_ADDRESS = Regex("""\bhttps?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
private const val TRAILING_PUNCTUATION = ".,;:!?'*\u2026\u00BB\u201D\u2019"
private val OPENING_BRACKET = mapOf(')' to '(', ']' to '[', '}' to '{')

/** Only http and https addresses become links, from an `<a href>` or written out; other schemes stay text. */
internal fun descriptionText(
    description: String,
    styles: TextLinkStyles,
    open: (String) -> Unit,
): AnnotatedString {
    val hasTags = HTML_TAG.containsMatchIn(description)
    val parsed =
        when {
            hasTags -> AnnotatedString.fromHtml(description.withListsAsLines())

            // plain text with entities in it: decoded, its line breaks kept, as HTML would run them together
            HTML_ENTITY.containsMatchIn(description) -> AnnotatedString.fromHtml(description.replace("\n", "<br>"))

            else -> AnnotatedString(description)
        }.replacing(SPACES_AROUND_LINE_BREAK, "\n")
            .replacing(BLANK_LINES, "\n\n")
            .trimmed()
    val htmlLinks =
        parsed.getLinkAnnotations(0, parsed.length).mapNotNull { range ->
            val url = (range.item as? LinkAnnotation.Url)?.url?.trim()
            if (url != null && isWebAddress(url)) WebLink(range.start until range.end, url) else null
        }
    val writtenLinks = findWebLinks(parsed.text).filter { link -> htmlLinks.none { it.range.overlaps(link.range) } }
    return buildAnnotatedString {
        // the text and its styles, without the links the HTML had: only the allowed ones come back
        append(AnnotatedString(parsed.text, parsed.spanStyles, parsed.paragraphStyles))
        (htmlLinks + writtenLinks).forEach { link ->
            addLink(LinkAnnotation.Url(link.url, styles) { open(link.url) }, link.range.first, link.range.last + 1)
        }
    }
}

/** Written-out http(s) addresses, without trailing sentence punctuation or a closing bracket they don't open. */
internal fun findWebLinks(text: String): List<WebLink> =
    WEB_ADDRESS
        .findAll(text)
        .mapNotNull { match ->
            val start = match.range.first
            var end = match.range.last + 1
            while (end > start && endsWithSentencePunctuation(text, start, end)) end--
            val url = text.substring(start, end)
            if (isWebAddress(url)) WebLink(start until end, url) else null
        }.toList()

/** Whether [url] is an http or https address with a host, and nothing else: no other scheme, no spaces. */
internal fun isWebAddress(url: String): Boolean {
    val scheme = url.substringBefore("://", missingDelimiterValue = "")
    if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return false
    if (url.any { it.isWhitespace() || it.isISOControl() }) return false
    val host = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
    return host.firstOrNull()?.isLetterOrDigit() == true
}

/** Whether the address `text[start until end]` ends in something that isn't part of it. */
private fun endsWithSentencePunctuation(
    text: String,
    start: Int,
    end: Int,
): Boolean {
    val last = text[end - 1]
    if (last in TRAILING_PUNCTUATION) return true
    val opening = OPENING_BRACKET[last] ?: return false
    val address = text.substring(start, end)
    return address.count { it == opening } < address.count { it == last }
}

private fun String.withListsAsLines(): String =
    replace(LIST_START, "<div>")
        .replace(LIST_END, "</div>")
        .replace(LIST_ITEM_START, "<div>\u2022 ")
        .replace(LIST_ITEM_END, "</div>")

/** This text with every match of [regex] replaced by [replacement], its styles and links kept on what stays. */
private fun AnnotatedString.replacing(
    regex: Regex,
    replacement: String,
): AnnotatedString {
    val matches = regex.findAll(text).toList()
    if (matches.isEmpty()) return this
    val source = this
    return buildAnnotatedString {
        var at = 0
        matches.forEach { match ->
            append(source.subSequence(at, match.range.first))
            append(replacement)
            at = match.range.last + 1
        }
        append(source.subSequence(at, source.length))
    }
}

private fun AnnotatedString.trimmed(): AnnotatedString {
    val start = text.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return AnnotatedString("")
    return subSequence(start, text.indexOfLast { !it.isWhitespace() } + 1)
}

private fun IntRange.overlaps(other: IntRange): Boolean = first <= other.last && other.first <= last
