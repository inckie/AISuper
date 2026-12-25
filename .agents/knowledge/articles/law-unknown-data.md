---
categories:
- project-laws
created: '2026-12-25T23:05:51.438838+00:00'
id: law-unknown-data
modified: '2026-12-25T23:40:13.185216+00:00'
tags:
- laws
- architecture
- layout
title: Unknown Applet Data Never Takes the Screen Down
type: leaf
---

# Unknown Applet Data Never Takes the Screen Down

**Rule.** A widget, field or word that a runtime does not know is left out or replaced by its default, and logged. The rest of the screen stays.

**Reason.** It follows from principle 2 of the [[project-laws|constitution]]. An applet can be newer than the app that opens it, or contain a mistake of the AI that wrote it. One unknown part should not cost the user the whole applet.

**Scope.** Layouts, styles, dynamic widgets and tile reports, in every core and renderer. Tools that write applet files do the opposite: they refuse the mistake, because the author can still fix it.

**Check.** Gate, in part: `LayoutParsingTest` covers layouts and dynamic widgets in the Kotlin core, and `TileReportRegistryTest` covers tile reports. The C++ smoke test draws widgets with odd field values, but `check.mjs` does not run it. Styles and the web renderer are caught only by review.