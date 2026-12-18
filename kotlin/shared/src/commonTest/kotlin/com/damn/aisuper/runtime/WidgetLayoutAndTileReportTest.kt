package com.damn.aisuper.runtime

import com.damn.aisuper.ambient.TileReportRegistry
import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.layout.TextWidget
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StorageContext
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class WidgetLayoutAndTileReportTest {

    private class FakeWidgetEngine : AppJSEngine {
        val registeredSync = mutableMapOf<String, (List<JsonElement>) -> JsonElement>()
        val registeredSuspend = mutableMapOf<String, suspend (List<JsonElement>) -> JsonElement>()
        var presentationModeSeen: String = ""
        var dynamicWidgetLayout: JsonElement = JsonNull

        override suspend fun loadScript(script: String) = Unit

        override suspend fun evaluate(script: String): JsonElement = when {
            script.contains("getWidgetLayout") -> JsonPrimitive(dynamicWidgetLayout !is JsonNull)
            script.contains("getTileReport") -> JsonPrimitive(false)
            else -> JsonNull
        }

        override suspend fun callFunction(functionName: String, args: List<JsonElement>): JsonElement {
            return when (functionName) {
                "initialize" -> {
                    presentationModeSeen = (registeredSync["getPresentationMode"]?.invoke(emptyList()) as? JsonPrimitive)?.content ?: ""
                    registeredSuspend["setTileReport"]?.invoke(
                        listOf(
                            buildJsonObject {
                                put("title", "Demo Widget")
                                put("health", "HEALTHY")
                                put("front", buildJsonObject {
                                    put("headline", "42 active")
                                })
                            }
                        )
                    )
                    JsonNull
                }
                "getWidgetLayout" -> dynamicWidgetLayout
                "refresh" -> {
                    registeredSuspend["setWidgetLayout"]?.invoke(
                        listOf(
                            buildJsonObject {
                                put("type", "Text")
                                put("text", "Inline Dynamic Widget")
                            }
                        )
                    )
                    JsonNull
                }
                else -> JsonNull
            }
        }

        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) {
            registeredSync[name] = callback
        }

        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) {
            registeredSuspend[name] = callback
        }

        override fun close() = Unit
    }

    @Test
    fun widgetPresentationModePrefersWidgetLayoutAndSupportsDynamicUpdates() = runTest {
        val engine = FakeWidgetEngine()
        val tileRegistry = TileReportRegistry()
        val surfaceRegistry = SurfaceRegistry()
        val resources = mapOf(
            "app_layout.json" to """{"layout":{"type":"Text","text":"Full App Layout"}}""".encodeToByteArray(),
            "widget_layout.json" to """{"layout":{"type":"Text","text":"Specialized Widget Layout"}}""".encodeToByteArray(),
            "main.js" to "// fake".encodeToByteArray()
        )
        val loader = AppletResourceLoader { path ->
            resources[path] ?: error("Missing resource $path")
        }
        val feature = Feature(
            id = "main",
            definition = FeatureDefinition(
                layout = "app_layout.json",
                widgetLayout = "widget_layout.json",
                script = "main.js",
                supportsWidget = true
            ),
            engineFactory = { engine },
            resourceLoader = loader,
            transientBackend = InMemoryStateStorage(),
            persistentBackend = InMemoryStateStorage(),
            storageContext = StorageContext(appletId = "demo-widget", featureId = "main"),
            surfaceRegistry = surfaceRegistry,
            presentationMode = FeaturePresentationMode.WIDGET,
            tileRegistry = tileRegistry
        )

        try {
            feature.load()
            assertEquals("widget", engine.presentationModeSeen)
            val initialWidget = assertIs<TextWidget>(feature.widgetLayoutRoot.value?.layout)
            assertEquals("Specialized Widget Layout", initialWidget.text)
            assertNotNull(tileRegistry.get("demo-widget"))
            assertEquals("42 active", tileRegistry.get("demo-widget")?.front?.headline)

            feature.handleAction("refresh")
            val updatedWidget = assertIs<TextWidget>(feature.widgetLayoutRoot.value?.layout)
            assertEquals("Inline Dynamic Widget", updatedWidget.text)
        } finally {
            feature.close()
        }
    }
}
