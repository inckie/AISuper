---
id: AIS-8
kind: task
parent: AIS-6
position: 2
title: Check copied and generated files for drift
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - `--check` passes after a sync, and fails after a source file or a copy is edited.
  - A missing source gives a non-zero exit code.
  - The template has the current types, including the confirmation modal.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

`modules-ts/scripts/sync-template.mjs` copies `client-react/src/types.ts`, which moved to `packages/applet-web-runtime/src/types.ts`. It prints the failure and still exits with 0, so applet authors get old widget types in `template/applet/types/layout-types.ts`.

Fix the path, make a missing source an error, and add a `--check` mode that writes nothing and fails when a copy is outdated.
