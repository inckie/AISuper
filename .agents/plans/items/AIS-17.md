---
id: AIS-17
kind: roadmap
position: 3
title: An applet behaves the same everywhere
status: in_progress
priority: normal
horizon: next
actual_start: '2026-12-25'
summary_basis: 6beee8ca57fd
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

The same applet gets different values, dialogs and failures on Android, the web, TinyJS and the C++ app. The frontends may look very different, but a widget should show the same information and send the same values and actions.

Source: the typed boundaries review. The finding numbers below are from that report.

<!-- ai:start -->
Three pull requests remove the known differences: [[AIS-18]] for unknown data, [[AIS-23]] for the web and C++ clients, and [[AIS-27]] for AI tools and applet authors. [[AIS-45]] tries them in the real apps, and [[AIS-32]] then keeps the runtimes equal.
<!-- ai:end -->
