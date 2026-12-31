package com.damn.aisuper.runtime

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.layout.TextWidget
import com.damn.aisuper.modal.ConfirmationRequest
import com.damn.aisuper.modules.MockRegistry
import com.damn.aisuper.permissions.MemoryPermissionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Runs the applets of core-cases.json and mock-cases.json with the real engine. The JavaScript cores run the same file. See [[law-core-contracts]]. */
class CoreCasesTest {
    @Test
    fun behavesAsTheSharedCasesSay() = runBlocking {
        listOf("core-cases", "mock-cases")
            .flatMap { Json.parseToJsonElement(File("../../packages/rpc-core-ts/tests/$it.json").readText()).jsonObject["cases"]!!.jsonArray }
            .forEach { run(it.jsonObject) }
    }

    private suspend fun run(case: JsonObject) {
        val manifest = buildJsonObject {
            put("id", JsonPrimitive("core"))
            put("name", JsonPrimitive("Core"))
            put("entryFeature", JsonPrimitive("main"))
            case["modules"]?.let { put("modules", it) }
            put("features", case["features"]!!)
        }.toString()
        val files = case["files"]!!.jsonObject.mapValues { (_, lines) -> lines.jsonArray.joinToString("\n") { it.jsonPrimitive.content } }
        val applet = Applet({ createAppJSEngine("test") }, { (files + ("applet.json" to manifest)).getValue(it).encodeToByteArray() }, permissionStore = MemoryPermissionStore())
        case["mocks"]?.let { rules ->
            val mocks = MockRegistry().also { applet.mocks = it }
            rules.jsonArray.map { it.jsonObject }.forEach {
                mocks.inject(
                    it["target"]!!.jsonPrimitive.content, it["match"]?.jsonObject, it["result"], it["error"]?.jsonPrimitive?.content,
                    it["once"]?.jsonPrimitive?.boolean == true
                )
            }
        }
        try {
            applet.loadApplet("applet.json")
            case["steps"]!!.jsonArray.map { it.jsonObject }.forEachIndexed { index, step ->
                val where = "${case["name"]}, step $index"
                when {
                    "action" in step -> CoroutineScope(Dispatchers.Default).launch {
                        applet.handleAction(step["action"]!!.jsonPrimitive.content, step["args"]?.jsonArray.orEmpty())
                    }
                    "set" in step -> applet.updateValue(step["set"]!!.jsonPrimitive.content, step["value"]!!)
                    "answers" in step -> {
                        val left = step["answers"]!!.jsonObject.toMutableMap()
                        while (left.isNotEmpty()) {
                            val dialog = withTimeoutOrNull(10_000) { applet.modalHost.activeModal.first { it != null } } as ConfirmationRequest?
                            val answer = assertNotNull(left.remove(dialog?.message), "Dialog '${dialog?.message}' in $where")
                            dialog!!.onResult(answer.jsonPrimitive.boolean)
                        }
                    }
                    "layout" in step -> {
                        val expected = step["layout"]!!.jsonPrimitive.contentOrNull
                        fun seen() = (applet.currentFeature.value!!.layoutRoot.value?.layout as TextWidget?)?.text
                        withTimeoutOrNull(10_000) { while (seen() != expected) delay(10) }
                        assertEquals(expected, seen(), where)
                    }
                    else -> {
                        val expected = step["values"]!!.jsonObject
                        fun seen() = JsonObject(applet.currentFeature.value!!.values.value.filterKeys { it in expected })
                        withTimeoutOrNull(10_000) { while (seen() != expected) delay(10) }
                        assertEquals(expected, seen(), where)
                    }
                }
            }
        } finally {
            applet.close()
        }
    }
}
