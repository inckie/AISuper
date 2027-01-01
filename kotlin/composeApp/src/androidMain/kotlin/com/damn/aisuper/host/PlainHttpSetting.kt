package com.damn.aisuper.host

import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.damn.aisuper.modules.impl.http.PlainHttp
import com.damn.aisuper.modules.impl.http.PlainHttpGuard
import io.ktor.client.HttpClient

/** The "Allow HTTP" setting: off by default. */
object PlainHttpSetting {
    private const val KEY_ALLOWED = "allow_http"

    /** Applies the setting to everything in this process that connects. */
    fun install(context: Context) {
        val prefs = prefs(context)
        PlainHttp.isAllowed = { prefs.getBoolean(KEY_ALLOWED, false) }
        SingletonImageLoader.setSafe { platformContext ->
            ImageLoader.Builder(platformContext)
                .components { add(KtorNetworkFetcherFactory(HttpClient { install(PlainHttpGuard) })) }
                .build()
        }
    }

    fun set(context: Context, allowed: Boolean) = prefs(context).edit().putBoolean(KEY_ALLOWED, allowed).apply()

    private fun prefs(context: Context) = context.getSharedPreferences("network", Context.MODE_PRIVATE)
}
