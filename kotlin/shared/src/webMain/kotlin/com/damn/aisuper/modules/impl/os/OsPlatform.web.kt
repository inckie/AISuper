@file:OptIn(ExperimentalWasmJsInterop::class)

package com.damn.aisuper.modules.impl.os

import kotlinx.coroutines.await
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsString
import kotlin.js.Promise
import kotlin.js.js

internal actual val osPlatform: OsPlatform = BrowserOs

/** Browsers differ: Firefox and Safari have no battery, and only some tell the type of the network. */
private object BrowserOs : OsPlatform {
    override suspend fun battery(): OsBattery? {
        val (level, charging) = text(readBattery())?.split('|') ?: return null
        return OsBattery(level.toInt(), charging.toBoolean())
    }

    override suspend fun locale(): String? = text(readLocale())

    override suspend fun isDarkTheme(): Boolean? = text(readDarkTheme())?.toBoolean()

    override suspend fun network(): OsNetwork? {
        val (online, type) = text(readNetwork())?.split('|') ?: return null
        return if (online.toBoolean()) OsNetwork(true, type.ifEmpty { null }) else OsNetwork(false, "none")
    }

    override suspend fun setClipboard(text: String): Boolean = text(writeClipboard(text)).toBoolean()

    /** Empty stands for not available. */
    private suspend fun text(promise: Promise<JsString>): String? =
        promise.await<JsString>().toString().ifEmpty { null }
}

private fun readBattery(): Promise<JsString> = js(
    "navigator.getBattery ? navigator.getBattery().then(function (b) { return Math.round(b.level * 100) + '|' + b.charging; }) : Promise.resolve('')"
)

private fun readLocale(): Promise<JsString> = js("Promise.resolve(navigator.language || '')")

private fun readDarkTheme(): Promise<JsString> =
    js("Promise.resolve(window.matchMedia ? String(window.matchMedia('(prefers-color-scheme: dark)').matches) : '')")

private fun readNetwork(): Promise<JsString> = js(
    "Promise.resolve(navigator.onLine + '|' + (['wifi', 'cellular', 'ethernet', 'other'].find(function (t) { return navigator.connection && navigator.connection.type === t; }) || ''))"
)

private fun writeClipboard(text: String): Promise<JsString> = js(
    "navigator.clipboard ? navigator.clipboard.writeText(text).then(function () { return 'true'; }) : Promise.resolve('')"
)
