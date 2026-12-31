package com.damn.aisuper.modules.impl.os

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.Network.nw_interface_type_cellular
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_interface_type_wired
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryState
import platform.UIKit.UIPasteboard
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle
import platform.darwin.dispatch_get_main_queue

internal actual val osPlatform: OsPlatform = IosOs

private object IosOs : OsPlatform {
    override suspend fun battery(): OsBattery? = withContext(Dispatchers.Main) {
        val device = UIDevice.currentDevice
        device.batteryMonitoringEnabled = true
        when (device.batteryState) {
            UIDeviceBatteryState.UIDeviceBatteryStateUnknown -> null // The simulator has no battery.
            UIDeviceBatteryState.UIDeviceBatteryStateUnplugged -> OsBattery((device.batteryLevel * 100).toInt(), false)
            else -> OsBattery((device.batteryLevel * 100).toInt(), true)
        }
    }

    override suspend fun locale(): String = NSLocale.currentLocale.localeIdentifier

    override suspend fun isDarkTheme(): Boolean? = withContext(Dispatchers.Main) {
        when (UIScreen.mainScreen.traitCollection.userInterfaceStyle) {
            UIUserInterfaceStyle.UIUserInterfaceStyleDark -> true
            UIUserInterfaceStyle.UIUserInterfaceStyleLight -> false
            else -> null
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    override suspend fun network(): OsNetwork? {
        val answer = CompletableDeferred<OsNetwork>()
        val monitor = nw_path_monitor_create()
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_set_update_handler(monitor) { path ->
            answer.complete(
                when {
                    nw_path_get_status(path) != nw_path_status_satisfied -> OsNetwork(false, "none")
                    nw_path_uses_interface_type(path, nw_interface_type_wifi) -> OsNetwork(true, "wifi")
                    nw_path_uses_interface_type(path, nw_interface_type_cellular) -> OsNetwork(true, "cellular")
                    nw_path_uses_interface_type(path, nw_interface_type_wired) -> OsNetwork(true, "ethernet")
                    else -> OsNetwork(true, "other")
                }
            )
        }
        nw_path_monitor_start(monitor)
        return try {
            withTimeoutOrNull(2000) { answer.await() }
        } finally {
            nw_path_monitor_cancel(monitor)
        }
    }

    override suspend fun setClipboard(text: String): Boolean = withContext(Dispatchers.Main) {
        UIPasteboard.generalPasteboard.string = text
        true
    }
}
