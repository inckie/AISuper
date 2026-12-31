package com.damn.aisuper.harness

import com.damn.aisuper.modules.MockRegistry
import com.damn.aisuper.rpc.ReflectiveRpcSurface
import com.damn.aisuper.rpc.RpcCallContext
import com.damn.aisuper.rpc.RpcParams
import com.damn.aisuper.rpc.RpcResult
import com.damn.aisuper.rpc.RpcRouter
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import com.damn.aisuper.util.Logger
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.request.receive
import io.ktor.server.response.*
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

@Serializable
data class McpRequest(
    val jsonrpc: String = "2.0",
    val id: JsonElement? = null,
    val method: String,
    val params: JsonObject = JsonObject(emptyMap())
)

@Serializable
data class McpResponse(
    val jsonrpc: String = "2.0",
    val id: JsonElement? = null,
    val result: JsonElement? = null,
    val error: McpError? = null
)

@Serializable
data class McpError(
    val code: Int,
    val message: String,
    val data: JsonElement? = null
)

/**
 * MCP Server Implementation for AISuper.
 *
 * @wk-id mcp-server
 * @wk-tags kotlin, mcp, server
 * @wk-categories ai-harness-skill
 *
 * Exposes the AISuper runtime to an AI agent via the MCP protocol. Every HTTP request needs the [token],
 * because applets are untrusted and can send requests to 127.0.0.1 too.
 */
class McpServer(
    private val applet: Applet,
    private val port: Int = 8081,
    private val logBuffer: LogBufferSink,
    /** Applet files exposed to `file_*` tools; an [OverlayFs] enables `fs_status`/`fs_commit`/`fs_discard`. */
    val fs: AppletFs,
    /** Manifest path that `applet_reload` loads. */
    val entryPath: String = "applet.json",
    /** Adds the `mock_*` tools. Leave it out in a release build. */
    allowMocks: Boolean = false,
    /** Clients send it as `?token=` or as a bearer token. Never give it to the applet. */
    private val token: String = newToken()
) {
    init {
        require(token.isNotBlank()) { "The MCP token is empty" }
    }

    private var windowFocusHandler: (() -> Unit)? = null
    private var windowResizeHandler: ((Int, Int) -> Unit)? = null
    private var windowTapHandler: ((Int, Int) -> Unit)? = null
    private var windowScrollHandler: ((Int?, Int?, Int) -> Unit)? = null
    private var windowDragHandler: ((Int, Int, Int, Int, Long) -> Unit)? = null
    private var screenshotProvider: (() -> String)? = null

    fun setScreenshotProvider(provider: () -> String) {
        this.screenshotProvider = provider
    }

    fun setWindowFocusHandler(handler: () -> Unit) {
        windowFocusHandler = handler
    }

    fun setWindowResizeHandler(handler: (Int, Int) -> Unit) {
        windowResizeHandler = handler
    }

    fun setWindowTapHandler(handler: (Int, Int) -> Unit) {
        windowTapHandler = handler
    }

    fun setWindowScrollHandler(handler: (Int?, Int?, Int) -> Unit) {
        windowScrollHandler = handler
    }

    fun setWindowDragHandler(handler: (Int, Int, Int, Int, Long) -> Unit) {
        windowDragHandler = handler
    }

    fun bringToForeground(): Boolean {
        val handler = windowFocusHandler
        return if (handler != null) {
            try {
                handler.invoke()
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun resizeWindow(width: Int, height: Int): Boolean {
        val handler = windowResizeHandler
        return if (handler != null) {
            try {
                handler.invoke(width, height)
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun tap(x: Int, y: Int): Boolean {
        val handler = windowTapHandler
        return if (handler != null) {
            try {
                handler.invoke(x, y)
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun scroll(x: Int?, y: Int?, amount: Int): Boolean {
        val handler = windowScrollHandler
        return if (handler != null) {
            try {
                handler.invoke(x, y, amount)
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun drag(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean {
        val handler = windowDragHandler
        return if (handler != null) {
            try {
                handler.invoke(startX, startY, endX, endY, durationMs)
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    private val scope = CoroutineScope(Dispatchers.Default)
    private val sessions = ConcurrentHashMap<String, Channel<JsonObject>>()

    private val harnessSurface = ReflectiveRpcSurface(
        HarnessSurface(applet = applet, scope = scope, logBuffer = logBuffer, server = this)
    )
    private val mockSurface = if (allowMocks) ReflectiveRpcSurface(MockSurface(MockRegistry().also { applet.mocks = it }) {
        val manifest = applet.currentManifest.value
        listOfNotNull(manifest?.modules).plus(manifest?.features?.values.orEmpty().map { it.modules })
            .flatten().filter { it.type == "jsModule" }.map { it.name }.toSet()
    }) else null
    private val toolSurfaces = listOfNotNull(harnessSurface, mockSurface)
    private val rpcRegistry = SurfaceRegistry().apply { toolSurfaces.forEach(::register) }
    private val rpcRouter = RpcRouter(rpcRegistry)

    private var engine: io.ktor.server.engine.EmbeddedServer<*, *>? = null

    /** True while the HTTP endpoint is up; the tools also work in-process without it (see [handleCallTool]). */
    val isRunning: Boolean get() = engine != null

    fun stopHttp() {
        engine?.stop(100, 500)
        engine = null
    }

    fun stop() {
        stopHttp()
        scope.cancel()
    }

    fun start() {
        val server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(ContentNegotiation) {
                json(Json {
                    encodeDefaults = false
                    ignoreUnknownKeys = true
                    isLenient = true
                })
            }
            install(CORS) {
                anyHost()
                allowHeader(HttpHeaders.ContentType)
                allowHeader("Mcp-Session-Id")
                allowHeader(HttpHeaders.Authorization)
                allowMethod(HttpMethod.Options)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Get)
            }
            intercept(ApplicationCallPipeline.Call) { // after CORS, which answers the question of a browser, and before the routes
                val given = call.request.queryParameters["token"]
                    ?: call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
                if (!MessageDigest.isEqual(given.orEmpty().toByteArray(), token.toByteArray())) {
                    call.respondText("Wrong or missing token. Use the full URL that AISuper shows.", status = HttpStatusCode.Unauthorized)
                    finish()
                }
            }
            routing {
                // SSE Endpoint for standard MCP
                suspend fun handleSse(call: io.ktor.server.application.ApplicationCall) {
                    val sessionId = UUID.randomUUID().toString()
                    val channel = Channel<JsonObject>(Channel.UNLIMITED)
                    sessions[sessionId] = channel

                    Logger.i("MCP") { "New SSE session established: $sessionId" }
                    call.response.cacheControl(CacheControl.NoCache(null))

                    try {
                        call.respondTextWriter(contentType = ContentType.Text.EventStream) {
                            write("event: endpoint\n")
                            write("data: http://127.0.0.1:$port/mcp?sessionId=$sessionId&token=${token.encodeURLParameter()}\n\n")
                            flush()

                            for (message in channel) {
                                write("event: message\n")
                                write("data: ${message.toString()}\n\n")
                                flush()
                            }
                        }
                    } finally {
                        sessions.remove(sessionId)
                        Logger.i("MCP") { "SSE session closed: $sessionId" }
                    }
                }

                // SSE Endpoint for standard MCP (supports /sse and /mcp/sse)
                get("/sse") { handleSse(call) }
                get("/mcp/sse") { handleSse(call) }

                post("/mcp") {
                    try {
                        val sessionId = call.request.queryParameters["sessionId"]
                        val request = call.receive<McpRequest>()
                        Logger.d("MCP") { "Received request: ${request.method} (Session: $sessionId)" }
                        
                        if (request.id == null) {
                            // Notification
                            handleNotification(request)
                            call.respond(HttpStatusCode.Accepted, "")
                        } else {
                            // Request
                            val response = try {
                                val result = handleRequest(request)
                                createResponse(request.id, result = result)
                            } catch (e: Exception) {
                                Logger.e("MCP", throwable = e) { "Error handling ${request.method}: ${e.message}" }
                                createResponse(request.id, error = McpError(-32603, e.message ?: "Internal error"))
                            }

                            if (sessionId != null && sessions.containsKey(sessionId)) {
                                sessions[sessionId]?.send(response)
                                call.respond(HttpStatusCode.Accepted, "")
                            } else {
                                call.respond(response)
                            }
                        }
                    } catch (e: Exception) {
                        Logger.e("MCP", throwable = e) { "Critical error in POST /mcp: ${e.message}" }
                        call.respond(HttpStatusCode.BadRequest, e.message ?: "Invalid request")
                    }
                }

                get("/mcp/tools") {
                    call.respond(createResponse(JsonPrimitive("list"), result = handleListTools()))
                }

                get("/mcp/logs") {
                    val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 100
                    val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0
                    val tagFilter = call.request.queryParameters["tagFilter"]
                    val result = handleLogsGet(limit, offset, tagFilter)
                    call.respond(createResponse(JsonPrimitive("logs"), result = result))
                }

                // Unified JSON-RPC 2.0 & discovery endpoints backed by packages/rpc-core
                get("/api/rpc/discover") {
                    call.respond(rpcRegistry.toDiscoveryJson(mcpEnabled = true, baseUrl = "http://127.0.0.1:$port"))
                }

                post("/api/rpc") {
                    val raw = call.receive<String>()
                    val resp = rpcRouter.handleJsonRpc(
                        rawMessage = raw,
                        context = RpcCallContext(caller = "harness-http", transport = "http")
                    )
                    call.respondText(resp ?: "", ContentType.Application.Json)
                }
            }
        }
        
        server.start(wait = false)
        engine = server
        
        scope.launch {
            try {
                delay(500.milliseconds)
                // Without the token: the applet must not get it.
                applet.updateValue("mcp_url", JsonPrimitive("http://127.0.0.1:$port/sse"))
                Logger.i("Harness") { "MCP Server started on http://0.0.0.0:$port/sse" }
            } catch (e: Exception) {
                Logger.e("Harness", throwable = e) { "Error during server post-startup: ${e.message}" }
            }
        }
    }

    private suspend fun handleRequest(request: McpRequest): JsonElement {
        return when (request.method) {
            "initialize" -> handleInitialize()
            "tools/list" -> handleListTools()
            "tools/call" -> handleCallTool(request.params)
            "resources/list" -> handleListResources()
            "resources/read" -> handleReadResource(request.params)
            "prompts/list" -> buildJsonObject { put("prompts", buildJsonArray { }) }
            "logging/setLevel" -> JsonPrimitive("ok")
            else -> throw IllegalArgumentException("Unknown method: ${request.method}")
        }
    }

    private fun handleNotification(request: McpRequest) {
        when (request.method) {
            "notifications/initialized" -> Logger.i("MCP") { "Client successfully initialized" }
            "notifications/cancelled" -> Logger.d("MCP") { "Request cancelled by client" }
        }
    }

    private fun createResponse(id: JsonElement?, result: JsonElement? = null, error: McpError? = null): JsonObject {
        return buildJsonObject {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id)
            if (error != null) {
                put("error", buildJsonObject {
                    put("code", error.code)
                    put("message", error.message)
                    error.data?.let { put("data", it) }
                })
            } else {
                put("result", result ?: JsonNull)
            }
        }
    }

    private fun handleInitialize(): JsonElement {
        return buildJsonObject {
            put("protocolVersion", "2024-11-05")
            put("capabilities", buildJsonObject {
                put("tools", buildJsonObject {
                    put("listChanged", true)
                })
                put("resources", buildJsonObject {
                    put("listChanged", false)
                    put("subscribe", false)
                })
                put("logging", buildJsonObject {})
            })
            put("serverInfo", buildJsonObject {
                put("name", "aisuper-harness")
                put("version", "1.0.0")
            })
        }
    }

    fun handleListTools(): JsonObject {
        val methods = toolSurfaces.flatMap { it.descriptor().methods }.filter { it.exposeInMcp }
        return buildJsonObject {
            put("tools", buildJsonArray {
                methods.forEach { method ->
                    add(buildJsonObject {
                        put("name", method.name)
                        put("description", method.description)
                        put("inputSchema", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                method.parameters.forEach { param ->
                                    put(param.name, param.toJsonSchema())
                                }
                            })
                            put("required", buildJsonArray {
                                method.parameters.filter { it.required }.forEach { add(it.name) }
                            })
                        })
                    })
                }
            })
        }
    }

    suspend fun handleCallTool(params: JsonObject): JsonObject {
        val name = params["name"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Missing tool name")
        val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())

        val surface = toolSurfaces.find { surface -> surface.descriptor().methods.any { it.name == name } } ?: harnessSurface
        val qualified = if (name.contains('.')) name else "${surface.name}.$name"
        val rpcResult = rpcRouter.call(
            method = qualified,
            params = RpcParams.Named(args),
            context = RpcCallContext.MCP
        )
        val result = when (rpcResult) {
            is RpcResult.Success -> rpcResult.data
            is RpcResult.Error -> throw IllegalArgumentException(rpcResult.message)
        }

        return buildJsonObject {
            put("content", buildJsonArray {
                if (result is JsonObject && result.containsKey("type") && result.containsKey("data") && result["type"]?.let { (it as? JsonPrimitive)?.content } == "image") {
                    add(result)
                } else {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", (result as? JsonPrimitive)?.takeIf { it.isString }?.content ?: result.toString())
                    })
                }
            })
        }
    }

    suspend fun takeScreenshot(): String {
        val provider = screenshotProvider ?: throw UnsupportedOperationException("Screenshots are not supported on this platform")
        return withContext(Dispatchers.IO) { provider() }
    }

    private fun handleListResources(): JsonElement {
        return buildJsonObject {
            put("resources", buildJsonArray {
                add(buildJsonObject {
                    put("uri", "screenshot://current")
                    put("name", "Current Screenshot")
                    put("description", "A real-time screenshot of the current window")
                    put("mimeType", "image/png")
                })
            })
        }
    }

    private suspend fun handleReadResource(params: JsonObject): JsonElement {
        val uri = params["uri"]?.let { (it as? JsonPrimitive)?.content }
            ?: throw IllegalArgumentException("Missing uri")

        if (uri == "screenshot://current") {
            val base64Image = takeScreenshot()
            return buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("uri", uri)
                        put("mimeType", "image/png")
                        put("blob", base64Image)
                    })
                })
            }
        }

        throw IllegalArgumentException("Unknown resource: $uri")
    }

    fun handleLogsGet(limit: Int, offset: Int, tagFilter: String?): JsonElement {
        val allLogs = logBuffer.entries
        val filtered = if (tagFilter != null) {
            allLogs.filter { it.tag.contains(tagFilter, ignoreCase = true) }
        } else {
            allLogs
        }

        val resultLogs = filtered.drop(offset).take(limit)

        return HarnessSurface.formatLogEntries(resultLogs)
    }

    companion object {
        /** 122 random bits from a [java.security.SecureRandom]. */
        fun newToken(): String = UUID.randomUUID().toString()
    }
}
