---
id: AIS-9
kind: task
parent: AIS-6
position: 3
title: Add one command that runs all checks
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - One command runs everything, names the part that failed and returns a non-zero exit code.
  - It passes on a clean checkout with its submodule.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-7
  type: FS
- item: AIS-8
  type: FS
---

A small script at the root, not a move to one package workspace. It runs the JVM tests of `:shared`, `:composeApp`, `:applet-provider` and `rpc-core`, the JavaScript tests, the type checks of `modules-ts` and `client-react`, and the drift check.

Gradle did not find Java until `JAVA_HOME` pointed at the copy in Android Studio. The script should say so when Java is missing.
