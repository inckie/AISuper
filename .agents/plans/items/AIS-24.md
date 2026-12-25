---
id: AIS-24
kind: task
parent: AIS-23
position: 1
title: Share one session message and show dialogs on the Kotlin server
status: done
priority: normal
duration: 3
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - The first tests of `:server` open a dialog with `confirm()`, answer it with yes and with no, and see the script continue with the right value.
  - A reply with an unknown dialog id is refused and changes nothing.
  - The same recorded message is decoded in Kotlin and in TypeScript.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
comments:
- at: '2026-12-25T22:58:00+00:00'
  author: claude-code
  body: '`check.mjs` does not run tests of `:server` yet, because there were none. Add them to its list
    with the first server test.'
---

Finding 2. The session message is written by hand in `server/.../headless/HeadlessApiModels.kt`, `native-bridge/.../NativeSessionModels.kt` and `packages/applet-web-runtime/src/types.ts`. The server's version has no `modal`, and the server has no `/modal-response`, which `client-react/src/api.ts` calls. So `confirm()` shows nothing and the action waits. [[modal-dialog-system]] promises dialogs on all runtimes.

Use one Kotlin class in `:shared` for the server and the native bridge, with `modal`, and add the endpoint. No code generation for TypeScript: a test that decodes one real message on both sides is enough.

A missing `modal` means no dialog. A reply for an unknown dialog is refused.
