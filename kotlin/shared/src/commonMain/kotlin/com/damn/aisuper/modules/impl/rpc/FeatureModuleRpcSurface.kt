package com.damn.aisuper.modules.impl.rpc

import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.ParamDescriptor
import com.damn.aisuper.rpc.RpcCallContext
import com.damn.aisuper.rpc.RpcErrorCodes
import com.damn.aisuper.rpc.RpcParams
import com.damn.aisuper.rpc.RpcResult
import com.damn.aisuper.rpc.RpcSurface
import com.damn.aisuper.rpc.SurfaceDescriptor
import com.damn.aisuper.rpc.SurfaceKind
import com.damn.aisuper.rpc.SurfaceLocation
import com.damn.aisuper.toolbox.ParameterType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * Optional interface implemented by a [com.damn.aisuper.modules.FeatureModule]
 * to supply rich parameter/method metadata when projected onto [RpcSurface] in KMP `commonMain`
 * without relying on JVM-only reflection.
 */
interface DescribableFeatureModule {
    fun methodDescriptors(surfaceName: String): List<MethodDescriptor>
}

/**
 * Projects any AISuper [com.damn.aisuper.modules.FeatureModule] into an [RpcSurface]
 * in KMP `commonMain` (zero JVM reflection) by capturing its registered sync/suspend functions.
 */
class FeatureModuleRpcSurface(
    override val name: String,
    private val description: String = "",
    private val kind: SurfaceKind = SurfaceKind.NATIVE_MODULE,
    /** By the name of the registered function. */
    private val explicitDescriptors: Map<String, MethodDescriptor> = emptyMap()
) : RpcSurface {

    private val syncHandlers = linkedMapOf<String, (List<JsonElement>) -> JsonElement>()
    private val suspendHandlers = linkedMapOf<String, suspend (List<JsonElement>) -> JsonElement>()
    private val registrationOrder = mutableListOf<String>()

    fun createCapturingContext(delegate: FeatureModuleContext): FeatureModuleContext =
        object : FeatureModuleContext by delegate {
            override suspend fun registerFunction(
                name: String,
                callback: (List<JsonElement>) -> JsonElement
            ) {
                if (name !in registrationOrder) {
                    registrationOrder.add(name)
                }
                syncHandlers[name] = callback
                delegate.registerFunction(name, callback)
            }

            override suspend fun registerSuspendFunction(
                name: String,
                callback: suspend (List<JsonElement>) -> JsonElement
            ) {
                if (name !in registrationOrder) {
                    registrationOrder.add(name)
                }
                suspendHandlers[name] = callback
                delegate.registerSuspendFunction(name, callback)
            }
        }

    override fun descriptor(): SurfaceDescriptor {
        val methods = registrationOrder.map { fnName ->
            explicitDescriptors[fnName]?.let { custom ->
                custom.copy(qualifiedName = "$name.${custom.name}")
            } ?: MethodDescriptor(
                name = fnName,
                qualifiedName = "$name.$fnName",
                description = "Exposed FeatureModule function '$fnName'",
                parameters = listOf(
                    ParamDescriptor(
                        name = "args",
                        type = ParameterType.ARRAY,
                        description = "Positional arguments array",
                        required = false,
                        position = 0
                    )
                ),
                exposeInMcp = true
            )
        }
        return SurfaceDescriptor(
            name = name,
            description = description.ifBlank { "AISuper FeatureModule '$name'" },
            kind = kind,
            location = SurfaceLocation.LOCAL,
            methods = methods
        )
    }

    override suspend fun invoke(
        method: String,
        params: RpcParams,
        context: RpcCallContext
    ): RpcResult {
        val cleanName = if (method.startsWith("$name.")) method.removePrefix("$name.") else method
        val resolvedName = resolveTargetName(cleanName)
            ?: return RpcResult.Error(
                code = RpcErrorCodes.METHOD_NOT_FOUND,
                message = "Method '$cleanName' not found on FeatureModule surface '$name'"
            )

        val argsList = toArgsList(resolvedName, params)
        return runCatching {
            val result = suspendHandlers[resolvedName]?.invoke(argsList)
                ?: syncHandlers[resolvedName]?.invoke(argsList)
                ?: JsonNull
            RpcResult.Success(result)
        }.getOrElse { err ->
            RpcResult.Error(
                code = RpcErrorCodes.INTERNAL_ERROR,
                message = err.message ?: "FeatureModule invocation failed"
            )
        }
    }

    private fun resolveTargetName(cleanName: String): String? {
        if (cleanName in suspendHandlers || cleanName in syncHandlers) return cleanName
        return explicitDescriptors.entries.firstOrNull { (function, desc) ->
            (function in suspendHandlers || function in syncHandlers) && (desc.name == cleanName || cleanName in desc.aliases)
        }?.key
    }

    private fun toArgsList(methodName: String, params: RpcParams): List<JsonElement> = when (params) {
        RpcParams.Empty -> emptyList()
        is RpcParams.Positional -> params.values.toList()
        is RpcParams.Named -> {
            val obj = params.values
            val explicitArgs = obj["args"] as? JsonArray
            if (explicitArgs != null) {
                explicitArgs.toList()
            } else {
                val explicitParams = explicitDescriptors[methodName]?.parameters
                    ?.sortedBy { it.position }
                    .orEmpty()
                if (explicitParams.isNotEmpty() && explicitParams.singleOrNull()?.name != "args") {
                    val lastPresentIdx = explicitParams.indexOfLast { it.name in obj }
                    if (lastPresentIdx < 0) emptyList()
                    else (0..lastPresentIdx).map { idx -> obj[explicitParams[idx].name] ?: JsonNull }
                } else if (obj.isEmpty()) {
                    emptyList()
                } else {
                    listOf(obj)
                }
            }
        }
    }
}
