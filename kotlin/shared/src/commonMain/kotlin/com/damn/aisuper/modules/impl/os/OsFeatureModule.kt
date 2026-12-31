package com.damn.aisuper.modules.impl.os

import com.damn.aisuper.modules.FeatureModule
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleFactory
import com.damn.aisuper.runtime.ModuleDefinition
import com.damn.aisuper.util.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration.Companion.seconds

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

    /**
     * Emits when the value may have changed. Without events from the platform, that is every few seconds.
     * Battery and locale change slowly, and reading them starts a program on some platforms.
     */
    fun changes(value: OsValue): Flow<Unit> = flow {
        while (true) {
            delay(if (value == OsValue.theme || value == OsValue.network) 5.seconds else 30.seconds)
            emit(Unit)
        }
    }
}

internal expect val osPlatform: OsPlatform

/** The names are those that applets use in osSubscribe. */
@Suppress("EnumEntryName")
internal enum class OsValue { battery, locale, theme, network }

/** The JavaScript core has the same contract in tinyjs-app/src/backend/os_service.js. */
internal class OsFeatureModule(private val os: OsPlatform = osPlatform) : FeatureModule {
    /** By value and name of the function in the feature script. */
    private val subscriptions = mutableMapOf<Pair<OsValue, String>, Job>()

    override suspend fun attach(context: FeatureModuleContext) {
        context.registerSuspendFunction("osGetBattery") { _ -> read(OsValue.battery) }
        context.registerSuspendFunction("osGetLocale") { _ -> read(OsValue.locale) }
        context.registerSuspendFunction("osGetTheme") { _ -> read(OsValue.theme) }
        context.registerSuspendFunction("osGetNetwork") { _ -> read(OsValue.network) }
        context.registerSuspendFunction("osSetClipboard") { args ->
            val text = args.string(0)
            if (text == null) {
                failure("osSetClipboard needs a string")
            } else {
                answer("Clipboard") { if (os.setClipboard(text)) emptyMap() else null }
            }
        }
        context.registerSuspendFunction("osSubscribe") { args ->
            val value = args.osValue()
            val handler = args.string(1)
            if (value == null || handler.isNullOrEmpty()) {
                failure("osSubscribe needs battery, locale, theme or network, and the name of a function")
            } else {
                if (value to handler !in subscriptions) subscriptions[value to handler] = subscribe(context, value, handler)
                success()
            }
        }
        context.registerSuspendFunction("osUnsubscribe") { args ->
            val value = args.osValue()
            if (value == null) {
                failure("osUnsubscribe needs battery, locale, theme or network")
            } else {
                val handler = args.string(1)
                subscriptions.keys.filter { it.first == value && (handler == null || it.second == handler) }
                    .forEach { subscriptions.remove(it)?.cancel() }
                success()
            }
        }
    }

    override fun detach() {
        subscriptions.values.forEach { it.cancel() }
        subscriptions.clear()
    }

    /** Calls the function with the current answer, and again with each answer that differs from the last. */
    private fun subscribe(context: FeatureModuleContext, value: OsValue, handler: String): Job = context.scope.launch {
        os.changes(value).onStart { emit(Unit) }.conflate().map { read(value) }.distinctUntilChanged().collect { answer ->
            try {
                context.call(handler, listOf(answer))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("OsModule", value.name) { "$handler failed: ${e.message}" }
            }
        }
    }

    private suspend fun read(value: OsValue): JsonObject = when (value) {
        OsValue.battery -> answer("Battery", "level", "charging") {
            os.battery()?.let { mapOf("level" to JsonPrimitive(it.level), "charging" to JsonPrimitive(it.charging)) }
        }
        OsValue.locale -> answer("Locale", "locale", "language", "region") { os.locale()?.let(::localeFields) }
        OsValue.theme -> answer("Theme", "theme") {
            os.isDarkTheme()?.let { mapOf("theme" to JsonPrimitive(if (it) "dark" else "light")) }
        }
        OsValue.network -> answer("Network state", "connected", "type") {
            os.network()?.let { mapOf("connected" to JsonPrimitive(it.connected), "type" to JsonPrimitive(it.type)) }
        }
    }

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
        return success(values)
    }

    private fun success(values: Map<String, JsonElement> = emptyMap()) =
        JsonObject(mapOf("success" to JsonPrimitive(true)) + values + ("error" to JsonNull))

    private fun failure(message: String, vararg fields: String) = JsonObject(
        mapOf("success" to JsonPrimitive(false)) + fields.associateWith { JsonNull } + ("error" to JsonPrimitive(message))
    )
}

private fun List<JsonElement>.string(index: Int): String? =
    (getOrNull(index) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun List<JsonElement>.osValue(): OsValue? = string(0)?.let { name -> OsValue.entries.find { it.name == name } }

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
        setOf(
            "osGetBattery", "osGetLocale", "osGetTheme", "osGetNetwork", "osSetClipboard", "osSubscribe", "osUnsubscribe"
        )

    override suspend fun create(definition: ModuleDefinition): FeatureModule = OsFeatureModule()
}
