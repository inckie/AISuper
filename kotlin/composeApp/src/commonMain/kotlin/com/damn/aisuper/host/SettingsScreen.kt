package com.damn.aisuper.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

/** All app settings: [platformSettings] (AI providers on Android), the applets folder and the MCP server. */
@Composable
fun SettingsScreen(
    hostState: AppletHostState,
    hostActions: AppletHostActions,
    onClose: () -> Unit,
    platformSettings: (@Composable () -> Unit)? = null
) {
    var showPermissions by remember { mutableStateOf(false) }
    if (showPermissions) {
        PermissionsScreen(onClose = { showPermissions = false })
        return
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("\u2190 Back") }
                Text("Settings", style = MaterialTheme.typography.titleSmall)
            }
            HorizontalDivider()
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                platformSettings?.let { SettingsCard("AI providers") { it() } }
                SettingsCard("Applets folder") {
                    Text(
                        text = hostState.defaultDirectoryLabel.ifBlank { "Not configured" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (hostState.canSelectDefaultDirectory) {
                        OutlinedButton(onClick = { hostActions.selectDefaultDirectory() }) { Text("Change folder") }
                    }
                }
                SettingsCard("Applet permissions") {
                    Text("What each applet may do, and what its modules offer.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { showPermissions = true }) { Text("Manage permissions") }
                }
                hostState.allowHttp?.let { allowed -> AllowHttpCard(allowed, onToggle = { hostActions.setAllowHttp(it) }) }
                hostState.mcp?.let { mcp -> McpCard(mcp, onToggle = { hostActions.setMcpEnabled(it) }) }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun AllowHttpCard(allowed: Boolean, onToggle: (Boolean) -> Unit) {
    SettingsCard("Network") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Allow HTTP", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = allowed, onCheckedChange = onToggle)
        }
        Text(
            text = "For servers without HTTPS. Others on the network can read what applets send to them, passwords included.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Suppress("DEPRECATION") // LocalClipboard needs a platform ClipEntry; the old manager is enough for plain text
@Composable
private fun McpCard(mcp: McpUiState, onToggle: (Boolean) -> Unit) {
    val clipboard = LocalClipboardManager.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MCP server", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Switch(checked = mcp.enabled, onCheckedChange = onToggle)
            }
            if (mcp.enabled) {
                val url = mcp.url
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when {
                            !mcp.running -> "Starts when you open a folder applet"
                            url == null -> "No network address"
                            else -> url
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (mcp.running && url != null) {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(url)) }) { Text("Copy") }
                    }
                }
                Text(
                    text = "Anyone on this network who has this address can read and edit applet files. Keep it private.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
