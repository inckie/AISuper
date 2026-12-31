---
categories:
- architecture
- applet-developer
created: '2026-12-31T08:00:00.000000+00:00'
id: applet-permissions
modified: '2026-12-31T08:00:00.000000+00:00'
tags:
- permissions
- security
- modules
- rpc
title: Applet Permissions
type: category
---

# Applet Permissions

An applet asks the user before it uses a protected function, as an Android app does. The user can change every choice later on the permission screen.

## 1. How a function is protected

A module describes its functions with `MethodDescriptor`, the same type that RPC surfaces use. So one description serves the question to the user, the permission screen, `rpc.discover` and MCP. Two fields decide:

| Field | Meaning |
|---|---|
| `sensitivity` | `normal` runs without a question. `sensitive` is asked for once. `destructive` is asked for every time. An unknown value counts as `sensitive`. |
| `permission` | Functions with the same permission are allowed together, across modules. Without it, a protected function belongs to `<module>.<sensitivity>`. |

- A `normal` function with a `permission`, such as `network`, runs until the user turns it off.
- The strictest function decides for all that share a permission.
- Functions that need no protection need no mark. Unprotected on purpose: writing the clipboard, reading battery, theme and network state, audio.

**JS modules** describe their functions in `registerExports`:

```javascript
registerExports("notes", [
  "list",
  { name: "clear", description: "Deletes all notes", sensitivity: "destructive" }
]);
```

A permission of a JS module gets the name of the module in front, so an applet cannot name its own permission `location`. A refused call answers `{ success: false, error }`.

**Native modules** are described in one catalogue, `NativeModules.kt`. `nativeModules.ts` and the TinyJS files are copies of it, and tests compare them.

## 2. What the user's answers do

| Answer | Effect |
|---|---|
| Allow | Remembered, except for a destructive function |
| Don't allow, first time | Refused until the applet restarts |
| Don't allow, second time | Refused until the user changes it on the screen |
| The dialog closed without an answer | Refused, and nothing is remembered |

- On the screen, each permission is `Allow`, `Ask` or `Don't allow`. A change counts at once, also for a running applet.
- Choices belong to the applet's `id`. Another applet with the same `id` inherits them.
- In the Android and desktop app the screen is in Settings. In the applet list on Android, the menu of an applet opens its own page.
- An applet appears on the screen once it has run.
- Android widgets cannot ask. What is not allowed yet is refused there, so the user allows it once in the app.
- Clients without a permission screen (the C++ client and the terminal client) never make a refusal final.
- An answer through `modal_respond` counts until the applet restarts. Only the user can give a lasting one, see [[law-explicit-dialogs]].

## 3. Where it lives

| Part | Kotlin | JavaScript |
|---|---|---|
| Rules | `permissions/AppletPermissions.kt` | `packages/rpc-core-ts/src/permissions.ts`, used by FluentOS and copied to TinyJS |
| Saved choices | `SavedPermissions` | `permission_file.js` in TinyJS, localStorage in FluentOS |
| Screen | `PermissionsScreen.kt` | `PermissionsPanel` in `packages/applet-web-runtime` |

`packages/rpc-core-ts/tests/permission-cases.json` holds the rules as cases. Both implementations are checked against it, see [[law-core-contracts]].

The headless server has `GET /permissions`, and `POST /permissions` with `{ appletId, permission, grant }`. It has no authentication, so whoever reaches it can change choices, just as they can answer dialogs. That includes applets and websites on the same computer. The fix is planned in `.agents/plans/items/AIS-48.md`.

## 4. Limits

- `network` stops the functions of the HTTP modules. Pictures and audio still load from their addresses.
- The functions of a JS module are the applet's own code. Its marks inform the user; they do not protect against the applet's author. The native modules do.

The feature "Permissions Demo" in `.agents/sample-applets/demo` shows all kinds of questions.
