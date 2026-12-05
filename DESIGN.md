# DESIGN.md — مسجّل إذاعة القرآن (RadioRecorder)

Design system tokens, color roles, Arabic typography rules, components, architecture, and visual QA workflow for the RadioRecorder Android app (**Material 3 Minimal** with warm Cairo radio soul).

## Visual Direction
**Cairo Minimal**: Apple-like restraint with native Android Material 3 behavior and the warm broadcast soul of **إذاعة القرآن الكريم من القاهرة (98.2 FM)**.
- **90% neutral surfaces**, **1 single accent** (Cairo Emerald), and **2 semantic colors** (`success`, `error`).
- **Tonal contrast + whitespace, zero card borders**: Separate groups with consistent `4dp`/`8dp` spacing tokens and 4 warm neutral surface steps (`background`, `surfaceLow`, `surface`, `surfaceHigh`).
- **Single sans-serif font family**: `IBM Plex Sans Arabic` across the entire app, with a disciplined 5-level scale and tabular numerals (`tnum`) on times, durations, counts, and dates.
- **Physical motion & feedback**: Spring physics (`AppMotion`) and `LocalHapticFeedback` on buttons, toggles, pills, and sheets.

---

## Color Tokens (`ui/theme/Tokens.kt`)

### Light Mode (Warm Cairo Parchment — `LightAppColors`)
| Token | Hex | Role |
|---|---|---|
| `background` | `#F6F3EB` | Canvas background (Level 0) |
| `surfaceLow` | `#EEEAE0` | Recessed inputs, unselected pills, subtle banners (Level 1) |
| `surface` | `#FFFFFF` | Standard cards & groups lifted tonally off canvas (Level 2) |
| `surfaceHigh` | `#FCFBF7` | Floating bars, docked player, bottom sheets, dialogs (Level 3) |
| `textPrimary` | `#171A17` | Primary text (≥ 15:1 contrast) |
| `textSecondary` | `#595F56` | Secondary metadata (≥ 6:1 contrast) |
| `textTertiary` | `#7D837A` | Captions, placeholders, disabled glyphs |
| `accent` / `onAccent` | `#0E5A49` / `#FFFFFF` | Cairo Emerald — single primary CTA per screen & active states |
| `accentSoft` / `onAccentSoft` | `#DCEEE7` / `#07362B` | Secondary buttons, selected chips, active recording/schedule rows |
| `success` / `successSoft` | `#1A6B47` / `#DFEFE6` | Live broadcast / healthy server status |
| `error` / `errorSoft` | `#B83227` / `#FAE8E6` | Validation errors, failed downloads, unavailable SAF folders |

### Dark Mode (Warm Olive-Charcoal — `DarkAppColors`)
| Token | Hex | Role |
|---|---|---|
| `background` | `#101311` | Canvas background (Level 0) |
| `surfaceLow` | `#171B18` | Recessed inputs, unselected pills, subtle banners (Level 1) |
| `surface` | `#1D221E` | Standard cards & groups (Level 2) |
| `surfaceHigh` | `#252B26` | Floating bars, docked player, bottom sheets, dialogs (Level 3) |
| `textPrimary` | `#ECEBE4` | Primary text (≥ 14:1 contrast) |
| `textSecondary` | `#A7AEA4` | Secondary metadata (≥ 7:1 contrast) |
| `textTertiary` | `#777E75` | Captions, placeholders, disabled glyphs |
| `accent` / `onAccent` | `#76CEB5` / `#043227` | Luminous soft Cairo Emerald |
| `accentSoft` / `onAccentSoft` | `#173A30` / `#CDEEE4` | Secondary buttons, selected chips, active highlights |
| `success` / `successSoft` | `#78D0A3` / `#163525` | Live broadcast / healthy server status |
| `error` / `errorSoft` | `#F08A82` / `#3A1B19` | Validation errors, failed downloads, unavailable SAF folders |

---

## Typography (`ui/theme/Type.kt`)
- **Family:** `IBM Plex Sans Arabic` (`Regular`, `Medium`, `SemiBold`, `Bold`), strictly RTL (`ar-EG`).
- **5-Level Scale (`AppTheme.type`):**
  1. `screenTitle`: `26sp` / `36sp`, Bold — screen headings, empty-state titles, and broadcast clock times (`tabular()`)
  2. `sectionTitle`: `18sp` / `26sp`, SemiBold — section titles, card titles, top bar titles
  3. `body`: `16sp` / `25sp`, Normal (`semibold()` for button labels) — primary readable copy
  4. `secondary`: `14sp` / `21sp`, Normal — metadata, dates, durations, subtitles
  5. `caption`: `12sp` / `18sp`, Medium — badges, pills, helper copy, timer labels
- **Helpers:** `.tabular()` (`fontFeatureSettings = "tnum"`), `.medium()`, `.semibold()`.

---

## Spacing, Radii & Motion (`ui/theme/Tokens.kt`)
- **Spacing (`AppTheme.spacing`):** `xs = 4dp`, `sm = 8dp`, `md = 12dp`, `lg = 16dp`, `xl = 24dp`, `xxl = 32dp`.
- **Corner Radii (`AppTheme.radius`):** `sm = 8dp`, `md = 12dp`, `lg = 16dp`, `xl = 24dp`, `pill = 999dp`.
- **Sizes (`AppTheme.sizes`):** `minTouchTarget = 48dp`, `buttonHeight = 52dp`, `primaryButtonHeight = 56dp`.
- **Motion (`AppMotion`):** `standardSpring()`, `snappySpring()`, `slideSpring()` + `LocalHapticFeedback`.

---

## UI Folder Architecture
- `ui/theme/`: `Tokens.kt`, `Type.kt`, `Theme.kt` (`RadioMinimalTheme`, `dynamicColor = false`), `DesignSystemPreview.kt`.
- `ui/components/`: 8 core wrappers — `AppScaffold` (+ `AppFloatingBar`), `AppTopBar` (+ `AppTopBarAction`), `AppButton`, `AppCard`, `AppListRow` (+ `AppBadge`), `AppSheet`, `AppTextField`, `AppEmptyState`.
- `ui/screens/{home,schedule,recordings,editor,settings}/`: Each feature is split into `<Feature>UiState.kt`, `<Feature>ViewModel.kt`, stateless `<Feature>Screen.kt` (+ thin `<Feature>Route`), and `<Feature>Preview.kt` (Light, Dark, `1.3x` font scale across `Loading`, `Empty`, `Content`, `Error`).

## Non-Negotiable UI Rules & Visual QA
1. **No hardcoded values in screens:** Always read colors, spacing, radii, sizes, and typography from `AppTheme.*`.
2. **Use wrappers first:** Assemble screens from `ui/components/` instead of raw Material 3 primitives.
3. **One primary action per screen:** Never place more than one filled primary accent button on the same screen.
4. **Screenshot regression tests (Roborazzi):**
   - Verify baselines: `./gradlew --no-daemon verifyRoborazziDebug`
   - Update baselines for intentional visual changes: `./gradlew --no-daemon recordRoborazziDebug`
   - Inspect rendered PNGs in `app/src/test/snapshots/` across Light, Dark, and `1.3x` font scale.
