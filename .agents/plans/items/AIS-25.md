---
id: AIS-25
kind: task
parent: AIS-23
position: 2
title: Send what the user typed as text
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - `1.0`, `true` and a 20-digit number typed into a text field reach the script unchanged, on the web and in the C++ app.
  - Switches still send booleans, and sliders numbers.
  - Sample applets that did arithmetic on a text field value still work.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 3. `client-react/src/App.tsx` and `cui-app/src/widget_renderer.cpp` parse typed text as JSON before they send it. `1.0` becomes `1`, `true` becomes a boolean, and a code of 20 digits loses its last digits. Android sends the text as typed.

The widget decides the type: text fields and dropdowns send strings, switches booleans, sliders numbers.

Afterwards, review the advice in [[dynamic-interfaces-skill]] not to pass arguments to JavaScript callbacks, because it works around this problem.
