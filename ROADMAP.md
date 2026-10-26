# PKTerm Roadmap

Goal: a correct SSH PTY terminal for Android, and a base for an Agent Design Environment (ADE).
Scope decision: SSH-only. A local PTY (`/dev/ptmx`, JNI) is out of scope.

Findings come from a code read; nothing was run on a device. Verify each fix with a test.

## Tier 1: PTY and emulator correctness

1. **PTY size race.** `resizePty()` before the channel exists is dropped, then `connect()` resets the size to the initial 80x24. Re-send the real size once the channel is open. (`SshClientManager.kt`)
2. **Private `CSI >` sequences parsed as SGR.** `CSI > 4;2 m` (modifyOtherKeys) turns underline on. Only `?` is treated as private. (`AnsiParser.kt` `executeCsi`)
3. **CSI intermediate bytes** (`$`, `!`, `"`) are unsupported.
   - `CSI ? 2026 $ p` (DECRQM) leaks a literal `p` and gets no reply.
   - DECSTR (`CSI ! p`) leaks the same way.
   - XTWINOPS `CSI 14/16/18 t` is unanswered.
   - `ReportCellSize` is hard-coded to 20x10.
4. **Scroll region ignored** by IL/DL/SU/SD (`CSI L/M/S/T`), which use `rows-1`. This breaks vim splits, tmux and htop.
5. **LF and `ESC D` reset the column.** Only CR should. (`TerminalBuffer.newLine`)
6. **Wide, emoji and combining characters.** Every UTF-16 `Char` takes one cell.
   - Add wcwidth and grapheme-aware cells.
   - `TerminalStdinFlow.encodeTextWithModifiersAndCr` encodes per `Char`, so 😀 becomes `3f 3f` (`??`) instead of `f0 9f 98 80`. Iterate by code point.
7. **DEC special graphics** (`ESC ( 0`, SO/SI) are discarded. ncurses ACS boxes render as letters.
8. **Missing sequences:**
   - OSC 4/10/11/12 and 104/110-112 (set and query), which neovim, bat and delta use for theme detection.
   - DECSET 2026 (sync), 1004 (focus), 7 (autowrap), 6 (origin) and 1007.
   - IRM, HTS/TBC/CHT/CBT, REP, DECALN.
   - SGR 58/59, 21, 53 and 8.
   - SGR 2 (dim) is currently treated as "not bold".
   - Colon-form colors (`38:2::r:g:b`) are mis-parsed.
9. **Resize.**
   - No reflow, and scrollback rows are not resized.
   - Move `buffer.resize()` and `onPtyResize` out of `DrawScope` into a layout or effect.
   - Save and restore SGR and charset with the cursor.
10. **Stdin backpressure.** `DROP_OLDEST` with 512 slots can drop keystrokes. Use a suspending or unbounded queue for stdin. (`SshClientManager`, `TerminalStdinFlow`)

## Tier 2: Input and interaction (touch first, then keyboard and mouse)

Touch is the primary input on Android. Hardware keyboard and mouse are secondary and should map onto the same actions.

### Touch gestures today

- One-finger vertical pan scrolls scrollback, or sends wheel/arrow keys on the alt screen.
- Pinch zooms the font.
- Tap focuses the keyboard.
- Long-press then horizontal swipe switches tabs or opens the menu/settings (`resolveMediumHoldSwipeDestination`).
- The keybar has sticky Ctrl/Alt and long-press actions.
- No haptics were found in the UI, no fling/momentum scrolling was found, and keybar keys are 34dp (below the 48dp touch-target guideline).

### Touch-first work

- **Gesture controller:** one state machine decides whether the app or the terminal gets a touch. It reads `mouseTrackingMode` and the alt-screen flag. Today three separate `pointerInput` blocks compete (outer long-press swipe, canvas transform, canvas tap). Keep the existing pure-function style (`resolveMediumHoldSwipeDestination`) so gestures are unit-testable.
- **Selection:**
  - Double-tap selects a word and triple-tap selects a line.
  - Long-press without movement opens the context menu (see "Long-press context menu and Copy output sheet"). "Select on screen" in that menu starts selection with drag handles, a magnifier and a floating toolbar.
  - Long-press followed by a horizontal swipe keeps switching tabs. The movement threshold separates the two.
  - Consider moving tab switching to a two-finger swipe or the tab bar if the two feel ambiguous.
- **Mouse reporting by touch:** when an app enables mouse mode, tap sends a click, long-press then drag sends a drag, and two-finger pan sends the wheel. In that mode the context menu opens on a two-finger long-press, which is also the selection bypass (the touch equivalent of Shift+drag).
- **Links:** tap to open URLs, OSC 8 links and `path:line` in the editor.
- **Scrolling:**
  - Fling with momentum.
  - Scrollbar and a jump-to-bottom button when scrolled up.
  - Previous/next prompt buttons using OSC 133 marks.
  - Two-finger pan always scrolls scrollback, even in mouse mode.
- **Keybar:**
  - Hold-to-repeat for arrow keys.
  - Swipe on a key for an alternate (up on `-` gives `_`, up on Tab gives Shift+Tab).
  - Long-press for a popup of alternates.
  - A swipe-up second row for F1-F12, Home/End, PgUp/PgDn.
  - Latch and lock for Ctrl/Alt/Shift (tap latches, double-tap locks) with clear visual state.
  - Trackpad mode: drag across the keybar or space key to move the cursor with arrow keys.
  - Keys at least 48dp, or a user-selectable key size.
- **Command menu on touch:** `Ctrl+P` needs a sticky Ctrl then P. Add a direct gesture or button (for example pull-down from the top, or a floating button).
- **Agent approvals:** when OSC 7501 reports `blocked`, show large touch targets (Approve, Deny, Reply), also as notification actions.
- **System gesture conflicts:** respect Android gesture navigation (`systemGestureExclusion`, no edge swipes inside the gesture insets) and decide what Back does (for example optional Back sends Esc).
- **Haptics:** configurable key-press, selection-handle and gesture-recognized feedback.
- **Drag and drop:** drop files onto the terminal to upload over SFTP and insert the remote path. Support split-pane resize by dragging on tablets and foldables.
- **Accessibility:** the canvas has no TalkBack semantics. Expose rows and the current line, and set `contentDescription` on every control.
- **Discoverability and control:** a first-run gesture cheat sheet, and per-gesture enable/remap in Settings, following the existing keybar customization pattern.

### Long-press context menu and Copy output sheet

**Trigger.** A long-press with no movement currently does nothing; it only arms the tab swipe (`detectDragGesturesAfterLongPress`, `TerminalScreen.kt`).
- Give a haptic tick when the long-press is recognized.
- If the finger lifts without moving past the slop, open a menu anchored at the touch point.
- If it moves horizontally, keep the existing tab/menu swipe. Opening on release, not on recognition, avoids a menu flashing up and vanishing during a swipe.
- Menu items: **Copy output...**, Paste (bracketed when mode 2004 is on), Select on screen, Search scrollback.

**Copy output sheet.** A modal that shows the terminal's text for easy selection and copy.
- Build it from emulator state (primary screen plus scrollback), not from the raw-byte transcript. `scrollUpRegion` only pushes rows to scrollback when `!isAlternateBuffer`, and alt-screen writes go to a separate grid, so vim, htop, less and tmux never enter it.
- In-place redraws on the primary screen (progress bars, spinners, `docker pull`, agent CLIs that cursor-up and rewrite) collapse to their final text because the emulator overwrites cells. The existing transcript cannot do this: `stripAnsi` deletes `\r` (so `10%\r20%` becomes `10%20%`), every redraw frame is logged, and each read's trailing partial line becomes its own entry.
- If a full-screen app is active when the sheet opens, show the shell history underneath with a banner ("Full-screen app active: screen excluded"). Offer an optional one-shot "Include current screen" snapshot.
- Take a snapshot on open. Do not refresh live, because that destroys the selection (the current transcript sheet reloads every second). Show a "N new lines - Refresh" chip instead.
- Scope chips: **Last command output** (OSC 133 C to D marks), Visible screen, Last N lines, Everything. Default to the last command when marks exist.
- Selection: tap a start line and an end line (large touch targets), with Copy selected, Copy all and Copy last N. For character precision use an `AndroidView` `TextView` with `setTextIsSelectable(true)`. Compose `SelectionContainer` does not select across lazy items and is slow on 10k lines.
- Options: wrap toggle, line numbers, strip prompt, redact obvious secrets before copy. Reuse Share, Save and Export from `SessionTranscriptSheet`.

**stdin and stderr limits.**
- stdin: the remote PTY echoes typed commands, so they are already in the text. Do not record raw keystrokes: that would capture passwords, sudo prompts and tokens typed with echo off. Offer a "Commands only" filter from OSC 133 B to C instead.
- stderr: a shell PTY merges stderr into stdout, so they cannot be separated or labeled. Only exec channels without a PTY (`executeCommand`) keep them apart.

**Prerequisites in the emulator.**
1. Rows have no soft-wrap flag, so a long command or URL would copy with hard breaks at the terminal width. Add a per-row `wrapped` flag and rejoin on extraction.
2. Scrollback is capped at 3000 rows, and `currentAbsoluteRow()` (`scrollbackSize + cursorRow`) stops growing once the ring is full, so OSC 133 marks drift. Use a monotonic scrolled-rows counter, raise the cap or spill to disk.
3. Extraction should be a pure function (`extractText(buffer, scope)`). Test it by feeding bytes to `AnsiParser`: an alt-screen session leaves only shell lines, a `\r` progress bar yields its final text, a wrapped line is rejoined, and an OSC 133 scope returns the last command's output.

### Keyboard, mouse and text input

- Hardware keyboard: map Ctrl/Alt+letter, F1-F12, Shift+Tab and the numpad in `onPreviewKeyEvent`. Ctrl+C likely falls through to Compose's copy shortcut.
- Paste: wrap in `ESC[200~ ... ESC[201~` automatically when bracketed paste is on. Warn on multi-line paste when it is off.
- IME: `KeyboardType.Ascii` blocks non-Latin input. Handle composition properly, and verify swipe (glide) typing and voice typing with the sentinel field.
- Mouse: report press, release and drag for modes 1000/1002/1003 with 1006 encoding. Currently only the wheel is sent. Hardware mouse and touch should share the same code path.
- Default `TERM` to `xterm-256color`. `xterm-kitty` breaks `sudo`, `docker exec` and Alpine because the terminfo lives in `~/.terminfo`. Keep kitty as opt-in.

## Tier 3: Android and session reliability

- Auto-reconnect with backoff, using `ConnectivityManager.NetworkCallback`.
- Optional auto-attach to tmux or zellij per host (`tmux new -A -s <name>`).
- `SshKeepAliveService` is `dataSync`, which is time-limited on Android 15+. Implement `onTimeout`, or move to a suitable service type.
- Set `allowBackup=false`, or exclude the Room DB. Keystore-wrapped secrets cannot be restored on another device.
- Replace `fallbackToDestructiveMigration()` with real migrations and set `exportSchema=true`. A schema bump currently wipes hosts and keys.
- Biometric gate for keys and `FLAG_SECURE` for the terminal.
- Report exit status and signal on channel close.
- Surface the `pty-req` terminal modes (and `window-change`) in `ChannelShell` if needed.

## Tier 4: Agent Design Environment features

- **Agent status:** build on OSC 7501/133/99/9.
  - Per-session dashboard.
  - Notification actions (Approve, Deny, Reply via `RemoteInput`) that inject keystrokes.
- **Networking:**
  - Port forwarding (`-L`, `-R`, `-D`) with an in-app WebView preview of dev servers.
  - ProxyJump, agent forwarding, `~/.ssh/config` import, FIDO2 and certificate keys.
- **Prompt composer:**
  - Multi-line editor with history, templates, voice and attachments, sent as a bracketed paste.
  - Share-sheet receiver: upload over SFTP and insert the remote path.
- **Review surface:** git status, diff and hunk review via exec channels, with open-in-editor (`FedCodeEditorScreen`).
- **Navigation and replay:**
  - Split panes for tablets and foldables.
  - Searchable scrollback and OSC 133 prompt navigation.
  - asciicast record and replay.
  - Secret redaction in transcripts.
- **Device-tools bridge:** a reverse-forwarded local MCP server (clipboard, notifications, share, location) that remote agents can call.

## Tier 5: Quality and hygiene

- Optional, low priority: extract the emulator into its own module. Only worthwhile for reuse outside Android (desktop, KMP, headless replay or fuzz tools) or stricter layering.
  - Compose `Color` is not a blocker: it works in plain JVM unit tests, and `OscProtocolsTest` already runs without Robolectric.
  - The real Android coupling is `KittyGraphics.kt` (`Bitmap`, `BitmapFactory`, `android.util.Base64`).
  - Cheaper alternative: keep it in `:app` and emit ARGB `Int`s from the parser instead of `Color`.
- Add tests:
  - Golden byte-stream replay and vttest/esctest-style tests.
  - CSI, SGR, resize and stdin-encoding unit tests (43 tests exist, none for these).
  - An integration test against a Docker or in-process sshd.
- Run CI (build and tests) on push and PR. `build-apk.yml` is manual-dispatch only with tests off by default.
- Remove unused Firebase and App Check dependencies if they are not needed.
- Remove `public/assets/aistudio/*` (committed logcat dumps) and `.aistudio/` from the repo.
- Add a README.
