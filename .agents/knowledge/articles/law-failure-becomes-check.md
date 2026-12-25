---
categories:
- project-laws
created: '2026-12-25T23:05:51.546072+00:00'
id: law-failure-becomes-check
modified: '2026-12-25T23:05:51.546098+00:00'
tags:
- laws
- verification
title: A Repeated Failure Becomes a Check
type: leaf
---

# A Repeated Failure Becomes a Check

**Rule.** When the same mistake happens again, write down the rule that prevents it. When the rule can be tested, add the test, and run it from `node check.mjs`.

**Reason.** It serves every principle of the [[project-laws|constitution]]. An agent does not remember the last session, so a lesson that is not written down is lost, and a rule without a check is easily missed.

**Scope.** Mistakes in the code and in applets. The layout check of the in-app AI, described in [[ai-applet-editing]], began this way: nested scrolling and rows that hide their children were seen first, and are refused now.

**Check.** Rule: review.