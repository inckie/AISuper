package com.damn.aisuper.modules.impl.os

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OsPlatformJvmTest {
    @Test
    fun readsTheToolsOfWindows() {
        assertEquals(OsBattery(85, false), parsePowerStatus("85|Offline|High\r\n"))
        assertEquals(OsBattery(60, true), parsePowerStatus("60|Online|High, Charging\r\n"))
        assertNull(parsePowerStatus("100|Online|NoSystemBattery\r\n"))
        assertEquals(true, parseAppsUseLightTheme("    AppsUseLightTheme    REG_DWORD    0x0\r\n"))
        assertEquals(false, parseAppsUseLightTheme("    AppsUseLightTheme    REG_DWORD    0x1\r\n"))
        assertNull(parseAppsUseLightTheme(""))
    }

    /** Runs the real commands of the computer that runs the test. They may find nothing, but must not throw. */
    @Test
    fun asksTheRealSystem() = runBlocking<Unit> {
        println("battery=${osPlatform.battery()} dark=${osPlatform.isDarkTheme()} network=${osPlatform.network()}")
        assertNotNull(osPlatform.locale())
    }
}
