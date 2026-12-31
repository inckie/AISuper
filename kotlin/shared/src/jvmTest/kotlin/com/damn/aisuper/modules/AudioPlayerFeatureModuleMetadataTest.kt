package com.damn.aisuper.modules

import com.damn.aisuper.modules.impl.audio.AudioPlayerFeatureModule
import com.damn.aisuper.modules.impl.audio.AudioPlayerFeatureModuleFactory
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AudioPlayerFeatureModuleMetadataTest {

    private class RecordingContext(override val scope: CoroutineScope) : FeatureModuleContext {
        override val storage: StateStorage = InMemoryStateStorage()
        override val persistentStorage: StateStorage = InMemoryStateStorage()
        val functions = mutableMapOf<String, (List<JsonElement>) -> JsonElement>()
        val values = mutableMapOf<String, JsonElement>()

        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) {
            functions[name] = callback
        }

        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) = Unit

        override fun updateValue(id: String, value: JsonElement) {
            values[id] = value
        }

        override fun readValue(id: String): JsonElement? = values[id]

        override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement = JsonNull
    }

    @Test
    fun audioLoadAndSetMetadataPublishMetadataValuesAndJson() = runTest {
        assertTrue("audioSetMetadata" in AudioPlayerFeatureModuleFactory.exposedFunctions)
        val module = AudioPlayerFeatureModule(listOf("radioMain"))
        val context = RecordingContext(backgroundScope)
        module.attach(context)
        try {
            val audioLoad = context.functions.getValue("audioLoad")
            val audioSetMetadata = context.functions.getValue("audioSetMetadata")
            val audioGetState = context.functions.getValue("audioGetState")

            audioLoad(
                listOf(
                    JsonPrimitive("radioMain"),
                    JsonPrimitive("https://radio.plaza.one/ogg"),
                    JsonPrimitive("Nightwave Plaza"),
                    JsonPrimitive("OGG"),
                    JsonPrimitive("https://plaza.one/icons/apple-touch-icon.png")
                )
            )
            runCurrent()

            assertEquals("Nightwave Plaza", context.values["radioMain.media.title"]?.jsonPrimitive?.content)
            assertEquals("OGG", context.values["radioMain.media.subtitle"]?.jsonPrimitive?.content)
            assertEquals(
                "https://plaza.one/icons/apple-touch-icon.png",
                context.values["radioMain.media.artworkUrl"]?.jsonPrimitive?.content
            )

            audioSetMetadata(listOf(JsonPrimitive("radioMain"), JsonPrimitive("Updated Title")))
            runCurrent()

            val stateJson = audioGetState(listOf(JsonPrimitive("radioMain"))).jsonObject
            assertEquals("Updated Title", stateJson["title"]?.jsonPrimitive?.content)
            assertEquals("OGG", stateJson["subtitle"]?.jsonPrimitive?.content)

            // A module of the applet itself: the player goes on in the next feature.
            module.detach()
            val next = RecordingContext(backgroundScope)
            module.attach(next)
            runCurrent()
            assertEquals("Updated Title", (next.values["radioMain.media.title"] as? JsonPrimitive)?.content)
        } finally {
            module.detach()
            module.close()
        }
    }
}
