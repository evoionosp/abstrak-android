package org.evoionosp.abstrak.domain.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PureKotlinTest {
    @Test
    fun `domain refers to nothing from Android`() {
        check(sourceRoot.isDirectory) { "Missing $sourceRoot; run from the :domain module directory" }
        val violations =
            sourceRoot
                .walkTopDown()
                .filter { it.extension == "kt" }
                .flatMap { file ->
                    file
                        .readLines()
                        .withIndex()
                        .filter { (_, line) -> ANDROID_REFERENCE.containsMatchIn(line) }
                        .map { (index, line) -> "  ${file.relativeTo(sourceRoot)}:${index + 1}: ${line.trim()}" }
                }.toList()
        assertTrue(
            ":domain is pure Kotlin (AGENTS.md section 4), but these lines refer to Android:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    private companion object {
        val sourceRoot = File("src/main/java")
        val ANDROID_REFERENCE = Regex("""(^|[^\w.])androidx?\.[a-z]""")
    }
}
