---
id: AIS-11
kind: task
parent: AIS-6
position: 5
title: Run the check command in CI
status: done
priority: minor
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: A pull request shows the result, and a deliberately broken test makes it fail.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-9
  type: FS
---

A GitHub workflow that calls the same command on pull requests. It can be a second pull request. The repository has no workflow yet.
