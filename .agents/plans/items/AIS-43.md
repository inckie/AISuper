---
id: AIS-43
kind: task
parent: AIS-32
position: 4
title: Hold every core to the same contracts
status: open
priority: major
tags:
- laws
- verification
duration: 3
acceptance: |-
  - The same case files pass on the Kotlin and the TinyJS core, from the check command.
  - Every difference is fixed, reported as an issue, or on the list of known limits with its reason.
  - A person has confirmed the list.
created_at: '2026-12-25T22:51:19+00:00'
created_by: claude-code
depends_on:
- item: AIS-33
  type: FS
comments:
- at: '2026-12-25T22:58:00+00:00'
  author: claude-code
  body: '`check.mjs` and CI do not cover `tinyjs-app` yet. The cases for the TinyJS core need the `tjs`
    runtime there, or a way to run without it.'
- at: '2026-12-25T23:49:45+00:00'
  author: claude-code
  body: Since https://github.com/inckie/AISuper/pull/11, `check.mjs` runs tests of TinyJS storage in Node,
    without the `tjs` runtime. The cases for the TinyJS core may be able to work the same way.
---

The core can have independent implementations, now in JavaScript and Kotlin, but they must fulfil the contracts: [[law-core-contracts]]. The JavaScript one has known limitations on the web because of the browser.

Run the shared cases against the Kotlin core and the TinyJS core (`tinyjs-app/src/backend`), without a renderer. Add cases for what only a core decides: storage scopes, dialogs, calls to native functions and their errors.

FluentOS has a third core, which runs applets in browser workers (`web/src/runtime/AppletSession.ts`). It is in another repository, so here only make the cases usable from there. Running them there belongs in the plan of FluentOS.

Collect the known limits of the browser in [[law-core-contracts]]. One candidate is in FluentOS, where `HttpModule.kt` exists to get around cross-origin rules and restricted headers. Ask the project's owner for the others.
