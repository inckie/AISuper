package com.damn.aisuper.host

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.damn.aisuper.permissions.AppletPermissionList
import com.damn.aisuper.permissions.Grant
import com.damn.aisuper.permissions.PermissionItem
import com.damn.aisuper.permissions.PermissionStore
import com.damn.aisuper.permissions.SavedPermissions
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.Sensitivity
import com.damn.aisuper.rpc.SurfaceDescriptor
import kotlinx.coroutines.launch

/**
 * What each applet may do, and what its modules offer.
 *
 * @param appletId Shows only this applet, without the list.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PermissionsScreen(onClose: () -> Unit, appletId: String? = null, store: PermissionStore = SavedPermissions) {
    var applets by remember { mutableStateOf<List<AppletPermissionList>?>(null) }
    var openId by remember { mutableStateOf(appletId) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(store) { applets = store.list() }
    val open = applets?.find { it.id == openId }
    val goBack = { if (openId == null || appletId != null) onClose() else openId = null }
    BackHandler(onBack = goBack)

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = goBack) { Text("\u2190 Back") }
                Text(open?.name ?: "Applet permissions", style = MaterialTheme.typography.titleSmall)
            }
            HorizontalDivider()
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    open != null -> {
                        open.permissions.forEach { item ->
                            PermissionRow(item) { grant ->
                                scope.launch {
                                    store.setGrant(open.id, item.id, grant)
                                    applets = store.list()
                                }
                            }
                        }
                        if (open.permissions.isEmpty()) Text("This applet needs no permission.")
                        open.modules.mapNotNull { SurfaceDescriptor.fromJson(it) }.forEach { module ->
                            HorizontalDivider()
                            Text(module.name, style = MaterialTheme.typography.titleSmall)
                            module.methods.forEach { MethodRow(it) }
                        }
                    }
                    appletId != null -> if (applets != null) Text("This applet has not run yet. Open it once to see its permissions.")
                    applets?.isEmpty() == true -> Text("No applet has run yet. An applet appears here once you open it.")
                    else -> applets?.forEach { applet ->
                        Column(modifier = Modifier.fillMaxWidth().clickable { openId = applet.id }.padding(vertical = 4.dp)) {
                            Text(applet.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = applet.permissions.joinToString(" \u00b7 ") { "${it.label}: ${it.grantLabel(it.grant)}" }
                                    .ifEmpty { "Needs no permission" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun PermissionItem.grantLabel(grant: Grant): String = when (grant) {
    Grant.ALLOW -> "Allow"
    Grant.ASK -> if (sensitivity == Sensitivity.DESTRUCTIVE.wireName) "Ask every time" else "Ask"
    Grant.DENY -> "Don't allow"
}

@Composable
private fun PermissionRow(item: PermissionItem, onGrant: (Grant) -> Unit) {
    Column {
        Text(item.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Grant.ALLOW, Grant.ASK, Grant.DENY).forEach { grant ->
                FilterChip(selected = item.grant == grant, onClick = { onGrant(grant) }, label = { Text(item.grantLabel(grant)) })
            }
        }
    }
}

@Composable
private fun MethodRow(method: MethodDescriptor) {
    Column {
        Text(
            text = "${method.name}(${method.parameters.joinToString { if (it.required) it.name else "${it.name}?" }})",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
        if (method.sensitivity != Sensitivity.NORMAL) Text(
            text = method.sensitivity.wireName,
            style = MaterialTheme.typography.labelSmall,
            color = if (method.sensitivity == Sensitivity.DESTRUCTIVE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
        )
        if (method.description.isNotEmpty()) Text(
            text = method.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
