---
id: AIS-33
kind: task
parent: AIS-32
position: 1
title: Define the cases and run them on Compose Material
status: open
priority: normal
duration: 3
acceptance: |-
  - The five widgets and the combined applet pass on Compose Material, from the check command.
  - Expectations name content, values and actions, never positions, sizes or colours.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Write the cases as JSON that every renderer can read, with a layout, starting values, steps and expectations. Start with text fields, dropdowns, switches, sliders and buttons, plus one applet with a dialog, a text field and a dynamic list. Reuse the `widgets` sample in `.agents/sample-applets` where it fits. Run them against the Compose Material renderer.
