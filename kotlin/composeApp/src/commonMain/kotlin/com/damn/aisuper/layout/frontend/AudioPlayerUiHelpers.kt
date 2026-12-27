package com.damn.aisuper.layout.frontend

/** Formats milliseconds as `MM:SS` or `H:MM:SS`, clamping negative values to `00:00`. */
fun formatAudioTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val mm = minutes.toString().padStart(2, '0')
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$mm:$ss" else "$mm:$ss"
}

/** Human-readable status badge label for an [com.damn.aisuper.layout.AudioPlayerWidget]. */
fun audioStatusLabel(phase: String, isLive: Boolean): String = when (phase) {
    "playing" -> if (isLive) "LIVE" else "Playing"
    "loading" -> "Buffering…"
    "paused" -> "Paused"
    "error" -> "Error"
    "ready" -> "Ready"
    else -> "Idle"
}
