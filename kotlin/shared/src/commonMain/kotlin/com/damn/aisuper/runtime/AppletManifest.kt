package com.damn.aisuper.runtime

import kotlinx.serialization.Serializable

@Serializable
data class AppletManifest(
    val id: String,
    val name: String,
    val entryFeature: String,
    val icon: String? = null,
    /** Applet-level JS module definitions, shared across all features. */
    val jsModules: Map<String, JsModuleDefinition> = emptyMap(),
    val styles: Map<String, StyleDefinition> = emptyMap(),
    val defaultStyle: String? = null,
    val features: Map<String, FeatureDefinition>
)

@Serializable
data class JsModuleDefinition(
    val script: String,
    val name: String? = null
)

enum class FeaturePresentationMode {
    APP,
    WIDGET
}

@Serializable
data class FeatureDefinition(
    val layout: String? = null,
    val layouts: Map<String, String>? = null,
    /** Specialized declarative layout path used when presented in interactive widget mode. */
    val widgetLayout: String? = null,
    val script: String,
    val name: String? = null,
    val modules: List<ModuleDefinition> = emptyList(),
    /** If true, this feature can be presented as an Android home screen widget. */
    val supportsWidget: Boolean = false
)

@Serializable
data class ModuleDefinition(
    val type: String,
    val name: String,
    /** Inline JS module script path — used when type == "jsModule". */
    val script: String? = null,
    val config: Map<String, String> = emptyMap(),
    val optional: Boolean = false
)

@Serializable
data class StyleDefinition(
    val file: String,
    val name: String? = null
)
