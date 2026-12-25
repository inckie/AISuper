---
id: AIS-16
kind: task
parent: AIS-12
position: 4
title: State versions and implementation details once
status: open
priority: minor
tags:
- wiki
duration: 1
acceptance: |-
  - A version of CUI or TinyJS appears in one place that has to be edited.
  - Human-protected blocks changed only with approval.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-13
  type: FS
---

The last CUI update had to edit four wiki pages and two READMEs besides the build file. Keep each version in the build file and link to it, and move implementation detail next to the code.

Most of [[tinyjs-runtime]] is implementation detail inside a human-protected block. An agent may not edit it, so propose the new text first.
