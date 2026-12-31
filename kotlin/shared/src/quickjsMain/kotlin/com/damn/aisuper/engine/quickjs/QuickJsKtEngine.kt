package com.damn.aisuper.engine.quickjs

import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.engine.anyToJsonElement
import com.damn.aisuper.engine.jsonElementToJsLiteral
import com.damn.aisuper.util.Logger
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.JsObject
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** [message] is that of the JavaScript error; [details] also has its type and stack. */
private class ScriptException(message: String, val details: String) : Exception(message)

class QuickJsKtEngine : AppJSEngine {

    private var cleanup: Cleanup? = null
    private val quickJs = QuickJs.create(Dispatchers.Default)
    private var loadedScript: String? = null
    private var toHostDefined = false

    override suspend fun loadScript(script: String) {
        if (loadedScript != null) {
            if (loadedScript == script) return
            throw IllegalStateException("JS script is already loaded in this engine instance")
        }

        try {
            ensureToHost()
            cleanup = quickJs.defineSetTimeout()
            // The value of the last statement is not needed, and may be an object: see toHost.kt.
            quickJs.evaluate<Unit>("$script\n;undefined")
            loadedScript = script
        } catch (e: Exception) {
            logEngineError("evaluate", "", emptyList(), null, e)
            throw e
        }
    }

    /** [script] must not result in a plain object: see toHost.kt. */
    override suspend fun evaluate(script: String): JsonElement {
        return try {
            val result = quickJs.evaluate<Any?>(script)
            anyToJsonElement(result)
        } catch (e: Exception) {
            logEngineError("evaluate-raw", "", emptyList(), script, e)
            JsonPrimitive("Error: ${e.message}")
        }
    }

    override suspend fun callFunction(functionName: String, args: List<JsonElement>): JsonElement = try {
        callFunctionOrThrow(functionName, args)
    } catch (e: ScriptException) {
        JsonPrimitive("Error: ${e.details}")
    } catch (e: Exception) {
        JsonPrimitive("Error: ${e.message}")
    }

    override suspend fun callFunctionOrThrow(functionName: String, args: List<JsonElement>): JsonElement {
        var callString = ""
        try {
            if (loadedScript == null) {
                throw IllegalStateException("Script is not loaded")
            }
            if (functionName.isEmpty()) return JsonNull

            val argsString = args.joinToString(",") { jsonElementToJsLiteral(it) }
            callString = "$functionName($argsString)"
            // Wrap in an async IIFE so Promise-returning functions are properly awaited.
            // The library mixes the message of an error with its stack, so the error comes back as a value.
            val awaitableCall = """
                await (async function(){
                    try { return [_toHost(await $callString)]; }
                    catch (e) { return [e instanceof Error ? e.message : String(e), e + '\n' + (e?.stack ?? '')]; }
                })()
            """.trimIndent()
            val result = quickJs.evaluate<List<Any?>>(awaitableCall)
            if (result.size == 2) throw ScriptException(message = "${result[0]}", details = "${result[1]}")
            return anyToJsonElement(result.single())
        } catch (e: Exception) {
            logEngineError("execute", functionName, args, callString, e)
            throw e
        }
    }

    override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) {
        quickJs.function<Any?>(name) { args ->
            val jsonArgs = args.map { anyToJsonElement(it) }
            try {
                jsonElementToQuickJsAny(callback(jsonArgs))
            } catch (e: Exception) {
                Logger.e("JS", "CallbackError", throwable = e) { "name=$name args=${safeArgs(jsonArgs)} message=${e.message}" }
                throw e
            }
        }
        ensureToHost()
        quickJs.passObjectsAsMaps(name)
    }

    override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) {
        quickJs.asyncFunction<Any?>(name) { args ->
            val jsonArgs = args.map { anyToJsonElement(it) }
            try {
                jsonElementToQuickJsAny(callback(jsonArgs))
            } catch (e: Exception) {
                Logger.e("JS", "SuspendCallbackError", throwable = e) { "name=$name args=${safeArgs(jsonArgs)} message=${e.message}" }
                throw e
            }
        }
        ensureToHost()
        quickJs.passObjectsAsMaps(name)
    }

    private suspend fun ensureToHost() {
        if (toHostDefined) return
        quickJs.defineToHost()
        toHostDefined = true
    }

    override fun close() {
        cleanup?.let {
            cleanup = null
            it()
        }
        quickJs.close()
    }

    /**
     * Convert a [JsonElement] to a QuickJS-native value.
     *
     * Critically, [JsonObject] must become [JsObject] (not a plain Map) so that QuickJS
     * recognises it as a JavaScript object and correctly populates its properties.
     * A plain Kotlin Map passed back to QuickJS results in null property values because
     * QuickJS doesn't know how to reflect over an arbitrary Map.
     */
    private fun jsonElementToQuickJsAny(element: JsonElement): Any? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.booleanOrNull != null -> element.booleanOrNull
            element.longOrNull != null -> element.longOrNull
            element.doubleOrNull != null -> element.doubleOrNull
            else -> element.content
        }
        is JsonArray -> element.map { jsonElementToQuickJsAny(it) }
        is JsonObject -> JsObject(element.mapValues { (_, v) -> jsonElementToQuickJsAny(v) })
    }

    private fun logEngineError(
        stage: String,
        functionName: String,
        args: List<JsonElement>,
        callString: String?,
        error: Throwable
    ) {
        val fn = functionName.ifBlank { "<script-load>" }
        val callPreview = if (callString.isNullOrBlank()) "<none>" else callString.take(500)
        Logger.e("JS", "EngineError", throwable = error) { "stage=$stage function=$fn args=${safeArgs(args)} call=$callPreview message=${(error as? ScriptException)?.details ?: error.message}" }
    }

    private fun safeArgs(args: List<JsonElement>): String =
        args.joinToString(prefix = "[", postfix = "]") { it.toString().replace("\n", " ").take(160) }
}
