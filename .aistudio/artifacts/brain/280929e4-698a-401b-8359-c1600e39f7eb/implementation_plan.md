# Global Command Palette & `shortcuts.yml` Overhaul Plan

## 1. Overview & Goals
Upgrade **VT-Neo** with a globally accessible **Command Palette** and a revamped **Shortcut & Snippet Manager** backed by a structured `shortcuts.yml` configuration file.

Key capabilities based on your requirements and preferences:
1. **Launch Anywhere & Multi-Trigger Settings**: Launch the Command Palette from any screen in VT-Neo via user-configurable triggers in **Settings**:
   - Assignable keyboard shortcut (e.g., `Ctrl+P`, `Ctrl+K`, `Alt+Space`, or custom key chord).
   - Touch gesture (e.g., two-finger swipe down or three-finger tap anywhere).
   - Floating action button (draggable/dockable quick-launch pill).
   - Top app bar search/command button across screens.
   - Dedicated button on the terminal keybar above the keyboard.
2. **Global App Actions & Context-Aware Filtering**:
   - Spawn new local shells or connect to saved SSH sessions.
   - Navigate directly to any app screen (`Settings`, `Fed Code Editor`, `SFTP Explorer`, `Saved Sessions`, `SSH Keys & Known Hosts`, `ADE Tree Orchestrator`, `ADE Agents`, `Shortcut & Macro Manager`).
   - Run Tmux window/pane controls, AI agent helpers, and user-defined shortcuts/snippets.
   - **Context-Aware Visibility**: Terminal-specific snippets, Tmux actions, and raw ANSI keycodes are automatically shown only when a terminal session is open/active, keeping the palette clean when opened from non-terminal screens like Settings.
3. **`shortcuts.yml` Schema & ANSI Keycode Catalog**:
   - Store all built-in and user-defined shortcuts in an inspectable, portable `shortcuts.yml` file in app storage (with automatic sync and one-tap YAML Import/Export).
   - Include a complete reference dictionary of **ANSI keycodes & CSI/OSC sequences** (`ansi_keycodes` catalog) so shortcuts can reference symbolic ANSI codes (e.g., `CSI_U_CTRL_R`, `ANSI_F1`–`ANSI_F12`, `ANSI_ESC`, `TMUX_SPLIT_RIGHT`, `OSC_9_ALERT`) or raw escape sequences.
   - Each shortcut entry defines:
     - `id`: Unique identifier.
     - `name`: Plain-text searchable title.
     - `description`: Subtitle shown in the Command Palette.
     - `category`: Tab/category grouping (`Commands`, `Tmux`, `Snippets`, `Agents`, `Navigation`).
     - `shortcut`: Optional keyboard shortcut chord (e.g., `Ctrl+R`, `Alt+0`, `Ctrl+Shift+P`).
     - `type`: `ACTION` (in-app navigation/action), `ANSI` (keyboard/ANSI escape sequence), or `SNIPPET` (shell command, code snippet, or AI prompt).
     - `output`: Action ID, ANSI keycode reference/sequence, or text/code payload.
     - `auto_execute`: Boolean configurable per entry (`true` to execute immediately with Enter, `false` to paste into the terminal input/draft without pressing Enter).
     - `pin_to_keybar`: Optional boolean to also pin the shortcut to the bar above the keyboard.

---

## 2. Visual Design Alignment (Matching Attached Mockup)
The Command Palette UI will match the reference screenshot:
- **Bottom-Anchored Sheet / Modal Card** (`#0B1220` / `#0F172A` dark slate surface with subtle cyan/slate border and top drag handle pill).
- **Header**:
  - Title: **Command Palette**
  - Subtitle: `⌘ Search commands, snippets, tmux & files`
  - Close (`✕`) button in the top-right corner.
- **Focused Search Bar**:
  - Highlighted rounded border (`#0EA5E9` / `#38BDF8` accent), magnifying glass icon, instant fuzzy/substring filtering across `name`, `description`, `shortcut`, and `output`.
- **Category Tabs**:
  - `Commands`, `Tmux`, `Snippets`, `Agents` (with context-aware filtering when outside an active terminal).
- **Result Rows**:
  - Left category/action icon in cyan/slate tint.
  - Bold title (`Split Right`, `Split Down`, `Zoom Pane`, etc.) + secondary description line.
  - Right-aligned dark pill badge displaying the assigned keyboard shortcut (`Ctrl+R`, `Ctrl+D`, `Ctrl+Z`, `Ctrl+A`, `Alt+0`, `Ctrl+N`).
- **Status Footer Bar**:
  - Displays live match counter and keyboard navigation hints: `N MATCHES  •  ↑↓ navigate   ↵ select   esc close` with a quick-execute checkmark button on the right.

---

## 3. Architecture & File Changes

### A. `shortcuts.yml` Engine & ANSI Keycode Reference
- **New File**: `app/src/main/java/com/example/data/shortcuts/ShortcutsYamlManager.kt`
  - Defines the `AnsiKeycodeReference` catalog containing all standard VT/Xterm/Kitty CSI, SS3, control characters (`Ctrl+A`–`Ctrl+Z`), function keys (`F1`–`F12`), navigation keys (`Up`, `Down`, `Left`, `Right`, `Home`, `End`, `PgUp`, `PgDn`), Tmux prefix sequences, and OSC helpers.
  - Defines `ShortcutEntry`, `ShortcutPayloadType` (`ACTION`, `ANSI`, `SNIPPET`), and `ShortcutsYamlDocument`.
  - Parses and serializes `shortcuts.yml` cleanly with human-readable comments and the embedded ANSI keycode reference section at the top of the YAML file.
  - Exposes a reactive `StateFlow<List<ShortcutEntry>>` and launch trigger configuration (`CommandPaletteTriggerConfig`).
  - Supports importing an external `.yml` / `.yaml` file via Android Document Picker (`OpenDocument`), exporting `shortcuts.yml` via `CreateDocument` / Share sheet, and resetting to defaults.

### B. Global Command Palette UI & Host Integration
- **New File**: `app/src/main/java/com/example/ui/palette/GlobalCommandPaletteOverlay.kt`
  - Implements the redesigned Command Palette matching the attached screenshot.
  - Supports hardware/on-screen arrow keys (`↑`/`↓`) to move selection, `Enter` (`↵`) to execute the highlighted item, and `Esc` to close.
  - Filters out terminal-only `ANSI`, `Tmux`, and `SNIPPET` items automatically when `isTerminalOpen == false`, while always showing global app actions (e.g., *Launch New Local Terminal*, *Open Settings*, *Open Fed Code Editor*, *Open SFTP Explorer*, *Open Saved Sessions*, *Open SSH Key Manager*, *Open ADE Agents*, *Open Shortcut Manager*).
  - Also retains access to Voice Dictation / Multi-line Prompt Composer via a quick action or mode toggle so no existing workflow is lost.
- **Update**: `app/src/main/java/com/example/MainActivity.kt`
  - Hoists Command Palette visibility state (`showGlobalCommandPalette`) to `VtNeoApp`.
  - Intercepts the user's configured global keyboard shortcut (`onPreviewKeyEvent`) across all destinations.
  - Adds the optional global gesture detector (e.g., two-finger swipe down) and optional floating Command Palette button overlay when enabled in Settings.
  - Wires all in-app `ACTION` callbacks (spawning new terminal tabs, switching active tabs, opening Settings, Fed Code Editor, SFTP, Keys, ADE Orchestrator, ADE Agents, and Shortcut Manager).

### C. Visual Shortcut Creator & Manager Overhaul (`shortcuts.yml` UI)
- **Update**: `app/src/main/java/com/example/ui/macros/MacroManagerScreen.kt` (and menu labels where appropriate)
  - Upgrades the screen into the **Shortcut & Snippet Manager (`shortcuts.yml`)**.
  - Provides a **Visual Shortcut Creator / Editor Dialog**:
    - Plain-text searchable **Name** & **Description**.
    - **Category** selector (`Commands`, `Tmux`, `Snippets`, `Agents`).
    - **Type** selector:
      - `In-App Action` (dropdown of app screens & terminal operations)
      - `Keyboard / ANSI Shortcut` (interactive picker browsing the full `ANSI Keycode Reference` catalog + modifier toggles)
      - `Text / Prompt / Code Snippet` (multi-line code/prompt editor with per-entry **Auto-Execute with Enter vs. Paste into Terminal** toggle)
    - **Optional Keyboard Shortcut** recorder/input (e.g., `Ctrl+R`, `Alt+O`, `Ctrl+Shift+G`).
    - **Pin to Keybar** toggle.
  - Adds **Import `shortcuts.yml`**, **Export `shortcuts.yml`**, and **ANSI Keycode Reference Sheet** buttons in the top bar.

### D. Settings Menu Trigger Configuration
- **Update**: `app/src/main/java/com/example/ui/settings/SettingsScreen.kt`
  - Expands the **Command Palette & Launch Triggers** card in Settings so users can:
    1. Assign the **Keyboard Shortcut** (modifier switches `Ctrl`, `Alt`, `Shift` + customizable key input or preset chips).
    2. Toggle **Launch via Touch Gesture** (with choice of 2-finger swipe down or 3-finger tap).
    3. Toggle **Floating Command Palette Button** (visible across screens).
    4. Toggle **Top App Bar Button**.
    5. Toggle **Keybar Button (Above Keyboard)**.
    6. Quick button to open the **Shortcut & `shortcuts.yml` Manager**.

---

## 4. Verification & Testing Plan
1. **Unit Tests (`Phase22GoldenAndFeaturesTest.kt` / `ShortcutsYamlManagerTest.kt`)**:
   - Verify round-trip serialization and parsing of `shortcuts.yml` including ANSI keycode references, optional keyboard shortcuts, searchable plain-text names, and per-entry `auto_execute` flags.
   - Verify context-aware filtering (terminal snippets hidden when outside terminal, app actions always searchable).
   - Verify keyboard shortcut matching for launching the Command Palette and triggering individual shortcuts.
2. **Build Verification**:
   - Run `compile_applet` and unit test suite via `gradle :app:testDebugUnitTest` to ensure zero regressions.
