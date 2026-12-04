# AGENTS.md — RadioRecorder

Guide for AI agents and contributors working on **مسجّل إذاعة القرآن (Quran Radio Recorder)** — a server-backed Android app that records daily programs from **إذاعة القرآن الكريم من القاهرة** (98.2 FM, Cairo) 24/7 on an Oracle Cloud VPS (`radio.omarhomelab.uk`) and downloads MP3 episodes to the user's phone.

## Stack & Environment

- **Server (`server/`):** Go `1.23+`, pure-Go SQLite (`modernc.org/sqlite`), Caddy (automatic Let's Encrypt HTTPS), `systemd`.
- **Android Client (`app/`):** Android (`minSdk = 29`, `targetSdk = 35`, `compileSdk = 35`), Kotlin `2.1.0`, AGP `8.7.3`, JDK `17`.
- **UI:** Jetpack Compose (Material 3, Compose BOM `2024.12.01`), strictly Arabic (`ar-EG`), RTL.
- **Runtime dependencies:** Compose, `activity-compose`, `core-ktx`, `work-runtime-ktx`, `kotlinx-coroutines-android`, `okhttp3`. Keep runtime dependencies minimal—do **not** add DI frameworks (Hilt/Koin), Room, or Retrofit unless explicitly requested.
- **Test dependencies (JVM only):** JUnit 4, `org.json:json`, OkHttp `mockwebserver`, `kotlinx-coroutines-test`.

## Fast Verification Commands

Run these before concluding any code change:

```bash
# Go server
cd server && go test -v ./... && go build ./cmd/radiorecorder

# Android (Linux / macOS / CI)
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug

# Android (Windows PowerShell)
.\gradlew.bat --no-daemon testDebugUnitTest lintDebug assembleDebug
```

Local Android prerequisites: JDK 17 (`JAVA_HOME`) and Android SDK 35 (`ANDROID_HOME` or `local.properties` with `sdk.dir=...`).

## Codebase Map

### Server (`server/`)

| Path | Responsibility |
|---|---|
| `cmd/radiorecorder/main.go` | Process entrypoint wiring SQLite store, 24/7 stream recorder, Cairo schedule syncer, and HTTP API server. |
| `internal/recorder/recorder.go` | Continuous 24/7 MP3 capture into UTC 1-minute segments (`segments/YYYY-MM-DD/HH-MM.mp3`), reconnect backoff, outage gap logging, and 30-day retention pruning. |
| `internal/schedule/schedule.go` | Fetches daily Cairo schedule from `api.misrquran.gov.eg` at `01:30 Africa/Cairo` + every 3h, normalizes titles/IDs (`prog_<sha1>`), computes Cairo wall-clock UTC bounds. |
| `internal/slicer/slicer.go` | Inspects segment coverage + logged gaps for any `[fromMs, toMs)` window and provides zero-copy `MultiSegmentReader` (`io.ReadSeeker`) for HTTP `Range` downloads. |
| `internal/audio/id3.go` | Generates UTF-16LE ID3v2.3 tags (`TIT2`, `TALB`, `TPE1`, `TYER`) prepended to downloaded MP3s. |
| `internal/api/api.go` | Bearer-token-authenticated REST API (`/healthz`, `/api/status`, `/api/schedule`, `/api/episodes`, `/api/episodes/{id}.mp3`, `/api/clip`, `/api/clip/status`). |
| `deploy/` | `Caddyfile`, `radiorecorder.service`, and `setup-vps.sh` for Oracle Cloud Ubuntu 24.04 provisioning. |

### Android Client (`app/src/main/java/com/oforomar/radiorecorder/`)

| Path | Responsibility |
|---|---|
| `App.kt` | Initializes `Repo`, creates notification channels, schedules periodic `WorkManager` sync, releases unused SAF permissions. |
| `model/Models.kt` | `Program`, `ScheduleItem`, `ScheduleFeed`, `ServerEpisode`, `ServerStatus`, `ClipStatus`, `Recording`, `RecStatus`, day-of-week bitmask, JSON serialization. |
| `data/Repo.kt` | Singleton state (`StateFlow`) with background `AtomicFile` writes (`programs.json`, `recordings.json`) and `SharedPreferences` (server URL, Bearer token, Wi-Fi-only toggle, dismissed remote IDs). |
| `data/ServerClient.kt` | OkHttp client for `radio.omarhomelab.uk` with Bearer auth, JSON parsers, streaming MP3 downloads, and Arabic error mapping. |
| `data/ScheduleSync.kt` | Fetches normalized daily/archive schedules from the server, caches today's schedule to `cached_schedule.json`, and updates shifted program slots (±90 min). |
| `data/EpisodeSync.kt` | Pure episode/clip download planning + streaming download into MediaStore/SAF storage with deduplication and live `StateFlow` sync state. |
| `sync/SyncWorker.kt` | `WorkManager` `CoroutineWorker` for periodic (2h, Wi-Fi aware) and on-demand background episode downloads. |
| `data/ProgramActions.kt` | Orchestrates program/recording/settings mutations across `Repo`, `SyncScheduler`, and `Folders`. |
| `record/MediaFiles.kt` | SAF custom folders (`Folders`), MediaStore `Music/إذاعة القرآن/<program>/` fallback, and ID3v2.3 tag helper (`Id3`). |
| `record/Notifier.kt` | Notification channels and download-complete / error notifications. |
| `ui/MainActivity.kt` | Single-activity Compose host with `rememberSaveable` `Screen` navigation and `PlayerViewModel`. |
| `ui/HomeScreen.kt` | Subscribed programs list, live sync banner, token setup prompt, off-main-thread SAF checks, server status test dialog. |
| `ui/SchedulePickerScreen.kt` | Searchable schedule & 30-day archive picker with date switcher, subscribe + immediate episode download. |
| `ui/EditorScreen.kt` | Add/edit custom-time program (name, time, duration, weekdays, SAF folder). |
| `ui/RecordingsScreen.kt` | Local downloaded recordings (player, share, delete) + available server episodes with one-tap download. |
| `ui/SettingsScreen.kt` | Server URL, Bearer API token + connection test, Wi-Fi-only auto-download toggle, lead/trail padding minutes. |
| `ui/Common.kt`, `ui/Theme.kt` | Shared Compose widgets (`TimePickerDialog`, `Player`, etc.) and Material 3 theme. |
| `util/Ar.kt` | Arabic (Egypt) formatting with Arabic-Indic digits (`٠١٢٣٤٥٦٧٨٩`) and Saturday-first week order. |

## Non-Negotiable Invariants

1. **Never rotate, delete, or gitignore `app/debug.keystore`.** It is intentionally committed so every CI APK installs cleanly over previous builds without losing user programs.
2. **Preserve JSON backward compatibility.** Existing user devices have older `programs.json` and `recordings.json` files. Always read new fields with `optString`/`optInt`/`optBoolean` defaults and test against `app/src/test/resources/fixtures/legacy_*.json`.
3. **Arabic RTL & inline strings convention.** All UI copy is Arabic (Egypt) with Arabic-Indic digits formatted through `Ar`. UI strings are intentionally inline in Kotlin (only `app_name` lives in `res/values/strings.xml`)—do not migrate them to `strings.xml` unless asked.
4. **Wall-clock scheduling.** Store program times as wall-clock `(hour, minute)` and convert with `Africa/Cairo` `ZoneId` so Egypt's DST transitions work automatically.
5. **Repeated schedule titles.** Titles like `القرآن المجود` and `ابتهال` air multiple times per day. Always match only the user's specific slot using `slotMinutes` and `circularMinuteDiff` (±90 min)—both on the server and in the Android client.
6. **Radiojar stream reconnects.** Always reconnect to the base URL `https://stream.radiojar.com/8s5u5tpdtwzuv` (never a cached redirect URL) because Radiojar issues short-lived tokenized redirect targets.

## Testing Guidelines

- **Keep pure logic separate from Android APIs.** Follow the seam pattern in `ServerClient` (injectable `OkHttpClient`/`baseUrl`/`apiToken`/`OutputStream`) and `EpisodeSync` (`selectPendingScheduleEpisodes`, `customOccurrences`) so logic runs on the JVM in milliseconds.
- **Avoid Android static init in pure helpers.** Use lazy/getter properties (like `Folders.musicInitialUri`) so JVM tests can call sibling pure helpers without `Method ... not mocked`.
- **Add/update unit tests for every bug fix or feature** in both `server/` (`go test ./...`) and `app/src/test/` (`MockWebServer` + fixtures). Never make live network calls in unit tests.
