# High-Velocity SSH Terminal I/O & Android Soft Keyboard Overhaul

This plan resolves the Android soft keyboard Enter key bug (where pressing Enter inserted a newline `\n` instead of executing commands with Carriage Return `\r`) and eliminates seven critical performance bottlenecks across the `stdin`, `stdout`/`stderr`, ANSI parser, terminal grid buffer, and hardware Canvas renderer so live SSH sessions feel instantaneous.

## User Review & Critical Decisions

> [!IMPORTANT]
> The following architectural and UX choices incorporate your confirmed preferences from the clarification step:

- **Confirmed Decision 1 (Immediate Carriage Return on Enter)**: Pressing the Android soft keyboard action key (Enter / Send / Done / Go) or hardware Enter key immediately dispatches a terminal Carriage Return (`\r`, ASCII `13` / `KittyProtocol.KEY_ENTER`) to the remote PTY rather than inserting a linefeed (`\n`). Any newline characters injected by soft keyboard IME buffer diffs are also translated directly to `\r`, and a sentinel buffer character ensures soft-keyboard Backspace works reliably even on an empty input buffer.
- **Confirmed Decision 2 (High-FPS Batched Rendering + Low-CPU Cursor Blink)**: Replace the 60fps continuous `animateFloat` cursor transition (which forced ~192,000 JNI `drawText` calls per second even when idle) with a discrete 500ms cursor blink timer and `bufferVersion`-driven frame invalidation, paired with run-length batched `CharArray` text drawing (`drawText(charArray, start, count, ...)`).
- **Confirmed Decision 3 (Asynchronous Background Transcript Processing)**: Offload `TranscriptManager.stripAnsi` regex stripping and line splitting from the hot SSH `stdout` socket reader loop onto a conflated/buffered background worker channel so `stdout` and `stderr` stream straight into the terminal grid at full wire speed.

---

## 1. Overview & Core Concept

- **What It Does**: Transforms the SSH terminal emulator into a sub-16ms latency interactive console where every keystroke (`stdin`) is transmitted sequentially with `TCP_NODELAY`, and heavy remote output (`stdout`/`stderr` from `htop`, `vim`, `journalctl -f`, or large `cat` streams) renders smoothly without frame drops or UI freezes.
- **Target Audience / Persona**: Systems engineers, DevOps administrators, and power users managing remote Linux servers from Android phones and tablets.
- **Key Value**: Instantaneous command execution when pressing Enter on any Android soft keyboard (Gboard, Samsung Keyboard, SwiftKey) and a 10x–30x throughput speedup in terminal rendering and SSH stream processing.

---

## 2. User Experience & Visual Design

- **Key User Flows**:
  1. **Typing & Executing Commands**: The user taps the terminal canvas to open the Android soft keyboard, types a command (e.g., `ls -la`), and taps the keyboard's Enter/Send key. The command executes immediately on the remote server without inserting a local multiline break.
  2. **Deleting Characters with Soft Backspace**: The user taps Backspace on the Android soft keyboard to delete characters on the remote shell prompt—even when the local IME field was previously empty—via a zero-width/sentinel buffer character and hardware key event interception.
  3. **Streaming Heavy Output (`htop`, `dmesg`, `tail -f`)**: As the remote server streams tens of thousands of ANSI-formatted lines per second, the terminal renders crisp monospaced runs at 60–120fps without blocking touch gestures, pinch-to-zoom, or the top bar.
- **Visual Identity & Theme**:
  - *Aesthetic Direction*: Obsidian dark terminal workspace (`#0B0C10` background, `#171822` elevated chrome, `#10B981` emerald status accents) with Rainglow syntax palettes.
  - *Typography & Hierarchy*: Crisp subpixel-antialiased monospaced character grid (`12.5sp` mobile default) with zero-allocation contiguous run rendering so ligatures and box-drawing characters align cleanly.
- **Interactive Feedback & Motion**:
  - Discrete, crisp 500ms cursor blink cycle that pauses blinking while actively typing (just like native desktop Kitty/xterm) so the user always sees the cursor solid while entering text.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Single-Line Sentinel IME Bridge + `onPreviewKeyEvent` for Android Keyboards**
  - *Chosen Approach*: Configure the hidden `BasicTextField` with `singleLine = true`, `imeAction = ImeAction.Send`, all `KeyboardActions` callbacks (`onSend`, `onDone`, `onGo`, `onNext`, `onSearch`) wired to `KittyProtocol.KEY_ENTER` (`\r`), an `onPreviewKeyEvent` interceptor for `Key.Enter`, `Key.NumPadEnter`, `Key.Backspace`, `Key.Tab`, and directional arrows, plus a 1-space sentinel (`" "`) in the IME buffer.
  - *Why*: Multiline `BasicTextField` with `ImeAction.Default` causes Android IMEs to append `\n` instead of triggering submit actions, and an empty `""` buffer prevents Android IMEs from emitting `deleteSurroundingText` (Backspace) events. A sentinel character + `\n` -> `\r` normalization guarantees 100% compatibility across Gboard, SwiftKey, Samsung Keyboard, and physical keyboards.
- **Decision 2: Sequential Coalescing `stdin` Channel with `TCP_NODELAY`**
  - *Chosen Approach*: Replace per-character `scope.launch(Dispatchers.IO) { write(); flush() }` with an ordered `Channel<ByteArray>(Channel.UNLIMITED)` drained by a dedicated single-writer loop that coalesces queued bursts into a single write+flush, and enable `TCP_NODELAY` on the JSch session.
  - *Why*: Launching a separate coroutine on the multi-threaded `Dispatchers.IO` pool per character risked out-of-order characters during fast typing or pasting and generated excessive 1-byte SSH packet flushes.
- **Decision 3: Run-Length Batched Canvas Rendering & $O(1)$ Row Pointer Scrolling**
  - *Chosen Approach*:
    1. In `KittyHardwareCanvas`, batch adjacent cells on each row that share identical style/foreground color into a pre-allocated `CharArray` and draw the entire run in a single `nativeCanvas.drawText(rowChars, startCol, count, x, y, textPaint)` call, and merge adjacent identical background cells into a single `drawRect`.
    2. In `TerminalBuffer.scrollUp()`, shift row array references (`screen[r] = screen[r + 1]`) instead of copying `rows * cols` individual `TerminalCell` objects on every linefeed.
    3. Drive Canvas invalidation from `buffer.bufferVersion` (throttled to display vsync frames) instead of cloning `_tabs.value = _tabs.value.toList()` on every socket read.
  - *Why*: Reduces JNI draw calls by ~90% per frame, eliminates whole-screen Compose recompositions on every network packet, and turns newline scrolling from $O(\text{rows} \times \text{cols})$ into an $O(\text{rows})$ pointer shift.

---

## 4. Technical Architecture & Data Strategy

### Architecture & Low-Latency I/O Pipeline

```text
┌──────────────────────────────────────────────────────────────────────────────┐
│                        ANDROID SOFT / HARDWARE KEYBOARD                      │
│  • Single-line Sentinel IME (" ") catches Backspace, Enter (\r), & text      │
│  • onPreviewKeyEvent intercepts hardware Enter, Backspace, Tab, Arrows, Esc  │
└───────────────────────────────────────┬──────────────────────────────────────┘
                                        │ Ordered ByteArray chunks
                                        ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│                     SEQUENTIAL STDIN WRITER (TCP_NODELAY)                    │
│  • Unbounded FIFO Channel<ByteArray> preserves strict keystroke order        │
│  • Coalesces burst bytes (paste/macros) into a single SSH packet + flush()   │
└───────────────────────────────────────┬──────────────────────────────────────┘
                                        │ JSch ChannelShell (PTY + Extended)
                                        ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│                   HIGH-THROUGHPUT STDOUT / STDERR READER                     │
│  • 32 KB direct read buffer on dedicated IO thread                           │
│  • Incremental UTF-8 decoder (handles multi-byte chars split across packets) │
│  • Zero-allocationCSI/SGR integer parser -> O(rows) pointer-scrolling Buffer │
└───────────────────┬───────────────────────────────────────┬──────────────────┘
                    │ Atomic bufferVersion++ (60-120fps)    │ Non-blocking trySend()
                    ▼                                       ▼
┌───────────────────────────────────────┐ ┌────────────────────────────────────┐
│     RUN-BATCHED HARDWARE CANVAS       │ │   ASYNC TRANSCRIPT WORKER QUEUE    │
│  • Draws contiguous style runs via    │ │  • Background ANSI stripping &     │
│    CharArray (zero String allocs)     │ │    line indexing off the hot path  │
│  • Discrete 500ms cursor blink timer  │ │  • Never stalls SSH socket reads   │
└───────────────────────────────────────┘ └────────────────────────────────────┘
```

### Interactive Component & State Mapping

- **IME & Hardware Key Handler**:
  - Maintains sentinel state `TextFieldValue(" ", TextRange(1))`.
  - If new text length is `0`, emits `KittyProtocol.KEY_BACKSPACE` (`127`) and resets sentinel.
  - If new text contains `\r` or `\n`, emits `KittyProtocol.KEY_ENTER` (`13` / `\r`).
  - If multi-character text is typed or pasted, sends the entire batch in a single `sendTextToActiveTab` call rather than looping character-by-character.
  - Resets the cursor blink timer on every keystroke so the cursor stays solid while typing.
- **SSH Connection & Stream Pipeline**:
  - Removes the redundant 2.2-second pre-connect raw `Socket()` check before `client.connect()`, cutting connection establishment latency in half.
  - Attaches a reactive `bufferVersionFlow` (updated at most once per 16ms frame) so only `KittyHardwareCanvas` redraws when output arrives—keeping the top tab bar, action bar, and quick keys bar completely free from unnecessary recompositions.
