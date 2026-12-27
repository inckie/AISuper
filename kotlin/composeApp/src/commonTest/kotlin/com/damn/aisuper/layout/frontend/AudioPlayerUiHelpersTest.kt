package com.damn.aisuper.layout.frontend

import kotlin.test.Test
import kotlin.test.assertEquals

class AudioPlayerUiHelpersTest {
    @Test
    fun formatAudioTimeFormatsSecondsMinutesAndHours() {
        assertEquals("00:00", formatAudioTime(0L))
        assertEquals("00:00", formatAudioTime(-5000L))
        assertEquals("01:19", formatAudioTime(79_576L))
        assertEquals("10:05", formatAudioTime(605_000L))
        assertEquals("1:01:01", formatAudioTime(3_661_000L))
    }

    @Test
    fun audioStatusLabelMapsPhasesAndLiveState() {
        assertEquals("LIVE", audioStatusLabel("playing", isLive = true))
        assertEquals("Playing", audioStatusLabel("playing", isLive = false))
        assertEquals("Buffering…", audioStatusLabel("loading", isLive = true))
        assertEquals("Paused", audioStatusLabel("paused", isLive = false))
        assertEquals("Error", audioStatusLabel("error", isLive = false))
        assertEquals("Ready", audioStatusLabel("ready", isLive = false))
        assertEquals("Idle", audioStatusLabel("idle", isLive = false))
    }
}
