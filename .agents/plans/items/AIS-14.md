---
id: AIS-14
kind: task
parent: AIS-12
position: 2
title: Turn the first law into a gate
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: The check command fails when a Compose UI import is added to `:shared`, and the message names
  the law.
summary_basis: 8d290fa12ed6
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-13
  type: FS
---

"Renderers are thin" can be a gate at once: `:shared` has no Compose UI imports today, and nothing keeps it that way. Add the smallest test that fails on such an import, and run it from the check command.

<!-- ai:start -->
`SharedHasNoComposeTest` fails when a source of `:shared` refers to Compose, and names the law. Checked with a temporary file: the test failed with it and passed without it. The sources are an input of the test task, so Gradle does not skip it.
<!-- ai:end -->
