# PRODUCT.md — مسجّل إذاعة القرآن (RadioRecorder)

## Register
Calm, trustworthy daily utility with subtle Cairo broadcast-radio craft.

## Platform
Android (Jetpack Compose, Material 3, `minSdk = 29`, `targetSdk = 35`), strictly Arabic (`ar-EG`), right-to-left (RTL), Arabic-Indic numerals (`٠١٢٣٤٥٦٧٨٩`).

## Product Purpose
Automatically record daily programs from **إذاعة القرآن الكريم من القاهرة (98.2 FM)** into clean MP3 files on the user's phone, syncing automatically with the official Cairo broadcast schedule.

## Users
- Listeners of all ages — especially older family members and daily radio listeners in Egypt and abroad.
- Primary habits: glancing at the home screen to confirm tonight's program is armed, tapping a program from the official weekly schedule, and replaying or sharing saved recordings via WhatsApp or the built-in player.

## Core Jobs per Screen
1. **Home (`HomeScreen`)**: Confirm what records next at a glance, monitor/stop any live recording pinned at the top, open recordings, or add a program.
2. **Schedule Picker (`SchedulePickerScreen`)**: Browse the official 7-day Cairo schedule grouped by broadcast period, search with Arabic normalization, and add a program in 1 tap.
3. **Recordings (`RecordingsScreen`)**: Play, skip (±15s), adjust speed, share, or delete saved episodes without layout jumps.
4. **Editor (`EditorScreen`)**: Fine-tune a program's name, Cairo/local time, duration, weekdays, and save folder.
5. **Settings (`SettingsScreen`)**: Adjust lead/trail safety padding with a live example; keep technical stream URL tucked in an advanced section.

## Product & UX Principles
- **Calm by default**: One clear primary action per screen. Never reuse destructive/error red for healthy live recordings.
- **All-ages legibility**: Generous Arabic typography with comfortable line height (1.35×–1.5×), ≥ 4.5:1 body contrast in both Light and Dark themes, and ≥ 48–52dp touch targets.
- **Guided, never alarming**: Surface Android background/permission health issues one step at a time (`خطوة ١ من N`) instead of a wall of stacked alerts.
- **Safe against accidental taps**: Keep destructive actions (program delete) clearly separated from frequent actions (open recordings, quick time edit).
- **Zero drift**: Preserve inline Egyptian Arabic strings, minimal Gradle runtime dependencies, and full Light/Dark theme parity.
