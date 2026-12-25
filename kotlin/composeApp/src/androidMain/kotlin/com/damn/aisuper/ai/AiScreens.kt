package com.damn.aisuper.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AiChatScreen(
    agent: AiAgent,
    title: String,
    provider: AiProvider?,
    /** "Commit" for folders, "Repack zip" for archives. */
    commitLabel: String,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onCommit: () -> Unit,
    onDiscard: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    val messages by agent.messages.collectAsState()
    val status by agent.status.collectAsState()
    var input by remember { mutableStateOf("") }
    var changes by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, status) {
        changes = agent.overlay.changeCount()
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Header("AI: $title", closeLabel = "Applet", onClose = onClose) {
                TextButton(onClick = { agent.clear() }, enabled = status == null && messages.isNotEmpty()) { Text("Clear") }
                TextButton(onClick = onOpenSettings) { Text("Settings") }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) item { Intro(provider, onOpenSettings) }
                items(messages) { MessageRow(it) }
            }

            if (status != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        status.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onStop) { Text("Stop") }
                }
            } else if (changes > 0) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (changes == 1) "1 unsaved file" else "$changes unsaved files",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDiscard) { Text("Discard") }
                        Button(onClick = onCommit) { Text(commitLabel) }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(if (agent.isNew) "Describe the applet you want" else "What should change?") },
                    maxLines = 5,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onSend(input.trim())
                        input = ""
                    },
                    enabled = status == null && input.isNotBlank() && !provider?.model.isNullOrBlank()
                ) { Text("Send") }
            }
        }
    }
}

@Composable
private fun Intro(provider: AiProvider?, onOpenSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (provider == null) "No model provider is set up." else "${provider.name}, ${provider.model.ifBlank { "no model selected" }}",
            style = MaterialTheme.typography.titleSmall
        )
        Text(
            "Changes run right away but stay in memory until you save them. The files the AI reads and the applet's logs " +
                "are sent to the provider; free tiers may use them for training.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (provider == null || provider.apiKey.isBlank() || provider.model.isBlank()) {
            OutlinedButton(onClick = onOpenSettings) { Text("Add an API key") }
        }
    }
}

@Composable
private fun MessageRow(message: AiMessage) {
    val colors = MaterialTheme.colorScheme
    when (message.role) {
        AiMessage.Role.USER, AiMessage.Role.ASSISTANT, AiMessage.Role.ERROR -> {
            val (background, foreground) = when (message.role) {
                AiMessage.Role.USER -> colors.primaryContainer to colors.onPrimaryContainer
                AiMessage.Role.ERROR -> colors.errorContainer to colors.onErrorContainer
                else -> colors.surfaceContainer to colors.onSurface
            }
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = if (message.role == AiMessage.Role.USER) Alignment.CenterEnd else Alignment.CenterStart
            ) {
                Surface(color = background, contentColor = foreground, shape = RoundedCornerShape(12.dp)) {
                    SelectionContainer {
                        Text(message.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }

        AiMessage.Role.TOOL, AiMessage.Role.INFO ->
            Text(message.text, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
}

@Composable
fun AiSettingsScreen(settings: AiSettings, onChange: (AiSettings) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember(settings.selected) { mutableStateOf<String?>(null) }
    var loading by remember(settings.selected) { mutableStateOf(false) }
    var choosing by remember(settings.selected) { mutableStateOf(false) }
    val latest by androidx.compose.runtime.rememberUpdatedState(settings)

    fun update(index: Int, change: (AiProvider) -> AiProvider) =
        onChange(latest.copy(providers = latest.providers.mapIndexed { i, p -> if (i == index) change(p) else p }))

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Header("AI settings", closeLabel = "Done", onClose = onClose)
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Providers", style = MaterialTheme.typography.titleSmall)
                settings.providers.forEachIndexed { index, provider ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onChange(settings.copy(selected = index)) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = index == settings.selected, onClick = null, modifier = Modifier.padding(8.dp))
                        Column {
                            Text(provider.name.ifBlank { "Unnamed" })
                            Text(
                                provider.model.ifBlank { "No model selected" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                OutlinedButton(onClick = {
                    onChange(AiSettings(settings.providers + AiProvider("New provider", "https://"), settings.providers.size))
                }) { Text("+ Add provider") }

                val index = settings.selected
                val provider = settings.provider ?: return@Column
                HorizontalDivider()
                Field("Name", provider.name) { text -> update(index) { it.copy(name = text) } }
                Field("Base URL (OpenAI-compatible)", provider.baseUrl) { text -> update(index) { it.copy(baseUrl = text) } }
                Field("API key", provider.apiKey, secret = true) { text -> update(index) { it.copy(apiKey = text) } }
                Text(
                    "Stored encrypted on this device." +
                        if ("googleapis.com" in provider.baseUrl) " Get a free key at aistudio.google.com/apikey." else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Field("Model", provider.model) { text -> update(index) { it.copy(model = text) } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        enabled = !loading,
                        onClick = {
                            loading = true
                            error = null
                            scope.launch {
                                try {
                                    val models = AiClient.listModels(provider)
                                    update(index) { it.copy(models = models) }
                                    choosing = true
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = e.message ?: e.toString()
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    ) { Text(if (loading) "Loading…" else "Load models") }
                    if (provider.models.isNotEmpty()) {
                        TextButton(onClick = { choosing = !choosing }) {
                            Text(if (choosing) "Hide list" else "Choose from ${provider.models.size}")
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (choosing) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(provider.models) { model ->
                            Text(
                                model,
                                fontWeight = if (model == provider.model) FontWeight.Bold else null,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    update(index) { it.copy(model = model) }
                                    choosing = false
                                }.padding(12.dp)
                            )
                        }
                    }
                }
                if (settings.providers.size > 1) {
                    TextButton(onClick = {
                        onChange(AiSettings(settings.providers - provider, 0))
                    }) { Text("Remove ${provider.name}", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, closeLabel: String, onClose: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onClose) { Text("\u2190 $closeLabel") }
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        actions()
    }
    HorizontalDivider()
}

@Composable
private fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth()
    )
}
