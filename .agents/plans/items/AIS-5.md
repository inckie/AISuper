---
id: AIS-5
kind: roadmap
position: 2
title: Every rule has a check
status: in_progress
priority: normal
horizon: now
actual_start: '2026-12-25'
summary_basis: 7902406709c7
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Agents start each session without memory of the last one. They should find the project's rules at once, and one command should tell them whether their change holds.

<!-- ai:start -->
[[AIS-6]] gives agents an entry point, `AGENTS.md`, and one command that proves a change, `node check.mjs`. [[AIS-12]] builds on both: `AGENTS.md` loads the laws, and the command runs their gates.
<!-- ai:end -->
