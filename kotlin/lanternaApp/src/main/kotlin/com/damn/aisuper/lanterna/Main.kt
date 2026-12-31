package com.damn.aisuper.lanterna

import com.damn.aisuper.applet.AppletEntry
import com.damn.aisuper.applet.AppletSourceKind
import com.damn.aisuper.applet.JvmAppletScanner
import com.damn.aisuper.applet.ResolvedApplet
import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.layout.*
import com.damn.aisuper.modal.ConfirmationRequest
import com.damn.aisuper.modal.ModalRequest
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.util.LogLevel
import com.damn.aisuper.util.Logger
import com.googlecode.lanterna.SGR
import com.googlecode.lanterna.TerminalSize
import com.googlecode.lanterna.TextColor
import com.googlecode.lanterna.graphics.Theme
import com.googlecode.lanterna.graphics.ThemeDefinition
import com.googlecode.lanterna.graphics.ThemeStyle
import com.googlecode.lanterna.gui2.*
import com.googlecode.lanterna.gui2.Button
import com.googlecode.lanterna.screen.TerminalScreen
import com.googlecode.lanterna.terminal.DefaultTerminalFactory
import com.googlecode.lanterna.terminal.MouseCaptureMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Paths
import java.util.*

fun main(args: Array<String>) {
    // 0. Disable logging to avoid messing up the Terminal UI
    Logger.minLevel = LogLevel.NONE

    // 1. Setup Lanterna Terminal & GUI with Mouse Capture
    val terminalFactory = DefaultTerminalFactory()
    terminalFactory.setMouseCaptureMode(MouseCaptureMode.CLICK_RELEASE)

    val terminal = terminalFactory.createTerminal()
    val screen = TerminalScreen(terminal)
    screen.startScreen()

    val gui = MultiWindowTextGUI(screen)
    val window = BasicWindow("AISuper Terminal")
    window.setHints(listOf(Window.Hint.FULL_SCREEN, Window.Hint.NO_DECORATIONS))

    val mainPanel = Panel(LinearLayout(Direction.VERTICAL))
    window.component = mainPanel

    val scope = CoroutineScope(Dispatchers.Default + Job())
    var activeApplet: Applet? = null
    var activeJob: Job? = null
    var modalJob: Job? = null

    fun startResolvedApplet(resolved: ResolvedApplet) {
        activeJob?.cancel()
        modalJob?.cancel()
        activeApplet?.close()

        val applet = Applet(
            engineFactory = { createAppJSEngine("app-ui") },
            resourceLoader = resolved.provider.createLoader(),
            keepDenials = false // The terminal has no permission screen.
        )
        activeApplet = applet

        scope.launch {
            try {
                applet.loadApplet(resolved.entry.entryPath)
            } catch (e: Exception) {
                gui.updateUI {
                    mainPanel.removeAllComponents()
                    mainPanel.addComponent(Label("Failed to load '${resolved.entry.name}': ${e.message}"))
                }
            }
        }

        activeJob = scope.launch {
            var layoutJob: Job? = null
            var previousRoot: LayoutRoot? = null
            var previousValues: Map<String, JsonElement> = emptyMap()
            var previousStyleSheet: StyleSheet? = null
            val lastTypedValues = mutableMapOf<String, String>()

            applet.currentFeature.collect { feature ->
                layoutJob?.cancel()
                previousRoot = null
                previousValues = emptyMap()
                previousStyleSheet = null
                lastTypedValues.clear()

                if (feature == null) {
                    gui.updateUI {
                        mainPanel.removeAllComponents()
                        mainPanel.addComponent(Label("Loading Applet..."))
                    }
                    return@collect
                }

                layoutJob = scope.launch {
                    combine(
                        feature.layoutRoot,
                        feature.values,
                        applet.currentStyleSheet
                    ) { root, values, styleSheet ->
                        Triple(root, values, styleSheet)
                    }.collect { (root, values, styleSheet) ->
                        val rootChanged = root != previousRoot
                        val styleChanged = styleSheet != previousStyleSheet
                        val changedKeys = values.filter { (k, v) -> previousValues[k] != v }.keys

                        val meaningfulChanges = changedKeys.filter { key ->
                            val typedVal = lastTypedValues[key]
                            val newVal = values[key]?.stringOrNull() ?: ""
                            typedVal != newVal
                        }

                        previousRoot = root
                        previousValues = values
                        previousStyleSheet = styleSheet

                        if (!rootChanged && !styleChanged && meaningfulChanges.isEmpty()) {
                            return@collect
                        }

                        gui.updateUI {
                            mainPanel.removeAllComponents()

                            if (styleSheet != null) {
                                val isDark = styleSheet.scheme == "dark"
                                val isProbablyDark = isDark || styleSheet.name?.contains("Neon", ignoreCase = true) == true || styleSheet.name?.contains("Dark", ignoreCase = true) == true

                                val bgHex = styleSheet.classes["screen"]?.backgroundColor
                                    ?: styleSheet.classes["screen"]?.containerColor
                                    ?: styleSheet.tokens.values["backgroundColor"]
                                    ?: styleSheet.tokens.values["containerColor"]
                                    ?: (if (isProbablyDark) "#000000" else null)
                                val fgHex = styleSheet.classes["screen"]?.textColor
                                    ?: styleSheet.defaults["Text"]?.textColor
                                    ?: (if (isProbablyDark) "#FFFFFF" else null)

                                val bg = toLanternaColor(bgHex)
                                val fg = toLanternaColor(fgHex)
                                if (bg != null || fg != null) {
                                    var base = gui.theme
                                    while (base is AisTheme) {
                                        base = base.baseTheme
                                    }
                                    val theme = AisTheme(fg, bg, base)
                                    gui.theme = theme
                                    window.theme = theme
                                    mainPanel.theme = theme
                                    mainPanel.fillColorOverride = bg
                                }
                            }

                            if (root != null) {
                                val rendered =
                                    renderWidget(root.layout, applet, values, styleSheet, lastTypedValues)
                                mainPanel.addComponent(rendered)
                                findFirstInteractable(rendered)?.takeFocus()
                            } else {
                                mainPanel.addComponent(Label("Loading Feature Layout..."))
                            }
                        }
                    }
                }
            }
        }

        modalJob = scope.launch {
            var currentModalWindow: BasicWindow? = null
            applet.modalHost.activeModal.collect { modal ->
                gui.updateUI {
                    currentModalWindow?.let { win ->
                        gui.removeWindow(win)
                        currentModalWindow = null
                    }

                    if (modal is ConfirmationRequest) {
                        val dialog = BasicWindow(modal.title)
                        dialog.setHints(listOf(Window.Hint.MODAL, Window.Hint.CENTERED))
                        dialog.setCloseWindowWithEscape(false)

                        val panel = Panel(LinearLayout(Direction.VERTICAL))
                        panel.addComponent(Label(modal.message))
                        panel.addComponent(EmptySpace(TerminalSize(0, 1)))

                        val buttonPanel = Panel(LinearLayout(Direction.HORIZONTAL))
                        val confirmBtn = Button(modal.confirmText) {
                            modal.onResult(true)
                            dialog.close()
                        }
                        val cancelBtn = Button(modal.cancelText) {
                            modal.onResult(false)
                            dialog.close()
                        }

                        buttonPanel.addComponent(confirmBtn)
                        buttonPanel.addComponent(cancelBtn)
                        panel.addComponent(buttonPanel)

                        dialog.component = panel
                        currentModalWindow = dialog
                        gui.addWindow(dialog)
                        confirmBtn.takeFocus()
                    }
                }
            }
        }
    }

    fun openEntry(entry: AppletEntry) {
        val targetPath = when (entry.sourceKind) {
            AppletSourceKind.ZIP -> Paths.get(entry.sourceRef)
            AppletSourceKind.DIRECTORY -> Paths.get(entry.sourceRef).resolve(entry.entryPath)
        }
        startResolvedApplet(JvmAppletScanner.resolveAppletPath(targetPath))
    }

    if (args.isNotEmpty()) {
        runCatching {
            JvmAppletScanner.resolveAppletPath(Paths.get(args[0]))
        }.onSuccess { resolved ->
            startResolvedApplet(resolved)
        }.onFailure { err ->
            mainPanel.addComponent(Label("Failed to load '${args[0]}': ${err.message}"))
            mainPanel.addComponent(Button("Quit") { window.close() })
        }
    } else {
        val defaultDir = JvmAppletScanner.getConfiguredAppletsDirectory()
        val entries = JvmAppletScanner.scanDirectory(defaultDir)
        mainPanel.addComponent(Label("AISuper Terminal — Applet Picker"))
        mainPanel.addComponent(Label("Directory: $defaultDir"))
        mainPanel.addComponent(EmptySpace(TerminalSize(0, 1)))
        if (entries.isEmpty()) {
            mainPanel.addComponent(Label("No applets found. Place folders or .zip archives in the directory above or pass a path via CLI."))
            mainPanel.addComponent(EmptySpace(TerminalSize(0, 1)))
            mainPanel.addComponent(Button("Quit") { window.close() })
        } else {
            entries.forEach { entry ->
                mainPanel.addComponent(
                    Button("${entry.name} [${entry.sourceKind.name}]") {
                        openEntry(entry)
                    }
                )
            }
            mainPanel.addComponent(EmptySpace(TerminalSize(0, 1)))
            mainPanel.addComponent(Button("Quit") { window.close() })
            findFirstInteractable(mainPanel)?.takeFocus()
        }
    }

    // 4. Start the GUI loop (Blocking)
    gui.addWindowAndWait(window)

    // 5. Cleanup
    scope.cancel()
    activeApplet?.close()
    screen.stopScreen()
}

/** Recursively searches a Component hierarchy to find the first focusable Interactable element */
private fun findFirstInteractable(component: Component): Interactable? {
    if (component is Interactable) return component
    if (component is Container) {
        for (child in component.children) {
            val found = findFirstInteractable(child)
            if (found != null) return found
        }
    }
    return null
}

/** Recursively maps an AISuper Widget to a Lanterna Component */
private fun renderWidget(
    widget: Widget,
    applet: Applet,
    values: Map<String, JsonElement>,
    styleSheet: StyleSheet?,
    lastTypedValues: MutableMap<String, String>
): Component {
    val visible = widget.visibilityId?.let { values[it]?.booleanOrNull() } ?: true
    if (!visible) return Label("")

    val component = when (widget) {
        is ColumnWidget -> {
            val panel = Panel(LinearLayout(Direction.VERTICAL))
            widget.children.forEach {
                panel.addComponent(
                    renderWidget(
                        it,
                        applet,
                        values,
                        styleSheet,
                        lastTypedValues
                    )
                )
            }

            if (widget.dynamicChildrenId != null) {
                val dynamicWidgets = resolveDynamicWidgets(values[widget.dynamicChildrenId])
                dynamicWidgets.forEach { child ->
                    panel.addComponent(renderWidget(child, applet, values, styleSheet, lastTypedValues))
                }
            }
            if (widget.isScrollable) {
                panel.withBorder(Borders.doubleLine())
            }
            panel
        }

        is RowWidget -> {
            val panel = Panel(LinearLayout(Direction.HORIZONTAL))
            widget.children.forEach {
                panel.addComponent(
                    renderWidget(
                        it,
                        applet,
                        values,
                        styleSheet,
                        lastTypedValues
                    )
                )
            }

            if (widget.dynamicChildrenId != null) {
                val dynamicWidgets = resolveDynamicWidgets(values[widget.dynamicChildrenId])
                dynamicWidgets.forEach { child ->
                    panel.addComponent(renderWidget(child, applet, values, styleSheet, lastTypedValues))
                }
            }
            panel
        }

        is TableWidget -> {
            val allRows: List<Widget> = buildList {
                addAll(widget.effectiveRows)
                val dynamicId = widget.effectiveDynamicId
                if (dynamicId != null) {
                    addAll(resolveDynamicWidgets(values[dynamicId]))
                }
            }.filter { row ->
                row.visibilityId?.let { values[it]?.booleanOrNull() } ?: true
            }

            val grid = allRows.map { row ->
                when (row) {
                    is TableRowWidget -> row.children
                    is RowWidget -> row.children
                    else -> listOf(row)
                }.filter { cell ->
                    cell.visibilityId?.let { values[it]?.booleanOrNull() } ?: true
                }
            }

            val numCols = maxOf(grid.maxOfOrNull { it.size } ?: 1, widget.columns.size.coerceAtLeast(1))
            val panel = Panel(GridLayout(numCols))
            grid.forEach { rowCells ->
                for (c in 0 until numCols) {
                    val cell = rowCells.getOrNull(c)
                    if (cell != null) {
                        panel.addComponent(renderWidget(cell, applet, values, styleSheet, lastTypedValues))
                    } else {
                        panel.addComponent(Label(""))
                    }
                }
            }
            if (widget.isScrollable) {
                panel.withBorder(Borders.singleLine())
            }
            panel
        }

        is UnknownWidget -> Label("")

        is TableRowWidget -> {
            val panel = Panel(LinearLayout(Direction.HORIZONTAL))
            widget.children.forEach {
                panel.addComponent(renderWidget(it, applet, values, styleSheet, lastTypedValues))
            }
            panel
        }

        is TextWidget -> Label(resolveText(widget.text, values))

        is ButtonWidget -> Button(widget.text) {
            // Dispatch action to Applet when pressed
            CoroutineScope(Dispatchers.Default).launch {
                applet.handleAction(widget.action, widget.actionArgs)
            }
        }

        is TextFieldWidget -> {
            val currentText = widget.id?.let { values[it]?.stringOrNull() } ?: ""
            val textBox = TextBox(TerminalSize(20, 1), currentText)
            // Push value changes back and register in our typing echo filter
            textBox.setTextChangeListener { newText, _ ->
                widget.id?.let { id ->
                    lastTypedValues[id] = newText
                    applet.updateValue(id, JsonPrimitive(newText))
                }
            }
            textBox
        }

        is ImageWidget -> {
            // Placeholders for Images in the Terminal
            val desc = widget.description.ifBlank { "Image" }
            val placeholder = Panel()
            placeholder.addComponent(Label("[Image Placeholder: $desc]"))
            placeholder
        }

        is DropdownWidget -> {
            val comboBox = ComboBox<String>()
            val options = resolveDropdownOptions(widget, values)
            options.forEach { comboBox.addItem(it.label) }

            // pre-select currently chosen value if any
            val currentValue = widget.id?.let { values[it]?.stringOrNull() }
            if (currentValue != null) {
                val idx = options.indexOfFirst { it.value == currentValue }
                if (idx >= 0) {
                    comboBox.selectedIndex = idx
                }
            }

            comboBox.addListener { selectedIndex, previousIndex, changedByUser ->
                if (changedByUser) {
                    widget.id?.let {
                        applet.updateValue(it, JsonPrimitive(options[selectedIndex].value))
                    }
                    widget.onChangeAction?.takeIf { it.isNotBlank() }?.let { action ->
                        CoroutineScope(Dispatchers.Default).launch {
                            applet.handleAction(
                                action,
                                listOf(JsonPrimitive(options[selectedIndex].value))
                            )
                        }
                    }
                }
            }
            comboBox
        }

        is SwitchWidget -> {
            val checkBox = CheckBox(widget.text)
            val isCheckedState = widget.id?.let { values[it]?.booleanOrNull() } ?: widget.checked
            checkBox.isChecked = isCheckedState
            checkBox.addListener { checked ->
                widget.id?.let { id ->
                    applet.updateValue(id, JsonPrimitive(checked))
                }
            }
            if (widget.fillMaxWidth || widget.fillMaxSize || widget.weight != null) {
                // Already handled at the end of the function
                checkBox
            } else {
                // If no layout data specified, center it vertically in its row if needed, 
                // but Lanterna default is fine. We just want to ensure it doesn't 
                // greedily consume everything if not told to.
                checkBox
            }
        }

        is ProgressWidget -> ProgressBar(0, 100).apply {
            val progressVal =
                widget.progressId?.let { values[it]?.floatOrNull() } ?: widget.progress ?: 0f
            value = (progressVal * 100).toInt()
        }

        is SpinnerWidget -> Label("...")

        is AudioPlayerWidget -> {
            val panel = Panel()
            panel.addComponent(Label("--- Audio Player ---"))
            panel.addComponent(Label(widget.title))
            panel.addComponent(Button("Play") {
                CoroutineScope(Dispatchers.Default).launch {
                    applet.handleModuleCommand("audioPlayer", widget.player, "play", emptyList())
                }
            })
            panel.addComponent(Button("Pause") {
                CoroutineScope(Dispatchers.Default).launch {
                    applet.handleModuleCommand("audioPlayer", widget.player, "pause", emptyList())
                }
            })
            panel.addComponent(Button("Stop") {
                CoroutineScope(Dispatchers.Default).launch {
                    applet.handleModuleCommand("audioPlayer", widget.player, "stop", emptyList())
                }
            })
            panel
        }

        is SliderWidget -> {
            val panel = Panel(LinearLayout(Direction.HORIZONTAL))
            val min = widget.min
            val max = if (widget.max > min) widget.max else min + 1f
            val step = widget.step ?: 1f
            val currentVal = widget.id?.let { values[it]?.floatOrNull() } ?: widget.value ?: min
            val clamped = currentVal.coerceIn(min, max)

            val label = Label(if (clamped % 1f == 0f) clamped.toInt().toString() else "%.2f".format(clamped))
            val pBar = ProgressBar(0, 100).apply {
                val frac = if (max > min) (clamped - min) / (max - min) else 0f
                value = (frac * 100).toInt()
            }

            panel.addComponent(Button(" - ") {
                val newVal = (clamped - step).coerceIn(min, max)
                widget.id?.let { id ->
                    lastTypedValues[id] = newVal.toString()
                    applet.updateValue(id, JsonPrimitive(newVal))
                }
                widget.onChangeAction?.takeIf { it.isNotBlank() }?.let { action ->
                    CoroutineScope(Dispatchers.Default).launch {
                        applet.handleAction(action, widget.actionArgs + JsonPrimitive(newVal))
                    }
                }
            })
            panel.addComponent(pBar)
            panel.addComponent(Button(" + ") {
                val newVal = (clamped + step).coerceIn(min, max)
                widget.id?.let { id ->
                    lastTypedValues[id] = newVal.toString()
                    applet.updateValue(id, JsonPrimitive(newVal))
                }
                widget.onChangeAction?.takeIf { it.isNotBlank() }?.let { action ->
                    CoroutineScope(Dispatchers.Default).launch {
                        applet.handleAction(action, widget.actionArgs + JsonPrimitive(newVal))
                    }
                }
            })
            panel.addComponent(label)
            panel
        }

        else -> Label("<Unsupported Widget: ${widget::class.simpleName}>")
    }

    return component.apply {
        // Handle common layout traits
        if (widget.fillMaxWidth || widget.fillMaxSize || widget.weight != null) {
            val grabHorizontal = widget.fillMaxWidth || widget.weight != null
            val growPolicy =
                if (grabHorizontal) LinearLayout.GrowPolicy.CanGrow else LinearLayout.GrowPolicy.None
            layoutData = LinearLayout.createLayoutData(LinearLayout.Alignment.Fill, growPolicy)
        }
    }
}

private fun toLanternaColor(hex: String?): TextColor? {
    if (hex.isNullOrBlank()) return null
    return try {
        // Strip alpha if present (#AARRGGBB -> #RRGGBB)
        val cleanHex = if (hex.startsWith("#") && hex.length == 9) {
            "#" + hex.substring(3)
        } else {
            hex
        }
        TextColor.Factory.fromString(cleanHex)
    } catch (e: Exception) {
        null
    }
}

private class AisTheme(
    private val fg: TextColor?,
    private val bg: TextColor?,
    val baseTheme: Theme
) : Theme {
    override fun getDefinition(clazz: Class<*>?): ThemeDefinition {
        val baseDef = baseTheme.getDefinition(clazz) ?: baseTheme.defaultDefinition
        return object : ThemeDefinition by baseDef {
            override fun getActive(): ThemeStyle = AisStyle(fg, bg, baseDef.active)
            override fun getInsensitive(): ThemeStyle = AisStyle(fg, bg, baseDef.insensitive)
            override fun getSelected(): ThemeStyle = AisStyle(fg, bg, baseDef.selected)
            override fun getCustom(name: String?): ThemeStyle = AisStyle(fg, bg, baseDef.getCustom(name))
        }
    }

    override fun getDefaultDefinition(): ThemeDefinition = getDefinition(null)
    override fun getWindowPostRenderer(): WindowPostRenderer? = baseTheme.windowPostRenderer
    override fun getWindowDecorationRenderer(): WindowDecorationRenderer? = baseTheme.windowDecorationRenderer
}

private class AisStyle(
    private val fg: TextColor?,
    private val bg: TextColor?,
    private val baseStyle: ThemeStyle
) : ThemeStyle {
    override fun getForeground(): TextColor = fg ?: baseStyle.foreground
    override fun getBackground(): TextColor = bg ?: baseStyle.background
    override fun getSGRs(): EnumSet<SGR> = baseStyle.getSGRs()
}

/** Helper to safely update GUI components from Coroutine threads */
private fun MultiWindowTextGUI.updateUI(block: () -> Unit) {
    guiThread.invokeLater { block() }
}
