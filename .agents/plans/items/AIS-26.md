---
id: AIS-26
kind: task
parent: AIS-23
position: 3
title: Fix missing style parts and slider colours on the web
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - A style sheet without `classes`, and one without any part, draw without an error.
  - A half transparent slider colour looks the same as on Android, and an invalid one uses the default.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Findings 7 and 9, both in `packages/applet-web-runtime/src`.

- `layoutUtils.ts` expects `values`, `defaults` and `classes` in every style sheet. The Kotlin server leaves out empty parts, and React then throws while drawing. Make them optional, with empty defaults.
- `WidgetRenderer.tsx` passes slider colours to CSS as they are. AISuper writes `#AARRGGBB` and CSS reads `#RRGGBBAA`. Use the existing `parseColorOrNull`.
