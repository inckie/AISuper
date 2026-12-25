---
id: AIS-6
kind: feature
parent: AIS-5
position: 1
title: Agent file, one check command and drift checks
status: done
priority: major
tags:
- pr
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
summary_basis: c12e8de65a57
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-2
  type: FS
comments:
- at: '2026-12-25T22:58:00+00:00'
  author: claude-code
  body: Merged as `5b8272d` in https://github.com/inckie/AISuper/pull/7. The [first CI run](https://github.com/inckie/AISuper/actions/runs/51860124642)
    passed. That a broken test fails the run follows from the exit code in `check.mjs`; it was not tried
    in CI.
---

One small pull request. AISuper has no root `AGENTS.md` or `CLAUDE.md`, its checks are spread over Gradle and several npm folders, and a broken test and a broken copy script went unnoticed.

Source: the practices review, items 1 to 3. The knowledge base review asks for the same `AGENTS.md`, so it is planned only here.

<!-- ai:start -->
[[AIS-7]] and [[AIS-8]] repair what was broken, so that [[AIS-9]] can run everything and pass. [[AIS-10]] tells agents to use the command, and [[AIS-11]] runs it on pull requests. [[AIS-24]] and [[AIS-43]] extend the command to the server and TinyJS. The C++ app stays outside it.
<!-- ai:end -->
