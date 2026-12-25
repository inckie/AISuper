---
id: AIS-12
kind: feature
parent: AIS-5
position: 2
title: Project laws
status: in_progress
priority: major
tags:
- laws
- pr
actual_start: '2026-12-25'
summary_basis: b5a253ada43d
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
depends_on:
- item: AIS-4
  type: FS
- item: AIS-10
  type: FS
comments:
- at: '2026-12-25T23:31:43+00:00'
  author: claude-code
  body: '[[AIS-13]] to [[AIS-15]] were built in https://github.com/inckie/AISuper/pull/8.'
- at: '2026-12-25T23:41:08+00:00'
  author: claude-code
  body: https://github.com/inckie/AISuper/pull/8 is merged. Only [[AIS-16]] remains.
---

One short set of laws that every agent reads first, each tied to the check that catches a violation. AISuper's rules are good, but they are spread over the security, dialog, TinyJS and overview articles, and most have no check.

The approach is a constitution with laws below it:

- **Four tiers:** principles, structure that follows from them, how code is written, and how all of it is proven. The higher tier wins.
- **A law has four parts:** the rule, the reason with the higher law it comes from, the scope with its exceptions, and the check.
- **A check has a strength:** a rule relies on somebody noticing, evidence leaves a record to judge, and a gate stops the change. Start with evidence, and make it a gate once the limit is clear and stable.
- **A conflict stops the work.** The agent reports it, and does not work around the law or edit it.

Source: the knowledge base review.

<!-- ai:start -->
[[AIS-13]] writes the approved laws into [[project-laws]] and makes agents load them. [[AIS-14]] shows with one law how a rule becomes a gate, and [[AIS-15]] links the laws from the code. [[AIS-16]] removes repeated facts from the wiki and can follow separately. The check that every core and renderer fulfils the same contracts is [[AIS-32]].
<!-- ai:end -->
