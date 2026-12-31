package com.damn.aisuper.harness

import com.damn.aisuper.rpc.RpcCallContext
import com.damn.aisuper.rpc.RpcMethod
import com.damn.aisuper.rpc.RpcParam
import com.damn.aisuper.rpc.RpcParams
import com.damn.aisuper.rpc.RpcResult
import com.damn.aisuper.rpc.RpcRouter
import com.damn.aisuper.rpc.RpcScope
import com.damn.aisuper.rpc.RpcService
import com.damn.aisuper.rpc.SurfaceKind
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.storage.StateStorage
import com.damn.aisuper.storage.StorageScope
import com.damn.aisuper.util.LogBufferSink
import com.damn.aisuper.util.LogEntry
import com.damn.aisuper.util.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/**
 * Self-documenting JSON-RPC & MCP surface for the AISuper AI Harness.
 *
 * @wk-id mcp-tools
 * @wk-tags kotlin, mcp, rpc, tools, harness
 * @wk-categories ai-harness-skill
 *
 * Replaces the legacy hand-written `McpTool` subclasses with `packages/rpc-core`
 * `@RpcService` / `@RpcMethod` / `@RpcParam` annotations backed by `ReflectiveRpcSurface`.
 */
@RpcService(
    name = "harness",
    description = "AISuper AI Harness tools for applet lifecycle, state/storage, logs, files, layout, window control, and input simulation.",
    kind = SurfaceKind.OS
)
class HarnessSurface(
    private val applet: Applet,
    private val scope: CoroutineScope,
    private val logBuffer: LogBufferSink,
    private val server: McpServer
) {

    /** A broken applet must not take the host down: an uncaught exception here would crash the Android app. */
    private fun launchLogged(what: String, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("Harness", throwable = e) { "$what failed: ${e.message}" }
            }
        }
    }

    @RpcMethod(name = "applet_reload", description = "Reloads the current applet from disk")
    fun appletReload(): String {
        launchLogged("reload") { applet.loadApplet(server.entryPath) }
        return "Reload triggered"
    }

    @RpcMethod(name = "feature_launch", description = "Launches a specific feature by ID")
    fun featureLaunch(
        @RpcParam(name = "featureId", description = "ID of the feature to launch") featureId: String
    ): String {
        launchLogged("launch $featureId") { applet.launchFeature(featureId) }
        return "Launch triggered"
    }

    @RpcMethod(name = "action_send", description = "Sends an action to the current feature")
    fun actionSend(
        @RpcParam(name = "action", description = "Action name") action: String,
        @RpcParam(name = "args", description = "Action arguments", required = false, type = "array") args: JsonArray? = null
    ): String {
        launchLogged("action $action") { applet.handleAction(action, args ?: JsonArray(emptyList())) }
        return "Action sent"
    }

    @RpcMethod(name = "values_get", description = "Gets all current feature values", readOnly = true)
    fun valuesGet(): JsonElement {
        val values = applet.currentFeature.value?.values?.value ?: emptyMap()
        return JsonObject(values)
    }

    @RpcMethod(name = "value_set", description = "Sets a specific feature value")
    fun valueSet(
        @RpcParam(name = "id", description = "Value ID") id: String,
        @RpcParam(name = "value", description = "Value to set (can be any JSON type)", required = false) value: JsonElement? = null
    ): String {
        applet.updateValue(id, value ?: JsonNull)
        return "Value updated"
    }

    @RpcMethod(name = "storage_get", description = "Gets a value from storage", readOnly = true)
    suspend fun storageGet(
        @RpcParam(name = "scope", description = "Storage scope", enumValues = ["applet", "feature", "module", "module.global"]) scope: String,
        @RpcParam(name = "key", description = "Storage key") key: String,
        @RpcParam(name = "persistent", description = "true: storage that survives a restart (persistentStorageGet in scripts); false or left out: memory (storageGet)", required = false) persistent: Boolean? = null,
        @RpcParam(name = "module", description = "Module name, for the scopes module and module.global", required = false) module: String? = null
    ): JsonElement {
        val storage = scriptStorage(persistent, module)
        val storageScope = StorageScope.fromKey(scope)!! // enumValues are checked before the call
        // Text that a script saved with storagePut is often not JSON
        return storage.getObject(storageScope, key) ?: JsonPrimitive(storage.getString(storageScope, key) ?: "null")
    }

    @RpcMethod(name = "storage_set", description = "Sets a value in storage")
    suspend fun storageSet(
        @RpcParam(name = "scope", description = "Storage scope", enumValues = ["applet", "feature", "module", "module.global"]) scope: String,
        @RpcParam(name = "key", description = "Storage key") key: String,
        @RpcParam(name = "value", description = "Value to set", required = false) value: JsonElement? = null,
        @RpcParam(name = "persistent", description = "true: storage that survives a restart (persistentStorageGet in scripts); false or left out: memory (storageGet)", required = false) persistent: Boolean? = null,
        @RpcParam(name = "module", description = "Module name, for the scopes module and module.global", required = false) module: String? = null
    ): String {
        val storage = scriptStorage(persistent, module)
        val storageScope = StorageScope.fromKey(scope)!!
        // The same as storagePut for text and storagePutObject for the rest
        if (value is JsonPrimitive && value.isString) storage.putString(storageScope, key, value.content)
        else storage.putObject(storageScope, key, value ?: JsonNull)
        return "Value set"
    }

    @RpcMethod(name = "logs_get", description = "Gets recent logs", readOnly = true)
    fun logsGet(
        @RpcParam(name = "limit", description = "Max number of logs to return", required = false) limit: Int? = null,
        @RpcParam(name = "offset", description = "Number of logs to skip", required = false) offset: Int? = null,
        @RpcParam(name = "tagFilter", description = "Filter logs by tag", required = false) tagFilter: String? = null
    ): JsonElement = formatLogEntries(
        filterLogs(tagFilter).drop(offset ?: 0).take(limit ?: 100)
    )

    @RpcMethod(name = "logs_tail", description = "Gets the last N logs", readOnly = true)
    fun logsTail(
        @RpcParam(name = "count", description = "Number of recent logs to return", required = false) count: Int? = null,
        @RpcParam(name = "tagFilter", description = "Filter logs by tag", required = false) tagFilter: String? = null
    ): JsonElement = formatLogEntries(
        filterLogs(tagFilter).takeLast(count ?: 50)
    )

    @RpcMethod(name = "logs_since", description = "Gets logs since a specific timestamp", readOnly = true)
    fun logsSince(
        @RpcParam(name = "timestamp", description = "Start timestamp (ms)") timestamp: Long,
        @RpcParam(name = "limit", description = "Max number of logs to return", required = false) limit: Int? = null,
        @RpcParam(name = "tagFilter", description = "Filter logs by tag", required = false) tagFilter: String? = null
    ): JsonElement = formatLogEntries(
        logBuffer.entries
            .filter { it.timestamp > timestamp && (tagFilter == null || it.tag.contains(tagFilter, ignoreCase = true)) }
            .take(limit ?: 100)
    )

    @RpcMethod(name = "file_list", description = "Lists files in the applet directory", readOnly = true)
    fun fileList(
        @RpcParam(name = "path", description = "Directory path", required = false) path: String? = null
    ): JsonElement = buildJsonObject {
        put("files", buildJsonArray {
            server.fs.list(path ?: "").forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name)
                    put("isDirectory", entry.isDirectory)
                    put("size", entry.size)
                })
            }
        })
    }

    @RpcMethod(name = "file_read", description = "Reads a file from the applet directory", readOnly = true)
    fun fileRead(
        @RpcParam(name = "path", description = "File path") path: String
    ): String = server.fs.read(path)?.decodeToString() ?: throw IllegalArgumentException("File not found")

    @RpcMethod(name = "file_write", description = "Writes/Overwrites a file in the applet directory")
    fun fileWrite(
        @RpcParam(name = "path", description = "File path") path: String,
        @RpcParam(name = "content", description = "File content") content: String
    ): String {
        if (path.endsWith(".json")) {
            val isManifest = AppletFs.normalize(path) == AppletFs.normalize(server.entryPath)
            appletJsonProblem(content, isManifest)?.let { throw IllegalArgumentException("$path was not changed: $it") }
        }
        server.fs.write(path, content.encodeToByteArray())
        return "File written"
    }

    @RpcMethod(name = "file_edit", description = "Replaces one exact, unique text fragment in a file; cheaper than rewriting the whole file")
    fun fileEdit(
        @RpcParam(name = "path", description = "File path") path: String,
        @RpcParam(name = "oldText", description = "Exact text to replace; must occur exactly once") oldText: String,
        @RpcParam(name = "newText", description = "Replacement text") newText: String
    ): String {
        val content = fileRead(path)
        val at = content.indexOf(oldText)
        require(oldText.isNotEmpty() && at >= 0) { "oldText not found in $path" }
        require(content.indexOf(oldText, at + 1) < 0) { "oldText occurs more than once in $path; include more context" }
        return fileWrite(path, content.replaceRange(at, at + oldText.length, newText))
    }

    @RpcMethod(name = "file_delete", description = "Deletes a file in the applet directory")
    fun fileDelete(
        @RpcParam(name = "path", description = "File path") path: String
    ): String = if (server.fs.delete(path)) "File deleted" else "File not found"

    @RpcMethod(name = "fs_status", description = "Lists uncommitted in-memory file changes (added/modified/deleted), like git status", readOnly = true)
    fun fsStatus(): JsonElement = buildJsonObject {
        overlay().status().forEach { (path, change) -> put(path, change) }
    }

    @RpcMethod(name = "fs_commit", description = "Writes all in-memory file changes to the applet folder on disk")
    fun fsCommit(): String = "Committed ${overlay().commit()} change(s)"

    @RpcMethod(name = "fs_discard", description = "Drops all in-memory file changes; call applet_reload to run the on-disk version again")
    fun fsDiscard(): String = "Discarded ${overlay().discard()} change(s)"

    private fun overlay(): OverlayFs = server.fs as? OverlayFs
        ?: throw IllegalStateException("No in-memory overlay: file writes go directly to disk")

    @RpcMethod(name = "layout_get", description = "Gets the current feature layout tree", readOnly = true)
    fun layoutGet(): JsonElement {
        val layout = applet.currentFeature.value?.layoutRoot?.value
        return if (layout != null) Json.encodeToJsonElement(layout) else JsonNull
    }

    @RpcMethod(name = "ui_state_get", description = "Gets the current feature layout tree", readOnly = true)
    fun uiStateGet(): JsonElement = layoutGet()

    @RpcMethod(name = "screenshot_take", description = "Takes a screenshot of the window", readOnly = true)
    suspend fun screenshotTake(): JsonElement {
        server.bringToForeground()
        delay(100)
        val base64Image = server.takeScreenshot()
        return buildJsonObject {
            put("type", "image")
            put("data", base64Image)
            put("mimeType", "image/png")
        }
    }

    @RpcMethod(name = "window_focus", description = "Brings the application window to foreground and requests focus")
    fun windowFocus(): JsonElement {
        val success = server.bringToForeground()
        return buildJsonObject {
            put("success", success)
            put("message", if (success) "Window brought to foreground" else "Window focus handler not available")
        }
    }

    @RpcMethod(
        name = "window_bring_to_foreground",
        description = "Brings the application window to foreground and restores it if minimized"
    )
    fun windowBringToForeground(): JsonElement = windowFocus()

    @RpcMethod(name = "window_resize", description = "Resizes the desktop application window to the given width and height")
    fun windowResize(
        @RpcParam(name = "width", description = "Window width in pixels") width: Int,
        @RpcParam(name = "height", description = "Window height in pixels") height: Int
    ): JsonElement {
        val success = server.resizeWindow(width, height)
        return buildJsonObject {
            put("success", success)
            put("width", width)
            put("height", height)
        }
    }

    @RpcMethod(name = "input_tap", description = "Performs a tap/click at window-relative coordinates (x, y) like ADB tap")
    fun inputTap(
        @RpcParam(name = "x", description = "X coordinate relative to window content area") x: Int,
        @RpcParam(name = "y", description = "Y coordinate relative to window content area") y: Int
    ): JsonElement {
        val success = server.tap(x, y)
        return buildJsonObject {
            put("success", success)
            put("x", x)
            put("y", y)
        }
    }

    @RpcMethod(
        name = "input_scroll",
        description = "Performs a mouse wheel scroll. Positive amount scrolls down, negative scrolls up."
    )
    fun inputScroll(
        @RpcParam(name = "amount", description = "Number of scroll notches (e.g. 3 to scroll down, -3 to scroll up)") amount: Int,
        @RpcParam(name = "x", description = "Optional X coordinate relative to window content area", required = false) x: Int? = null,
        @RpcParam(name = "y", description = "Optional Y coordinate relative to window content area", required = false) y: Int? = null
    ): JsonElement {
        val success = server.scroll(x, y, amount)
        return buildJsonObject {
            put("success", success)
            put("amount", amount)
        }
    }

    @RpcMethod(
        name = "input_drag",
        description = "Simulates a drag/swipe gesture from (startX, startY) to (endX, endY) like ADB swipe"
    )
    fun inputDrag(
        @RpcParam(name = "startX", description = "Starting X coordinate") startX: Int,
        @RpcParam(name = "startY", description = "Starting Y coordinate") startY: Int,
        @RpcParam(name = "endX", description = "Ending X coordinate") endX: Int,
        @RpcParam(name = "endY", description = "Ending Y coordinate") endY: Int,
        @RpcParam(name = "durationMs", description = "Duration of the drag in milliseconds (default 300)", required = false) durationMs: Long? = null
    ): JsonElement {
        val success = server.drag(startX, startY, endX, endY, durationMs ?: 300L)
        return buildJsonObject {
            put("success", success)
            put("startX", startX)
            put("startY", startY)
            put("endX", endX)
            put("endY", endY)
        }
    }

    @RpcMethod(name = "adb_shell_input", description = "Executes an adb shell input command")
    suspend fun adbShellInput(
        @RpcParam(name = "args", description = "Command arguments (e.g., 'tap 100 200')") args: String
    ): JsonElement {
        val cmd = listOf("adb", "shell", "input") + args.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val process = withContext(Dispatchers.IO) {
            ProcessBuilder(cmd).start()
        }
        val output = withContext(Dispatchers.IO) { process.inputStream.bufferedReader().readText() }
        val error = withContext(Dispatchers.IO) { process.errorStream.bufferedReader().readText() }
        return buildJsonObject {
            put("stdout", output)
            put("stderr", error)
        }
    }

    @RpcMethod(name = "modal_get", description = "Gets the currently active modal dialog, if any", readOnly = true)
    fun modalGet(): JsonElement {
        val active = applet.modalHost.activeModal.value
        return if (active is com.damn.aisuper.modal.ConfirmationRequest) {
            buildJsonObject {
                put("active", true)
                put("type", "confirmation")
                put("id", active.id)
                put("title", active.title)
                put("message", active.message)
                put("confirmText", active.confirmText)
                put("cancelText", active.cancelText)
                put("isDestructive", active.isDestructive)
            }
        } else {
            buildJsonObject { put("active", false) }
        }
    }

    @RpcMethod(name = "modal_respond", description = "Responds to the currently active modal dialog. A permission allowed this way counts until the applet restarts")
    fun modalRespond(
        @RpcParam(name = "confirm", description = "Whether to confirm (true) or cancel (false)") confirm: Boolean = true
    ): JsonElement {
        val handled = applet.modalHost.respondToActive(confirm, byUser = false)
        return buildJsonObject {
            put("success", handled)
            put("message", if (handled) "Responded to modal: $confirm" else "No active modal found")
        }
    }

    @RpcMethod(
        name = "modules_list",
        description = "Lists the modules of the current feature: what their functions do, their parameters, and which are sensitive or destructive",
        readOnly = true
    )
    fun modulesList(): JsonElement = buildJsonArray {
        applet.currentFeature.value?.moduleDescriptions().orEmpty().forEach { module ->
            add(JsonObject(module.toJson().filterKeys { it in listOf("name", "description", "methods") }))
        }
    }

    @RpcMethod(
        name = "module_call",
        description = "Calls a function of a module, see modules_list. A protected function opens the same permission dialog as for the applet"
    )
    suspend fun moduleCall(
        @RpcParam(name = "method", description = "Name as module.function") method: String,
        @RpcParam(name = "params", description = "Arguments by name", required = false) params: JsonObject? = null
    ): JsonElement {
        val permissions = applet.permissions ?: throw IllegalStateException("No applet is running")
        val surfaces = SurfaceRegistry()
        applet.currentFeature.value?.moduleSurfaces().orEmpty().forEach(surfaces::register)
        val context = RpcCallContext(caller = "harness", authorize = permissions::authorize)
        return when (val result = RpcRouter(surfaces).call(method, RpcParams.fromNullableObject(params), RpcScope.ALL, context)) {
            is RpcResult.Success -> result.data
            is RpcResult.Error -> throw IllegalStateException(result.message)
        }
    }

    /** The storage that the running feature, or one of its modules, sees. */
    private fun scriptStorage(persistent: Boolean?, module: String?): StateStorage =
        (applet.currentFeature.value ?: throw IllegalStateException("No feature is running")).storage(persistent == true, module)

    private fun filterLogs(tagFilter: String?): List<LogEntry> {
        val all = logBuffer.entries
        return if (tagFilter != null) all.filter { it.tag.contains(tagFilter, ignoreCase = true) } else all
    }

    companion object {
        fun formatLogEntries(entries: List<LogEntry>): JsonElement = buildJsonObject {
            put("content", buildJsonArray {
                entries.forEach { log ->
                    add(buildJsonObject {
                        put("level", log.level.name)
                        put("tag", log.tag)
                        put("message", log.message)
                        put("timestamp", log.timestamp)
                        log.throwable?.let { put("throwable", it.toString()) }
                    })
                }
            })
        }
    }
}
