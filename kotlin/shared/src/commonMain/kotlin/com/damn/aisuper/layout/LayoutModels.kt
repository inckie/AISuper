package com.damn.aisuper.layout

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement

/**
 * Data-driven UI layout models.
 * 
 * @wk-id layout-models
 * @wk-tags kotlin, layout, ui
 * @wk-categories ui-layout-system
 *
 * Defines the spatial arrangement of Widgets (Column, Row) used by the [[ui-layout-system]].
 * Decoding is where [[law-unknown-data]] applies.
 */
@Serializable
data class LayoutRoot(
    val layout: WidgetNode
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed class Widget {
    abstract val id: String?
    abstract val fillMaxWidth: Boolean
    abstract val fillMaxSize: Boolean
    abstract val weight: Float?
    abstract val classes: List<String>
    abstract val visibilityId: String?
}

/** A widget inside a layout. Always use this type in models: it keeps one bad widget from failing the rest. */
typealias WidgetNode = @Serializable(with = WidgetSerializer::class) Widget

/**
 * A widget this version cannot read: an unknown `type`, or a known one with a wrong field.
 * Nothing is drawn for it, and it is written back exactly as it came.
 */
data class UnknownWidget(val json: JsonElement, val reason: String) : Widget() {
    override val id: String? get() = null
    override val fillMaxWidth: Boolean get() = false
    override val fillMaxSize: Boolean get() = false
    override val weight: Float? get() = null
    override val classes: List<String> get() = emptyList()
    override val visibilityId: String? get() = null
}

@Serializable
@SerialName("Column")
data class ColumnWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val children: List<WidgetNode> = emptyList(),
    val dynamicChildrenId: String? = null,
    val isScrollable: Boolean = false
) : Widget()

@Serializable
@SerialName("Row")
data class RowWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val children: List<WidgetNode> = emptyList(),
    val dynamicChildrenId: String? = null,
    val isScrollable: Boolean = false
) : Widget()

@Serializable
@SerialName("Text")
data class TextWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val text: String = "",
    val align: String? = null,
    val noBreak: Boolean? = null,
    val maxLines: Int? = null
) : Widget()

@Serializable
@SerialName("TextField")
data class TextFieldWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val hint: String = "",
    // single line input (default true)
    val singleLine: Boolean = true,
    val password: Boolean = false,
    // IME action to request (e.g. "Search", "Next", "Done")
    val imeAction: String? = null,
    // action to call when IME action is triggered (JS action name)
    val onImeAction: String? = null,
    // id of the next focusable widget for Next action
    val nextFocusId: String? = null
) : Widget()

@Serializable
@SerialName("Button")
data class ButtonWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val text: String = "",
    val icon: String? = null,
    val action: String = "",
    val actionArgs: List<JsonElement> = emptyList(),
    val noBreak: Boolean? = null,
    val maxLines: Int? = null
) : Widget()

@Serializable
@SerialName("Image")
data class ImageWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val url: String = "",
    val data: String? = null,
    val description: String = "",
    val height: Int? = null
) : Widget()

@Serializable
@SerialName("AudioPlayer")
data class AudioPlayerWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val player: String,
    val title: String = "Audio Player"
) : Widget()

@Serializable
data class DropdownOption(
    val value: String,
    val label: String = value
)

@Serializable
@SerialName("Dropdown")
data class DropdownWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val hint: String = "Select",
    val options: List<DropdownOption> = emptyList(),
    val optionsValueId: String? = null,
    val onChangeAction: String? = null
) : Widget()

@Serializable
@SerialName("Switch")
data class SwitchWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val text: String = "",
    val checked: Boolean = false,
    val onChangeAction: String? = null,
    val actionArgs: List<JsonElement> = emptyList()
) : Widget()

@Serializable
@SerialName("Spinner")
data class SpinnerWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null
) : Widget()

@Serializable
@SerialName("Progress")
data class ProgressWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val progress: Float? = null,
    val progressId: String? = null,
    val indeterminate: Boolean = false
) : Widget()

@Serializable
@SerialName("Slider")
data class SliderWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val value: Float? = null,
    val min: Float = 0f,
    val max: Float = 100f,
    val step: Float? = null,
    val onChangeAction: String? = null,
    val actionArgs: List<JsonElement> = emptyList()
) : Widget()



@Serializable
data class TableColumn(
    val weight: Float? = null,
    val width: Int? = null
)

@Serializable
@SerialName("Table")
data class TableWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val children: List<WidgetNode> = emptyList(),
    val rows: List<WidgetNode> = emptyList(),
    val dynamicChildrenId: String? = null,
    val dynamicRowsId: String? = null,
    val isScrollable: Boolean = false,
    val scrollDirection: String? = null,
    val columns: List<TableColumn> = emptyList()
) : Widget() {
    val effectiveRows: List<Widget>
        get() = rows.ifEmpty { children }
    val effectiveDynamicId: String?
        get() = dynamicRowsId ?: dynamicChildrenId
}

@Serializable
@SerialName("TableRow")
data class TableRowWidget(
    override val id: String? = null,
    override val fillMaxWidth: Boolean = false,
    override val fillMaxSize: Boolean = false,
    override val weight: Float? = null,
    override val classes: List<String> = emptyList(),
    override val visibilityId: String? = null,
    val children: List<WidgetNode> = emptyList()
) : Widget()
