# KittySSH — Android Terminal & Agentic Development Environment (ADE)

**KittySSH** is a native, hardware-accelerated Android SSH client, terminal emulator, and **Agentic Development Environment (ADE)** built with Kotlin and Jetpack Compose. Designed for engineers orchestrating remote Linux servers, cloud workstations, and autonomous CLI coding agents (`Claude Code`, `Codex`, `Gemini CLI`, `Aider`, `Cursor Agent`) from phones, foldables, and tablets.

---

## Why KittySSH?

Traditional mobile SSH clients treat your phone as a tiny 1980s VT100 glass teletype. **KittySSH** combines a zero-allocation, 60fps Kitty-compatible terminal engine with first-class **Agentic Development Environment (ADE)** telemetry so you can monitor, approve, prompt, diff, and preview remote coding agents across multiple servers at once—even when the app is in the background.

### Highlighted Capabilities

| Capability Domain | What KittySSH Delivers |
| :--- | :--- |
| **60fps Hardware Canvas** | Zero-allocation primitive cell ring buffer (`PrimitiveTerminalRow` backed by contiguous `CharArray`/`IntArray` arrays), dirty-row tracking, synchronized output (`DEC ?2026`), and logical-line reflow on screen rotation or split-pane resize. |
| **Kitty Protocols (`APC G` & `CSI u`)** | Full **Kitty Graphics Protocol** (inline PNG/RGB/RGBA, zlib decompression, placements, z-index layering, memory-capped LRU eviction) and **Kitty Keyboard Protocol** (`CSI > flags u`, push/pop stack, modifier disambiguation). |
| **Agentic Development Environment (ADE)** | Native support for **OSC 7501** Program Status, **OSC 133 / 633** Shell Integration, **OSC 3008** UAPI Context stacks, **OSC 21337** Session Status, **OSC 88** Terminal Resume, and **DEC Mode 2034** (`SBQUERY`). |
| **Cross-Host Agent Orchestration** | Dedicated **ADE Agents** dashboard and **Orchestrator Tree** view across all open tabs and hosts, sorted by attention priority (`blocked` > unseen `error` > unseen `done` > `working` > `idle`), with 48dp+ one-tap **Approve**, **Deny**, and **Reply** actions. |
| **Actionable Background Notifications** | Dedicated Android notification channels (**Needs you**, **Finished**, **Running**) with lock-screen-authenticated **Approve**, **Deny**, and inline `RemoteInput` **Reply** actions routed strictly to the originating `(sessionId, agentId)`. |
| **Multi-Line Prompt Composer & Git Review** | Compose multi-line prompts with reusable templates, history, Android Share sheet receiver, and SFTP file-drop path insertion—sent cleanly inside `DEC ?2004` bracketed paste. Inspect `git status` and unified diffs over background SSH `exec` channels without disturbing your interactive PTY. |
| **SSH Port Forwarding (`-L` / `-R`) & Dev Preview** | Manage Local (`-L`) and Remote (`-R`) port forwards with one-tap presets (`:3000`, `:5173`, `:8000`, `:8888`, `:5432`) and a locked-down in-app `127.0.0.1` web preview for forwarded dev servers. |
| **Split Panes & Scrollback Regex Search** | Side-by-side (`Split ◫`) and stacked (`Split ⊟`) multi-tab split panes for foldables and tablets, plus instant substring and regex search across the entire scrollback ring buffer and active screen. |
| **Enterprise Security & Resilience** | Android Keystore AES-256-GCM encrypted SSH keys, interactive TOFU & MITM host key fingerprint verification, optional Biometric/Device-Credential key gate, `FLAG_SECURE` recents/screenshot protection, and Android 15+ Foreground Service survival with exponential backoff auto-reconnect. |

---

## Core Terminal Emulation Engine

### 1. VT / xterm / Kitty Escape Sequence Fidelity
* **CSI & Cursor Mechanics:** Complete support for `ICH` (`CSI @`), `DCH` (`CSI P`), `ECH` (`CSI X`), `IL` (`CSI L`), `DL` (`CSI M`), `SU` (`CSI S`), `SD` (`CSI T`), `VPA` (`CSI d`), `CHA`/`HPA` (`CSI G`/`'`), `CNL`/`CPL` (`CSI E`/`F`), `REP` (`CSI b`), `DECSTBM` (`CSI r`), `DECOM` (`?6`), and `DECAWM` (`?7`) delayed-wrap state machine.
* **Rich SGR Typography & Color:** 16 ANSI colors, 256-color indexed palette, 24-bit TrueColor (`38;2;r;g;b` and colon-delimited subparameters `38:2::r:g:b`), curly/double/dotted/dashed underlines (`4:1`–`4:5`), custom underline color (`58:2::r:g:b`), overline (`53`/`55`), inverse, dim, italic, strikethrough, and DEC Special Graphics box-drawing (`ESC ( 0`).
* **Unicode & Wide-Character Correctness:** Streaming UTF-8 decoder across arbitrary SSH packet boundaries, East Asian Wide (`wcwidth == 2`) lead + spacer cell pairing, zero-width combining marks, Variation Selector-16 (`U+FE0F`), and Emoji ZWJ sequences.
* **320+ Rainglow Themes & Bundled Coding Fonts:** Instant per-tab switching across 320+ curated Rainglow color schemes and bundled Nerd Font / coding typefaces with pinch-to-zoom font scaling.

### 2. Touch Gestures, Keybar Ergonomics & Hardware Keyboards
* **Unified Gesture Controller:** Single-finger inertia fling scrollback, double-tap word selection, triple-tap line selection, draggable selection handles with floating Copy/Share bar, and seamless SGR Mouse Reporting (`?1000`/`?1002`/`?1003` + `?1006`) with two-finger local scrollback bypass.
* **One-Tap Copy Output & Secret Redaction:** Inspect an immutable snapshot of recent terminal output or the last `OSC 133` command block with an optional **"Redact Secrets"** toggle (`sk-...`, `ghp_...`, `AKIA...`, Bearer tokens, PEM private keys).
* **48dp Virtual Keybar & Spacebar Trackpad:** Tap-to-latch and double-tap-to-lock `Ctrl`, `Alt`, and `Shift` modifiers, hold-to-repeat arrow keys, vertical swipe alternates, expandable `F1`–`F12` / `Home` / `End` / `PgUp` / `PgDn` row, customizable macro keys, and horizontal/vertical spacebar drag trackpad cursor control.

---

## Agentic Development Environment (ADE) Protocol Suite

KittySSH implements a defense-in-depth parser (`TerminalOscState` + `AnsiParser`) for modern terminal and agentic protocols:

| Protocol | Wire Sequence | Role in KittySSH ADE |
| :--- | :--- | :--- |
| **OSC 7501** | `ESC ] 7501 ; state=<state>;id=<id>;... ST` | Primary agent state feed (`idle`, `working`, `blocked` with `kind=permission\|question\|auth`, `done`, `error`, `clear`). Slash-delimited IDs (`claude/sub-bash`) build the live parent-child agent hierarchy. |
| **DEC Mode 2034** | `CSI ? 2034 h / l` + `CSI ? 2034 $ p` | Status Bar Query Mode (`SBQUERY`). Advertises KittySSH's `OSC 7501` capability handshake (`OSC 7501;cap;v=1;states=...`) according to user policy (`Auto`, `Ask`, `Off`). |
| **OSC 133 / 633** | `ESC ] 133 ; A / B / C / D [;exit] ST` | FinalTerm / VS Code shell integration marks for prompt navigation (`↑`/`↓` floating buttons), command duration, exit code badges, and single-command output extraction. |
| **OSC 3008** | `ESC ] 3008 ; start=<id>;type=<type>;... ST` | UAPI Nested Context hierarchy (`agent`, `tool`, `subshell`, `remote`, `container`, ` privilege`) providing fallback context trees and exit status tracking. |
| **OSC 21337 / 1337** | `ESC ] 21337 ; status=... ST` | Live session status pill, `SetUserVar` metadata (`model`, `tokens`, `git_branch`), and current working directory tracking. |
| **OSC 88** | `ESC ] 88 ; id=<id>;cmd=<cmd>;cwd=<dir> ST` | Terminal Resume Protocol. Registers sanitised `tmux`/`zellij`/agent resume commands triggered automatically on network reconnect or via the one-tap Resume banner. |
| **ConEmu OSC 9** | `ESC ] 9 ; 1..12 ; ... ST` | Determinate/indeterminate progress bars (`9;4`), queued message dialogs (`9;2`), wait-key banners (`9;5`), remote macro triggers (`9;6`), and working directory updates (`9;9`). |
| **OSC 8 & OSC 52** | `ESC ] 8 ; params ; uri ST` / `ESC ] 52 ; c ; ... ST` | Verified clickable hyperlinks (with target URI confirmation dialog) and base64 clipboard write/read (gated behind an explicit user confirmation banner). |

---

## Integrated Developer Workflows

* **ADE Agents & Orchestrator Screens:** View every active agent and sub-agent across all connected SSH hosts. Filter by host, application, or state, and trigger targeted **Approve**, **Deny**, **Reply**, **Interrupt (`Ctrl+C`)**, **Restart**, or **Kill** actions with explicit `(host, tab, agent)` confirmation.
* **Git Review Surface:** Inspect `git status --porcelain=v1 -b` and unified diffs via background JSch `ChannelExec` channels without interrupting your interactive shell, and jump directly into the **Fed Remote Code Editor** with syntax highlighting and SFTP save.
* **SFTP Explorer & Remote Code Editor:** Browse remote filesystems, upload/download files, manage permissions, and edit remote source files in place.
* **SSH Port Forwarding & Dev Server Preview:** Forward local (`-L`) and remote (`-R`) ports on live SSH sessions and preview forwarded web apps in an integrated, localhost-restricted WebView.

---

## Building & Running Tests

### Run Unit & Golden Byte-Stream Replay Tests
```bash
gradle :app:testDebugUnitTest
```

### Assemble Debug APK
```bash
gradle :app:assembleDebug
```
