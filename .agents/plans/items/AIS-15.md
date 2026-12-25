---
id: AIS-15
kind: task
parent: AIS-12
position: 3
title: Link the laws from the code they shape
status: done
priority: minor
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: '`get_backlinks` on each law of tier 1 returns at least the module that implements it.'
summary_basis: 2a65de9cd828
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-13
  type: FS
---

Add links to the laws in the annotated comment blocks of the modules they shape. `get_backlinks` on a law then lists where to look when it changes. The review counted wiki annotations in 13 of 149 Kotlin files. Annotate only the few modules that carry a law, not all of them.

<!-- ai:start -->
`Applet.kt`, `LayoutModels.kt` and TinyJS's `applet_session.js` link to the laws they carry. `get_backlinks` returns at least one of them for each law of tier 1.
<!-- ai:end -->
