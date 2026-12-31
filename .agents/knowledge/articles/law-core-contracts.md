---
categories:
- project-laws
created: '2026-12-25T23:05:51.406391+00:00'
id: law-core-contracts
modified: '2026-12-31T19:00:00.000000+00:00'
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

**Scope.** The Kotlin core in `:shared` and the JavaScript core in `packages/rpc-core-ts/src/appletCore.ts`. [[tinyjs-runtime|TinyJS]] and FluentOS both extend the JavaScript core. FluentOS runs it in the browser, which has known limits because of its environment.

**Contract for applets.** Five rules make the cores interchangeable:

- Applets use `await` for every call that is declared with a `Promise`, and for every module function. A core may answer with the value itself or with a Promise.
- The modules of a feature end with it. Modules of the applet itself live as long as the applet.
- Each feature starts with empty values. A feature that does not exist changes nothing.
- A feature script gets one call at a time. An action, or a function that a change calls, waits until the one before it is done, also when that one waits for a dialog.
- When a module function fails, the script that called it gets the error, with the same message.

**Known limits.** A person has accepted these. Any other difference is a defect.

| Runtime | Limit |
| :--- | :--- |
| TinyJS | The native modules are `http` and `os`. Geolocation, audio, calendar and the others are missing. |
| FluentOS | The native modules are `http`, `geolocation` and `os`. Audio, calendar, MCP and Samsung Health are missing, and so are `getPresentationMode` and `setWidgetLayout`. |
| FluentOS | The module `os` tells what the browser that shows the applet knows. Many browsers do not tell the battery or the type of the network. |
| FluentOS | `setLayout` finds only layouts that the manifest names, because the applet is loaded before it starts. |
| FluentOS | `launchFeature("menu")` opens the entry feature when the applet has no feature `menu`. |
| FluentOS in a browser without the phone | Requests follow the rules of the browser, such as CORS. |
| All | The frameworks differ: `Rikka` and `Material3` in Kotlin and TinyJS, only `FluentOS` in FluentOS. |

**Check.** Gate, in part: `core-cases.json` in `packages/rpc-core-ts/tests` holds applets that every core runs, in `CoreCasesTest.kt`, `core-cases.test.mjs` and `coreCases.test.ts` of FluentOS. Add a case when a difference is found. The rest is review.