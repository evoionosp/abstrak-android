package org.evoionosp.abstrak.presentation.testing
import android.text.Layout
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertTrue

/** Whether Android ends [line] with a hyphen, as it does where it hyphenates a word. */
fun Layout.endsInHyphen(line: Int): Boolean =
    javaClass.getMethod("getEndHyphenEdit", Int::class.javaPrimitiveType).invoke(this, line) as Int != NO_HYPHEN_EDIT

/** Whether Android ends [line] of a laid out text with a hyphen; read off the platform layout under it. */
fun TextLayoutResult.endsInHyphen(line: Int): Boolean {
    val info = (multiParagraph.field("paragraphInfoList") as List<*>).first { it != null }!!
    val textLayout = info.field("paragraph").field("layout")
    return (textLayout.javaClass.getMethod("getLayout").invoke(textLayout) as Layout).endsInHyphen(line)
}

/** Asserts every line of [layout] but the last ends between words, or with a hyphen where a word was too long. */
fun assertBreaksBetweenWords(
    what: String,
    layout: TextLayoutResult,
) {
    val text = layout.layoutInput.text.text
    (0 until layout.lineCount - 1).forEach { line ->
        val end = layout.getLineEnd(line)
        val betweenWords = text[end - 1].isWhitespace() || text[end].isWhitespace()
        assertTrue("$what breaks inside a word without a hyphen: \"$text\" at $end", betweenWords || layout.endsInHyphen(line))
    }
}

private fun Any.field(name: String): Any = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)!!

private const val NO_HYPHEN_EDIT = 0
