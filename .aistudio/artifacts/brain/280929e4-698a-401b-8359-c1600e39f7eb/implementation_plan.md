# Portrait Mode UI & Typography Redesign

Comprehensive overhaul of the portrait mode interface, elevating the Main Menu Hub cards and typography, optimizing the terminal viewport with a compact mobile layout and auto-scaling font, and applying a modern sleek dark aesthetic with clean spacing across all mobile screens.

## User Review & Critical Decisions

> [!IMPORTANT]
> The following directions were confirmed from your feedback and will guide the implementation:
> - **Main Focus Area**: Main Menu Hub cards and typography redesign for vertical mobile screens.
> - **Terminal Viewport**: Compact mobile layout with auto-scaling font and space-efficient toolbar.
> - **Aesthetic Direction**: Modern sleek dark theme with clean spacing, subtle borders, and balanced hierarchy.

---

## 1. Overview & Core Concept

- **What It Delivers**: A mobile-first, portrait-optimized UI that eliminates awkward wrapping, cluttered text blocks, and cramped terminal views. The Main Menu Hub becomes an intuitive, sleek dashboard with refined card layouts, legible typography, and fluid touch interactions. The terminal session gains adaptive viewport scaling that preserves screen real estate while maintaining readability.
- **Target Experience**: Seamless single-handed portrait usage on modern Android smartphones, providing fast access to SSH sessions, encrypted keys, SFTP transfers, and terminal execution without layout truncation.
- **Key Value**: Professional developer aesthetics with balanced whitespace, high-contrast readable text, and effortless navigation between terminal sessions and management tools.

---

## 2. User Experience & Visual Design

### 2.1 Main Menu Hub Redesign (`AppMenuScreen.kt`)
- **Card Hierarchy & Layout**:
  - Replace heavy text blocks with concise, high-impact titles and 1-line sub-captions.
  - Fix title and badge row layout using `Modifier.weight(1f, fill = false)` to prevent pill badges from colliding with chevron indicators or wrapping onto next lines.
  - Standardize icon squircle containers (42dp x 42dp, 12dp corner radius) with subtle semi-transparent background tints matched to badge colors.
  - Enhance the "Client SSH Keys" quick card with a responsive button row (Create Key, Import, and Manage) that stays perfectly proportioned on 360–420dp width screens.
  - Refine the "Active Session" card with a glowing status dot, clean monospace font, and a compact "Resume" button.
- **Typography & Rhythm**:
  - Display titles: 15sp semi-bold with crisp kerning.
  - Subtitles: 12sp muted slate (`#94A3B8`) with 16sp line height.
  - Spacing: 16dp horizontal page margins, 12dp card separation, and 12–14dp internal card padding.

### 2.2 Compact Terminal Screen & Auto-Scaling Viewport (`TerminalScreen.kt` & `KittyHardwareCanvas.kt`)
- **Header & Action Bar**:
  - Compact inline tab/theme selector pill (26dp height) with theme name and palette icon.
  - Responsive font size stepper (- / +) and quick font selection button that fit cleanly without clipping.
  - Streamlined session logging and keyboard toggle buttons.
- **Auto-Scaling Monospace Font**:
  - In portrait mode, dynamically adapt default font sizing (12.5–13.5sp) based on available screen width so terminal lines fit comfortably.
  - Retain pinch-to-zoom (8.5sp to 24sp) with smooth re-calculation of buffer columns and rows.
- **Virtual Keybar & Spacing**:
  - Compact keybar height (40dp) with smooth horizontal scrolling for modifier keys (ESC, TAB, CTRL, ALT, Cursor Keys, Macros) to preserve vertical space for terminal output above the on-screen keyboard.

### 2.3 Visual Theme Tokens & Atmosphere
- **Background**: Deep obsidian dark surface (`#0F0F14` / `#16161E`) avoiding generic flat gray.
- **Card Surfaces**: Tonal container dark (`#1E1E28`) with 1dp subtle border (`#2A2A38`).
- **Accent Accents**: Vibrant emerald green (`#10B981`) for hardware security, sky blue (`#3B82F6`) for session profiles, and amber (`#F59E0B`) for host keys.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Flexible Title & Badge Row vs. Fixed Stacking**
  - *Chosen Approach*: Use flexible constraint weighting with `fill = false` and `maxLines = 1` for titles, allowing badges to stay inline on standard screens while gracefully adapting without breaking layout on smaller screens.
  - *Why*: Eliminates awkward multi-line badge wrapping in portrait while maintaining visual consistency.
- **Decision 2: Adaptive Auto-Scale vs. Fixed Column Wrap**
  - *Chosen Approach*: Auto-calculate available terminal columns dynamically based on container width and font metrics, keeping font legible while avoiding horizontal clipping.
  - *Why*: Ensures terminal output is readable immediately on portrait launch without manual pinch-to-zoom on every session.
- **Decision 3: Modern Sleek Dark Palette vs. Pure Black AMOLED**
  - *Chosen Approach*: Layered dark obsidian tones (`#0F0F14` base with `#1E1E28` cards and subtle borders) rather than stark `#000000`.
  - *Why*: Produces superior visual depth, elevation separation, and card hierarchy in Material 3.

---

## 4. Technical Architecture & System Layout

```
┌─────────────────────────────────────────────────────────┐
│               Android Portrait Window                   │
│   (WindowInsets.safeDrawing + Edge-to-Edge Enabled)     │
└───────────────────────────┬─────────────────────────────┘
                            │
        ┌───────────────────┴───────────────────┐
        ▼                                       ▼
┌───────────────────────────────┐   ┌───────────────────────────────┐
│       AppMenuScreen (Hub)     │   │      TerminalScreen           │
├───────────────────────────────┤   ├───────────────────────────────┤
│ • Active Session Pill Card    │   │ • Compact Toolbar (Theme/Size)│
│ • Client Keys Action Card     │   │ • KittyHardwareCanvas         │
│   (Hardware TEE Badge)        │   │   - Auto-scaled Font Metrics  │
│ • Streamlined MenuActionCards │   │   - Dynamic (Cols x Rows)     │
│   - 42dp Squircle Icons       │   │ • Horizontal Scroll Keybar    │
│   - Flex Title + Badge        │   │ • IME Soft Keyboard Bridge    │
│   - 1-2 Line Clean Subtitles  │   └───────────────────────────────┘
└───────────────────────────────┘
```

### State & Navigation Transitions
- Holding the terminal canvas and swiping left smoothly transitions to the redesigned Main Menu Hub.
- Tapping "Resume", "Create Key", "Import", or any action card executes with instant feedback and clean backstack restoration.
