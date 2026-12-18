package com.damn.aisuper.ambient

import com.damn.aisuper.rpc.RpcLock
import com.damn.aisuper.rpc.SurfaceRegistry
import com.damn.aisuper.rpc.Surfaces
import com.damn.aisuper.rpc.currentTimeMillis
import com.damn.aisuper.rpc.withRpcLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Thread-safe registry of ambient [TileReport]s emitted by Pods, surfaces, and applets.
 *
 * Drives FluentOS Live Tiles, AISuper Android Glance App Widgets, and `cui-app` summary cards
 * from one shared schema, broadcasting `notifications/tileUpdated` and `notifications/tileRemoved`
 * via [SurfaceRegistry].
 */
open class TileReportRegistry {

    private val lock = RpcLock()
    private val reports = linkedMapOf<String, TileReport>()

    private val _state = MutableStateFlow<Map<String, TileReport>>(emptyMap())
    val state: StateFlow<Map<String, TileReport>> = _state.asStateFlow()

    fun publish(
        report: TileReport,
        notifyRegistry: SurfaceRegistry? = Surfaces
    ): TileReport {
        val cleanId = report.surfaceId.trim()
        require(cleanId.isNotEmpty()) { "TileReport surfaceId must not be empty" }
        val normalized = report.copy(
            surfaceId = cleanId,
            updatedAtMs = if (report.updatedAtMs > 0L) report.updatedAtMs else currentTimeMillis()
        )
        withRpcLock(lock) {
            reports[cleanId] = normalized
            _state.value = reports.toMap()
        }
        notifyRegistry?.emitNotification(
            method = NOTIFICATION_TILE_UPDATED,
            params = buildJsonObject {
                put("surfaceId", normalized.surfaceId)
                put("health", normalized.health.name)
                put("title", normalized.title)
                put("updatedAtMs", normalized.updatedAtMs)
            },
            surface = normalized.surfaceId
        )
        return normalized
    }

    fun remove(
        surfaceId: String,
        notifyRegistry: SurfaceRegistry? = Surfaces
    ): Boolean {
        val cleanId = surfaceId.trim()
        val removed = withRpcLock(lock) {
            val prev = reports.remove(cleanId)
            if (prev != null) {
                _state.value = reports.toMap()
                true
            } else {
                false
            }
        }
        if (removed) {
            notifyRegistry?.emitNotification(
                method = NOTIFICATION_TILE_REMOVED,
                params = buildJsonObject {
                    put("surfaceId", cleanId)
                },
                surface = cleanId
            )
        }
        return removed
    }

    fun get(surfaceId: String): TileReport? = withRpcLock(lock) { reports[surfaceId.trim()] }

    fun list(): List<TileReport> = withRpcLock(lock) { reports.values.toList() }

    fun clear() {
        withRpcLock(lock) {
            if (reports.isNotEmpty()) {
                reports.clear()
                _state.value = emptyMap()
            }
        }
    }

    companion object {
        const val NOTIFICATION_TILE_UPDATED = "notifications/tileUpdated"
        const val NOTIFICATION_TILE_REMOVED = "notifications/tileRemoved"
    }
}

object TileReports : TileReportRegistry()
