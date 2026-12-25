---
id: AIS-3
kind: task
parent: AIS-1
position: 2
title: Choose the typed boundaries pull requests
status: done
priority: major
assignee: owner
tags:
- decision
duration: 1
actual_start: '2026-12-25'
actual_finish: '2026-12-25'
progress: 100
acceptance: The pull requests are chosen, and the two changes in behaviour are accepted or refused.
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Build all three pull requests, or only some? Cancel the features that are not wanted.

1. Keep the screen when applet data is unknown.
2. Make the web and C++ clients behave like Android, including dialogs on the Kotlin server.
3. Make what AI tools and applet authors see match the code.

Recommended: all three, in this order. Two of them change behaviour for existing data:

- Scripts on the web and C++ clients will receive text from text fields, not numbers or booleans, as on Android.
- Values that AI tools stored without an applet prefix will no longer be found. TinyJS data stored under a misspelled scope moves too.

Source: the typed boundaries review.
