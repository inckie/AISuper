package com.damn.aisuper.harness

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import com.damn.aisuper.ai.AiAgent
import com.damn.aisuper.applet.AndroidLocalDirectoryAppletProvider
import com.damn.aisuper.applet.AndroidSafDirectoryAppletProvider
import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.host.ActiveAppletSession
import com.damn.aisuper.host.McpUiState
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogBufferSink
import com.damn.aisuper.util.Logger
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs the MCP harness for the active folder applet when the user turns it on in the picker.
 *
 * @wk-id android-mcp-host
 * @wk-tags kotlin, mcp, android, harness
 * @wk-categories ai-harness-skill
 *
 * Hosts [McpServer] on Android (debug and release). Off by default; the picker switch persists in SharedPreferences.
 * Edits live in an in-memory [OverlayFs] until `fs_commit` writes them to the applet folder.
 * Connect over Wi-Fi with the URL from the settings, or `adb forward tcp:8081 tcp:8081` and the same URL at `127.0.0.1`.
 * The URL contains the access token, which stays the same so that clients keep working.
 */
class AndroidMcpHost(
    private val context: Context,
    private val port: Int = 8081,
    /** The foreground activity whose window `screenshot_take` captures and `input_*` tools target; null disables both. */
    private val activity: () -> Activity? = { null },
    private val zipStorage: AndroidZipStorage = AndroidZipStorage(context),
) {
    private val prefs = context.getSharedPreferences("mcp", Context.MODE_PRIVATE)
    private val logBuffer by lazy { LogBufferSink().also { Logger.addSink(it) } }
    private var server: McpServer? = null

    /** In-memory working copy of the open applet, shared by the MCP tools and the AI agent; null when neither uses it. */
    var overlay: OverlayFs? = null
        private set

    private val token by lazy {
        prefs.getString("token", null) ?: McpServer.newToken().also { prefs.edit().putString("token", it).apply() }
    }

    private val enabled get() = prefs.getBoolean("enabled", false)

    val state: McpUiState
        get() = McpUiState(enabled, running = server?.isRunning == true, url = deviceIp()?.let { "http://$it:$port/sse?token=$token" })

    /** Turning off stops the server; turning on takes effect on the next folder applet open. */
    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        if (!value) server?.stopHttp() // the AI agent may still be using the workspace
    }

    /**
     * Restarts the server for [session]; returns the session with the overlay-backed applet attached.
     * [forAi] sets the workspace up for the in-app agent, even with MCP off and for zip applets (never exposed over HTTP).
     */
    fun attach(session: ActiveAppletSession, forAi: Boolean = false): ActiveAppletSession {
        stop()
        if (!enabled && !forAi) return session
        val base = when (val p = session.provider) {
            is AndroidSafDirectoryAppletProvider -> SafTreeFs(context, p.treeUri, p.rootDocumentId)
            is AndroidLocalDirectoryAppletProvider -> DirFs(p.rootDir)
            else -> zipStorage.takeIf { forAi }?.open(session.entry, p) ?: run {
                Logger.i("MCP") { "MCP is only available for folder applets, not ${session.entry.name}" }
                return session
            }
        }
        logBuffer.clear() // logs of the previous applet are none of this one's business
        val overlay = OverlayFs(base).also { this.overlay = it }
        val applet = Applet(engineFactory = { createAppJSEngine("app-ui") }, resourceLoader = overlay)
        val isDebugBuild = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        server = McpServer(applet, port, logBuffer, overlay, session.entry.entryPath, allowMocks = isDebugBuild, token = token)
        if (enabled && base !is ZipFs) {
            runCatching { server?.start() }
                .onFailure { Logger.e("MCP", throwable = it) { "Failed to start MCP server: ${it.message}" } }
        }
        server?.setScreenshotProvider { captureWindowPng() }
        server?.setWindowTapHandler { x, y -> drag(x, y, x, y, 50) }
        server?.setWindowScrollHandler { x, y, amount -> scroll(x, y, amount) }
        server?.setWindowDragHandler { sx, sy, ex, ey, ms -> drag(sx, sy, ex, ey, ms) }
        return session.copy(providedApplet = applet)
    }

    /** Agent for the applet set up by [attach]; null if it cannot be edited. */
    fun createAgent(isNew: Boolean): AiAgent? {
        val server = server ?: return null
        val overlay = overlay ?: return null
        return AiAgent(server, overlay, logBuffer, isNew, docNames) { name ->
            context.assets.open(name).use { it.readBytes().decodeToString() }
        }
    }

    /** Reference for the agent, bundled as assets by :androidApp from the repository's own docs and samples. */
    private val docNames by lazy {
        fun walk(path: String): List<String> =
            context.assets.list(path).orEmpty().map { "$path/$it" }.flatMap { child -> walk(child).ifEmpty { listOf(child) } }
        AGENT_ARTICLES.map { "articles/$it.md" } + "runtime-globals.d.ts" + walk("widgets")
    }

    /**
     * Captures the app's own window as a base64 PNG. Uses PixelCopy on API 26+ (works with Compose and
     * hardware-rendered content) and falls back to drawing the decor view on older devices. Runs off the main thread.
     */
    private fun captureWindowPng(): String {
        val act = activity() ?: throw IllegalStateException("No foreground activity to capture")
        val window = act.window
        val decor = window.decorView
        val width = decor.width
        val height = decor.height
        check(width > 0 && height > 0) { "Window has no size yet (app in background?)" }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val done = CountDownLatch(1)
            var result = PixelCopy.ERROR_UNKNOWN
            PixelCopy.request(window, bitmap, { code -> result = code; done.countDown() }, Handler(Looper.getMainLooper()))
            check(done.await(5, TimeUnit.SECONDS)) { "Screenshot timed out" }
            check(result == PixelCopy.SUCCESS) { "PixelCopy failed with code $result" }
        } else {
            val done = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                try { decor.draw(Canvas(bitmap)) } finally { done.countDown() }
            }
            check(done.await(5, TimeUnit.SECONDS)) { "Screenshot timed out" }
        }
        val png = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
        bitmap.recycle()
        return Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)
    }

    private val main = Handler(Looper.getMainLooper())

    /**
     * Injects a touch gesture into the app's own window (decor-view pixels, same space as `screenshot_take`):
     * DOWN at start, ~16 ms MOVE steps (none when start == end, i.e. a tap), UP at end after [durationMs].
     * Scheduled on the main looper so the caller returns immediately. Needs no permission or accessibility service.
     */
    private fun drag(sx: Int, sy: Int, ex: Int, ey: Int, durationMs: Long) {
        val decor = activity()?.window?.decorView ?: throw IllegalStateException("No foreground activity")
        val downTime = SystemClock.uptimeMillis()
        fun send(delay: Long, action: Int, x: Float, y: Float) = main.postAtTime({
            val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            decor.dispatchTouchEvent(e)
            e.recycle()
        }, downTime + delay)
        send(0, MotionEvent.ACTION_DOWN, sx.toFloat(), sy.toFloat())
        val steps = if (sx == ex && sy == ey) 0 else (durationMs / 16).toInt().coerceAtLeast(5)
        for (i in 1..steps) {
            val f = i.toFloat() / steps
            send(durationMs * i / steps, MotionEvent.ACTION_MOVE, sx + (ex - sx) * f, sy + (ey - sy) * f)
        }
        send(durationMs.coerceAtLeast(1), MotionEvent.ACTION_UP, ex.toFloat(), ey.toFloat())
    }

    /** Mouse-wheel scroll (ACTION_SCROLL, AXIS_VSCROLL = -amount) at (x, y) or the window centre; positive scrolls down. */
    private fun scroll(x: Int?, y: Int?, amount: Int) {
        val decor = activity()?.window?.decorView ?: throw IllegalStateException("No foreground activity")
        main.post {
            val props = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
            val coords = MotionEvent.PointerCoords().apply {
                this.x = (x ?: (decor.width / 2)).toFloat()
                this.y = (y ?: (decor.height / 2)).toFloat()
                setAxisValue(MotionEvent.AXIS_VSCROLL, -amount.toFloat())
            }
            val now = SystemClock.uptimeMillis()
            val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, arrayOf(props), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
            decor.dispatchGenericMotionEvent(e)
            e.recycle()
        }
    }

    fun stop() {
        server?.stop()
        server = null
        overlay = null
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

    private companion object {
        val AGENT_ARTICLES = listOf(
            "widgets-reference", "dynamic-interfaces-skill", "js-modules-creation-skill",
            "state-management-and-persistence", "modal-dialog-system"
        )
    }
}
