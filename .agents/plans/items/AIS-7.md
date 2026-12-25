---
id: AIS-7
kind: task
parent: AIS-6
position: 1
title: Repair or remove the broken JavaScript tests
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Every remaining test fails when the code it names is broken.
  - `modules-ts/tests/README.md` and `modules-ts/README.md` name paths that exist.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

- `modules-ts/tests/coordinate-order.test.mjs` imports `vitest`, which is not installed, and a Metromover module that was removed in `02fe00d`.
- The other four test files in `modules-ts/tests` import no AISuper code. They test data written inside the test.
- In `:composeApp`, `MetromoverParsingTest.kt` tests its own helpers, and `ComposeAppCommonTest.kt` checks `1 + 2`.

Delete them, or replace them with tests that load real modules. A replacement is worth it only for modules that still exist.
