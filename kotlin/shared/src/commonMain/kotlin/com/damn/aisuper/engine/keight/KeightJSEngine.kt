package com.damn.aisuper.engine.keight

import com.damn.aisuper.engine.AppJSEngine
import com.damn.aisuper.util.Logger
import io.github.alexzhirkevich.keight.Callable
import io.github.alexzhirkevich.keight.JSEngine
import io.github.alexzhirkevich.keight.JSRuntime
import io.github.alexzhirkevich.keight.js.js
import io.github.alexzhirkevich.keight.set
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

class KeightJSEngine : AppJSEngine {

    private val runtime = JSRuntime(Dispatchers.Default)
    private val engine = JSEngine(runtime)
    private var loadedScript: String? = null

    override suspend fun loadScript(script: String) {
        if (loadedScript != null) {
            if (loadedScript == script) return
            throw IllegalStateException("JS script is already loaded in this engine instance")
        }

        try {
            engine.evaluate(script)
            loadedScript = script
        } catch (e: Exception) {
            logEngineError(
                stage = "evaluate",
                functionName = "",
                args = emptyList(),
                callString = null,
                error = e
            )
            throw e
        }
    }

    override suspend fun evaluate(script: String): JsonElement {
        return try {
            val result = engine.evaluate(script)
            @Suppress("UNCHECKED_CAST")
            jsAnyToJsonElement(result as io.github.alexzhirkevich.keight.js.JsAny?, runtime)
        } catch (e: Exception) {
            logEngineError("evaluate-raw", "", emptyList(), script, e)
            JsonPrimitive("Error: ${e.message}")
        }
    }

    override suspend fun callFunction(functionName: String, args: List<JsonElement>): JsonElement = try {
        callFunctionOrThrow(functionName, args)
    } catch (e: Exception) {
        JsonPrimitive("Error: ${e.message}")
    }

    override suspend fun callFunctionOrThrow(
        functionName: String,
        args: List<JsonElement>
    ): JsonElement {
        var callString = ""
        try {
            if (loadedScript == null) {
                throw IllegalStateException("Script is not loaded")
            }

            if (functionName.isEmpty()) return JsonNull

            // 2. Construct the function call with JSON-encoded arguments
            val argsString = args.joinToString(",") { jsonElementToJsLiteral(it) }
            callString = "$functionName($argsString)"

            // 3. Evaluate the function call — use compile().invoke() to get JsAny? directly
            val compiled = engine.compile(callString)
            val jsResult = compiled.invoke()

            return jsAnyToJsonElement(jsResult, runtime)
        } catch (e: Exception) {
            logEngineError(
                stage = "execute",
                functionName = functionName,
                args = args,
                callString = callString,
                error = e
            )
            throw e
        }
    }

    override suspend fun registerFunction(
        name: String,
        callback: (List<JsonElement>) -> JsonElement
    ) {
        runtime.set(name.js, Callable { args ->
            val jsonArgs = args.map { jsAnyToJsonElement(it, this) }
            try {
                val result = callback(jsonArgs)
                jsonElementToJsAny(result, this)
            } catch (e: Exception) {
                Logger.e("JS", "CallbackError", throwable = e) { "name=$name args=${safeArgs(jsonArgs)} message=${e.message}" }
                throw e
            }
        })
    }

    override suspend fun registerSuspendFunction(
        name: String,
        callback: suspend (List<JsonElement>) -> JsonElement
    ) {
        runtime.set(name.js, Callable { args ->
            val deferred = runtime.async {
                val jsonArgs = args.map { jsAnyToJsonElement(it, runtime) }
                try {
                    val result = callback(jsonArgs)
                    jsonElementToJsAny(result, runtime)
                } catch (e: Exception) {
                    Logger.e("JS", "SuspendCallbackError", throwable = e) { "name=$name args=${safeArgs(jsonArgs)} message=${e.message}" }
                    throw e
                }
            }
            deferred.js
        })
    }

    override fun close() {
        // Keight runtime might need cleanup if available, but for now just let GC handle it
    }

    /**
     * Convert a JsonElement to a JavaScript literal string for embedding in eval calls.
     */
    private fun jsonElementToJsLiteral(element: JsonElement): String {
        return when (element) {
            is JsonNull -> "null"
            is JsonPrimitive -> {
                if (element.isString) {
                    // Escape for JS string literal
                    "'" + element.content.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n").replace("\r", "\\r") + "'"
                } else {
                    element.content // number or boolean literal
                }
            }
            else -> {
                // For arrays and objects, serialize as JSON and parse in JS
                "JSON.parse('${element.toString().replace("\\", "\\\\").replace("'", "\\'")}')"
            }
        }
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
        Logger.e("JS", "EngineError", throwable = error) { "stage=$stage function=$fn args=${safeArgs(args)} call=$callPreview message=${error.message}" }
    }

    private fun safeArgs(args: List<JsonElement>): String {
        return args.joinToString(prefix = "[", postfix = "]") { it.toString().replace("\n", " ").take(160) }
    }
}
