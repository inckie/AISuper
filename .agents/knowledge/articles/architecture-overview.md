---
categories:
- system-overview
- architecture
created: '2026-06-20T04:50:15.468213+00:00'
id: architecture-overview
modified: '2026-12-31T21:10:00.000000+00:00'
tags:
- architecture
- overview
- kotlin
- multiplatform
- compose
- cui
- kotlin-native
title: Architecture Overview
type: leaf
---

# AI Super App - Architecture Overview

## Overview
The AI Super App is a container application designed to load and execute dynamic "Applets". Applets are defined by a set of artifacts (manifest JSON, layout JSON, JS/TS scripts) and run inside a sandboxed environment. The core goal is to allow an "External" AI to generate these applets to fulfil specific user needs on-the-fly.

---

## Gradle & Shared Package Structure

```
:androidApp  ──► :composeApp ──► :shared ──► packages/rpc-core (KMP)
                      │               ▲
                      └──► :applet-provider ──► :shared
                                 ▲              │
:server ────────────────────────►┘              │
   (Ktor JVM)     also ─────────────────────────┤
                                                │
:native-bridge (K/N sharedLib) ─────────────────┘
   ▲  (7-function C ABI: aisuper_core.dll/.so/.dylib)
cui-app/ (C++20 + CUI + LunaSVG)

client-react/ (npm/Vite)  ── REST/SSE ──► :server
   └─ consumes packages/applet-web-runtime + packages/rpc-core-ts
modules-ts/   (npm/tsc)   ── compiled JS loaded at runtime by :shared engine
```

### Shared Packages (`packages/`)
Reusable protocol, storage, ambient tile, and React web runtime libraries shared between AISuper and FluentOS:

| Package | Stack / Role | Key Contents |
|---|---|---|
| `packages/rpc-core` (`:rpc-core`) | Kotlin Multiplatform (`commonMain`) | `rpc/` (`RpcSurface`, `RpcRouter`, `SurfaceRegistry`, `ReflectiveRpcSurface`, `RemoteRpcSurface`, `McpServer`, `RpcTransport`), `toolbox/` (scopes & descriptors), `storage/` (`StateStorage`, `ScopedStateStorage`, `InMemoryStateStorage`, `StorageScope`), `ambient/` (`TileReport`, `TileReportRegistry`) |
| `packages/rpc-core-ts` (`@aisuper/rpc-core`) | TypeScript | `src/reflection.ts` (TC39 decorator metadata, `TsSurfaceRegistry`, `TsRpcRouter`), `src/transports.ts` (`HttpRpcTransport`, `WebSocketRpcTransport`, `LocalRpcTransport`), `src/appletCore.ts` and `src/appletScript.ts` (the JavaScript core that TinyJS and FluentOS share), `src/index.ts` |
| `packages/diagnostics-ts` (`@aisuper/diagnostics`) | TypeScript | `src/mocking.ts` (mock rules, `@mock`), `src/observability.ts` (`@log`, `@fails`, `Trace`), `src/profiler.ts` (`@profile`). Has no dependencies, so other projects can use it without the applet runtime. |
| `packages/android-calendar` | Android Kotlin source folder (no Gradle module) | `AndroidCalendar`: `CalendarContract` reads. AISuper `:shared` adds it as a source dir; FluentOS can do the same through its submodule |
| `packages/applet-web-runtime` (`@aisuper/applet-web-runtime`) | React + TypeScript | `src/types.ts` (layout, confirmation modal, and `TileReport` TS mirrors), `src/layoutUtils.ts`, `src/WidgetRenderer.tsx`, `src/appletLoader.ts`, `src/index.ts` |

### `:shared`  *(Kotlin Multiplatform library)*
Targets: `android`, `iosArm64`, `iosSimulatorArm64`, `jvm`, `js`, `wasmJs`, `mingwX64`, `linuxX64`, `macosArm64` (`quickjsMain`, `composeAudioMain`, `desktopNativeMain`).

The **pure logic core** – no server wiring, and no UI, see [[law-thin-renderers]]. Uses `packages/rpc-core` for `storage/`, `rpc/`, and `ambient/`. Contains:

| Sub-package | Contents |
|---|---|
| `runtime/` | `Applet`, `Feature`, `FeaturePresentationMode` (`APP`, `WIDGET`), `widgetLayoutRoot`, `tileReport`, `AppletManifest`, `AppletResourceLoader`, `StorageBindings`, `XmlJsonParser` |
| `engine/` | `AppJSEngine` interface, `KeightJSEngine` / `QuickJS` engines, `createAppJSEngine()` expect/actual, `JsonBridgeConversion` |
| `layout/` | Serializable widget model: `Widget` union, `LayoutRoot`, `StyleSheet`, `StyleRule`, `StyleTokens` |
| `modal/` | Decoupled modal system: `ModalRequest`, `ConfirmationRequest`, `ModalHostState`, `DefaultModalHostState` (see [[modal-dialog-system|Modal Dialog System]]) |
| `permissions/` | What each applet may do: `AppletPermissions`, `PermissionStore`, `SavedPermissions` (see [[applet-permissions|Applet Permissions]]) |
| `modules/` | `FeatureModule`, `FeatureModuleContext`, `FeatureModuleHost` (bridging to `SurfaceRegistry`), `FeatureModuleFactory`; built-ins: `http`, `audioPlayer`, `geolocation`, `os` (battery, locale, theme, network state, writing the clipboard), `calendar` (Android), `jsModule`, `mcpHttp`, and `impl/rpc/` (`FeatureModuleRpcSurface`, `RpcSurfaceFeatureModule`, `KtorHttpRpcTransport`) |
| `storage/` | Re-exports/binds shared `StateStorage`, `ScopedStateStorage`, `PersistentStateStorage`, `CompositeStateStorage` from `packages/rpc-core` (see [[state-management-and-persistence|State Management and Persistence]]) |

### `:applet-provider`  *(Kotlin Multiplatform library)*
Targets: `android`, `iosArm64`, `iosSimulatorArm64`, `jvm`, `js`, `wasmJs`.

Responsible for **discovering and supplying applet artifacts** to whoever needs them (no baked-in default applet).

| Class | Description |
|---|---|
| `AppletProvider` interface | `fun createLoader(): AppletResourceLoader` |
| `AppletCatalog` (`commonMain`) | `AppletEntry`, `ResolvedApplet`, `AppletSourceKind` (`DIRECTORY`, `ZIP`), `parseAppletManifestBytes()` |
| `AppletProviders` (`jvmMain`) | Factory: `filesystem(root, fallbackRoots)`, `zip(zipPath, rootPrefix)` |
| `JvmAppletScanner` (`jvmMain`) | Scans a configurable default directory (`~/.aisuper/applets` by default) and resolves folders, `.zip` archives, or `applet.json` paths |

### `:composeApp`  *(Kotlin Multiplatform app)*
Targets: `android`, `iosArm64`, `iosSimulatorArm64`, `jvm` (Desktop), `js` (Browser), `wasmJs` (Browser).

Responsible for **all Compose UI rendering, applet picker/status bar host UI, and platform entry points**. No server logic here.

| Source set | Key files |
|---|---|
| `commonMain/host/` | `AppletPickerScreen.kt`, `AppletStatusBar.kt`, `AppletHostModels.kt` – directory picker, external browse, and running status bar |
| `commonMain/modal/` | `ModalContextProvider.kt` – standalone modal host rendering dialogs over the UI |
| `commonMain/layout/frontend/rikka/` | `RikkaLayoutRenderer.kt` (primary renderer), `RikkaFrontendTheme.kt` |
| `commonMain/layout/frontend/material3/` | `Material3LayoutRenderer.kt` |
| `commonMain/layout/` | `LayoutRenderUtils.kt`, `ColorUtils.kt` |
| `androidMain/applet/` | `AndroidAppletScanner.kt`, `AndroidSafDirectoryAppletProvider.kt`, `AndroidZipAppletProvider.kt`, `AndroidShortcutHelper.kt` |
| `androidMain/layout/frontend/glance/` | `GlanceLayoutRenderer.kt` – App Widgets via Jetpack Glance |
| `androidMain/widget/` | `WidgetAppletManager.kt` (`FeaturePresentationMode.WIDGET`), `AISuperWidget.kt` (`widgetLayoutRoot` / `RenderTileReport` / `layoutRoot`), widget config helpers |
| `jvmMain/` | `main.kt` – Desktop Compose window with picker, folder/file dialogs, drag-and-drop, and MCP harness |
| `webMain/` | `main.kt` – Browser Compose canvas |

### `:native-bridge`  *(Kotlin/Native shared library)*
Targets: `mingwX64`, `linuxX64`, `macosArm64` (`sharedLib` with `baseName = "aisuper_core"`, post-link symbol stripping on Release builds).

Compiles `:shared` (`desktopNativeMain`) with both QuickJS and Keight JS engines into `aisuper_core.dll` / `.so` / `.dylib` and exports 7 flat `@CName` C functions (`aisuper_session_create`, `load_applet`, `send_action`, `set_value`, `module_command`, `respond_modal`, `destroy`) with atomic `flatMapLatest` state snapshots and modal callbacks.

### `cui-app/`  *(C++20 + CUI v1.6.0 Desktop Frontend)*
Thin native C++20 desktop shell (~1.1 MB executable) built with CMake/Ninja and CUI (`v1.6.0`), `nlohmann/json`, `miniz`, and `LunaSVG`. Dynamically loads `aisuper_core` via `LoadLibraryW` / `dlopen`, loads directory / `applet.json` / `.zip` / dropped applets, renders widgets with aspect-ratio-preserving Fit images & SVGs (`currentColor`), and hosts persistent modal confirmation dialogs. See [[cui-native-frontend|CUI + Kotlin/Native Desktop Frontend]].

### `:androidApp`  *(Android application shell)*
Thin Android app module that depends on `:composeApp`. Provides `AndroidManifest.xml`, signing, and packaging.

### `:server`  *(JVM application – Ktor)*
A **headless HTTP server** that runs applets server-side and exposes them over REST + SSE so web/remote clients can drive them without a native runtime. Contains the headless layer (`com.damn.aisuper.headless`: `HeadlessSessionManager`, `HeadlessSession`, `HeadlessApiModels`, `RemoteAppletClient`).

The state message, `HeadlessSessionSnapshot`, is in `:shared` (`SessionSnapshot.kt`), because the C++ bridge sends the same one. The web client describes it by hand in `packages/applet-web-runtime/src/types.ts`. Both sides are tested against one recorded message, `packages/applet-web-runtime/tests/session-message.json`: a new field needs a change in all three.

Entry point: `ServerMain.kt` (`GET /health`, `POST /sessions`, `GET /sessions`, `GET /sessions/{id}/state`, `POST /sessions/{id}/action`, `POST /sessions/{id}/value`, `POST /sessions/{id}/module-command`, `POST /sessions/{id}/modal-response`, `GET /sessions/{id}/events`, `GET /permissions`, `POST /permissions`).

### `client-react/`  *(Vite + React + TypeScript)*
**Browser UI** that connects to `:server` via `src/api.ts` + `src/App.tsx`, delegating declarative widget rendering, shared layout types, and JSON helpers to **`@aisuper/applet-web-runtime`** (`packages/applet-web-runtime`) and RPC transport utilities to **`@aisuper/rpc-core`** (`packages/rpc-core-ts`).

### `modules-ts/`  *(npm + TypeScript)*
TypeScript source for JavaScript modules loaded by the engine at runtime.

---

## Data Flow

### Native Compose path (`:composeApp`)

```
Platform entry point (MainActivity / main.kt / …)
  └─ AppletScanner (directory / SAF / ZIP) → AppletPickerScreen
       └─ AppletProvider → AppletResourceLoader
            └─ Applet.loadApplet(entryPath, presentationMode = APP | WIDGET)
                 ├─ Parse AppletManifest
                 ├─ Launch entry Feature
                 │   ├─ Load layout JSON → layoutRoot (& widgetLayout / layouts["widget"] when WIDGET)
                 │   ├─ Load + evaluate feature script (AppJSEngine / Keight)
                 │   ├─ Attach FeatureModules via FeatureModuleHost → mirrors into SurfaceRegistry
                 │   └─ Call script.initialize() (+ getWidgetLayout() / getTileReport() in WIDGET mode)
                 ├─ modalHost (StateFlow<ModalRequest?>) → ModalContextProvider (Compose Dialogs)
                 └─ currentFeature / layoutRoot / widgetLayoutRoot / tileReport / values (StateFlows)
                      ├─ App: AppletStatusBar + RikkaLayoutRenderer / Material3LayoutRenderer → Compose UI
                      └─ Home Widget: AISuperWidget (widgetLayoutRoot → RenderTileReport → layoutRoot)
```

### Headless / Web path (`:server` + `client-react`)

```
client-react (browser)
  POST /sessions  ──────────────────────────────────────────►
                                                    ServerMain (Ktor)
                                                      └─ HeadlessSessionManager.create(manifestPath)
                                                           └─ Applet.loadApplet(…)   [same core]
                                                                └─ HeadlessSession
                                                                     ├─ snapshot() → REST response
                                                                     └─ events Flow → SSE stream
  ◄── event: state ──────────────────────────────────────────────────────────────────────
  EventSource in App.tsx → @aisuper/applet-web-runtime WidgetRenderer → React DOM
```

### User action dispatch

```
UI event (Compose click / React button / Glance WidgetActionCallback)
  ├─ [Native]  Feature.handleAction(action, args)
  └─ [Web]     POST /sessions/{id}/action → applet.handleAction(action, args)
                    └─ AppJSEngine.callFunction(actionName, args)
                         └─ JS feature script function
                              ├─ May call registered Kotlin module functions or bridged RpcSurfaces
                              ├─ May call await confirm(...) → modalHost.showConfirmation()
                              ├─ May call setValue(key, value), setWidgetLayout(...), or setTileReport(...)
                              └─ Layout / tile / values changes → snapshot pushed to client (SSE / recompose / Glance)
```

---

## Platform Backends & Security Model

### Platform Matrix
* **Android**: QuickJS (Keight), `SharedPreferences` (`KStorage`), Compose + Glance (`AISuperWidget` with specialized widget layouts & `TileReport` cards), SAF/ZIP applet loading & pinned/dynamic shortcuts
* **iOS**: QuickJS (Keight), `UserDefaults` (`KStorage`), Compose Multiplatform
* **Desktop/JVM**: QuickJS (Keight), file-based properties (`KStorage`), Compose for Desktop / Lanterna TUI, directory/ZIP/drag-and-drop applet loading
* **Desktop Native (CUI + Kotlin/Native)**: `:native-bridge` (`aisuper_core` DLL/so/dylib) + `cui-app/` (C++20 + CUI v1.6.0 + LunaSVG), QuickJS + Keight, Ktor WinHttp/Curl, file-backed `PersistentStateStorage`, stub audio player
* **Web / Browser (Compose)**: Native browser JS, `LocalStorage` (`KStorage`), Compose for Web canvas
* **Web / Browser (React)**: No Kotlin; `client-react/` (`@aisuper/applet-web-runtime` + `@aisuper/rpc-core`) connects to `:server` via REST/SSE with server-side storage

### Security Model
1. **Scope Enforcement**: `ScopedStateStorage` (in shared `packages/rpc-core`) prevents cross-scope access (`Applet`, `Feature`, `Module`, `ModuleGlobal`, and isolated `Pod`; see [[state-management-and-persistence|State Management and Persistence]]).
2. **Script Isolation**: JS executes in a sandboxed engine; only explicitly registered host functions are callable.
3. **Function Registration**: Native modules declare their exact JS surface via `registerFunction` / `registerSuspendFunction` (and optionally `DescribableFeatureModule` for rich `RpcSurface` descriptors).
4. **Type Validation**: Automatic `JsonElement` ↔ JS conversion via `JsonBridgeConversion`.
5. **No Direct File Access**: All I/O is routed through controlled modules.