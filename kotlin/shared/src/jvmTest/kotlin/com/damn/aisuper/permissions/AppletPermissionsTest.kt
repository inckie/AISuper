package com.damn.aisuper.permissions

import com.damn.aisuper.modal.ModalAnswer
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.SurfaceDescriptor
import com.damn.aisuper.rpc.SurfaceKind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class AppletPermissionsTest {
    /** The JavaScript cores are checked against the same file in modules-ts/tests/permissions.test.mjs. */
    @Test
    fun decidesAsTheSharedCasesSay() = runBlocking {
        val file = Json.parseToJsonElement(File("../../packages/rpc-core-ts/tests/permission-cases.json").readText()).jsonObject
        val methods = file["methods"]!!.jsonObject.mapValues { MethodDescriptor.fromJson("m", it.value.jsonObject)!! }
        for (case in file["cases"]!!.jsonArray.map { it.jsonObject }) {
            val store = MemoryPermissionStore()
            val questions = mutableListOf<PermissionQuestion>()
            var answer: Boolean? = null
            val used = case["steps"]!!.jsonArray.mapNotNull { it.jsonObject["call"]?.jsonPrimitive?.content }.toSet()
            suspend fun start() = AppletPermissions("test", "Test", store) {
                questions += it
                answer?.let { yes -> ModalAnswer(yes) }
            }.also { it.describe(listOf(SurfaceDescriptor("m", "", SurfaceKind.JS_POD, methods = used.map(methods::getValue))), setOf("m")) }

            var permissions = start()
            case["steps"]!!.jsonArray.map { it.jsonObject }.forEachIndexed { index, step ->
                val where = "${case["name"]}, step $index"
                val call = step["call"]?.jsonPrimitive?.content
                when {
                    "restart" in step -> permissions = start()
                    call == null -> store.setGrant("test", step["set"]!!.jsonPrimitive.content, Json.decodeFromJsonElement(Grant.serializer(), step["grant"]!!))
                    else -> {
                        questions.clear()
                        answer = step["answer"]?.jsonPrimitive?.booleanOrNull
                        assertEquals(step["allowed"]!!.jsonPrimitive.booleanOrNull, permissions.authorize(methods.getValue(call)), where)
                        assertEquals(if ("answer" in step) 1 else 0, questions.size, "Questions in $where")
                        step["message"]?.let { assertEquals(it.jsonPrimitive.content, questions.single().message, where) }
                    }
                }
            }
        }
    }

    private val locate = MethodDescriptor.fromJson(
        "geo", Json.parseToJsonElement("""{"name":"geoGetCurrent","permission":"location","sensitivity":"sensitive"}""").jsonObject
    )!!

    @Test
    fun anAnswerOfATestToolIsNotRemembered() = runBlocking {
        val store = MemoryPermissionStore()
        var asked = 0
        fun start() = AppletPermissions("test", "Test", store) { asked++; ModalAnswer(true, byUser = false) }
        val permissions = start()
        repeat(2) { assertEquals(true, permissions.authorize(locate)) }
        assertEquals(1, asked)
        start().authorize(locate)
        assertEquals(2, asked)
    }

    @Test
    fun aWidgetIsRefusedUntilTheUserAllowsItInTheApplet() = runBlocking {
        val store = MemoryPermissionStore()
        val widget = AppletPermissions("test", "Test", store, ask = null)
        assertEquals(false, widget.authorize(locate))
        AppletPermissions("test", "Test", store) { ModalAnswer(true) }.authorize(locate)
        assertEquals(true, widget.authorize(locate))
    }

    @Test
    fun withoutAPermissionScreenARefusalIsNeverFinal() = runBlocking {
        val store = MemoryPermissionStore()
        repeat(3) {
            var asked = false
            AppletPermissions("test", "Test", store, keepDenials = false) { asked = true; ModalAnswer(false) }.authorize(locate)
            assertEquals(true, asked)
        }
    }
}
