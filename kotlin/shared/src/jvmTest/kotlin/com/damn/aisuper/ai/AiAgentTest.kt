package com.damn.aisuper.ai

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.harness.AppletPackaging
import com.damn.aisuper.harness.DirFs
import com.damn.aisuper.harness.McpServer
import com.damn.aisuper.harness.OverlayFs
import com.damn.aisuper.harness.appletJsonProblem
import com.damn.aisuper.permissions.MemoryPermissionStore
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import com.damn.aisuper.util.Logger
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiAgentTest {
    private fun call(id: String, name: String, args: String) =
        """{"choices":[{"message":{"role":"assistant","tool_calls":[{"id":"$id","type":"function","extra_content":{"google":{"thought_signature":"sig-$id"}},"function":{"name":"$name","arguments":${JsonPrimitive(args)}}}]}}]}"""

    /** Runs one request against a scripted provider; returns the request bodies it received. */
    private fun run(isNew: Boolean, replies: List<Pair<HttpStatusCode, String>>, check: (AiAgent, File) -> Unit): List<JsonObject> {
        val dir = createTempDirectory().toFile()
        val requests = mutableListOf<JsonObject>()
        val http = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            routing {
                post("/v1/chat/completions") {
                    assertEquals("Bearer secret", call.request.header("Authorization"))
                    requests += Json.parseToJsonElement(call.receiveText()).jsonObject
                    val (status, body) = replies[requests.size - 1]
                    call.respondText(body, ContentType.Application.Json, status)
                }
            }
        }.start(wait = false)
        val logs = LogBufferSink().also { Logger.addSink(it) }
        try {
            val folder = File(dir, AppletPackaging(DirFs(dir)).create("Test"))
            File(folder, "files/private.json").writeText("do-not-send") // not part of the manifest
            val overlay = OverlayFs(DirFs(folder))
            val applet = Applet({ createAppJSEngine("test") }, overlay, permissionStore = MemoryPermissionStore())
            val agent = AiAgent(McpServer(applet, logBuffer = logs, fs = overlay), overlay, logs, isNew, listOf("doc.md")) { "docs" }
            runBlocking {
                val port = http.engine.resolvedConnectors().first().port
                agent.send("make it", AiProvider("Fake", "http://127.0.0.1:$port/v1/", "secret", "m"))
            }
            check(agent, folder)
        } finally {
            Logger.removeSink(logs)
            http.stop(0, 0)
            dir.deleteRecursively()
        }
        return requests
    }

    private fun JsonObject.toolResults() = this["messages"]!!.jsonArray.map { it.jsonObject }
        .filter { it["role"]!!.jsonPrimitive.content == "tool" }.map { it["content"]!!.jsonPrimitive.content }

    private fun JsonObject.toolNames() = this["tools"]!!.jsonArray
        .map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }

    @Test
    fun editsRunInMemoryAndSignaturesAreEchoed() {
        val nested = """{"layout":{"type":"Column","isScrollable":true,"children":[{"type":"Column","isScrollable":true}]}}"""
        val requests = run(
            isNew = false,
            replies = listOf(
                HttpStatusCode.TooManyRequests to """[{"error":{"message":"slow down","details":[{"retryDelay":"0.5s"}]}}]""",
                HttpStatusCode.OK to call("1", "file_write", """{"path":"files/main_script.js","content":"function initialize() { nope(); }"}"""),
                HttpStatusCode.OK to call("2", "applet_reload", "{}"),
                HttpStatusCode.OK to call("3", "file_write", """{"path":"files/main_layout.json","content":${JsonPrimitive(nested)}}"""),
                HttpStatusCode.OK to call("4", "file_edit", """{"path":"files/main_script.js","oldText":"nope()","newText":"setValue('message', 'hi')"}"""),
                HttpStatusCode.OK to call("5", "applet_reload", "{}"),
                HttpStatusCode.OK to call("6", "fs_commit", "{}"),
                HttpStatusCode.OK to """{"choices":[{"message":{"role":"assistant","content":"Done"}}]}"""
            )
        ) { agent, folder ->
            assertEquals(AiMessage(AiMessage.Role.ASSISTANT, "Done"), agent.messages.value.last())
            assertNull(agent.status.value)
            assertEquals(mapOf("files/main_script.js" to "modified"), agent.overlay.status())
            assertTrue("setValue('message', 'hi')" in agent.overlay.read("files/main_script.js")!!.decodeToString())
            assertTrue("New applet" in File(folder, "files/main_script.js").readText()) // disk untouched
        }
        assertTrue("sig-1" in requests[2].toString())
        val firstUserMessage = requests[0]["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue("=== files/main_script.js ===" in firstUserMessage && "private.json" in firstUserMessage)
        assertTrue("do-not-send" !in requests.last().toString())
        val results = requests.last().toolResults()
        assertTrue("nope" in results[1], results[1])
        assertTrue("was not changed" in results[2], results[2])
        assertTrue("No errors" in results[4], results[4])
        assertTrue("unknown tool" in results[5], results[5])
        assertTrue(requests[0].toolNames().none { it in setOf("fs_commit", "values_get", "storage_get", "adb_shell_input") })
        assertTrue("docs_read" in requests[0].toolNames())
    }

    @Test
    fun layoutsThatHideWidgetsAreRejected() {
        fun row(vararg children: String) = """{"layout":{"type":"Row","children":[${children.joinToString(",")}]}}"""
        val full = """{"type":"Button","text":"A","fillMaxWidth":true}"""
        val weighted = """{"type":"Button","text":"B","weight":1}"""
        val plain = """{"type":"Text","text":"C"}"""
        assertTrue("invisible" in appletJsonProblem(row(full, plain)).orEmpty())
        assertTrue("invisible" in appletJsonProblem(row(weighted, full)).orEmpty())
        for (fine in listOf(row(full), row(plain, full), row(weighted, weighted, plain))) assertNull(appletJsonProblem(fine))
        assertTrue("cannot load" in appletJsonProblem("""{"layout":{"type":"Nope"}}""").orEmpty())
        for (file in File("../../.agents/sample-applets").walk().filter { it.extension == "json" })
            assertNull(appletJsonProblem(file.readText(), file.name == "applet.json"), file.path)
    }

    /** External agents call the tools without [AiAgent], and must hear about the same mistakes. */
    @Test
    fun mcpToolsRefuseLayoutsThePlatformCannotShow() {
        val dir = createTempDirectory().toFile()
        try {
            val folder = File(dir, AppletPackaging(DirFs(dir)).create("Test"))
            val fs = DirFs(folder)
            val server = McpServer(Applet({ createAppJSEngine("test") }, OverlayFs(fs), permissionStore = MemoryPermissionStore()), logBuffer = LogBufferSink(), fs = fs)
            fun write(path: String, content: String) = runCatching {
                runBlocking {
                    server.handleCallTool(JsonObject(mapOf(
                        "name" to JsonPrimitive("file_write"),
                        "arguments" to JsonObject(mapOf("path" to JsonPrimitive(path), "content" to JsonPrimitive(content)))
                    )))
                }
            }.exceptionOrNull()?.message
            val layout = File(folder, "files/main_layout.json")
            val before = layout.readText()
            for (bad in listOf("""{"type":"Nope"}""", """{"type":"Column","children":[{"type":"Text","text":42}]}""")) {
                val content = """{"layout":$bad}"""
                val error = write("files/main_layout.json", content).orEmpty()
                assertTrue(appletJsonProblem(content)!! in error, error)
                assertEquals(before, layout.readText())
            }
            assertNull(write("files/notes.txt", "{not json"))
            assertEquals("{not json", File(folder, "files/notes.txt").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun batchedStepsAreSavedWhenDone() {
        val batch = """{"choices":[{"message":{"role":"assistant","tool_calls":[""" + listOf(
            "file_write" to """{"path":"files/main_script.js","content":"function initialize() {}"}""",
            "applet_reload" to "{}"
        ).joinToString(",") { (name, args) ->
            """{"id":"$name","type":"function","function":{"name":"$name","arguments":${JsonPrimitive(args)}}}"""
        } + "]}}]}"
        val requests = run(true, listOf(
            HttpStatusCode.OK to batch,
            HttpStatusCode.OK to """{"choices":[{"message":{"role":"assistant","content":"Done"}}]}"""
        )) { agent, folder ->
            assertEquals("function initialize() {}", File(folder, "files/main_script.js").readText())
            assertEquals(0, agent.overlay.changeCount())
        }
        assertEquals(2, requests.size)
    }

    @Test
    fun dailyLimitIsNotRetried() {
        val body = """[{"error":{"message":"You exceeded your current quota. limit: 20, model: m, description: Generate content requests per day limit exceeded","details":[{"retryDelay":"22573s"}]}}]"""
        val requests = run(false, listOf(HttpStatusCode.TooManyRequests to body)) { agent, _ ->
            val text = agent.messages.value.last().text
            assertTrue(text.startsWith("Daily limit for m reached (20 requests). It resets around "), text)
        }
        assertEquals(1, requests.size)
    }

    @Test
    fun brokenAppletIsReportedAndNotSaved() {
        val requests = run(
            isNew = true,
            replies = listOf(
                HttpStatusCode.OK to call("1", "file_write", """{"path":"applet.json","content":"{\"id\":\"x\"}"}"""),
                HttpStatusCode.OK to call("1b", "file_delete", """{"path":"files/main_script.js"}"""),
                HttpStatusCode.OK to call("2", "applet_reload", "{}"),
                HttpStatusCode.OK to call("3", "fs_commit", "{}"),
                HttpStatusCode.BadRequest to """{"error":{"message":"nope"}}"""
            )
        ) { agent, folder ->
            assertEquals(AiMessage(AiMessage.Role.ERROR, "HTTP 400: nope"), agent.messages.value.last())
            assertTrue("entryFeature" in File(folder, "applet.json").readText())
            assertTrue(File(folder, "files/main_script.js").exists())
            assertEquals(1, agent.overlay.changeCount())
        }
        val results = requests.last().toolResults()
        assertTrue("cannot load" in results[0], results[0])
        assertTrue("Errors" in results[2], results[2])
        assertTrue("not saved" in results[3], results[3]) // tools survive a failed reload
        assertNotNull(requests[0].toolNames().find { it == "action_send" })
    }

    /** The tools must see what the scripts see: the same keys, and no data of other applets. */
    @Test
    fun storageToolsShareTheStorageOfTheScript() {
        val files = mapOf(
            "applet.json" to """{"id":"t","name":"T","entryFeature":"main","features":{"main":{"layout":"l.json","script":"m.js"}}}""",
            "l.json" to """{"layout":{"type":"Column"}}""",
            "m.js" to """
                async function initialize() {
                    await storagePut("applet", "text", "from script");
                    await storagePutObject("feature", "object", { a: 1 });
                }
                async function read() {
                    setValue("text", await storageGet("applet", "text"));
                    setValue("object", await storageGetObject("feature", "object"));
                }"""
        )
        val applet = Applet({ createAppJSEngine("test") }, { files.getValue(it).encodeToByteArray() }, permissionStore = MemoryPermissionStore())
        val server = McpServer(applet, logBuffer = LogBufferSink(), fs = DirFs(File(".")))
        fun tool(name: String, args: String) = runBlocking {
            server.handleCallTool(JsonObject(mapOf("name" to JsonPrimitive(name), "arguments" to Json.parseToJsonElement(args)))).toString()
        }
        runBlocking { applet.loadApplet("applet.json") }

        assertTrue("from script" in tool("storage_get", """{"scope":"applet","key":"text"}"""))
        assertTrue("a" in tool("storage_get", """{"scope":"feature","key":"object"}"""))

        tool("storage_set", """{"scope":"applet","key":"text","value":"from tool"}""")
        tool("storage_set", """{"scope":"feature","key":"object","value":{"b":2}}""")
        runBlocking { applet.handleAction("read") }
        val values = applet.currentFeature.value!!.values.value
        assertEquals(JsonPrimitive("from tool"), values["text"])
        assertEquals("""{"b":2}""", values["object"].toString())

        tool("storage_set", """{"scope":"module","key":"k","value":"v","module":"one"}""")
        assertTrue("\"v\"" !in tool("storage_get", """{"scope":"module","key":"k","module":"two"}"""))

        for (scope in listOf("aplet", "persistent", "")) {
            val error = runCatching { tool("storage_set", """{"scope":"$scope","key":"text","value":"lost"}""") }.exceptionOrNull()
            assertTrue("applet, feature, module, module.global" in error?.message.orEmpty(), "$scope: $error")
        }
        assertTrue("from tool" in tool("storage_get", """{"scope":"applet","key":"text"}"""))
        assertTrue(runCatching { tool("storage_get", """{"scope":"module","key":"k"}""") }.isFailure)
    }

    @Test
    fun toolListDescribesScopesAndLists() {
        val tools = McpServer(Applet({ createAppJSEngine("test") }, { error("unused") }, permissionStore = MemoryPermissionStore()), logBuffer = LogBufferSink(), fs = DirFs(File(".")))
            .handleListTools()["tools"]!!.jsonArray.associate { it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["inputSchema"]!!.jsonObject["properties"]!!.jsonObject }
        assertEquals("""["applet","feature","module","module.global"]""", tools["storage_set"]!!["scope"]!!.jsonObject["enum"].toString())
        assertEquals("""{"type":"string"}""", tools["action_send"]!!["args"]!!.jsonObject["items"].toString())
    }
}
