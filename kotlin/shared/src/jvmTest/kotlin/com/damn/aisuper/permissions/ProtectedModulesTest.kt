package com.damn.aisuper.permissions

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.modal.ConfirmationRequest
import com.damn.aisuper.modules.MockRegistry
import com.damn.aisuper.runtime.Applet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Runs an applet with the real engine, modules and dialogs. */
class ProtectedModulesTest {
    private val store = MemoryPermissionStore()
    private val files = mapOf(
        "applet.json" to """{"id":"t","name":"Files","entryFeature":"main","features":{"main":{"layout":"layout.json","script":"main.js","modules":[
            {"type":"jsModule","name":"files","script":"files.js"},{"type":"rpcSurface","name":"rpc"},{"type":"geolocation","name":"geo"},{"type":"http","name":"net"}]}}}""",
        "layout.json" to """{"layout":{"type":"Text","id":"out"}}""",
        "files.js" to """
            registerExports("files", ["list", { name: "remove", description: "Deletes a file", sensitivity: "destructive",
                parameters: [{ name: "path", type: "string" }] }]);
            var left = ["a", "b"];
            function list() { return left; }
            function remove(path) { left = left.filter(function (it) { return it !== path; }); return left.length; }""",
        "main.js" to """
            async function show(name, answer) { setValue(name, JSON.stringify(await answer)); }
            async function remove() { await show("direct", files_remove("a")); }
            async function removeByRpc() { await show("rpc", rpc_call("files.remove", { path: "b" })); }
            async function locate() { await show("geo", geoRequestPermission()); }
            async function load() { await show("http", httpRequestRaw("GET", "http://127.0.0.1:1/")); }
            async function list() { await show("list", files_list()); }
            async function twice() { var mine = confirm("Mine"); var theirs = files_remove("a"); await show("direct", theirs); await show("mine", mine); }"""
    )

    private fun run(test: suspend (Applet, suspend (String, Boolean?, String) -> String?) -> Unit) = runBlocking {
        val applet = Applet({ createAppJSEngine("test") }, { files.getValue(it).encodeToByteArray() }, permissionStore = store)
        try {
            applet.loadApplet("applet.json")
            withTimeout(20_000) {
                test(applet) { action, answer, value ->
                    applet.updateValue(value, JsonPrimitive(""))
                    CoroutineScope(Dispatchers.Default).launch { applet.handleAction(action) }
                    if (answer != null) answer(applet, answer)
                    applet.currentFeature.value!!.values.first { it[value]?.jsonPrimitive?.contentOrNull?.isNotEmpty() == true }[value]!!.jsonPrimitive.contentOrNull
                }
            }
        } finally {
            applet.close()
        }
    }

    private suspend fun answer(applet: Applet, yes: Boolean): String {
        val dialog = applet.modalHost.activeModal.first { it != null } as ConfirmationRequest
        dialog.onResult(yes)
        return dialog.message
    }

    @Test
    fun aDestructiveFunctionOfAJsModuleRunsOnlyAfterAYes() = run { _, call ->
        val refused = """{"success":false,"error":"Permission denied by the user"}"""
        assertEquals(refused, call("remove", false, "direct"))
        assertEquals("""["a","b"]""", call("list", null, "list"))
        assertEquals("1", call("remove", true, "direct"))
    }

    /** rpc_call reaches functions of all applets, so it must not be a way around the question. */
    @Test
    fun theSameFunctionThroughRpcCallAsksToo() = run { _, call ->
        assertEquals("""{"error":"Permission denied: files.remove","code":-32003}""", call("removeByRpc", false, "rpc"))
        assertEquals("1", call("removeByRpc", true, "rpc"))
    }

    @Test
    fun aRefusalLooksLikeTheFailuresThatAppletsKnow() = run { _, call ->
        assertEquals("false", call("locate", false, "geo"))
        store.setGrant("t", "network", Grant.DENY)
        assertEquals(JsonPrimitive("""{"status":0,"error":"Permission denied by the user"}""").toString(), call("load", null, "http"))
    }

    /** A mock rule takes the place of the device, not of the user. */
    @Test
    fun aMockRuleAnswersOnlyAfterTheQuestion() {
        val locate: suspend (Applet, suspend (String, Boolean?, String) -> String?, Boolean) -> String? = { applet, call, answer ->
            applet.mocks = MockRegistry().also { it.inject("geoRequestPermission", result = JsonPrimitive("mocked")) }
            call("locate", answer, "geo")
        }
        run { applet, call -> assertEquals("false", locate(applet, call, false)) }
        run { applet, call -> assertEquals("\"mocked\"", locate(applet, call, true)) }
    }

    @Test
    fun anAppletCannotCloseTheQuestionWithItsOwnDialog() = run { applet, call ->
        CoroutineScope(Dispatchers.Default).launch { applet.handleAction("twice") }
        val asked = setOf(answer(applet, false), answer(applet, false))
        assertEquals(setOf("Mine", "\"Files\" wants to run files.remove.\n\nDeletes a file"), asked)
        assertEquals("""["a","b"]""", call("list", null, "list"))
    }

    @Test
    fun theScreenShowsWhatTheAppletUses() = run { _, _ ->
        val list = store.list().single()
        assertEquals("Files", list.name)
        assertEquals(mapOf("files.destructive" to Grant.ASK, "network" to Grant.ALLOW, "location" to Grant.ASK), list.permissions.associate { it.id to it.grant })
        val files = list.modules.first { it["name"]!!.jsonPrimitive.content == "files" }["methods"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("files.list", "files.remove"), files.map { it["qualifiedName"]!!.jsonPrimitive.content })
        assertFalse("sensitivity" in files.first())
    }
}
