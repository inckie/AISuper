---
id: AIS-30
kind: task
parent: AIS-27
position: 3
title: Correct the declared types and tool parameters
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - The three declarations match what the functions return, and `modules-ts` passes its type check.
  - `tools/list` shows the valid values of the storage scope and the element types of lists.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Finding 5. In `modules-ts/types/runtime-globals.d.ts`, three functions are declared as `string[]` but return `{id, name}` objects. The MCP server in `harness/McpServer.kt` describes parameters without `enum` and `items`, which `rpc-core` already emits. The storage scope is the parameter that needs the list most.
