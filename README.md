# مسجّل إذاعة القرآن — Quran Radio Recorder

An Android app that records programs from **إذاعة القرآن الكريم من القاهرة** (98.2 FM, Cairo) at a time you set, and saves each recording under the program's name.

The one thing it does:

1. Pick a program from today's live station schedule (or enter a manual time, duration, and optional save folder).
2. It records every day at that time and saves `<name> 2026-10-18.mp3` in that program's folder — by default `Music/إذاعة القرآن/<name>/`.
3. When the station shifts a synced program's time (Ramadan, summer, winter), the app refreshes the schedule automatically (or you can tap the time on the card to adjust it manually).

## How it works

- **Source:** the station's official internet simulcast (MP3), copied byte-for-byte to the file — no microphone, no re-encoding, no quality loss.
- **Schedule sync:** fetches the 24-hour schedule directly from `api.misrquran.gov.eg`, caches it locally for offline browsing, and updates synced programs whose time slot shifted (matching only the specific slot within ±90 minutes for repeated titles). Syncs on app resume (when stale) and via a daily background alarm at `01:30 Africa/Cairo`.
- **Timing:** one `AlarmManager.setAlarmClock` alarm per program, always aimed at its next airing. Times are stored as wall-clock times and converted with the phone's time zone at scheduling time, so Egypt's summer-time switch is handled automatically.
- **Recording:** a foreground service (`specialUse`) with a wake lock. On a dropped connection it reconnects with backoff and keeps appending to the same file; gaps are reported as "partial".
- **Resilience:** alarms are re-armed on reboot, app update, clock/time-zone change and every app launch. If the phone restarts mid-program, the rest of the program is still recorded. If the process is killed, what was recorded so far is still saved.
- **Save location per program:** chosen with Android's folder picker (phone storage or SD card); the app keeps a persistent write permission for it. If that folder is later deleted or the permission is lost, recordings fall back to the default Music folder, and the home screen and the recording itself say so. Permissions no program or recording uses any more are released.
- **Padding:** starts 1 minute early and runs 2 minutes late by default (Settings).
- **Setup checks:** the home screen shows what still needs allowing (notifications, battery optimisation, autostart on Xiaomi/Oppo/Realme/Infinix/Tecno/Huawei phones) with a button for each.

Android 10 or newer.

## Getting the APK

Every push to `main` runs tests, lint, builds the app on GitHub Actions, and publishes it as a release.
On the phone, open **Releases → latest**, download `RadioRecorder-N.apk`, and install it (allow "install unknown apps" for the browser once).

Builds are signed with the fixed key in `app/debug.keystore`, so each new build installs over the previous one and keeps your programs.

## Building & testing locally

Requires JDK 17 and Android SDK 35 (or Android Studio).

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
```

See [AGENTS.md](AGENTS.md) for architecture invariants, external API contracts, and contributor/agent guidelines.

## Code map

| Path | What |
|---|---|
| `App.kt` | Application startup, interrupted-recording recovery, unused folder permission cleanup |
| `model/Models.kt` | `Program`, `ScheduleItem`, `ScheduleFeed`, `Recording` models and JSON serialization |
| `data/Repo.kt` | Programs, recordings, settings (background `AtomicFile` JSON + `SharedPreferences`) |
| `data/ProgramActions.kt` | Program/recording/settings mutation orchestration across `Repo`, `Scheduler`, `RecorderService`, and `Folders` |
| `data/ScheduleSync.kt` | Direct `misrquran.gov.eg` schedule fetch, offline cache, ±90m slot matching |
| `schedule/Scheduler.kt` | Next-airing computation, alarm arming, catch-up, daily Cairo sync alarm |
| `schedule/ScheduleSyncJob.kt` | Network-aware background `JobService` with offline retry and exponential backoff |
| `schedule/Receivers.kt` | Alarm firing, daily schedule sync trigger, reboot / time change re-arming |
| `record/RecorderService.kt` | Foreground service running all active recordings |
| `record/StreamRecorder.kt` | Stream → file copy, reconnects, gap accounting |
| `record/RecorderState.kt` | Live in-process state for active recordings and test runs |
| `record/MediaFiles.kt` | File creation (SAF folder or MediaStore Music), folder permissions, ID3v2.3 tag |
| `record/Notifier.kt` | Notification channels and recording status notifications |
| `ui/` | Jetpack Compose screens (Arabic, right-to-left): Home, Schedule Picker, Editor, Recordings, Settings |
| `util/Ar.kt` | Arabic (Egypt) time, duration, date, and Arabic-Indic digit formatting |
| `util/Health.kt` | Setup checks and OEM autostart / battery / notification settings intents |

## Testing reliability on a device

```bash
adb shell dumpsys deviceidle force-idle   # force Doze, then wait for a scheduled program
adb shell dumpsys alarm | grep -A3 radiorecorder
adb shell dumpsys deviceidle unforce
```

Use the in-app **«جرّب التسجيل الآن»** button to confirm the stream URL works on your network.
