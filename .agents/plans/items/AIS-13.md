---
id: AIS-13
kind: task
parent: AIS-12
position: 1
title: Write the laws into the wiki and load them from AGENTS.md
status: done
priority: normal
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: |-
  - Every principle links to the law that verifies it, or says that it has no check yet, and the law links back.
  - Every law has its rule, reason, scope and check, and the strength of the check.
  - No rule is stated in two articles.
  - `kb_health` reports no broken links and no orphans.
summary_basis: 4547ce216ead
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Add a category `project-laws` to `.agents/knowledge`, through the WikiKnowledge tools:

- The constitution goes into the human-protected block of the category page, with the approved wording.
- Each law of tiers 1 to 3 gets its own short article, because code can only link to an article. Move the rule there, and link to it from the article that states it today: [[architecture-overview]], [[modal-dialog-system]], [[tinyjs-runtime]] or [[system-overview]].
- `AGENTS.md` names the category as the first thing to read, and says to stop and report when a task needs a law broken.

Protection of the block is a convention, so changes to the laws still need a review.

<!-- ai:start -->
The category [[project-laws]] holds the constitution in a human-protected block, and seven laws have their own articles. `AGENTS.md` names it first. `kb_health` reports no broken links and no orphans.
<!-- ai:end -->
