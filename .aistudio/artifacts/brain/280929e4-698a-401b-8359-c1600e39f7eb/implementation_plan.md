# Investigation & Remediation Plan: Settings Navigation, Compiler Errors & Unimplemented Plan Items

## 1. Root-Cause Audit: Why Settings Cannot Be Opened & Errors/Warnings Found

1. **Fatal Kotlin Compile Error Blocking App Updates (`dispatchNotification` Parameter Mismatch)**
   - In the OSC Settings sub-window's **Send Test Notification** button handler, `TerminalNotificationManager.dispatchNotification(...)` was invoked using the named argument `notification = TerminalOscNotification(...)`, whereas the function signature requires `event = TerminalOscNotification(...)`.
   - Because Kotlin compilation failed at this call site, the newly refactored APK could not finish compiling and deploying cleanly.

2. **Missing Direct Settings Entry Points Across Primary Screens**
   - **Saved Sessions (Home Screen)**: Has no Settings button in the top header bar. Users previously had to open the Hub menu and scroll all the way to the bottom of 9 cards to reach Settings.
   - **Terminal Screen Top Bar**: Has no visible Settings icon button (`onOpenSettings` was only attached to an undiscoverable medium-press + right-swipe gesture on the rightmost tab).
   - **VT-Neo Hub Top App Bar**: Lacks a quick Settings action button in the top bar (only having a card at the very bottom of the scroll list).
   - **Settings Root Top App Bar**: Lacks a Back navigation button (`onNavigateBack`) when viewing the Root Settings screen, and nests a fixed-height `LazyVerticalGrid` for themes inside a vertically scrollable `Column`, which intercepts touch scroll gestures when trying to scroll down to the Sub-Windows cards.

3. **OSC Settings State Reset Bug**
   - `TerminalNotificationManager.loadConfig()` and `saveConfig()` currently persist `enabled`, `displayMode`, `soundEnabled`, `vibrateEnabled`, `osc52Policy`, and `osc52MaxBytes`, but **omit** persistence for `osc9PolicyConfig` (`policy`, `allowOsc9`, `allowOsc99`, `allowOsc777`, `allowUrgencyOverride`), `decMode2034Policy`, `decMode2034MaxLines`, and `osc8HyperlinksEnabled`.
   - Consequently, whenever the OSC sub-window called `saveConfig()` followed by `init()`, `loadConfig()` wiped out in-memory changes to `osc9PolicyConfig` and `decMode2034Policy`.

4. **Build Warning in Android Manifest**
   - `android:extractNativeLibs="true"` in the manifest triggers an Android Gradle Plugin warning because native library packaging is already configured in the Gradle `packaging.jniLibs.useLegacyPackaging` DSL block.

---

## 2. Audit of Unimplemented or Incomplete Items from the Previous Plan

| Planned Feature | Current State | What Needs to Be Completed |
| :--- | :--- | :--- |
| **Root Settings: UI Scale Factor Badge & Reset Action** | Preset chips (`XSmall`–`XLarge`) are shown, but the live scale multiplier badge (`0.74x`–`1.24x`) and quick Reset button were omitted. | Add the live multiplier badge (`0.74x` for `XSmall` default) and Reset button to the UI Resolution & Density Scale card. |
| **Root Settings: Cursor Style Selector & Live ANSI Preview** | Dropped during the `SettingsScreen` rewrite; theme selector used a nested `LazyVerticalGrid` that interferes with vertical scrolling. | Restore the Cursor Style (`Block`, `Underline`, `Bar`) selector and live ANSI preview strip in Root Settings, and replace the nested `LazyVerticalGrid` with a non-conflicting responsive grid layout so scrolling works smoothly. |
| **OSC Sub-Window: Per-Protocol Toggles & Persistence** | Only high-level `ALLOW` / `ASK` / `DENY` chips were wired; individual toggles for `OSC 9`, `OSC 99`, `OSC 777`, `OSC 52` clipboard write, `OSC 8` hyperlinks, and the `DEC Mode 2034 (SBQUERY)` max-line limit slider were omitted, and `osc9PolicyConfig` / `decMode2034Policy` were not persisted. | Complete all 4 OSC accordions with individual protocol switches, the `SBQUERY` max-line slider, full `SharedPreferences` persistence in `TerminalNotificationManager`, and fix the `event =` parameter on the test notification button. |
| **Audio & Speech AI Sub-Window: Interactive TTS/STT Test** | Contains a "Test Phrase" text field with no action button to synthesize speech or test on-device voice output. | Add an interactive **Speak Test Phrase** button and status indicator wired to the on-device speech engine. |
| **Kitty Protocol & Terminfo Sub-Window** | Left as a 4-line static bullet list without `XTGETTCAP` capability diagnostics or protocol controls. | Expand with live `XTGETTCAP` capability inspection (`TN`, `RGB`, `Smulx`, `Setulc`, `Su`), Kitty Keyboard Protocol flags, and SGR Pixel Mouse (`1016`) status. |
| **Terminal Continuous Drag-Select Auto-Copy** | Quick Copy toolbar menu and double-tap word copy are active, but `detectDragGestures` in the terminal canvas returns early if `selectionRange` is `null`, preventing direct drag-selection unless a selection already exists. | Update `detectDragGestures` on the terminal canvas so dragging directly initiates a new selection at the starting cell, updates the end cell as the finger moves, and automatically copies the selected text to the clipboard upon release with a subtle toast confirmation. |

---

## 3. Step-by-Step Remediation Plan

### Step 1: Fix Compilation Error, Manifest Warning & Direct Settings Navigation
- Update the test notification call in the OSC & Control Sequences sub-window to pass `event = TerminalOscNotification(...)` to `TerminalNotificationManager.dispatchNotification(...)`.
- Remove the redundant `android:extractNativeLibs="true"` attribute from the application tag so the build completes with zero manifest warnings.
- Add direct, clearly labeled **Settings** icon buttons (`Modifier.testTag("open_settings_button")`) to:
  1. **Saved Sessions Header Bar** (so Settings can be opened immediately on launch with one tap).
  2. **Terminal Session Top Bar** (alongside the Hub menu and Split/New Tab actions).
  3. **VT-Neo Hub Top App Bar** (in addition to the Settings card in the hub list).
  4. **Command Palette** (`Settings: Open Root Settings` and direct deep-links to the `OSC & Control Sequences`, `Appearance & Fonts`, `Keyboard & Input`, `Audio & Speech AI`, and `Kitty Protocol` sub-windows).
- Add a Back navigation button (`onNavigateBack`) to the Root Settings `TopAppBar`.

### Step 2: Complete Root Settings & Sub-Windows Architecture
- **Root Settings**:
  - Replace the nested `LazyVerticalGrid` inside the scrollable `Column` with a non-scrolling flow/grid layout so the entire Root Settings screen scrolls effortlessly on all screen densities.
  - Add the live scale multiplier badge (`0.74x`–`1.24x`) and Reset button to the **UI Resolution & Density Scale** card.
  - Restore the **Cursor Style (`Block`, `Underline`, `Bar`)** selector and **Live ANSI Color Preview** strip inside the General Appearance card.
- **OSC & Control Sequences Sub-Window**:
  - Persist `osc9PolicyConfig` (`policy`, `allowOsc9`, `allowOsc99`, `allowOsc777`, `allowUrgencyOverride`), `decMode2034Policy`, `decMode2034MaxLines`, and `osc8HyperlinksEnabled` in `TerminalNotificationManager`.
  - Add individual toggles for `OSC 9`, `OSC 99`, `OSC 777`, urgency overrides, `OSC 52` write access, and the `DEC Mode 2034 (SBQUERY)` max-line slider (`50`–`2000` lines).
- **Audio & Speech AI Sub-Window**:
  - Wire a **Speak Phrase** button next to the test phrase input so users can immediately test TTS synthesis and audio cue feedback.
- **Kitty Protocol & Terminfo Sub-Window**:
  - Display interactive `XTGETTCAP` hex-encoded capability queries (`TN=xterm-kitty`, `RGB`, `Smulx`, `Setulc`, `Su`), Kitty Graphics cache telemetry, and protocol feature status badges.

### Step 3: Complete Continuous Drag-Select Auto-Copy in Terminal Canvas
- Enhance `detectDragGestures` in the terminal hardware canvas so that starting a drag when no selection is active initializes `selectionRange` at the touched `(row, col)` cell, tracks the finger across cells in real time, and auto-copies the selected text to the system clipboard on drag end alongside the existing **Quick Copy** toolbar menu.

### Step 4: Verification
- Compile the project and verify zero compilation errors and zero manifest warnings.
- Run the unit test suite (`testDebugUnitTest`) to verify settings navigation, UI scale presets, OSC policy persistence, keybar height reduction, tab subtitle compactness, and clipboard extraction.
