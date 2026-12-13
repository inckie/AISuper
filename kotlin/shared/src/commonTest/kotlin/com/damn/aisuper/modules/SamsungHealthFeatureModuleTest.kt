package com.damn.aisuper.modules

import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.runtime.AppletResourceLoader
import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SamsungHealthFeatureModuleTest {

    private class FakeAppJSEngine : AppJSEngine {
        override suspend fun loadScript(script: String) = Unit
        override suspend fun evaluate(script: String): JsonElement = JsonNull
        override suspend fun callFunction(functionName: String, args: List<JsonElement>): JsonElement = JsonNull
        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) = Unit
        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) = Unit
        override fun close() = Unit
    }

    private class RecordingContext(override val scope: CoroutineScope) : FeatureModuleContext {
        override val storage: StateStorage = InMemoryStateStorage()
        override val persistentStorage: StateStorage = InMemoryStateStorage()
        val suspendFunctions = mutableMapOf<String, suspend (List<JsonElement>) -> JsonElement>()

        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) = Unit

        override suspend fun registerSuspendFunction(
            name: String,
            callback: suspend (List<JsonElement>) -> JsonElement
        ) {
            suspendFunctions[name] = callback
        }

        override fun updateValue(id: String, value: JsonElement) = Unit
        override fun readValue(id: String): JsonElement? = null
        override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement = JsonNull
    }

    @Test
    fun missingOptionalSamsungHealthModuleIsSkippedCleanlyOnNonAndroid() = runTest {
        val definitions = listOf(
            ModuleDefinition(
                type = "samsungHealth",
                name = "samsungHealthMain",
                optional = true
            )
        )
        val factories = buildFeatureModuleFactories(
            engineFactory = { FakeAppJSEngine() },
            resourceLoader = AppletResourceLoader { ByteArray(0) },
            moduleDefinitions = definitions
        )
        assertNull(factories["samsungHealth"], "Non-Android targets should not register samsungHealth stub")

        val host = FeatureModuleHost(factories = factories, definitions = definitions)
        val moduleScope = CoroutineScope(SupervisorJob())
        try {
            val ctx = RecordingContext(moduleScope)
            host.attach { ctx }
            assertTrue(ctx.suspendFunctions.isEmpty(), "Skipped optional module should not register host functions")
            host.detachAll()
        } finally {
            moduleScope.cancel()
        }
    }
}
