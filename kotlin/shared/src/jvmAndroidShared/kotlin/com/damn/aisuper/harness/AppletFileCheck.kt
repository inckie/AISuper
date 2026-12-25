package com.damn.aisuper.harness

import com.damn.aisuper.layout.StyleSheet
import com.damn.aisuper.layout.layoutProblems
import com.damn.aisuper.layout.parseLayout
import com.damn.aisuper.runtime.AppletManifest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Why [text] must not be saved as an applet JSON file, or null when it is fine. */
internal fun appletJsonProblem(text: String, isManifest: Boolean = false): String? {
    val root = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (e: Exception) {
        return "invalid JSON: ${e.message?.take(300)}"
    }
    try {
        when {
            isManifest -> lenient.decodeFromString<AppletManifest>(text)
            root == null -> return null
            "layout" in root -> layoutProblems(parseLayout(text)).firstOrNull()?.let { return "the platform cannot load it: $it" }
            "classes" in root || "defaults" in root -> lenient.decodeFromString<StyleSheet>(text)
        }
    } catch (e: Exception) {
        return "the platform cannot load it: ${e.message?.take(300)}"
    }
    val layout = root?.get("layout")
    return when {
        nestsScroll(layout, emptySet()) -> "a scrollable widget is nested in one that scrolls the same way, which crashes the app"
        hidesSibling(layout) -> "a Row child with fillMaxWidth takes all the space and makes its siblings invisible; " +
            "give the children \"weight\" instead"
        else -> null
    }
}

private val lenient = Json { ignoreUnknownKeys = true }

/** An unweighted full-width child leaves no room for weighted siblings or the ones after it. */
private fun hidesSibling(widget: JsonElement?): Boolean {
    val children = ((widget as? JsonObject)?.get("children") as? JsonArray).orEmpty()
    fun JsonElement.has(key: String) = (this as? JsonObject)?.get(key).let { it != null && it.string() != "false" }
    return children.any(::hidesSibling) || (widget as? JsonObject)?.get("type").string() == "Row" && !widget!!.has("isScrollable") &&
        children.withIndex().any { (i, child) ->
            (child.has("fillMaxWidth") || child.has("fillMaxSize")) && !child.has("weight") &&
                (i < children.lastIndex || children.any { it.has("weight") })
        }
}

// ponytail: static layouts only; children that a script creates at run time are not checked
private fun nestsScroll(widget: JsonElement?, outer: Set<String>): Boolean {
    if (widget !is JsonObject) return false
    val type = widget["type"].string()
    val scrolls = (widget["isScrollable"] as? JsonPrimitive)?.booleanOrNull == true && (type == "Column" || type == "Row")
    if (scrolls && type in outer) return true
    val inner = if (scrolls) outer + type else outer
    return (widget["children"] as? JsonArray).orEmpty().any { nestsScroll(it, inner) }
}

private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull
