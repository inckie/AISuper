---
id: AIS-18
kind: feature
parent: AIS-17
position: 1
title: Keep the screen when applet data is unknown
status: done
priority: major
tags:
- pr
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
summary_basis: 1f330668c76d
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-3
  type: FS
comments:
- at: '2026-12-25T23:31:43+00:00'
  author: claude-code
  body: Built in https://github.com/inckie/AISuper/pull/9, which is merged.
---

One pull request for findings 1, 6 and 8. Today one unknown widget or one wrong field type can fail a whole layout, and one unexpected word discards a whole tile.

It also contains the layout check for external agents, which the knowledge base review asks for too. The two belong together: once unknown widgets are tolerated, a mistake no longer fails visibly, so whoever writes the file has to be told.

<!-- ai:start -->
[[AIS-19]] is the main part and changes the shared decoding. [[AIS-20]] must land with it, so that authors still hear about mistakes. [[AIS-21]] and [[AIS-22]] apply the same idea to tiles and to the C++ app.
<!-- ai:end -->
