package com.damn.aisuper.modules

import com.damn.aisuper.modules.impl.js.JsModuleRuntime
import com.damn.aisuper.modules.impl.rpc.DescribableFeatureModule
import com.damn.aisuper.modules.impl.rpc.FeatureModuleRpcSurface
import com.damn.aisuper.permissions.AppletPermissions
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.RpcSurface
import com.damn.aisuper.rpc.SurfaceDescriptor
import com.damn.aisuper.rpc.SurfaceKind
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.storage.StateStorage
import com.damn.aisuper.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

interface FeatureModule {
    suspend fun attach(context: FeatureModuleContext)

    /** The feature ends. A module of the applet itself is then attached to the next feature, so what must go on stays. */
    fun detach()

    /** The module is not used again: called once, after [detach]. */
    fun close() {}
}

interface NativeCommandFeatureModule {
    fun handleCommand(target: String, command: String, args: List<JsonElement>): Boolean
}

interface FeatureModuleFactory {
    val type: String
    /** What the functions of this module do, and which permissions they need. */
    val methods: List<MethodDescriptor>
        get() = emptyList()
    /** Function names this module type exposes to JS host bridging. */
    val exposedFunctions: Set<String>
        get() = methods.map { it.name }.toSet()

    /** The answer of [function] when the user does not allow it, in the form that applets know from other failures. */
    fun denied(function: String): JsonElement = JsonObject(
        mapOf("success" to JsonPrimitive(false), "error" to JsonPrimitive(PERMISSION_DENIED))
    )
    suspend fun create(definition: ModuleDefinition): FeatureModule
}

const val PERMISSION_DENIED = "Permission denied by the user"

interface FeatureModuleContext {
    val scope: CoroutineScope

    /**
     * Default storage: scoped to this context's level (FEATURE for features, MODULE for modules).
     * This is in-memory by default for fast access.
     */
    val storage: StateStorage

    /**
     * Persistent storage for the same scope.
     * Use this when you need data to survive app restarts.
     * Available at APPLET, FEATURE, and MODULE scopes.
     * All scopes have access to both in-memory and persistent storage.
     */
    val persistentStorage: StateStorage

    suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement)
    suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement)

    fun updateValue(id: String, value: JsonElement)
    fun readValue(id: String): JsonElement?

    suspend fun call(functionName: String, args: List<JsonElement> = emptyList()): JsonElement

    /** Asks whether the applet may call this method. Null where nothing is protected. */
    val authorize: (suspend (MethodDescriptor) -> Boolean)?
        get() = null
}

/** The modules in `modules` of the manifest itself. Each is made for the first feature, and lives as long as the applet. */
class AppletModules(
    val definitions: List<ModuleDefinition>,
    private val factories: Map<String, FeatureModuleFactory>
) {
    private val modules = mutableMapOf<String, FeatureModule>()

    suspend fun get(definition: ModuleDefinition): FeatureModule =
        modules.getOrPut(definition.name) { factories.getValue(definition.type).create(definition) }

    fun close() {
        modules.values.forEach { it.close() }
        modules.clear()
    }
}

class FeatureModuleHost(
    private val factories: Map<String, FeatureModuleFactory>,
    private val definitions: List<ModuleDefinition>,
    private val surfaceRegistry: SurfaceRegistry? = null,
    private val permissions: AppletPermissions? = null,
    /** Names of the modules in the whole manifest. */
    private val declaredModules: Set<String> = definitions.map { it.name }.toSet(),
    /** They come before [definitions], and win over one with the same name. */
    private val appletModules: AppletModules? = null,
    private val mocks: () -> MockRegistry? = { null }
) {
    private val ownModules = mutableListOf<FeatureModule>()
    private val modulesByName = mutableMapOf<String, FeatureModule>()
    private val registeredSurfaces = mutableMapOf<String, FeatureModuleRpcSurface>()

    fun attachedSurfaces(): List<RpcSurface> = registeredSurfaces.values.toList()

    private val descriptions = mutableListOf<SurfaceDescriptor>()

    /** What the attached modules can do, for AI tools and the permission screen. */
    fun descriptions(): List<SurfaceDescriptor> = descriptions.toList()

    /**
     * Attach all modules. Each module receives its own context created by [contextFactory],
     * which receives the [ModuleDefinition] so it can supply per-module namespaced storage.
     */
    suspend fun attach(contextFactory: (ModuleDefinition) -> FeatureModuleContext) {
        val shared = appletModules?.definitions.orEmpty().associateBy { it.name }
        for (definition in shared.values + definitions.filter { it.name !in shared }) {
            val factory = factories[definition.type]
            if (factory == null) {
                if (definition.optional) {
                    Logger.i("FeatureModule", definition.name) {
                        "Optional module '${definition.name}' (type='${definition.type}') unavailable; skipping."
                    }
                } else {
                    Logger.w("FeatureModule", definition.name) {
                        "Required module '${definition.name}' (type='${definition.type}') is not registered; skipping."
                    }
                }
                continue
            }
            val module = if (definition.name in shared) appletModules!!.get(definition)
            else factory.create(definition).also { ownModules += it }
            val methods = ((module as? DescribableFeatureModule)?.methodDescriptors(definition.name) ?: factory.methods)
                .map { it.copy(qualifiedName = "${definition.name}.${it.name}") }
            val byFunction = methods.flatMap { method -> (method.aliases + method.name).map { it to method } }.toMap()
            val description = "AISuper FeatureModule '${definition.name}' (type='${definition.type}')"
            val baseContext = protect(contextFactory(definition), factory, byFunction)
            descriptions += SurfaceDescriptor(definition.name, description, SurfaceKind.NATIVE_MODULE, methods = methods)
            // Inside the permission check, and also for the tool module_call.
            fun mocked(context: FeatureModuleContext) = context.withMocks(byFunction, isJs = module is JsModuleRuntime)
            if (surfaceRegistry != null && definition.type != "rpcSurface") {
                val surface = FeatureModuleRpcSurface(
                    name = definition.name,
                    description = description,
                    explicitDescriptors = byFunction
                )
                module.attach(mocked(surface.createCapturingContext(baseContext)))
                registeredSurfaces[definition.name] = surface
                surfaceRegistry.register(surface)
            } else {
                module.attach(mocked(baseContext))
            }
            modulesByName[definition.name] = module
        }
        permissions?.describe(descriptions, declaredModules)
    }

    /** Every function that a module gives to the scripts passes here, whoever of them calls it. */
    private fun protect(
        context: FeatureModuleContext,
        factory: FeatureModuleFactory,
        methods: Map<String, MethodDescriptor>
    ): FeatureModuleContext {
        val permissions = permissions ?: return context
        return object : FeatureModuleContext by context {
            override val authorize: suspend (MethodDescriptor) -> Boolean = permissions::authorize

            override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) {
                if (methods[name]?.requiredPermission == null) context.registerFunction(name, callback)
                else registerSuspendFunction(name) { callback(it) }
            }

            override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) {
                val method = methods[name]
                if (method?.requiredPermission == null) context.registerSuspendFunction(name, callback)
                else context.registerSuspendFunction(name) { args ->
                    if (authorize(method)) callback(args) else factory.denied(name)
                }
            }
        }
    }

    /** Mock rules answer the functions that a module registers here. Their target is `<module>.<function>` for a JS module. */
    private fun FeatureModuleContext.withMocks(methods: Map<String, MethodDescriptor>, isJs: Boolean): FeatureModuleContext {
        val context = this
        fun answer(name: String, args: List<JsonElement>): JsonElement? {
            val method = methods[name]
            return mocks()?.answer(if (isJs && method != null) method.qualifiedName else name, method.namedArgs(args))
        }
        return object : FeatureModuleContext by context {
            override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) =
                context.registerFunction(name) { args -> answer(name, args) ?: callback(args) }

            override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) =
                context.registerSuspendFunction(name) { args -> answer(name, args) ?: callback(args) }
        }
    }

    fun handleCommand(moduleType: String, target: String, command: String, args: List<JsonElement>): Boolean {
        val module = modulesByName[target]
        if (module is NativeCommandFeatureModule) {
            return module.handleCommand(target, command, args)
        }
        return false
    }

    fun detachAll() {
        registeredSurfaces.keys.forEach { surfaceName ->
            surfaceRegistry?.unregister(surfaceName)
        }
        registeredSurfaces.clear()
        descriptions.clear()
        modulesByName.values.forEach { it.detach() }
        modulesByName.clear()
    }

    fun close() {
        detachAll()
        ownModules.forEach { it.close() }
        ownModules.clear()
    }
}
