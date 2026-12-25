package com.damn.aisuper.layout

import com.damn.aisuper.util.Logger
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlin.concurrent.Volatile

private val layoutJson = Json { ignoreUnknownKeys = true }

/** Widgets that cannot be read become [UnknownWidget]; use [layoutProblems] to find them. Throws when [jsonString] is not a layout at all. */
fun parseLayout(jsonString: String): LayoutRoot =
    layoutJson.decodeFromString<LayoutRoot>(jsonString)

/** [parseLayout] for a layout about to be shown: logs what will be missing. */
fun parseLayoutLogged(jsonString: String, source: String): LayoutRoot = parseLayout(jsonString).also { root ->
    layoutProblems(root).forEach { Logger.w("Runtime", "Layout") { "$source: skipped $it" } }
}

/** One line for each widget the platform cannot show, such as `layout.children[1]: ...`. */
fun layoutProblems(root: LayoutRoot): List<String> = buildList { collectProblems(root.layout, "layout", this) }

private fun collectProblems(widget: Widget, path: String, into: MutableList<String>) {
    fun all(name: String, widgets: List<Widget>) =
        widgets.forEachIndexed { i, child -> collectProblems(child, "$path.$name[$i]", into) }
    when (widget) {
        is UnknownWidget -> into += "$path: ${widget.reason}"
        is ColumnWidget -> all("children", widget.children)
        is RowWidget -> all("children", widget.children)
        is TableRowWidget -> all("children", widget.children)
        is TableWidget -> {
            all("children", widget.children)
            all("rows", widget.rows)
        }
        is TextWidget, is TextFieldWidget, is ButtonWidget, is ImageWidget, is AudioPlayerWidget, is DropdownWidget,
        is SwitchWidget, is SpinnerWidget, is ProgressWidget, is SliderWidget -> Unit
    }
}

/** Reads one widget on its own, so that a bad one does not take its siblings with it. */
internal object WidgetSerializer : KSerializer<Widget> {
    // The generated serializer refers back to this one through `children`, so it is looked up on use.
    private val known get() = Widget.serializer()
    override val descriptor: SerialDescriptor get() = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): Widget {
        val input = decoder as JsonDecoder
        val element = input.decodeJsonElement()
        return try {
            input.json.decodeFromJsonElement(known, element)
        } catch (e: IllegalArgumentException) { // SerializationException is one
            val type = ((element as? JsonObject)?.get("type"))?.stringOrNull()
            UnknownWidget(element, "$type: ${e.message?.lineSequence()?.first()?.take(200)}")
        }
    }

    override fun serialize(encoder: Encoder, value: Widget) {
        if (value is UnknownWidget) (encoder as JsonEncoder).encodeJsonElement(value.json)
        else encoder.encodeSerializableValue(known, value)
    }
}

fun resolveDynamicWidgets(value: JsonElement?): List<Widget> {
    val array = value as? JsonArray ?: value?.stringOrNull()?.takeIf { it.isNotBlank() }?.let {
        try {
            layoutJson.parseToJsonElement(it) as? JsonArray
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    return array.orEmpty().map { element ->
        layoutJson.decodeFromJsonElement(WidgetSerializer, element).also {
            layoutProblems(LayoutRoot(it)).forEach(::logDynamicProblemOnce)
        }
    }
}

// Renderers resolve dynamic widgets on every recomposition, so each problem is logged once.
// ponytail: stops after 100 different problems; a race can at most log one twice
@Volatile
private var loggedProblems = emptySet<String>()

private fun logDynamicProblemOnce(problem: String) {
    if (problem in loggedProblems || loggedProblems.size >= 100) return
    loggedProblems = loggedProblems + problem
    Logger.w("Runtime", "Layout") { "dynamic widget: skipped $problem" }
}
