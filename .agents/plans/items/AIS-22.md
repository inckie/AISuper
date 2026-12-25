---
id: AIS-22
kind: task
parent: AIS-18
position: 4
title: Survive wrong field types in the C++ app
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: 'The smoke test draws a dynamic widget with `"text": null` and one with `"text": 42`, and
  the app keeps running.'
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 8. `cui-app/src/widget_renderer.cpp` reads fields with `value("text", "")`, and the JSON library throws when the value is `null` or a number. The review found nothing around the drawing code that catches it, so one dynamic widget should end the app. This was concluded from the code and the library, not seen in the running app: reproduce it first.

One helper returns the default when the type is wrong.
