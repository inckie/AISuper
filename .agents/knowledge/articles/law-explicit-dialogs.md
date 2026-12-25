---
categories:
- project-laws
created: '2026-12-25T23:05:51.454167+00:00'
id: law-explicit-dialogs
modified: '2026-12-25T23:05:51.454196+00:00'
tags:
- laws
- architecture
- modal
title: A Dialog Closes Only by an Explicit Choice
type: leaf
---

# A Dialog Closes Only by an Explicit Choice

**Rule.** A confirmation is answered by choosing one of its buttons. A tap outside, the back key, Escape or a timeout does not answer it.

**Reason.** It follows from principle 3 of the [[project-laws|constitution]]. Dialogs guard actions such as disarming an alarm, so an accident must not count as an answer.

**Scope.** Every runtime that can show an applet. [[modal-dialog-system]] describes how. The test harness may answer through `modal_respond`, see [[ai-harness-skill]]. It usually runs isolated and calls no real modules.

**Check.** `tinyjs-app/src/backend/test_confirmation.js` covers the answers in TinyJS, but not the ways to dismiss a dialog, and `check.mjs` does not run it. The Kotlin server does not show dialogs yet, which is planned as AIS-24.