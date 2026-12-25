---
id: AIS-34
kind: task
parent: AIS-32
position: 2
title: Run the cases on React
status: open
priority: normal
duration: 2
acceptance: |-
  - All cases pass, or a declared limit explains why not.
  - Parsing typed text as JSON again makes a case fail.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-33
  type: FS
---

Run the same files against the React renderer in `packages/applet-web-runtime`, which the web client and TinyJS both use.
