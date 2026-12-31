package com.damn.aisuper.modules

import com.damn.aisuper.rpc.MethodDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/** Answers the native function [target] when its arguments, by name, contain [match]. */
data class MockRule(
    val id: String,
    val target: String,
    val match: JsonObject = JsonObject(emptyMap()),
    val result: JsonElement = JsonNull,
    /** The call fails with this message, instead of giving [result]. */
    val error: String? = null,
    /** Goes away after its first call. */
    val once: Boolean = false,
    /** How many calls it has answered. */
    val hits: Int = 0
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("target", target)
        put("match", match)
        if (error != null) put("error", error) else put("result", result)
        put("once", once)
        put("hits", hits)
    }
}

/**
 * Mock rules for the native calls of an applet, so that it runs without a network and with failures that a test chooses.
 *
 * @wk-id mock-registry
 * @wk-tags kotlin, mocks, testing, harness
 * @wk-categories ai-harness-skill
 *
 * The permission question still comes first; the rule only takes the place of the device. The rules are those of
 * `packages/diagnostics-ts/src/mocking.ts`, and `mock-cases.json` is checked against both.
 */
class MockRegistry {
    private val rules = MutableStateFlow<List<MockRule>>(emptyList())
    private val counter = MutableStateFlow(0)

    /** A rule with an id that is there already replaces it. */
    fun inject(
        target: String,
        match: JsonObject? = null,
        result: JsonElement? = null,
        error: String? = null,
        once: Boolean = false,
        id: String? = null
    ): MockRule {
        counter.update { it + 1 }
        val rule = MockRule(id ?: "mock_${counter.value}", target, match ?: JsonObject(emptyMap()), result ?: JsonNull, error, once)
        rules.update { all -> all.filter { it.id != rule.id } + rule }
        return rule
    }

    fun remove(id: String): Boolean {
        val found = rules.value.any { it.id == id }
        rules.update { all -> all.filter { it.id != id } }
        return found
    }

    fun clear() {
        rules.value = emptyList()
    }

    fun list(): List<MockRule> = rules.value

    /** The result of the newest rule that matches, or null for a real call. Throws when the rule says so. */
    fun answer(function: String, method: MethodDescriptor?, args: List<JsonElement>): JsonElement? {
        val names = method?.parameters.orEmpty().sortedBy { it.position }.map { it.name }
        val named = JsonObject(names.zip(args).toMap())
        var hit: MockRule? = null
        rules.update { all ->
            hit = all.lastOrNull { it.target == function && matches(it.match, named) }
            if (hit?.once == true) all - hit!! else all.map { if (it === hit) it.copy(hits = it.hits + 1) else it }
        }
        val rule = hit ?: return null
        if (rule.error != null) throw IllegalStateException(rule.error)
        return rule.result
    }

    /** Whether everything in [pattern] is in [actual]. An array matches by its first elements. */
    private fun matches(pattern: JsonElement, actual: JsonElement?): Boolean = when (pattern) {
        is JsonObject -> actual is JsonObject && pattern.all { (key, value) -> matches(value, actual[key]) }
        is JsonArray -> actual is JsonArray && actual.size >= pattern.size && pattern.indices.all { matches(pattern[it], actual[it]) }
        // 1 and 1.0 are the same number to a script
        is JsonPrimitive -> pattern == actual || actual is JsonPrimitive && !pattern.isString && !actual.isString &&
            pattern.doubleOrNull != null && pattern.doubleOrNull == actual.doubleOrNull
    }
}
