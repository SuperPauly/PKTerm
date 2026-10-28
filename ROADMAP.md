# PKTerm Roadmap (Phased Execution Plan)

Goal: a correct SSH PTY terminal for Android, and a base for an Agent Design Environment (ADE).
Scope decision: SSH-only. A local PTY (`/dev/ptmx`, JNI) is out of scope.

> **Iterative Execution Rule:** Execute strictly **one Phase at a time** upon user request. Every Phase is scoped to 1–3 tightly coupled changes with a dedicated verification test checklist. After completing a Phase, update its status badge from `[PENDING]` to `[COMPLETED]` and check off its `[x]` items before stopping for the next instruction.

---

## Phase Progress Overview

| Phase | Title | Origin | Status |
|---|---|---|---|
| **Phase 1** | Stdin Backpressure, PTY Size Race & `TERM` Default | Tier 1 (#1, #10), Tier 2 | `[COMPLETED]` |
| **Phase 2** | CSI Private Prefixes (`>`), Intermediate Bytes (`$`, `!`, `"`) & 65535 Parameter Clamp | Tier 1 (#2, #3), DEC 2034 | `[COMPLETED]` |
| **Phase 3** | Cursor Movement (`LF`/`IND` vs `CR`) & Scroll Region Boundaries (`IL`/`DL`/`SU`/`SD`) | Tier 1 (#4, #5) | `[COMPLETED]` |
| **Phase 4** | DEC Special Graphics (`ESC ( 0`, `SO`/`SI`) & Extended SGR / TrueColor Colons | Tier 1 (#7, #8) | `[COMPLETED]` |
| **Phase 5** | Unicode Code-Point Stdin Encoding, `wcwidth` & Grapheme-Aware Cells | Tier 1 (#6) | `[COMPLETED]` |
| **Phase 6** | Missing DECSET Modes (`2026`, `1004`, `7`, `6`, `1007`), Tab Stops, `IRM`, `REP`, `DECALN` & OSC Color Queries | Tier 1 (#8) | `[COMPLETED]` |
| **Phase 7** | Soft-Wrap Flag, Monotonic Row Counter & Scrollback Resize / Reflow | Tier 1 (#9), Tier 2 Prereqs | `[COMPLETED]` |
| **Phase 8** | OSC 8 Hyperlinks (Per-Cell Storage, Scrollback Survival, Underline & Confirm Dialog) | Tier 1 (OSC 8) | `[COMPLETED]` |
| **Phase 9** | OSC 9 ConEmu (`9;1`–`9;12`) vs iTerm2 Notification Dispatch & Security Policies | Tier 1 (OSC 9) | `[COMPLETED]` |
| **Phase 10** | OSC 7501 Program Status v0.4 Spec Compliance & Query Reply (`7501;?`) | Tier 1 (OSC 7501) | `[COMPLETED]` |
| **Phase 11** | OSC 7501 Lifecycle Clearing (`RIS`, `133;A`, Disconnect), 64-Record Cap & Transition Notifications | Tier 1 (OSC 7501) | `[COMPLETED]` |
| **Phase 12** | Full OSC 133 (`A`/`B`/`C`/`D`/`P`) & OSC 633 `CommandBlock` Store + Pure `extractText` | Tier 1 (DEC 2034), Tier 2, Tier 4 | `[COMPLETED]` |
| **Phase 13** | DEC Mode 2034 Semantic Block Query (`SBQUERY`) Protocol & Settings Gate | Tier 1 (DEC 2034) | `[COMPLETED]` |
| **Phase 14** | Long-Press Context Menu & `Copy Output` Modal Sheet | Tier 2 | `[PENDING]` |
| **Phase 15** | Unified Touch Gesture Controller, Word/Line Selection, Fling Scroll & Mouse Reporting | Tier 2 | `[PENDING]` |
| **Phase 16** | Keybar 48dp Ergonomics, Latch/Lock Modifiers, Hold-to-Repeat, Trackpad Mode & Hardware Keys/IME | Tier 2 | `[PENDING]` |
| **Phase 17** | Android 15+ Foreground Service Timeout, Network Auto-Reconnect & Channel Exit Status | Tier 3 | `[PENDING]` |
| **Phase 18** | Room Schema Migrations (`exportSchema=true`), Backup Exclusion, Biometric Gate & `FLAG_SECURE` | Tier 3 | `[PENDING]` |
| **Phase 19** | ADE Agent Repository (`Osc7501` + `Osc133` + `Osc3008` + `Osc7`) & Cross-Tab **Agents** Screen | Tier 4 | `[PENDING]` |
| **Phase 20** | ADE Background Notifications (`Needs you`, `Finished`, `Running`) & `RemoteInput` Actions | Tier 4 | `[PENDING]` |
| **Phase 21** | ADE **Orchestrator** Tree View, Multi-Line Prompt Composer & Git Review Surface | Tier 4 | `[PENDING]` |
| **Phase 22** | Port Forwarding Preview, Split Panes, Scrollback Search, Hygiene & Golden Tests | Tier 4, Tier 5 | `[PENDING]` |

---

## Phase 1: Stdin Backpressure, PTY Size Race & `TERM` Default `[COMPLETED]`

Fixes dropped keystrokes/protocol replies, initial 80x24 PTY size overwrite on connect, and `sudo`/`docker exec` terminfo failures.

### Tasks
- [x] **Stdin backpressure (`SshClientManager.kt`, `TerminalStdinFlow.kt`):** Replace `DROP_OLDEST` with a 512-slot buffer on stdin/response channels with `Channel.UNLIMITED` (or suspending send) so fast keystrokes and large `onResponseNeeded` replies (`OSC 7501;?`, `DEC 2034` JSON) are never silently dropped.
- [x] **PTY size race (`SshClientManager.kt`):** Cache the latest requested `(cols, rows, widthPx, heightPx)` when `resizePty()` is called before the SSH `Shell` channel opens, and immediately apply/re-send the cached dimensions once `connect()` opens the PTY channel instead of resetting to 80x24.
- [x] **Default `TERM` (`SshClientManager.kt` / host settings):** Default `TERM` to `xterm-256color` (`xterm-kitty` breaks `sudo`, `docker exec`, and Alpine because its terminfo lives in `~/.terminfo`). Keep `xterm-kitty` as an opt-in per-host setting.

### Verification & Tests
- [x] Unit test: Emitting >1,000 rapid stdin chunks and protocol replies preserves 100% of bytes in order without dropping.
- [x] Unit test: Calling `resizePty(120, 40)` before `Shell` opens results in the opened PTY channel receiving `120x40` rather than `80x24`.
- [x] Unit test: Default PTY allocation requests `xterm-256color` unless `xterm-kitty` is explicitly enabled.

---

## Phase 2: CSI Private Prefixes (`>`), Intermediate Bytes (`$`, `!`, `"`) & 65535 Parameter Clamp `[COMPLETED]`

Prevents private sequences like `CSI > 4;2 m` (`modifyOtherKeys`) from corrupting SGR attributes and adds support for intermediate CSI bytes and parameter clamping.

### Tasks
- [x] **Private `CSI >` handling (`AnsiParser.kt` `executeCsi`):** Track private prefix bytes `?`, `>`, `=`, `<` distinctly so `CSI > 4;2 m` (`modifyOtherKeys`) is handled as a private sequence and never parsed as SGR underline/dim.
- [x] **CSI intermediate bytes (`$`, `!`, `"`):**
  - Collect intermediate bytes (`0x20..0x2F`) in `AnsiParser`.
  - `CSI ? Ps $ p` and `CSI Ps $ p` (`DECRQM`): Reply with `CSI ? Ps ; Pm $ y` (or `CSI Ps ; Pm $ y`) instead of leaking a literal `p`.
  - `CSI ! p` (`DECSTR` soft terminal reset): Reset SGR, scroll margins, origin mode, autowrap, and insert mode without clearing the screen or OSC 7501 tasks.
  - `CSI 14 t`, `CSI 16 t`, `CSI 18 t` (`XTWINOPS`): Reply with pixel size, dynamically tracked cell size (replacing hard-coded `20x10` `ReportCellSize`), and text area size in chars.
- [x] **CSI integer overflow clamp (`AnsiParser.kt` `parseCsiParams`):** Clamp parsed CSI integer parameters at `65535` instead of overflowing `currentVal * 10 + digit` (required by VT standards and DEC mode 2034 token validation).

### Verification & Tests
- [x] Unit test: `ESC[>4;2m` does not enable SGR underline or dim.
- [x] Unit test: `ESC[?2026$p` and `ESC[!p` do not print literal `p` to the terminal grid and `DECRQM` emits a valid `$y` response.
- [x] Unit test: A 20-digit CSI parameter clamps cleanly to `65535`.

---

## Phase 3: Cursor Movement (`LF`/`IND` vs `CR`) & Scroll Region Boundaries (`IL`/`DL`/`SU`/`SD`) `[COMPLETED]`

Fixes broken layout rendering in `vim` splits, `tmux`, and `htop`.

### Tasks
- [x] **`LF` and `ESC D` (`IND`) column preservation (`TerminalBuffer.kt` `newLine`):** Keep `cursorCol` unchanged on `LF` (`\n`), `VT`, `FF`, and `ESC D` (`IND`) unless LNM (Line Feed/New Line Mode) is explicitly enabled; only `CR` (`\r`) and `NEL` (`ESC E`) reset `cursorCol = 0`.
- [x] **Scroll region enforcement (`TerminalBuffer.kt`):** Update `IL` (`CSI L`), `DL` (`CSI M`), `SU` (`CSI S`), and `SD` (`CSI T`) to respect `[scrollTop, scrollBottom]` (`DECSTBM`) rather than hardcoding `rows - 1`, and ignore `IL`/`DL` when the cursor is outside the active scroll region.

### Verification & Tests
- [x] Unit test: Writing `"abc\ndef"` without `\r` places `'d'` at column 3 on row 1 (`cursorCol == 3`).
- [x] Unit test: Setting `DECSTBM` (`ESC[2;5r`) and executing `IL`, `DL`, `SU`, `SD` leaves row 0 and rows `>= 5` untouched.

---

## Phase 4: DEC Special Graphics (`ESC ( 0`, `SO`/`SI`) & Extended SGR / TrueColor Colons `[COMPLETED]`

Fixes `ncurses` ACS box-drawing characters rendering as ASCII letters and repairs SGR dim/underline/colon-RGB parsing.

### Tasks
- [x] **DEC Special Graphics (`AnsiParser.kt`, `TerminalBuffer.kt`):** Track `G0`/`G1` character sets (`ESC ( B`, `ESC ( 0`, `ESC ) B`, `ESC ) 0`) and active shift state (`SO` `0x0E` -> `G1`, `SI` `0x0F` -> `G0`), mapping `0x60..0x7E` in DEC Special Graphics mode to Unicode box-drawing glyphs (`─`, `│`, `┌`, `┐`, `└`, `┘`, `┼`, `◆`, etc.).
- [x] **SGR fixes (`AnsiParser.kt`, `TerminalBuffer.kt`):**
  - Separate `SGR 2` (dim/faint) from `SGR 1` (bold) so `SGR 2` dims text rather than clearing bold, and `SGR 22` resets both bold and dim.
  - Add support for `SGR 21` (double underline), `SGR 53`/`55` (overline on/off), `SGR 8`/`28` (conceal/reveal), and `SGR 58`/`59` (underline color and reset).
  - Support ITU T.416 colon-separated subparameters (`38:2::r:g:b`, `38:2:r:g:b`, `48:2::r:g:b`, `58:2::r:g:b`, `4:x` curly/dotted underline styles).

### Verification & Tests
- [x] Unit test: `ESC(0` followed by `lqk` and `ESC(B` renders `┌─┐` in the buffer cells.
- [x] Unit test: `ESC[1;2m` enables both bold and dim; `ESC[22m` clears both; `ESC[38:2::255:128:0m` sets foreground RGB `(255, 128, 0)`.

---

## Phase 5: Unicode Code-Point Stdin Encoding, `wcwidth` & Grapheme-Aware Cells `[COMPLETED]`

Fixes surrogate-pair emojis turning into `??` (`3f 3f`) on input and aligns CJK/emoji two-cell advancement on output.

### Tasks
- [x] **Code-point iteration in stdin encoder (`TerminalStdinFlow.kt`):** Update `encodeTextWithModifiersAndCr` to iterate by Unicode code point (`CharSequence.codePoints()`) instead of UTF-16 `Char` so Astral plane characters/emojis (e.g., `😀` `U+1F600`) encode as `f0 9f 98 80` instead of `3f 3f`.
- [x] **`wcwidth` & grapheme clustering (`TerminalBuffer.kt`, `AnsiParser.kt`):**
  - Implement a fast Unicode East Asian Width / emoji `wcwidth` lookup (`0` for combining marks/ZWJ/variation selectors, `2` for wide CJK/emoji, `1` for standard).
  - Append `width == 0` combining marks/ZWJ sequences onto the preceding cell's grapheme string instead of advancing `cursorCol`.
  - Advance `cursorCol` by 2 for `width == 2` characters using a trailing spacer continuation cell and handle wide-character overwrite edge cases cleanly.

### Verification & Tests
- [x] Unit test: `encodeTextWithModifiersAndCr("😀", ...)` produces `[0xF0, 0x9F, 0x98, 0x80]`.
- [x] Unit test: Writing `"中a"` places `"中"` at col 0 (width 2), spacer at col 1, and `'a'` at col 2; combining accents attach to the previous cell without shifting columns.

---

## Phase 6: Missing DECSET Modes (`2026`, `1004`, `7`, `6`, `1007`), Tab Stops, `IRM`, `REP`, `DECALN` & OSC Color Queries `[COMPLETED]`

Completes standard VT/xterm control sequences used by `neovim`, `bat`, `delta`, and modern TUIs.

### Tasks
- [x] **DECSET modes (`TerminalBuffer.kt`, `AnsiParser.kt`):**
  - `DECSET 2026` (Synchronized output): Buffer frame snapshots while mode 2026 is set (`CSI ? 2026 h` .. `CSI ? 2026 l` with safety timeout).
  - `DECSET 1004` (Focus reporting): Emit `CSI I` / `CSI O` when terminal focus changes.
  - `DECSET 7` (`DECAWM` autowrap mode), `DECSET 6` (`DECOM` origin mode relative to `scrollTop`), and `DECSET 1007` (Alternate scroll mode).
- [x] **Tab stops & editing sequences:** Implement `HTS` (`ESC H`), `TBC` (`CSI g`), `CHT` (`CSI I`), `CBT` (`CSI Z`), `IRM` (Mode 4 insert mode), `REP` (`CSI b` repeat preceding graphic character), and `DECALN` (`ESC # 8` screen alignment pattern of `'E'`).
- [x] **OSC 4/10/11/12 & 104/110/111/112 color queries/sets (`AnsiParser.kt`):** Reply to `?` queries with `rgb:rrrr/gggg/bbbb` for current foreground (`10`), background (`11`), cursor (`12`), and palette indices (`4;c`), and support dynamic color overrides and resets (`104`, `110`, `111`, `112`).

### Verification & Tests
- [x] Unit test: `ESC]11;?ESC\` emits `ESC]11;rgb:....ESC\` via `onResponseNeeded`.
- [x] Unit test: `ESC[65;3b` (`A` followed by `CSI 3 b`) produces `"AAAA"`; `DECAWM` off keeps writes at `cols - 1` without wrapping.

---

## Phase 7: Soft-Wrap Flag, Monotonic Row Counter & Scrollback Resize / Reflow `[COMPLETED]`

Fixes resize out of `DrawScope`, adds line reflow on column changes, and builds the monotonic row foundation for `OSC 133`, `DEC 2034`, and the `Copy output` sheet.

### Tasks
- [x] **Per-row `wrapped` flag & monotonic row counter (`TerminalBuffer.kt`):**
  - Track `wrapped: Boolean` on every screen and scrollback row (set `true` only on automatic wrap at right margin, `false` on explicit `CR`/`LF`).
  - Add a monotonic `totalScrolledRows: Long` counter so `currentAbsoluteRow()` never saturates or drifts once `scrollback` reaches its 3,000-row cap.
- [x] **Cursor save/restore (`DECSC`/`DECRC` `ESC 7`/`8`, `CSI s`/`u`):** Save and restore SGR attributes, active charset (`G0`/`G1`), origin mode (`DECOM`), and pending wrap state along with cursor `(row, col)`.
- [x] **Reflow & UI layout trigger (`TerminalBuffer.kt`, `KittyHardwareCanvas.kt`):**
  - Move `buffer.resize()` and `onPtyResize` out of `Canvas` `DrawScope` into `Modifier.onSizeChanged` / `LaunchedEffect`.
  - Reflow soft-wrapped primary screen and scrollback rows when `cols` changes.

### Verification & Tests
- [x] Unit test: Soft-wrapping an 80-char line across two 40-col rows sets `wrapped = true` on row 0 and re-joins into a single 80-col line when resized to 80 cols.
- [x] Unit test: `currentAbsoluteRow()` continues incrementing monotonically after >3,500 lines scroll into a 3,000-line scrollback ring.

---

## Phase 8: OSC 8 Hyperlinks (Per-Cell Storage, Scrollback Survival, Underline & Confirm Dialog) `[COMPLETED]`

Replaces the legacy OSC 8 notification behavior with real per-cell tappable hyperlinks and scheme validation.

### Specification Reference
| Sequence | Correct behavior | Default |
|---|---|---|
| `OSC 8 ; params ; URI ST` Hyperlink | Starts a link on the cells written after it. `OSC 8 ; ; ST` ends it. An `id=` param groups segments into one link. Store a per-cell link id plus an interned URI table. Keep links when rows scroll into scrollback, and reset on RIS and per screen (primary or alt). Underline link cells. Tap (48dp target) opens a confirm dialog showing the real URL, because display text can differ from the target. Allow `http`, `https` and `mailto`. Block `file`, `intent`, `content` and `javascript`. Cap URI length. Do not notify. | allow |

### Tasks
- [x] **Interned link table & cell storage (`TerminalBuffer.kt`, `AnsiParser.kt`):**
  - Parse `OSC 8 ; params ; URI ST` (supporting `id=` grouping) and `OSC 8 ; ; ST` (close link).
  - Validate scheme (`http`, `https`, `mailto` only; block `file`, `intent`, `content`, `javascript`; cap URI length at 2,048 chars).
  - Store `hyperlinkId: Int` on cells and retain referenced URIs when rows scroll into scrollback; clear on `RIS` and separate primary vs. alternate screen active link state.
  - Remove the desktop notification on OSC 8 open.
- [x] **Rendering & Tap Confirmation (`KittyHardwareCanvas.kt`, `TerminalScreen.kt`):**
  - Render dashed/dotted underline on cells with `hyperlinkId != 0`.
  - On tap, open a confirmation dialog displaying both the visible text and the full target URI before opening via `Intent.ACTION_VIEW`.

### Verification & Tests
- [x] Unit test (`OscProtocolsTest`): `OSC 8` open and close assigns link IDs to written cells and stops after `OSC 8 ; ; ST`, preserves `id=` grouping, survives scrolling into scrollback, blocks `javascript:` / `file:` / `intent:` schemes, and emits zero notifications.

---

## Phase 9: OSC 9 ConEmu (`9;1`–`9;12`) vs iTerm2 Notification Dispatch & Security Policies `[COMPLETED]`

Fixes false notifications on `OSC 9;9` (cwd) and `OSC 9;11` (comment) and implements full ConEmu `9;1..9;12` dispatch with user security settings.

### Specification Reference
Dispatch rules for OSC 9:
1. If the payload is `<N>` or `<N>;<args>` with `N` an integer from 1 to 12, treat it as a ConEmu command. Anything else is an iTerm2-style notification (`OSC 9 ; message`).
2. Arguments may be double-quoted. Split on `;` outside quotes, strip the quotes, strip control characters and cap the length.
3. Remote output is untrusted. Give each command an allow / ask / ignore setting in Settings, following the existing OSC 52 and OSC 88 toggles.

| Sequence | Correct behavior | Default |
|---|---|---|
| `OSC 9 ; message` Desktop notification | Android notification, only when the app is unfocused (in-app banner when focused). Sanitize, truncate, rate-limit and dedupe so hostile output cannot spam. Respect the Pop-up, Vibrate and Sound settings. Tap focuses the originating tab. | allow |
| `9;1;ms` Sleep | Parse and clamp (0..10000 ms). Never `Thread.sleep` in the parser: `processBytes` is `@Synchronized` and holds the buffer lock, so it would freeze rendering. If honored, pause the reader coroutine instead, with a visible indicator. | ignore |
| `9;2;"text"` Message box | In-app dialog (not a system dialog). Truncated text, one at a time, queued and limited. Falls back to a notification when backgrounded. | ask |
| `9;3;"text"` Tab title | Sets the tab title. Sanitized and length-capped. Empty restores the default. Share the rules with OSC 0/2. | allow |
| `9;4;state;pct` Progress | Accept `9;4` with no args, states 0-4 (remove, normal, error, indeterminate, paused), clamp 0-100, ignore pct for 0 and 3, never fall through to a notification, and clear on disconnect. | allow |
| `9;5` Wait for a key | Do not block the parser. Show a visible "Press Enter, Space or Esc to continue" banner and hold the output queue until the key, a timeout or a tap-dismiss. | ask |
| `9;6;"macro"` Run a macro | Map to the app's saved macros by name, only for macros the user marked "allow remote trigger", with a confirmation. Never executes arbitrary text. | ignore |
| `9;7;"cmd"` Run a process | Never run locally. Never auto-forward to a remote exec channel. Ignore and record "blocked" in the Status inspector. | always blocked |
| `9;8;"var"` Environment variable | Ignore, and never read the app's environment. | ignore |
| `9;9;"path"` Working directory | Strip quotes, accept POSIX and Windows paths, and apply the same state update as OSC 7 (`setCurrentDir1337`, `onCwdChanged`). Display-only until validated. | allow |
| `9;10;mode` xterm emulation | Accept the documented modes as a no-op and ignore unknown values. | allow (no-op) |
| `9;11;"text"` Comment | Ignore silently: no notification and no transcript noise. | allow |
| `9;12` Prompt start | Same as `OSC 133;A` (`onOsc133PromptStart(absRow)`). Dedupe when both arrive on the same row. | allow |

### Tasks
- [x] **Quote-aware OSC 9 parser (`AnsiParser.kt`, `TerminalOscState.kt`):** Implement quote-aware `;` splitting, control-character stripping, length capping, and `1..12` ConEmu subcommand routing vs. iTerm2 notification fallback.
- [x] **Subcommand handlers & Settings policies:** Implement `9;1` through `9;12` according to the table above, including `9;4` no-arg reset, `9;9` CWD tracking without notifications, `9;11` silent comment, `9;12` deduplicated prompt start, and `9;7` permanent block recording.

### Verification & Tests
- [x] Unit tests (`OscProtocolsTest`): One test per table row (`9;1` through `9;12` + `OSC 9 ; msg`), plus negatives: `9;9;"/x"`, `9;4` (no args), and `9;11;"x"` must never trigger notifications; `9;6`, `9;7`, and `9;8` spawn nothing; quoted `;` stays inside its argument; overlong arguments are capped; `9;1` never blocks `processBytes`.

---

## Phase 10: OSC 7501 Program Status v0.4 Spec Compliance & Query Reply (`7501;?`) `[COMPLETED]`

Brings `handleOsc7501` into full compliance with OSC 7501 spec revision 0.4 (`program_status.zig` / `psmux`).

### Specification Reference
| Spec rule | Fix |
|---|---|
| **Support query (`?`).** Body `?` gets reply `OSC 7501 ; ?:states=idle,working,done,blocked,error:kinds=permission,question,auth ST`, ended with the same terminator (BEL or ST) as the query and sent before the DA1 reply. | Reply from `executeOsc` through `onResponseNeeded` (the DA1 path, so ordering holds). Pass the terminator (BEL or ST) into `executeOsc`. |
| **Pairs.** `key=value` joined by `:` only. A malformed or unknown pair is skipped, the last duplicate wins, and a missing or unknown `state` discards the report. | Split on `:` only (do not split on `;` or accept a bare token as state). |
| **Limits.** Any violation discards the whole report: body 4096 minus framing, key 16, `app` 32, `id` 128 (segment 32, depth 8), `title` 256 base64 or 192 decoded, `msg` 2732 base64 or 2048 decoded. | Validate before mutating state. Discard oversize 7501 instead of truncating. |
| **`msg` and `title`.** Base64 with optional padding, decoding to valid UTF-8 with no control characters. Invalid means the whole report is discarded. | Strict base64 decoder (with optional `=` padding) + UTF-8 and control-char check (`< 0x20` or `0x7F..0x9F` rejected). |
| **`app`.** Plain name from `[A-Za-z0-9_.+-]`, not base64. A record without `app` inherits it from its nearest ancestor. | Validate plain charset and resolve ancestor `app` inheritance across `/` segments. |
| **`id`.** Names from `[A-Za-z0-9_.+-]` joined by single `/` (`deploy/us-east` is a child of `deploy`). The root record has no id (`""`). An invalid id discards the report. `clear` removes the addressed record and all descendants, or every record when `id` is empty. | Validate ids, use `""` as root key, remove descendants on `state=clear`. |
| **`kind` and `progress`.** `kind` is read only with `blocked` and only as `permission`, `question` or `auth` (otherwise null). `progress` is read only with `working` or `blocked`, as an unsigned whole number `0..100` (`[0-9]+` only, rejecting `+5`/`-5`). Out of range means `null` (indeterminate), not clamped. | Follow strict spec reads. |

### Tasks
- [x] **Terminator-preserving query reply (`AnsiParser.kt`):** Pass the OSC terminator (`\u0007` vs `\u001b\\`) into `executeOsc` and reply to `OSC 7501 ; ?` via `onResponseNeeded` before subsequent `DA1` (`ESC[c`) replies.
- [x] **Strict v0.4 parser & validator (`AnsiParser.kt`, `TerminalOscState.kt`):** Enforce body/field limits, `:`-only splitting, strict padded/unpadded Base64 decoding with control-character rejection for `title`/`msg`, plain `[A-Za-z0-9_.+-]` validation + ancestor inheritance for `app`, hierarchical `/` `id` validation with `""` root key and descendant clearing on `state=clear`, and strict `kind`/`progress` rules.

### Verification & Tests
- [x] Unit tests (`OscProtocolsTest`):
  - `ESC]7501;?ESC\` then `ESC[c` yields the 7501 reply before the DA1 reply, and BEL-terminated queries get a BEL-terminated reply.
  - Unpadded base64 (`UGxhbg`) decodes to `"Plan"`. ESC, LF, or invalid base64 in `msg` discards the report. Oversize body (>4096) is discarded, not truncated.
  - Invalid `id` discards the report and leaves existing records untouched (including `state=clear` with a bad `id`). `state=clear` with `id=deploy` removes `deploy` and `deploy/us-east`. `app` inherits from the nearest ancestor.
  - `kind` without `blocked` reads as `null`. `progress=101`, `progress=+5`, or `progress` on `done` reads as `null`.

---

## Phase 11: OSC 7501 Lifecycle Clearing (`RIS`, `133;A`, Disconnect), 64-Record Cap & Transition Notifications `[COMPLETED]`

Wires the lifecycle state machine, record eviction, priority ordering, and deduplicated transition notifications for OSC 7501.

### Specification Reference
- **Lifetime:** `RIS` clears all records. Soft reset (`DECSTR`) and alt-screen switches keep them. `OSC 133;A` (and `OSC 9;12`) drops `idle`, `working`, and `blocked` records. Process exit / SSH disconnect drops `working` and `blocked` records. `done` and `error` survive and stay `seen = false` until the user views the tab. An identical re-report does not mark a seen result unseen. Cap records per tab at 64 (evicting least recently updated).
- **Presentation priority:** `blocked`, unseen `error`, unseen `done`, `working`, then `idle` and seen results.
- **Notifications:** Notify only on state transitions into `blocked`, `error`, or `done`. Skip system notifications when the originating tab is focused and the app is foregrounded. Rate-limit.

### Tasks
- [x] **Lifecycle hooks (`TerminalBuffer.kt`, `TerminalOscState.kt`, `SshClientManager.kt`):**
  - Call `clearAll7501Tasks()` on `RIS` (`ESC c`), but preserve tasks on `DECSTR` (`CSI ! p`) and alt-screen switches.
  - On `OSC 133;A` / `OSC 9;12`, remove `idle`, `working`, and `blocked` records while keeping `done` and `error`.
  - On SSH session disconnect / channel close, remove `working` and `blocked` records.
- [x] **`seen` flag, 64-record LRU cap & priority ordering (`TerminalOscState.kt`):**
  - Add `seen: Boolean` to `Osc7501TaskStatus` (preserved when an identical report arrives; marked `true` when the tab is viewed).
  - Cap `tasks7501` at 64 records per tab, evicting the oldest `updatedAt` entry.
  - Order primary task selection as: `blocked` > unseen `error` > unseen `done` > `working` > `idle` / seen `done` & `error`.
- [x] **Transition-only notifications (`AnsiParser.kt`, `OscNotificationMonitorService.kt`):** Only emit a notification when a record's `(state, kind, title, msg)` transitions into `blocked`, `error`, or `done`, suppressing duplicates.

### Verification & Tests
- [x] Unit tests (`OscProtocolsTest`):
  - Lifecycle: `RIS` clears all; `OSC 133;A` drops `working`/`blocked`/`idle` and keeps `done`/`error`; disconnect drops `working` and `blocked`.
  - Inserting 70 distinct `id` records caps `tasks7501` at 64 by evicting the oldest.
  - Repeating an identical `state=blocked` report notifies only once.
  - Unseen `done` outranks `working` in primary task selection until marked `seen`.

---

## Phase 12: Full OSC 133 (`A`/`B`/`C`/`D`/`P`) & OSC 633 `CommandBlock` Store + Pure `extractText` `[COMPLETED]`

Builds the structured command-block store and pure emulator text extraction needed by both DEC Mode 2034 (`SBQUERY`) and the `Copy output` sheet.

### Tasks
- [x] **Structured `CommandBlock` store (`TerminalOscState.kt`, `AnsiParser.kt`):**
  - Model `CommandBlock(id, promptStartRow, commandStartRow, outputStartRow, outputEndRow, cmdline, exitCode, finished, promptKind, startTime, endTime)` using monotonic rows from Phase 7, capped at 256 blocks.
  - Parse full `OSC 133`: `A` (with `k=`/`redraw=`), `B` (command start), `C` (output start, decoding `cmdline=` and percent-encoded `cmdline_url=`), `D` (command finished, storing `null` / `-1` when no exit code is given rather than `0`), and `P` (prompt kind).
  - Also finish blocks on `OSC 3008` `end=` and support `OSC 633` (VS Code shell integration `A`/`B`/`C`/`D`/`E`/`P`) as a second source.
  - Mark blocks superseded by a nested prompt (`A` arriving before `D`) so nested incomplete blocks are flagged.
- [x] **Pure `extractText` function (`TerminalTextExtractor.kt`):**
  - Implement `extractText(buffer, scope, options)` reading from primary screen + scrollback (joining soft-wrapped rows from Phase 7).
  - Support scopes: `LastCommandOutput` (`C` to `D`), `CommandsOnly` (`B` to `C`), `VisibleScreen`, `LastNLines(n)`, `RowRange(startAbsRow, endAbsRow)`, and `Everything`.

### Verification & Tests
- [x] Unit tests:
  - Feeding `OSC 133;A`, prompt, `133;B`, typed command, `133;C;cmdline_url=...`, output with `\r` progress overwrite, and `133;D` (no code) records `exitCode = null` (`-1` on wire) and extracts only the final overwritten output line.
  - Alt-screen (`CSI ? 1049 h` .. `CSI ? 1049 l`) output never contaminates primary scrollback extraction.
  - Soft-wrapped lines rejoin without hard newlines.

---

## Phase 13: DEC Mode 2034 Semantic Block Query (`SBQUERY`) Protocol & Settings Gate `[COMPLETED]`

Implements Contour's `DEC Mode 2034` (`SBQUERY`) so remote agents/tools over SSH can query structured command history when permitted by the user.

### Specification Reference
- **Protocol:**
  - `CSI ? 2034 h` enables the mode and replies `ESC P > 2034 ; 1 b T1;T2;T3;T4 ESC \`. The token is four decimal parts, each `0..65534`, from `SecureRandom`.
  - `CSI ? 2034 l` and `RIS` disable it and invalidate the token.
  - `CSI ? 2034 $ p` (`DECRQM`) answers `CSI ? 2034 ; Ps $ y` with `1` (set) or `2` (reset).
  - `CSI > Ps ; Pn ; T1 ; T2 ; T3 ; T4 b` queries: `Ps` `0` or omitted means `1` (last completed block), `2` is the last `Pn` completed blocks (default 1), `3` is the in-progress command. Any other `Ps` is answered `DCS > 0 b ST`.
  - Reply `ESC P > 1 b {json} ESC \` on success, `> 0 b` for mode off, no data, or unknown `Ps`, `> 2 b` for a missing token, `> 3 b` for a wrong token (any part `>= 65535` also fails with `> 3 b`).
  - JSON format: `{"version":1,"blocks":[{"command","prompt","output","exitCode","finished","outputLineCount"}]}`. `exitCode` is `-1` when unknown, `command` is truncated at 4096 UTF-8 bytes on a character boundary ending in `…`, and control chars like `ESC` are escaped (`\u001b`) so raw `ST` never appears in the payload.
  - Visibility watermark: only blocks whose command had not started when the mode was enabled (the current prompt and later) are reported. Disabling hides everything started so far, even if re-enabled. Blocks superseded by a newer prompt without `D` (nested shell) are excluded.

### Tasks
- [x] **Mode 2034 state, `SecureRandom` token & constant-time check (`TerminalOscState.kt`, `AnsiParser.kt`):**
  - Handle `CSI ? 2034 h/l`, `CSI ? 2034 $ p`, `RIS`, and `CSI > ... b`.
  - Maintain per-tab `sbqueryEnabled`, 4-part token (`0..65534`), and `visibleFromBlockId` watermark.
  - Write a pure-Kotlin JSON serializer/escaper (no Android framework/Robolectric needed) that escapes control characters (`\u0000`–`\u001f`) and caps `command` at 4096 UTF-8 bytes with `…`.
- [x] **Security gate & UI indicator (`Settings`, `TerminalScreen.kt`):** Gate DEC mode 2034 behind a Settings toggle (default `off` / `ask`) and show a visible status indicator while enabled.

### Verification & Tests
- [x] Unit tests (`OscProtocolsTest`):
  - `DECRQM` before and after enable (`2` vs `1`).
  - Token lifecycle: enable -> query `> 1 b {json}` -> disable -> query `> 0 b` -> re-enable issues new token and old token returns `> 3 b`.
  - Missing token returns `> 2 b`; token part `>= 65535` returns `> 3 b`; 20-digit parameter clamps to `65535` and returns `> 3 b`.
  - `Ps` `0`, `1`, `2` with `Pn`, `3` (in-progress), and unknown `Ps` (`> 0 b`).
  - Watermark & nested shells: blocks started before enable or superseded without `D` are never reported; `D` with no code serializes `"exitCode":-1`; >4096-byte command ends with `…`; `ESC` in output is escaped as `\u001b`.

---

## Phase 14: Long-Press Context Menu & `Copy Output` Modal Sheet `[COMPLETED]`

Replaces the raw-byte transcript copy workflow with an emulator-backed `Copy output` modal sheet and a release-triggered long-press menu.

### Tasks
- [x] **Long-press context menu (`TerminalScreen.kt`):**
  - Emit a haptic tick when a long-press is recognized.
  - If the finger lifts without exceeding drag slop, open a contextual popup menu at the touch point (`Copy output...`, `Paste` with automatic bracketed paste when mode 2004 is on, `Select on screen`, `Search scrollback`).
  - If the finger drags horizontally past slop, preserve the existing tab/menu swipe without flashing the popup menu.
- [x] **`Copy output` modal sheet (`CopyOutputSheet.kt`):**
  - Take an immutable snapshot from `TerminalTextExtractor` on open (never auto-reload every second; show an `"N new lines - Refresh"` chip when new output arrives).
  - Show a banner when alternate screen is active (`"Full-screen app active: screen excluded"`) with an optional `"Include current screen"` toggle.
  - Scope chips: `Last command output` (default when OSC 133 marks exist), `Commands only` (`B`..`C`), `Visible screen`, `Last N lines`, `Everything`.
  - Provide tap-start-line / tap-end-line range selection plus an `AndroidView` selectable `TextView` (`setTextIsSelectable(true)`) for fast character selection on 10k+ lines, wrap toggle, line numbers, prompt stripping, secret redaction toggle, and OSC 8 link text vs. URL copy.

### Verification & Tests
- [x] Unit test: Gesture state helper distinguishes stationary long-press release (opens menu) from long-press horizontal drag (switches tab).
- [x] Unit test: Secret redaction filter masks Bearer tokens, API keys, and PEM blocks in extracted text snapshots.

---

## Phase 15: Unified Touch Gesture Controller, Word/Line Selection, Fling Scroll & Mouse Reporting `[COMPLETED]`

Unifies the competing `pointerInput` blocks into a single state machine with fling scrollback, on-canvas selection handles, and touch mouse reporting.

### Tasks
- [x] **Single gesture controller (`TerminalGestureController.kt`, `KittyHardwareCanvas.kt`):**
  - Consolidate the three competing `pointerInput` blocks into a deterministic gesture state machine aware of `mouseTrackingMode` (`1000`/`1002`/`1003` + `1006` SGR encoding) and `isAlternateBuffer`.
  - Support double-tap (select word), triple-tap (select line), and `"Select on screen"` mode with draggable start/end handles and floating copy/share action bar.
- [x] **Fling momentum scrolling & navigation overlays (`TerminalScreen.kt`):**
  - Add decay fling animation for vertical scrollback pan, a scrollbar indicator, a floating `"Jump to bottom"` pill when scrolled up, and previous/next prompt jump buttons using `CommandBlock` (`OSC 133`) marks.
  - Ensure two-finger vertical pan always scrolls scrollback even when mouse reporting mode is active, and two-finger long-press opens the context menu / selection bypass in mouse mode.
  - Respect Android `systemGestureExclusion` insets near screen edges.

### Verification & Tests
- [x] Unit tests:
  - Gesture routing in normal mode vs. mouse mode `1000`/`1002`/`1006` (tap emits SGR mouse press/release `\u001b[<0;col;rowM` / `m`; two-finger scroll bypasses mouse reporting to scroll local scrollback).
  - Word and line boundary selection extraction on normal and wide-character rows.

---

## Phase 16: Keybar 48dp Ergonomics, Latch/Lock Modifiers, Hold-to-Repeat, Trackpad Mode & Hardware Keys/IME `[COMPLETED]`

Upgrades the virtual keybar to Material 3 48dp touch targets with modifier latching, key repeat, spacebar trackpad cursor control, and full hardware keyboard/IME support.

### Tasks
- [x] **Keybar ergonomics (`TerminalScreen.kt` / keybar component):**
  - Enforce a minimum `48.dp` touch target height (or user-selectable compact/comfortable height).
  - Implement tap-to-latch / double-tap-to-lock for `Ctrl`, `Alt`, and `Shift` with distinct visual badges.
  - Add hold-to-repeat for arrow keys, vertical swipe alternates on keys (e.g., swipe up on `-` -> `_`, swipe up on `Tab` -> `Shift+Tab` `ESC[Z`), and an expandable/swipe-up row for `F1`–`F12`, `Home`/`End`, `PgUp`/`PgDn`.
  - Add trackpad cursor mode: horizontal/vertical drag across the spacebar or keybar emits rate-controlled arrow keys.
- [x] **Hardware keyboard & IME composition (`TerminalScreen.kt`):**
  - Intercept `Ctrl+letter` (including `Ctrl+C`), `Alt+letter`, `F1`–`F12`, `Shift+Tab`, and numpad keys in `onPreviewKeyEvent`.
  - Support non-Latin IME composition, glide/swipe typing, and voice dictation without restricting input to `KeyboardType.Ascii`, and warn before multi-line paste when bracketed paste (`2004`) is off.

### Verification & Tests
- [x] Unit tests:
  - Modifier state machine: single tap latches `Ctrl` for one key and auto-clears; double tap locks `Ctrl` across multiple keys until tapped again.
  - Hardware key mapper encodes `Shift+Tab` as `ESC[Z`, `F1`–`F12` sequences, and `Ctrl+C` as `0x03`.

---

## Phase 17: Android 15+ Foreground Service Timeout, Network Auto-Reconnect & Channel Exit Status `[COMPLETED]`

Hardens background SSH session survival on Android 15+ (`targetSdk 35+`), handles network transitions, and surfaces remote exit codes/signals.

### Tasks
- [x] **Android 15+ Foreground Service compliance (`SshKeepAliveService.kt`, `AndroidManifest.xml`):**
  - Implement `Service.onTimeout(startId, fgsType)` to gracefully notify the user and avoid `ForegroundServiceDidNotStopInTimeException` on Android 15+, and manage scoped partial wake locks only while active SSH channels exist.
- [x] **Auto-reconnect with exponential backoff (`SshClientManager.kt`):**
  - Register `ConnectivityManager.NetworkCallback` to trigger automatic reconnect with jittered exponential backoff when network connectivity returns, paired with `OSC 88` session resume / optional per-host `tmux new -A -s <name>` or `zellij` auto-attach.
- [x] **Channel exit status & signal reporting (`SshClientManager.kt`):**
  - Read SSH channel `exit-status` and `exit-signal` on channel close and display a clear in-terminal banner (e.g., `[Process exited with code 137 (SIGKILL)]`).

### Verification & Tests
- [x] Unit tests:
  - Reconnect backoff schedule calculation and state transitions on network loss/recovery.
  - Channel close handler formats both clean `exit-status` (`0`, `1`) and `exit-signal` (`TERM`, `KILL`) banners and clears active `OSC 7501` `working`/`blocked` tasks.

---

## Phase 18: Room Schema Migrations (`exportSchema=true`), Backup Exclusion, Biometric Gate & `FLAG_SECURE` `[COMPLETED]`

Eliminates destructive database resets on app updates and hardens credential/screen security.

### Tasks
- [x] **Non-destructive Room migrations (`AppDatabase.kt`, `app/build.gradle.kts`):**
  - Enable Room schema export (`exportSchema = true`) and replace `fallbackToDestructiveMigration()` with explicit `Migration` definitions so schema updates never wipe saved hosts, SSH keys, or macros.
- [x] **Backup exclusion (`AndroidManifest.xml`, `data_extraction_rules.xml`):**
  - Exclude the Room database and Keystore-wrapped preferences from cloud backup/device-to-device restore (`allowBackup="false"` or scoped exclusion rules) since Android Keystore master keys cannot transfer across devices.
- [x] **Biometric key gate & `FLAG_SECURE` (`Settings`, `MainActivity.kt`):**
  - Add settings toggles for `WindowManager.LayoutParams.FLAG_SECURE` (preventing screenshots/recents previews of sensitive terminals) and optional biometric/device-credential confirmation before using stored SSH private keys.

### Verification & Tests
- [x] Unit test: Room migration validation test verifying existing rows survive schema version upgrades intact.

---

## Phase 19: ADE Agent Repository (`Osc7501` + `Osc133` + `Osc3008` + `Osc7`) & Cross-Tab **Agents** Screen `[COMPLETED]`

Introduces the unified Agent state model and the dedicated **Agents** screen for monitoring and approving remote coding agents across all SSH sessions.

### ADE Protocol Priority Reference
| Code | Role in the ADE | Priority |
|---|---|---|
| **OSC 7501** Program Status | Primary agent state feed: `idle`, `working`, `blocked` (`permission`, `question`, `auth`), `done`, `error`. Hierarchical `id` (`agent/sub-agent`) maps onto the agent tree. `title`, `msg` and `progress` fill the cards. | P0 |
| **OSC 133 / 633** Shell Integration | Command boundaries, `cmdline`, exit codes, and durations. Drives "what did this agent run". | P0 |
| **OSC 3008** UAPI Context | Nested contexts (`agent`, `tool`, `subshell`, `remote`) give a fallback hierarchy and `end=` exit codes. | P1 |
| **OSC 1337 / 21337 / 7 / 176** | User vars (`model`, `tokens`, `branch`), free-form session status line, `cwd`, and stable `app` ID. | P1/P2 |

### Tasks
- [x] **`AgentRepository` (`data/agents/AgentRepository.kt`):**
  - Maintain a reactive `StateFlow<List<AgentRecord>>` across all open tabs keyed by `(tabId, id)`, combining `OSC 7501` records, `OSC 3008` context stacks, `OSC 7`/`9;9` `cwd`, `OSC 133` `lastCommand`/`exitCode`, and `OSC 21337` status text without requiring a live Compose Canvas.
- [x] **Agents screen & tab-strip badge (`ui/agents/AgentsScreen.kt`, `TerminalScreen.kt`):**
  - Group agent cards by host and tab, ordered `blocked` > unseen `error` > unseen `done` > `working` > `idle`.
  - Display state badge, `app` name (with ancestor inheritance), `title`, `msg`, `progress` bar, `cwd`, `lastCommand`, elapsed age, and unread indicator.
  - Provide large 48dp+ **Approve**, **Deny**, and **Reply** buttons on `blocked` cards that show the target `(host, tab, agent)` confirmation and inject the keystroke/reply into that specific session.

### Verification & Tests
- [x] Unit tests:
  - `AgentRepository` builds parent-child hierarchies from `id=claude/sub-1` and falls back to `OSC 3008` contexts when `7501` ids are absent.
  - Ordering places `blocked` first, followed by unseen `error` and unseen `done` ahead of `working`.

---

## Phase 20: ADE Background Notifications (`Needs you`, `Finished`, `Running`) & `RemoteInput` Actions `[COMPLETED]`

Wires background Android notifications with direct **Approve**, **Deny**, and inline **Reply** (`RemoteInput`) actions when the user is away from the app.

### Tasks
- [x] **ADE Notification Channels (`TerminalNotificationManager.kt`):**
  - Configure dedicated channels: **Needs you** (High importance, for `OSC 7501` `blocked` transitions), **Finished** (Default importance, for `done` and `error` transitions), and **Running** (Low importance ongoing summary of active sessions/agents).
  - Deduplicate `OSC 9`/`777`/`99` notifications when `OSC 7501` is actively reporting for the same tab, rate-limit per tab, and group notifications by host.
- [x] **Interactive Notification Actions (`AgentNotificationActionReceiver.kt`):**
  - Add `Approve`, `Deny`, and inline `RemoteInput` `Reply` actions on **Needs you** notifications that route strictly to the originating `(sessionId, agentId)` with `setAuthenticationRequired(true)` for destructive approvals.

### Verification & Tests
- [x] Unit tests:
  - Transitioning an agent into `blocked(kind=permission)` while unfocused builds a **Needs you** notification targeting the exact `sessionId` and suppresses duplicate re-reports.
  - Action receiver dispatches keystrokes only to the matching `sessionId` and rejects mismatched/expired tokens.

---

## Phase 21: ADE **Orchestrator** Tree View, Multi-Line Prompt Composer & Git Review Surface `[COMPLETED]`

Adds the multi-host **Orchestrator** tree view, a bracketed-paste multi-line prompt composer, and an SSH exec-channel Git diff/status inspector.

### Tasks
- [x] **Orchestrator screen (`ui/orchestrator/OrchestratorScreen.kt`):**
  - Render the full cross-host agent & sub-agent hierarchy tree with filters by host, `app`, and state, plus summary counters in the top app bar.
  - Actions per node (always displaying target host, tab, and agent): Focus tab, Send Prompt (bracketed paste), Interrupt (`Ctrl+C`), Restart, and Kill (with confirmation).
- [x] **Multi-line Prompt Composer & Share Receiver (`ui/composer/PromptComposerSheet.kt`):**
  - Multi-line prompt sheet with prompt history and reusable templates, sent over SSH wrapped in bracketed paste (`ESC[200~ ... ESC[201~`).
  - Support uploading shared files/images via SFTP and inserting the remote file path into the prompt.
- [x] **Git Review Surface (`ui/review/GitReviewSheet.kt`):**
  - Inspect `git status` and unified diffs via background SSH exec channels (`executeCommand`) without disturbing the interactive PTY, with one-tap open in `FedCodeEditorScreen`.

### Verification & Tests
- [x] Unit tests:
  - Prompt composer wraps multi-line payloads in `ESC[200~...ESC[201~` and sanitizes embedded `ESC[201~` sequences so they cannot break out of bracketed paste early.
  - Git status/diff parser accurately parses porcelain status lines and unified diff hunks.

---

## Phase 22: Port Forwarding Preview, Split Panes, Scrollback Search, Hygiene & Golden Tests `[COMPLETED]`

Completes the remaining ADE networking/navigation tools and repository hygiene.

### Tasks
- [x] **SSH Port Forwarding & Dev Server Preview:** Support local (`-L`) and remote (`-R`) port forwarding with an optional locked-down in-app preview for forwarded localhost web servers.
- [x] **Split Panes & Scrollback Search:** Support side-by-side / stacked split panes on tablets and foldables, plus interactive scrollback regex/substring search with match highlighting.
- [x] **Repository Hygiene & Golden Tests (Tier 5):**
  - Add golden byte-stream replay tests covering CSI, SGR, resize, and ADE OSC sequences.
  - Enable unit test execution on push/PR in `.github/workflows/build-apk.yml`.
  - Clean up unused dependencies and add a comprehensive `README.md`.

### Verification & Tests
- [x] Full suite verification: `gradle :app:testDebugUnitTest` passes all unit and golden byte-stream tests with zero regressions.

