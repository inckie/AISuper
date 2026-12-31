package com.damn.aisuper.modules.impl.os

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.windows.CF_UNICODETEXT
import platform.windows.CloseClipboard
import platform.windows.EmptyClipboard
import platform.windows.GMEM_MOVEABLE
import platform.windows.GetProcAddress
import platform.windows.GetSystemPowerStatus
import platform.windows.GetUserDefaultLocaleName
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalUnlock
import platform.windows.HKEY_CURRENT_USER
import platform.windows.LoadLibraryW
import platform.windows.OpenClipboard
import platform.windows.RRF_RT_REG_DWORD
import platform.windows.RegGetValueW
import platform.windows.SYSTEM_POWER_STATUS
import platform.windows.SetClipboardData

internal actual val osPlatform: OsPlatform = NativeWindowsOs

@OptIn(ExperimentalForeignApi::class)
private object NativeWindowsOs : OsPlatform {
    override suspend fun battery(): OsBattery? = memScoped {
        val status = alloc<SYSTEM_POWER_STATUS>()
        if (GetSystemPowerStatus(status.ptr) == 0) return null
        val flag = status.BatteryFlag.toInt()
        if (flag == 255 || flag and 128 != 0) return null // unknown, or no battery
        OsBattery(
            level = status.BatteryLifePercent.toInt().takeIf { it <= 100 },
            charging = when (status.ACLineStatus.toInt()) {
                0 -> false
                1 -> true
                else -> null
            }
        )
    }

    override suspend fun locale(): String? = memScoped {
        val name = allocArray<UShortVar>(85) // LOCALE_NAME_MAX_LENGTH
        if (GetUserDefaultLocaleName(name, 85) == 0) null else name.toKStringFromUtf16()
    }

    override suspend fun isDarkTheme(): Boolean? = memScoped {
        val light = alloc<UIntVar>()
        val size = alloc<UIntVar>().apply { value = sizeOf<UIntVar>().convert() }
        val result = RegGetValueW(
            HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme",
            RRF_RT_REG_DWORD.convert(), null, light.ptr, size.ptr
        )
        if (result == 0) light.value == 0u else null
    }

    /**
     * Virtual adapters are always up, so this looks for a route to the internet instead.
     * Kotlin/Native has no bindings for iphlpapi.dll, so its functions are looked up by name.
     */
    override suspend fun network(): OsNetwork? = memScoped {
        val library = LoadLibraryW("iphlpapi.dll")
        val getBestInterface = GetProcAddress(library, "GetBestInterface")
            ?.reinterpret<CFunction<(UInt, CPointer<UIntVar>) -> UInt>>() ?: return null
        val getIfEntry = GetProcAddress(library, "GetIfEntry")
            ?.reinterpret<CFunction<(CPointer<UIntVar>) -> UInt>>() ?: return null

        val index = alloc<UIntVar>()
        if (getBestInterface(0x08080808u, index.ptr) != 0u) return OsNetwork(false, "none")
        // MIB_IFROW is 860 bytes: a name of 256 wide characters, dwIndex, dwType and more.
        val row = allocArray<UIntVar>(215)
        row[128] = index.value
        val type = if (getIfEntry(row) == 0u) row[129].toInt() else 0
        OsNetwork(
            connected = true,
            type = when (type) {
                6 -> "ethernet" // IF_TYPE_ETHERNET_CSMACD
                71 -> "wifi" // IF_TYPE_IEEE80211
                243, 244 -> "cellular" // IF_TYPE_WWANPP, IF_TYPE_WWANPP2
                else -> null
            }
        )
    }

    override suspend fun setClipboard(text: String): Boolean {
        val chars = (text + '\u0000').toCharArray()
        val size = chars.size * 2
        if (OpenClipboard(null) == 0) return false
        try {
            EmptyClipboard()
            val memory = GlobalAlloc(GMEM_MOVEABLE.convert(), size.convert()) ?: return false
            chars.usePinned { memcpy(GlobalLock(memory), it.addressOf(0), size.convert()) }
            GlobalUnlock(memory)
            // Windows owns the memory once this succeeds.
            if (SetClipboardData(CF_UNICODETEXT.convert(), memory) != null) return true
            GlobalFree(memory)
            return false
        } finally {
            CloseClipboard()
        }
    }
}
