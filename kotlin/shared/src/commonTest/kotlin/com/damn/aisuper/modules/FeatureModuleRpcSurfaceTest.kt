package com.damn.aisuper.modules

import com.damn.aisuper.modules.impl.rpc.DescribableFeatureModule
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.ParamDescriptor
import com.damn.aisuper.rpc.RpcParams
import com.damn.aisuper.rpc.RpcResult
import com.damn.aisuper.rpc.RpcRouter
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StateStorage
import com.damn.aisuper.toolbox.ParameterType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FeatureModuleRpcSurfaceTest {

    private class TestContext(override val scope: CoroutineScope) : FeatureModuleContext {
        override val storage: StateStorage = InMemoryStateStorage()
        override val persistentStorage: StateStorage = InMemoryStateStorage()
        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) = Unit
        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) = Unit
        override fun updateValue(id: String, value: JsonElement) = Unit
        override fun readValue(id: String): JsonElement? = null
        override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement = JsonNull
    }

    private class PlainSampleModule : FeatureModule {
        override suspend fun attach(context: FeatureModuleContext) {
            context.registerFunction("echo") { args ->
                val text = (args.firstOrNull() as? JsonPrimitive)?.contentOrNull ?: ""
                JsonPrimitive("echo:$text")
            }
            context.registerSuspendFunction("add") { args ->
                val a = (args.getOrNull(0) as? JsonPrimitive)?.intOrNull ?: 0
                val b = (args.getOrNull(1) as? JsonPrimitive)?.intOrNull ?: 0
                JsonPrimitive(a + b)
            }
        }

        override fun detach() = Unit
    }

    private class DescribedSampleModule : FeatureModule, DescribableFeatureModule {
        override fun methodDescriptors(surfaceName: String): List<MethodDescriptor> = listOf(
            MethodDescriptor(
                name = "greet",
                qualifiedName = "$surfaceName.greet",
                description = "Greet a person by name",
                parameters = listOf(
                    ParamDescriptor(
                        name = "person",
                        type = ParameterType.STRING,
                        description = "Target name",
                        required = true,
                        position = 0
                    )
                ),
                readOnly = true
            )
        )

        override suspend fun attach(context: FeatureModuleContext) {
            context.registerSuspendFunction("greet") { args ->
                val person = (args.firstOrNull() as? JsonPrimitive)?.contentOrNull ?: "world"
                JsonPrimitive("Hello, $person!")
            }
        }

        override fun detach() = Unit
    }

    @Test
    fun featureModuleHostExposesAndUnregistersModulesViaSurfaceRegistry() = runTest {
        val registry = SurfaceRegistry()
        val router = RpcRouter(registry)
        val definitions = listOf(
            ModuleDefinition(type = "plain", name = "plain_mod"),
            ModuleDefinition(type = "described", name = "greeter_mod")
        )
        val factories = mapOf(
            "plain" to object : FeatureModuleFactory {
                override val type = "plain"
                override suspend fun create(definition: ModuleDefinition) = PlainSampleModule()
            },
            "described" to object : FeatureModuleFactory {
                override val type = "described"
                override suspend fun create(definition: ModuleDefinition) = DescribedSampleModule()
            }
        )

        val host = FeatureModuleHost(
            factories = factories,
            definitions = definitions,
            surfaceRegistry = registry
        )
        val modScope = CoroutineScope(SupervisorJob())
        try {
            host.attach { TestContext(modScope) }
            assertEquals(setOf("plain_mod", "greeter_mod"), registry.surfaceNames().toSet())

            val disc = router.call("rpc.discover")
            val discObj = assertIs<RpcResult.Success>(disc).data.jsonObject
            val surfaceNames = discObj["surfaces"]!!.jsonArray
                .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
            assertTrue("plain_mod" in surfaceNames)
            assertTrue("greeter_mod" in surfaceNames)

            val echoRes = router.call(
                method = "plain_mod.echo",
                params = RpcParams.Positional(JsonArray(listOf(JsonPrimitive("hi"))))
            )
            assertEquals("echo:hi", assertIs<RpcResult.Success>(echoRes).data.jsonPrimitive.content)

            val addRes = router.call(
                method = "plain_mod.add",
                params = RpcParams.Positional(JsonArray(listOf(JsonPrimitive(4), JsonPrimitive(9))))
            )
            assertEquals(13, assertIs<RpcResult.Success>(addRes).data.jsonPrimitive.intOrNull)

            val greetRes = router.call(
                method = "greeter_mod.greet",
                params = RpcParams.Named(buildJsonObject { put("person", "FluentOS") })
            )
            assertEquals("Hello, FluentOS!", assertIs<RpcResult.Success>(greetRes).data.jsonPrimitive.content)

            host.detachAll()
            assertFalse("plain_mod" in registry.surfaceNames())
            assertFalse("greeter_mod" in registry.surfaceNames())
        } finally {
            modScope.cancel()
        }
    }
}
