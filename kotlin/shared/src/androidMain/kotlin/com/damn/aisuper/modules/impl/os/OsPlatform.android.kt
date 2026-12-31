package com.damn.aisuper.modules.impl.os

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import java.util.Locale

internal actual val osPlatform: OsPlatform = AndroidOs

private object AndroidOs : OsPlatform {
    private val context: Context? get() = AndroidAppContextHolder.appContext

    override suspend fun battery(): OsBattery? {
        // The last ACTION_BATTERY_CHANGED is sticky, so this needs no receiver.
        val state = context?.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        if (!state.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null
        val level = state.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = state.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return OsBattery(
            level = if (level >= 0 && scale > 0) level * 100 / scale else null,
            charging = state.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        )
    }

    override suspend fun locale(): String = Locale.getDefault().toLanguageTag()

    override suspend fun isDarkTheme(): Boolean? =
        when (context?.resources?.configuration?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK)) {
            Configuration.UI_MODE_NIGHT_YES -> true
            Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }

    @SuppressLint("MissingPermission") // The manifest of the app declares ACCESS_NETWORK_STATE.
    override suspend fun network(): OsNetwork? {
        val manager = context?.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = manager.getNetworkCapabilities(manager.activeNetwork) ?: return OsNetwork(false, "none")
        return OsNetwork(
            connected = true,
            type = when {
                network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "other"
            }
        )
    }

    override suspend fun setClipboard(text: String): Boolean {
        val clipboard = context?.getSystemService(ClipboardManager::class.java) ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText(null, text))
        return true
    }
}
