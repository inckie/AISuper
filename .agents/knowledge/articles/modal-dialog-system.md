---
categories:
- system-overview
- architecture
created: '2026-11-08T02:31:36.017418+00:00'
id: modal-dialog-system
modified: '2026-12-31T08:00:00.000000+00:00'
tags:
- modal
- dialog
- confirmation
- ui
- architecture
- compose
- quickjs
title: Modal Dialog and Confirmation System
type: leaf
---

# Modal Dialog and Confirmation System

## 1. Overview & Architecture

The AISuper Modal Dialog System provides a decoupled, awaitable, and extensible modal presentation architecture for applets and native components.

### Core Architectural Goals:
1. **Decoupled from Widget Renderers**: Modal presentations are **never** hardcoded into layout tree renderers (`Material3LayoutRenderer`, `RikkaLayoutRenderer`). They live in a standalone modal host layer.
2. **Async / Awaitable**: JavaScript applet scripts can `await confirm(...)` seamlessly. The QuickJS coroutine suspends until the user interacts with the dialog.
3. **Non-Cancellable Semantics**: A dialog follows the law [[law-explicit-dialogs]].
4. **Extensible Primitives**: Built on a sealed `ModalRequest` hierarchy, allowing easy addition of future primitives (`Alert`, `Prompt`, `BottomSheet`, `ActionSheet`).

```mermaid
sequenceDiagram
    participant JS as QuickJS Applet Script
    participant Applet as Applet Core (shared)
    participant Host as ModalHostState
    participant UI as ModalContextProvider (Compose)
    participant User as User / MCP

    JS->>Applet: await confirm({ title, message, ... })
    Applet->>Host: showConfirmation(title, message, ...)
    Host->>Host: Create ConfirmationRequest with CompletableDeferred
    Host-->>UI: StateFlow<ModalRequest?> updates
    UI->>UI: Render non-cancellable AlertDialog
    User->>UI: Clicks "Confirm" (or "Cancel")
    UI->>Host: request.onResult(true/false)
    Host->>Host: Completes Deferred & resets activeModal
    Host-->>Applet: Returns Boolean
    Applet-->>JS: Resolves Promise with Boolean
```

---

## 2. Shared Core Models (`com.damn.aisuper.modal`)

Defined in `shared/src/commonMain/kotlin/com/damn/aisuper/modal/ModalModels.kt`:

- `ModalRequest`: Sealed interface defining any modal request presented over the UI.
- `ConfirmationRequest`: Confirmation modal primitive containing:
  - `title`: Header text (default `"Confirmation"`)
  - `message`: Description text
  - `confirmText`: Label for positive action (default `"Confirm"` / `"OK"`)
  - `cancelText`: Label for negative action (default `"Cancel"`)
  - `isDestructive`: Boolean flag to highlight destructive actions with error/warning styling
  - `onResult: (Boolean) -> Unit`: Callback returning user decision
- `ModalHostState`: Interface with:
  - `val activeModal: StateFlow<ModalRequest?>`
  - `suspend fun showConfirmation(...): Boolean`
  - `fun respondToActive(confirmed: Boolean, byUser: Boolean = true): Boolean`
  - `suspend fun ask(...): ModalAnswer?`: also tells a closed dialog from a refusal
  - `fun dismissAll()`
- Dialogs wait for each other. A new one does not close the open one, so an applet cannot answer a question of [[applet-permissions]] that way.
- `DefaultModalHostState`: Multiplatform thread-safe implementation backed by Kotlin Coroutines (`CompletableDeferred`).

---

## 3. Compose Modal Context Provider (`composeApp`)

Defined in `composeApp/src/commonMain/kotlin/com/damn/aisuper/modal/ModalContextProvider.kt`:

- `LocalModalHost`: CompositionLocal exposing `ModalHostState` down the composable hierarchy.
- `ModalContextProvider`: Composable host that wraps the application content and displays active modals on top:
  - Completely decoupled from [[ui-layout-system|UI layout system]] and widget renderers.
  - Uses `DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)` to enforce **non-cancellable** operation.
  - Automatically styles positive buttons based on `isDestructive`.
  - Can be extended with additional `when (modal)` branches for future modal primitives without altering layout rendering logic.

---

## 4. JavaScript Applet API

Global functions available in every feature script:

```typescript
interface ConfirmationOptions {
    title?: string;
    message: string;
    confirmText?: string;
    cancelText?: string;
    isDestructive?: boolean;
}

declare function confirm(options: ConfirmationOptions | string, title?: string): Promise<boolean>;
declare function showConfirmation(options: ConfirmationOptions | string, title?: string): Promise<boolean>;
declare function confirmation(options: ConfirmationOptions | string, title?: string): Promise<boolean>;
```

### Usage Example: Guard Toggle Confirmation

```javascript
async function onToggleProtection(objectId, targetState) {
    var title = targetState ? "Arm Protection" : "Disarm Protection";
    var actionVerb = targetState ? "arm the facility" : "disarm the facility";
    var message = "Are you sure you want to " + actionVerb + "?";

    // Non-cancellable awaitable confirmation
    var confirmed = await confirm({
        title: title,
        message: message,
        confirmText: targetState ? "Arm" : "Disarm",
        cancelText: "Cancel",
        isDestructive: !targetState // Highlight disarming in red/destructive
    });

    if (!confirmed) {
        return; // User canceled; do not perform action
    }

    // Proceed with secure operation
    await security_toggleProtection(String(objectId), String(targetState));
}
```

---

## 5. Dialogs in Clients Outside the Process

The Kotlin server and the C++ bridge put the open dialog in the `modal` field of `HeadlessSessionSnapshot`. No `modal` means that no dialog is open.

- The client answers with the dialog's `id`: `POST /sessions/{id}/modal-response` with `{ "id": "modal_confirm_123456", "confirmed": true }`, or `aisuper_session_respond_modal` in C++.
- An answer with another `id` changes nothing. The server refuses it with status 409, so a late click cannot answer the next dialog.
- `POST /sessions` and `/action` answer as soon as a dialog opens, while the script still waits. The state after the answer arrives through `/events`.

---

## 6. AI Harness / MCP Automation Tools

For headless testing and AI agent automation, the MCP server provides dedicated tools (see [[ai-harness-skill|AI Harness Skill]]):

- `modal_get`: Returns `{ "active": true, "type": "confirmation", "id": "...", "title": "...", "message": "...", "isDestructive": true }` or `{ "active": false }`.
- `modal_respond`: Programmatically answers the active confirmation modal with `{ "confirm": true }` or `{ "confirm": false }`.

---

## 7. Reference Sample

A full runnable sample demonstrating standard, destructive, and quick string confirmation dialogs is available in `.agents/sample-applets/widgets/` under the feature `confirmation` (`files/confirmation_layout.json` and `files/confirmation_script.js`).