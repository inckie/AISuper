package com.damn.aisuper.ambient

import com.damn.aisuper.rpc.currentTimeMillis
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.enums.EnumEntries

/**
 * Scripts, pods and AI tools write these words, so letter case is ignored and anything else becomes [default]:
 * one odd word must not discard the whole report.
 */
internal abstract class TolerantEnumSerializer<T : Enum<T>>(name: String, private val entries: EnumEntries<T>, private val default: T) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): T {
        val word = if (decoder is JsonDecoder) (decoder.decodeJsonElement() as? JsonPrimitive)?.contentOrNull else decoder.decodeString()
        return entries.find { it.name.equals(word?.trim(), ignoreCase = true) } ?: default
    }
}

internal object TileSizeHintSerializer : TolerantEnumSerializer<TileSizeHint>("TileSizeHint", TileSizeHint.entries, TileSizeHint.MEDIUM)
internal object TileHealthSerializer : TolerantEnumSerializer<TileHealth>("TileHealth", TileHealth.entries, TileHealth.IDLE)

@Serializable(with = TileSizeHintSerializer::class)
enum class TileSizeHint {
    SMALL,
    MEDIUM,
    WIDE
}

@Serializable(with = TileHealthSerializer::class)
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
