package com.damn.aisuper.modules

import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals

/** Native modules; core-cases.json has the JavaScript ones. */
class AppletModulesTest {
    private val log = mutableListOf<String>()

    private inner class Module(private val id: String) : FeatureModule {
        override suspend fun attach(context: FeatureModuleContext) { log += "$id attach" }
        override fun detach() { log += "$id detach" }
        override fun close() { log += "$id close" }
    }

    private class Context(override val scope: CoroutineScope) : FeatureModuleContext {
        override val storage: StateStorage = InMemoryStateStorage()
        override val persistentStorage: StateStorage = InMemoryStateStorage()
        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) = Unit
        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) = Unit
        override fun updateValue(id: String, value: JsonElement) = Unit
        override fun readValue(id: String): JsonElement? = null
        override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement = JsonNull
    }

    @Test
    fun aModuleOfTheAppletStaysWhenTheFeatureEnds() = runTest {
        var made = 0
        val factories = mapOf("sample" to object : FeatureModuleFactory {
            override val type = "sample"
            override suspend fun create(definition: ModuleDefinition) = Module("${definition.name}${++made}")
        })
        val ofApplet = AppletModules(listOf(ModuleDefinition("sample", "player")), factories)
        repeat(2) {
            val host = FeatureModuleHost(factories, listOf(ModuleDefinition("sample", "own"), ModuleDefinition("sample", "player")), appletModules = ofApplet)
            host.attach { Context(backgroundScope) }
            host.close()
        }
        ofApplet.close()
        assertEquals(
            listOf(
                "player1 attach", "own2 attach", "player1 detach", "own2 detach", "own2 close",
                "player1 attach", "own3 attach", "player1 detach", "own3 detach", "own3 close",
                "player1 close"
            ),
            log
        )
    }
}
