package com.damn.aisuper.harness

import android.content.Context
import com.damn.aisuper.applet.AndroidLocalDirectoryAppletProvider
import com.damn.aisuper.applet.AndroidSafDirectoryAppletProvider
import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.host.ActiveAppletSession
import com.damn.aisuper.host.McpUiState
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import com.damn.aisuper.util.Logger
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Runs the MCP harness for the active folder applet when the user turns it on in the picker.
 *
 * @wk-id android-mcp-host
 * @wk-tags kotlin, mcp, android, harness
 * @wk-categories ai-harness-skill
 *
 * Hosts [McpServer] on Android (debug and release). Off by default; the picker switch persists in SharedPreferences.
 * Edits live in an in-memory [OverlayFs] until `fs_commit` writes them to the applet folder.
 * Connect over Wi-Fi at `http://<device-ip>:8081/sse`, or `adb forward tcp:8081 tcp:8081` and `http://127.0.0.1:8081/sse`.
 */
class AndroidMcpHost(private val context: Context, private val port: Int = 8081) {
    private val prefs = context.getSharedPreferences("mcp", Context.MODE_PRIVATE)
    private val logBuffer by lazy { LogBufferSink().also { Logger.addSink(it) } }
    private var server: McpServer? = null

    private val enabled get() = prefs.getBoolean("enabled", false)

    val state: McpUiState
        get() = McpUiState(enabled, running = server != null, url = deviceIp()?.let { "http://$it:$port/sse" })

    /** Turning off stops the server; turning on takes effect on the next folder applet open. */
    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        if (!value) stop()
    }

    /** Restarts the server for [session]; returns the session with the overlay-backed applet attached. */
    fun attach(session: ActiveAppletSession): ActiveAppletSession {
        stop()
        if (!enabled) return session
        val base = when (val p = session.provider) {
            is AndroidSafDirectoryAppletProvider -> SafTreeFs(context, p.treeUri, p.rootDocumentId)
            is AndroidLocalDirectoryAppletProvider -> DirFs(p.rootDir)
            else -> {
                Logger.i("MCP") { "MCP is only available for folder applets, not ${session.entry.name}" }
                return session
            }
        }
        val overlay = OverlayFs(base)
        val applet = Applet(engineFactory = { createAppJSEngine("app-ui") }, resourceLoader = overlay)
        server = runCatching { McpServer(applet, port, logBuffer, overlay).also { it.start() } }
            .onFailure { Logger.e("MCP", throwable = it) { "Failed to start MCP server: ${it.message}" } }
            .getOrNull()
        return session.copy(providedApplet = applet)
    }

    fun stop() {
        server?.stop()
        server = null
    }

    /** First site-local-or-public IPv4 address, preferring Wi-Fi; needs no extra permission. */
    private fun deviceIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedByDescending { it.name.startsWith("wlan") }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
