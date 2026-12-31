package com.damn.aisuper.runtime

import com.damn.aisuper.ambient.TileReport
import com.damn.aisuper.ambient.TileReportRegistry
import com.damn.aisuper.ambient.TileReports
import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.layout.LayoutRoot
import com.damn.aisuper.layout.parseLayoutLogged
import com.damn.aisuper.modules.MockRegistry
import com.damn.aisuper.modules.AppletModules
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleHost
import com.damn.aisuper.modules.buildFeatureModuleFactories
import com.damn.aisuper.permissions.AppletPermissions
import com.damn.aisuper.rpc.RpcSurface
import com.damn.aisuper.rpc.SurfaceDescriptor
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.rpc.Surfaces
import com.damn.aisuper.storage.StateStorage
import com.damn.aisuper.storage.StateStorageFactory
import com.damn.aisuper.storage.StorageContext
import com.damn.aisuper.storage.StorageScope
import com.damn.aisuper.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class Feature(
    val id: String,
    private val definition: FeatureDefinition,
    private val engineFactory: suspend () -> AppJSEngine,
    private val resourceLoader: AppletResourceLoader,
    /** Raw transient backend shared across the applet. */
    private val transientBackend: StateStorage,
    /** Raw persistent backend shared across the applet. */
    private val persistentBackend: StateStorage,
    /** Context carrying appletId + featureId (no moduleName at feature level). */
    private val storageContext: StorageContext,
    /** Optional RPC surface registry used to expose attached FeatureModules. */
    private val surfaceRegistry: SurfaceRegistry? = Surfaces,
    /** Presentation mode: APP (default) or WIDGET (interactive home-screen / live tile). */
    private val presentationMode: FeaturePresentationMode = FeaturePresentationMode.APP,
    /** Ambient tile registry receiving TileReport updates emitted by this feature. */
    private val tileRegistry: TileReportRegistry? = TileReports,
    /** Checks the calls to protected module functions. Null protects nothing. */
    private val permissions: AppletPermissions? = null,
    /** Names of the modules in the whole manifest. */
    private val declaredModules: Set<String> = emptySet(),
    /** The modules of the applet itself. They stay when this feature ends. */
    private val appletModules: AppletModules? = null,
    /** Rules that answer calls of the scripts, see [Applet.mocks]. */
    private val mocks: () -> MockRegistry? = { null }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Feature-script-level storage: can access Applet + Feature scopes
    val featureTransientStorage: StateStorage = StateStorageFactory.createScoped(
        baseStorage = transientBackend,
        context = storageContext,
        maxAccessibleScope = StorageScope.Feature
    )
    val featurePersistentStorage: StateStorage = StateStorageFactory.createScoped(
        baseStorage = persistentBackend,
        context = storageContext,
        maxAccessibleScope = StorageScope.Feature
    )

    /** What the feature script can read and write, or the module with this name. */
    fun storage(persistent: Boolean, moduleName: String? = null): StateStorage = when {
        moduleName != null -> moduleStorage(moduleName, persistent)
        persistent -> featurePersistentStorage
        else -> featureTransientStorage
    }

    private fun moduleStorage(moduleName: String, persistent: Boolean): StateStorage {
        val backend = if (persistent) persistentBackend else transientBackend
        return StateStorageFactory.createScoped(
            baseStorage = backend,
            context = storageContext.copy(moduleName = moduleName),
            maxAccessibleScope = StorageScope.ModuleGlobal // modules can use all scopes
        )
    }

    private val _layoutRoot = MutableStateFlow<LayoutRoot?>(null)
    val layoutRoot = _layoutRoot.asStateFlow()

    private val _widgetLayoutRoot = MutableStateFlow<LayoutRoot?>(null)
    val widgetLayoutRoot = _widgetLayoutRoot.asStateFlow()

    private val _tileReport = MutableStateFlow<TileReport?>(null)
    val tileReport = _tileReport.asStateFlow()

    private val _values = MutableStateFlow<Map<String, JsonElement>>(emptyMap())
    val values = _values.asStateFlow()

    private lateinit var engine: AppJSEngine

    private var moduleHost: FeatureModuleHost? = null

    private var subscriptionIdCounter = 0
    private val valueSubscriptions = mutableMapOf<String, MutableList<Pair<Int, String>>>()

    suspend fun load() {
        try {
            engine = engineFactory()

            // The bindings of the feature script do not let a module use its own scopes.
            val moduleEngineFactory: suspend (String) -> AppJSEngine = { name ->
                engineFactory().also { it.registerStorageBindings({ persistent -> moduleStorage(name, persistent) }, mocks) }
            }
            val factories = buildFeatureModuleFactories(
                moduleEngineFactory, resourceLoader, appletModules?.definitions.orEmpty() + definition.modules
            )

            moduleHost = FeatureModuleHost(
                factories = factories,
                definitions = definition.modules,
                surfaceRegistry = surfaceRegistry,
                permissions = permissions,
                declaredModules = declaredModules,
                appletModules = appletModules,
                mocks = mocks
            )

            // Register getValue function for the script to use (SYNC)
            engine.registerFunction("getValue") { args ->
                val key = args.firstOrNull()?.jsonPrimitiveContentOrNull() ?: return@registerFunction JsonNull
                _values.value[key] ?: JsonPrimitive("")
            }

            // Register setValue function for the script to use (SYNC)
            engine.registerFunction("setValue") { args ->
                if (args.size >= 2) {
                    val key = args[0].jsonPrimitiveContentOrNull() ?: return@registerFunction JsonNull
                    val value = args[1]
                    updateValue(key, value)
                }
                JsonNull
            }

            // Register subscribeValue function for the script to use (SYNC)
            engine.registerFunction("subscribeValue") { args ->
                val key = args.getOrNull(0)?.jsonPrimitiveContentOrNull() ?: return@registerFunction JsonNull
                val callbackName = args.getOrNull(1)?.jsonPrimitiveContentOrNull() ?: return@registerFunction JsonNull
                val subId = ++subscriptionIdCounter
                valueSubscriptions.getOrPut(key) { mutableListOf() }.add(subId to callbackName)
                JsonPrimitive(subId)
            }

            // Register unsubscribeValue function for the script to use (SYNC)
            engine.registerFunction("unsubscribeValue") { args ->
                val subId = args.getOrNull(0)?.jsonPrimitive?.intOrNull ?: return@registerFunction JsonNull
                for (subs in valueSubscriptions.values) {
                    if (subs.removeAll { it.first == subId }) {
                        break
                    }
                }
                JsonNull
            }

            // Register presentation mode query & specialized widget layout / ambient tile bindings
            engine.registerFunction("getPresentationMode") {
                JsonPrimitive(presentationMode.name.lowercase())
            }

            engine.registerSuspendFunction("setWidgetLayout") { args ->
                val raw = args.firstOrNull() ?: return@registerSuspendFunction JsonNull
                applyWidgetLayoutInput(raw)
                JsonNull
            }

            engine.registerSuspendFunction("setTileReport") { args ->
                val raw = args.firstOrNull() ?: return@registerSuspendFunction JsonNull
                applyTileReportInput(raw)
                JsonNull
            }

            // Register setLayout function for the script to use
            engine.registerSuspendFunction("setLayout") { args ->
                val layoutKeyOrPath = args.firstOrNull()?.jsonPrimitiveContentOrNull() ?: return@registerSuspendFunction JsonNull
                
                // If the applet provides a layouts dictionary, resolve the key to a path. Otherwise assume it's a direct path or fallback.
                val actualPath = definition.layouts?.get(layoutKeyOrPath) ?: layoutKeyOrPath
                
                if (actualPath.isNotEmpty()) {
                    try {
                        val bytes = resourceLoader.readBytes(actualPath)
                        val jsonString = bytes.decodeToString()
                        _layoutRoot.value = parseLayoutLogged(jsonString, actualPath)
                    } catch (e: Exception) {
                        Logger.e("Runtime", "Layout") { "failed to load layout $actualPath: ${e.message}" }
                    }
                }
                JsonNull
            }

            // Layout initial load (widget presentation prioritizes specialized widgetLayout)
            val specializedPath = if (presentationMode == FeaturePresentationMode.WIDGET) {
                definition.widgetLayout ?: definition.layouts?.get("widget")
            } else {
                null
            }
            if (!specializedPath.isNullOrBlank()) {
                val bytes = resourceLoader.readBytes(specializedPath)
                val parsedWidgetLayout = parseLayoutLogged(bytes.decodeToString(), specializedPath)
                _widgetLayoutRoot.value = parsedWidgetLayout
                _layoutRoot.value = parsedWidgetLayout
            } else {
                val initialLayoutPath = definition.layout ?: definition.layouts?.values?.firstOrNull() ?: ""
                if (initialLayoutPath.isNotEmpty()) {
                    val bytes = resourceLoader.readBytes(initialLayoutPath)
                    val jsonString = bytes.decodeToString()
                    _layoutRoot.value = parseLayoutLogged(jsonString, initialLayoutPath)
                }
            }

            // Script
            val scriptBytes = resourceLoader.readBytes(definition.script)
            val scriptContent = scriptBytes.decodeToString()
            engine.loadScript(scriptContent)

            val syncHostFunctions = mutableMapOf<String, (List<JsonElement>) -> JsonElement>()
            val suspendHostFunctions = mutableMapOf<String, suspend (List<JsonElement>) -> JsonElement>()

            // Feature-script context (no module name — cannot access Module/ModuleGlobal scopes)
            val featureScriptContext = object : FeatureModuleContext {
                override val scope: CoroutineScope = this@Feature.scope
                override val storage: StateStorage = featureTransientStorage
                override val persistentStorage: StateStorage = featurePersistentStorage

                override suspend fun registerFunction(
                    name: String,
                    callback: (List<JsonElement>) -> JsonElement
                ) {
                    syncHostFunctions[name] = callback
                    engine.registerFunction(name, callback)
                }

                override suspend fun registerSuspendFunction(
                    name: String,
                    callback: suspend (List<JsonElement>) -> JsonElement
                ) {
                    suspendHostFunctions[name] = callback
                    engine.registerSuspendFunction(name, callback)
                }

                override fun updateValue(id: String, value: JsonElement) =
                    this@Feature.updateValue(id, value)

                override fun readValue(id: String): JsonElement? = values.value[id]

                override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement {
                    if (functionName.isBlank()) return JsonNull
                    suspendHostFunctions[functionName]?.let { return it(args) }
                    syncHostFunctions[functionName]?.let { return it(args) }
                    return engine.callFunction(functionName, args)
                }
            }

            // Each module gets its own context with a per-module namespaced storage
            moduleHost?.attach { definition ->
                object : FeatureModuleContext by featureScriptContext {
                    override val storage: StateStorage = moduleStorage(definition.name, persistent = false)
                    override val persistentStorage: StateStorage = moduleStorage(definition.name, persistent = true)
                }
            }

            // Call initialize if present
            try {
                engine.callFunction("initialize", emptyList())
            } catch (e: Exception) {
                Logger.e("Runtime", "Initialize", throwable = e) { "feature=$id message=${e.message}" }
            }

            if (presentationMode == FeaturePresentationMode.WIDGET) {
                refreshWidgetPresentation()
            }
        } catch (e: Exception) {
            Logger.e("Runtime", "Feature", throwable = e) { "Failed to load feature $id" }
        }
    }

    fun close() {
        moduleHost?.close()
        moduleHost = null


        scope.cancel()
        if (this::engine.isInitialized) {
            engine.close()
        }
    }

    fun updateValue(id: String, value: JsonElement) {
        _values.update { it + (id to value) }

        val subs = valueSubscriptions[id]?.toList() ?: return
        if (subs.isNotEmpty()) {
            scope.launch {
                subs.forEach { (_, callbackName) ->
                    try {
                        engine.callFunction(callbackName, listOf(JsonPrimitive(id), value))
                    } catch (e: Exception) {
                        Logger.e("Runtime", "Subscription", throwable = e) { "Failed to call callback $callbackName" }
                    }
                }
            }
        }
    }

    suspend fun handleAction(action: String, args: List<JsonElement> = emptyList()) {
        if (action.isEmpty()) return
        engine.callFunction(action, args)
        if (presentationMode == FeaturePresentationMode.WIDGET) {
            refreshWidgetPresentation()
        }
    }

    suspend fun refreshWidgetPresentation() {
        if (!this::engine.isInitialized) return
        val hasWidgetFn = (engine.evaluate("typeof globalThis.getWidgetLayout === 'function'") as? JsonPrimitive)
            ?.booleanOrNull == true
        if (hasWidgetFn) {
            runCatching { engine.callFunction("getWidgetLayout", emptyList()) }
                .getOrNull()
                ?.takeIf { it !is JsonNull }
                ?.let { applyWidgetLayoutInput(it) }
        }
        val hasTileFn = (engine.evaluate("typeof globalThis.getTileReport === 'function'") as? JsonPrimitive)
            ?.booleanOrNull == true
        if (hasTileFn) {
            runCatching { engine.callFunction("getTileReport", emptyList()) }
                .getOrNull()
                ?.takeIf { it !is JsonNull }
                ?.let { applyTileReportInput(it) }
        }
    }

    private suspend fun applyWidgetLayoutInput(raw: JsonElement) {
        runCatching {
            val parsed = when (raw) {
                is JsonObject -> {
                    val wrapped = if ("layout" in raw) raw else buildJsonObject { put("layout", raw) }
                    parseLayoutLogged(wrapped.toString(), "widget layout")
                }
                else -> {
                    val keyOrPath = raw.jsonPrimitiveContentOrNull()?.trim().orEmpty()
                    if (keyOrPath.isEmpty()) return
                    val actualPath = definition.layouts?.get(keyOrPath) ?: keyOrPath
                    val bytes = resourceLoader.readBytes(actualPath)
                    parseLayoutLogged(bytes.decodeToString(), actualPath)
                }
            }
            _widgetLayoutRoot.value = parsed
            if (presentationMode == FeaturePresentationMode.WIDGET) {
                _layoutRoot.value = parsed
            }
        }.onFailure { e ->
            Logger.e("Runtime", "WidgetLayout") { "failed to apply widget layout: ${e.message}" }
        }
    }

    private fun applyTileReportInput(raw: JsonElement) {
        runCatching {
            val obj = when (raw) {
                is JsonObject -> raw
                else -> {
                    val str = raw.jsonPrimitiveContentOrNull() ?: return
                    tileJson.parseToJsonElement(str) as? JsonObject ?: return
                }
            }
            val normalizedObj = if ("surfaceId" in obj) {
                obj
            } else {
                buildJsonObject {
                    put("surfaceId", storageContext.appletId)
                    obj.forEach { (k, v) -> put(k, v) }
                }
            }
            val report = tileJson.decodeFromString(TileReport.serializer(), normalizedObj.toString())
            val published = tileRegistry?.publish(report) ?: report
            _tileReport.value = published
            published.widgetLayout?.let { layoutObj ->
                val wrapped = if ("layout" in layoutObj) layoutObj else buildJsonObject { put("layout", layoutObj) }
                val parsed = parseLayoutLogged(wrapped.toString(), "tile report widgetLayout")
                _widgetLayoutRoot.value = parsed
                if (presentationMode == FeaturePresentationMode.WIDGET) {
                    _layoutRoot.value = parsed
                }
            }
        }.onFailure { e ->
            Logger.e("Runtime", "TileReport") { "failed to parse TileReport: ${e.message}" }
        }
    }

    /** What the modules of this feature can do. */
    fun moduleDescriptions(): List<SurfaceDescriptor> = moduleHost?.descriptions().orEmpty()

    /** The modules of this feature, called without a permission check unless the call context has one. */
    fun moduleSurfaces(): List<RpcSurface> = moduleHost?.attachedSurfaces().orEmpty()

    fun handleModuleCommand(moduleType: String, target: String, command: String, args: List<JsonElement> = emptyList()) {
        moduleHost?.handleCommand(moduleType, target, command, args)
    }

    private companion object {
        val tileJson = Json { ignoreUnknownKeys = true }
    }
}

/**
 * Helper to safely extract string content from a JsonElement that is expected to be a primitive.
 */
private fun JsonElement.jsonPrimitiveContentOrNull(): String? {
    return try {
        this.jsonPrimitive.contentOrNull
    } catch (_: Exception) {
        null
    }
}
