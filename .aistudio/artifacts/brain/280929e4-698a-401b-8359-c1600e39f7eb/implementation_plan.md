# Implementation Plan: Terminal Stability, Gestures, Tmux/Pager Support, AI Agent Workflows, Audio/Notifications & CI Updates

## 1. Crash Fix & Persistent Background SSH Keep-Alive Service
- **Fix `IllegalStateException: FocusRequester is not initialized`**:
  - In `TerminalScreen.kt`, guard `focusRequester.requestFocus()` so it only runs when `activeTab != null` after composition (`withFrameNanos { ... }`) wrapped in `runCatching { focusRequester.requestFocus() }`.
- **Foreground SSH Keep-Alive Service (`SshKeepAliveService.kt`)**:
  - Create an Android `Service` (`SshKeepAliveService`) declared in `AndroidManifest.xml` with `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, and `POST_NOTIFICATIONS` permissions.
  - Acquire a `PowerManager.PARTIAL_WAKE_LOCK` and `WifiManager.WifiLock` (`WIFI_MODE_FULL_HIGH_PERF`) while any SSH tab is connected so sessions stay alive when the Android screen sleeps or the app is in the background.
  - Configure JSch sessions in `SshService.kt` with `session.setServerAliveInterval(15_000)` and `session.setServerAliveCountMax(20)` plus TCP keep-alive (`Socket.keepAlive = true`).

## 2. "Test Connection" Live Diagnostic Reporting
- **Fix State Emission in `SavedSessionsViewModel.kt` & `HostListScreen.kt`**:
  - Include `_isTestingConnection` and `_testConnectionMessage` directly inside the `combine(...)` flow of `SavedSessionsViewModel` so test status updates immediately recompose the dialog UI.
  - Enhance `testConnection(host, port)` to perform a real TCP + SSH protocol banner handshake (`SSH-2.0-...`), reporting connection latency in ms and remote SSH server banner (or actionable error details) in `EditSessionDialog` and `HostListScreen`.

## 3. Touch Gestures, Pinch-to-Zoom & Top Bar Cleanup
- **Remove Top-Left Font Buttons in `TerminalScreen.kt`**:
  - Remove the `-`, `<size>sp`, `+`, and `FormatSize` buttons from the top action bar in `TerminalScreen.kt` (retaining full font and size configuration in `SettingsScreen.kt` and via pinch-to-zoom).
- **Inverted Pinch-to-Zoom Gesture (`KittyHardwareCanvas.kt`)**:
  - Update the two-finger pinch gesture in `KittyHardwareCanvas.kt` so **pinching inwards** (`zoom < 1f`) **increases** the terminal font size (`fontSizeSp / zoom`) and **pinching outwards** (`zoom > 1f`) **decreases** the font size.
- **Scroll Direction Toggle (Inverse vs. Non-Inverse)**:
  - Add `invertScrollDirection: Boolean` to `TerminalTypographyConfig` / `TerminalFontManager` and expose an **Inverse / Natural vs. Standard Scrolling** toggle in `SettingsScreen.kt`.
  - Apply the direction multiplier to vertical touch scrolling in `KittyHardwareCanvas.kt` (both normal scrollback and alternate-screen wheel/arrow paging).
- **Medium-Hold & Swipe Left/Right Navigation (`TerminalScreen.kt` & `MainActivity.kt`)**:
  - Detect medium hold + horizontal drag:
    - **Swipe Left**: If there is an open terminal tab to the left (`activeIndex > 0`), switch to `tabs[activeIndex - 1]`; otherwise navigate to **Main Menu (`APP_MENU`)**.
    - **Swipe Right**: If there is an open terminal tab to the right (`activeIndex < tabs.lastIndex`), switch to `tabs[activeIndex + 1]`; otherwise navigate to **Options / Settings (`SETTINGS`)**.

## 4. Merge "SSH Key Manager" and "SSH Keys & Verification"
- **Unified Security & Keys Hub**:
  - Merge `SSH Key Manager` and `SSH Host Keys & Verification` in `AppMenuScreen.kt` and `SavedSessionsScreen.kt` into a single **SSH Keys & Host Verification** menu item.
  - Add a segmented tab header inside `KeyManagementScreen.kt` switching seamlessly between **Client Keys (Ed25519 / RSA / Import / Export)** and **Trusted Host Keys (TOFU Fingerprints & Verification)**.

## 5. `xterm-kitty` Auto-Terminfo Injection & `tmux` / `journalctl` / `batcat` Paging
- **Auto-Inject `xterm-kitty` Terminfo on Connect (`SshService.kt`)**:
  - Keep `TERM=xterm-kitty` and `COLORTERM=truecolor` on the PTY shell channel.
  - On shell startup, automatically inject a silent, zero-output POSIX one-liner that checks `infocmp xterm-kitty >/dev/null 2>&1` and, if missing on the remote server, compiles and installs the `xterm-kitty` terminfo entry into `~/.terminfo` (and falls back gracefully if `tic` is unavailable) before running any user startup command.
- **Alternate Screen, Application Cursor Keys & Pager Support (`AnsiParser.kt`, `KittyHardwareCanvas.kt`, `SessionManager.kt`)**:
  - Support DECSET `?1h` / `?1l` (Application Cursor Keys mode `DECCKM`) so `less`, `journalctl`, `batcat`, and `tmux` receive `\u001bOA`/`\u001bOB` vs `\u001b[A`/`\u001b[B` as expected.
  - When in the Alternate Screen buffer (`?1049h` / `?47h` / `?1047h` used by `journalctl`, `batcat`, `less`, `vim`, `tmux`), translate vertical touch scrolling on `KittyHardwareCanvas` into SGR mouse wheel events (when mouse tracking `?1000h`/`?1006h` is active in `tmux`) or Up/Down cursor line keys (when inside `less`/`journalctl`/`batcat`) so paging works naturally with touch.

## 6. Nerd Font Compatibility
- **Nerd Font Bundling & Vector Glyph Fallback (`TerminalFontManager.kt` & `NerdFontGlyphRenderer.kt`)**:
  - Bundle a Nerd Font-patched monospace typeface and add a dedicated `NerdFontGlyphRenderer` in `KittyHardwareCanvas.kt` covering Private Use Area (PUA) ranges: Powerline (`E0A0..E0D4`), Seti-UI (`E5FA..E6B5`), Devicons (`E700..E7C5`), FontAwesome (`F000..F2E0`), Material Design Icons (`F0001..F1AF0`), Octicons (`F400..F532`), and Codicons (`EA60..EC1E`) so prompts and tools (`batcat`, `tmux` status bars, Starship, LazyVim) render crisp icons without tofu boxes.

## 7. `Ctrl+P` Command Menu Overlay & Termius Mobile AI Agent Workflows (Points 1–5 & 8)
- **Configurable Command Menu Shortcut (Default `Ctrl+P`)**:
  - Add a configurable shortcut in `SettingsScreen.kt` (default `Ctrl+P`, also accessible from the keybar and action bar) that opens `TerminalCommandMenuOverlay.kt`.
- **Integrated Mobile AI Agent & Power-User Tools inside the Overlay**:
  1. **Paste Mode Multi-Line Composer & Voice Input**: Draft, edit, or dictate multi-line prompts/commands using Android Speech-to-Text / keyboard without premature newline execution, then send as a bracketed paste or immediate execution.
  2. **Quick Snippets, Macros & Autocomplete**: Search and run saved shell snippets, AI agent launch commands, macros, and per-host startup commands with one tap.
  3. **Tmux Session Manager & Window Controls**: Quick actions to attach/create `tmux new -A -s main`, split panes (`Ctrl+B %`, `Ctrl+B "`), switch windows (`Ctrl+B n/p`), detach (`Ctrl+B d`), and toggle copy-mode.

## 8. Terminal Notifications (OSC 9, 99, 8, 777, 52) & Device Speaker Audio (Bell & Terminal Sounds)
- **OSC Escape Sequence Parser (`AnsiParser.kt`)**:
  - Parse:
    - **OSC 9** (`ESC ] 9 ; <message> BEL/ST`) — iTerm2/ConEmu notification.
    - **OSC 99** (`ESC ] 99 ; <metadata> ; <payload> BEL/ST`) — Kitty desktop notification protocol.
    - **OSC 777** (`ESC ] 777 ; notify ; <title> ; <body> BEL/ST`) — rxvt/urxvt notification.
    - **OSC 52** (`ESC ] 52 ; c ; <base64> BEL/ST`) — Clipboard copy with optional notification feedback.
    - **OSC 8** (`ESC ] 8 ; params ; <uri> BEL/ST`) — Hyperlink detection & interactive notification/open action.
- **Configurable Notification Delivery (`TerminalNotificationManager.kt` & `SettingsScreen.kt`)**:
  - Support independent toggles for **Pop-up (Heads-up High Priority Notification)**, **Vibrate**, and **Sound** (allowing any single option or mixture of all three).
- **Device Speaker Audio Engine (`TerminalSoundPlayer.kt`)**:
  - Synthesize and play rich terminal Bell (`\u0007`) and terminal sound cues directly through the Android device speakers using `AudioTrack` with `AudioAttributes.USAGE_MEDIA` and `CONTENT_TYPE_SONIFICATION` so sounds play audibly while connected to SSH sessions.

## 9. GitHub Actions Workflow Modernization (`/.github/workflows/build-apk.yml`)
- Set workflow-level `env: FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: true` to resolve the Node.js 20 deprecation warning across actions.
- Upgrade `actions/setup-java@v4` to `actions/setup-java@v5`.
- Pin `runs-on: ubuntu-24.04` instead of `ubuntu-latest` to eliminate the Ubuntu 26 migration notice.
