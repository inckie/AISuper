package com.damn.aisuper.engine.quickjs

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.JsObject
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ToHostTest {

    /** A [JsObject] is what the library's faulty conversion makes. */
    private fun hasJsObject(value: Any?): Boolean = when (value) {
        is JsObject -> true
        is Map<*, *> -> value.any { (k, v) -> hasJsObject(k) || hasJsObject(v) }
        is Iterable<*> -> value.any(::hasJsObject)
        else -> false
    }

    @Test
    fun `no plain object reaches the library's conversion`() = runTest {
        val quickJs = QuickJs.create(Dispatchers.Default)
        try {
            var received: List<Any?> = emptyList()
            quickJs.function<Any?>("host") { received = it.toList(); null }
            quickJs.defineToHost()
            quickJs.passObjectsAsMaps("host")
            quickJs.evaluate<Any?>(
                "host({ a: { b: [{ c: 1 }] } }, [{}], new Map([['k', {}]]), new Set([{}]), Object.create(null), () => 1); undefined"
            )
            assertEquals(6, received.size)
            assertFalse(received.any(::hasJsObject), received.toString())
        } finally {
            quickJs.close()
        }
    }

    @Test
    fun `values arrive as before`() = runTest {
        val engine = QuickJsKtEngine()
        try {
            var received: List<JsonElement> = emptyList()
            engine.registerFunction("host") { received = it; it.first() }
            engine.loadScript(
                """
                function run() {
                    return host({ n: 1, f: 1.5, s: 'é"\n', b: false, z: null, u: undefined, fn: () => 1, list: [1, { x: [] }] }, 2);
                }
                ({ last: 'statement' })
                """.trimIndent()
            )
            val expected = Json.parseToJsonElement(
                """{"n":1,"f":1.5,"s":"é\"\n","b":false,"z":null,"u":null,"fn":"[Function]","list":[1,{"x":[]}]}"""
            )
            assertEquals(expected, engine.callFunction("run"))
            assertEquals(listOf(expected, Json.parseToJsonElement("2")), received)
        } finally {
            engine.close()
        }
    }
}
