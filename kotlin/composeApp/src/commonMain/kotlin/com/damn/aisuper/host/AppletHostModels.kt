package com.damn.aisuper.host

import com.damn.aisuper.applet.AppletEntry
import com.damn.aisuper.applet.AppletProvider
import com.damn.aisuper.runtime.Applet

data class ActiveAppletSession(
    val entry: AppletEntry,
    val provider: AppletProvider,
    val initialFeatureId: String? = null,
    val providedApplet: Applet? = null,
    val sessionKey: Long = 0L
)

data class AppletHostState(
    val defaultDirectoryLabel: String = "",
    val discoveredApplets: List<AppletEntry> = emptyList(),
    val isScanning: Boolean = false,
    val scanError: String? = null,
    val canSelectDefaultDirectory: Boolean = false,
    val canPickExternalFolder: Boolean = false,
    val canPickExternalFile: Boolean = false,
    val canPinHomeScreenShortcut: Boolean = false,
    val supportsDragAndDrop: Boolean = false,
    val statusMessage: String? = null,
    /** null = MCP server not supported on this platform. */
    val mcp: McpUiState? = null,
    /** Whether applets may use plain HTTP; null = no such setting on this platform. */
    val allowHttp: Boolean? = null,
    /** AI editing, creating applets, folder/zip conversion, and data backup are available. */
    val canEditApplets: Boolean = false
)

data class McpUiState(val enabled: Boolean, val running: Boolean = false, val url: String? = null)

interface AppletHostActions {
    fun refreshDirectory() {}
    fun openApplet(entry: AppletEntry) {}
    fun selectDefaultDirectory() {}
    fun pickExternalFolder() {}
    fun pickExternalFile() {}
    fun pinShortcutToHomeScreen(entry: AppletEntry, provider: AppletProvider) {}
    fun reloadActiveApplet() {}
    fun clearStatusMessage() {}
    fun setMcpEnabled(enabled: Boolean) {}
    fun setAllowHttp(allowed: Boolean) {}

    /** Opens the AI chat for [entry], or for the running applet when null. */
    fun editWithAi(entry: AppletEntry? = null) {}
    fun createAppletWithAi(name: String) {}

    /** Packs a folder applet into a zip, or unpacks a zip applet into a folder. */
    fun togglePacked(entry: AppletEntry) {}
    fun restoreBackup(entry: AppletEntry) {}

    /** Saves the persistent data of [entry] to a file that the user picks. */
    fun backUpData(entry: AppletEntry) {}

    /** Replaces the persistent data of [entry] with that of a file, after the user has picked and confirmed it. */
    fun restoreData(entry: AppletEntry) {}
}
