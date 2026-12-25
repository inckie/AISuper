---
id: AIS-21
kind: task
parent: AIS-18
position: 3
title: Read tile health and size tolerantly
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Tests cover unknown, lower case and `null` values for both fields.
  - What is written stays the same, and `TileHealth` has no new case.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 6. In `packages/rpc-core`, `ambient/TileReport.kt`, a lower case `"healthy"` or a `null` discards the whole tile. Keep the enums and add a tolerant serializer: ignore letter case, and use the existing defaults `IDLE` and `MEDIUM` for anything unknown.

FluentOS shares `rpc-core` and lists the cases exhaustively, so add no new case.
