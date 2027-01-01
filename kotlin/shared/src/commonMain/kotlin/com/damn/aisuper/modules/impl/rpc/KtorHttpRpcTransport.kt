package com.damn.aisuper.modules.impl.rpc

import com.damn.aisuper.modules.impl.http.PlainHttpGuard
import com.damn.aisuper.rpc.RpcCallContext
import com.damn.aisuper.rpc.RpcErrorCodes
import com.damn.aisuper.rpc.RpcParams
import com.damn.aisuper.rpc.RpcResult
import com.damn.aisuper.rpc.RpcTransport
import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Multiplatform JSON-RPC 2.0 HTTP transport backed by Ktor [HttpClient] (`commonMain`).
 */
class KtorHttpRpcTransport(
    private val endpointUrl: String,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val client: HttpClient = HttpClient { install(PlainHttpGuard) },
    private val ownsClient: Boolean = true
) : RpcTransport {

    private var nextId = 1

    override val id: String = "http"
    override val endpointDescription: String = endpointUrl

    override suspend fun call(
        method: String,
        params: RpcParams,
        context: RpcCallContext
    ): RpcResult {
        if (endpointUrl.isBlank()) {
            return RpcResult.Error(RpcErrorCodes.INTERNAL_ERROR, "Remote RPC endpoint URL is blank")
        }

        val requestId = nextId++
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", requestId)
            put("method", method)
            if (params !is RpcParams.Empty) {
                put("params", params.toJsonElement())
            }
        }

        return runCatching {
            val responseText = client.post(endpointUrl) {
                accept(ContentType.Application.Json)
                header("Content-Type", "application/json")
                customHeaders.forEach { (key, value) -> header(key, value) }
                setBody(payload.toString())
            }.bodyAsText()

            val envelope = rpcJson.parseToJsonElement(responseText).jsonObject
            val errObj = envelope["error"] as? JsonObject
            if (errObj != null) {
                val code = (errObj["code"] as? JsonPrimitive)?.intOrNull ?: RpcErrorCodes.INTERNAL_ERROR
                val msg = (errObj["message"] as? JsonPrimitive)?.contentOrNull ?: "Remote RPC error"
                RpcResult.Error(code = code, message = msg, data = errObj["data"])
            } else if (envelope["error"] != null && envelope["error"] !is JsonNull) {
                RpcResult.Error(
                    code = RpcErrorCodes.INTERNAL_ERROR,
                    message = envelope["error"].toString()
                )
            } else {
                RpcResult.Success(envelope["result"] ?: JsonNull)
            }
        }.getOrElse { err ->
            RpcResult.Error(
                code = RpcErrorCodes.INTERNAL_ERROR,
                message = err.message ?: "Remote HTTP RPC request failed"
            )
        }
    }

    fun closeSync() {
        if (ownsClient) {
            client.close()
        }
    }

    override suspend fun close() {
        closeSync()
    }

    private companion object {
        val rpcJson = Json { ignoreUnknownKeys = true }
    }
}
