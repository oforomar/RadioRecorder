# PRODUCT.md — مسجّل إذاعة القرآن (RadioRecorder)

## Register
Calm, trustworthy daily utility with subtle Cairo broadcast-radio craft.

## Platform
Android (Jetpack Compose, Material 3, `minSdk = 29`, `targetSdk = 35`), strictly Arabic (`ar-EG`), right-to-left (RTL), Arabic-Indic numerals (`٠١٢٣٤٥٦٧٨٩`).

## Product Purpose
Record **إذاعة القرآن الكريم من القاهرة (98.2 FM)** 24/7 on a dedicated VPS server and automatically download clean MP3 episodes for the user's chosen programs onto their Android phone, with a 30-day server archive.

## Users
- Listeners of all ages — especially older family members and daily radio listeners in Egypt and abroad.
- Primary habits: glancing at the home screen to confirm subscribed programs are active, browsing the official schedule and 30-day archive to subscribe or download an episode immediately, and replaying or sharing saved recordings via WhatsApp or the built-in player.

## Core Jobs per Screen
1. **Home (`HomeScreen`)**: Confirm subscribed programs at a glance, monitor active downloads/sync, surface missing API token setup calmly, open recordings, or test server connectivity.
2. **Schedule & Archive Picker (`SchedulePickerScreen`)**: Browse the official Cairo schedule and 30-day server archive grouped by broadcast period, search programs, subscribe in 1 tap, or download available episodes immediately.
3. **Recordings (`RecordingsScreen`)**: Play, skip (±15s), adjust speed, share, or delete saved episodes without layout jumps, and download additional episodes available on the server.
4. **Editor (`EditorScreen`)**: Fine-tune a program's name, Cairo broadcast time, duration, weekdays, and save folder.
5. **Settings (`SettingsScreen`)**: Configure server URL, Bearer API token with live connection test, Wi-Fi-only auto-downloads, and lead/trail clipping padding with a live example.

## Product & UX Principles
- **Calm by default**: One clear primary action per screen. Never reuse destructive/error red for healthy sync or live broadcast indicators.
- **All-ages legibility**: Generous Arabic typography with comfortable line height (1.35×–1.5×), ≥ 4.5:1 body contrast in both Light and Dark themes, and ≥ 48–52dp touch targets.
- **Guided, never alarming**: Surface server token setup calmly in a single brass-gold card rather than blocking modals or walls of warnings.
- **Safe against accidental taps**: Keep destructive actions (program delete) clearly separated inside the overflow menu (`⋮`) away from frequent actions (open recordings, quick time edit).
- **Zero drift**: Preserve inline Egyptian Arabic strings, minimal Gradle runtime dependencies, and full Light/Dark theme parity.
