#!/usr/bin/env python3
"""
Automated end-to-end verification suite for the PKTerm code-quality & Git-hook system.

Verifies:
  1. Idempotent tool + 7-stage hook installation (`scripts/install-quality-tools.py`).
  2. Bad vs. corrected Kotlin/Compose/Coroutine/Architecture fixtures:
     - Type-resolved Detekt (`SuspendFunSwallowedCancellation`) via `:app:detektMain`.
     - Null-assertion (`UnsafeCallOnNullableType`) & Compose (`RememberMissing`) via `:app:detekt`.
     - Architectural boundary violation (`com.example.data` importing `com.example.ui`) via Konsist.
  3. Disposable Git repository & isolated global config tests:
     - Protected branch blocking (`main`, detached HEAD, remote `refs/heads/main`).
     - `prepare-commit-msg` empty template insertion vs. `-m` message preservation.
     - `commit-msg` Conventional Commit enforcement + `wip-*` -> `<type>/<slug>` rename + collision suffix (`-2`).
     - Partial staging preservation (unstaged hunks untouched).
     - Redacted staged secret detection via Gitleaks (no raw secret leaked in output).
     - Multi-ref stdin forwarding to `git-lfs pre-push`.
     - `git ship` dirty-tree guard, PR failure abort (no premature branch rotation), idempotent PR reuse on retry,
       and rotation to a fresh `wip-YYYYMMDD-HHMMSS` branch after PR confirmation.
     - Reversible `--uninstall` restoring previous `core.hooksPath` and global `alias.ship`.
  4. Warm-cache durations and task lists for `qualityFast`, `qualityCheck`, and `qualityFix`.
"""

from __future__ import annotations

import json
import os
import re
import shutil
import stat
import subprocess
import tempfile
import time
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
SUMMARY_JSON = REPO_ROOT / "build" / "reports" / "quality-verification" / "summary.json"


def run_cmd(
    cmd: list[str],
    *,
    cwd: Path = REPO_ROOT,
    env: dict[str, str] | None = None,
    input_text: str | None = None,
    check: bool = False,
) -> subprocess.CompletedProcess[str]:
    merged_env = os.environ.copy()
    merged_env["PATH"] = f"/root/.local/bin:{merged_env.get('PATH', '')}"
    if env:
        merged_env.update(env)
    return subprocess.run(
        cmd,
        cwd=str(cwd),
        env=merged_env,
        input=input_text,
        text=True,
         capture_output=True,
        check=check,
    )


def extract_gradle_tasks(output: str) -> list[str]:
    tasks: list[str] = []
    for line in output.splitlines():
        m = re.match(r"^> Task (:\S+)", line.strip())
        if m:
            tasks.append(m.group(1))
    return tasks


def verify_idempotent_installer() -> dict[str, Any]:
    proc = run_cmd(["python3", "scripts/install-quality-tools.py"], check=True)
    payload = json.loads(proc.stdout[proc.stdout.index("{") :])
    hooks_dir = REPO_ROOT / ".git" / "hooks"
    stages = [
        "pre-commit",
        "prepare-commit-msg",
        "commit-msg",
        "post-commit",
        "post-checkout",
        "post-merge",
        "pre-push",
    ]
    missing = [s for s in stages if not (hooks_dir / s).exists()]
    if missing:
        raise RuntimeError(f"Missing installed hook stages: {missing}")
    return {
        "passed": True,
        "stages_verified": stages,
        "tools": payload.get("tools", {}),
    }


def verify_gradle_fixtures() -> dict[str, Any]:
    detekt_fixture = REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "example" / "ui" / "QualityFixtureTemp.kt"
    arch_fixture = REPO_ROOT / "app" / "src" / "main" / "java" / "com" / "example" / "data" / "ArchViolationTemp.kt"
    results: dict[str, Any] = {}

    try:
        # 1. Bad fixture testing:
        #    - SuspendFunSwallowedCancellation (requires type resolution in detektMain)
        #    - UnsafeCallOnNullableType (!!)
        #    - Compose RememberMissing (mutableStateOf without remember)
        detekt_fixture.write_text(
            """package com.example.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

@Composable
fun QualityFixtureTempComposable(
    label: String?,
    modifier: Modifier = Modifier,
) {
    val unremembered = mutableIntStateOf(0)
    val forced = label!!
    Text(
        text = "$forced:${unremembered.intValue}",
        modifier = modifier,
    )
}

suspend fun qualityFixtureSwallowedCancellation(): Int {
    runCatching {
        delay(1L)
    }.getOrDefault(Unit)
    return 1
}
""",
            encoding="utf-8",
        )

        bad_detekt = run_cmd(
            [
                "./gradlew",
                ":app:detektMain",
                "-x",
                "kspDebugKotlin",
                "-x",
                "compileDebugKotlin",
                "--console=plain",
            ]
        )
        combined_bad = bad_detekt.stdout + "\n" + bad_detekt.stderr
        caught_cancellation = "SuspendFunSwallowedCancellation" in combined_bad
        caught_unsafe_call = "UnsafeCallOnNullableType" in combined_bad
        caught_remember = "RememberMissing" in combined_bad
        if bad_detekt.returncode == 0 or not (caught_cancellation and caught_unsafe_call and caught_remember):
            raise RuntimeError(
                f"Expected :app:detektMain to catch SuspendFunSwallowedCancellation, UnsafeCallOnNullableType, "
                f"and RememberMissing.\nExit={bad_detekt.returncode}\nOutput:\n{combined_bad}"
            )

        # 2. Corrected fixture: proper CancellationException rethrow, safe null handling, remembered state
        detekt_fixture.write_text(
            """package com.example.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun QualityFixtureTempComposable(
    label: String?,
    modifier: Modifier = Modifier,
) {
    val remembered = remember { mutableIntStateOf(0) }
    val safeLabel = label ?: "default"
    Text(
        text = "$safeLabel:${remembered.intValue}",
        modifier = modifier,
    )
}

suspend fun qualityFixtureSwallowedCancellation(): Int =
    try {
        delay(1L)
        1
    } catch (expectedCancellation: CancellationException) {
        throw expectedCancellation
    } catch (expectedError: IllegalStateException) {
        if (expectedError.message == "never") -1 else 0
    }
""",
            encoding="utf-8",
        )
        good_detekt = run_cmd(
            [
                "./gradlew",
                ":app:detektMain",
                "-x",
                "kspDebugKotlin",
                "-x",
                "compileDebugKotlin",
                "--console=plain",
            ]
        )
        if good_detekt.returncode != 0:
            raise RuntimeError(
                f"Expected corrected fixture to pass :app:detektMain.\nOutput:\n{good_detekt.stdout}\n{good_detekt.stderr}"
            )

        results["detekt_type_resolved_and_compose_fixture"] = {
            "passed": True,
            "bad_exit_code": bad_detekt.returncode,
            "caught_rules": [
                "SuspendFunSwallowedCancellation",
                "UnsafeCallOnNullableType",
                "RememberMissing",
            ],
            "corrected_exit_code": good_detekt.returncode,
        }
    finally:
        if detekt_fixture.exists():
            detekt_fixture.unlink()

    try:
        # 3. Architectural violation fixture: data package importing UI package
        arch_fixture.write_text(
            """package com.example.data

import com.example.ui.terminal.TerminalScreen

class ArchViolationTemp {
    fun ref(): String = TerminalScreen::class.java.simpleName
}
""",
            encoding="utf-8",
        )
        bad_arch = run_cmd(
            [
                "./gradlew",
                ":app:testDebugUnitTest",
                "--rerun",
                "--tests",
                "com.example.ArchitectureBoundaryTest",
                "-x",
                "kspDebugKotlin",
                "-x",
                "compileDebugKotlin",
                "--console=plain",
            ]
        )
        combined_arch = bad_arch.stdout + "\n" + bad_arch.stderr
        if bad_arch.returncode == 0 or "data layer never imports presentation UI packages" not in combined_arch:
            raise RuntimeError(
                f"Expected ArchitectureBoundaryTest to fail on com.example.data -> com.example.ui import.\n"
                f"Exit={bad_arch.returncode}\nOutput:\n{combined_arch}"
            )
    finally:
        if arch_fixture.exists():
            arch_fixture.unlink()

    good_arch = run_cmd(
        [
            "./gradlew",
            ":app:testDebugUnitTest",
            "--rerun",
            "--tests",
            "com.example.ArchitectureBoundaryTest",
            "-x",
            "kspDebugKotlin",
            "-x",
            "compileDebugKotlin",
            "--console=plain",
        ]
    )
    if good_arch.returncode != 0:
        raise RuntimeError(
            f"Expected ArchitectureBoundaryTest to pass after removing fixture.\nOutput:\n{good_arch.stdout}\n{good_arch.stderr}"
        )

    results["architecture_boundary_fixture"] = {
        "passed": True,
        "bad_exit_code": bad_arch.returncode,
        "corrected_exit_code": good_arch.returncode,
    }
    return results


def make_executable(path: Path, content: str) -> None:
    path.write_text(content, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def verify_disposable_git_workflow() -> dict[str, Any]:
    with tempfile.TemporaryDirectory(prefix="pkterm-quality-verify-") as tmp:
        tmp_root = Path(tmp)
        bare_remote = tmp_root / "origin.git"
        work_repo = tmp_root / "work"
        mock_bin = tmp_root / "mock-bin"
        mock_state = tmp_root / "mock-state"
        global_gitconfig = tmp_root / "gitconfig.global"
        pre_existing_hooks = tmp_root / "previous-hooks"

        mock_bin.mkdir(parents=True)
        mock_state.mkdir(parents=True)
        pre_existing_hooks.mkdir(parents=True)

        # Create mock executables for gh, git-lfs, tokensave, trail
        make_executable(
            mock_bin / "git-lfs",
            f"""#!/usr/bin/env bash
set -euo pipefail
if [[ "${{1:-}}" == "pre-push" ]]; then
  cat > "{mock_state}/git_lfs_stdin.txt"
  exit 0
fi
exit 0
""",
        )
        make_executable(
            mock_bin / "tokensave",
            f"""#!/usr/bin/env bash
echo "tokensave $*" >> "{mock_state}/tokensave.log"
exit 0
""",
        )
        make_executable(
            mock_bin / "trail",
            f"""#!/usr/bin/env bash
echo "trail $*" >> "{mock_state}/trail.log"
exit 0
""",
        )
        make_executable(
            mock_bin / "gh",
            f"""#!/usr/bin/env bash
set -euo pipefail
echo "gh $*" >> "{mock_state}/gh.log"
if [[ "${{1:-}}" == "pr" && ( "${{2:-}}" == "view" || "${{2:-}}" == "list" ) ]]; then
  if [[ -f "{mock_state}/pr_url.txt" ]]; then
    echo "42"
    exit 0
  fi
  exit 0
fi
if [[ "${{1:-}}" == "pr" && "${{2:-}}" == "create" ]]; then
  if [[ -f "{mock_state}/fail_pr_create" ]]; then
    echo "Simulated gh pr create failure" >&2
    exit 1
  fi
  echo "https://example.invalid/repo/pull/42" > "{mock_state}/pr_url.txt"
  cat "{mock_state}/pr_url.txt"
  exit 0
fi
exit 0
""",
        )

        env = {
            "GIT_CONFIG_GLOBAL": str(global_gitconfig),
            "PATH": f"{mock_bin}:/root/.local/bin:{os.environ.get('PATH', '')}",
            "GIT_AUTHOR_NAME": "Quality Verifier",
            "GIT_AUTHOR_EMAIL": "verifier@example.com",
            "GIT_COMMITTER_NAME": "Quality Verifier",
            "GIT_COMMITTER_EMAIL": "verifier@example.com",
        }

        # Seed previous global alias.ship so we can verify --uninstall restores it
        run_cmd(["git", "config", "--global", "alias.ship", "!echo previous-ship"], cwd=tmp_root, env=env, check=True)

        # Initialize bare remote and working clone
        run_cmd(["git", "init", "--bare", "--initial-branch=main", str(bare_remote)], cwd=tmp_root, env=env, check=True)
        run_cmd(["git", "clone", str(bare_remote), str(work_repo)], cwd=tmp_root, env=env, check=True)
        run_cmd(["git", "checkout", "-b", "main"], cwd=work_repo, env=env, check=True)

        # Copy repository quality scripts & configs into disposable repo
        (work_repo / "scripts").mkdir(parents=True, exist_ok=True)
        for rel in [
            "scripts/git-workflow",
            "scripts/git-pre-push",
            "scripts/install-quality-tools.py",
            ".pre-commit-config.yaml",
            ".gitleaks.toml",
        ]:
            src = REPO_ROOT / rel
            dst = work_repo / rel
            shutil.copy2(src, dst)

        # Stub gradlew in disposable repo so hook invocations are fast and deterministic
        make_executable(
            work_repo / "gradlew",
            f"""#!/usr/bin/env bash
echo "gradlew $*" >> "{mock_state}/gradlew.log"
exit 0
""",
        )

        # Initial commit on main (using ALLOW_MAIN_COMMIT=1 before hooks or directly)
        (work_repo / "README.md").write_text("# Disposable Repo\n", encoding="utf-8")
        run_cmd(["git", "add", "."], cwd=work_repo, env=env, check=True)
        run_cmd(["git", "commit", "-m", "chore: initial seed"], cwd=work_repo, env=env, check=True)
        run_cmd(["git", "push", "-u", "origin", "main"], cwd=work_repo, env=env, check=True)

        # Set a pre-existing local core.hooksPath before running installer to test chaining/backup restoration
        run_cmd(["git", "config", "--local", "core.hooksPath", str(pre_existing_hooks)], cwd=work_repo, env=env, check=True)

        # Install hooks in disposable repo
        run_cmd(["python3", "scripts/install-quality-tools.py"], cwd=work_repo, env=env, check=True)

        # 1. Protected branch commit on main must fail
        (work_repo / "notes.txt").write_text("main edit\n", encoding="utf-8")
        run_cmd(["git", "add", "notes.txt"], cwd=work_repo, env=env, check=True)
        main_commit = run_cmd(["git", "commit", "-m", "feat: should fail on main"], cwd=work_repo, env=env)
        if main_commit.returncode == 0:
            raise RuntimeError("Expected commit on protected branch 'main' to be blocked.")
        run_cmd(["git", "reset", "--hard", "HEAD"], cwd=work_repo, env=env, check=True)

        # 2. Detached HEAD commit must fail
        run_cmd(["git", "checkout", "--detach", "HEAD"], cwd=work_repo, env=env, check=True)
        det_guard = run_cmd(["bash", "scripts/git-workflow", "guard"], cwd=work_repo, env=env)
        if det_guard.returncode == 0:
            raise RuntimeError("Expected guard on detached HEAD to fail.")

        # 3. Switch to wip-* branch; test prepare-commit-msg empty vs non-empty
        run_cmd(["git", "checkout", "-b", "wip-20261104-010101", "main"], cwd=work_repo, env=env, check=True)
        empty_msg_file = tmp_root / "COMMIT_EDITMSG_EMPTY"
        empty_msg_file.write_text("\n# comment only\n", encoding="utf-8")
        run_cmd(
            ["bash", "scripts/git-workflow", "prepare-commit-msg", str(empty_msg_file)],
            cwd=work_repo,
            env=env,
            check=True,
        )
        populated_template = empty_msg_file.read_text(encoding="utf-8")
        if "type(scope): concise imperative summary" not in populated_template:
            raise RuntimeError(f"Expected prepare-commit-msg to insert template, got:\n{populated_template}")

        nonempty_msg_file = tmp_root / "COMMIT_EDITMSG_NONEMPTY"
        nonempty_msg_file.write_text("feat(term): keep user message\n", encoding="utf-8")
        run_cmd(
            ["bash", "scripts/git-workflow", "prepare-commit-msg", str(nonempty_msg_file), "message"],
            cwd=work_repo,
            env=env,
            check=True,
        )
        if nonempty_msg_file.read_text(encoding="utf-8") != "feat(term): keep user message\n":
            raise RuntimeError("prepare-commit-msg overwrote an explicit -m commit message.")

        # 4. Invalid Conventional Commit message must fail
        (work_repo / "feature.txt").write_text("line 1\n", encoding="utf-8")
        run_cmd(["git", "add", "feature.txt"], cwd=work_repo, env=env, check=True)
        bad_msg_commit = run_cmd(["git", "commit", "-m", "invalid message format"], cwd=work_repo, env=env)
        if bad_msg_commit.returncode == 0:
            raise RuntimeError("Expected invalid Conventional Commit message to be rejected.")

        # 5. Partial staging preservation + valid commit + wip-* branch auto-rename
        (work_repo / "feature.txt").write_text("line 1\nunstaged line 2\n", encoding="utf-8")
        good_commit = run_cmd(
            ["git", "commit", "-m", "feat(ssh): add jump host support"],
            cwd=work_repo,
            env=env,
        )
        if good_commit.returncode != 0:
            raise RuntimeError(
                f"Expected valid commit on wip-* branch to succeed.\nStdout:\n{good_commit.stdout}\nStderr:\n{good_commit.stderr}"
            )
        branch_after_commit = run_cmd(
            ["git", "symbolic-ref", "--short", "HEAD"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        if branch_after_commit != "add-jump-host-support":
            raise RuntimeError(f"Expected wip-* branch to rename to 'add-jump-host-support', got '{branch_after_commit}'")

        unstaged_diff = run_cmd(["git", "diff", "feature.txt"], cwd=work_repo, env=env, check=True).stdout
        if "+unstaged line 2" not in unstaged_diff:
            raise RuntimeError(f"Expected unstaged hunk to be preserved untouched, diff was:\n{unstaged_diff}")
        # Clean unstaged hunk before branch collision test
        run_cmd(["git", "checkout", "--", "feature.txt"], cwd=work_repo, env=env, check=True)

        # 6. Branch slug collision test (`wip-20261104-020202` -> `add-jump-host-support-202611`)
        run_cmd(["git", "checkout", "-b", "wip-20261104-020202", "main"], cwd=work_repo, env=env, check=True)
        (work_repo / "feature2.txt").write_text("second branch\n", encoding="utf-8")
        run_cmd(["git", "add", "feature2.txt"], cwd=work_repo, env=env, check=True)
        run_cmd(["git", "commit", "-m", "feat(ssh): add jump host support"], cwd=work_repo, env=env, check=True)
        collision_branch = run_cmd(
            ["git", "symbolic-ref", "--short", "HEAD"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        if not collision_branch.startswith("add-jump-host-support-"):
            raise RuntimeError(
                f"Expected colliding wip-* branch rename to start with 'add-jump-host-support-', got '{collision_branch}'"
            )

        # 7. Redacted secret detection via Gitleaks
        fake_secret = "ghp_" + "A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8"
        (work_repo / "secret.txt").write_text(f"token = \"{fake_secret}\"\n", encoding="utf-8")
        run_cmd(["git", "add", "secret.txt"], cwd=work_repo, env=env, check=True)
        gitleaks_proc = run_cmd(
            ["gitleaks", "git", "--staged", "--redact", "--no-banner", "--config", ".gitleaks.toml"],
            cwd=work_repo,
            env=env,
        )
        gitleaks_out = gitleaks_proc.stdout + "\n" + gitleaks_proc.stderr
        if gitleaks_proc.returncode == 0:
            raise RuntimeError("Expected Gitleaks to fail on staged GitHub personal access token.")
        if fake_secret in gitleaks_out:
            raise RuntimeError("Gitleaks output leaked raw secret despite --redact!")
        run_cmd(["git", "reset", "--hard", "HEAD"], cwd=work_repo, env=env, check=True)

        # 8. Multi-ref pre-push stdin forwarding & protected remote branch blocking
        head_sha = run_cmd(["git", "rev-parse", "HEAD"], cwd=work_repo, env=env, check=True).stdout.strip()
        main_sha = run_cmd(["git", "rev-parse", "main"], cwd=work_repo, env=env, check=True).stdout.strip()
        zero_sha = "0" * 40
        protected_stdin = f"refs/heads/main {head_sha} refs/heads/main {main_sha}\n"
        blocked_push = run_cmd(
            [str(work_repo / ".git" / "hooks" / "pre-push"), "origin", str(bare_remote)],
            cwd=work_repo,
            env=env,
            input_text=protected_stdin,
        )
        if blocked_push.returncode == 0:
            raise RuntimeError("Expected pre-push to refs/heads/main to be blocked.")

        multi_ref_stdin = (
            f"refs/heads/feat/one {head_sha} refs/heads/feat/one {zero_sha}\n"
            f"refs/heads/feat/two {head_sha} refs/heads/feat/two {zero_sha}\n"
        )
        allowed_push = run_cmd(
            [str(work_repo / ".git" / "hooks" / "pre-push"), "origin", str(bare_remote)],
            cwd=work_repo,
            env=env,
            input_text=multi_ref_stdin,
        )
        if allowed_push.returncode != 0:
            raise RuntimeError(
                f"Expected multi-ref feature pre-push to succeed.\nStdout:\n{allowed_push.stdout}\nStderr:\n{allowed_push.stderr}"
            )
        forwarded_lfs = (mock_state / "git_lfs_stdin.txt").read_text(encoding="utf-8")
        if forwarded_lfs.splitlines() != multi_ref_stdin.splitlines():
            raise RuntimeError(
                f"Expected git-lfs pre-push to receive all multi-ref stdin lines.\nExpected:\n{multi_ref_stdin}\nGot:\n{forwarded_lfs}"
            )

        # 9. `git ship`: dirty tree rejection, PR failure abort (staying on branch), and idempotent success + wip rotation
        (work_repo / "dirty.txt").write_text("uncommitted\n", encoding="utf-8")
        dirty_ship = run_cmd(["git", "ship"], cwd=work_repo, env=env)
        if dirty_ship.returncode == 0:
            raise RuntimeError("Expected `git ship` to refuse dirty worktree.")
        (work_repo / "dirty.txt").unlink()

        # Simulate PR creation failure
        (mock_state / "fail_pr_create").write_text("1\n", encoding="utf-8")
        failed_ship = run_cmd(["git", "ship"], cwd=work_repo, env=env)
        if failed_ship.returncode == 0:
            raise RuntimeError("Expected `git ship` to fail when `gh pr create` fails.")
        branch_after_failed_ship = run_cmd(
            ["git", "symbolic-ref", "--short", "HEAD"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        if branch_after_failed_ship != collision_branch:
            raise RuntimeError(
                f"`git ship` rotated branch despite PR failure: on '{branch_after_failed_ship}'"
            )

        # Now remove failure flag and retry `git ship` -> creates PR and rotates to wip-*
        (mock_state / "fail_pr_create").unlink()
        ok_ship = run_cmd(["git", "ship"], cwd=work_repo, env=env)
        if ok_ship.returncode != 0:
            raise RuntimeError(
                f"Expected `git ship` retry to succeed.\nStdout:\n{ok_ship.stdout}\nStderr:\n{ok_ship.stderr}"
            )
        branch_after_ok_ship = run_cmd(
            ["git", "symbolic-ref", "--short", "HEAD"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        if not branch_after_ok_ship.startswith("wip-"):
            raise RuntimeError(f"Expected `git ship` to rotate to a fresh wip-* branch, got '{branch_after_ok_ship}'")

        # Switch back to feature branch and run `git ship` when PR already exists -> must reuse via `gh pr list`
        run_cmd(["git", "checkout", collision_branch], cwd=work_repo, env=env, check=True)
        reuse_ship = run_cmd(["git", "ship"], cwd=work_repo, env=env)
        if reuse_ship.returncode != 0:
            raise RuntimeError("Expected `git ship` with existing PR to reuse PR and succeed.")
        gh_calls = (mock_state / "gh.log").read_text(encoding="utf-8").splitlines()
        pr_create_calls = [c for c in gh_calls if c.startswith("gh pr create")]
        # 1 failed create + 1 successful create; the 3rd ship reused existing PR via `gh pr view`
        if len(pr_create_calls) != 2:
            raise RuntimeError(f"Expected `git ship` retry with open PR to reuse PR without duplicate create: {gh_calls}")

        # 10. Reversible `--uninstall` restores previous core.hooksPath and global alias.ship
        run_cmd(["python3", "scripts/install-quality-tools.py", "--uninstall"], cwd=work_repo, env=env, check=True)
        restored_hooks_path = run_cmd(
            ["git", "config", "--local", "--get", "core.hooksPath"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        restored_alias_ship = run_cmd(
            ["git", "config", "--global", "--get", "alias.ship"], cwd=work_repo, env=env, check=True
        ).stdout.strip()
        if restored_hooks_path != str(pre_existing_hooks):
            raise RuntimeError(
                f"Expected --uninstall to restore core.hooksPath='{pre_existing_hooks}', got '{restored_hooks_path}'"
            )
        if restored_alias_ship != "!echo previous-ship":
            raise RuntimeError(
                f"Expected --uninstall to restore alias.ship='!echo previous-ship', got '{restored_alias_ship}'"
            )

        return {
            "passed": True,
            "protected_branch_blocked": True,
            "detached_head_blocked": True,
            "prepare_commit_msg_template_and_preserve": True,
            "commit_msg_validation_and_wip_rename": branch_after_commit,
            "wip_rename_collision_handling": collision_branch,
            "partial_staging_preserved": True,
            "gitleaks_redacted_secret_caught": True,
            "multi_ref_pre_push_forwarded_lines": len(forwarded_lfs.splitlines()),
            "git_ship_pr_failure_aborts_rotation": True,
            "git_ship_idempotent_pr_reuse": True,
            "git_ship_rotated_branch": branch_after_ok_ship,
            "uninstall_restored_previous_config": True,
        }


def measure_gradle_task(task_name: str) -> dict[str, Any]:
    start = time.monotonic()
    proc = run_cmd(["./gradlew", task_name, "--console=plain"])
    elapsed = round(time.monotonic() - start, 2)
    if proc.returncode != 0:
        raise RuntimeError(
            f"Gradle task '{task_name}' failed with exit code {proc.returncode}:\n{proc.stdout}\n{proc.stderr}"
        )
    return {
        "task": task_name,
        "exit_code": proc.returncode,
        "warm_duration_seconds": elapsed,
        "executed_tasks": extract_gradle_tasks(proc.stdout),
    }


def main() -> int:
    installer_report = verify_idempotent_installer()
    fixture_report = verify_gradle_fixtures()
    git_workflow_report = verify_disposable_git_workflow()

    # Re-ensure real repository hooks & global alias.ship are active after disposable test
    run_cmd(["python3", "scripts/install-quality-tools.py"], check=True)

    # Prime Gradle task caches after temporary fixture removal so benchmark measures true warm cache
    run_cmd(["./gradlew", "qualityFix", "--console=plain"], check=True)
    run_cmd(["./gradlew", "qualityFast", "--console=plain"], check=True)
    run_cmd(["./gradlew", "qualityCheck", "--console=plain"], check=True)

    # Warm-cache timings for qualityFix, qualityFast, qualityCheck
    timings = {
        "qualityFix": measure_gradle_task("qualityFix"),
        "qualityFast": measure_gradle_task("qualityFast"),
        "qualityCheck": measure_gradle_task("qualityCheck"),
    }

    summary = {
        "status": "PASSED",
        "timestamp_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "installer": installer_report,
        "fixtures": fixture_report,
        "git_workflow": git_workflow_report,
        "gradle_benchmarks": timings,
    }

    SUMMARY_JSON.parent.mkdir(parents=True, exist_ok=True)
    SUMMARY_JSON.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
