package com.damn.aisuper.harness

import com.damn.aisuper.modules.MockRegistry
import com.damn.aisuper.modules.NativeModules
import com.damn.aisuper.rpc.RpcMethod
import com.damn.aisuper.rpc.RpcParam
import com.damn.aisuper.rpc.RpcService
import com.damn.aisuper.rpc.SurfaceKind
import com.damn.aisuper.runtime.STORAGE_FUNCTIONS
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Tools for the mock rules of the running applet. The server has them only in debug builds and on the desktop. */
@RpcService(name = "mocks", description = "Rules that answer the functions that an applet calls, for tests without a network or with failures.", kind = SurfaceKind.OS)
class MockSurface(
    private val mocks: MockRegistry,
    /** Names of the JS modules in the manifest. */
    private val jsModules: () -> Set<String>
) {

    @RpcMethod(
        name = "mock_add",
        description = "Answers a function that scripts call with a chosen result or error instead of running it: a native function such as httpGet, a storage function such as storageGet, confirm, or <module>.<function> of a JS module. The newest matching rule wins. Rules stay after applet_reload; the permission question still comes first. Send the events of a mocked subscription with action_send, to the handler that the script named"
    )
    fun mockAdd(
        @RpcParam(name = "target", description = "Name of the function as scripts call it, see modules_list") target: String,
        @RpcParam(name = "match", description = "Arguments by name that the call must have (all in {\"args\": [...]} for a JS function without parameter names), such as {\"url\": \"https://...\"}. Left out: every call", required = false) match: JsonObject? = null,
        @RpcParam(name = "result", description = "What the call returns (can be any JSON type). httpGet returns text", required = false) result: JsonElement? = null,
        @RpcParam(name = "error", description = "The call fails with this message instead", required = false) error: String? = null,
        @RpcParam(name = "once", description = "true: only for the next matching call", required = false) once: Boolean? = null
    ): JsonElement {
        val known = NativeModules.methods.values.flatten().flatMap { it.aliases + it.name } + STORAGE_FUNCTIONS + "confirm"
        val modules = jsModules()
        require(target in known || target.substringBefore('.', "") in modules) {
            "Unknown function '$target'. Known: ${(known + modules.map { "$it.<function>" }).joinToString()}"
        }
        return mocks.inject(target, match, result, error, once == true).toJson()
    }

    @RpcMethod(name = "mock_list", description = "Lists the mock rules, and how many calls each has answered", readOnly = true)
    fun mockList(): JsonElement = JsonArray(mocks.list().map { it.toJson() })

    @RpcMethod(name = "mock_remove", description = "Removes a mock rule, or all of them")
    fun mockRemove(
        @RpcParam(name = "id", description = "Id from mock_add or mock_list. Left out: all rules", required = false) id: String? = null
    ): String {
        if (id == null) mocks.clear() else require(mocks.remove(id)) { "No mock rule '$id'" }
        return "Removed"
    }
}
