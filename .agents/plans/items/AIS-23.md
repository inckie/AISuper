---
id: AIS-23
kind: feature
parent: AIS-17
position: 2
title: Make the web and C++ clients behave like Android
status: done
priority: major
tags:
- pr
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
summary_basis: 32b059928568
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-3
  type: FS
comments:
- at: '2026-12-25T23:31:43+00:00'
  author: claude-code
  body: Built in https://github.com/inckie/AISuper/pull/10, which is merged.
---

One pull request for findings 2, 3, 7 and 9. The typed boundaries and knowledge base reviews both found that the Kotlin server shows no dialogs, so it is planned only here.

<!-- ai:start -->
[[AIS-24]] is the largest part and adds the first tests of the server. [[AIS-25]] changes what scripts receive on two clients. [[AIS-26]] repairs two drawing faults on the web.
<!-- ai:end -->
