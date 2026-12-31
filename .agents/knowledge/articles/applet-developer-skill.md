---
categories:
- applet-developer
created: '2026-06-20T04:50:28.009872+00:00'
id: applet-developer-skill
modified: '2026-12-31T21:15:00.000000+00:00'
tags:
- skills
- development
- applets
- guidelines
title: Applet Developer Skill
type: leaf
---

# Applet Developer Skill (AISuper)

Welcome to the AISuper Applet Developer guidelines! This document serves as the primary entry point for AIs writing applets, features, and modules without needing to touch or understand the underlying Kotlin native code.

> [!IMPORTANT]
> **Mandatory Rule: Follow Ponytail**
> All code, layouts, and scripts written for AISuper must adhere to [[ponytail-skill|Ponytail AI Development Skill]]. Always stop at the first rung of the ladder: question if code needs to exist (YAGNI), reuse existing engine widgets, rely on vanilla JS without npm dependencies, and ship the shortest working diff with a runnable check.

## 1. Overall Idea and Purpose

The **AISuper App** is a flexible runtime engine (similar to a game engine) that dynamically loads and executes specialized, sandboxed "applets". 

Instead of building large monolithic applications for every need (like a standalone Audio Player, Weather App, or Spending Analyzer), developers (or AI) can rapidly prototype and deploy these as lightweight applets. The engine provides the UI widgets, layout rendering, navigation, and core native modules (like HTTP, GPS, Audio). The applet simply provides a set of JSON layouts and JS/TS scripts to tie these building blocks together securely.

## 2. Bootstrapping New Applets

When kick-starting a new applet, you will encounter two primary development scenarios.

### Case 1: Full File System Access
If you are developing locally with full workspace access:
1. Copy the template from `template/applet` or examine existing samples in `.agents/sample-applets`.
2. Launch the AISuper JVM target via the [[src:internals/main-entry]] and pass your new applet directory as a command line argument, along with the `--mcp-server` flag:
   ```powershell
   .\com.damn.aisuper.exe "C:\path\to\new-applet" --mcp-server 8081 --mcp-token <token>
   ```
3. The platform will boot, mount your folder as the applet root, and spin up the [[src:internals/mcp-server]]. Connect to `http://127.0.0.1:8081/sse?token=<token>`. Without `--mcp-token` the app makes a token and prints the URL.

### Case 2: MCP-Only Interface (Remote/Agentic AI)
If you are an AI agent running in a remote or restricted environment where the user has *already* copied the template and started the MCP server for you:
1. **Do not** attempt to use native OS file tools to edit files directly.
2. The AISuper MCP server exposes safe, isolated file manipulation tools (`file_list`, `file_read`, `file_write`, `file_delete`) scoped strictly to the applet root folder (see [[src:internals/mcp-tools]]).
3. You can use these tools to build the applet and issue the `applet_reload` command to see your changes instantly.

### Paths

Every path in `applet.json`, `setLayout` and the other functions is relative to the applet folder, and a leading `/` stands for that folder too. An applet cannot load files outside it: a path such as `../shared/main.js` or `C:/main.js` fails. Copy shared files into each applet.

## 3. Key References & Type Definitions

As an applet developer, you should rely entirely on these defined interfaces rather than inventing properties:

- **Coding Discipline**: See [[ponytail-skill|Ponytail AI Development Skill]] for the mandatory minimalist ladder (YAGNI, minimal diffs, native engine widgets first).
- **UI & Layouts**: See [[dynamic-interfaces-skill|Dynamic Interfaces Skill]] for how to construct valid JSON widget trees.
- **Modal Dialogs & Confirmations**: See [[modal-dialog-system|Modal Dialog and Confirmation System]] for awaitable, non-cancellable user confirmations via `await confirm(...)` or `await showConfirmation(...)`.
- **Widget Types**: Use `template/applet/types/layout-types.ts` as the absolute source of truth for allowed widget properties. **Do not invent non-existing properties.**
- **Runtime Native APIs**: See `template/typescript/types/runtime-globals.d.ts` for globally injected functions available in your applet's JS environment (e.g., `setValue`, `getValue`, `httpGet`, `persistentStorageGet`, `getPresentationMode`, `setWidgetLayout`, `setTileReport`).
- **Permissions**: See [[applet-permissions|Applet Permissions]] for what the user is asked about, and how a module marks its functions.
- **JS Module Creation**: See [[js-modules-creation-skill|JS Modules Creation Skill]] for critical guidelines on engine quirks (e.g., avoiding `switch` statements) and writing safe TS/JS modules.
- **Interactive Execution**: See [[ai-harness-skill|AI Harness Skill]] for using the MCP to interactively test, debug, and reload applets.

### Always `await`

Put `await` before every call that `runtime-globals.d.ts` declares with a `Promise`, and before every module function (`<moduleId>_<function>`). The function around it is then `async`:

```javascript
async function refresh() {
    var saved = await storageGet("feature", "city");
    setValue("weather", await weather_get_current_weather(saved));
}
```

Some runtimes answer such a call with the value itself, others with a Promise. With `await`, both give the value. Without it, an applet that works in one runtime shows `[object Promise]` or fails in another.

### Each Feature Starts Fresh

When the feature changes, its modules end and the next feature starts with empty values. Pass data on with `storagePut("applet", key, value)`, or `persistentStoragePut` if it must survive a restart. A module that must go on, such as an audio player, belongs in `modules` at the top of `applet.json`, see [[js-modules-creation-skill|JS Modules Creation Skill]].

### One Call at a Time

The next action waits until the current one is done, also while that one waits for a dialog or a request. Do not write an action or an `initialize` that never ends: call the next step with `setTimeout`.

## 4. Working with TypeScript Modules (`jsModule`)

While simple scripts can be written in vanilla JavaScript (e.g. `files/main_script.js`), more complex business logic should be broken out into typed TypeScript modules. 

### The Template Directory
When creating a new TS module, use `template/typescript/modules/hello` as your reference structure.
It typically contains:
- `module.config.json` - defines the module configuration.
- `index.ts` - Contains your typed logic. You MUST export the module functions to the engine using `registerExports("moduleName", ["functionName1"])`.

### Polyfills for Testing
The `template/typescript` project includes polyfills that mock the native runtime APIs. This allows you to write standard Jest/Mocha unit tests for complex logic without needing to boot up the entire AISuper native engine. In accordance with [[ponytail-skill]], keep tests minimal: one runnable check for non-trivial logic.

## 5. Building Interactive Widgets & Ambient Live Tiles

Applets can adapt cleanly when pinned as an Android Glance widget (`FeaturePresentationMode.WIDGET`) or surfaced on a host Live Tile:

1. **Declare Widget Support & Specialized Layout in `applet.json`:**
   Set `"supportsWidget": true` on the feature and optionally point `"widgetLayout"` (or `"layouts": { "widget": "..." }`) to a compact widget layout JSON tailored for home screen dimensions. The full app layout does not fit a widget, so always provide one.
2. **Adapt Behavior via `getPresentationMode()` & Hooks:**
   In `feature.js`, check `getPresentationMode()` (`"app"` vs `"widget"`). You can update the widget layout dynamically with `await setWidgetLayout(layoutJsonOrObject)` or define global `getWidgetLayout()` returning the compact layout.
3. **Emit Ambient `TileReport`s:**
   Call `await setTileReport(report)` (or export global `getTileReport()`) with `{ title, health, sizeHint, front: { headline, subheadline, metrics, actions }, back }` to populate FluentOS Live Tiles and Android Glance interactive cards (including clickable actions wired to your feature actions). If no dedicated `widgetLayout` is active on Android, `AISuperWidget` automatically renders the published `TileReport` card.

## 6. Reference Applets

Whenever you are unsure of how a feature is wired up, refer to the fully working Widgets Demo Applet.

The Widgets applet contains exhaustive examples of data binding (`progressId`, `dynamicChildrenId`), onChange actions, nested layouts, and multi-layout switching.