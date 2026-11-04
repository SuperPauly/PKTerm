#!/usr/bin/env python3
"""Repeatable, reversible installer for VT-Neo / PKTerm quality tools, 7-stage Git hooks, and git ship."""

from __future__ import annotations

import argparse
import json
import os
import shlex
import shutil
import stat
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from pathlib import Path

HOOK_STAGES = (
    "pre-commit",
    "prepare-commit-msg",
    "commit-msg",
    "post-commit",
    "post-checkout",
    "post-merge",
    "pre-push",
)

GITLEAKS_VERSION = "8.24.0"


def run_cmd(
    args: list[str],
    *,
    check: bool = True,
    capture: bool = False,
    cwd: Path | None = None,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        args,
        check=check,
        text=True,
        capture_output=capture,
        cwd=str(cwd) if cwd else None,
        env=env,
    )


def get_git_config_values(scope: str, key: str, cwd: Path, env: dict[str, str]) -> list[str]:
    res = run_cmd(["git", "config", scope, "--get-all", key], check=False, capture=True, cwd=cwd, env=env)
    if res.returncode != 0 or not res.stdout.strip():
        return []
    return [line.strip() for line in res.stdout.splitlines() if line.strip()]


def ensure_cli_prerequisites(local_bin: Path, skip_tool_install: bool = False) -> dict[str, str]:
    local_bin.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env["PATH"] = f"{local_bin}:/root/.local/bin:/root/.nvm/versions/node/v24.13.0/bin:{env.get('PATH', '')}"

    # Ensure trail symlink in ~/.local/bin if installed in NVM
    nvm_trail = Path("/root/.nvm/versions/node/v24.13.0/bin/trail")
    target_trail = local_bin / "trail"
    if nvm_trail.exists() and not target_trail.exists():
        try:
            target_trail.symlink_to(nvm_trail)
        except OSError:
            pass

    if not skip_tool_install:
        if not shutil.which("codespell", path=env["PATH"]):
            uv_bin = shutil.which("uv", path=env["PATH"])
            if uv_bin:
                run_cmd([uv_bin, "tool", "install", "codespell"], check=True, env=env)
            else:
                run_cmd([sys.executable, "-m", "pip", "install", "--user", "codespell"], check=True, env=env)

        if not shutil.which("gitleaks", path=env["PATH"]):
            install_gitleaks(local_bin)

    discovered: dict[str, str] = {}
    for tool in ("pre-commit", "cz", "codespell", "proselint", "gitleaks", "tokensave", "trail", "gh", "git-lfs"):
        path = shutil.which(tool, path=env["PATH"])
        discovered[tool] = path or "NOT_FOUND"
    return discovered


def install_gitleaks(local_bin: Path) -> None:
    target = local_bin / "gitleaks"
    url = (
        f"https://github.com/gitleaks/gitleaks/releases/download/"
        f"v{GITLEAKS_VERSION}/gitleaks_{GITLEAKS_VERSION}_linux_x64.tar.gz"
    )
    with tempfile.TemporaryDirectory() as tmpdir:
        archive = Path(tmpdir) / "gitleaks.tar.gz"
        urllib.request.urlretrieve(url, archive)
        with tarfile.open(archive, "r:gz") as tar:
            member = tar.getmember("gitleaks")
            extracted = tar.extractfile(member)
            if extracted is None:
                raise RuntimeError("Failed to extract gitleaks binary from release archive")
            target.write_bytes(extracted.read())
        target.chmod(target.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def backup_file_path(git_dir: Path) -> Path:
    return git_dir / "quality-hooks-backup.json"


def save_initial_backup(repo_root: Path, git_dir: Path, env: dict[str, str]) -> dict[str, object]:
    bfile = backup_file_path(git_dir)
    if bfile.exists():
        return json.loads(bfile.read_text())

    data: dict[str, object] = {
        "local_hooks_path": get_git_config_values("--local", "core.hooksPath", repo_root, env),
        "global_hooks_path": get_git_config_values("--global", "core.hooksPath", repo_root, env),
        "global_alias_ship": get_git_config_values("--global", "alias.ship", repo_root, env),
    }
    bfile.write_text(json.dumps(data, indent=2) + "\n")
    return data


def chain_existing_hooks(hooks_dir: Path, source_hooks_dirs: list[Path]) -> None:
    # Preserve any custom non-LFS/non-pre-commit pre-push hook so it runs in scripts/git-pre-push
    chained_target = hooks_dir / "pre-push.chained-existing"
    candidates: list[Path] = []
    for d in source_hooks_dirs:
        p = d / "pre-push"
        if p.exists() and p.is_file():
            candidates.append(p)
    local_pre_push = hooks_dir / "pre-push"
    if local_pre_push.exists() and local_pre_push.is_file():
        candidates.append(local_pre_push)

    for candidate in candidates:
        content = candidate.read_text(errors="replace")
        if (
            "# PKTerm pre-push dispatcher:" in content
            or "pre-commit" in content
            or ("git lfs pre-push" in content and len(content.splitlines()) <= 6)
        ):
            continue
        shutil.copy2(candidate, chained_target)
        chained_target.chmod(0o755)
        break


def install(repo_root: Path, local_bin: Path, skip_tool_install: bool = False) -> None:
    env = os.environ.copy()
    env["PATH"] = f"{local_bin}:/root/.local/bin:/root/.nvm/versions/node/v24.13.0/bin:{env.get('PATH', '')}"

    tools = ensure_cli_prerequisites(local_bin, skip_tool_install=skip_tool_install)
    git_dir = Path(
        run_cmd(["git", "rev-parse", "--git-dir"], capture=True, cwd=repo_root, env=env).stdout.strip()
    ).resolve()

    backup = save_initial_backup(repo_root, git_dir, env)
    hooks_dir = git_dir / "hooks"
    hooks_dir.mkdir(parents=True, exist_ok=True)

    prior_dirs: list[Path] = []
    for scope_key in ("local_hooks_path", "global_hooks_path"):
        for raw in backup.get(scope_key, []):  # type: ignore[union-attr]
            p = (repo_root / str(raw)).resolve() if not os.path.isabs(str(raw)) else Path(str(raw))
            if p.exists() and p != hooks_dir:
                prior_dirs.append(p)

    chain_existing_hooks(hooks_dir, prior_dirs)

    # If core.hooksPath is set locally or globally, unset so pre-commit can install into .git/hooks
    for scope in ("--local", "--global"):
        res = run_cmd(["git", "config", scope, "--unset-all", "core.hooksPath"], check=False, cwd=repo_root, env=env)
        if res.returncode not in (0, 5):
            raise SystemExit(res.returncode)

    native_pre_push = hooks_dir / "pre-push"
    managed_pre_push = hooks_dir / "pre-push.pre-commit"
    if native_pre_push.exists() and "# PKTerm pre-push dispatcher:" in native_pre_push.read_text(errors="replace"):
        if managed_pre_push.exists():
            shutil.copy2(managed_pre_push, native_pre_push)
        else:
            native_pre_push.unlink()

    pre_commit_bin = shutil.which("pre-commit", path=env["PATH"])
    if not pre_commit_bin:
        raise RuntimeError("pre-commit executable not found on PATH")

    cmd = [pre_commit_bin, "install", "--overwrite"]
    for stage in HOOK_STAGES:
        cmd.extend(["--hook-type", stage])
    run_cmd(cmd, cwd=repo_root, env=env)

    shutil.copy2(native_pre_push, managed_pre_push)
    managed_pre_push.chmod(0o755)
    shutil.copyfile(repo_root / "scripts/git-pre-push", native_pre_push)
    native_pre_push.chmod(0o755)

    workflow_script = (repo_root / "scripts/git-workflow").read_text()
    alias_value = f"!bash -c {shlex.quote(workflow_script)} -- ship"
    run_cmd(["git", "config", "--global", "alias.ship", alias_value], cwd=repo_root, env=env)

    print(
        json.dumps(
            {
                "status": "installed",
                "repo": str(repo_root),
                "hooks_dir": str(hooks_dir),
                "stages": list(HOOK_STAGES),
                "backup_file": str(backup_file_path(git_dir)),
                "tools": tools,
            },
            indent=2,
        )
    )


def uninstall(repo_root: Path) -> None:
    env = os.environ.copy()
    env["PATH"] = f"/root/.local/bin:/root/.nvm/versions/node/v24.13.0/bin:{env.get('PATH', '')}"
    git_dir = Path(
        run_cmd(["git", "rev-parse", "--git-dir"], capture=True, cwd=repo_root, env=env).stdout.strip()
    ).resolve()
    hooks_dir = git_dir / "hooks"
    bfile = backup_file_path(git_dir)

    native_pre_push = hooks_dir / "pre-push"
    managed_pre_push = hooks_dir / "pre-push.pre-commit"
    chained_pre_push = hooks_dir / "pre-push.chained-existing"

    if managed_pre_push.exists():
        shutil.copy2(managed_pre_push, native_pre_push)
        managed_pre_push.unlink()

    pre_commit_bin = shutil.which("pre-commit", path=env["PATH"])
    if pre_commit_bin:
        cmd = [pre_commit_bin, "uninstall"]
        for stage in HOOK_STAGES:
            cmd.extend(["--hook-type", stage])
        run_cmd(cmd, check=False, cwd=repo_root, env=env)

    if chained_pre_push.exists():
        shutil.copy2(chained_pre_push, native_pre_push)
        chained_pre_push.unlink()

    if bfile.exists():
        backup = json.loads(bfile.read_text())
        run_cmd(["git", "config", "--global", "--unset-all", "alias.ship"], check=False, cwd=repo_root, env=env)
        for val in backup.get("global_alias_ship", []):
            run_cmd(["git", "config", "--global", "--add", "alias.ship", val], cwd=repo_root, env=env)
        for val in backup.get("local_hooks_path", []):
            run_cmd(["git", "config", "--local", "--add", "core.hooksPath", val], cwd=repo_root, env=env)
        for val in backup.get("global_hooks_path", []):
            run_cmd(["git", "config", "--global", "--add", "core.hooksPath", val], cwd=repo_root, env=env)
        bfile.unlink()

    print(json.dumps({"status": "uninstalled", "repo": str(repo_root)}, indent=2))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--local-bin", type=Path, default=Path("/root/.local/bin"))
    parser.add_argument("--skip-tool-install", action="store_true")
    parser.add_argument("--uninstall", action="store_true")
    args = parser.parse_args()

    repo_root = args.repo.resolve()
    if args.uninstall:
        uninstall(repo_root)
    else:
        install(repo_root, args.local_bin.resolve(), skip_tool_install=args.skip_tool_install)


if __name__ == "__main__":
    main()
