---
id: AIS-42
kind: feature
parent: AIS-41
position: 1
title: One enum for each style word
status: open
priority: normal
created_at: '2026-12-25T22:11:20+00:00'
created_by: claude-code
---

Renderers accept different words: `semibold` works only in C++, and an unknown `scrollDirection` scrolls sideways in C++ and not at all in Compose. Use one enum each in `:shared` for `textAlign`, `fontWeight`, `alignment`, `iconPosition`, `overflow`, `whiteSpace`, `scheme`, `align` and `scrollDirection`. An unknown word counts as not set, ignoring letter case, and is logged once.
