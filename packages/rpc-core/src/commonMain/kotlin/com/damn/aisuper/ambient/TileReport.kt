package com.damn.aisuper.ambient

import com.damn.aisuper.rpc.currentTimeMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
enum class TileSizeHint {
    SMALL,
    MEDIUM,
    WIDE
}

@Serializable
enum class TileHealth {
    HEALTHY,
    WARNING,
    ERROR,
    IDLE,
    SYNCING
}

@Serializable
data class TileMetric(
    val label: String,
    val value: String,
    val unit: String? = null,
    val trend: String? = null
)

@Serializable
data class TileAction(
    val id: String,
    val label: String,
    val action: String,
    val args: List<JsonElement> = emptyList(),
    val isDestructive: Boolean = false
)

@Serializable
data class TileFace(
    val headline: String,
    val subheadline: String = "",
    val body: String = "",
    val badge: String? = null,
    val metrics: List<TileMetric> = emptyList(),
    val actions: List<TileAction> = emptyList()
)

@Serializable
data class TileReport(
    val surfaceId: String,
    val title: String,
    val subtitle: String = "",
    val accentColor: String? = null,
    val health: TileHealth = TileHealth.IDLE,
    val sizeHint: TileSizeHint = TileSizeHint.MEDIUM,
    val front: TileFace,
    val back: TileFace? = null,
    val widgetLayoutPath: String? = null,
    val widgetLayout: JsonObject? = null,
    val updatedAtMs: Long = currentTimeMillis()
)
