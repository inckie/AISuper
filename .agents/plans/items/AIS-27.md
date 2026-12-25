---
id: AIS-27
kind: feature
parent: AIS-17
position: 3
title: Make what AI tools and applet authors see match the code
status: done
priority: major
tags:
- pr
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
summary_basis: 96c3849f1cee
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-3
  type: FS
comments:
- at: '2026-12-25T23:31:43+00:00'
  author: claude-code
  body: Built in https://github.com/inckie/AISuper/pull/11, which is merged.
---

One pull request for findings 4, 5 and 10. The broken template copy that belongs to finding 5 is planned with the drift checks.

<!-- ai:start -->
[[AIS-29]] closes a leak of data between applets and matters most. [[AIS-28]] fixes the same scope problem for the AI tools in Kotlin. [[AIS-30]] and [[AIS-31]] are small and independent. The outdated template types are repaired in [[AIS-8]].
<!-- ai:end -->
