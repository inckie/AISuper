package com.damn.aisuper.modules.impl.os

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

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

    override fun changes(value: OsValue): Flow<Unit> {
        val context = context ?: return super.changes(value)
        return when (value) {
            OsValue.battery -> batteryChanges(context)
            OsValue.locale, OsValue.theme -> configurationChanges(context)
            OsValue.network -> networkChanges(context)
        }
    }

    private fun batteryChanges(context: Context): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private fun configurationChanges(context: Context): Flow<Unit> = callbackFlow {
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                trySend(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        }
        context.registerComponentCallbacks(callbacks)
        awaitClose { context.unregisterComponentCallbacks(callbacks) }
    }

    @SuppressLint("MissingPermission")
    private fun networkChanges(context: Context): Flow<Unit> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(Unit)
            }

            override fun onLost(network: Network) {
                trySend(Unit)
                // The system may still name the lost network as the active one for a moment.
                launch {
                    delay(1.seconds)
                    send(Unit)
                }
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }
}
