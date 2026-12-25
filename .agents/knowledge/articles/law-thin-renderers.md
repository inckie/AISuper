---
categories:
- project-laws
created: '2026-12-25T23:05:51.422553+00:00'
id: law-thin-renderers
modified: '2026-12-25T23:05:51.422577+00:00'
tags:
- laws
- architecture
- ui
title: Renderers Are Thin
type: leaf
---

# Renderers Are Thin

**Rule.** A renderer draws the state it gets from a core and sends back what the user did. In Kotlin, `:shared` does not use Compose.

**Reason.** It follows from principle 2 of the [[project-laws|constitution]]. Logic inside one renderer is missing in all the others, and the Kotlin core also runs without Compose, in the server, the terminal app and the C++ app.

**Scope.** All frontends described in [[ui-layout-system]] and [[architecture-overview]]. How a frontend looks is its own choice.

**Check.** Gate: `SharedHasNoComposeTest` in `:shared` fails on a reference to Compose. Logic inside a renderer is caught only by review.