package com.damn.aisuper

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntRect
import androidx.core.view.WindowCompat
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.damn.aisuper.ai.AiAgent
import com.damn.aisuper.ai.AiChatScreen
import com.damn.aisuper.ai.AiMessage
import com.damn.aisuper.ai.AiProvider
import com.damn.aisuper.ai.AiProviderSettings
import com.damn.aisuper.ai.AiSettings
import com.damn.aisuper.ai.AiSettingsStore
import com.damn.aisuper.applet.AndroidAppletScanner
import com.damn.aisuper.applet.AndroidShortcutHelper
import com.damn.aisuper.applet.AppletEntry
import com.damn.aisuper.applet.AppletProvider
import com.damn.aisuper.applet.AppletSourceKind
import com.damn.aisuper.applet.ResolvedApplet
import com.damn.aisuper.applet.decodeAndroidAppletRef
import com.damn.aisuper.harness.AndroidMcpHost
import com.damn.aisuper.harness.AndroidZipStorage
import com.damn.aisuper.harness.AppletPackaging
import com.damn.aisuper.host.ActiveAppletSession
import com.damn.aisuper.host.AppletHostActions
import com.damn.aisuper.host.AppletHostState
import com.damn.aisuper.host.PlainHttpSetting
import com.damn.aisuper.host.SidePaneLayout
import com.damn.aisuper.host.WindowFold
import com.damn.aisuper.host.splitPanes
import com.damn.aisuper.modules.impl.http.PlainHttp
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import com.damn.aisuper.storage.AppletDataBackup
import com.damn.aisuper.widget.AISuperWidget
import com.damn.aisuper.widget.WidgetAppletManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private class DataTarget(val id: String, val name: String)
    private class PendingRestore(val target: DataTarget, val data: AppletDataBackup.Data)

    private var activeSession by mutableStateOf<ActiveAppletSession?>(null)
    private val mcpHost by lazy { AndroidMcpHost(applicationContext, activity = { this }, zipStorage = zipStorage) }
    private var showPicker by mutableStateOf(true)
    private val zipStorage by lazy { AndroidZipStorage(applicationContext) }
    private val aiSettingsStore by lazy { AiSettingsStore(applicationContext) }
    private var agent by mutableStateOf<AiAgent?>(null)
    private var agentJob: Job? = null
    private var aiDraft by mutableStateOf("")
    private var showAi by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    private val aiSettings by lazy { mutableStateOf(aiSettingsStore.load()) }
    private var saveAiSettingsJob: Job? = null
    private var askRepack by mutableStateOf(false)
    /** What to do once the user decided about uncommitted changes. */
    private var pendingLeave by mutableStateOf<(() -> Unit)?>(null)
    /** The applet whose data file is being picked. Kept when Android recreates the activity meanwhile. */
    private var dataTarget: DataTarget? = null
    private var pendingRestore by mutableStateOf<PendingRestore?>(null)
    private var sessionCounter by mutableLongStateOf(0L)
    private var hostState by mutableStateOf(
        AppletHostState(
            canSelectDefaultDirectory = true,
            canPickExternalFolder = true,
            canPickExternalFile = true,
            canPinHomeScreenShortcut = false,
            canEditApplets = true
        )
    )

    private val selectDefaultDirLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                AndroidAppletScanner.setDefaultDirectoryTreeUri(this, uri)
                refreshDirectoryScan()
            }
        }

    private val pickExternalFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                lifecycleScope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            AndroidAppletScanner.resolvePickedFolderTreeUri(this@MainActivity, uri)
                        }
                    }.onSuccess { resolved ->
                        launchResolvedApplet(resolved)
                    }.onFailure { err ->
                        hostState = hostState.copy(
                            scanError = err.message ?: "Failed to open selected folder."
                        )
                    }
                }
            }
        }

    private val pickExternalZipLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) {
                lifecycleScope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            AndroidAppletScanner.resolvePickedDocumentUri(this@MainActivity, uri)
                        }
                    }.onSuccess { resolved ->
                        launchResolvedApplet(resolved)
                    }.onFailure { err ->
                        hostState = hostState.copy(
                            scanError = err.message ?: "Failed to open selected .zip/.aisuper applet."
                        )
                    }
                }
            }
        }

    private val createDataFileLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
            val target = dataTarget
            if (uri != null && target != null) dataWork("back up the data of '${target.name}'") {
                val text = AppletDataBackup().export(target.id, target.name)
                val out = contentResolver.openOutputStream(uri, "wt") ?: error("the file cannot be opened")
                out.use { it.write(text.toByteArray()) };
                { hostState = hostState.copy(statusMessage = "The data of '${target.name}' was backed up") }
            }
        }

    private val openDataFileLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val target = dataTarget
            if (uri != null && target != null) dataWork("restore the data of '${target.name}'") {
                val input = contentResolver.openInputStream(uri) ?: error("the file cannot be opened")
                val data = AppletDataBackup().read(input.use { it.readBytes() }.decodeToString(), target.id);
                { pendingRestore = PendingRestore(target, data) }
            }
        }

    /** Runs [work] off the main thread, then calls the function it returned. */
    private fun dataWork(what: String, work: suspend () -> (() -> Unit)) {
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { work() } }
                .onSuccess { done ->
                    hostState = hostState.copy(scanError = null)
                    done()
                }
                .onFailure { err -> hostState = hostState.copy(scanError = "Failed to $what: ${err.message}") }
        }
    }

    /** A running applet would write its old values over restored ones. */
    private fun mustCloseFirst(target: DataTarget): Boolean {
        val isRunning = activeSession?.entry?.id == target.id
        if (isRunning) hostState = hostState.copy(scanError = "Close '${target.name}' first.")
        return isRunning
    }

    private val hostActions = object : AppletHostActions {
        override fun refreshDirectory() {
            refreshDirectoryScan()
        }

        override fun openApplet(entry: AppletEntry) = open(entry)

        private fun open(entry: AppletEntry, then: () -> Unit = {}) {
            lifecycleScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val ref = decodeAndroidAppletRef(entry.sourceRef)
                        AndroidAppletScanner.resolveRef(this@MainActivity, ref)
                    }
                }.onSuccess { resolved ->
                    launchResolvedApplet(resolved, then = then)
                }.onFailure { err ->
                    hostState = hostState.copy(
                        scanError = "Failed to open '${entry.name}': ${err.message}"
                    )
                }
            }
        }

        override fun selectDefaultDirectory() {
            selectDefaultDirLauncher.launch(null)
        }

        override fun pickExternalFolder() {
            pickExternalFolderLauncher.launch(null)
        }

        override fun pickExternalFile() {
            pickExternalZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }

        override fun pinShortcutToHomeScreen(entry: AppletEntry, provider: AppletProvider) {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    AndroidShortcutHelper.pinToHomeScreen(this@MainActivity, entry, provider)
                }
                val msg = result.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Unable to create home screen shortcut." }
                )
                hostState = hostState.copy(statusMessage = msg)
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }

        override fun reloadActiveApplet() {
            val current = activeSession ?: return
            sessionCounter += 1L
            activeSession = current.copy(sessionKey = sessionCounter)
        }

        override fun setMcpEnabled(enabled: Boolean) {
            mcpHost.setEnabled(enabled)
            refreshMcpState()
        }

        override fun setAllowHttp(allowed: Boolean) {
            PlainHttpSetting.set(this@MainActivity, allowed)
            hostState = hostState.copy(allowHttp = allowed)
        }

        override fun editWithAi(entry: AppletEntry?) {
            if (entry == null || entry.sourceRef == activeSession?.entry?.sourceRef) openAi() else open(entry) { openAi() }
        }

        override fun createAppletWithAi(name: String) = editFiles("create the applet") {
            val folder = AppletPackaging(AndroidAppletScanner.appletsRoot(this@MainActivity)).create(name)
            val entry = AndroidAppletScanner.scanDefaultDirectory(this@MainActivity).first { it.displayPath == folder }
            val resolved = AndroidAppletScanner.resolveRef(this@MainActivity, decodeAndroidAppletRef(entry.sourceRef));
            { launchResolvedApplet(resolved) { openAi(isNew = true) } }
        }

        override fun togglePacked(entry: AppletEntry) = editFiles("convert '${entry.name}'", entry) {
            // displayPath is the applet's own name inside the applets directory
            val packaging = AppletPackaging(AndroidAppletScanner.appletsRoot(this@MainActivity))
            val target = if (entry.sourceKind == AppletSourceKind.ZIP) {
                packaging.unpack(entry.displayPath) { zipStorage.backup(entry, it) }
            } else {
                packaging.pack(entry.displayPath)
            };
            { hostState = hostState.copy(statusMessage = "'${entry.name}' is now $target") }
        }

        override fun restoreBackup(entry: AppletEntry) = editFiles("restore '${entry.name}'", entry) {
            val resolved = AndroidAppletScanner.resolveRef(this@MainActivity, decodeAndroidAppletRef(entry.sourceRef))
            zipStorage.restore(entry, resolved.provider);
            { hostState = hostState.copy(statusMessage = "'${entry.name}' was restored from its backup") }
        }

        override fun backUpData(entry: AppletEntry) = dataWork("back up the data of '${entry.name}'") {
            check(AppletDataBackup().count(entry.id) > 0) { "it has no saved data yet" };
            {
                dataTarget = DataTarget(entry.id, entry.name)
                val fileName = entry.name.replace(Regex("[^\\p{L}\\p{N}._-]+"), "_")
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                createDataFileLauncher.launch("$fileName-data-$date.json")
            }
        }

        override fun restoreData(entry: AppletEntry) {
            val target = DataTarget(entry.id, entry.name)
            if (mustCloseFirst(target)) return
            dataTarget = target
            // Not every file app knows the type of a .json file
            openDataFileLauncher.launch(arrayOf("*/*"))
        }

        /** Runs [work] off the main thread, rescans, then calls the function it returned. [entry] must not be running. */
        private fun editFiles(what: String, entry: AppletEntry? = null, work: () -> (() -> Unit)) {
            if (entry != null && entry.sourceRef == activeSession?.entry?.sourceRef) {
                hostState = hostState.copy(scanError = "Close '${entry.name}' first.")
                return
            }
            lifecycleScope.launch {
                runCatching { withContext(Dispatchers.IO) { work() } }
                    .onSuccess { done ->
                        refreshDirectoryScan()
                        done()
                    }
                    .onFailure { err ->
                        hostState = hostState.copy(scanError = "Failed to $what: ${err.message}")
                    }
            }
        }

        override fun clearStatusMessage() {
            hostState = hostState.copy(statusMessage = null, scanError = null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        activeSession?.let { session ->
            outState.putString(STATE_ACTIVE_REF, session.entry.sourceRef)
            session.initialFeatureId?.let { outState.putString(STATE_FEATURE_ID, it) }
        }
        outState.putBoolean(STATE_SHOW_PICKER, showPicker)
        dataTarget?.let { outState.putStringArray(STATE_DATA_TARGET, arrayOf(it.id, it.name)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dataTarget = savedInstanceState?.getStringArray(STATE_DATA_TARGET)?.let { (id, name) -> DataTarget(id, name) }
        WindowCompat.setDecorFitsSystemWindows(window, true)
        // The app bars are always light
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        AndroidAppContextHolder.appContext = applicationContext
        AndroidAppContextHolder.currentActivity = this

        hostState = hostState.copy(
            defaultDirectoryLabel = AndroidAppletScanner.getDefaultDirectoryDisplay(this),
            canPinHomeScreenShortcut = AndroidShortcutHelper.canPinShortcuts(this),
            mcp = mcpHost.state,
            allowHttp = PlainHttp.isAllowed()
        )

        val savedRef = savedInstanceState?.getString(STATE_ACTIVE_REF)
        val savedFeature = savedInstanceState?.getString(STATE_FEATURE_ID)
        val savedShowPicker = savedInstanceState?.getBoolean(STATE_SHOW_PICKER, true) ?: true

        if (savedRef != null) {
            lifecycleScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val ref = decodeAndroidAppletRef(savedRef)
                        AndroidAppletScanner.resolveRef(this@MainActivity, ref)
                    }
                }.onSuccess { resolved ->
                    sessionCounter += 1L
                    activeSession = mcpHost.attach(
                        ActiveAppletSession(
                            entry = resolved.entry,
                            provider = resolved.provider,
                            initialFeatureId = savedFeature,
                            sessionKey = sessionCounter
                        )
                    )
                    showPicker = savedShowPicker
                    refreshMcpState()
                }
            }
        }

        refreshDirectoryScan()
        handleIntent(intent)

        setContent {
            BackHandler(enabled = showPicker && activeSession != null) {
                showPicker = false
            }
            BackHandler(enabled = showSettings) {
                showSettings = false
            }

            val folds by remember { windowFolds() }.collectAsState(emptyList())
            // The smallest width does not shrink with the keyboard, and leaves phones in landscape out
            val isWide = LocalConfiguration.current.smallestScreenWidthDp >= 600
            val showChat = showAi && !showSettings && !showPicker && agent != null && activeSession != null
            SidePaneLayout(
                split = { width, height, density -> splitPanes(width, height, isWide, folds, density) },
                side = if (showChat) ({ isBeside -> AiChat(isBeside) }) else null
            ) {
                App(
                    activeSession = activeSession,
                    hostState = hostState,
                    hostActions = hostActions,
                    showPicker = showPicker,
                    onOpenPicker = {
                        refreshDirectoryScan()
                        refreshMcpState()
                        showPicker = true
                    },
                    onClosePicker = {
                        if (activeSession != null) showPicker = false
                    },
                    onCloseApplet = {
                        leaveWorkspace {
                            mcpHost.stop()
                            refreshMcpState()
                            activeSession = null
                            showPicker = true
                        }
                    },
                    showSettings = showSettings,
                    onShowSettings = {
                        refreshMcpState()
                        showSettings = it
                    },
                    platformSettings = { AiProviderSettings(aiSettings.value, onChange = ::updateAiSettings) }
                )
            }

            AiDialogs()
            RestoreDataDialog()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val featureId = intent.getStringExtra(AndroidShortcutHelper.EXTRA_FEATURE_ID)
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    lifecycleScope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                AndroidAppletScanner.resolvePickedDocumentUri(this@MainActivity, uri)
                            }
                        }.onSuccess { resolved ->
                            launchResolvedApplet(resolved, featureId)
                        }.onFailure { err ->
                            hostState = hostState.copy(
                                scanError = err.message ?: "Failed to open applet file."
                            )
                        }
                    }
                }
            }

            AndroidShortcutHelper.ACTION_LAUNCH_APPLET -> {
                val rawRef = intent.getStringExtra(AndroidShortcutHelper.EXTRA_APPLET_REF) ?: return
                lifecycleScope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val ref = decodeAndroidAppletRef(rawRef)
                            AndroidAppletScanner.resolveRef(this@MainActivity, ref)
                        }
                    }.onSuccess { resolved ->
                        launchResolvedApplet(resolved, featureId)
                    }.onFailure { err ->
                        showPicker = true
                        hostState = hostState.copy(
                            scanError = "Shortcut applet is unavailable: ${err.message}"
                        )
                    }
                }
            }

            "com.damn.aisuper.ACTION_PICK_APPLET" -> {
                showPicker = true
                pickExternalZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
        }
    }

    private fun refreshDirectoryScan() {
        val dirLabel = AndroidAppletScanner.getDefaultDirectoryDisplay(this)
        hostState = hostState.copy(
            defaultDirectoryLabel = dirLabel,
            isScanning = true,
            scanError = null
        )
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AndroidAppletScanner.scanDefaultDirectory(this@MainActivity) }
            }
            hostState = result.fold(
                onSuccess = { list ->
                    hostState.copy(
                        defaultDirectoryLabel = AndroidAppletScanner.getDefaultDirectoryDisplay(this@MainActivity),
                        discoveredApplets = list,
                        isScanning = false,
                        scanError = null
                    )
                },
                onFailure = { err ->
                    hostState.copy(
                        isScanning = false,
                        scanError = err.message ?: "Failed to scan applets directory."
                    )
                }
            )
        }
    }

    // ponytail: assumes the content fills the window; before Android 15 a horizontal fold is off by the status bar
    private fun windowFolds() = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { info ->
        info.displayFeatures.filterIsInstance<FoldingFeature>().map {
            WindowFold(
                bounds = IntRect(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom),
                isVertical = it.orientation == FoldingFeature.Orientation.VERTICAL,
                isSeparating = it.isSeparating
            )
        }
    }

    @Composable
    private fun AiChat(isBeside: Boolean) {
        val currentAgent = agent ?: return
        val session = activeSession ?: return
        val isZip = session.entry.sourceKind == AppletSourceKind.ZIP
        BackHandler { showAi = false }
        val provider = aiSettings.value.provider
        MaterialTheme {
            AiChatScreen(
                agent = currentAgent,
                title = session.entry.name,
                provider = provider,
                commitLabel = if (isZip) "Repack zip" else "Commit",
                isBeside = isBeside,
                draft = aiDraft,
                onDraftChange = { aiDraft = it },
                onSend = { text -> provider?.let { runAgent(currentAgent, text, it, isZip) } },
                onStop = { agentJob?.cancel() },
                onCommit = { commitChanges() },
                onDiscard = {
                    currentAgent.overlay.discard()
                    currentAgent.note("The user discarded all uncommitted changes")
                    hostActions.reloadActiveApplet()
                },
                onOpenSettings = { showSettings = true },
                onClose = { showAi = false }
            )
        }
    }

    @Composable
    private fun AiDialogs() {
        val session = activeSession
        val isZip = session?.entry?.sourceKind == AppletSourceKind.ZIP
        MaterialTheme {
            if (askRepack && session != null) {
                AlertDialog(
                    onDismissRequest = { askRepack = false },
                    title = { Text("Repack ${session.entry.displayPath}?") },
                    text = { Text("The AI's changes are only in memory. Repacking writes them to the zip and keeps a backup of the old one.") },
                    confirmButton = {
                        TextButton(onClick = {
                            askRepack = false
                            commitChanges()
                        }) { Text("Repack") }
                    },
                    dismissButton = { TextButton(onClick = { askRepack = false }) { Text("Not yet") } }
                )
            }

            pendingLeave?.let { leave ->
                AlertDialog(
                    onDismissRequest = { pendingLeave = null },
                    title = { Text("Save changes?") },
                    text = { Text("${session?.entry?.name} has changes that are only in memory.") },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingLeave = null
                            agentJob?.cancel()
                            commitChanges { leaveNow(leave) }
                        }) { Text(if (isZip) "Repack zip" else "Commit") }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = { pendingLeave = null }) { Text("Cancel") }
                            TextButton(onClick = {
                                pendingLeave = null
                                leaveNow(leave)
                            }) { Text("Discard") }
                        }
                    }
                )
            }
        }
    }

    @Composable
    private fun RestoreDataDialog() {
        val pending = pendingRestore ?: return
        val target = pending.target
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(pending.data.createdAt))
        MaterialTheme {
            AlertDialog(
                onDismissRequest = {}, // only the buttons answer
                title = { Text("Restore data: ${target.name}") },
                text = {
                    Text(
                        "Everything this applet has stored now is replaced by the backup from $date. " +
                            "Anything saved since then is lost. This cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingRestore = null
                        restoreData(pending)
                    }) { Text("Restore data") }
                },
                dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }
            )
        }
    }

    private fun restoreData(pending: PendingRestore) {
        val target = pending.target
        if (mustCloseFirst(target)) return
        dataWork("restore the data of '${target.name}'") {
            // Widgets hold running applets, too. They start again with the restored data.
            WidgetAppletManager.clearAll()
            AppletDataBackup().restore(target.id, pending.data)
            AISuperWidget().updateAll(applicationContext);
            { hostState = hostState.copy(statusMessage = "The data of '${target.name}' was restored") }
        }
    }

    private fun updateAiSettings(settings: AiSettings) {
        aiSettings.value = settings
        saveAiSettingsJob?.cancel()
        saveAiSettingsJob = lifecycleScope.launch {
            delay(300) // typing
            withContext(Dispatchers.IO) { aiSettingsStore.save(settings) }
        }
    }

    /** Opens the chat for the running applet, first restarting it on an in-memory copy if it does not have one yet. */
    private fun openAi(isNew: Boolean = false) {
        if (agent == null) {
            val session = activeSession ?: return
            if (mcpHost.overlay == null) {
                sessionCounter += 1L
                activeSession = mcpHost.attach(session.copy(sessionKey = sessionCounter), forAi = true)
                refreshMcpState()
            }
            agent = mcpHost.createAgent(isNew)
        }
        if (agent == null) {
            hostState = hostState.copy(statusMessage = "This applet cannot be edited.")
            return
        }
        showPicker = false
        showAi = true
    }

    private fun runAgent(agent: AiAgent, text: String, provider: AiProvider, isZip: Boolean) {
        agentJob = lifecycleScope.launch {
            agent.send(text, provider)
            askRepack = isZip && agent.overlay.changeCount() > 0
        }
    }

    private fun commitChanges(then: () -> Unit = {}) {
        val overlay = mcpHost.overlay ?: return
        lifecycleScope.launch {
            agentJob?.join()
            runCatching { withContext(Dispatchers.IO) { overlay.commit() } }
                .onSuccess { count ->
                    agent?.note("Saved $count change(s) to ${activeSession?.entry?.displayPath}")
                    then()
                }
                .onFailure { err ->
                    val message = "Saving failed: ${err.message}. The changes are still in memory."
                    agent?.post(AiMessage.Role.ERROR, message)
                    hostState = hostState.copy(scanError = message)
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
        }
    }

    /** Runs [then], which replaces or closes the open applet, after asking about uncommitted changes. */
    private fun leaveWorkspace(then: () -> Unit) {
        if ((mcpHost.overlay?.changeCount() ?: 0) > 0) pendingLeave = then else leaveNow(then)
    }

    private fun leaveNow(then: () -> Unit) {
        agentJob?.cancel()
        agent = null
        aiDraft = ""
        showAi = false
        askRepack = false
        then()
    }

    private fun launchResolvedApplet(resolved: ResolvedApplet, initialFeatureId: String? = null, then: () -> Unit = {}) =
        leaveWorkspace {
            startApplet(resolved, initialFeatureId)
            then()
        }

    private fun startApplet(resolved: ResolvedApplet, initialFeatureId: String?) {
        sessionCounter += 1L
        activeSession = mcpHost.attach(
            ActiveAppletSession(
                entry = resolved.entry,
                provider = resolved.provider,
                initialFeatureId = initialFeatureId,
                sessionKey = sessionCounter
            )
        )
        showPicker = false
        hostState = hostState.copy(scanError = null, statusMessage = null, mcp = mcpHost.state)

        lifecycleScope.launch(Dispatchers.IO) {
            AndroidShortcutHelper.pushDynamicLauncherShortcut(
                context = this@MainActivity,
                entry = resolved.entry,
                provider = resolved.provider
            )
        }
    }

    private fun refreshMcpState() {
        hostState = hostState.copy(mcp = mcpHost.state)
    }

    override fun onDestroy() {
        mcpHost.stop()
        if (AndroidAppContextHolder.currentActivity === this) {
            AndroidAppContextHolder.currentActivity = null
        }
        super.onDestroy()
    }

    companion object {
        private const val STATE_ACTIVE_REF = "activeAppletRef"
        private const val STATE_FEATURE_ID = "initialFeatureId"
        private const val STATE_SHOW_PICKER = "showPicker"
        private const val STATE_DATA_TARGET = "dataTarget"
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
