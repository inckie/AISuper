package com.damn.aisuper.calendar

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidCalendarTest {
    @Test
    fun allDayEventsKeepTheirDateInEveryTimeZone() {
        val saved = TimeZone.getDefault()
        try {
            val date = LocalDate.of(2026, 12, 25)
            val utcMs = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            for (zone in listOf("America/New_York", "UTC", "Pacific/Auckland")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(date.atStartOfDay(ZoneId.of(zone)).toInstant().toEpochMilli(), allDayUtcToLocal(utcMs))
            }
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    @Test
    fun findsMeetingLinks() {
        assertEquals("https://us02web.zoom.us/j/1?pwd=a", meetingLink("Join: https://us02web.zoom.us/j/1?pwd=a now"))
        assertNull(meetingLink("https://example.com/x"))
    }
}
