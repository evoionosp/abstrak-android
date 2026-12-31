package org.evoionosp.abstrak.presentation.architecture

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules for composables that the compiler can't check, read from the sources. */
class ComposeRulesTest {
    @Test
    fun `every custom clickable declares the role TalkBack reads`() {
        assertEach(callsTo("clickable", "combinedClickable", "selectable", "toggleable"), has = "role = ")
    }

    @Test
    fun `every run of lazy items has a content type`() {
        assertEach(callsTo("items", "itemsIndexed"), has = "contentType = ")
    }

    private fun assertEach(
        calls: List<Call>,
        has: String,
    ) {
        assertTrue("No calls found under $sourceRoot; run from the :presentation module directory", calls.isNotEmpty())
        assertEquals(emptyList<String>(), calls.filterNot { has in it.arguments }.map { it.where })
    }

    private class Call(
        val where: String,
        val arguments: String,
    )

    private fun callsTo(vararg names: String): List<Call> {
        val call = Regex("""\b(${names.joinToString("|")})\s*([({])""")
        return sourceRoot
            .walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                val text = file.readText()
                call.findAll(text).map { match ->
                    val line = text.take(match.range.first).count { it == '\n' } + 1
                    // a call with only a trailing lambda has no arguments
                    val arguments = if (match.groupValues[2] == "(") argumentsFrom(text, match.range.last) else ""
                    Call("${file.relativeTo(sourceRoot)}:$line", arguments)
                }
            }.toList()
    }

    /** The text between the parenthesis at [open] and the one that closes it. */
    private fun argumentsFrom(
        text: String,
        open: Int,
    ): String {
        var depth = 0
        for (index in open until text.length) {
            when (text[index]) {
                '(' -> depth++
                ')' -> if (--depth == 0) return text.substring(open + 1, index)
            }
        }
        error("Unclosed parenthesis")
    }

    private companion object {
        val sourceRoot = File("src/main/java/org/evoionosp/abstrak/presentation")
    }
}
