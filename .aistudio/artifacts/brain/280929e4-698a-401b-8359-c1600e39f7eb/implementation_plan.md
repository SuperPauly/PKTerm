# Terminal OSC Protocols Implementation Plan

## Overview
We will extend the KittySSH terminal emulator (`AnsiParser`, `TerminalBuffer`, `SessionManager`, `TerminalNotificationManager`, and `TerminalScreen`) to support all requested modern Operating System Command (OSC) specifications, integrating their status telemetry, interactive prompts, and notifications into the mobile interface.

---

## 1. Supported OSC Specifications & Wire Protocols

### 1.1 iTerm2 Status Bar & Proprietary Escape Codes (`OSC 21337`, `OSC 1337`, `OSC 9`)
- **Session Status (`OSC 21337`)**:
  - Parse `ESC ] 21337 ; status=<text> ; indicator=<color> ; status-color=<color> ; detail=<text> ST`.
  - Store live status subtitle, indicator dot color (`#RRGGBB` or `rgb:RR/GG/BB`), and detail text on the active terminal session state.
- **iTerm2 Proprietary (`OSC 1337`)**:
  - `SetUserVar=<name>=<base64_value>`: Decode and store session-scoped user variables (powering status bar chips and badges).
  - `CurrentDir=<path>` and `RemoteHost=<user>@<host>`: Update session working directory and remote host context.
  - `SetBadgeFormat=<base64_format>`: Decode badge template and interpolate `\(session.*)` and `\(user.*)` variables.
  - `SetMark`: Record a scrollback mark at the current cursor line so users can jump between marks.
  - `ClearScrollback`: Clear the terminal scrollback history buffer.
  - `CopyToClipboard=<clipboard>` / `EndCopy`: Capture streamed text into the clipboard buffer until `EndCopy` is received.
  - `ReportCellSize`: Reply with `ESC ] 1337 ; ReportCellSize=<height>;<width> ST`.
  - `StealFocus` / `RequestAttention=<value>`: Trigger visual/haptic attention indicator or bring tab into focus.
- **Progress Bar (`OSC 9;4`)**:
  - Parse `ESC ] 9 ; 4 ; <state> ; <progress> ST` (`0` = remove, `1` = normal progress 0–100%, `2` = error progress, `3` = indeterminate, `4` = paused) alongside standard `OSC 9 ; <message> ST` notifications.

### 1.2 Remote Clipboard with `OSC 52` (`Moshi / xterm OSC 52`)
- **Clipboard Write**:
  - Parse `ESC ] 52 ; <targets> ; <base64_payload> ST` (`c`, `p`, `q`, `s`, `0–7`) and decode UTF-8 text into the Android system clipboard.
- **Clipboard Clear**:
  - Clear clipboard when payload is empty or `!`.
- **Interactive Clipboard Read (`OSC 52 ; <target> ; ?`)**:
  - When a remote program queries the clipboard (`?`), display a confirmation prompt in the terminal UI before reading the Android clipboard and replying with `ESC ] 52 ; <target> ; <base64_data> ST` (or cancelling safely if declined).

### 1.3 Terminal Resume Protocol (`OSC 88`)
- **Operations (`ESC ] 88 ; <op> [; <key>=<value>]... ST`)**:
  - `arm`: Parse Base64-encoded `cmd`, optional `cwd`, `id`, `label`, and `ttl` parameters and persist the armed resume specification for the session tab.
  - `clear`: Clear the stored resume specification upon clean program exit.
  - `query`: Reply immediately with `ESC ] 88 ; supported ; v=1 ST`.
- **Interactive Resume Prompt**:
  - When reconnecting a disconnected SSH session or reopening a tab that has an armed `OSC 88` command, prompt the user with the decoded command and working directory before automatically executing the resume command.

### 1.4 FinalTerm Semantic Prompts (`OSC 133`) & Program Status Protocol (`OSC 7501` / Rex)
- **Semantic Prompts (`OSC 133`)**:
  - `133;A`: Mark prompt start and record prompt line bookmark.
  - `133;B`: Mark command input start.
  - `133;C`: Mark command execution start and record start timestamp.
  - `133;D;<exit_code>`: Mark command completion, compute execution duration, store exit code, and optionally trigger a background notification if a long-running command finishes (`duration >= 10s`).
- **Program Status (`OSC 7501` / Rex)**:
  - Parse `ESC ] 7501 ; state=<idle|working|blocked|done|error|clear> [:key=value]... ST` (`id`, `kind=permission|question|auth`, `progress=0..100`, `app`, Base64 `msg`, Base64 `title`).
  - Maintain a per-session task status registry keyed by `id` (defaulting to root task).
  - Trigger Android notifications (respecting Pop-up, Vibrate, and Sound settings) when an agent or CLI tool transitions to `blocked`, `done`, or `error`.

### 1.5 UAPI Group Hierarchical Context Tracking (`OSC 3008` / systemd)
- **Context Stack (`ESC ] 3008 ; start=<id>|<end=<id>> [;key=value]... ST`)**:
  - Maintain a hierarchical stack of active contexts per terminal session (`boot`, `container`, `vm`, `elevate`, `chpriv`, `subcontext`, `remote`, `shell`, `command`, `app`, `service`, `session`).
  - Track metadata fields (`user`, `hostname`, `cwd`, `pid`, `machineid`, `exit`, `status`) and automatically close nested subcontexts when a parent `end=<id>` arrives.
  - Visually highlight elevated (`elevate` / `root`) or container/remote contexts in the compact header bar.

### 1.6 Kitty Desktop Notification Protocol (`OSC 99`)
- **Full Metadata & Chunked Payload Support (`ESC ] 99 ; <key=val:... > ; <payload> ST`)**:
  - Support chunked transfers (`d=0` accumulate by notification ID `i=<id>`, `d=1` finalize and dispatch).
  - Support payload types `p=title`, `p=body`, `p=?` (capabilities query), `p=close` (close active notification by ID), and `p=alive`.
  - Reply to capability queries (`p=?`) with the standard Kitty notification capability response (`ESC ] 99 ; i=<id>:p=? ; ... ST`).
  - Handle urgency levels (`u=0` low, `u=1` normal, `u=2` critical), display conditions (`o=always|unfocused|invisible`), Base64 decoding (`e=1`), and report/focus actions (`a=report`, `a=focus`) sending `ESC ] 99 ; i=<id> ; <action> ST` back to the PTY when the notification is tapped or dismissed.

---

## 2. UI & UX Architecture

### 2.1 Compact Header Bar Indicators
- Display a non-intrusive status pill in the terminal top header bar showing:
  - Live `OSC 7501` / `OSC 21337` state indicator dot, app name, and progress bar (`OSC 9;4` or `OSC 7501 progress`).
  - Active `OSC 3008` context badge (e.g., `elevate/root`, `container`, or `remote` host/user) and latest `OSC 133` exit code badge.
  - Tapping the header status pill opens the `Ctrl+P` Command Menu Overlay directly to the **Live Status & Context** inspector tab.

### 2.2 `Ctrl+P` Command Menu Overlay Inspector & Controls
- Add a **Status & Context** section inside the `Ctrl+P` overlay showing:
  - Active `OSC 7501` program tasks (`working`, `blocked`, `done`, `error`) with decoded messages and one-tap clear.
  - Active `OSC 3008` hierarchical context breadcrumb tree (`shell -> elevate -> command`).
  - `OSC 21337` status details, `OSC 1337` user variables (`SetUserVar`), badge text, and scrollback marks (`SetMark` / `OSC 133;A`) with jump-to-line actions.
  - Armed `OSC 88` resume command status with manual Run / Clear buttons.
- Add Security & Notification toggles in Settings for `OSC 52` clipboard read prompts, `OSC 88` resume prompts, `OSC 7501` state notifications, and `OSC 133` long-command notifications.

---

## 3. Verification & Testing Plan
- Add unit tests covering `AnsiParser` and `OscProtocolState` for:
  - `OSC 21337` status & color parsing and `OSC 1337` (`SetUserVar`, `SetMark`, `ReportCellSize`, `CurrentDir`, `SetBadgeFormat`).
  - `OSC 52` write, clear, and `?` read query prompt handling.
  - `OSC 88` `arm`, `clear`, and `query` response generation.
  - `OSC 133` (`A/B/C/D`) semantic prompt lifecycle and `OSC 7501` state transitions (`working`, `blocked`, `done`, `error`, `clear`).
  - `OSC 3008` hierarchical context push/update/pop with nested context cleanup.
  - `OSC 99` multi-chunk assembly (`d=0`/`d=1`), capability query (`p=?`), and close/report callbacks.
- Run `compile_applet` and unit tests to verify zero build or runtime regressions.
