---
categories:
- applet-developer
created: '2026-06-20T04:50:22.677893+00:00'
id: ai-harness-skill
modified: '2026-12-31T21:50:00.000000+00:00'
tags:
- skills
- mcp
- debugging
- harness
title: AI Harness Skill
type: leaf
---

# AI Harness Skill (AISuper)

This skill enables a "strong" AI model to develop, test, and debug AISuper applets in real-time by controlling a running AISuper instance (JVM desktop or the Android app) via MCP.

## 1. Connection

**Desktop (JVM):** the app starts an MCP server on port 8081 (default) when launched with the `--mcp-server` flag. It listens on all network interfaces (`0.0.0.0`). It prints its URL with the access token at the start. The token is new at each start, unless you choose one with `--mcp-token <token>`; do that when a client has the URL in its settings. Edits via `file_write` go straight to the applet folder on disk.

**Android (debug and release builds):** turn on the **MCP server** switch in **Settings** (opened from the applet list). It is off by default and the setting is remembered. While the switch is on, the server starts whenever a *folder* applet (SAF folder or local directory) is opened, and stops when that applet is closed or the switch is turned off. Zip applets are not supported. Turning the switch on while an applet is already open takes effect the next time a folder applet is opened. The switch card shows the URL with the phone's IP and the access token (e.g. `http://192.168.1.23:8081/sse?token=…`) and a Copy button once the server is running. The token stays the same on this phone.

Connect over Wi-Fi with the shown URL, or over USB with:
```
adb forward tcp:8081 tcp:8081     # use another host port, e.g. 18081, if 8081 is taken on the PC
http://127.0.0.1:8081/sse?token=…  # SSE; or POST http://127.0.0.1:8081/mcp?token=… for plain JSON-RPC
```

**Access token:** every request needs it, as `?token=…` in the URL or as the header `Authorization: Bearer …`. Without it the answer is 401. It keeps out applets, which can send requests to `127.0.0.1` but must not control the harness, and others on the network. So never put the token into an applet, its files or a mock rule: `mcp_url`, which the server gives to the applet, has none. The connection is not encrypted, so use only networks that you trust.

On Android, file edits live in an **in-memory overlay** until you call `fs_commit` (see section 9).

The server code is shared by both platforms: [[src:internals/mcp-server]], [[src:internals/mcp-tools]], [[src:internals/applet-fs]], [[src:internals/overlay-fs]]; the Android host (toggle, screenshot, touch input) is [[src:internals/android-mcp-host]].

## 2. MCP Tools Reference

| Tool | Parameters | Description |
|---|---|---|
| `applet_reload` | None | Reloads the applet (from disk on desktop, from the in-memory overlay on Android). Call this after editing files. |
| `feature_launch` | `featureId` | Navigates to a specific feature. |
| `action_send` | `action`, `args` (array) | Triggers a JS function in the current feature. |
| `modules_list` | None | Describes the functions of the running feature's modules: parameters, and whether they are sensitive or destructive. |
| `module_call` | `method` (`module.function`), `params` (object) | Calls one of them with the applet's own permissions, see [[applet-permissions]]. |
| `mock_add` | `target`, `match` (object), `result`, `error`, `once` | Answers a function that scripts call without running it. Debug builds and desktop only, see section 10. |
| `mock_list` | None | Lists the mock rules, and how many calls each has answered. |
| `mock_remove` | `id` | Removes a mock rule, or all of them without `id`. |
| `values_get` | None | Returns all current feature state variables. |
| `storage_get` | `scope`, `key`, `persistent`, `module` | Reads a value that the running feature's script or a module saved. See section 5. |
| `storage_set` | `scope`, `key`, `value`, `persistent`, `module` | Saves a value where the script or the module finds it. |
| `logs_get` | `limit`, `offset`, `tagFilter` | Fetches the in-memory log buffer from start. |
| `logs_tail` | `count`, `tagFilter` | Returns the last `count` log entries. Useful for quick status checks. |
| `logs_since` | `timestamp`, `limit`, `tagFilter` | Returns logs after `timestamp` (ms) up to `limit`. Ideal for continuous log streaming. |
| `file_list` | `path` | Lists files in the applet directory. |
| `file_read` | `path` | Reads a file from the applet directory (returned as plain text). |
| `file_write` | `path`, `content` | Writes/Overwrites a file in the applet directory (in memory on Android until `fs_commit`). |
| `file_edit` | `path`, `oldText`, `newText` | Replaces one exact, unique text fragment; cheaper than rewriting the file. |
| `file_delete` | `path` | Deletes a file in the applet directory (in memory on Android until `fs_commit`). |
| `fs_status` | None | Android overlay only: uncommitted changes as `{path: added/modified/deleted}`, like `git status`. |
| `fs_commit` | None | Android overlay only: writes all in-memory changes to the applet folder on disk and clears the overlay. |
| `fs_discard` | None | Android overlay only: drops all in-memory changes; call `applet_reload` to run the on-disk version again. |
| `layout_get` | None | Returns the current feature layout tree (as JSON). |
| `ui_state_get` | None | Returns the current UI state (alias for `layout_get`). |
| `screenshot_take` | None | Takes a PNG screenshot of the app window (desktop: JVM window via `java.awt.Robot`; Android: the activity window via PixelCopy, at device pixel size, e.g. 1080x2400). Returns base64. |
| `input_tap` | `x`, `y` | Taps at window-relative pixel coordinates (same coordinate space as `screenshot_take`). |
| `input_drag` | `startX`, `startY`, `endX`, `endY`, `durationMs` | Swipe/drag gesture, e.g. to scroll lists or horizontal rows. |
| `input_scroll` | `amount`, `x`, `y` | Mouse-wheel scroll; positive scrolls down. `x`/`y` default to the window centre. |
| `adb_shell_input` | `args` | Proxy for `adb shell input` (e.g., `tap x y`), run on the host machine (desktop server only in practice). |

`window_focus`, `window_bring_to_foreground` and `window_resize` are desktop-only and report `success: false` on Android.

**Android input notes:** the `input_*` tools inject touch/wheel events into the app's own window (no accessibility service or extra permission), so they only reach the AISuper app, not other apps or system UI. Tools report `success: false` only when no app screen is in the foreground; a tap outside the window is silently ignored (still `success: true`). Take a `screenshot_take` after interacting to confirm the result, and tap using coordinates read from that screenshot.

## 3. Workflow for building a feature

1. **Setup**: Identify the applet directory passed to the app (desktop) or turn on the MCP switch and open the folder applet on the phone (Android).
2. **Develop**: Write/Edit `.json` (layouts) and `.js` (scripts) in the applet folder via `file_write`.
3. **Apply**: Call `applet_reload` via MCP.
4. **Inspect**: Use `logs_tail` or `logs_since` to check for syntax or runtime errors.
   - `logs_tail(count=20)` is great for immediate feedback after reload.
   - `logs_since(lastTimestamp)` allows you to see only new logs since your last check.
5. **Debug**: Use `values_get` to see the current state of UI-bound variables.
6. **Interact**: Use `action_send` to simulate button clicks or trigger logic if the UI is not yet ready, or `input_tap` / `input_drag` / `input_scroll` to drive the real UI, checking with `screenshot_take`.
7. **Android only**: when happy, `fs_status` to review, then `fs_commit` to persist, or `fs_discard` to throw the changes away.

`file_write` and `file_edit` refuse a `.json` file that does not parse, or that the app cannot show, such as a layout with an unknown widget type. The error starts with `<path> was not changed:` and names the place, and the file stays as it was. Fix the JSON and send it again.

## 4. Applet Structure Template

```text
my-applet/
├── applet.json             # Manifest (features, entry point)
└── files/
    ├── main_layout.json    # UI definition
    └── main_script.js      # Business logic
```

## 5. Storage Scopes
- `applet`: Shared across all features.
- `feature`: Local to the current feature.
- `module`: Private to a native module instance.
- `module.global`: Shared across all instances of the same native module.

**Persistence**:
To use durable storage, use the functions prefixed with `persistentStorage` (e.g., `persistentStorageGetObject("feature", "key")`). Do NOT add "Persistent" to the scope name (e.g., `AppletPersistent` is invalid).

**The tools `storage_get` and `storage_set`** use the same scopes and see the same values as the running feature:
- `persistent: true` stands for the `persistentStorage` functions. Without it the tools use memory, like `storageGet`.
- `module` and `module.global` also need the parameter `module` with the name of the module.
- An unknown scope is an error that lists the valid ones, and nothing is written. `tools/list` gives them as `enum`.

## 7. Template and TypeScript Modules

The `template/` directory provides a starting point for applets and TS modules.

### Applet Template (`template/applet/`)
- `applet.json`: Root manifest.
- `files/`: Contains layouts and scripts.

### TypeScript Template (`template/typescript/`)
Used to build JS modules that are loaded via `jsModule` type in `applet.json`.
1. **Develop**: Edit `modules/<module_id>/index.ts`.
2. **Configure**: Ensure `modules/<module_id>/module.config.json` has correct `output` path (should point to `../applet/files/<name>.js`).
3. **Build**:
   ```powershell
   cd template/typescript
   npm install
   npm run build
   ```
4. **Reload**: Call `applet_reload` via MCP to see changes.

## 8. Layout Inspection
Use `layout_get` to see the actual widget tree. This is critical when:
- `Row` and `Column` widgets support `dynamicChildrenId`.
- You need to verify if styles or modifiers were applied correctly.
- You are debugging layout nesting issues.

## 9. Android: in-memory overlay and commit flow

The Android harness wraps the applet folder in an `OverlayFs` (see [[src:internals/overlay-fs]]). It partially simulates a git working tree:

- `file_write` / `file_delete` only change an in-memory map. Nothing touches the phone's storage, and `file_list`/`file_read` show the merged view (overlay first, then disk).
- The applet's resource loader reads through the overlay, so `applet_reload` runs your uncommitted code.
- `fs_status` shows what changed (`added`, `modified`, `deleted`). `fs_commit` flushes everything to the folder and clears the overlay. `fs_discard` clears it without writing.
- The overlay is lost when the applet is closed (which also stops the server) or the app process ends. Turning the switch off stops the server but keeps the open applet and its uncommitted edits in memory until it is closed. Commit before closing the applet.
- Committing to a SAF folder needs a persisted **write** grant. Folders picked before this feature only have read access: re-pick them. Failures surface as an error like "Unable to create ... (is write access granted for this folder?)".
- Base storage: SAF folders use `SafTreeFs`; local directories use `DirFs`. The desktop uses `DirFs` with no overlay, so `fs_*` tools report "No in-memory overlay" there.

**Typical session (Android):**
1. Turn on the MCP server switch, open the applet folder, copy the URL (or `adb forward`).
2. `file_write` edits, `applet_reload`, `logs_tail`, `screenshot_take`.
3. `fs_status`, then `fs_commit` (keep) or `fs_discard` (revert).

## 10. Android: built-in AI agent

The **AI** button in the running applet's status bar (also **⋮ > Edit with AI** and **+ New** on the home screen) opens a chat with an in-app agent ([[src:internals/ai-agent]]). It calls any OpenAI-compatible provider (Google Gemini by default; providers, API keys and models are managed in **Settings**, opened from the applet list or the chat, stored encrypted) and uses the same harness tools in-process, so the MCP switch can stay off. The user-facing behavior (staging, saving, pack/unpack, Settings, side by side) is described in [[ai-applet-editing|Editing Applets with AI on Android]].

- Edits go to the same in-memory overlay as section 9. The user saves them with **Commit** (folder) or **Repack zip**, or drops them with **Discard**; leaving the applet with unsaved changes asks first.
- Zip applets work too, through [[src:internals/zip-fs]]: a commit repacks the archive once and first stores the old one under `applet_backups/` in app storage (last 10 per applet, **⋮ > Restore zip backup**).
- **+ New** writes a starter folder applet. Only for applets created in the current session can the agent commit by itself (only after a clean `applet_reload`), call `action_send` and read `values_get`; for existing applets it never sees live values or storage, because they may hold private data.
- JSON edits that do not parse or load (manifest, layout, stylesheet), that nest scrollables, or that push siblings out of a `Row` with an unweighted `fillMaxWidth`, are rejected with the reason before they reach the overlay.
- To save requests (free tiers allow few per day), the core reference goes into the system prompt and the files named in `applet.json` into the first message; other files are only listed. More articles and the widgets sample are available through `docs_read`; `:androidApp` bundles them as assets.
- **⋮ > Pack to zip / Unpack to folder** converts an applet in the applets directory ([[src:internals/applet-packaging]]).

**Gotchas:**
- The APK must be signed with the same key as the installed app (keystore from `kotlin/local.properties`: `keystore_path`, `keystore_password`, `key_alias`, `key_password`, used for both debug and release), otherwise `adb install` fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.
- Release builds use R8: the MCP tools are discovered by annotation reflection, so `androidApp/proguard-rules.pro` keeps the `@RpcService`/`@RpcMethod`/`@RpcParam` annotations and annotated methods. Keep these rules when adding tools.

## 10. Mock rules: run without a network, and force failures

A mock rule answers a call of a script with a result or an error that you choose. The real function does not run. You can add and remove rules while the applet runs. The `target` is one of:

- A native function: every one in `NativeModules.kt`, such as `httpGet`, `osGetBattery` or `geoGetCurrent`.
- A storage function, such as `storageGet` or `persistentStoragePutObject`. The arguments are `scope`, `key` and `value`.
- `confirm`, also for `showConfirmation` and `confirmation`. The arguments are the options, such as `message` and `title`. The result is `true` or `false`, and no dialog opens.
- `<module>.<function>` of a JS module, such as `security.getPromoCards`.

These cannot be mocked:

- Functions inside one script, and those of the feature script: the runtime does not see such calls. Move the code to a JS module, or mock what it calls.
- `getValue`, `setValue`, `setLayout`, `launchFeature` and the themes: they only change the applet itself. Use `value_set` and `feature_launch`.
- Permission questions.

```json
{ "target": "httpGet", "match": { "url": "https://example.com/list.json" }, "result": "{\"items\":[]}" }
{ "target": "httpGet", "error": "No connection", "once": true }
```

- `match` names the arguments as `modules_list` does. A JS function that is exported without parameter names has all its arguments in `args`: `{ "args": [1, 2] }`. It needs only a part of them: objects match by the fields that the rule names, arrays by their first elements. Text must be equal.
- The newest rule that matches wins. A call that no rule matches is a real call.
- With `error`, the call throws in the script. A real `httpGet` does not throw without a connection: it returns text that starts with `Error:`. Use that text as `result` to test that case.
- The permission question still comes first. Answer it with `modal_respond`.
- Rules stay after `applet_reload`, so add them first when the applet loads data at the start. Open the applet again to start without rules.

- A rule for `osSubscribe` or `audioSubscribe` stops the real events. Send your own with `action_send`: the `action` is the handler that the script named, and `args` has the event.

Release builds have no `mock_*` tools, and applets can never set rules. The other runtimes take rules only while developing:

- TinyJS (`tinyjs dev`): write an array of rules to `tinyjs-app/dev/mocks.json`. They count when you save the file, see [[src:tinyjs/dev-mocks]]. A built app does not contain this.
- FluentOS (the dev server of its web shell): call `appletMocks.inject({ target, match, result })` in the console of the browser.

The Kotlin core has the rules in [[src:internals/mock-registry]]. The JavaScript core takes a registry in `mocks`, from [[src:internals/mock-rules-ts]]. `mock-cases.json` in `packages/rpc-core-ts/tests` is checked against both.
