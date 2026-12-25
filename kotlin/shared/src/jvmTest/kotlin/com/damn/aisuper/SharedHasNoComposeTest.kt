package com.damn.aisuper

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The gate of the law "Renderers Are Thin": .agents/knowledge/articles/law-thin-renderers.md */
class SharedHasNoComposeTest {
    @Test
    fun sharedDoesNotUseCompose() {
        val compose = Regex("""\b(androidx|org\.jetbrains)\.compose\.""")
        val files = File("src").walk().filter { it.extension == "kt" && it.name != "SharedHasNoComposeTest.kt" }.toList()
        assertTrue(files.isNotEmpty(), "no sources found in ${File("src").absolutePath}")
        assertEquals(
            emptyList(),
            files.filter { compose.containsMatchIn(it.readText()) }.map { it.path },
            "Law \"Renderers Are Thin\": :shared must not use Compose. Move this code to :composeApp.",
        )
    }
}
