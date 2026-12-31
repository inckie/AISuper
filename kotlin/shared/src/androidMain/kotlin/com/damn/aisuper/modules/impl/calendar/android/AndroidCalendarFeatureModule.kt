package com.damn.aisuper.modules.impl.calendar.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.damn.aisuper.calendar.AndroidCalendar
import com.damn.aisuper.modules.FeatureModule
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleFactory
import com.damn.aisuper.modules.NativeModules
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import com.damn.aisuper.runtime.ModuleDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement

private const val DEFAULT_WINDOW_DAYS = 14

class AndroidCalendarFeatureModule : FeatureModule {
    override suspend fun attach(context: FeatureModuleContext) {
        context.registerSuspendFunction("calRequestPermission") { _ ->
            JsonPrimitive(requestPermission())
        }
        context.registerSuspendFunction("calGetAccounts") { _ ->
            read("accounts") { Json.encodeToJsonElement(AndroidCalendar.accounts(it)) }
        }
        context.registerSuspendFunction("calGetEvents") { args ->
            read("events") {
                val startMs = args.epochMs(0) ?: AndroidCalendar.dayStartMs()
                val endMs = args.epochMs(1) ?: (startMs + DEFAULT_WINDOW_DAYS * 24 * 60 * 60 * 1000L)
                Json.encodeToJsonElement(AndroidCalendar.events(it, startMs, endMs))
            }
        }
    }

    override fun detach() = Unit

    private suspend fun requestPermission(): Boolean {
        val context = AndroidAppContextHolder.appContext ?: return false
        return hasPermission(context) ||
            AndroidAppContextHolder.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR))
    }

    private suspend fun read(key: String, query: (Context) -> JsonElement): JsonObject {
        val context = AndroidAppContextHolder.appContext ?: return calendarError("Android context is not available")
        if (!hasPermission(context)) return calendarError("Calendar permission is not granted")
        return try {
            val result = withContext(Dispatchers.IO) { query(context) }
            buildJsonObject {
                put("success", JsonPrimitive(true))
                put(key, result)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            calendarError(e.message ?: "Calendar query failed")
        }
    }

    private fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun calendarError(message: String): JsonObject = buildJsonObject {
        put("success", JsonPrimitive(false))
        put("error", JsonPrimitive(message))
    }

    private fun List<JsonElement>.epochMs(index: Int): Long? =
        (getOrNull(index) as? JsonPrimitive)?.doubleOrNull?.toLong()
}

object AndroidCalendarFeatureModuleFactory : FeatureModuleFactory {
    override val type: String = "calendar"
    override val methods = NativeModules.methods.getValue(type)
    override fun denied(function: String) = if (function == "calRequestPermission") JsonPrimitive(false) else super.denied(function)

    override suspend fun create(definition: ModuleDefinition): FeatureModule = AndroidCalendarFeatureModule()
}
