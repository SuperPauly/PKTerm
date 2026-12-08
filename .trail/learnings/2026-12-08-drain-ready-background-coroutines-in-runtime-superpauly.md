---
title: Drain ready background coroutines in runtime tests
author: SuperPauly
date: 2026-12-08
branch: fix/embedded-linux-runtime-resolve
id: l-cf11e1e1
scope: repo
status: active
src: agent
touches:
  - ".adal/skills/trail/SKILL.md"
  - ".gemini/settings.json"
  - ".github/copilot-instructions.md"
  - ".github/workflows/build-apk.yml"
  - ".gitleaks.toml"
  - ".grok/config.toml"
  - ".grok/skills/trail/SKILL.md"
  - ".kiro/settings/mcp.json"
  - ".kiro/steering/trail.md"
  - ".windsurf/rules/trail.md"
---

## Decided
- Keep FeatureRuntime on backgroundScope in FeatureRuntimeTest.kt so the long-lived event loop is cancelled at test teardown. Use runCurrent() after dispatch and effect release to process immediate background work.

## Tried and ruled out
- advanceUntilIdle() ignores remaining background-only work. Four tests failed on clean main even though the runtime implementation was unchanged.

## Watch out
- runCurrent() does not advance virtual time. Tests that introduce delayed effects must advance time explicitly.
