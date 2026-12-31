---
id: AIS-39
kind: feature
parent: AIS-36
position: 2
title: Mock rules for native calls
status: done
priority: normal
summary_basis: 5758bcd18415
actual_start: '2026-12-31'
actual_finish: '2026-12-31'
progress: 100
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-44
  type: FS
---

Applets could be tested offline and with forced errors.

Mock rules also serve the exception in principle 3 of the draft laws ([[AIS-4]]): the test harness may answer dialogs, and usually runs isolated without calling real modules, such as purchases.

Source: the practices review, item 6.

<!-- ai:start -->
[[AIS-40]] is the whole feature: rules at the point where scripts call native functions, controlled through the harness. With them, a test can answer a dialog without reaching a real module.
<!-- ai:end -->
