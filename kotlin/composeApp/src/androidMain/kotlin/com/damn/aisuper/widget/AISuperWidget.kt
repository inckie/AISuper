package com.damn.aisuper.widget

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.damn.aisuper.R
import com.damn.aisuper.ambient.TileHealth
import com.damn.aisuper.ambient.TileReport
import com.damn.aisuper.applet.AndroidShortcutHelper
import com.damn.aisuper.layout.ImageWidget
import com.damn.aisuper.layout.LayoutRoot
import com.damn.aisuper.layout.StyleSheet
import com.damn.aisuper.layout.Widget
import com.damn.aisuper.layout.frontend.glance.LocalWidgetTapAction
import com.damn.aisuper.layout.frontend.glance.RenderWidget
import com.damn.aisuper.layout.parseColorOrNull
import com.damn.aisuper.modules.impl.platform.android.AndroidAppContextHolder
import com.damn.aisuper.runtime.Applet
import com.damn.aisuper.runtime.Feature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URL

/** Preference key: serialized AndroidAppletRef identifying the applet backing this widget. */
val PREF_APPLET_REF = stringPreferencesKey("applet_ref")
/** Preference key: which featureId this widget instance is bound to. */
val PREF_FEATURE_ID = stringPreferencesKey("feature_id")
/** Serialised StyleSheet JSON for the selected style. */
val PREF_STYLE_JSON = stringPreferencesKey("style_json")

private val json = Json { ignoreUnknownKeys = true }

private const val TAG = "AISuperWidget"

/** Half of the widget's updatePeriodMillis: periodic updates reload the applet, taps and resizes reuse it. */
private const val APPLET_MAX_AGE_MS = 15 * 60 * 1000L

private const val PRELOAD_TIMEOUT_MS = 20_000L

/** Outlives a widget update, because loading an applet can't be cancelled half way. */
private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

@OptIn(ExperimentalGlanceApi::class)
class AISuperWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun providePreview(context: Context, widgetCategory: Int) = provideContent {
        WidgetPreviewContent()
    }

    @SuppressLint("RestrictedApi")
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        AndroidAppContextHolder.appContext = context.applicationContext
        // Load before the first frame: until then the launcher keeps showing the previous content
        val preloaded = withTimeoutOrNull(PRELOAD_TIMEOUT_MS) {
            loadScope.async { preloadApplet(context, id) }.await()
        }

        provideContent {
            val prefs      = currentState<Preferences>()
            val appletRef  = prefs[PREF_APPLET_REF]  ?: ""
            val featureId  = prefs[PREF_FEATURE_ID]  ?: ""
            val styleJson  = prefs[PREF_STYLE_JSON]   ?: ""

            val styleSheet: StyleSheet? = styleJson.takeIf { it.isNotBlank() }?.let {
                try {
                    json.decodeFromString<StyleSheet>(it)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse style JSON: ${e.message}")
                    null
                }
            }

            if (featureId.isEmpty() || appletRef.isEmpty()) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(Color(0xFF1565C0)))
                        .padding(12.dp),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally
                ) {
                    Text(
                        androidx.glance.LocalContext.current.getString(R.string.lbl_tap_hold_to_configure),
                        style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp)
                    )
                }
                return@provideContent
            }

            var applet by remember { mutableStateOf(preloaded) }
            var loadFailed by remember { mutableStateOf(false) }

            LaunchedEffect(appletRef, featureId) {
                applet = WidgetAppletManager.getOrCreateApplet(context, id, appletRef, featureId)
                loadFailed = applet == null
            }

            val currentFeatureFlow = applet?.currentFeature ?: MutableStateFlow<Feature?>(null)
            val currentFeature by currentFeatureFlow.collectAsState()

            val layoutRootFlow = currentFeature?.layoutRoot ?: MutableStateFlow<LayoutRoot?>(null)
            val layoutRoot by layoutRootFlow.collectAsState()

            val widgetLayoutRootFlow = currentFeature?.widgetLayoutRoot ?: MutableStateFlow<LayoutRoot?>(null)
            val widgetLayoutRoot by widgetLayoutRootFlow.collectAsState()

            val tileReportFlow = currentFeature?.tileReport ?: MutableStateFlow<TileReport?>(null)
            val tileReport by tileReportFlow.collectAsState()

            val valuesFlow = currentFeature?.values ?: MutableStateFlow(emptyMap())
            val valuesMap by valuesFlow.collectAsState()

            val activeLayout = widgetLayoutRoot ?: layoutRoot

            LaunchedEffect(activeLayout, valuesMap) {
                if (activeLayout != null) {
                    withContext(Dispatchers.IO) {
                        cacheImages(activeLayout, valuesMap.toMutableMap(), context)
                    }
                }
            }

            val screenBg = parseColorOrNull(
                tileReport?.accentColor ?: styleSheet?.classes?.get("screen")?.backgroundColor
            ) ?: Color(0xFF121212.toInt())

            val openFeature = actionStartActivity(AndroidShortcutHelper.launchIntent(context, appletRef, featureId))
            CompositionLocalProvider(LocalWidgetTapAction provides openFeature) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(screenBg))
                        .padding(4.dp)
                        .clickable(openFeature)
                ) {
                    when {
                        widgetLayoutRoot != null -> {
                            RenderWidget(
                                widget = widgetLayoutRoot!!.layout,
                                values = valuesMap,
                                styleSheet = styleSheet,
                                modifier = GlanceModifier.fillMaxSize()
                            )
                        }
                        tileReport != null -> {
                            RenderTileReport(
                                report = tileReport!!,
                                modifier = GlanceModifier.fillMaxSize()
                            )
                        }
                        layoutRoot != null -> {
                            RenderWidget(
                                widget = layoutRoot!!.layout,
                                values = valuesMap,
                                styleSheet = styleSheet,
                                modifier = GlanceModifier.fillMaxSize()
                            )
                        }
                        else -> {
                            Column(
                                modifier = GlanceModifier.fillMaxSize(),
                                verticalAlignment = Alignment.Vertical.CenterVertically,
                                horizontalAlignment = Alignment.Horizontal.CenterHorizontally
                            ) {
                                Text(
                                    context.getString(
                                        if (loadFailed) R.string.lbl_widget_unavailable else R.string.lbl_widget_loading
                                    ),
                                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun preloadApplet(context: Context, id: GlanceId): Applet? {
    val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
    val appletRef = prefs[PREF_APPLET_REF] ?: return null
    val featureId = prefs[PREF_FEATURE_ID] ?: return null
    return WidgetAppletManager.getOrCreateApplet(context, id, appletRef, featureId, APPLET_MAX_AGE_MS)
}

/** Ambient TileReport renderer for Android Glance interactive widgets. */
@SuppressLint("RestrictedApi")
@androidx.compose.runtime.Composable
private fun RenderTileReport(
    report: TileReport,
    modifier: GlanceModifier = GlanceModifier
) {
    val healthColor = when (report.health) {
        TileHealth.HEALTHY -> Color(0xFF10B981)
        TileHealth.WARNING -> Color(0xFFF59E0B)
        TileHealth.ERROR -> Color(0xFFEF4444)
        TileHealth.SYNCING -> Color(0xFF06B6D4)
        TileHealth.IDLE -> Color(0xFF94A3B8)
    }
    val actions = (report.front.actions + report.back?.actions.orEmpty()).take(2)

    Column(
        modifier = modifier.padding(8.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = report.title,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = GlanceModifier.defaultWeight()
            )
            Text(
                text = report.front.badge ?: report.health.name,
                style = TextStyle(
                    color = ColorProvider(healthColor),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = report.front.headline,
            style = TextStyle(
                color = ColorProvider(Color.White),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        )
        val subText = report.front.subheadline.ifBlank { report.front.body }
        if (subText.isNotBlank()) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = subText,
                style = TextStyle(color = ColorProvider(Color(0xFFE2E8F0)), fontSize = 12.sp)
            )
        }
        if (report.front.metrics.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                report.front.metrics.take(3).forEachIndexed { idx, metric ->
                    if (idx > 0) Spacer(modifier = GlanceModifier.width(8.dp))
                    Column {
                        Text(
                            text = metric.label,
                            style = TextStyle(color = ColorProvider(Color(0xFFCBD5E1)), fontSize = 10.sp)
                        )
                        Text(
                            text = listOfNotNull(metric.value, metric.unit).joinToString(" "),
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
        if (actions.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                actions.forEachIndexed { idx, act ->
                    if (idx > 0) Spacer(modifier = GlanceModifier.width(6.dp))
                    FilledButton(
                        text = act.label,
                        onClick = actionRunCallback<WidgetActionCallback>(
                            actionParametersOf(
                                KEY_ACTION to act.action,
                                KEY_ARGS to JsonArray(act.args).toString()
                            )
                        )
                    )
                }
            }
        }
    }
}

/** Static preview shown in the Android widget picker. */
@SuppressLint("RestrictedApi")
@androidx.compose.runtime.Composable
private fun WidgetPreviewContent() {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFF1565C0)))
            .padding(12.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally
    ) {
        Text(
            androidx.glance.LocalContext.current.getString(R.string.lbl_aisuper_widget),
            style = TextStyle(color = ColorProvider(Color.White), fontSize = 16.sp)
        )
        Text(
            androidx.glance.LocalContext.current.getString(R.string.lbl_tap_hold_to_configure),
            style = TextStyle(color = ColorProvider(Color(0xFFBBDEFB)), fontSize = 12.sp)
        )
    }
}

class AISuperWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AISuperWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        MainScope().launch {
            val manager = GlanceAppWidgetManager(context)
            appWidgetIds.forEach { appWidgetId ->
                try {
                    val glanceId = manager.getGlanceIdBy(appWidgetId)
                    updateAppWidgetState(
                        context,
                        PreferencesGlanceStateDefinition,
                        glanceId
                    ) { prefs ->
                        prefs.toMutablePreferences().apply { clear() }
                    }
                    WidgetAppletManager.removeApplet(glanceId)
                    Log.d(TAG, "Cleared state for widget $appWidgetId")
                } catch (e: Exception) {
                    Log.w(
                        TAG,
                        "Could not delete state for widget $appWidgetId: ${e.message}"
                    )
                }
            }
        }
    }
}

private fun cacheImages(
    layoutRoot: LayoutRoot?,
    valuesMap: MutableMap<String, JsonElement>,
    context: Context
) {
    val imageUrls = mutableSetOf<String>()
    if (layoutRoot != null) imageUrls += collectImageUrls(layoutRoot.layout)
    valuesMap.values.forEach { element -> imageUrls += collectImageUrlsFromValue(element) }

    imageUrls.forEach { url ->
        try {
            val file = WidgetImageCache.cacheFile(context, url)
            if (!file.exists()) {
                file.parentFile?.mkdirs()
                val bytes = URL(url).openStream().use { it.readBytes() }
                file.writeBytes(bytes)
            }
        } catch (_: Exception) {
        }
    }
}

private fun collectImageUrls(widget: Widget): List<String> = when (widget) {
    is ImageWidget -> listOfNotNull(widget.url.takeIf { it.isNotBlank() })
    is com.damn.aisuper.layout.ColumnWidget ->
        widget.children.flatMap { collectImageUrls(it) }
    is com.damn.aisuper.layout.RowWidget ->
        widget.children.flatMap { collectImageUrls(it) }
    is com.damn.aisuper.layout.TableWidget ->
        widget.effectiveRows.flatMap { collectImageUrls(it) }
    is com.damn.aisuper.layout.TableRowWidget ->
        widget.children.flatMap { collectImageUrls(it) }
    else -> emptyList()
}

private fun collectImageUrlsFromValue(element: JsonElement): List<String> {
    val array: JsonArray = when (element) {
        is JsonArray -> element
        is JsonPrimitive -> {
            val str = element.content
            try {
                Json.parseToJsonElement(str) as? JsonArray
            } catch (_: Exception) {
                null
            }
        }

        else -> null
    } ?: return emptyList()

    return array.mapNotNull { item ->
        if (item is JsonObject) {
            val type = (item["type"] as? JsonPrimitive)?.content
            if (type == "Image") {
                (item["url"] as? JsonPrimitive)?.content
                    ?.takeIf { it.isNotBlank() }
            } else null
        } else null
    }
}
