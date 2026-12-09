---
title: Keep the Android settings adapter outside the pure core
author: SuperPauly
date: 2026-12-09
branch: feat/arch-1-3-preferences
id: l-d9089711
scope: repo
status: active
src: agent
touches:
  - ".adal/skills/trail/SKILL.md"
  - ".github/copilot-instructions.md"
  - ".grok/skills/trail/SKILL.md"
  - AGENTS.md
  - GEMINI.md
  - app/build.gradle.kts
---

## Decided
- Put the Android-backed PreferencesStore in `app/src/main/java/com/example/data/storage/PreferencesStore.kt`, with its SettingsStore interface in `core/contracts`, because the architecture gate treats every `core` package as platform-free.
## Tried and ruled out
- Putting the implementation in `core/storage` fails rule 2 of `ArchitectureBoundaryTest` on Android, AndroidX DataStore and file I/O imports. Preserve the pure-core gate when adding adapters.
