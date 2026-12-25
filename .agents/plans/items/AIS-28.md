---
id: AIS-28
kind: task
parent: AIS-27
position: 1
title: Give AI tools the applet's own storage
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - An unknown scope returns the error and writes nothing.
  - A value saved by a script is readable through `storage_get`, and the other way round.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 4, Kotlin part. In `harness/McpTools.kt`, a misspelled scope silently becomes applet storage. Even a correct scope misses the data: scripts store under `{appletId}/key`, while `storage_get` and `storage_set` use the bare key.

Use the existing `StorageScope.fromKey` and the applet's scoped storage. An unknown scope is an error that lists the valid ones. See [[state-management-and-persistence]].
