---
id: AIS-29
kind: task
parent: AIS-27
position: 2
title: Separate the storage of TinyJS applets and modules
status: done
priority: critical
duration: 2
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Two applets cannot read each other's values, with any scope string.
  - Two modules of one applet do not see each other's module storage.
  - Module data saved before the change is still found.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 4, TinyJS part. In `tinyjs-app/src/backend/storage.js`, an unknown scope falls through to `global:`, which all applets share. The review ran this: applet B read a token that applet A had saved. The name of the module is never passed either, so all modules of an applet share one `default` area.

Refuse unknown scopes, and pass the module name. Read the old module key once as a fallback, so that existing module data is not lost.
