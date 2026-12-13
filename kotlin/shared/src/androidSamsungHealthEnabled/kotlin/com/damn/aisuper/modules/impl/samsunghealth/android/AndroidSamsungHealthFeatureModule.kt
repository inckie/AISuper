package com.damn.aisuper.modules.impl.samsunghealth.android

import android.os.Build
import androidx.annotation.RequiresApi
import com.damn.aisuper.modules.FeatureModule
import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.modules.FeatureModuleFactory
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import com.damn.aisuper.runtime.ModuleDefinition
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.AggregateOperation
import com.samsung.android.sdk.health.data.data.AggregatedData
import com.samsung.android.sdk.health.data.data.Change
import com.samsung.android.sdk.health.data.data.ChangeType
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.AggregateRequest
import com.samsung.android.sdk.health.data.request.ChangedDataRequest
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.InstantTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import com.samsung.android.sdk.health.data.request.LocalTimeGroup
import com.samsung.android.sdk.health.data.request.LocalTimeGroupUnit
import com.samsung.android.sdk.health.data.request.Ordering
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

private const val SDK_VERSION = "1.1.0"
private const val MMOL_TO_MGDL = 18.0182
private const val DEFAULT_READ_LIMIT = 1000
private const val SAMSUNG_HEALTH_MODULE_TYPE = "samsungHealth"

private val SAMSUNG_HEALTH_EXPOSED_FUNCTIONS: Set<String> = setOf(
    "shGetStatus",
    "shRequestPermissions",
    "shReadBloodGlucose",
    "shReadNutrition",
    "shReadSteps",
    "shReadActivitySummary",
    "shReadExercises",
    "shReadChanges"
)

private fun samsungHealthUnavailableJson(message: String): JsonObject = buildJsonObject {
    put("ok", JsonPrimitive(false))
    put("available", JsonPrimitive(false))
    put("error", JsonPrimitive(message))
}

private fun samsungHealthErrorJson(message: String, code: String? = null): JsonObject = buildJsonObject {
    put("ok", JsonPrimitive(false))
    put("error", JsonPrimitive(message))
    if (code != null) {
        put("code", JsonPrimitive(code))
    } else {
        put("code", JsonNull)
    }
}

class AndroidSamsungHealthFeatureModule : FeatureModule {

    override suspend fun attach(context: FeatureModuleContext) {
        context.registerSuspendFunction("shGetStatus") { _ ->
            safeExecute { getStatus() }
        }
        context.registerSuspendFunction("shRequestPermissions") { args ->
            safeExecute { requestPermissions(args) }
        }
        context.registerSuspendFunction("shReadBloodGlucose") { args ->
            safeExecute { readBloodGlucose(args) }
        }
        context.registerSuspendFunction("shReadNutrition") { args ->
            safeExecute { readNutrition(args) }
        }
        context.registerSuspendFunction("shReadSteps") { args ->
            safeExecute { readSteps(args) }
        }
        context.registerSuspendFunction("shReadActivitySummary") { args ->
            safeExecute { readActivitySummary(args) }
        }
        context.registerSuspendFunction("shReadExercises") { args ->
            safeExecute { readExercises(args) }
        }
        context.registerSuspendFunction("shReadChanges") { args ->
            safeExecute { readChanges(args) }
        }
    }

    override fun detach() = Unit

    private suspend fun safeExecute(block: suspend () -> JsonObject): JsonObject {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return samsungHealthUnavailableJson("Samsung Health SDK requires Android 10 (API 29) or higher")
        }
        return try {
            block()
        } catch (e: HealthDataException) {
            samsungHealthErrorJson(
                message = e.errorMessage.ifBlank { e.message ?: "Samsung Health SDK error" },
                code = e.errorCode?.toString()
            )
        } catch (e: SecurityException) {
            samsungHealthErrorJson(e.message ?: "Samsung Health permission error", "SECURITY_EXCEPTION")
        } catch (e: IllegalStateException) {
            samsungHealthErrorJson(e.message ?: "Samsung Health illegal state", "ILLEGAL_STATE")
        } catch (e: IllegalArgumentException) {
            samsungHealthErrorJson(e.message ?: "Invalid argument", "INVALID_ARGUMENT")
        } catch (e: Throwable) {
            samsungHealthErrorJson(e.message ?: e::class.simpleName ?: "Unknown Samsung Health error")
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun getStoreOrNull(): HealthDataStore? {
        val ctx = AndroidAppContextHolder.appContext ?: return null
        return HealthDataService.getStore(ctx)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun permissionMap(): LinkedHashMap<String, DataType> = linkedMapOf(
        "blood_glucose" to DataTypes.BLOOD_GLUCOSE,
        "nutrition" to DataTypes.NUTRITION,
        "steps" to DataTypes.STEPS,
        "activity_summary" to DataTypes.ACTIVITY_SUMMARY,
        "exercise" to DataTypes.EXERCISE,
        "sleep" to DataTypes.SLEEP
    )

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun getStatus(): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")

        val byName = permissionMap()
        val permSet = byName.values.map { Permission.of(it, AccessType.READ) }.toSet()
        val grantedSet = withContext(Dispatchers.IO) {
            store.getGrantedPermissions(permSet)
        }

        val grantedNames = mutableListOf<String>()
        val missingNames = mutableListOf<String>()
        for ((logicalName, dataType) in byName) {
            val perm = Permission.of(dataType, AccessType.READ)
            if (grantedSet.contains(perm)) {
                grantedNames.add(logicalName)
            } else {
                missingNames.add(logicalName)
            }
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("available", JsonPrimitive(true))
            put("sdkVersion", JsonPrimitive(SDK_VERSION))
            put("permissionsGranted", buildJsonArray { grantedNames.forEach { add(JsonPrimitive(it)) } })
            put("permissionsMissing", buildJsonArray { missingNames.forEach { add(JsonPrimitive(it)) } })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun requestPermissions(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val activity = AndroidAppContextHolder.currentActivity
            ?: return samsungHealthErrorJson("No active Android Activity for permission request", "NO_ACTIVITY")

        val byName = permissionMap()
        val requestedNames = parseRequestedTypeNames(args.firstOrNull(), byName.keys.toList())
        if (requestedNames.isEmpty()) {
            return samsungHealthErrorJson("No valid Samsung Health data types requested", "INVALID_ARGUMENT")
        }

        val requestedPerms = requestedNames.mapNotNull { byName[it] }
            .map { Permission.of(it, AccessType.READ) }
            .toSet()

        val grantedSet = withContext(Dispatchers.Main.immediate) {
            store.requestPermissions(requestedPerms, activity)
        }

        val grantedNames = mutableListOf<String>()
        val deniedNames = mutableListOf<String>()
        for (name in requestedNames) {
            val dataType = byName[name] ?: continue
            val perm = Permission.of(dataType, AccessType.READ)
            if (grantedSet.contains(perm)) {
                grantedNames.add(name)
            } else {
                deniedNames.add(name)
            }
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("granted", buildJsonArray { grantedNames.forEach { add(JsonPrimitive(it)) } })
            put("denied", buildJsonArray { deniedNames.forEach { add(JsonPrimitive(it)) } })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readBloodGlucose(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val (startMs, endMs) = parseTimeWindow(args)
            ?: return samsungHealthErrorJson("Expected startMs and endMs epoch milliseconds", "INVALID_ARGUMENT")
        val limit = parseLimit(args.getOrNull(2))

        val points = withContext(Dispatchers.IO) {
            readPagedDataPoints(
                store = store,
                limit = limit,
                buildRequest = { pageToken ->
                    DataTypes.BLOOD_GLUCOSE.readDataRequestBuilder
                        .setInstantTimeFilter(InstantTimeFilter.of(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs)))
                        .setOrdering(Ordering.ASC)
                        .apply {
                            if (pageToken != null) setPageToken(pageToken)
                        }
                        .build()
                }
            )
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("records", buildJsonArray {
                points.forEach { add(mapBloodGlucosePoint(it)) }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readNutrition(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val (startMs, endMs) = parseTimeWindow(args)
            ?: return samsungHealthErrorJson("Expected startMs and endMs epoch milliseconds", "INVALID_ARGUMENT")
        val limit = parseLimit(args.getOrNull(2))

        val points = withContext(Dispatchers.IO) {
            readPagedDataPoints(
                store = store,
                limit = limit,
                buildRequest = { pageToken ->
                    DataTypes.NUTRITION.readDataRequestBuilder
                        .setInstantTimeFilter(InstantTimeFilter.of(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs)))
                        .setOrdering(Ordering.ASC)
                        .apply {
                            if (pageToken != null) setPageToken(pageToken)
                        }
                        .build()
                }
            )
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("records", buildJsonArray {
                points.forEach { add(mapNutritionPoint(it)) }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readSteps(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val (startMs, endMs) = parseTimeWindow(args)
            ?: return samsungHealthErrorJson("Expected startMs and endMs epoch milliseconds", "INVALID_ARGUMENT")
        val groupUnit = parseGroupUnit(args.getOrNull(2), defaultUnit = "hourly")
        val unitEnum = if (groupUnit == "daily") LocalTimeGroupUnit.DAILY else LocalTimeGroupUnit.HOURLY

        val zone = ZoneId.systemDefault()
        val startLdt = LocalDateTime.ofInstant(Instant.ofEpochMilli(startMs), zone)
        val endLdt = LocalDateTime.ofInstant(Instant.ofEpochMilli(endMs), zone)

        val buckets = withContext(Dispatchers.IO) {
            readPagedAggregates(
                store = store,
                operation = DataType.StepsType.TOTAL,
                startLdt = startLdt,
                endLdt = endLdt,
                groupUnit = unitEnum
            )
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("groupUnit", JsonPrimitive(groupUnit))
            put("buckets", buildJsonArray {
                for (item in buckets) {
                    val stepsVal = item.value ?: 0L
                    add(buildJsonObject {
                        put("startTimeMs", JsonPrimitive(item.startTime.toEpochMilli()))
                        put("endTimeMs", JsonPrimitive(item.endTime.toEpochMilli()))
                        put("steps", JsonPrimitive(stepsVal))
                    })
                }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readActivitySummary(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val (startMs, endMs) = parseTimeWindow(args)
            ?: return samsungHealthErrorJson("Expected startMs and endMs epoch milliseconds", "INVALID_ARGUMENT")
        val groupUnit = parseGroupUnit(args.getOrNull(2), defaultUnit = "daily")
        val unitEnum = if (groupUnit == "hourly") LocalTimeGroupUnit.HOURLY else LocalTimeGroupUnit.DAILY

        val zone = ZoneId.systemDefault()
        val startLdt = LocalDateTime.ofInstant(Instant.ofEpochMilli(startMs), zone)
        val endLdt = LocalDateTime.ofInstant(Instant.ofEpochMilli(endMs), zone)

        val merged = withContext(Dispatchers.IO) {
            val distances = readPagedAggregates(
                store = store,
                operation = DataType.ActivitySummaryType.TOTAL_DISTANCE,
                startLdt = startLdt,
                endLdt = endLdt,
                groupUnit = unitEnum
            )
            val activeTimes = readPagedAggregates(
                store = store,
                operation = DataType.ActivitySummaryType.TOTAL_ACTIVE_TIME,
                startLdt = startLdt,
                endLdt = endLdt,
                groupUnit = unitEnum
            )
            val activeCals = readPagedAggregates(
                store = store,
                operation = DataType.ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED,
                startLdt = startLdt,
                endLdt = endLdt,
                groupUnit = unitEnum
            )

            val byStart = linkedMapOf<Long, ActivitySummaryBucket>()
            fun ensureBucket(start: Instant, end: Instant): ActivitySummaryBucket {
                val key = start.toEpochMilli()
                return byStart.getOrPut(key) {
                    ActivitySummaryBucket(startTimeMs = key, endTimeMs = end.toEpochMilli())
                }
            }

            for (d in distances) {
                val b = ensureBucket(d.startTime, d.endTime)
                b.distanceM = (d.value ?: 0f).toDouble()
            }
            for (t in activeTimes) {
                val b = ensureBucket(t.startTime, t.endTime)
                val dur: Duration? = t.value
                b.activeTimeMin = if (dur != null) round1(dur.toMillis() / 60000.0) else 0.0
            }
            for (c in activeCals) {
                val b = ensureBucket(c.startTime, c.endTime)
                b.activeCalories = (c.value ?: 0f).toDouble()
            }

            byStart.values.sortedBy { it.startTimeMs }
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("groupUnit", JsonPrimitive(groupUnit))
            put("buckets", buildJsonArray {
                for (b in merged) {
                    add(buildJsonObject {
                        put("startTimeMs", JsonPrimitive(b.startTimeMs))
                        put("endTimeMs", JsonPrimitive(b.endTimeMs))
                        put("distanceM", JsonPrimitive(round1(b.distanceM)))
                        put("activeTimeMin", JsonPrimitive(round1(b.activeTimeMin)))
                        put("activeCalories", JsonPrimitive(round1(b.activeCalories)))
                    })
                }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readExercises(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val (startMs, endMs) = parseTimeWindow(args)
            ?: return samsungHealthErrorJson("Expected startMs and endMs epoch milliseconds", "INVALID_ARGUMENT")

        val points = withContext(Dispatchers.IO) {
            readPagedDataPoints(
                store = store,
                limit = DEFAULT_READ_LIMIT,
                buildRequest = { pageToken ->
                    DataTypes.EXERCISE.readDataRequestBuilder
                        .setInstantTimeFilter(InstantTimeFilter.of(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs)))
                        .setOrdering(Ordering.ASC)
                        .apply {
                            if (pageToken != null) setPageToken(pageToken)
                        }
                        .build()
                }
            )
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("sessions", buildJsonArray {
                for (point in points) {
                    for (sessionJson in mapExercisePointToSessions(point)) {
                        add(sessionJson)
                    }
                }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readChanges(args: List<JsonElement>): JsonObject {
        val store = getStoreOrNull()
            ?: return samsungHealthUnavailableJson("Android context is not available")
        val dataTypeName = args.getOrNull(0)?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
            ?: return samsungHealthErrorJson("Expected dataType ('blood_glucose' | 'nutrition' | 'exercise')", "INVALID_ARGUMENT")
        val sinceMs = parseEpochMs(args.getOrNull(1))
            ?: return samsungHealthErrorJson("Expected sinceMs epoch milliseconds", "INVALID_ARGUMENT")

        val sinceInstant = Instant.ofEpochMilli(sinceMs)
        val changes = withContext(Dispatchers.IO) {
            val builderProvider: (String?) -> ChangedDataRequest<HealthDataPoint> = when (dataTypeName) {
                "blood_glucose" -> { token ->
                    DataTypes.BLOOD_GLUCOSE.changedDataRequestBuilder
                        .setChangeTimeFilter(InstantTimeFilter.since(sinceInstant))
                        .apply { if (token != null) setPageToken(token) }
                        .build()
                }
                "nutrition" -> { token ->
                    DataTypes.NUTRITION.changedDataRequestBuilder
                        .setChangeTimeFilter(InstantTimeFilter.since(sinceInstant))
                        .apply { if (token != null) setPageToken(token) }
                        .build()
                }
                "exercise" -> { token ->
                    DataTypes.EXERCISE.changedDataRequestBuilder
                        .setChangeTimeFilter(InstantTimeFilter.since(sinceInstant))
                        .apply { if (token != null) setPageToken(token) }
                        .build()
                }
                else -> throw IllegalArgumentException("Unsupported change dataType '$dataTypeName'")
            }

            val all = mutableListOf<Change<HealthDataPoint>>()
            var pageToken: String? = null
            do {
                val resp = store.readChanges(builderProvider(pageToken))
                all.addAll(resp.dataList)
                pageToken = resp.pageToken
            } while (!pageToken.isNullOrBlank() && all.size < DEFAULT_READ_LIMIT)
            all
        }

        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("changes", buildJsonArray {
                for (ch in changes) {
                    val isUpsert = ch.changeType == ChangeType.UPSERT
                    val point: HealthDataPoint? = if (isUpsert) ch.upsertDataPoint else null
                    val uid = point?.uid ?: ch.deleteDataUid ?: ""
                    val dataJson: JsonElement = if (point != null) {
                        when (dataTypeName) {
                            "blood_glucose" -> mapBloodGlucosePoint(point)
                            "nutrition" -> mapNutritionPoint(point)
                            "exercise" -> buildJsonObject {
                                put("uid", JsonPrimitive(point.uid))
                                put("sessions", buildJsonArray {
                                    mapExercisePointToSessions(point).forEach { add(it) }
                                })
                            }
                            else -> JsonNull
                        }
                    } else {
                        JsonNull
                    }
                    add(buildJsonObject {
                        put("changeType", JsonPrimitive(ch.changeType.name))
                        put("uid", JsonPrimitive(uid))
                        put("changeTimeMs", JsonPrimitive(ch.changeTime.toEpochMilli()))
                        put("data", dataJson)
                    })
                }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun readPagedDataPoints(
        store: HealthDataStore,
        limit: Int,
        buildRequest: (String?) -> com.samsung.android.sdk.health.data.request.ReadDataRequest<HealthDataPoint>
    ): List<HealthDataPoint> {
        val result = mutableListOf<HealthDataPoint>()
        var pageToken: String? = null
        do {
            val response = store.readData(buildRequest(pageToken))
            for (item in response.dataList) {
                result.add(item)
                if (result.size >= limit) {
                    return result
                }
            }
            pageToken = response.pageToken
        } while (!pageToken.isNullOrBlank())
        return result
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun <T : Any> readPagedAggregates(
        store: HealthDataStore,
        operation: AggregateOperation<T, AggregateRequest.LocalTimeBuilder<T>>,
        startLdt: LocalDateTime,
        endLdt: LocalDateTime,
        groupUnit: LocalTimeGroupUnit
    ): List<AggregatedData<T>> {
        val result = mutableListOf<AggregatedData<T>>()
        var pageToken: String? = null
        do {
            val request = operation.requestBuilder
                .setLocalTimeFilterWithGroup(
                    LocalTimeFilter.of(startLdt, endLdt),
                    LocalTimeGroup.of(groupUnit, 1)
                )
                .setOrdering(Ordering.ASC)
                .apply {
                    if (pageToken != null) setPageToken(pageToken)
                }
                .build()
            val response = store.aggregateData(request)
            result.addAll(response.dataList)
            pageToken = response.pageToken
        } while (!pageToken.isNullOrBlank())
        return result
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mapBloodGlucosePoint(point: HealthDataPoint): JsonObject {
        val glucoseMmol = point.getValue(DataType.BloodGlucoseType.GLUCOSE_LEVEL)
        val glucoseMgdl = glucoseMmol?.let { round1(it.toDouble() * MMOL_TO_MGDL) }
        val insulin = point.getValue(DataType.BloodGlucoseType.INSULIN_INJECTED)
        val mealStatus = point.getValue(DataType.BloodGlucoseType.MEAL_STATUS)
        val mealTime = point.getValue(DataType.BloodGlucoseType.MEAL_TIME)
        val measurementType = point.getValue(DataType.BloodGlucoseType.MEASUREMENT_TYPE)
        val sampleSourceType = point.getValue(DataType.BloodGlucoseType.SAMPLE_SOURCE_TYPE)
        val medTaken = point.getValue(DataType.BloodGlucoseType.MEDICATION_TAKEN)
        val series = point.getValue(DataType.BloodGlucoseType.SERIES_DATA).orEmpty()

        return buildJsonObject {
            put("uid", JsonPrimitive(point.uid))
            put("startTimeMs", JsonPrimitive(point.startTime.toEpochMilli()))
            put("endTimeMs", JsonPrimitive((point.endTime ?: point.startTime).toEpochMilli()))
            put("updateTimeMs", JsonPrimitive((point.updateTime ?: point.startTime).toEpochMilli()))
            put("zoneOffsetSec", point.zoneOffset?.totalSeconds?.let { JsonPrimitive(it) } ?: JsonNull)
            put("glucoseMmol", glucoseMmol?.let { JsonPrimitive(round2(it.toDouble())) } ?: JsonNull)
            put("glucoseMgdl", glucoseMgdl?.let { JsonPrimitive(it) } ?: JsonNull)
            put("insulinInjectedU", insulin?.let { JsonPrimitive(round2(it.toDouble())) } ?: JsonNull)
            put("mealStatus", mealStatus?.name?.let { JsonPrimitive(it) } ?: JsonNull)
            put("mealTimeMs", mealTime?.toEpochMilli()?.let { JsonPrimitive(it) } ?: JsonNull)
            put("measurementType", measurementType?.name?.let { JsonPrimitive(it) } ?: JsonNull)
            put("sampleSourceType", sampleSourceType?.name?.let { JsonPrimitive(it) } ?: JsonNull)
            put("medicationTaken", medTaken?.let { JsonPrimitive(it) } ?: JsonNull)
            put("series", buildJsonArray {
                for (entry in series) {
                    val entryMmol = entry.glucose.toDouble()
                    add(buildJsonObject {
                        put("glucoseMmol", JsonPrimitive(round2(entryMmol)))
                        put("glucoseMgdl", JsonPrimitive(round1(entryMmol * MMOL_TO_MGDL)))
                        put("timestampMs", JsonPrimitive(entry.timestamp.toEpochMilli()))
                    })
                }
            })
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mapNutritionPoint(point: HealthDataPoint): JsonObject {
        val mealType = point.getValue(DataType.NutritionType.MEAL_TYPE)
        val title = point.getValue(DataType.NutritionType.TITLE)
        val calories = point.getValue(DataType.NutritionType.CALORIES)
        val carbs = point.getValue(DataType.NutritionType.CARBOHYDRATE)
        val fiber = point.getValue(DataType.NutritionType.DIETARY_FIBER)
        val sugar = point.getValue(DataType.NutritionType.SUGAR)
        val protein = point.getValue(DataType.NutritionType.PROTEIN)
        val fat = point.getValue(DataType.NutritionType.TOTAL_FAT)

        return buildJsonObject {
            put("uid", JsonPrimitive(point.uid))
            put("startTimeMs", JsonPrimitive(point.startTime.toEpochMilli()))
            put("endTimeMs", JsonPrimitive((point.endTime ?: point.startTime).toEpochMilli()))
            put("updateTimeMs", JsonPrimitive((point.updateTime ?: point.startTime).toEpochMilli()))
            put("zoneOffsetSec", point.zoneOffset?.totalSeconds?.let { JsonPrimitive(it) } ?: JsonNull)
            put("mealType", mealType?.name?.let { JsonPrimitive(it) } ?: JsonNull)
            put("title", title?.let { JsonPrimitive(it) } ?: JsonNull)
            put("calories", calories?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
            put("carbsG", carbs?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
            put("fiberG", fiber?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
            put("sugarG", sugar?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
            put("proteinG", protein?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
            put("fatG", fat?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mapExercisePointToSessions(point: HealthDataPoint): List<JsonObject> {
        val sessions = point.getValue(DataType.ExerciseType.SESSIONS).orEmpty()
        if (sessions.isEmpty()) {
            val typeName = point.getValue(DataType.ExerciseType.EXERCISE_TYPE)?.name ?: "UNKNOWN"
            val title = point.getValue(DataType.ExerciseType.CUSTOM_TITLE) ?: ""
            val startMs = point.startTime.toEpochMilli()
            val endMs = (point.endTime ?: point.startTime).toEpochMilli()
            return listOf(
                buildJsonObject {
                    put("uid", JsonPrimitive(point.uid))
                    put("startTimeMs", JsonPrimitive(startMs))
                    put("endTimeMs", JsonPrimitive(endMs))
                    put("durationMin", JsonPrimitive(round1((endMs - startMs) / 60000.0)))
                    put("exerciseType", JsonPrimitive(typeName))
                    put("customTitle", JsonPrimitive(title))
                    put("distanceM", JsonNull)
                    put("calories", JsonNull)
                    put("meanHeartRate", JsonNull)
                    put("comment", JsonPrimitive(""))
                }
            )
        }

        val fallbackType = point.getValue(DataType.ExerciseType.EXERCISE_TYPE)?.name ?: "UNKNOWN"
        val fallbackTitle = point.getValue(DataType.ExerciseType.CUSTOM_TITLE) ?: ""

        return sessions.map { s ->
            val startMs = s.startTime.toEpochMilli()
            val endMs = s.endTime.toEpochMilli()
            val durMin = round1(s.duration.toMillis() / 60000.0)
            buildJsonObject {
                put("uid", JsonPrimitive(point.uid))
                put("startTimeMs", JsonPrimitive(startMs))
                put("endTimeMs", JsonPrimitive(endMs))
                put("durationMin", JsonPrimitive(durMin))
                put("exerciseType", JsonPrimitive(s.exerciseType.name))
                put("customTitle", JsonPrimitive(s.customTitle ?: fallbackTitle))
                put("distanceM", s.distance?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
                put("calories", JsonPrimitive(round1(s.calories.toDouble())))
                put("meanHeartRate", s.meanHeartRate?.let { JsonPrimitive(round1(it.toDouble())) } ?: JsonNull)
                put("comment", JsonPrimitive(s.comment ?: ""))
            }
        }
    }

    private fun parseRequestedTypeNames(arg: JsonElement?, defaultAll: List<String>): List<String> {
        if (arg == null || arg is JsonNull) return defaultAll
        val parsedArray: JsonArray? = when (arg) {
            is JsonArray -> arg
            is JsonPrimitive -> {
                val text = arg.contentOrNull?.trim().orEmpty()
                if (text.isEmpty()) {
                    null
                } else if (text.startsWith("[")) {
                    runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull()
                } else {
                    JsonArray(text.split(',').map { JsonPrimitive(it.trim()) })
                }
            }
            else -> null
        }
        val names = parsedArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return if (names.isEmpty()) defaultAll else names
    }

    private fun parseEpochMs(arg: JsonElement?): Long? {
        val prim = arg as? JsonPrimitive ?: return null
        return prim.longOrNull ?: prim.doubleOrNull?.takeIf { it.isFinite() }?.toLong()
    }

    private fun parseTimeWindow(args: List<JsonElement>): Pair<Long, Long>? {
        val startMs = parseEpochMs(args.getOrNull(0)) ?: return null
        val endMs = parseEpochMs(args.getOrNull(1)) ?: return null
        if (endMs < startMs) return null
        return startMs to endMs
    }

    private fun parseLimit(arg: JsonElement?): Int {
        val prim = arg as? JsonPrimitive ?: return DEFAULT_READ_LIMIT
        val raw = prim.intOrNull ?: prim.doubleOrNull?.takeIf { it.isFinite() }?.toInt() ?: return DEFAULT_READ_LIMIT
        return raw.coerceIn(1, 10000)
    }

    private fun parseGroupUnit(arg: JsonElement?, defaultUnit: String): String {
        val raw = arg?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
        return when (raw) {
            "hourly", "daily" -> raw
            else -> defaultUnit
        }
    }

    private fun round1(x: Double): Double = (x * 10.0).roundToInt() / 10.0

    private fun round2(x: Double): Double = (x * 100.0).roundToInt() / 100.0

    private data class ActivitySummaryBucket(
        val startTimeMs: Long,
        val endTimeMs: Long,
        var distanceM: Double = 0.0,
        var activeTimeMin: Double = 0.0,
        var activeCalories: Double = 0.0
    )
}

object AndroidSamsungHealthFeatureModuleFactory : FeatureModuleFactory {
    override val type: String = SAMSUNG_HEALTH_MODULE_TYPE
    override val exposedFunctions: Set<String> = SAMSUNG_HEALTH_EXPOSED_FUNCTIONS

    override suspend fun create(definition: ModuleDefinition): FeatureModule {
        return AndroidSamsungHealthFeatureModule()
    }
}
