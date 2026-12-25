---
id: AIS-40
kind: task
parent: AIS-39
position: 1
title: Answer native calls from mock rules in debug builds
status: open
priority: normal
duration: 3
acceptance: |-
  - A sample applet runs without a network, and shows its error state when a rule forces a failure.
  - Release builds contain no way to add a rule.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Where applet scripts call native functions, return a chosen result or error when the arguments match a rule. Cover `httpGet` and the native modules. The harness adds, lists and removes rules while the app runs. Limit it to debug builds and the desktop harness, because an applet must never be able to set a rule.
