---
categories:
- system-overview
created: '2026-12-25T23:05:51.391928+00:00'
id: project-laws
modified: '2026-12-25T23:40:32.251381+00:00'
tags:
- laws
- constitution
- governance
title: Project Laws
type: category
---

# Project Laws

Read this page before changing AISuper. When a task can only be done by breaking a law, stop and report it. Do not work around the law, and do not edit it.

## Constitution

<!-- human:start -->
1. **Applets are untrusted.** They reach only registered functions, their own storage and the files in their own folder.
2. **An applet behaves the same on every runtime.** The core may have independent implementations, and each of them fulfils the same contracts. Frontends may look different. Known limits, such as those of the browser, are listed.
3. **The user decides.** Only the user answers a confirmation. The one exception is the test harness, which usually runs isolated and calls no real modules, such as purchases.
4. **Daily use of an applet needs no AI call,** unless AI is the purpose of the applet.
5. **Applets that people already have keep working.** While AISuper is in research and development, a change may break the format if all existing applets are updated with it.
<!-- human:end -->

Only a person changes the constitution. The laws below make it more specific and cannot contradict it: in a conflict, the principle wins. Changing them needs approval by a person too.

## How each principle is checked

A **gate** is a test that stops the change. A **rule** holds only if somebody notices.

| Principle | Check |
| :--- | :--- |
| 1 | Gate, in part: `ScopedStateStorageTest` for storage scopes in Kotlin, `AppletPackagingTest` for paths in zip files, `storage.test.mjs` for storage scopes in TinyJS |
| 2 | [[law-core-contracts]], [[law-thin-renderers]], [[law-unknown-data]] and [[law-behavior-checks]] |
| 3 | [[law-explicit-dialogs]] |
| 4 | Rule: review |
| 5 | Gate, in part: `AiAgentTest` loads the layouts of the sample applets |

## Laws

<!-- ai:start -->
### Architecture

- [[law-core-contracts|Every Core Fulfils the Same Contracts]]: the Kotlin and JavaScript cores may differ inside, not in what an applet observes.
- [[law-thin-renderers|Renderers Are Thin]]: logic lives in a core, and `:shared` contains no Compose.
- [[law-unknown-data|Unknown Applet Data Never Takes the Screen Down]]: what a renderer does not know, it leaves out and logs.
- [[law-explicit-dialogs|A Dialog Closes Only by an Explicit Choice]]: no tap outside, back key or timeout answers for the user.

### Implementation

- [[law-lean-delivery|Full Behaviour, Lean Code]]: cut corners in how it is built, never in what people observe.

### Verification

- [[law-behavior-checks|Compare Frontends by Behaviour, Not Screenshots]]: same information, same values, same actions.
- [[law-failure-becomes-check|A Repeated Failure Becomes a Check]]: first a written rule, then a test.
<!-- ai:end -->

The approach comes from the article "Project Constitution and Laws" in the WikiKnowledge knowledge base.