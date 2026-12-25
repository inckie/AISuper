---
id: AIS-32
kind: feature
parent: AIS-17
position: 4
title: Shared widget checks for presentation and interaction
status: open
priority: major
tags:
- verification
summary_basis: 69c958372678
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-9
  type: FS
- item: AIS-23
  type: FS
---

The frontends vary greatly, so a one-to-one comparison of screenshots is not very useful. What helps is to validate the presentation and interaction of the widgets.

One shared set of cases, run against each renderer. A case is a small layout with starting values, and says what every renderer must do:

- **Presentation:** the right text, options, and checked or selected state appear. A widget hidden by `visibilityId` is absent. Changing a value updates what is shown.
- **Interaction:** typing, tapping, choosing an option or moving a slider stores the right value with the right type, and calls the right action with the right arguments.
- **Declared limits:** each renderer lists what it does not support. Home screen widgets have no text fields or dropdowns, so that is expected and not a failure.

This is the check for [[law-behavior-checks]] and [[law-core-contracts]]. Sources: the practices review, item 4, and the knowledge base review, step 3.

<!-- ai:start -->
[[AIS-33]] defines the cases once and proves them on the main renderer. [[AIS-34]] and [[AIS-35]] run the same files on the other renderers, and [[AIS-43]] on the cores beneath them. The work follows [[AIS-23]], because the web client would fail the cases before it.
<!-- ai:end -->
