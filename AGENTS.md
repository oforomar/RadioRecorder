# AGENTS.md — RadioRecorder

Guide for AI agents and contributors working on **مسجّل إذاعة القرآن (Quran Radio Recorder)**, a small Android app that records daily programs from **إذاعة القرآن الكريم من القاهرة** (98.2 FM, Cairo).

## Stack & Environment

- **Platform:** Android (`minSdk = 29`, `targetSdk = 35`, `compileSdk = 35`), Kotlin `2.1.0`, AGP `8.7.3`, JDK `17`.
- **UI:** Jetpack Compose (Material 3, Compose BOM `2024.12.01`), strictly Arabic (`ar-EG`), RTL.
- **Runtime dependencies:** Compose, `activity-compose`, `core-ktx`, `kotlinx-coroutines-android`, `okhttp3`. Keep runtime dependencies minimal—do **not** add DI frameworks (Hilt/Koin), Room, or Retrofit unless explicitly requested.
- **Test dependencies (JVM only):** JUnit 4, `org.json:json`, OkHttp `mockwebserver`, `kotlinx-coroutines-test`.

## Fast Verification Commands

Run these before concluding any code change:

```bash
# Linux / macOS / CI
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug

# Windows (PowerShell)
.\gradlew.bat --no-daemon testDebugUnitTest lintDebug assembleDebug
```

Local prerequisites: JDK 17 (`JAVA_HOME`) and Android SDK 35 (`ANDROID_HOME` or `local.properties` with `sdk.dir=...`).

## Codebase Map

| Path | Responsibility |
|---|---|
| `App.kt` | Initializes `Repo` once for the process, creates notification channels, publishes interrupted recordings, releases unused SAF permissions off-main-thread. |
| `model/Models.kt` | `Program`, `ScheduleItem`, `ScheduleFeed`, `Recording`, `RecStatus`, day-of-week bitmask (`ALL_DAYS`, `DayOfWeek.bit()`), JSON serialization. |
| `data/Repo.kt` | Singleton state (`StateFlow`) with ordered background-thread `AtomicFile` writes (`programs.json`, `recordings.json`) and `SharedPreferences`. |
| `data/ProgramActions.kt` | Orchestrates multi-step program/recording/settings mutations across `Repo`, `Scheduler`, `RecorderService`, and `Folders`, plus pure status-message formatting. |
| `data/ScheduleSync.kt` | Fetches 24h schedule directly from `api.misrquran.gov.eg`, caches to `cached_schedule.json`, matches & auto-updates shifted program slots (±90 min). |
| `schedule/Scheduler.kt` | Wall-clock `nextOccurrence()` calculation (DST-safe), `AlarmManager.setAlarmClock` arming, catch-up, and daily `01:30 Africa/Cairo` sync alarm. |
| `schedule/ScheduleSyncJob.kt` | Network-aware `JobService` (`NETWORK_TYPE_ANY`, exponential backoff, persisted) so daily background schedule sync retries automatically when connectivity returns. |
| `schedule/Receivers.kt` | `AlarmReceiver` (fires recording or enqueues `ScheduleSyncJob`) and `SystemEventsReceiver` (re-arms on reboot, package replace, clock/timezone/permission change). |
| `record/RecorderService.kt` | `specialUse` foreground service managing concurrent `Session`s, end-time cancellation, progress notifications, and test recordings. |
| `record/StreamRecorder.kt` | Byte-for-byte MP3 stream copy with reconnect backoff, gap accounting, wake/wifi locks, and error classification. |
| `record/RecorderState.kt` | In-process `StateFlow` of active recordings and test recording results. |
| `record/MediaFiles.kt` | SAF custom folders (`Folders`), MediaStore `Music/إذاعة القرآن/<program>/` fallback, and ID3v2.3 tag writer (`Id3`). |
| `record/Notifier.kt` | Notification channels and ongoing/done/failed/missed notifications. |
| `ui/MainActivity.kt` | Single-activity Compose host with `rememberSaveable` `Screen` navigation, `PlayerViewModel` (playback survives rotation), and `lifecycleScope` sync. |
| `ui/HomeScreen.kt` | Thin stateful wrapper + stateless `HomeContent` (program list, active banner, setup health banner, off-main-thread SAF checks, 15s test button). |
| `ui/SchedulePickerScreen.kt` | Thin stateful wrapper + stateless `SchedulePickerContent` (searchable schedule picker with saveable search/dialog state and folder selection). |
| `ui/EditorScreen.kt` | Add/edit program manually (name, time, duration, weekdays, SAF folder). |
| `ui/RecordingsScreen.kt` | Per-program recordings list with built-in audio player, share, and delete. |
| `ui/SettingsScreen.kt` | Lead/trail padding minutes and custom stream URL. |
| `ui/Common.kt`, `ui/Theme.kt` | Shared Compose widgets (`TimePickerDialog`, `FolderPickerRow`, etc.) and Material 3 theme. |
| `util/Ar.kt` | Arabic (Egypt) formatting with Arabic-Indic digits (`٠١٢٣٤٥٦٧٨٩`) and Saturday-first week order. |
| `util/Health.kt` | Checks notifications, exact alarms, battery optimization, and OEM autostart settings. |

## Non-Negotiable Invariants

1. **Never rotate, delete, or gitignore `app/debug.keystore`.** It is intentionally committed so every CI APK installs cleanly over previous builds without losing user programs.
2. **Preserve JSON backward compatibility.** Existing user devices have older `programs.json` and `recordings.json` files. Always read new fields with `optString`/`optInt`/`optBoolean` defaults and test against `app/src/test/resources/fixtures/legacy_*.json`.
3. **Arabic RTL & inline strings convention.** All UI copy is Arabic (Egypt) with Arabic-Indic digits formatted through `Ar`. UI strings are intentionally inline in Kotlin (only `app_name` lives in `res/values/strings.xml`)—do not migrate them to `strings.xml` unless asked.
4. **Wall-clock scheduling.** Store program times as wall-clock `(hour, minute)` and convert with `ZoneId` when scheduling so Egypt's DST transitions work automatically.
5. **Repeated schedule titles.** Titles like `القرآن المجود` and `ابتهال` air multiple times per day. Always match only the user's specific slot using `slotMinutes` and `ScheduleSync.circularMinuteDiff`—never match every airing of a repeated title.
6. **Cleartext HTTP streams.** `res/xml/network_security_config.xml` intentionally allows cleartext HTTP because Radiojar redirects `https://` stream links to `http://` servers.
7. **Background reliability.** Keep `AlarmManager.setAlarmClock` for program alarms and `FOREGROUND_SERVICE_SPECIAL_USE` in `AndroidManifest.xml`; always re-arm the next occurrence *before* starting a recording or sync so a single failure never breaks the chain.

## External Contracts

- **Daily Schedule API:** `POST https://api.misrquran.gov.eg/api/RadioProgrammeSchedule/GetByDay` with body `{}` and `Origin`/`Referer` set to `https://misrquran.gov.eg`. Returns `{"isSuccess": true, "data": [{"day": "YYYY-MM-DD...", "title": "...", "fromTime": "hh:mm AM|PM", "toTime": "hh:mm AM|PM"}]}`.
- **Live Radio Stream:** Default `https://stream.radiojar.com/8s5u5tpdtwzuv` (MP3; redirects to short-lived tokenized URLs, so reconnects must always request the base URL).

## Testing Guidelines

- **Keep pure logic separate from Android APIs.** Follow the seam pattern in `Scheduler.nextOccurrence`, `ScheduleSync.parseApiFeed` / `computeProgramUpdates` / `fetchFeed`, and `StreamRecorder.copyStream` (injectable clock, `OkHttpClient`, `OutputStream`, or pure data inputs) so logic runs on the JVM in milliseconds.
- **Avoid Android static init in pure helpers.** Use lazy/getter properties (like `Folders.musicInitialUri`) so JVM tests can call sibling pure helpers without `Method ... not mocked`.
- **Add/update unit tests for every bug fix or feature** under `app/src/test/java/com/oforomar/radiorecorder/` using `MockWebServer` and golden fixtures in `app/src/test/resources/fixtures/`. Never make live network calls in unit tests.

## CI & Releases

- **Pull requests (`.github/workflows/ci.yml`):** Run `testDebugUnitTest`, `lintDebug`, and `assembleDebug` without publishing a release.
- **Push to `main` (`.github/workflows/build.yml`):** Runs `testDebugUnitTest`, `lintDebug`, and `assembleDebug`, then publishes `RadioRecorder-<run_number>.apk` as the latest GitHub Release.
