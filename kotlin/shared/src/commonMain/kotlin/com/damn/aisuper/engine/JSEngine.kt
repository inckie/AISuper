package com.damn.aisuper.engine

import kotlinx.serialization.json.JsonElement

interface AppJSEngine {
    suspend fun loadScript(script: String)
    suspend fun evaluate(script: String): JsonElement
    suspend fun callFunction(functionName: String, args: List<JsonElement> = emptyList()): JsonElement

    /** As [callFunction], but throws the error of the script instead of returning its text. */
    suspend fun callFunctionOrThrow(functionName: String, args: List<JsonElement> = emptyList()): JsonElement =
        callFunction(functionName, args)

    suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement)
    suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement)
    fun close()
}
