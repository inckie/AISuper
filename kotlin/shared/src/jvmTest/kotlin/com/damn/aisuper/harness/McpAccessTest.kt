package com.damn.aisuper.harness

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.permissions.MemoryPermissionStore
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real server, real applet, real HTTP: applets stay out, clients with the token get in. */
class McpAccessTest {
    private val port = ServerSocket(0).use { it.localPort }
    private val base = "http://127.0.0.1:$port"
    private val list = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
    private val files = mapOf(
        "applet.json" to """{"id":"t","name":"T","entryFeature":"main","features":{"main":{"layout":"layout.json","script":"main.js","modules":[
            {"type":"http","name":"net"},{"type":"mcpHttp","name":"harness","config":{"url":"$base/mcp"}}]}}}""",
        "layout.json" to """{"layout":{"type":"Text","id":"out"}}""",
        "main.js" to """
            async function request(method, path, body) {
                setValue("out", JSON.parse(await httpRequestRaw(method, "$base" + path, body, { "Content-Type": "application/json" })).status);
            }
            async function viaMcpModule() { setValue("out", (await mcpListTools()).length); }"""
    )
    private val applet = Applet({ createAppJSEngine("test") }, { files.getValue(it).encodeToByteArray() }, permissionStore = MemoryPermissionStore())
    private val server = McpServer(applet, port, LogBufferSink(), DirFs(File(".")), token = "s3cret token")

    @AfterTest
    fun stop() {
        server.stop()
        applet.close()
    }

    private suspend fun fromApplet(action: String, vararg args: String): String? {
        applet.updateValue("out", JsonPrimitive(""))
        applet.handleAction(action, args.map(::JsonPrimitive))
        return applet.currentFeature.value!!.values.first { it["out"]?.jsonPrimitive?.contentOrNull?.isNotEmpty() == true }["out"]!!.jsonPrimitive.contentOrNull
    }

    @Test
    fun anAppletCannotUseTheServer() = runBlocking {
        applet.loadApplet("applet.json")
        server.start()
        withTimeout(20_000) {
            // The server gives the applet its address 500 ms after the start; that must not give the token away.
            val address = applet.currentFeature.value!!.values.first { "mcp_url" in it }["mcp_url"]!!.jsonPrimitive.content
            assertEquals("$base/sse", address)

            for ((method, path) in listOf("POST" to "/mcp", "GET" to "/mcp/tools", "GET" to "/mcp/logs", "GET" to "/api/rpc/discover", "POST" to "/api/rpc", "POST" to "/mcp?token=guess"))
                assertEquals("401", fromApplet("request", method, path, if (method == "POST") list else ""), "$method $path")
            assertEquals("0", fromApplet("viaMcpModule"))
        }
    }

    private val client = HttpClient.newHttpClient()

    private fun request(path: String, configure: HttpRequest.Builder.() -> HttpRequest.Builder): HttpResponse<String> =
        client.send(HttpRequest.newBuilder(URI(base + path)).configure().build(), HttpResponse.BodyHandlers.ofString())

    private fun HttpRequest.Builder.postList() =
        header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(list))

    @Test
    fun aClientWithTheTokenCanUseIt() = runBlocking {
        server.start()
        for (path in listOf("/mcp?token=s3cret%20token", "/mcp?token=s3cret+token"))
            assertTrue("applet_reload" in request(path) { postList() }.body(), path)
        assertTrue("applet_reload" in request("/mcp") { postList().header("Authorization", "Bearer s3cret token") }.body())
        assertEquals(401, request("/mcp") { postList().header("Authorization", "Bearer guess") }.statusCode())

        // A browser asks first, without the token.
        val preflight = request("/mcp") {
            method("OPTIONS", HttpRequest.BodyPublishers.noBody()).header("Origin", "http://client.test")
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "authorization, content-type")
        }
        assertEquals(200, preflight.statusCode())
    }

    /** An SSE client gets the address for its messages from the server. */
    @Test
    fun theSseSessionWorksWithTheAddressItGets() {
        server.start()
        val stream = client.send(HttpRequest.newBuilder(URI("$base/sse?token=s3cret%20token")).build(), HttpResponse.BodyHandlers.ofInputStream())
        stream.body().bufferedReader().use { events ->
            fun data() = generateSequence { events.readLine() }.first { it.startsWith("data: ") }.removePrefix("data: ")
            val messages = data().removePrefix(base)
            assertEquals(202, request(messages) { postList() }.statusCode())
            assertTrue("applet_reload" in data())
        }
    }
}
