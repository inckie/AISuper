package com.damn.aisuper.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** `tests/paths.test.mjs` of TinyJS checks the same paths. */
class PathInsideAppletTest {
    @Test
    fun staysInsideTheFolder() {
        for (path in listOf("files/main.js", "./files/main.js", "/files/main.js", "files\\main.js", "files/styles/../main.js"))
            assertEquals("files/main.js", pathInsideApplet(path), path)
        for (path in listOf("../main.js", "files/../../main.js", "..\\main.js", "/../main.js", "C:/main.js", "C:\\main.js", "/C:/main.js"))
            assertFailsWith<IllegalArgumentException>(path) { pathInsideApplet(path) }
    }
}
