# Agent prompt: Kotlin, Android, Compose quality hooks

This prompt installs tooling in the Android repository where the agent runs. It
does not assume that repository has the same structure or versions as STORM.

## Why this tool combination

| Layer | Recommended role | Primary reference |
| --- | --- | --- |
| Spotless with ktlint, or the existing ktlint integration | One consistent Kotlin/Kotlin DSL formatter | [Spotless](https://github.com/diffplug/spotless) |
| Detekt with type resolution | Kotlin defects, null safety, exception handling, complexity, coroutine misuse | [Gradle integration](https://detekt.dev/docs/gettingstarted/gradle/), [coroutine rules](https://detekt.dev/docs/rules/coroutines/), [null-safety rules](https://detekt.dev/docs/1.23.8/rules/potential-bugs/) |
| Compose Rules | Additional checks for composable APIs, modifiers, state and effects | [Compose Rules](https://mrmans0n.github.io/compose-rules/latest/), [Detekt integration](https://mrmans0n.github.io/compose-rules/latest/detekt/) |
| Android Lint | Android-specific correctness, resources, security, API usage and accessibility | [Android Lint](https://developer.android.com/studio/write/lint) |
| Kotlin compilation and tests | Verify real APIs, types, generated code, behavior and lifecycle handling | [Android coroutine guidance](https://developer.android.com/kotlin/coroutines/coroutines-best-practices) |
| Architecture tests | Enforce the repository's actual dependency boundaries | [Konsist](https://docs.konsist.lemonappdev.com/), [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations) |
| Gitleaks | Detect accidentally committed credentials with redacted output | [Gitleaks](https://github.com/gitleaks/gitleaks) |

The recommended division between commit, push and CI below is an implementation
recommendation, rather than a prescribed Android standard. Gradle task names and
rule availability must be discovered in the target repository.

Three details matter when adopting these tools:

- Some Detekt rules require type resolution; a successful syntax-only task does
  not demonstrate that those rules ran. Detekt's documentation also has separate
  version families, so copy configuration for the selected compatible release.
- Compose effects and lifecycle-sensitive state need specific rules and tests;
  compilation alone cannot establish correctness. See [Compose side effects](https://developer.android.com/develop/ui/compose/side-effects)
  and [state guidance](https://developer.android.com/develop/ui/compose/state).
- Performance changes need measurement. Do not indiscriminately annotate types
  or replace every collection. See [Android's stability guidance](https://developer.android.com/develop/ui/compose/performance/stability/fix).

## Copy this prompt into your Android coding agent

```text
Implement and activate a maintainable code-quality and Git-hook system for this Kotlin Android repository using Jetpack Compose. Work non-interactively, inspect the actual repository first, and preserve unrelated work.

The intended result is actionable checks that catch common AI coding mistakes, allow safe formatting fixes, and prevent broken changes from being committed or shipped. Complete configuration, installation, documentation, and verification. A proposal alone is insufficient.

AUTHORIZATION AND SCOPE

- You may modify development tooling, Gradle quality configuration, hook scripts, architecture tests and setup documentation, install required development tools, and activate repository hooks.
- You may configure the requested global git ship alias after recording its previous value. Prefer repository-local hook configuration and preserve shared/global hooks. Do not erase a global core.hooksPath merely because pre-commit cannot install beside it: migrate or chain the existing integration safely and document the choice.
- Do not commit, push to a real remote, create a real PR, publish, or deploy during this setup task. Validate shipping using disposable repositories and controlled executables.
- Do not change the application's architecture, dependency-injection framework, supported Android versions, Kotlin/AGP/JDK versions, or product behavior solely to satisfy tooling.

1. DISCOVER THE PROJECT AND VERIFY COMPATIBILITY

Read AGENTS.md and relevant repository instructions. Inspect git status, existing hooks, core.hooksPath, CI, Gradle wrapper, settings, modules, build logic, version catalogs, dependency verification and existing baselines.

Identify Kotlin, Android Gradle Plugin, Gradle, JDK, Compose compiler and Compose library versions. Discover real tasks and variants with the wrapper; do not assume :app, Debug, or a specific test task exists. Account for flavors, pure Kotlin modules, generated code and KMP source sets when present.

Consult official/current tool documentation and compatibility tables. Pin compatible releases through the existing version catalog or plugin management. Do not choose an alpha release merely because it appears on a documentation homepage. Never invent plugin coordinates, rule identifiers, task names or compiler flags.

Use ./gradlew (or gradlew.bat) instead of a global Gradle installation. Preserve wrapper verification and existing dependency controls. Record exact installed versions and prerequisites.

2. CONFIGURE ONE KOTLIN FORMATTER

Reuse the existing formatter. If absent, prefer Spotless using a pinned ktlint engine for .kt and .kts files. Do not install overlapping formatter integrations or duplicate formatting through Detekt.

Preserve and merge .editorconfig. Exclude generated/build/cache output. Ensure standard Compose naming and @Preview functions do not cause false-positive naming or unused-member violations.

Provide explicit check and format commands. Commit hooks should normally check rather than unexpectedly reformat the entire module. Safe formatting fixes may be applied to files changed by the agent; review the diff and rerun checks. Never automatically stage changes or overwrite partially staged/unstaged work.

3. CONFIGURE DETEKT FOR REAL DEFECTS

Configure Detekt defaults plus a compatible Compose Rules integration. Enable configuration validation, blocking failures and machine-readable reports supported by the selected version.

Wire the appropriate Android/JVM type-resolved tasks and classpaths. Demonstrate that at least one type-resolution-dependent rule actually detects a fixture violation. Do not report type-aware coverage from an untyped task.

Select supported rules for these problems, checking each exact rule name against the pinned version:

- Swallowed exceptions, empty catch blocks, overly generic catches without justified recovery, and lost exception causes.
- Unsafe nullable calls (!!), unsafe casts, unfinished production TODO()/NotImplementedError paths, and unreachable or unused code where supported.
- GlobalScope misuse, blocking Thread.sleep in suspending code, runBlocking on UI paths, lost coroutine cancellation, and inappropriate dispatcher coupling.
- Mutable state exposure and collection misuse, when a supported rule or focused architecture test can enforce the project's policy accurately.
- Complex functions, deep nesting, excessively long methods/classes, and excessive arguments.

Possible rule names include SwallowedException, TooGenericExceptionCaught, UnsafeCallOnNullableType, UnsafeCast, NotImplementedDeclaration, GlobalCoroutineUsage, SleepInsteadOfDelay, SuspendFunSwallowedCancellation, InjectDispatcher, CyclomaticComplexMethod, LongMethod, LargeClass and LongParameterList. Enable only identifiers available in the selected release; document any unmapped requirement.

Start with cyclomatic complexity 12 and nesting depth 4 for ordinary logic, adapting existing documented limits when justified. Six required arguments is a useful ordinary-function warning threshold, not an automatic universal Compose limit. Account for default parameters, content slots, DTOs and DI constructors using narrow supported configuration. Do not bundle unrelated UI state into opaque objects just to reduce parameter counts.

CancellationException must propagate when a generic boundary catches coroutine failures. Flag runCatching around suspending operations where cancellation is swallowed. Do not fix this by adding a redundant generic coroutine wrapper everywhere or replacing errors with success-shaped defaults.

Do not prohibit all var, all List, every long composable, legitimate state holders, or every broad catch without considering the contract. Exceptions must be narrow and explained; do not disable an entire rule family.

4. ADD COMPOSE AND ANDROID GUARDRAILS

Use compatible Compose Rules and AndroidX/Android Lint checks to detect supported cases of:

- State allocations that are not remembered and ordinary mutable objects incorrectly used as observable UI state.
- Coroutine launches, flow transformations, or side effects executed directly during composition.
- Incorrect effect keys, stale captured callbacks and missing effect cleanup.
- Direct StateFlow.value reads in composition and lifecycle-unaware collection where lifecycle-aware collection is appropriate.
- Missing/defaultless/misordered modifier parameters, failure to forward a modifier to the root and accidental modifier reuse across nodes.
- Invalid composable naming/signatures and preview configuration.

Keep screen/route-level dependency wiring distinct from reusable stateless UI. Allow legitimate ViewModel/state-holder use at appropriate boundaries. Prefer values plus event callbacks for reusable components.

Enable Android Lint for relevant modules and variants, including important security, resource, API-compatibility, threading, lifecycle, accessibility and localization findings. Keep abortOnError enabled and do not use ignoreFailures to hide problems. Avoid blindly promoting every historical stylistic warning to an error.

For gaps, add a focused regression test or document a required review check. Examples include effect restart/cancellation behavior, stable unique keys for dynamic lazy lists, restoration with rememberSaveable when appropriate, accessibility semantics and navigation state.

Do not claim static rules detect all lifecycle or recomposition defects. Do not ban LaunchedEffect(Unit): it can be correct. Do not add @Stable/@Immutable, stability allowlists, remember, derivedStateOf or immutable-collection dependencies merely to silence a report. Diagnose and measure performance issues first, using the installed Compose version's actual behavior.

5. ENFORCE THE EXISTING ARCHITECTURAL BOUNDARIES

Map current modules and allowed dependencies. Enforce the real design rather than creating a new Clean Architecture hierarchy.

Use existing architecture-test infrastructure or a small source-aware tool such as Konsist when needed. Check Gradle project dependencies as well as package/import boundaries. Keep the tests specific and verify a forbidden edge is rejected.

Where consistent with the existing design, prevent reusable UI from directly accessing databases/network implementations; keep platform-independent domain code free of Android/Compose dependencies; prevent data/domain code from importing presentation; and preserve public versus implementation module boundaries.

Do not create dozens of empty modules, unnecessary repository interfaces/use-case wrappers, or regex-based Kotlin parsers. Searches may identify suspicious code, but semantic blockers should use compiler, lint, AST or targeted tests where possible.

6. CREATE A PRACTICAL GRADLE QUALITY ENTRY POINT

Provide documented aggregate tasks, using existing names if available:

- qualityFast: formatter checks plus lightweight structural/static checks that run correctly without type resolution.
- qualityCheck: formatter checks, typed Detekt, Android Lint, relevant compilation, JVM unit tests and architecture checks.
- qualityFix: deterministic supported formatting fixes; no automatic behavioral refactoring, baseline regeneration or suppression insertion.

These names are proposed new aggregate tasks, not assumed built-in Gradle tasks. Register real dependencies for every applicable module and verify the tasks execute them. Do not create successful placeholder tasks when a check cannot run.

Reuse Gradle up-to-date checking and existing caching. Group work into a small number of Gradle invocations; do not run clean, stop the daemon or refresh dependencies on every commit.

7. INSTALL THE GIT HOOKS AND SECURITY CHECKS

Use pre-commit as the orchestrator unless a sufficient hook manager already exists. Install and test all seven stages without double-running shared hooks:

- pre-commit: protected-branch guard, merge/format sanity checks, redacted staged-secret scanning with Gitleaks, scoped Codespell, and qualityFast when relevant files change.
- prepare-commit-msg: safely handle populated or empty messages and derive a proposed branch slug without breaking editor-based commits.
- commit-msg: Commitizen validates Conventional Commits; rename wip-* only after a valid final subject is available.
- post-commit: retain Tokensave sync when installed.
- post-checkout: retain Tokensave initialization when installed.
- post-merge: Trail check/status when Trail is part of the configured workflow.
- pre-push: protected destination checks, qualityCheck, Trail check when configured, and native Git LFS handling when used.

Keep Codespell out of binary/vendor/generated files and add legitimate domain words narrowly. Include Proselint for relevant Markdown if required by the existing workflow; do not let optional prose tooling replace code validation.

Use valid official hook repositories with pinned revisions. Scan staged secrets with redacted output and scan the pushed range or repository in CI as appropriate. Never print credential values. Preserve existing Gitleaks rules and narrowly documented allowlists.

Triggers must cover .kt/.kts, relevant Java/XML/resources/manifests, build scripts, version catalogs, quality configuration, build logic and module dependency changes. Do not skip downstream modules merely because their own files did not change. If impact cannot be resolved reliably, run the whole quality scope.

Protect main/master and the discovered default branch, including remote destinations when pushing from a feature branch. Handle detached HEAD explicitly. Preserve native pre-push arguments and the entire multi-ref stdin stream for Git LFS and any existing hook chain; propagate failures. Do not silently skip required dependencies or use --no-verify/SKIP to make checks pass.

When Trail/Tokensave is absent, report that fact and use the repository's existing policy. Do not invent successful integrations or hardcode paths copied from another machine.

8. PROVIDE THE SAME SHIPPING WORKFLOW

Install a reviewable git ship implementation and the global alias, preserving the prior alias for reversal. Its implementation must remain available after branch checkout and use portable paths or a safely embedded implementation.

On invocation: require a clean tree and permitted branch; run the configured quality/Trail checks; rename a remaining wip-* from its validated Conventional Commit subject; push to origin; create a PR with gh against the discovered default branch; record a meaningful Trail note if Trail is configured; fetch the default branch; and create a fresh random wip-* from its updated remote-tracking ref.

Stop on any failure. Do not rotate after failed checks, push, PR creation or note validation. Handle existing PRs, slug collisions and a post-push retry without creating duplicate PRs. Do not confuse a successfully pushed branch with a successfully completed ship.

Test this workflow locally; do not invoke it against the real remote during setup.

9. ALIGN CI AND THE AGENT REPAIR LOOP

Run the same qualityCheck in CI with the wrapper, compatible JDK, required Android SDK and pinned tools. Local hooks are bypassable, so CI is the durable enforcement point.

Use CI for applicable additional variants, unsigned build/packaging checks, instrumented Compose UI tests, accessibility tests and existing screenshot tests. Use managed/disposable emulators where supported. Avoid emulator startup, release signing, screenshot approval and performance benchmarks on every commit. Missing SDK/emulator/device infrastructure must be reported as unverified, not passed.

Document the agent's normal development loop in AGENTS.md:
1. Inspect requirements, affected callers, state ownership and module boundaries.
2. Search for existing helpers/patterns before adding code.
3. Make the smallest complete change and add meaningful tests for changed behavior.
4. Run formatting fixes only on intended files, then run checks.
5. Read full diagnostics, investigate the root cause and fix the implementation.
6. Rerun affected checks until green; do not weaken checks, hide exceptions, delete valid tests, fabricate APIs or insert blanket suppressions.
7. If infrastructure or existing legacy failures block progress, preserve diagnostics and report the exact boundary.

During initial setup, report existing violations and preserve existing reviewed baselines. Do not create/enlarge baselines, broadly suppress findings or rewrite legacy application code without explicit authorization. Normal feature work must fix newly introduced problems rather than updating a baseline to absorb them.

10. VERIFY THE INSTALLATION AND DELIVER EVIDENCE

Create one repeatable installer with prerequisites, dependency installation, reversible hook integration and safe reruns. Test with disposable Git repositories and isolated Git configuration.

Prove that representative bad fixtures fail and corrected fixtures pass: null assertion/type-resolved misuse, swallowed cancellation, a Compose pitfall, an architecture violation, invalid commit messages and synthetic staged secrets. Do not leave intentionally bad fixtures in production source or print synthetic secret contents in diagnostics.

Test empty/editor commit messages, populated messages, protected branches and remote refs, staged/unstaged preservation, branch collisions, repeated installation, existing hook preservation, LFS multi-ref input, failed pushes/PRs and successful branch rotation. Use controlled gh/Trail/LFS executables rather than real remote side effects.

Measure actual warm-cache hook durations and report the executed task graph. Do not promise an arbitrary runtime or claim skipped checks passed. Preserve complete reports under ignored output directories and provide a concise verification document.

If sandbox permissions prevent activation, do not bypass them. Complete all permitted configuration, test activation in a writable fixture, provide one exact remaining activation command, and clearly distinguish configured, verified and activated components.

Finish with changed files, pinned versions, verified task/hook coverage, timings, existing violations, activation status and remaining infrastructure limits. Preserve unrelated edits and user data throughout.
```

No Android repository was modified or tested when preparing this prompt. Version
selection and executable task validation are intentionally delegated to the agent
inside the target project.
