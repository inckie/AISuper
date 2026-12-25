---
id: AIS-19
kind: task
parent: AIS-18
position: 1
title: Tolerate unknown widgets and wrong field types
status: done
priority: normal
duration: 3
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Tests cover an unknown widget at the top level and nested, a wrong field type, and dynamic children as a string and as an array. The rest of the layout remains in each case.
  - `AiAgentTest` still refuses `"type": "Nope"`.
  - The JSON text of existing layouts does not change.
  - Timings from the A53, before and after, are in the pull request.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 1. `parseLayout` in `layout/LayoutParsing.kt` decodes strictly, so one unknown widget, `"text": 42` or `"maxLines": 2.5` stops the feature from loading. Dynamic children (`layout/WidgetUtils.kt`) fail in two ways: sent as a JSON string they all disappear, sent as an array only the bad one does.

Add an `UnknownWidget` case to the sealed `Widget` that keeps the original JSON. Draw nothing for it, log its type and path, and keep the rest.

`AiAgent.jsonProblem` uses the same decoding to refuse bad files, so it needs a strict way that stays strict.

Dynamic children are decoded again on every recomposition, which is the most likely place for a slowdown. Measure on the A53 before and after: decoding on `setLayout`, and a screen with dynamic children.
