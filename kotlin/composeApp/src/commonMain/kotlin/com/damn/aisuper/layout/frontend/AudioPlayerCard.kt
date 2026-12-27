package com.damn.aisuper.layout.frontend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.damn.aisuper.layout.AudioPlayerWidget
import com.damn.aisuper.layout.StyleRule
import com.damn.aisuper.layout.StyleSheet
import com.damn.aisuper.layout.applyStyleRule
import com.damn.aisuper.layout.layoutModifier
import com.damn.aisuper.layout.normalizeImageDataUri
import com.damn.aisuper.layout.parseColorOrNull
import com.damn.aisuper.layout.stringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Shared in-app media card styled after Android 13–16 MediaStyle notifications:
 * compact artwork + title/subtitle + morphing squircle/circle Play/Pause button on top,
 * compact Stop icon + timeline/live bar + status indicator along the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerCard(
    widget: AudioPlayerWidget,
    values: Map<String, JsonElement>,
    style: StyleRule,
    styleSheet: StyleSheet?,
    modifier: Modifier = Modifier,
    onModuleCommand: (String, String, String, List<JsonElement>) -> Unit
) {
    val prefix = "${widget.player}.media"
    val phase = values["$prefix.state"]?.stringOrNull() ?: "idle"
    val positionMs = values["$prefix.positionMs"]?.stringOrNull()?.toLongOrNull() ?: 0L
    val durationMs = values["$prefix.durationMs"]?.stringOrNull()?.toLongOrNull()?.takeIf { it > 0L }
    val title = values["$prefix.title"]?.stringOrNull()?.takeIf { it.isNotBlank() } ?: widget.title
    val subtitle = values["$prefix.subtitle"]?.stringOrNull()?.takeIf { it.isNotBlank() }
    val artworkUrl = values["$prefix.artworkUrl"]?.stringOrNull()?.takeIf { it.isNotBlank() }
    val errorText = values["$prefix.error"]?.stringOrNull()?.takeIf { it.isNotBlank() }
    val isLive = durationMs == null && (phase == "playing" || phase == "paused" || phase == "loading")
    val isActivePlayback = phase == "playing" || phase == "loading"

    val textColor = parseColorOrNull(style.textColor) ?: Color(0xFF0F172A)
    val mutedColor = textColor.copy(alpha = 0.7f)
    val accentColor = parseColorOrNull(styleSheet?.tokens?.accentColor) ?: Color(0xFF2563EB)
    val errorColor = parseColorOrNull(styleSheet?.tokens?.destructiveColor) ?: Color(0xFFDC2626)

    var scrubbing by remember(widget.player) { mutableStateOf(false) }
    var scrubFraction by remember(widget.player) { mutableStateOf(0f) }
    val sliderValue = if (durationMs != null) {
        if (scrubbing) scrubFraction else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = modifier.then(widget.layoutModifier()).applyStyleRule(style),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top row: artwork, track metadata, morphing Play/Pause button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (artworkUrl != null) {
                AsyncImage(
                    model = normalizeImageDataUri(artworkUrl),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(22.dp)) {
                        val barW = size.width * 0.16f
                        val gap = size.width * 0.12f
                        val totalW = barW * 3 + gap * 2
                        val startX = (size.width - totalW) / 2f
                        val heights = floatArrayOf(0.45f, 0.9f, 0.6f)
                        heights.forEachIndexed { idx, frac ->
                            val h = size.height * frac
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(startX + idx * (barW + gap), (size.height - h) / 2f),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = textColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        color = mutedColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val toggleShape = if (isActivePlayback) RoundedCornerShape(14.dp) else CircleShape
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(toggleShape)
                    .background(accentColor)
                    .clickable {
                        onModuleCommand(
                            "audioPlayer",
                            widget.player,
                            if (isActivePlayback) "pause" else "play",
                            emptyList()
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                when (phase) {
                    "loading" -> CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    "playing" -> Canvas(modifier = Modifier.size(16.dp)) {
                        val barW = size.width * 0.30f
                        val gap = size.width * 0.24f
                        val startX = (size.width - (barW * 2 + gap)) / 2f
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(startX, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(barW * 0.3f, barW * 0.3f)
                        )
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(startX + barW + gap, 0f),
                            size = Size(barW, size.height),
                            cornerRadius = CornerRadius(barW * 0.3f, barW * 0.3f)
                        )
                    }
                    else -> Canvas(modifier = Modifier.size(16.dp)) {
                        val path = Path().apply {
                            moveTo(size.width * 0.22f, size.height * 0.12f)
                            lineTo(size.width * 0.88f, size.height * 0.50f)
                            lineTo(size.width * 0.22f, size.height * 0.88f)
                            close()
                        }
                        drawPath(path, color = Color.White)
                    }
                }
            }
        }

        if (errorText != null) {
            Text(
                text = errorText,
                color = errorColor,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Bottom transport & timeline section
        val stopEnabled = phase != "idle"
        if (durationMs != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(textColor.copy(alpha = 0.10f))
                            .alpha(if (stopEnabled) 1f else 0.4f)
                            .clickable(enabled = stopEnabled) {
                                onModuleCommand("audioPlayer", widget.player, "stop", emptyList())
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(11.dp)) {
                            drawRoundRect(
                                color = textColor,
                                size = size,
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            )
                        }
                    }
                    Text(
                        text = "-15s",
                        color = mutedColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                val backMs = (positionMs - 15_000L).coerceAtLeast(0L)
                                onModuleCommand("audioPlayer", widget.player, "seek", listOf(JsonPrimitive(backMs)))
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    val sliderState = remember(widget.player) { SliderState(value = sliderValue) }
                    if (!scrubbing) {
                        sliderState.value = sliderValue
                    }
                    Slider(
                        state = sliderState,
                        onValueChange = {
                            scrubbing = true
                            scrubFraction = it
                            sliderState.value = it
                        },
                        onValueChangeFinished = {
                            val targetMs = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                            scrubbing = false
                            onModuleCommand("audioPlayer", widget.player, "seek", listOf(JsonPrimitive(targetMs)))
                        },
                        thumb = {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                        },
                        track = { state ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(textColor.copy(alpha = 0.16f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(state.value.coerceIn(0f, 1f))
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(accentColor)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).height(24.dp)
                    )
                    Text(
                        text = "+15s",
                        color = mutedColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                val fwdMs = (positionMs + 15_000L).coerceAtMost(durationMs)
                                onModuleCommand("audioPlayer", widget.player, "seek", listOf(JsonPrimitive(fwdMs)))
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 72.dp, end = 34.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatAudioTime(if (scrubbing) (scrubFraction * durationMs).toLong() else positionMs),
                        color = mutedColor,
                        fontSize = 11.sp
                    )
                    Text(
                        text = formatAudioTime(durationMs),
                        color = mutedColor,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(textColor.copy(alpha = 0.10f))
                        .alpha(if (stopEnabled) 1f else 0.4f)
                        .clickable(enabled = stopEnabled) {
                            onModuleCommand("audioPlayer", widget.player, "stop", emptyList())
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(11.dp)) {
                        drawRoundRect(
                            color = textColor,
                            size = size,
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }
                Text(
                    text = when (phase) {
                        "loading" -> "Connecting…"
                        "playing", "paused" -> formatAudioTime(positionMs)
                        "error" -> "Playback failed"
                        else -> "Ready"
                    },
                    color = mutedColor,
                    fontSize = 11.sp
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (phase == "playing" || phase == "loading") accentColor.copy(alpha = 0.35f)
                            else textColor.copy(alpha = 0.12f)
                        )
                )
                val badgeBg = when (phase) {
                    "error" -> errorColor.copy(alpha = 0.14f)
                    "playing" -> accentColor.copy(alpha = 0.14f)
                    else -> textColor.copy(alpha = 0.08f)
                }
                val badgeFg = when (phase) {
                    "error" -> errorColor
                    "playing" -> accentColor
                    else -> mutedColor
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (phase == "playing") {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                    }
                    Text(
                        text = audioStatusLabel(phase, isLive),
                        color = badgeFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
