---
id: AIS-35
kind: task
parent: AIS-32
position: 3
title: Extend the cases to the other renderers
status: open
priority: normal
duration: 4
acceptance: Each renderer runs the cases, with its limits declared and listed in [[widgets-reference]].
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-33
  type: FS
---

In this order: the Rikka theme, home screen widgets, the terminal and CUI. For CUI, extend `cui-app/tests/smoke_test.cpp`, which already opens the `widgets` sample and triggers an action. Each renderer declares its limits in one place. One session for each renderer is reasonable.
