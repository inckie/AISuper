package com.damn.aisuper.modules.impl.os

import com.damn.aisuper.modules.FeatureModule
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleFactory
import com.damn.aisuper.runtime.ModuleDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** [level] is 0 to 100. [charging] is true while the device is connected to power. */
internal data class OsBattery(val level: Int?, val charging: Boolean?)

/** [type] is wifi, cellular, ethernet, other or none, and null when the platform does not tell. */
internal data class OsNetwork(val connected: Boolean, val type: String?)

/** What a platform can tell. Null means that it is not available there. */
internal interface OsPlatform {
    suspend fun battery(): OsBattery?

    /** Like en-US. The form en_US.UTF-8 works too. */
    suspend fun locale(): String?

    suspend fun isDarkTheme(): Boolean?
    suspend fun network(): OsNetwork?

    /** False when there is no clipboard. */
    suspend fun setClipboard(text: String): Boolean
}

internal expect val osPlatform: OsPlatform

/** The JavaScript core has the same contract in tinyjs-app/src/backend/os_service.js. */
internal class OsFeatureModule(private val os: OsPlatform = osPlatform) : FeatureModule {
    override suspend fun attach(context: FeatureModuleContext) {
        context.registerSuspendFunction("osGetBattery") { _ ->
            answer("Battery", "level", "charging") {
                os.battery()?.let { mapOf("level" to JsonPrimitive(it.level), "charging" to JsonPrimitive(it.charging)) }
            }
        }
        context.registerSuspendFunction("osGetLocale") { _ ->
            answer("Locale", "locale", "language", "region") { os.locale()?.let(::localeFields) }
        }
        context.registerSuspendFunction("osGetTheme") { _ ->
            answer("Theme", "theme") {
                os.isDarkTheme()?.let { mapOf("theme" to JsonPrimitive(if (it) "dark" else "light")) }
            }
        }
        context.registerSuspendFunction("osGetNetwork") { _ ->
            answer("Network state", "connected", "type") {
                os.network()?.let { mapOf("connected" to JsonPrimitive(it.connected), "type" to JsonPrimitive(it.type)) }
            }
        }
        context.registerSuspendFunction("osSetClipboard") { args ->
            val text = (args.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (text == null) {
                failure("osSetClipboard needs a string")
            } else {
                answer("Clipboard") { if (os.setClipboard(text)) emptyMap() else null }
            }
        }
    }

    override fun detach() = Unit

    /** Every answer has all [fields], so an applet reads the same object on every platform. */
    private suspend fun answer(
        what: String,
        vararg fields: String,
        read: suspend () -> Map<String, JsonElement>?
    ): JsonObject {
        val values = try {
            withContext(Dispatchers.Default) { read() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return failure("$what is not available on this device", *fields)
        return JsonObject(mapOf("success" to JsonPrimitive(true)) + values + ("error" to JsonNull))
    }

    private fun failure(message: String, vararg fields: String) = JsonObject(
        mapOf("success" to JsonPrimitive(false)) + fields.associateWith { JsonNull } + ("error" to JsonPrimitive(message))
    )
}

/** Null for a locale without a language, such as C or POSIX. */
private fun localeFields(raw: String): Map<String, JsonElement>? {
    val parts = raw.trim().substringBefore('.').substringBefore('@').split('-', '_')
    val language = parts.first().lowercase()
    if (language.length !in 2..3 || language == "und") return null
    val region = parts.drop(1).firstOrNull { part ->
        part.length == 2 && part.all { it.isLetter() } || part.length == 3 && part.all { it.isDigit() }
    }?.uppercase()
    return mapOf(
        "locale" to JsonPrimitive((listOf(language) + parts.drop(1)).joinToString("-")),
        "language" to JsonPrimitive(language),
        "region" to JsonPrimitive(region)
    )
}

object OsFeatureModuleFactory : FeatureModuleFactory {
    override val type: String = "os"
    override val exposedFunctions: Set<String> =
        setOf("osGetBattery", "osGetLocale", "osGetTheme", "osGetNetwork", "osSetClipboard")

    override suspend fun create(definition: ModuleDefinition): FeatureModule = OsFeatureModule()
}
