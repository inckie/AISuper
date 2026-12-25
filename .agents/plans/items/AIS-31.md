---
id: AIS-31
kind: task
parent: AIS-27
position: 4
title: Fix the stored names of applet references
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: A test decodes a reference stored by the current version, and encoding gives the same text
  as before.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 10. `composeApp/.../applet/AndroidAppletSource.kt` stores the full Kotlin class name in pinned shortcuts and home screen widgets. Moving or renaming a class would break all of them. Add `@SerialName` with exactly today's names.
