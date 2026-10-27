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

### OSC 8 and OSC 9 family: current state and correct behavior

Current state (`AnsiParser.executeOsc` and `handleOsc9`):
- **OSC 8:** only fires a notification when a link opens with an http(s) URI. The link is never stored on cells, never closed, and is not rendered or tappable.
- **OSC 9:** only `9;4;...` is recognized. Every other form is posted as a desktop notification with the raw text. A prompt that emits `ESC]9;9;"/home/me"ESC\` (common for Windows Terminal and ConEmu cwd tracking) raises a notification on every prompt, and `9;11;"comment"` notifies too. `9;4` with no `;` also falls through to a notification.

Dispatch rules for OSC 9:
1. If the payload is `<N>` or `<N>;<args>` with N an integer from 1 to 12, treat it as a ConEmu command. Anything else is an iTerm2-style notification (`OSC 9 ; message`).
2. Arguments may be double-quoted. Split on `;` outside quotes, strip the quotes, strip control characters and cap the length.
3. Remote output is untrusted. Give each command an allow / ask / ignore setting in Settings, following the existing OSC 52 and OSC 88 toggles.

| Sequence | Correct behavior | Default |
|---|---|---|
| `OSC 8 ; params ; URI ST` Hyperlink | Starts a link on the cells written after it. `OSC 8 ; ; ST` ends it. An `id=` param groups segments into one link. Store a per-cell link id plus an interned URI table. Keep links when rows scroll into scrollback, and reset on RIS and per screen (primary or alt). Underline link cells. Tap (48dp target) opens a confirm dialog showing the real URL, because display text can differ from the target. Allow http, https and mailto. Block file, intent, content and javascript. Cap URI length. Do not notify. | allow |
| `OSC 9 ; message` Desktop notification | Android notification, only when the app is unfocused (in-app banner when focused). Sanitize, truncate, rate-limit and dedupe so hostile output cannot spam. Respect the Pop-up, Vibrate and Sound settings. Tap focuses the originating tab. | allow |
| `9;1;ms` Sleep | Parse and clamp (ConEmu documents a maximum; verify). Never `Thread.sleep` in the parser: `processBytes` is `@Synchronized` and holds the buffer lock, so it would freeze rendering. If honored, pause the reader coroutine instead, with a visible indicator. | ignore |
| `9;2;"text"` Message box | In-app dialog (not a system dialog). Truncated text, one at a time, queued and limited. Falls back to a notification when backgrounded. | ask |
| `9;3;"text"` Tab title | Sets the tab title. Sanitized and length-capped. Empty restores the default. Share the rules with OSC 0/2. | allow |
| `9;4;state;pct` Progress | Already handled. Fix: accept `9;4` with no args, states 0-4 (remove, normal, error, indeterminate, paused), clamp 0-100, ignore pct for 0 and 3, never fall through to a notification, and clear on disconnect. | allow |
| `9;5` Wait for a key | Do not block the parser. Show a visible "Press Enter, Space or Esc to continue" banner and hold the output queue until the key, a timeout or a tap-dismiss. | ask |
| `9;6;"macro"` Run a macro | ConEmu GuiMacro has no Android equivalent. Optionally map to the app's saved macros by name, only for macros the user marked "allow remote trigger", with a confirmation. Never executes arbitrary text. | ignore |
| `9;7;"cmd"` Run a process | Never run locally. Never auto-forward to a remote exec channel: a `cat` of a hostile file would become command execution. Ignore and record "blocked" in the Status inspector. | always blocked |
| `9;8;"var"` Environment variable | ConEmu echoes a variable into the console. Ignore, and never read the app's environment. | ignore |
| `9;9;"path"` Working directory | Strip quotes, accept POSIX and Windows paths, and apply the same state update as OSC 7 (`setCurrentDir1337`, `onCwdChanged`). Display-only until validated. | allow |
| `9;10;mode` xterm emulation | The app is always xterm-compatible. Accept the documented modes as a no-op and ignore unknown values. | allow (no-op) |
| `9;11;"text"` Comment | Ignore silently: no notification and no transcript noise. | allow |
| `9;12` Prompt start | Same as `OSC 133;A` (`onOsc133PromptStart(absRow)`). Dedupe when both arrive on the same row. | allow |

Tests, in `OscProtocolsTest`:
- One test per row, plus negatives: `9;9;"/x"` and `9;11;"x"` must not notify; `9;6`, `9;7` and `9;8` change no state and spawn nothing; a quoted `;` stays inside its argument; overlong arguments are capped.
- OSC 8: open and close, `id=` grouping, a link surviving scroll into scrollback, and blocked schemes.
- `9;1` must not block `processBytes`.

Argument formats follow ConEmu's AnsiEscapeCodes page. I could not fetch it in this session, so verify the value ranges (the `9;1` maximum, the `9;10` modes, the keys `9;5` accepts) when implementing.

### OSC 7501 Program Status: current state vs the spec

Source note: `control-codes.page` and `superlogical.com` are not reachable from the sandbox I worked in. The rules below come from Ghostty's reference parser (`src/terminal/osc/parsers/program_status.zig`, which cites the spec) and psmux's `docs/program-status.md` (spec revision 0.4), plus Mitchell Hashimoto's announcement. Re-check against the live spec before implementing.

`handleOsc7501` and `update7501Task` already cover the happy path: states, per-tab records, header display and a blocked notification. The gaps:

| Spec rule | PKTerm today | Fix |
|---|---|---|
| **Support query.** Body `?` gets a reply `OSC 7501 ; ?:states=idle,working,done,blocked,error:kinds=permission,question,auth ST`, ended with the same terminator as the query and sent before the DA1 reply. | Not implemented. `?` is parsed as a state named `?` and dropped. Programs that probe first (OpenTUI sends `7501;?` at startup) conclude the terminal is unsupported and never report. | Reply from `executeOsc` through `onResponseNeeded` (the DA1 path, so ordering holds). Pass the terminator (BEL or ST) into `executeOsc`. |
| **Pairs.** `key=value` joined by `:` only. A malformed or unknown pair is skipped, the last duplicate wins, and a missing or unknown `state` discards the report. | Also splits on `;` and takes a bare token as the state. | Split on `:` only. |
| **Limits.** Any violation discards the whole report: body 4096 minus framing, key 16, `app` 32, `id` 128 (segment 32, depth 8), `title` 256 base64 or 192 decoded, `msg` 2732 base64 or 2048 decoded. | None enforced. `handleOsc` silently truncates at 8192 chars and still executes the truncated payload. | Validate before mutating state. Discard oversize 7501 instead of truncating. |
| **`msg` and `title`.** Base64 with optional padding, decoding to valid UTF-8 with no control characters. Invalid means the whole report is discarded. | `decodeBase64OrPlain` treats unpadded base64 as plain text (`UGxhbg` is shown as "UGxhbg"), accepts non-base64 as plain text, and lets ESC, tab, CR and LF through. | Strict decoder. Rejecting control characters also removes an escape-sequence injection route into notification text. |
| **`app`.** A plain name from `[A-Za-z0-9_.+-]`, not base64. A record without `app` inherits it from its nearest ancestor. | Run through the base64 decoder, so a name that happens to be valid base64 can be mangled. No charset check, no inheritance. | Plain name, validated, with inheritance. |
| **`id`.** Names joined by single `/` (`deploy/us-east` is a child of `deploy`). The root record has no id. An invalid id discards the report, because falling back to the root would make `state=clear` wipe everything. `clear` removes the addressed record and all descendants, or every record with no id. | Any string accepted. A blank id is stored under the key `"default"`, which collides with `id=default`. `clear` removes only the exact id. | Validate ids, use `""` as the root key, remove descendants on clear. |
| **`kind` and `progress`.** `kind` is read only with `blocked` and only as `permission`, `question` or `auth` (otherwise null). `progress` is read only with `working` or `blocked`, as a whole number 0-100. Out of range means indeterminate (null), not clamped. | `kind` accepted with any state and any value. `progress` goes through `toIntOrNull` (accepts `-5` and `+5`) and is clamped. | Follow the spec reads. Null progress renders as an indeterminate bar. |
| **Replace semantics.** Each report replaces its record completely. | Done: a fresh `Osc7501TaskStatus` per report. | None. |
| **Lifetime.** RIS clears all records. Soft reset and alt-screen switches keep them. `OSC 133;A` drops idle, working and blocked records. Process exit drops working and blocked records. `done` and `error` survive and stay unseen until the user looks at the tab. An identical re-report does not mark a seen result unseen. Cap the records per tab (psmux: 64, evict least recently updated). | `clearAll7501Tasks()` has no callers, so nothing is ever cleared: not on RIS, disconnect, a new prompt or viewing the tab. No cap, no seen flag. A killed agent leaves `working` in the header and the command menu forever. | Wire the lifecycle events above. Add a `seen` flag set when the tab becomes active. Add the record cap. |
| **Presentation** is up to the terminal. | Header and command menu show the primary task, ordered blocked, error, working, done, idle. | Reference order (psmux): blocked, unseen error, unseen done, working, then idle and seen results. `done` means an unseen result, so it should outrank `working`. |
| **Notifications** are not part of the protocol. | A notification on every blocked, error or done report, including identical repeats and while the tab is focused. | Notify on transitions into blocked, error or done only. Skip when the tab is focused and the app is foregrounded. Rate-limit. Use a high-importance channel for `blocked` with Approve, Deny and Reply actions (Tier 2). |
| **Multiplexers.** Programs must not wrap 7501 in tmux or Screen passthrough, because the outer terminal cannot tell panes apart or see the program exit. | Not applicable to the emulator. | Document that agents running inside a remote tmux that does not implement 7501 are invisible to the app. |

Tests, in `OscProtocolsTest`:
- `ESC]7501;?ESC\` then `ESC[c` yields the 7501 reply before the DA1 reply, and BEL-terminated queries get a BEL-terminated reply.
- Unpadded base64 decodes. ESC, LF or invalid base64 in `msg` discards the report. An oversize body is discarded, not truncated.
- An invalid id discards the report and leaves existing records untouched (including a `clear` with a bad id). `clear` with an id removes descendants. `app` inherits from the nearest ancestor.
- `kind` without `blocked` reads as null. `progress=101` reads as null. `progress` on `done` reads as null.
- Lifecycle: RIS clears all, `133;A` drops working and keeps done, disconnect drops working and blocked.
- An identical blocked report notifies once.

Also, a tab-strip badge and a cross-tab "agent inbox" (every tab's records, blocked first) are the natural use of `tasks7501` for the Agent Design Environment (Tier 4).

### DEC mode 2034 Semantic Block Query (SBQUERY)

Source: Contour's `docs/vt-extensions/semantic-block-query.md` at commit `24072f8`, read directly. It lets a program in the shell ask the terminal for structured command history as JSON. It builds on OSC 133, so it only works when the remote shell emits `A`, `B`, `C` and `D`.

- **Who the consumer is:** for PKTerm the client is a remote program (for example an agent running over SSH) that reads the reply from its own stdin. PKTerm's own UI should read the block store directly, as Contour's accessibility code does, and not go through the protocol.
- **Protocol:**
  - `CSI ? 2034 h` enables the mode and replies `ESC P > 2034 ; 1 b T1;T2;T3;T4 ESC \`. The token is four decimal parts, each 0 to 65534, from a `SecureRandom`.
  - `CSI ? 2034 l` and RIS disable it and invalidate the token.
  - `CSI ? 2034 $ p` (DECRQM) answers `CSI ? 2034 ; Ps $ y` with 1 set or 2 reset.
  - `CSI > Ps ; Pn ; T1 ; T2 ; T3 ; T4 b` queries. `Ps` 0 or omitted means 1 (last completed block), 2 is the last `Pn` completed blocks (default 1), 3 is the in-progress command. Any other `Ps` is answered `DCS > 0 b ST`.
  - Reply `ESC P > 1 b {json} ESC \` on success, `> 0 b` for mode off, no data or unknown `Ps`, `> 2 b` for a missing token, `> 3 b` for a wrong token (a part of 65535 or more also fails).
  - JSON: `{"version":1,"blocks":[{"command","prompt","output","exitCode","finished","outputLineCount"}]}`. `exitCode` is -1 when unknown, `command` is cut at 4096 bytes on a character boundary and ends in `…`, and controls such as ESC are escaped (`\u001b`) so a raw ST never appears in the payload.
  - Visibility: only blocks whose command had not started when the mode was enabled (the current prompt and later) are reported. Disabling hides everything started so far, even if the mode is enabled again. A block superseded by a newer prompt without `D` (a nested shell) is not reported.

What is missing today (nothing from this spec exists):
- DECRQM and any `$` intermediate byte (already a Tier 1 item: `CSI ? 2034 $ p` leaks a literal `p`). `executeCsi` has no `b` handler, and mode 2034 is not in the DECSET table.
- **CSI numbers overflow.** `parseCsiParams` does `currentVal * 10 + digit` with no clamp. The spec requires anything above 65535 to read as 65535, and the token check depends on it. Clamp at 65535.
- **No block store.** `ScrollbackMark` keeps only `absRow`, `label`, `exitCode` and a timestamp, capped at 100. `handleOsc133` ignores `B` and `C` rows, ignores the parameters on `C` (`cmdline_url=`, `cmdline=`), and never records where output ends. `D` without an exit code is stored as `0` (the wire needs -1), and `onOsc133CommandFinished` writes the exit code onto whatever mark is last. OSC 3008 `end=` does not finish a block. Rows drift once the ring is full (see the Tier 2 prerequisites).

Design:
1. Add a `CommandBlock` store next to the marks: `id`, prompt start row (`A`), command start (`B`), output start (`C`), output end (`D`), `cmdline`, `exitCode?`, `finished`, timestamps. Use monotonic rows (the same prerequisite as the Copy output sheet). Cap at a few hundred and drop the oldest. `D` or 3008 `end=` finishes the block.
2. Reuse the pure `extractText(buffer, rowRange)` planned for the Copy output sheet. `prompt` is the lines from `A` to the `C` row. `output` is the lines from `C` to `D`, or to the cursor row while running. `command` is the `C` cmdline, else the text typed between `B` and `C`. Rows already out of scrollback give empty strings.
3. Keep the protocol state per tab: mode flag, token, and a "visible from block id" watermark moved on enable, disable and RIS. Compare tokens in constant time.
4. Write the JSON escaper by hand (a few lines). That keeps the emulator unit-testable without Robolectric or `org.json` stubs.

Security, which matters more here than on a desktop terminal:
- Block output can include secrets that earlier commands printed. Gate the mode behind a Settings toggle like the OSC 52 and OSC 88 ones (suggest default off, or ask once per host) and show an indicator while it is enabled.
- Unauthenticated or disabled queries get only the fixed `DCS > N b ST` error, never data.
- Replies go through `onResponseNeeded` to `sendBytes`, which uses `tryEmit` on the `DROP_OLDEST` flow. A reply can be dropped under load, and the DECSET token reply is lost silently. Fix Tier 1 item 10 first, or send replies on a path that suspends.
- tmux and Screen may swallow the DCS token reply (the spec says so), so the mode is unusable inside a multiplexer that does not forward it.

Tests: DECRQM before and after enable. Token lifecycle (enable, query ok, disable, query `> 0`, re-enable gives a new token and the old one gives `> 3`). Missing token gives `> 2`, a part of 65535 or more gives `> 3`, and a 20-digit parameter does not overflow. `Ps` 0, 1, 2 with `Pn`, 3, and an unknown `Ps`. A block started before enable is never reported. A nested-shell block without `D` is not reported. `exitCode` is -1 when `D` has no code. A cmdline over 4096 bytes is cut with `…`. ESC in output is escaped in the JSON. The reply for a 100-line output is not dropped.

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
- Options: wrap toggle, line numbers, strip prompt, redact obvious secrets before copy. For OSC 8 links, offer copying the link text or the URL. Reuse Share, Save and Export from `SessionTranscriptSheet`.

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

- **Agent status:** build on OSC 7501/133/99/9 (see the OSC 7501 and DEC mode 2034 sections above).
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

### ADE Protocol Map

Goal: an **Agents** page and an **Orchestrator** page that list, monitor and control agents and sub-agents, with phone notifications while the app is backgrounded or the screen is off.

Source note: the site is not reachable from the sandbox I worked in. The OSC index was pasted by the user and is cross-checked in the next subsection; individual pages (other than the specs read earlier) were not read, so argument formats still need verifying.

| Code | Role in the ADE | State in PKTerm | Priority |
|---|---|---|---|
| **OSC 7501** Program Status | The primary agent state feed: idle, working, blocked (`kind` permission, question or auth), done, error. Hierarchical `id` (`agent/sub-agent`) maps onto the agent tree. `title`, `msg` and `progress` fill the cards. | Partial, with the gaps listed above | P0 |
| **OSC 133** A/B/C/D shell integration | Command boundaries, exit codes and durations. Drives "what did this agent run". | Partial: `B` and `C` rows and the `C` cmdline are not stored | P0 |
| **DEC 2034** SBQUERY | Structured command history as JSON, for a remote agent or script that wants it. PKTerm's own UI reads the block store directly. | Missing | P1 |
| **OSC 99** (kitty notifications) | Terminal-side notifications and capability/report handling. This is not an agent-approval protocol; do not treat its action fields as Approve, Deny or Reply without verifying their semantics. | Partial: parses queries, chunks, close and report acknowledgements, then emits notifications; Android action handling and notification update/close synchronization are not wired | P0 |
| **OSC 9, 777** | Plain notifications from tools that do not speak 7501 or 99. Dedupe against 7501 transitions. | Implemented, needs the OSC 9 fixes above | P1 |
| **OSC 9;4** | Progress for the tab strip and a progress notification. | Implemented, needs the `9;4` fixes above | P1 |
| **OSC 3008** (UAPI context) | Nested contexts (agent, tool, subshell, remote) give a second source for the tree and for `end=` exit codes. | Parsed, not shown | P1 |
| **OSC 1337** `SetUserVar`, `SetMark`, `CurrentDir` | A side channel from an agent to the app (model name, token count, branch), plus marks. | Implemented, not shown in the UI | P1 |
| **OSC 21337** (Session Status in the index) | Free-form status line per tab. It already appears in the terminal's compact status pill and command menu; also show it in the Agents card as the detail line. | Parsed and surfaced in the terminal UI; not yet shown in the Agents page | P2 |
| **OSC 7** cwd | Working directory per agent, for the Agents card and for opening files in the editor. | Implemented | P1 |
| **OSC 8** hyperlinks | Tappable PR, issue and file links in agent output, with confirmation. | Notification only; see the OSC 8 section | P1 |
| **OSC 52** clipboard | Agent copies text to the phone. Keep behind a confirmation. | Implemented | P2 |
| **OSC 88** (resume spec) | Resume banner for an interrupted session. Tie it to reconnect (Tier 3). | Implemented | P2 |
| **OSC 0/2** titles | Fallback state source: many agents show a spinner glyph in the title. Use as a weak hint only, never as truth. | Implemented | P2 |
| **DECRQM, DA1/DA2, XTVERSION** | Capability detection. Agents probe these, then decide whether to send 7501. Reply to the 7501 query before DA1. | Partial | P0 |
| **Kitty graphics / keyboard** | Inline diffs and screenshots; richer key events. Not needed for orchestration. | Implemented | P3 |

#### Agent data model

- `Agent` = one record per (tab, 7501 `id`). Fields: `tabId`, `id`, `parentId`, `app` (inherited), `state`, `kind`, `progress`, `title`, `msg`, `seen`, `updatedAt`, and `cwd`, `lastCommand` and `exitCode` from OSC 7 and 133.
- Build the tree from `/` in the id. Fall back to OSC 3008 context nesting when no ids are sent.
- Keep records in a repository (Room or in-memory with a snapshot flow), not in the per-tab emulator state, so the Agents page and the service can read them without a live canvas.
- Source priority: 7501 wins over 9/777/title heuristics. When an agent never sends 7501, show state as "unknown" plus connection liveness. Do not guess.

#### Pages

- **Agents:** a list grouped by host and tab, ordered blocked, error, working, done, idle. Each card shows state, title, `msg`, progress, app icon, age, and an unread dot for unseen done or error. Tapping opens the tab at the relevant row (OSC 133 mark). Blocked cards carry Approve, Deny and Reply buttons that inject keystrokes.
- **Orchestrator:** the tree view across all hosts. Actions: focus, send a prompt (bracketed paste), interrupt (Ctrl+C), restart, and kill (exec channel `kill` with a confirmation). Filters by host, app and state. Counters in the app bar.
- **Safety:** every action that types into a remote agent shows which host, tab and agent it targets. Do not let an agent trigger these actions itself.

#### Background and notifications

Escape codes only arrive while the SSH channel is alive, so the background story has two parts.

1. **App process alive (screen off, app backgrounded):**
   - Hold the SSH sessions in a foreground service. `dataSync` is time-limited on Android 15+: implement `onTimeout` and re-start, or use a service type that fits (check `specialUse` with the Play justification), and hold a partial wake lock only while sessions are open.
   - Request battery-optimization exemption and explain why. Handle Doze: use a network callback to reconnect, and use SSH keepalives tuned for mobile networks.
   - Route 7501 transitions to notification channels: **Needs you** (high importance, for `blocked`, with actions), **Finished** (default, for `done` and `error`), **Running** (the ongoing foreground notification summarising counts). Notify only on transitions, dedupe identical reports, rate-limit, and group by host.
   - Notification actions use `RemoteInput` for Reply and a `BroadcastReceiver` or service for Approve and Deny. Require the device to be unlocked for destructive approvals (`setAuthenticationRequired`).
2. **App process killed or connection lost (the case escape codes cannot cover):**
   - Run a small server-side relay next to the agents that watches the same signals (a wrapper that tails 7501 and OSC 133, or reads agent hooks) and pushes via FCM, ntfy or UnifiedPush. PKTerm already has Firebase dependencies that look unused.
   - Tap on a push opens the Agents page, reconnects and attaches to the tmux session. Pair this with reconnect and session resume (Tier 3).
   - Never put command output or secrets in the push payload. Send ids and a short label, and fetch details after authenticating.

#### Security

- Remote output is untrusted. Notification text, titles and `msg` are sanitized, length-capped and shown with the originating host and tab.
- Approve actions send only a fixed keystroke to the specific tab and agent that asked. Never replay text taken from the notification.
- Mode 2034 and OSC 52 reads stay behind settings toggles.
- Multiplexers: tmux drops unknown OSC unless `allow-passthrough on` is set and the sender wraps in DCS. Document this for users running agents in tmux, and consider the relay for that case.

#### Cross-check against the control-codes.page OSC index

The user pasted the OSC index. Each entry shows `n / m`, which I read as how many of the listed terminals support it (not verified). `OSC 7501` is a proposal page and not in this index. `OSC 88` is not in it either. The entries below are candidate integration ideas based on the index labels, not verified ADE protocols or product requirements; the suggested uses and priorities are provisional until each page and its security implications are checked.

`AnsiParser.executeOsc` dispatches only 0, 2, 7, 8, 9, 52, 88, 99, 133, 777, 1337, 3008, 7501 and 21337. Everything else is dropped silently.

Additions this changes or adds:

| Code (index name) | Why it matters for the ADE | Priority |
|---|---|---|
| **OSC 9999** Agent Status (1 / 1) | The index label suggests agent status, but its page was not read. Its format and relationship to OSC 7501 are unknown; investigate before deciding whether to normalize it into the same model. | Not implemented; not evaluated | TBD |
| **OSC 21337** Session Status | Already parsed. The index calls it Session Status. Confirm the fields against its page. | P1 |
| **OSC 633** VS Code Shell Integration | Command lines, exit codes and cwd from shells that integrate with VS Code, a second source for the command-block store beside OSC 133. Not implemented. | P1 |
| **OSC 133** Semantic Prompt | Index shows partial support across terminals. Implement the full set: `A` with `k=`/`redraw=` options, `B`, `C` with `cmdline`/`cmdline_url`, `D` with an optional exit code, `P` (prompt kind). Not just the four letters. | P0 |
| **OSC 5522** Clipboard by MIME Type | Potential MIME-aware clipboard interoperability. Confirm its operations, payload types and permission requirements before defining screenshot/file workflows. Not implemented. | P2 (provisional) |
| **OSC 72** Drag and Drop | Potentially relevant to file transfer; confirm what the sequence represents before tying it to the SFTP upload idea in Tier 2. Not implemented. | P3 (provisional) |
| **OSC 60/61/62** Query allowed or disallowed features | Lets agents ask which sequences the terminal honors, which fits per-feature toggles (OSC 52, 88, 9;6 and 9;7). Report only what the settings allow. Not implemented. | P2 |
| **OSC 440** Play Sound, **OSC 555** Flash Screen | Cheap attention signals. Route them through the notification channels and respect the app's Sound and Vibrate settings, with rate limiting. | P2 |
| **OSC 30, 32, 34** Konsole tab title, icon and color | Map to tab chips (Agents page badges). Same sanitization as OSC 0/2. | P2 |
| **OSC 176** Set App ID | A stable app name per tab, a possible source for the `app` field when an agent sends no 7501. | P2 |
| **OSC 701, 702** Locale and Report Version | Capability discovery. A reply to 702 gives agents a way to identify PKTerm. | P2 |
| **OSC 4, 10, 11, 12, 104, 110-112** colors | Already a Tier 1 gap. TUIs (and agents built on them) query the background to pick a theme. Reply and apply. | P1 |
| **OSC 66** Text Sizing, **7770 / 7777** font size, **776** cell size | Cell size (776) pairs with the pixel-size PTY fix. Font and text sizing sequences need the same permission rules as other remote-controlled UI. | P3 |
| **OSC 1** and **OSC 0** Icon name | Parse and ignore the icon name, so OSC 0 does not overwrite the title with icon text. | P3 |

Rule for everything above: do not add a code until its page has been read, because argument formats differ between terminals and the index only lists names.

#### Order of work

1. P0 emulator fixes: 7501 query reply and validation, lifecycle clearing, DA1 ordering, stdin backpressure (Tier 1 item 10).
2. Agent repository and model, fed by 7501 and 133.
3. Agents page, then notification channels and actions.
4. Foreground service rework for Android 15+.
5. Orchestrator page and actions.
6. Server relay and push for the killed-app case.
7. DEC 2034 and the P1 and P2 codes.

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
