package com.damn.aisuper.harness

import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.permissions.MemoryPermissionStore
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MockToolsTest {
    private val root = File("../../.agents/sample-applets/demo")
    private val applet = Applet({ createAppJSEngine("test") }, { root.resolve(it).readBytes() }, permissionStore = MemoryPermissionStore())

    private fun server(allowMocks: Boolean) = McpServer(applet, logBuffer = LogBufferSink(), fs = DirFs(root), allowMocks = allowMocks)

    private suspend fun McpServer.tool(name: String, args: String = "{}"): String =
        handleCallTool(JsonObject(mapOf("name" to JsonPrimitive(name), "arguments" to Json.parseToJsonElement(args))))
            .getValue("content").jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content

    /** The sample "Girl Images" loads a list from the internet when it starts. */
    private suspend fun openImages(): String? {
        applet.launchFeature("images")
        fun status() = applet.currentFeature.value!!.values.value["status_text"]?.jsonPrimitive?.contentOrNull
        withTimeout(10_000) { while (status() == null || status() == "Loading images...") delay(10) }
        return status()
    }

    private fun jsModule() = applet.currentManifest.value!!.features.values.flatMap { it.modules }.first { it.type == "jsModule" }.name

    @Test
    fun aSampleRunsOfflineAndShowsAForcedError() = runBlocking {
        val server = server(allowMocks = true)
        applet.loadApplet("applet.json")

        server.tool("mock_add", """{"target":"httpGet","result":"{\"GirlImages\":[]}"}""")
        assertEquals("Images loaded!", openImages())

        server.tool("mock_add", """{"target":"httpGet","error":"No connection","once":true}""")
        assertTrue("No connection" in openImages().orEmpty())
        assertEquals("Images loaded!", openImages())

        assertEquals(2, Json.parseToJsonElement(server.tool("mock_list")).jsonArray.single().jsonObject["hits"]!!.jsonPrimitive.content.toInt())
        assertTrue(runCatching { server.tool("mock_add", """{"target":"httpGett"}""") }.exceptionOrNull()?.message.orEmpty().contains("httpGet"))
        assertTrue(runCatching { server.tool("mock_add", """{"target":"nomodule.load"}""") }.isFailure)
        server.tool("mock_remove")
        for (target in listOf("storageGet", "confirm", "${jsModule()}.load")) server.tool("mock_add", """{"target":"$target"}""")
        server.tool("mock_remove")
        assertEquals("[]", server.tool("mock_list"))
        applet.close()
    }

    @Test
    fun aReleaseBuildHasNoWayToAddARule() = runBlocking {
        val server = server(allowMocks = false)
        assertTrue("mock_" !in server.handleListTools().toString())
        assertTrue(runCatching { server.tool("mock_add", """{"target":"httpGet"}""") }.isFailure)
        assertTrue(runCatching { server.tool("mocks.mock_add", """{"target":"httpGet"}""") }.isFailure)
        assertNull(applet.mocks)
    }
}
