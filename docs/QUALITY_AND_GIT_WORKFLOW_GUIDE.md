# Code Quality, Architecture Guardrails & Git Workflow Guide

This guide explains **what was added** to the VT-Neo (`PKTerm`) repository, **what each tool and file does**, and **how to use them** in daily development, AI-assisted coding, and CI/CD.

---

## 1. Quick Start & Daily Commands

### One-Command Setup (First Time or After Cloning)

Install and activate all CLI tools, the 7-stage Git hook pipeline, and the `git ship` alias:

```bash
python3 scripts/install-quality-tools.py
```

* Re-running the installer is **idempotent**.
* To cleanly uninstall and restore your previous `core.hooksPath` and `git ship` alias from `.git/quality-hooks-backup.json`:
  ```bash
  python3 scripts/install-quality-tools.py --uninstall
  ```

### Core Gradle Quality Commands

All commands run through the repository wrapper (`./gradlew`) and cover both `:app` and `:lib:speech-kit`:

| Command | Mutates Files? | Typical Speed (Warm Cache) | What It Runs & When to Use It |
| :--- | :--- | :--- | :--- |
| `./gradlew qualityFast --console=plain` | **No** (Read-only) | ~16s | **Fast pre-commit check**: Spotless/Ktlint formatting check (`spotlessCheck`), untyped Detekt (`detekt`), and fast module boundary check (`:lib:speech-kit:checkArchitecture`). Run after every edit. |
| `./gradlew qualityFix --console=plain` | **Yes** | ~3s | **Safe auto-formatter**: Runs `spotlessApply` using pinned Ktlint `1.5.0` across all `.kt` and `.kts` files without mutating baselines or program logic. Run when `qualityFast` reports formatting issues. |
| `./gradlew qualityCheck --console=plain` | **No** (Read-only) | ~45s | **Full pre-push & CI gate**: Runs `spotlessCheck`, type-resolved `detektMain`, `compileDebugKotlin`, `lintDebug`, `testDebugUnitTest`, and `checkArchitecture` (Konsist). Run before shipping. |
| `./gradlew agentCheck --console=plain` | **No** (Read-only) | ~45s | Alias for `qualityCheck` used by AI coding agents for full self-healing verification. |
| `./gradlew checkArchitecture --console=plain` | **No** (Read-only) | ~8s | Runs Gradle module dependency checks and the Konsist architectural boundary suite (`ArchitectureBoundaryTest`). |

---

## 2. What Was Added & What Each Component Does

### A. Single Kotlin Formatter: Spotless + Pinned Ktlint (`1.5.0`)
* **Files**: [`.editorconfig`](../.editorconfig), [`build.gradle.kts`](../build.gradle.kts), [`gradle/libs.versions.toml`](../gradle/libs.versions.toml)
* **What it does**:
  * Enforces one deterministic Kotlin and Gradle Kotlin DSL (`.kt` and `.kts`) formatter across `:app`, `:lib:speech-kit`, and the root build scripts using **Spotless `7.0.2`** backed by **Ktlint `1.5.0`**.
  * Eliminates duplicate/conflicting formatting from Detekt (`detekt-formatting` removed; `autoCorrect = false` on Detekt tasks) so check tasks (`qualityFast`, `qualityCheck`) **never mutate source files behind your back**.
  * Honors Jetpack Compose naming conventions (`@Composable` and `@Preview` PascalCase functions) via `.editorconfig` and `ktlint_function_naming_ignore_when_annotated_with`.

### B. Static Analysis & Type-Resolved Defect Detection: Detekt (`1.23.8`) + Compose Rules (`0.4.18`)
* **Files**: [`config/detekt/detekt.yml`](../config/detekt/detekt.yml), [`build.gradle.kts`](../build.gradle.kts), [`app/detekt-baseline.xml`](../app/detekt-baseline.xml), [`lib/speech-kit/detekt-baseline.xml`](../lib/speech-kit/detekt-baseline.xml)
* **What it does**:
  * **Fast Untyped Pass (`detekt`)**: Runs AST-level checks in `qualityFast` for immediate feedback on complexity (`CyclomaticComplexMethod`, `NestedBlockDepth`, `LongParameterList`), empty catch/finally blocks, swallowed/generic exceptions, forbidden `runBlocking` calls in UI packages, and Jetpack Compose state pitfalls (`RememberMissing`, `MutableStateAutoboxing`, `MutableStateParam`, `ModifierMissing`, `ModifierReused`, `ViewModelForwarding`, `LambdaParameterInRestartableEffect`).
  * **Full Type-Resolved Pass (`detektMain`)**: Wired in [`build.gradle.kts`](../build.gradle.kts) with `compileDebugKotlin`'s classpath (`android.jar` + library dependencies) and `jdkHome`. Catches defects that require full Kotlin compiler type resolution (`BindingContext`), including:
    * `SuspendFunSwallowedCancellation`: Catching `Exception`/`Throwable` or using `runCatching` around `suspend` calls without rethrowing `CancellationException`.
    * `UnsafeCallOnNullableType`: Using `!!` on nullable types.
    * `IgnoredReturnValue`, `UnsafeCast`, `DontDowncastCollectionTypes`, `UnreachableCode`, and `UnreachableCatchBlock`.
  * Outputs compact **TXT** and **SARIF** reports (`build/reports/detekt/`) for both human and LLM consumption.

### C. Android Lint Guardrails & Kotlin Compiler Strictness
* **Files**: [`app/build.gradle.kts`](../app/build.gradle.kts), [`lib/speech-kit/build.gradle.kts`](../lib/speech-kit/build.gradle.kts), [`app/lint-baseline.xml`](../app/lint-baseline.xml), [`lib/speech-kit/lint-baseline.xml`](../lib/speech-kit/lint-baseline.xml)
* **What it does**:
  * Keeps Kotlin compiler flags strict: `allWarningsAsErrors = true` (`-Werror`), `-Xjsr305=strict`, and `-Xreturn-value-checker=full`.
  * Configures Android Lint with `abortOnError = true`, `sarifReport = true`, and `textReport = true`, promoting high-severity Compose, API, and Android security issues to hard build errors (`LaunchDuringComposition`, `WrongConstant`, `NewApi`, `InlinedApi`, `ExportedService`, `ExportedReceiver`, `ExportedContentProvider`, `SetJavaScriptEnabled`, `CustomX509TrustManager`) without failing builds when external Maven dependencies release routine updates (`NewerVersionAvailable` / `GradleDependency`).

### D. Architectural Boundary Tests: Konsist (`0.17.3`)
* **Files**: [`app/src/test/java/com/example/ArchitectureBoundaryTest.kt`](../app/src/test/java/com/example/ArchitectureBoundaryTest.kt), [`build.gradle.kts`](../build.gradle.kts)
* **What it does**:
  * Enforces 5 structural architecture rules automatically during `checkArchitecture` and `qualityCheck`:
    1. **Module Isolation (`:lib:speech-kit` vs `:app`)**: `:lib:speech-kit` is a standalone speech library and must never depend on `:app` or import `com.example.ui.*`, `com.example.data.*`, `com.example.kitty.*`, Compose, Room, or JSch.
    2. **Terminal Protocol Core (`com.example.kitty.**`)**: Must remain pure domain/protocol logic and never import `com.example.ui.**`, `com.example.data.**`, `androidx.room.**`, `com.jcraft.jsch.**`, or Compose UI/Material/Runtime state.
    3. **Data Layer (`com.example.data.**`)**: Must never import presentation/UI screens (`com.example.ui.**`) or Compose Material/Foundation widgets.
    4. **UI Component Layer (`com.example.ui.components.**` & `com.example.ui.**`)**: Reusable UI components must not directly import Room DAOs (`com.example.data.db.**`, `androidx.room.**`), raw JSch (`com.jcraft.jsch.**`), or `SshService`/`SshClientManager`; UI screens must not import raw JSch primitives.
    5. **Reactive State Encapsulation**: `ViewModel` and `Repository` classes must never expose public `MutableStateFlow` or `MutableSharedFlow` properties (expose read-only `StateFlow`/`SharedFlow` instead).

### E. 7-Stage Git Hook System & Secret Scanning
* **Files**: [`.pre-commit-config.yaml`](../.pre-commit-config.yaml), [`.gitleaks.toml`](../.gitleaks.toml), [`scripts/git-workflow`](../scripts/git-workflow), [`scripts/git-pre-push`](../scripts/git-pre-push), [`scripts/install-quality-tools.py`](../scripts/install-quality-tools.py)
* **What each stage does**:
  1. **`pre-commit`**:
     * Blocks direct commits on `main`, `master`, or detached `HEAD`.
     * Scans staged changes for secrets using **Gitleaks (`--staged --redact`)** configured via [`.gitleaks.toml`](../.gitleaks.toml) so secret values are never printed to terminal logs.
     * Checks for merge conflict markers, invalid YAML/TOML/XML syntax, spelling mistakes (**Codespell**), prose issues (**Proselint** on changed markdown), and runs `./gradlew qualityFast --console=plain` when Kotlin/Gradle files change.
     * Preserves partial staging (never auto-stages or overwrites unstaged working-tree hunks).
  2. **`prepare-commit-msg`**:
     * Inserts a Conventional Commit comment hint (`# type(scope): concise imperative summary`) when opening an empty editor commit message while leaving `-m` messages untouched.
  3. **`commit-msg`**:
     * Validates Conventional Commit format (`feat`, `fix`, `refactor`, `test`, `docs`, `build`, `ci`, `perf`, `style`, `chore`, `revert`) using **Commitizen (`cz`)** and [`scripts/git-workflow`](../scripts/git-workflow).
     * When committing on a `wip-*` branch, automatically renames the branch to a clean slug derived from the commit subject (handling collisions by appending a unique suffix).
  4. **`post-commit`**:
     * Triggers a non-blocking background `tokensave sync` when `.tokensave/` is present.
  5. **`post-checkout`**:
     * Triggers a non-blocking background `tokensave hook post-checkout` when `.tokensave/` is present.
  6. **`post-merge`**:
     * Runs `trail check` and `trail status` when `.trail/` is present to keep the repo context graph synchronized.
  7. **`pre-push`**:
     * Wrapped by [`scripts/git-pre-push`](../scripts/git-pre-push) so multi-ref `stdin` lines are buffered once and replayed cleanly to both `pre-commit` (`scripts/git-workflow pre-push`, which blocks pushes to `main`/`master` and runs `./gradlew qualityCheck`) and `git-lfs pre-push`.

### F. Automated `git ship` Workflow
* **Files**: [`scripts/git-workflow`](../scripts/git-workflow) (`ship` subcommand), global `git config --global alias.ship`
* **What it does**:
  * Verifies you are on a non-protected branch (`wip-*` or feature branch) with a clean working tree (`git status --porcelain`).
  * Validates the `HEAD` commit message against Conventional Commits and runs `./gradlew qualityCheck --console=plain` (plus `trail check` if `.trail/` is present).
  * Renames `wip-*` branches to their commit slug if not already renamed, pushes the branch to `origin` (`git push -u origin <branch>`), and creates a GitHub Pull Request via `gh pr create` (or reuses the existing open PR if re-running `git ship`).
  * Records a structured Trail learning note (`trail note`) when `.trail/` is active, fetches `origin/main`, and rotates your workspace onto a fresh `wip-<id>` branch so you are immediately ready for the next task.

---

## 3. Step-by-Step Usage Workflows

### Workflow 1: Standard Feature / Bugfix Development (`wip-*` -> `git ship`)

1. **Start on a `wip-*` or feature branch** (commits directly on `main` are blocked by default):
   ```bash
   git checkout -b wip-$(date -u +%Y%m%d-%H%M%S)
   ```
2. **Make your code changes** and run the fast quality check:
   ```bash
   ./gradlew qualityFast --console=plain
   ```
3. **Auto-format if needed**:
   ```bash
   ./gradlew qualityFix --console=plain
   git diff
   ```
4. **Stage and commit using a Conventional Commit message**:
   ```bash
   git add <files>
   git commit -m "feat(terminal): add OSC 133 jump-to-prompt shortcut"
   ```
   *(Your `wip-*` branch is automatically renamed to `add-osc-133-jump-to-prompt-shortcut` by the `commit-msg` hook.)*
5. **Ship your branch and open/update its Pull Request**:
   ```bash
   git ship
   ```

### Workflow 2: Troubleshooting & Fixing Quality Gate Failures

* **Spotless / Ktlint Formatting Failure**:
  * Run `./gradlew qualityFix --console=plain` to auto-format `.kt` and `.kts` files, then re-stage the formatted files.
* **Detekt Failure (`[SuspendFunSwallowedCancellation]`, `[UnsafeCallOnNullableType]`, `[RememberMissing]`, etc.)**:
  * Read the exact `file:line:column` and `[RuleId]` printed in the console or in `app/build/reports/detekt/detekt.txt` / `main.txt`.
  * Fix the underlying defect (e.g., rethrow `CancellationException`, replace `!!` with `?:` or `?.let`, wrap `mutableStateOf` in `remember`). Do **not** add `@Suppress` or enlarge `detekt-baseline.xml` unless explicitly authorized.
* **Architecture Boundary Failure (`ArchitectureBoundaryTest`)**:
  * Inspect the forbidden import edge printed by `./gradlew checkArchitecture --console=plain` and move shared contracts to the appropriate domain/data boundary instead of importing presentation classes into `com.example.data` or `com.example.kitty`.
* **Gitleaks Secret Detection Failure**:
  * Unstage and remove the secret credential from the file. Never commit real API keys, tokens, or private keys.

### Workflow 3: Running the Automated Verification Suite

To run the full self-test suite (which tests bad/good Detekt + Compose + Konsist fixtures and runs a 10-scenario disposable Git repository test of all hooks and `git ship`):

```bash
python3 scripts/verify-quality-system.py
```

* Writes a machine-readable report to `build/reports/quality-verification/summary.json`.
* Full verification results and benchmarks are documented in [**`docs/QUALITY_VERIFICATION.md`**](QUALITY_VERIFICATION.md).
