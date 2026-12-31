package com.damn.aisuper.modules.impl.js

import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.modules.FeatureModule
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleFactory
import com.damn.aisuper.modules.impl.rpc.DescribableFeatureModule
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.ParamDescriptor
import com.damn.aisuper.runtime.AppletResourceLoader
import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.toolbox.ParameterType
import com.damn.aisuper.util.Logger
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray

/**
 * Isolated JS module runtime with its own VM.
 *
 * Lifetime: that of its feature, or of the applet for a module of the applet itself, which is attached to each feature in turn.
 *
 * Script contract:
 *   registerExports("moduleName", ["fn1", { name: "fn2", description: "…", parameters: [...], sensitivity: "destructive" }])
 */
class JsModuleRuntime(
    val id: String,
    private val script: String,
    /** What the module may call besides the functions of every engine: those of native modules, or of the feature script. */
    private val hostFunctions: Set<String>,
    private val engine: AppJSEngine,
    private val resourceLoader: AppletResourceLoader
) : FeatureModule, DescribableFeatureModule {
    private var isScriptLoaded: Boolean = false

    /** What the module declared with registerExports(), by function name. */
    private val exports = linkedMapOf<String, MethodDescriptor>()

    override fun methodDescriptors(surfaceName: String): List<MethodDescriptor> = exports.values.toList()

    /** A plain name, or an object like the JSON of [MethodDescriptor]. */
    private fun export(element: JsonElement) {
        val json = element as? JsonObject ?: JsonObject(mapOf("name" to element))
        val method = MethodDescriptor.fromJson(id, json) ?: return
        exports[method.name] = method.copy(
            qualifiedName = "$id.${method.name}",
            aliases = listOf("${id}_${method.name}"),
            parameters = if ("parameters" in json) method.parameters else ANY_ARGS,
            // With the name of the module, so that an applet cannot name its own permission "location".
            permission = method.permission?.let { "$id.$it" }
        )
    }

    private var hostInvoker: (suspend (String, List<JsonElement>) -> JsonElement)? = null
    private var areHostFunctionsBridged = false

    suspend fun load() {
        // Register the export declaration callback
        engine.registerFunction("registerExports") { args ->
            Logger.i("JsModule", id) { "registerExports called args=${safeArgs(args)}" }
            // args[0] = module name (ignored, we already know it as 'id')
            // args[1] = JsonArray of function names, or of objects that also describe the function
            if (args.size >= 2) {
                try {
                    args[1].jsonArray.forEach(::export)
                } catch (e: Exception) {
                    Logger.e("JsModule", id) { "registerExports parse error: ${e.message}" }
                }
            }
            JsonNull
        }

        val bytes = resourceLoader.readBytes(script)
        val scriptContent = bytes.decodeToString()

        // Evaluate script — this will trigger registerExports() call
        engine.loadScript(scriptContent)
        isScriptLoaded = true

        Logger.i("JsModule", id) { "loaded, exports: ${exports.keys}" }
    }

    override suspend fun attach(context: FeatureModuleContext) {
        hostInvoker = { functionName, args -> context.call(functionName, args) }

        if (!areHostFunctionsBridged) {
            areHostFunctionsBridged = true
            for (hostFunction in hostFunctions) {
                engine.registerSuspendFunction(hostFunction) { args ->
                    val invoker = hostInvoker ?: return@registerSuspendFunction JsonNull
                    Logger.i("JsModule", id) { "host bridge -> $hostFunction args=${safeArgs(args)}" }
                    val result = invoker(hostFunction, args)
                    Logger.i("JsModule", id) { "host bridge <- $hostFunction result=${safe(result)}" }
                    result
                }
            }
            Logger.i("JsModule", id) { "bridged host functions: $hostFunctions" }
        }

        for (exportedFn in exports.keys) {
            val proxyName = "${id}_${exportedFn}"
            context.registerSuspendFunction(proxyName) { args ->
                Logger.i("JsModule", id) { "proxy -> $proxyName args=${safeArgs(args)}" }
                val result = callFunction(exportedFn, args)
                Logger.i("JsModule", id) { "proxy <- $proxyName result=${safe(result)}" }
                result
            }
            Logger.i("JsModule", id) { "registered proxy '$proxyName' -> module '$id'" }
        }
    }

    override fun detach() {
        hostInvoker = null
    }

    /**
     * Call a named function inside this module's isolated VM. Throws its error.
     */
    suspend fun callFunction(functionName: String, args: List<JsonElement>): JsonElement {
        if (!isScriptLoaded) return JsonNull
        Logger.i("JsModule", id) { "vm call -> $functionName args=${safeArgs(args)}" }
        val result = engine.callFunctionOrThrow(functionName, args)
        Logger.i("JsModule", id) { "vm call <- $functionName result=${safe(result)}" }
        return result
    }

    override fun close() {
        isScriptLoaded = false
        engine.close()
    }

    private fun safeArgs(args: List<JsonElement>): String {
        return args.joinToString(prefix = "[", postfix = "]") { safe(it) }
    }

    private fun safe(value: Any?): String {
        return value?.toString()?.replace("\n", " ")?.take(220) ?: "null"
    }
}

private val ANY_ARGS = listOf(ParamDescriptor("args", ParameterType.ARRAY, "Positional arguments array", required = false))

/** Makes a [JsModuleRuntime] with its own engine, and loads its script. */
class JsModuleFeatureModuleFactory(
    private val engineFactory: suspend (String) -> AppJSEngine,
    private val resourceLoader: AppletResourceLoader,
    private val allDefinitions: List<ModuleDefinition>,
    private val factoriesByType: Map<String, FeatureModuleFactory>
) : FeatureModuleFactory {
    override val type: String = "jsModule"

    override suspend fun create(definition: ModuleDefinition): FeatureModule {
        val script = definition.script
            ?: error("[AISuper][JsModule] No script for module '${definition.name}'")
        val declaredHostFunctions = allDefinitions.flatMap { moduleDef ->
            factoriesByType.entries
                .firstOrNull { (type, _) -> type.equals(moduleDef.type, ignoreCase = true) }
                ?.value
                ?.exposedFunctions
                .orEmpty()
        }
        val configuredHostFunctions = definition.config["hostFunctions"].orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return JsModuleRuntime(
            id = definition.name,
            script = script,
            hostFunctions = (declaredHostFunctions + configuredHostFunctions).toSet(),
            engine = engineFactory(definition.name),
            resourceLoader = resourceLoader
        ).also { it.load() }
    }
}
