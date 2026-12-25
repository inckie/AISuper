---
categories:
- project-laws
created: '2026-12-25T23:05:51.515124+00:00'
id: law-behavior-checks
modified: '2026-12-25T23:05:51.515148+00:00'
tags:
- laws
- verification
- ui
title: Compare Frontends by Behaviour, Not Screenshots
type: leaf
---

# Compare Frontends by Behaviour, Not Screenshots

**Rule.** Frontends are compared by presentation and interaction: whether a widget shows the same information, and whether using it stores the same value and calls the same action. Screenshots are not compared one to one.

**Reason.** It follows from principle 2 of the [[project-laws|constitution]]. The frontends look very different on purpose, so a different picture says nothing about a defect.

**Scope.** All renderers. A renderer lists what it does not support, for example text fields in a home screen widget. Screenshots remain useful for looking at one frontend while working on it.

**Check.** Rule: review. Shared widget cases are planned as AIS-32.