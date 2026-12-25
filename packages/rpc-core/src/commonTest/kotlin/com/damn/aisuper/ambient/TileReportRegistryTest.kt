package com.damn.aisuper.ambient

import com.damn.aisuper.rpc.SurfaceRegistry
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TileReportRegistryTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun publishGetListRemoveAndNotificationRoundTrip() = runTest {
        val tileRegistry = TileReportRegistry()
        val surfaceRegistry = SurfaceRegistry()
        val events = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            surfaceRegistry.notifications.take(2).toList().forEach { events.add(it.method) }
        }

        val report = TileReport(
            surfaceId = "weather_pod",
            title = "Miami Weather",
            subtitle = "Live Forecast",
            accentColor = "#0284c7",
            health = TileHealth.HEALTHY,
            sizeHint = TileSizeHint.WIDE,
            front = TileFace(
                headline = "78°F Sunny",
                subheadline = "Feels like 80°F",
                badge = "OK",
                metrics = listOf(TileMetric(label = "Humidity", value = "62", unit = "%")),
                actions = listOf(
                    TileAction(
                        id = "refresh",
                        label = "Refresh",
                        action = "refreshWeather",
                        args = listOf(JsonPrimitive("miami"))
                    )
                )
            ),
            back = TileFace(
                headline = "5-Day Outlook",
                body = "Clear skies through Friday"
            ),
            widgetLayout = buildJsonObject {
                put("type", "Text")
                put("text", "78°F")
            }
        )

        val encoded = json.encodeToString(TileReport.serializer(), report)
        val decoded = json.decodeFromString(TileReport.serializer(), encoded)
        assertEquals(report.surfaceId, decoded.surfaceId)
        assertEquals(TileSizeHint.WIDE, decoded.sizeHint)
        assertEquals(1, decoded.front.metrics.size)
        assertEquals(1, decoded.front.actions.size)
        assertNotNull(decoded.back)
        assertNotNull(decoded.widgetLayout)

        tileRegistry.publish(decoded, notifyRegistry = surfaceRegistry)
        assertEquals(1, tileRegistry.list().size)
        assertEquals("78°F Sunny", tileRegistry.get("weather_pod")?.front?.headline)

        assertTrue(tileRegistry.remove("weather_pod", notifyRegistry = surfaceRegistry))
        assertNull(tileRegistry.get("weather_pod"))
        assertFalse(tileRegistry.remove("weather_pod", notifyRegistry = surfaceRegistry))

        job.join()
        assertEquals(
            listOf(
                TileReportRegistry.NOTIFICATION_TILE_UPDATED,
                TileReportRegistry.NOTIFICATION_TILE_REMOVED
            ),
            events
        )
    }

    @Test
    fun oddWordsFallBackToTheDefaultsAndKeepTheReport() {
        fun read(health: String, size: String) = json.decodeFromString<TileReport>(
            """{"surfaceId":"s","title":"t","health":$health,"sizeHint":$size,"front":{"headline":"h"}}"""
        ).let { it.health to it.sizeHint }

        assertEquals(TileHealth.HEALTHY to TileSizeHint.WIDE, read("\"healthy\"", "\" Wide \""))
        for (odd in listOf("\"DEGRADED\"", "null", "3", "{}", "[1]")) {
            assertEquals(TileHealth.IDLE to TileSizeHint.MEDIUM, read(odd, odd))
        }
        val written = Json.encodeToString(TileReport("s", "t", health = TileHealth.ERROR, sizeHint = TileSizeHint.SMALL, front = TileFace("h")))
        assertTrue("\"health\":\"ERROR\",\"sizeHint\":\"SMALL\"" in written, written)
    }
}
