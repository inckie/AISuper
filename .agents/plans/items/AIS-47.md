---
id: AIS-47
kind: task
parent: AIS-45
position: 2
title: Try the changes in the TinyJS desktop app
status: open
priority: normal
duration: 1
acceptance: |-
  - Text such as `1.0` reaches the script as typed, and a dialog can be answered.
  - Module data saved before the change is still found, and two applets do not see each other's values.
  - `test_confirmation.js` and `test_full_suite.js` pass.
created_at: '2026-12-25T23:49:51+00:00'
created_by: claude-code
---

Build and start the TinyJS app from the current `master`, with a storage file saved by a version from before the changes.
