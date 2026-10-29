# KittySSH — Technical Terminal Emulation & Protocol Reference

> **Looking for the high-level feature overview?** Return to the main [**KittySSH README**](../README.md).

This document provides the deep technical specification for terminal authors, CLI/TUI engineers, and systems programmers interested in KittySSH's terminal emulation engine, zero-allocation memory layout, parser state machine, and supported **ANSI**, **DEC**, **CSI**, **SGR**, **OSC**, **DCS**, and **Kitty** protocols.

---

## Table of Contents

1. [Terminal Engine Architecture & Zero-Allocation Ring Buffer](#1-terminal-engine-architecture--zero-allocation-ring-buffer)
2. [Streaming UTF-8 & Paul Williams VT500 State Machine](#2-streaming-utf-8--paul-williams-vt500-state-machine)
3. [CSI & DEC Private Mode Reference (`DECSET` / `DECRST`)](#3-csi--dec-private-mode-reference-decset--decrst)
4. [SGR Typography, Underlines & 24-Bit TrueColor](#4-sgr-typography-underlines--24-bit-truecolor)
5. [Kitty Graphics Protocol (`APC G`)](#5-kitty-graphics-protocol-apc-g)
6. [Kitty Keyboard Protocol (`CSI u`)](#6-kitty-keyboard-protocol-csi-u)
7. [Agentic Development Environment (ADE) & OSC Protocol Suite](#7-agentic-development-environment-ade--osc-protocol-suite)
   - [OSC 7501 — Program & Agent Status Protocol (v0.4 + Key-Value)](#71-osc-7501--program--agent-status-protocol-v04--key-value)
   - [DEC Mode 2034 — Status Bar Query (`SBQUERY`) & Handshake](#72-dec-mode-2034--status-bar-query-sbquery--handshake)
   - [OSC 133 & OSC 633 — FinalTerm / VS Code Shell Integration](#73-osc-133--osc-633--finalterm--vs-code-shell-integration)
   - [OSC 3008 — UAPI Hierarchical Context Tracking](#74-osc-3008--uapi-hierarchical-context-tracking)
   - [OSC 88 — Terminal Session Resume Protocol](#75-osc-88--terminal-session-resume-protocol)
   - [OSC 9 — ConEmu / iTerm2 Progress, Alerts, Wait-Key & Macros](#76-osc-9--conemu--iterm2-progress-alerts-wait-key--macros)
   - [OSC 52 — Clipboard Read/Write & Security Gate](#77-osc-52--clipboard-readwrite--security-gate)
   - [OSC 8 — Verified Hyperlinks](#78-osc-8--verified-hyperlinks)
   - [OSC 1337 & OSC 21337 — User Vars, Badges & Session Status](#79-osc-1337--osc-21337--user-vars-badges--session-status)
   - [OSC 99 & OSC 777 — Desktop & Kitty Notifications](#710-osc-99--osc-777--desktop--kitty-notifications)
8. [SSH Transport, Reconnection Manager & Hardware Keystore](#8-ssh-transport-reconnection-manager--hardware-keystore)

---

## 1. Terminal Engine Architecture & Zero-Allocation Ring Buffer

KittySSH renders terminal output directly onto a hardware-accelerated Jetpack Compose `Canvas` backed by Android's `nativeCanvas` without allocating per-cell Kotlin objects on the hot path.

### Primitive Cell Representation (`PrimitiveTerminalRow`)
Each terminal row is backed by contiguous primitive arrays rather than boxed `TerminalCell` instances:
* **`chars: CharArray`** — Stores the primary UTF-16 code unit (or surrogate pair lead) for each column.
* **`fgColors: IntArray` / `bgColors: IntArray` / `underlineColors: IntArray`** — Packed 32-bit ARGB integers for foreground, background, and custom underline colors.
* **`packedAttrs: IntArray`** — Bit-packed cell attributes:
  * Bits `0..7`: Boolean style flags (`BOLD`, `ITALIC`, `UNDERLINE`, `STRIKETHROUGH`, `INVERSE`, `DIM`, `INVISIBLE`, `OVERLINE`).
  * Bits `8..10`: Extended underline style (`0` = None, `1` = Straight, `2` = Double, `3` = Curly, `4` = Dotted, `5` = Dashed).
  * Bits `11..12`: East Asian Wide / Emoji cell width (`1` = narrow, `2` = wide lead cell, `0` = wide trailing spacer cell).
  * Bits `16..31`: Interned hyperlink ID index (`OSC 8`).
* **`extraChars: Array<String?>?`** — Lazily allocated only when a cell contains surrogate pairs, Variation Selector-16 (`U+FE0F`), zero-width combining marks, or Emoji ZWJ sequences.

### Dirty-Row Tracking & Synchronized Output (`DEC ?2026`)
* Every row maintains a monotonic dirty flag and generation counter.
* When a TUI application emits `CSI ? 2026 h` (`BSU` — Begin Synchronized Update), `TerminalBuffer` suppresses intermediate `versionFlow` emissions to the UI renderer until `CSI ? 2026 l` (`ESU` — End Synchronized Update) or a 200ms safety watchdog expires, eliminating screen tearing during full-screen redraws in `vim`, `htop`, `lazygit`, `Claude Code`, and `OpenCode`.
* **Logical-Line Reflow:** Soft-wrapped lines (`wrapped = true`) are joined and re-wrapped when the viewport column count changes (e.g., portrait ↔ landscape rotation or split-pane toggling), while preserving the alternate screen grid (`DEC ?1049`) untouched.

---

## 2. Streaming UTF-8 & Paul Williams VT500 State Machine

`AnsiParser` implements a streaming byte-level state machine modeled on Paul Williams' DEC VT500 parser:

1. **Multi-Byte UTF-8 Reassembly:** SSH `ChannelShell` packets can split a 2-, 3-, or 4-byte UTF-8 sequence across arbitrary `read()` boundaries. `AnsiParser` buffers incomplete UTF-8 lead/continuation bytes across packet chunks without emitting replacement characters (`U+FFFD`) unless the sequence is genuinely malformed.
2. **State Transitions:**
   * `GROUND` → `ESCAPE` (`0x1B`)
   * `ESCAPE` → `CSI_ENTRY` (`[`), `OSC_STRING` (`]`), `DCS_ENTRY` (`P`), `APC_STRING` (`_`), `CHARSET_G0` (`(`), `CHARSET_G1` (`)`)
   * **C0 Controls Inside CSI:** `BEL` (`0x07`), `BS` (`0x08`), `HT` (`0x09`), `LF`/`VT`/`FF` (`0x0A`–`0x0C`), and `CR` (`0x0D`) execute immediately even when embedded mid-CSI sequence, matching `vttest` expectations.
   * **String Terminators:** All `OSC`, `DCS`, and `APC` strings accept `BEL` (`0x07`), 7-bit `ST` (`ESC \`), and 8-bit `ST` (`0x9C`), and enforce a 1 MiB payload ceiling against runaway streams.

---

## 3. CSI & DEC Private Mode Reference (`DECSET` / `DECRST`)

### Cursor, Editing & Scrolling Sequences

| Sequence | Mnemonic | Description |
| :--- | :--- | :--- |
| `CSI Ps @` | `ICH` | Insert `Ps` blank characters at cursor, shifting existing cells right. |
| `CSI Ps P` | `DCH` | Delete `Ps` characters at cursor, shifting remaining cells left. |
| `CSI Ps X` | `ECH` | Erase `Ps` characters at cursor using current background color without moving cursor. |
| `CSI Ps L` | `IL` | Insert `Ps` blank lines within active `DECSTBM` scroll region. |
| `CSI Ps M` | `DL` | Delete `Ps` lines within active `DECSTBM` scroll region. |
| `CSI Ps S` | `SU` | Scroll up `Ps` lines within scroll region. |
| `CSI Ps T` | `SD` | Scroll down `Ps` lines within scroll region. |
| `CSI Ps b` | `REP` | Repeat last printed graphic character `Ps` times (clamped to prevent DoS). |
| `CSI Pt ; Pb r` | `DECSTBM` | Set top and bottom scrolling margins (`1`-indexed). |
| `CSI Ps d` | `VPA` | Move cursor to absolute row `Ps` (respects `DECOM` origin mode). |
| `CSI Ps G` / ``CSI Ps ` `` | `CHA` / `HPA` | Move cursor to absolute column `Ps` (`1`-indexed). |
| `CSI Ps E` / `CSI Ps F` | `CNL` / `CPL` | Cursor Next Line / Cursor Preceding Line (resets column to `1`). |
| `ESC D` / `ESC M` / `ESC E` | `IND` / `RI` / `NEL` | Index (scroll up at bottom margin), Reverse Index (scroll down at top margin), Next Line. |
| `ESC 7` / `ESC 8` | `DECSC` / `DECRC` | Independent per-screen (Primary vs. Alternate) cursor, SGR, `DECAWM`, `DECOM`, and G0/G1 charset save/restore. |
| `ESC ( 0` / `ESC ( B` | `SCS` | Designate DEC Special Graphics (`0x60`–`0x7E` box drawing) or US-ASCII to G0/G1. |

### DEC Private Modes (`CSI ? Pm h` / `CSI ? Pm l` & `DECRQM` `CSI ? Pm $ p`)

| Mode | Name | Behavior in KittySSH |
| :--- | :--- | :--- |
| `?1` | `DECCKM` | Application Cursor Keys (`ESC O A..D` vs `CSI A..D`). |
| `?6` | `DECOM` | Origin Mode (cursor addressing relative to active `DECSTBM` scroll margins). |
| `?7` | `DECAWM` | Auto-Wrap Mode with standard `pendingWrap` / `xenl` delayed wrap at the right margin. |
| `?25` | `DECTCEM` | Show / hide terminal cursor. Also supports `DECSCUSR` (`CSI Ps SP q`) for Steady/Blinking Block, Underline, and Bar cursors. |
| `?47` / `?1047` / `?1049` | Alt Screen | Switches to dedicated alternate screen buffer (suppressing scrollback mutation) and saves/restores cursor state. |
| `?1000` / `?1002` / `?1003` | Mouse Tracking | Click, button-motion drag, and any-motion mouse reporting. |
| `?1004` | Focus Events | Emits `CSI I` on focus gain and `CSI O` on focus loss. |
| `?1006` | SGR Mouse | Extended coordinate mouse encoding (`CSI < Cb ; Cx ; Cy M` on press/drag, `m` on release). |
| `?2004` | Bracketed Paste | Wraps pasted clipboard text and Prompt Composer payloads in `ESC [ 200 ~ ... ESC [ 201 ~` (stripping any embedded `201~` injection sequences). |
| `?2026` | Sync Output | Buffers frame presentation between `CSI ? 2026 h` and `CSI ? 2026 l`. |
| `?2034` | `SBQUERY` | Status Bar Query Mode. Triggers capability advertisement for `OSC 7501` and responds to `DECRQM` (`CSI ? 2034 $ p` → `CSI ? 2034 ; Pm $ y`) and `DECRQSS` (`DCS $ q ? 2034 ST`). |

---

## 4. SGR Typography, Underlines & 24-Bit TrueColor

KittySSH supports both legacy semicolon-delimited SGR (`CSI ... m`) and modern ITU T.416 / Kitty colon-delimited subparameters:

* **Standard & Bright ANSI (16 colors):** `30`–`37`, `40`–`47`, `90`–`97`, `100`–`107` (mapped dynamically to the active Rainglow theme palette).
* **256-Color Indexed Palette:** `38;5;n` / `48;5;n` and `38:5:n` / `48:5:n`.
* **24-Bit TrueColor:** `38;2;r;g;b` / `48;2;r;g;b` and `38:2:cs:r:g:b` / `48:2:cs:r:g:b`.
* **Extended Underlines (`SGR 4:x`):**
  * `4:0` — No underline
  * `4:1` — Straight single underline
  * `4:2` — Double underline
  * `4:3` — Curly / wavy underline (used by LSP diagnostics and compiler errors)
  * `4:4` — Dotted underline
  * `4:5` — Dashed underline
* **Custom Underline Color (`SGR 58` / `59`):** `58;5;n`, `58;2;r;g;b`, and `58:2::r:g:b` (reset via `59`).
* **Additional Attributes:** Bold (`1`), Dim (`2`), Italic (`3`), Blink (`5`), Inverse (`7`), Hidden (`8`), Strikethrough (`9`), Overline (`53` / `55`).

---

## 5. Kitty Graphics Protocol (`APC G`)

KittySSH implements the **Kitty Graphics Protocol** (`ESC _ G <control-keys> ; <base64-payload> ESC \`) in `KittyGraphicsStore.kt`:

* **Actions (`a=`):**
  * `a=t` — Transmit image data (supports chunked multi-frame transfers via `m=1` ... `m=0`).
  * `a=T` — Transmit and immediately display at current cursor position.
  * `a=p` — Create or update an image placement (`i=<imageId>`, `p=<placementId>`).
  * `a=d` — Delete images/placements by selector (`d=a` all, `d=i` by image ID, `d=p` by placement ID, `d=c` at cursor, `d=z` by z-index).
  * `a=q` — Query support without storing permanently.
* **Formats & Compression:**
  * `f=100` (PNG), `f=24` (raw RGB), `f=32` (raw RGBA).
  * `o=z` — RFC 1950 `zlib` deflate decompression.
* **Placement Geometry & Z-Index Layering:**
  * Cell span (`c=<cols>`, `r=<rows>`), sub-cell pixel offsets (`X=`, `Y=`), source crop rectangles (`x=`, `y=`, `w=`, `h=`), cursor movement policy (`C=0` moves cursor, `C=1` leaves cursor in place), and `z=<zIndex>` (`z < 0` renders behind text; `z >= 0` renders above text).
* **Memory Safety:** Enforces a strict 32 MiB per-tab bitmap cache budget with automatic LRU eviction.

---

## 6. Kitty Keyboard Protocol (`CSI u`)

Managed by `KittyKeyboardState.kt` and `KittyProtocol.kt`:

* **Mode Stack & Queries:**
  * `CSI > flags u` / `CSI = flags ; mode u` — Set or update disambiguation flags (`1` = disambiguate escape codes, `2` = report event types, `4` = report alternate keys, `8` = report all keys as escape codes, `16` = report associated text).
  * `CSI > flags u` (Push) and `CSI < count u` (Pop) on an 8-deep per-screen mode stack (tracked independently for Primary and Alternate screens).
  * `CSI ? u` — Queries current flags, replying with `CSI ? flags u`.
* **Key Event Encoding:** Encodes functional keys, modifiers (`Shift=1`, `Alt=2`, `Ctrl=4`, `Super=8` encoded as `1 + bitmask`), and key press/repeat/release events as `CSI unicode-key-code ; modifiers:event-type u`.

---

## 7. Agentic Development Environment (ADE) & OSC Protocol Suite

All Operating System Command (`OSC`) sequences are parsed in `TerminalOscState.kt` and surfaced reactively to the UI and background notification engine.

### 7.1 `OSC 7501` — Program & Agent Status Protocol (v0.4 + Key-Value)
Tracks autonomous CLI coding agents (`Claude Code`, `Codex`, `OpenCode`, `Gemini CLI`, `Aider`) and sub-agents:
* **v0.4 Positional Wire Format:**
  `ESC ] 7501 ; <state> [ : <step> [ : <progress_0_to_100> [ : <base64_detail> [ : <base64_task_id> [ : <base64_app_name> ] ] ] ] ] ST`
* **Structured Key-Value Wire Format:**
  `ESC ] 7501 ; state=<idle|working|blocked|done|error|clear> ; id=<agent/subagent> ; app=<name> ; msg=<summary> ; kind=<permission|question|auth|generic> ; pct=<0..100> ; step=<cur/max> ST`
* **Hierarchical Agent IDs:** Slash-delimited IDs (e.g., `claude/sub-bash`) automatically construct a parent-child execution tree in the **ADE Orchestrator** and **ADE Agents** screens.
* **Reset Semantics:** `OSC 7501 ; clear` or `OSC 7501 ; reset` clears all tracked tasks for the session.

### 7.2 `DEC Mode 2034` — Status Bar Query (`SBQUERY`) & Handshake
Allows remote agents and shells to discover whether the terminal supports `OSC 7501` status rendering:
* When `CSI ? 2034 h` is received and user policy is `AUTO` (or approved via `ASK`), KittySSH replies with its capability string:
  `ESC ] 7501 ; cap ; v=1 ; states=idle,working,blocked,done,error,clear ; fields=id,app,msg,kind,pct,step ESC \`
* Supports `DECRQM` (`CSI ? 2034 $ p` → `CSI ? 2034 ; 1 $ y` when set, `2` when reset) and `DECRQSS` (`DCS $ q ? 2034 ST` → `DCS 1 $ r 1 ? 2034 h ST`).

### 7.3 `OSC 133` & `OSC 633` — FinalTerm / VS Code Shell Integration
* `OSC 133 ; A` — Prompt Start
* `OSC 133 ; B` — Command Start (user input begins)
* `OSC 133 ; C` — Command Executed (output begins)
* `OSC 133 ; D ; <exit_code>` — Command Finished with exit status
* `OSC 633 ; E ; <command_line>` — Explicit command line capture
* Powers KittySSH's floating prompt-jump buttons (`↑` / `↓`), exit-code pill badges, command duration timing, and **"Copy Last Command Output"** extraction.

### 7.4 `OSC 3008` — UAPI Hierarchical Context Tracking
Tracks nested execution contexts (`agent`, `tool`, `subshell`, `remote`, `container`, `privilege`, `session`):
* `ESC ] 3008 ; start=<context_id> ; type=<type> ; comm=<name> ; cwd=<path> ; user=<user> ; host=<host> ST`
* `ESC ] 3008 ; end=<context_id> ; status=<ok|error|canceled> ; exit=<code_int> ST`

### 7.5 `OSC 88` — Terminal Session Resume Protocol
Registers an automatic or one-tap session recovery command when a connection drops:
* `ESC ] 88 ; arm ; v=1 ; id=<session_id> ; cmd=<resume_cmd> ; cwd=<dir> ; ttl=<seconds> ; label=<title> ST`
* Also accepts shorthand `ESC ] 88 ; id=<id> ; cmd=<cmd> ; cwd=<dir> ST` and `ESC ] 88 ; clear ST`.
* Enforces strict shell-metacharacter validation so malicious control sequences cannot inject arbitrary background commands.

### 7.6 `OSC 9` — ConEmu / iTerm2 Progress, Alerts, Wait-Key & Macros
* `OSC 9 ; 1 ; <ms>` — Sleep / pause indicator banner.
* `OSC 9 ; 2 ; "<text>"` — Modal alert dialog queue.
* `OSC 9 ; 3 ; "<title>"` — Tab title override.
* `OSC 9 ; 4 ; <state> ; <progress>` — Determinate/indeterminate/error/paused progress bar (`0` = hidden, `1` = normal, `2` = error, `3` = indeterminate, `4` = paused).
* `OSC 9 ; 5` — Non-blocking "Waiting for Key" banner with one-tap **Continue** (`Enter`).
* `OSC 9 ; 6 ; "<macro>"` — Remote macro execution request (requires explicit user confirmation banner).
* `OSC 9 ; 9 ; "<cwd>"` — Working directory update.

### 7.7 `OSC 52` — Clipboard Read/Write & Security Gate
* **Write (`OSC 52 ; c ; <base64>`):** Copies decoded UTF-8 text to the Android clipboard (up to 1 MiB).
* **Read (`OSC 52 ; c ; ?`):** Never leaks clipboard contents silently. Displays an in-terminal security confirmation banner (**Allow** / **Deny**) before encoding and returning `ESC ] 52 ; c ; <base64> ESC \`.

### 7.8 `OSC 8` — Verified Hyperlinks
* `ESC ] 8 ; id=<id> ; <uri> ST <link_text> ESC ] 8 ; ; ST`
* Dotted-underline visual styling on canvas; tapping opens a target URI verification modal showing the full destination URL before launching the browser.

### 7.9 `OSC 1337` & `OSC 21337` — User Vars, Badges & Session Status
* `OSC 1337 ; SetUserVar=<key>=<base64_val>` — Populates agent metadata (`model`, `tokens`, `cost`, `git_branch`, `task`) in the ADE inspector.
* `OSC 1337 ; SetBadgeFormat=<base64_template>` — Resolves `\(session.name)`, `\(user.git_branch)`, etc.
* `OSC 1337 ; CurrentDir=<path>` & `OSC 7 ; file://host/path` — Tracks live working directory for SFTP sync and auto-reconnection restoration.
* `OSC 21337 ; status=<text> ; color=<hex>` — Custom live status pill in the terminal header.

### 7.10 `OSC 99` & `OSC 777` — Desktop & Kitty Notifications
* Full support for `OSC 777 ; notify ; <title> ; <body>` and Kitty chunked/key-value `OSC 99 ; i=<id>:d=<0|1>:p=<title|body> ; <payload>`.

---

## 8. SSH Transport, Reconnection Manager & Hardware Keystore

* **Hardware-Backed Keystore (`KeystoreManager.kt`):** Generates a non-exportable 256-bit AES-GCM master key (`KittySshMasterKey_v1`) inside the Android Keystore (`AndroidKeyStore`). All saved SSH private keys (`Ed25519`, `RSA-4096`, `ECDSA`) and passphrases are encrypted with a fresh 12-byte random IV and 128-bit GCM authentication tag before being persisted in Room.
* **Mobile Reconnection Manager (`SshReconnectionManager.kt` & `SshReconnectPolicy.kt`):**
  * Registers a `ConnectivityManager.NetworkCallback` monitoring `TRANSPORT_WIFI`, `TRANSPORT_CELLULAR`, and `TRANSPORT_ETHERNET`.
  * Distinguishes clean shell exits (`exit-status == 0` or user-initiated tab closure) from unexpected mobile drops (`ERROR` or `DISCONNECTED` with `exitCode == null`, `-1`, or non-zero).
  * Executes a **Fast Mobile Recovery** (`600ms`) on brief network blips or Wi-Fi ↔ Cellular handoffs before falling back to jittered exponential backoff (`1s` → `2s` → `4s` → `8s` → `16s` → `30s` max).
  * Automatically captures and restores the pre-disconnect working directory (`cd '<lastCwd>'`), `OSC 88` resume command, active `-L`/`-R` port forwards, and PTY window dimensions (`cols`, `rows`, `widthPx`, `heightPx`).
