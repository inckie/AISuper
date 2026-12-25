---
categories:
- project-laws
created: '2026-12-25T23:05:51.454167+00:00'
id: law-explicit-dialogs
modified: '2026-12-25T23:40:31.894162+00:00'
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

**Check.** Gate, in part: `AppletApiTest` in `:server` covers the answers through the Kotlin server, and that an answer to another dialog changes nothing. `tinyjs-app/src/backend/test_confirmation.js` covers the answers in TinyJS, but `check.mjs` does not run it. That nothing else closes a dialog is caught only by review.