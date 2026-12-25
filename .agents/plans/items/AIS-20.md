---
id: AIS-20
kind: task
parent: AIS-18
position: 2
title: Give external AI agents the layout checks of the in-app AI
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Over MCP, a layout that the in-app AI would refuse is refused with the same message, and the file stays as it was.
  - Files that are not JSON are written as before.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-19
  type: FS
---

`AiAgent.jsonProblem` refuses nested scrolling, which crashes the app, and rows that hide their children. The MCP tools `file_write` and `file_edit` in `harness/McpTools.kt` skip the check, so external agents find out later or never.

Move the check to where both paths use it, instead of copying it. Describe it in [[ai-harness-skill]].
