---
categories:
- project-laws
created: '2026-12-25T23:05:51.406391+00:00'
id: law-core-contracts
modified: '2026-12-25T23:26:49.754817+00:00'
tags:
- laws
- architecture
- contracts
title: Every Core Fulfils the Same Contracts
type: leaf
---

# Every Core Fulfils the Same Contracts

**Rule.** The same applet gets the same values, dialogs, errors and calls to native functions from every core. A difference is a defect, unless it is on the list of known limits.

**Reason.** It follows from principle 2 of the [[project-laws|constitution]]. Applets are written once, usually by an AI that never sees the runtime. Independent cores are welcome, because the contract is what binds them, not shared code.

**Scope.** The Kotlin core in `:shared` and the JavaScript core in [[tinyjs-runtime|TinyJS]]. FluentOS has another JavaScript core that runs in the browser, which has known limits because of its environment.

**Known limits.** Not collected yet. Until then, a difference counts as accepted only after a person has confirmed it.

**Check.** Rule: review. Shared test cases for the cores are planned as AIS-43.