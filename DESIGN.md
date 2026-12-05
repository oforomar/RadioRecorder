# DESIGN.md — مسجّل إذاعة القرآن (RadioRecorder)

Design system tokens, color roles, Arabic typography rules, shapes, motion, and shared components for the RadioRecorder Android app.

## Visual Direction
**Cairo Broadcast Heirloom**: warm parchment paper in Light mode, warm olive-charcoal in Dark mode, anchored by deep **Cairo Emerald** (`#0F5B4A`) and **Brass Gold** (`#8A6D1F`), with dedicated **Broadcast Crimson/Terracotta** reserved exclusively for live on-air recording states. Zero default purple Material tokens.

---

## Color Roles

### Light Mode (`Light` in `ui/Theme.kt`)
| Role | Hex | Usage |
|---|---|---|
| `primary` | `#0F5B4A` | Brand accent, active program times, primary CTAs, `"مضاف"` checkmarks |
| `onPrimary` | `#FFFFFF` | Text/icons on primary |
| `primaryContainer` | `#D4EDE4` | Added schedule rows, active tonal highlights, selected chips |
| `onPrimaryContainer` | `#04261E` | Text/icons on `primaryContainer` |
| `secondary` | `#8A6D1F` | Brass gold accent, `"على الهواء الآن"` highlights, partial-recording notes |
| `onSecondary` | `#FFFFFF` | Text/icons on secondary |
| `secondaryContainer` | `#F6E9C4` | Server token setup card (`TokenSetupCard`), subtle gold badges |
| `onSecondaryContainer` | `#2D2100` | Text/icons on `secondaryContainer` |
| `background` / `surface` | `#FBF8F1` | Warm parchment canvas |
| `onSurface` | `#1A1D19` | Primary text (≥ 14:1 contrast on canvas) |
| `onSurfaceVariant` | `#4A4F46` | Secondary metadata (≥ 7.5:1 contrast on canvas) |
| `surfaceContainerLowest` | `#FFFFFF` | Elevated focal cards |
| `surfaceContainerLow` | `#F6F2E8` | Schedule list cards, quiet recessed cards |
| `surfaceContainer` | `#EFEAE0` | Bottom bars, docked player, paused program cards |
| `surfaceContainerHigh` | `#FFFFFF` | Active program cards, recording cards |
| `surfaceContainerHighest` | `#E6E0D3` | Input fills, divider badges |
| `outline` | `#7A7F74` | Input borders |
| `outlineVariant` | `#D8D3C5` | Hairline 1dp card borders & section dividers |
| `error` / `errorContainer` | `#B3261E` / `#FDE8E6` | Failed recordings, broken SAF folders, validation errors |

### Dark Mode (`Dark` in `ui/Theme.kt`) — Composed, Never Inverted
| Role | Hex | Usage |
|---|---|---|
| `primary` | `#7FD4BC` | Active times, CTAs, added confirmations |
| `onPrimary` | `#00382C` | Text/icons on dark primary |
| `primaryContainer` | `#12483B` | Added schedule rows, selected tonal surfaces |
| `onPrimaryContainer` | `#D4EDE4` | Text/icons on dark `primaryContainer` |
| `secondary` | `#E5C97B` | Brass highlights & partial notices |
| `onSecondary` | `#3B2D00` | Text/icons on dark secondary |
| `secondaryContainer` | `#4A3A10` | Server token setup card in Dark Mode |
| `onSecondaryContainer` | `#F6E9C4` | Text/icons on dark `secondaryContainer` |
| `background` / `surface` | `#111412` | Deep warm charcoal canvas |
| `onSurface` | `#E6E6DF` | Primary text |
| `onSurfaceVariant` | `#B4B8AE` | Secondary metadata |
| `surfaceContainerLow` | `#171B18` | Schedule list cards |
| `surfaceContainer` | `#1D221E` | Bottom bars, docked player, paused cards |
| `surfaceContainerHigh` | `#232925` | Active program & recording cards |
| `surfaceContainerHighest` | `#2D342F` | Recessed chips & wells |
| `outline` | `#848A80` | Input borders |
| `outlineVariant` | `#333A34` | Hairline 1dp borders & dividers |
| `error` / `errorContainer` | `#F2B8B5` / `#4A1A18` | Failed recordings & validation errors |

### Extended Semantic Roles (`LocalRadioColors`)
| Role | Light | Dark | Usage |
|---|---|---|---|
| `liveRed` | `#C62828` | `#EF5350` | Live pulsing dot, Stop Recording button background, live progress track |
| `onLiveRed` | `#FFFFFF` | `#FFFFFF` | High-contrast white label/icon on Stop Recording button (always ≥ 4.5:1) |
| `liveSurface` | `#FDF2F1` | `#2B1818` | Soft broadcast-crimson tint for currently recording card (distinct from `errorContainer`) |
| `onLiveSurface` | `#4E1212` | `#FCDADA` | Live status text on `liveSurface` |
| `liveBorder` | `#E5A49E` | `#7A3533` | 1.5dp border framing a live recording card |

---

## Typography (`BigType` in `ui/Theme.kt`)
- **Families**: Bundled Arabic UI sans-serif (`IBM Plex Sans Arabic` / fallback clean sans-serif) for all interface controls, paired with a display serif (`Amiri`) used sparingly for the app masthead and empty-state hero.
- **Hierarchy** (clear step ratios — never flat):
  - `displaySmall`: `36sp` / `44sp` line-height, Bold, `fontFeatureSettings = "tnum"` — program clock times
  - `headlineSmall`: `24sp` / `34sp` line-height, Bold — screen hero & empty state headings
  - `titleLarge`: `22sp` / `32sp` line-height, Bold — top app bar & card program names
  - `titleMedium`: `18sp` / `26sp` line-height, SemiBold — section headers & schedule row titles
  - `titleSmall`: `15sp` / `22sp` line-height, SemiBold — period headers & compact subtitles
  - `bodyLarge`: `17sp` / `26sp` line-height, Normal — primary descriptions & next-recording status
  - `bodyMedium`: `15sp` / `23sp` line-height, Normal — secondary metadata & explanations
  - `bodySmall`: `14sp` / `20sp` line-height, Normal — captions, file sizes, timestamps (`tnum` when numeric)
  - `labelLarge`: `16sp` / `22sp` line-height, SemiBold — primary buttons & FAB
  - `labelMedium`: `13sp` / `18sp` line-height, SemiBold — status pills & filter chips

---

## Shapes, Surfaces & Spacing
- **Shapes (`RadioShapes`)**: `small = 10.dp`, `medium = 16.dp`, `large = 20.dp`, `extraLarge = 28.dp`.
- **Large interactive triggers** (time picker card, folder picker card): `RoundedCornerShape(16.dp)` tonal surface with `1.dp` `outlineVariant` border — never stretched `CircleShape` pills.
- **Cards**: `16.dp` radius with `1.dp` `outlineVariant` border (`0.dp` shadow on tonal surface step) so cards read crisply in both Light and Dark modes.
- **Touch targets**: Minimum `48.dp` on all controls; `52–56.dp` on primary action buttons and playback controls.
- **Insets**: Every `bottomBar` and bottom sheet applies `.navigationBarsPadding()`, and form screens apply `.imePadding()`.

---

## Motion & Feedback
- **Screen transitions**: RTL-aware `AnimatedContent` slide + fade in `MainActivity.kt` (forward pushes from left/end, back pops to left/end in RTL).
- **Live indicator**: Gentle breathing dot (`rememberInfiniteTransition`) + `LinearProgressIndicator` on active server sync banners and live `"على الهواء الآن"` schedule pills.
- **State reveals**: `animateContentSize()` for expanding day-of-week chips, optional folder pickers, and sync banners; `Modifier.animateItem()` in `LazyColumn`.
- **Haptics**: Light `HapticFeedbackType.TextHandleMove` feedback on stepper adjustments and switch toggles.

---

## Shared Components (`ui/Common.kt`)
- `FolderPickerField` — single consistent SAF folder selector shared by `EditorScreen` and `SchedulePickerScreen`.
- `MinuteStepper` — accessible `−` / `+` numeric stepper with disabled bounds and semantics, shared by `EditorScreen` and `SettingsScreen`.
- `StatusPill` — compact rounded semantic badge (`على الهواء الآن`, `مضاف`, `ناقص`, `أُوقف يدوياً`, `فشل`, `خطوة مطلوبة`).
- `LivePulseDot` — gently pulsing broadcast/sync indicator dot.
- `SectionHeader` — consistent emerald/muted section heading with comfortable top/bottom rhythm.
- `DownloadIcon`, `RadioIcon`, `ClockIcon`, `RewindIcon`, `ForwardIcon` — custom Compose `ImageVector` glyphs keeping runtime dependencies minimal.
