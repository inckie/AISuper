package com.damn.aisuper.layout

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LayoutParsingTest {
    private val ok = """{"type":"Text","text":"ok"}"""
    private val bad = listOf(
        """{"type":"Chart","points":[1,2.5]}""",
        """{"type":"Text","text":42}""",
        """{"type":"Text","text":null}""",
        """{"type":"Text","text":"a","maxLines":2.5}""",
        """{"text":"no type"}""",
        "7"
    )

    @Test
    fun badWidgetLeavesTheRestOfTheLayout() {
        for (widget in bad) {
            val json = """{"layout":{"type":"Column","children":[$ok,$widget,{"type":"Row","children":[$widget,$ok]},{"type":"Table","rows":[{"type":"TableRow","children":[$widget,$ok]}]}]}}"""
            val root = parseLayout(json)
            val column = assertIs<ColumnWidget>(root.layout)
            assertEquals(TextWidget(text = "ok"), column.children[0])
            assertIs<UnknownWidget>(column.children[1], widget)
            assertEquals(TextWidget(text = "ok"), assertIs<RowWidget>(column.children[2]).children[1])
            assertEquals(
                listOf("layout.children[1]", "layout.children[2].children[0]", "layout.children[3].rows[0].children[0]"),
                layoutProblems(root).map { it.substringBefore(":") }
            )
            // Other clients may know the widget, so it is passed on unchanged.
            assertEquals(Json.parseToJsonElement(json), Json.encodeToJsonElement(LayoutRoot.serializer(), root))
            assertEquals(root, parseLayout(Json.encodeToString(LayoutRoot.serializer(), root)))
        }
    }

    @Test
    fun unknownRootIsKeptButOtherJsonIsNotALayout() {
        assertIs<UnknownWidget>(parseLayout("""{"layout":{"type":"Chart"}}""").layout)
        assertFailsWith<SerializationException> { parseLayout("""{"classes":{}}""") }
        assertFailsWith<SerializationException> { parseLayout("""{"layout":""") }
    }

    @Test
    fun dynamicWidgetsAreTheSameAsArrayAndAsText() {
        for (widget in bad) {
            val text = "[$ok,$widget,$ok]"
            val fromArray = resolveDynamicWidgets(Json.parseToJsonElement(text).jsonArray)
            assertEquals(fromArray, resolveDynamicWidgets(JsonPrimitive(text)))
            assertEquals(3, fromArray.size)
            assertIs<UnknownWidget>(fromArray[1])
        }
        assertTrue(resolveDynamicWidgets(JsonPrimitive("not json [")).isEmpty())
        assertTrue(resolveDynamicWidgets(JsonPrimitive(3)).isEmpty())
        assertTrue(resolveDynamicWidgets(null).isEmpty())
    }
}
