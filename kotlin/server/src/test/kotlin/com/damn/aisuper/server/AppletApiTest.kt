package com.damn.aisuper.server

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.headless.HeadlessSessionManager
import com.damn.aisuper.headless.HeadlessSessionSnapshot
import com.damn.aisuper.headless.RemoteAppletClient
import com.damn.aisuper.permissions.Grant
import com.damn.aisuper.permissions.MemoryPermissionStore
import com.damn.aisuper.runtime.Applet
import io.ktor.client.plugins.ClientRequestException
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Starts the real server on a free port and talks to it over HTTP. */
class AppletApiTest {
    private val permissions = MemoryPermissionStore()
    private val files = mapOf(
        "applet.json" to """{"id":"t","name":"T","entryFeature":"main","defaultStyle":"s",
            "styles":{"s":{"name":"S","file":"style.json"}},
            "features":{"main":{"layout":"layout.json","script":"main.js"},"ask":{"layout":"layout.json","script":"ask.js"}}}""",
        "ask.json" to """{"id":"t2","name":"T","entryFeature":"ask",
            "features":{"ask":{"layout":"layout.json","script":"ask.js"}}}""",
        "style.json" to """{"tokens":{"accentColor":"#80112233"}}""",
        "layout.json" to """{"layout":{"type":"Column","children":[
            {"type":"Text","id":"out"},{"type":"Slider","id":"volume"},{"type":"Button","text":"Delete","action":"ask"}]}}""",
        "main.js" to """
            function initialize() { setValue("out", "-"); }
            async function ask() {
                var ok = await confirm({ title: "Delete?", message: "Sure?", confirmText: "OK", cancelText: "Cancel", isDestructive: true });
                setValue("out", ok === true ? "deleted" : ok === false ? "kept" : "odd");
            }""",
        "geo.json" to """{"id":"g","name":"Map","entryFeature":"geo",
            "features":{"geo":{"layout":"layout.json","script":"geo.js","modules":[{"type":"geolocation","name":"geo"}]}}}""",
        "geo.js" to """async function initialize() { setValue("out", await geoRequestPermission()); }""",
        "ask.js" to """async function initialize() { setValue("out", (await confirm("Start?")) ? "started" : "stopped"); }""",
    )

    @Test
    fun yesAndNoReachTheScript() = withServer { client ->
        val id = client.createSession("applet.json").id
        for ((answer, result) in listOf(true to "deleted", false to "kept")) {
            val modal = assertNotNull(client.sendAction(id, "ask").modal)
            assertEquals("Delete?", modal.title)
            assertEquals(modal, client.events(id).first { it.modal != null }.modal)

            assertNull(client.respondModal(id, modal.id, answer).modal)
            client.events(id).first { it.values["out"] == JsonPrimitive(result) }
        }
    }

    @Test
    fun anAnswerToAnotherDialogIsRefused() = withServer { client ->
        val id = client.createSession("applet.json").id
        val modal = assertNotNull(client.sendAction(id, "ask").modal)

        val refused = assertFailsWith<ClientRequestException> { client.respondModal(id, "modal_confirm_0", true) }
        assertEquals(409, refused.response.status.value)

        val state = client.getSessionState(id)
        assertEquals(modal, state.modal)
        assertEquals(JsonPrimitive("-"), state.values["out"])
    }

    @Test
    fun aDialogWhileTheAppletStartsReachesTheClient() = withServer { client ->
        val created = client.createSession("ask.json")
        client.respondModal(created.id, assertNotNull(created.state.modal).id, true)
        client.events(created.id).first { it.values["out"] == JsonPrimitive("started") }
    }

    @Test
    fun aPermissionIsAskedInADialogAndCanBeChangedLater() = withServer { client ->
        val created = client.createSession("geo.json")
        val dialog = assertNotNull(created.state.modal)
        assertEquals("\"Map\" wants to use your location.", dialog.message)
        client.respondModal(created.id, dialog.id, true)
        client.events(created.id).first { it.values["out"] == JsonPrimitive(true) }

        assertEquals(Grant.ALLOW, client.permissions().single().permissions.single().grant)
        assertEquals(Grant.DENY, client.setPermission("g", "location", Grant.DENY).single().permissions.single().grant)
        assertEquals(JsonPrimitive(false), client.createSession("geo.json").state.values["out"])
    }

    /** The web client is checked against the same file in client-react/tests. */
    @Test
    fun theRecordedMessageIsWhatTheServerSends() = withServer { client ->
        val recorded = File("../../packages/applet-web-runtime/tests/session-message.json").readText()
        val id = client.createSession("applet.json").id
        val sent = client.sendAction(id, "ask")
        val comparable = sent.copy(sessionId = "session", modal = sent.modal?.copy(id = "dialog"))

        assertEquals(comparable, Json.decodeFromString<HeadlessSessionSnapshot>(recorded))
        assertEquals(Json.parseToJsonElement(recorded), Json { explicitNulls = false }.encodeToJsonElement(HeadlessSessionSnapshot.serializer(), comparable))
    }

    private fun withServer(test: suspend (RemoteAppletClient) -> Unit) = runBlocking {
        var next = 0
        val manager = HeadlessSessionManager(
            appletFactory = { Applet(engineFactory = { createAppJSEngine("test:$it") }, resourceLoader = { path -> files.getValue(path).encodeToByteArray() }, permissionStore = permissions) },
            idFactory = { "s${next++}" }
        )
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") { appletApi(manager, "applet.json", permissions) }.start()
        try {
            withTimeout(30_000) { test(RemoteAppletClient("http://127.0.0.1:${server.engine.resolvedConnectors().first().port}")) }
        } finally {
            manager.closeAll()
            server.stop(0, 0)
        }
    }
}
