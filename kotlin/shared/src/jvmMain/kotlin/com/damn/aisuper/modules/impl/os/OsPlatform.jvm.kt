package com.damn.aisuper.modules.impl.os

import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Locale
import java.util.concurrent.TimeUnit

private val osName = System.getProperty("os.name").orEmpty().lowercase()

/** On the headless server, the device is the computer that runs the server. */
internal actual val osPlatform: OsPlatform =
    if (osName.startsWith("windows")) WindowsOs else JvmUnixOs

private object JvmUnixOs : UnixOs(isMac = osName.startsWith("mac")) {
    override fun run(command: String): String? = output("sh", "-c", command)
    override suspend fun locale(): String = Locale.getDefault().toLanguageTag()
    override suspend fun setClipboard(text: String): Boolean = setAwtClipboard(text)
}

private object WindowsOs : OsPlatform {
    override suspend fun battery(): OsBattery? = output(
        "powershell", "-NoProfile", "-NonInteractive", "-Command",
        "Add-Type -AssemblyName System.Windows.Forms; \$p = [System.Windows.Forms.SystemInformation]::PowerStatus; " +
            "\"\$([int](\$p.BatteryLifePercent * 100))|\$(\$p.PowerLineStatus)|\$(\$p.BatteryChargeStatus)\""
    )?.let(::parsePowerStatus)

    override suspend fun locale(): String = Locale.getDefault().toLanguageTag()

    override suspend fun isDarkTheme(): Boolean? = output(
        "reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "AppsUseLightTheme"
    )?.let(::parseAppsUseLightTheme)

    /** Virtual adapters are always up, so this looks for a route instead. Connecting a UDP socket sends nothing. */
    override suspend fun network(): OsNetwork {
        val local = listOf("8.8.8.8", "2001:4860:4860::8888").firstNotNullOfOrNull { address ->
            runCatching {
                DatagramSocket().use {
                    it.connect(InetSocketAddress(address, 53))
                    it.localAddress
                }
            }.getOrNull()?.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress }
        } ?: return OsNetwork(false, "none")
        return OsNetwork(true, NetworkInterface.getByInetAddress(local)?.name?.let(::networkType))
    }

    override suspend fun setClipboard(text: String): Boolean = setAwtClipboard(text)
}

/** Level, PowerLineStatus and BatteryChargeStatus, like 85|Offline|High. */
internal fun parsePowerStatus(output: String): OsBattery? {
    val (level, line, state) = output.trim().split('|').takeIf { it.size == 3 } ?: return null
    if ("NoSystemBattery" in state || "Unknown" in state) return null
    return OsBattery(level.toIntOrNull(), charging = if (line == "Unknown") null else line == "Online")
}

internal fun parseAppsUseLightTheme(output: String): Boolean? =
    Regex("REG_DWORD\\s+0x(\\d+)").find(output)?.let { it.groupValues[1].toInt() == 0 }

private fun setAwtClipboard(text: String): Boolean {
    if (GraphicsEnvironment.isHeadless()) return false
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    return true
}

private fun output(vararg command: String): String? {
    val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    process.outputStream.close()
    if (!process.waitFor(5, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        return null
    }
    return if (process.exitValue() == 0) process.inputStream.bufferedReader().readText() else null
}
