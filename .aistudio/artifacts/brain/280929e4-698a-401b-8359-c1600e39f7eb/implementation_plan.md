# Implementation Plan: Flow-Based Stdin Pipeline, Circular Terminal Buffer (60fps), SSH Key Export/Import & APK Update Alignment

## 1. Architectural Overview

This plan addresses four core improvements to the **KittySSH** mobile terminal and key management suite:

1. **`Flow`-Based Terminal `stdin` Pipeline & Immediate Enter (`\r`) Translation**:
   - Replace ad-hoc keystroke forwarding with a structured Kotlin `Flow` (`MutableSharedFlow`) input pipeline that bypasses Android `EditorInfo` IME composition lag, coalesces rapid key bursts within a micro-window, and strictly translates all `Enter` / newline events (`\n`, `Key.Enter`, `ImeAction`) into raw carriage returns (`\r`, byte `0x0D`).
2. **Circular Primitive-Array Terminal Buffer & 60fps Batched UI Redraws**:
   - Refactor the terminal character grid and scrollback ring to use flat circular `CharArray` and `IntArray` buffers (character code, foreground ARGB, background ARGB, and packed style bitflags) to eliminate per-character object allocations during heavy stream processing (`htop`, `dmesg`, compiler output).
   - Introduce a 60fps (`16ms` frame cadence) conflated UI invalidation `StateFlow` so high-volume `stdout` streams trigger at most one screen redraw per 16ms frame rather than contending for the UI thread on every packet.
3. **SSH Key Export & Enhanced Import (`PEM` + `.kittykeys.json` Backup Bundle)**:
   - Add **Export Key** (per-key and full-vault **Export All**) so users can reveal/copy their decrypted Private Key PEM and Public Key, share keys via the Android Share Sheet, or save `.pem` and `.kittykeys.json` backup bundles directly to device storage using the Android Storage Access Framework (`CreateDocument`).
   - Support optional **AES-256-GCM (PBKDF2-HMAC-SHA256)** passphrase protection when exporting keys or bundles so keys can be safely backed up before an app reinstall and restored across devices.
   - Upgrade **Import Key** to load from device files (`OpenDocument`) or clipboard paste, automatically detecting both single raw `.pem` private keys and multi-key `.kittykeys.json` bundles.
4. **APK Update & Signing Alignment**:
   - Align `applicationId`, increment `versionCode`, and document the consistent `debug` and `release` keystore signing setup so APK updates install cleanly over previous builds without signature or version conflicts, while also providing seamless SSH key export/import when migrating across differently signed installs.

---

## 2. End-to-End Architecture & Data Flows

### A. `Flow`-Based `stdin` Input & 60fps Circular Buffer Pipeline

```text
[Soft Keyboard / Hardware Key / Quick Action Bar]
                      │
                      ▼ (Bypasses IME composition lag; '\n' → '\r')
         ┌─────────────────────────┐
         │  Stdin SharedFlow       │
         │  (Micro-batch coalescer)│
         └────────────┬────────────┘
                      │ Raw UTF-8 Bytes ('\r' = 0x0D)
                      ▼
         ┌─────────────────────────┐
         │  SSH Channel Output     │
         │  (Direct Non-Blocking)  │
         └─────────────────────────┘

[SSH Channel Input (stdout / stderr 32KB Read Loop)]
                      │
                      ▼
         ┌─────────────────────────┐
         │  Zero-Alloc ANSI Parser │
         └────────────┬────────────┘
                      │ Writes in-place to primitive arrays
                      ▼
         ┌──────────────────────────────────────────────┐
         │  Circular Primitive Ring Buffer              │
         │  • CharArray (glyphs)                        │
         │  • IntArray  (fgColor, bgColor, styleFlags)  │
         └────────────┬─────────────────────────────────┘
                      │ Marks dirty flag
                      ▼
         ┌─────────────────────────┐
         │  60fps Frame Ticker     │
         │  (16ms Conflated Flow)  │
         └────────────┬────────────┘
                      │ Emits frame version every ~16ms when dirty
                      ▼
         ┌─────────────────────────┐
         │  Hardware Canvas UI     │
         └─────────────────────────┘
```

### B. SSH Key Export & Import Lifecycle

```text
┌──────────────────────┐       Decrypt via        ┌──────────────────────────┐
│ Room DB + Android    │ ───► Android Keystore ──►│ SshKeyExportManager      │
│ Keystore Vault       │                          │ • Single PEM / .pub      │
└──────────────────────┘                          │ • Multi-Key JSON Bundle  │
           ▲                                      │ • Optional Passphrase    │
           │                                      │   (PBKDF2 + AES-256-GCM) │
           │                                      └────────────┬─────────────┘
           │ Re-encrypt into Android Keystore                  │
┌──────────┴───────────┐                                       ▼
│ Enhanced Import UI   │ ◄─────────────────────── ┌──────────────────────────┐
│ • Paste PEM / JSON   │   Load File / Paste      │ Export Destinations      │
│ • File Picker (SAF)  │                          │ • Save to Files (SAF)    │
│ • Decrypt Passphrase │                          │ • Android Share Sheet    │
└──────────────────────┘                          │ • Copy to Clipboard      │
                                                  └──────────────────────────┘
```

---

## 3. Detailed Component Design

### 3.1 `Flow`-Based Terminal `stdin` Pipeline
- **Key Event & IME Interception**:
  - Emit all terminal input events (`String` or `ByteArray`) into a high-capacity `MutableSharedFlow<ByteArray>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)`.
  - Ensure any `\n` emitted by Android soft keyboards, multi-character paste buffers, or `ImeAction` callbacks is normalized to `\r` (`0x0D`) for interactive shell input.
  - Coalesce consecutive rapid keystrokes that arrive within the same `4ms` micro-window into a single `ByteArray` write and flush immediately on `Dispatchers.IO`, avoiding per-character coroutine launch overhead while keeping key echo instantaneous.

### 3.2 Circular `CharArray` / `IntArray` Terminal Buffer & 60fps Frame Batching
- **Primitive Ring Storage**:
  - Replace per-row object allocations in the primary screen, alternate screen, and scrollback ring with pre-allocated circular row slots backed by primitive `CharArray` (character glyph) and `IntArray` (foreground color, background color, and packed style bitmask for bold, italic, underline, undercurl, strikethrough, inverse, and blink).
  - Scrolling up or advancing the scrollback ring pointer simply advances the circular head index (`head = (head + 1) % capacity`) and clears the recycled primitive row arrays in-place with `fill()`, eliminating garbage collection pauses during heavy output.
- **60fps (`16ms`) UI Redraw Batching**:
  - Maintain an atomic `dirty` flag whenever incoming bytes mutate the buffer.
  - A lightweight 60fps ticker coroutine checks the `dirty` flag every `16ms` (`~60Hz`) and increments `frameVersion: StateFlow<Long>` only when changes occurred, decoupling network packet arrival rates from Compose Canvas redraws.

### 3.3 SSH Key Export & Enhanced Import
- **Single Key Export Modal**:
  - Each key card in the **SSH Key Manager** includes an **Export** action alongside **Copy Public Key** and **Delete**.
  - Opening **Export** lets the user:
    - Toggle visibility of the decrypted **Private Key (PEM)** and **Public Key (OpenSSH)**.
    - **Copy Private Key PEM** or **Copy Public Key** to the clipboard.
    - Optionally enter an **Export Passphrase** to encrypt the exported key payload using **PBKDF2-HMAC-SHA256 (65,536 iterations) + AES-256-GCM**.
    - **Save to Device Files** (`.pem` or `.kittykeys.json`) via the system file picker or **Share** via the Android Share Sheet.
- **Full Vault Export (`Export All`)**:
  - A top bar action in **SSH Key Manager** exports all stored SSH keys into a single portable `.kittykeys.json` bundle (with optional passphrase encryption) so users can back up their entire key vault in one tap before reinstalling or updating.
- **Enhanced Import Key Modal**:
  - Adds a **Load from File (.pem / .json)** button using the Android document picker in addition to text paste.
  - Automatically detects whether the input is a single raw PEM private key, an encrypted single-key export, or a `.kittykeys.json` multi-key bundle, decrypts with the user's passphrase if encrypted, derives any missing OpenSSH public keys, and saves all imported keys into Room and the Android Keystore.

### 3.4 Build Configuration & Update Compatibility
- Preserve the required `debugConfig` and `release` signing configurations in the Gradle build script while documenting why Android requires identical signing certificates across updates, aligning `applicationId`, and incrementing `versionCode` to `11` (`versionName = "1.11.0"`).

---

## 4. Verification & Testing Strategy

- **Unit & Robolectric Verification**:
  - Verify `Flow`-based `stdin` translation of `\n` and `Enter` events into `\r` (`0x0D`) and rapid keystroke coalescing.
  - Verify circular primitive buffer scrollback wrap-around, ANSI SGR attribute packing/unpacking, and 60fps dirty-frame batching.
  - Verify SSH Key Export & Import round-trip for both single unencrypted `.pem` keys and passphrase-encrypted `.kittykeys.json` multi-key bundles.
- **Build Verification**:
  - Compile the APK and run unit tests to guarantee zero regressions.
