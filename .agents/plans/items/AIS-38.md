---
id: AIS-38
kind: task
parent: AIS-37
position: 1
title: Record timings on the A53 with one command
status: open
priority: normal
duration: 3
acceptance: |-
  - One command records a run, and another compares two runs and refuses different devices or build types.
  - Several runs without a change show how much the results vary. No gate until that is known.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Measure opening an applet, `applet_reload`, the time from a tap to updated values, and scrolling a long list. Store each run as JSON with the device, build type, its own commit and the result of a small fixed CPU benchmark. Compare only runs with the same device and build type.
