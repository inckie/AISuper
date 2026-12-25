---
categories:
- system-overview
created: '2026-06-20T05:03:47.078480+00:00'
id: ui-layout-system
modified: '2026-12-25T23:14:55.198010+00:00'
tags:
- ui
- layout
- rendering
- widgets
title: UI and Layout System
type: leaf
---

# UI and Layout System

The AISuper UI is driven by a data-driven layout system, ensuring that the same applet looks and behaves consistently across native and web platforms.

## Core Concepts

| Concept | Description |
| :--- | :--- |
| **Widget** | Base visual component provided by the runtime (Label, Button, TextField, Image, etc.). |
| **Layout** | A JSON-defined spatial arrangement of Widgets (Column, Row). |
| **Styling** | Class-based rules defined in a `StyleSheet` and resolved at render time. |

## Platform Renderers

The UI is rendered using a "thin" layer that maps the widget tree to platform-specific primitives:

*   **Native UI (`:composeApp`)**: Uses **Compose Multiplatform** to render widgets on Android, iOS, and Desktop.
*   **Native C++ Desktop UI (`cui-app/`)**: A zero-JVM C++20 renderer built on **CUI (`v1.6.0`)** + **LunaSVG (`v3.5.0`)** with aspect-ratio-preserving Fit (`contain`) image/SVG scaling, backed in-process by Kotlin/Native (`:native-bridge`). See [[cui-native-frontend|CUI + Kotlin/Native Desktop Frontend]].
*   **Web UI (`client-react/` & `@aisuper/applet-web-runtime`)**: A shared recursive **React** `WidgetRenderer` that maps the same widget tree to DOM elements.
*   **App Widgets (`AISuperWidget`)**: **Jetpack Glance** implementation for Android home screen widgets.

## Specialized Interactive Widget Layouts & Ambient `TileReport`

Applets running as Android home screen widgets or host Live Tiles can provide dedicated widget/ambient UIs separate from their full interactive app layout:

* **Presentation Mode (`FeaturePresentationMode`):** Features launch in either `FeaturePresentationMode.APP` (default) or `FeaturePresentationMode.WIDGET` (used by `WidgetAppletManager` when binding `AISuperWidget`). JS scripts can inspect the active mode at runtime via `getPresentationMode()` (`"app"` or `"widget"`).
* **Specialized Widget Layout (`widgetLayout`):**
  * **Declarative:** Features may declare `"widgetLayout": "files/my_widget_layout.json"` (or `layouts["widget"]`) on `FeatureDefinition`. When running in `WIDGET` mode, `Feature` prioritizes loading it into `Feature.widgetLayoutRoot` (and falls back to the main layout otherwise).
  * **Programmatic / Dynamic:** JS scripts can call `setWidgetLayout(layoutJsonOrObject)` at runtime or export a `getWidgetLayout()` hook invoked when the feature initializes.
* **Ambient Telemetry (`TileReport` & `TileReportRegistry`):**
  * Defined in shared `packages/rpc-core` (`com.damn.aisuper.ambient`: `TileReport`, `TileFace`, `TileMetric`, `TileAction`, `TileSizeHint`, `TileHealth`).
  * Features can publish ambient reports via `setTileReport(report)` (or export `getTileReport()`), updating `Feature.tileReport` and emitting `notifications/tileUpdated` in `TileReports` (`TileReportRegistry`).
* **Android Glance Rendering Priority (`AISuperWidget.kt`):**
  1. `widgetLayoutRoot` → renders the specialized Glance widget layout tree (`RenderWidget(...)`).
  2. `tileReport` → falls back to `RenderTileReport(...)`, rendering title/health badge, headline/subheadline, metrics, and interactive `FilledButton` actions wired to `WidgetActionCallback`.
  3. `layoutRoot` → falls back to the standard full feature layout.
* **Android Widget Lifecycle:**
  * Android updates a widget every 30 minutes. If its applet is older than 15 minutes it is restarted, so `initialize()` runs again and is the place to fetch fresh data. Values kept only in memory are lost; use persistent storage.
  * Widget buttons run their action, then the widget is redrawn. Tapping anywhere else opens the feature in the app.
  * In a `Row` or `Column`, every child with a `weight` gets an equal share, whatever the number. Buttons with a transparent `containerColor` render as plain text.
  * While the app is closed, `geoGetCurrent()` usually finds no location. Save the last position in app mode and reuse it in widget mode.

## Data the Runtime Does Not Know

An applet can be newer than the app that opens it, or contain a mistake. One unknown part must not take the screen down:

* **Widgets.** Each widget is decoded on its own. One with an unknown `type`, or with a field of the wrong type (`"text": {}`), becomes an `UnknownWidget`: it draws nothing, keeps its original JSON, and its siblings stay. This holds for layout files, `setLayout()` and dynamic children, whether these are an array or a JSON string. The log names the place, for example `layout.children[1]: Chart: ...`.
* **Tile reports.** An unknown `health` word reads as `idle` and an unknown `sizeHint` as `medium`. Upper and lower case do not matter.
* **Other renderers.** The C++ client reads widget fields through `field(widget, "text", "")`, which returns the default when the type is wrong; `json::value()` would throw and end the app. The web client skips a widget that fails to render and writes a warning to the browser console.
* **Tools that write files do the opposite.** `file_write`, `file_edit` and the built-in agent refuse the same mistakes, because the author can still fix them.

When you add a renderer or a message, decide what an unknown word means there, and test it with one.

## Modal Dialogs & Alerts

Modal dialogs (such as awaitable, non-cancellable confirmations) are managed by a separate modal context provider (`ModalContextProvider` in Compose, persistent `cui_dialog_begin` in `cui-app`, `ModalHostState` parity in web workers) completely outside the widget rendering tree. See [[modal-dialog-system|Modal Dialog and Confirmation System]].

## Design Patterns
For more details on building interfaces, see the [[dynamic-interfaces-skill|Dynamic Interfaces Skill]].

---
**Implementation Details:** [[src:internals/layout-models]]