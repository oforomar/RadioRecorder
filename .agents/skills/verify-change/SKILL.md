---
name: verify-change
description: >-
  Checklist and workflow for implementing, testing, and verifying bug fixes or
  new features in RadioRecorder. Use before finishing any code change in this repo.
---

# Verify RadioRecorder Change

Follow this checklist whenever adding a feature or fixing a bug in `RadioRecorder`:

## 1. Check Invariants First

- **Signing key:** Never modify, rotate, or delete `app/debug.keystore`.
- **Storage compatibility:** Any new field on `Program` or `Recording` must use `opt*` defaults in `fromJson()` and be covered by a legacy fixture test in `app/src/test/resources/fixtures/`.
- **Minimal dependencies:** Avoid adding runtime Gradle dependencies unless explicitly requested.
- **Arabic RTL UI:** Keep copy in Egyptian Arabic, format numbers/times/durations through `Ar`, and keep UI strings inline in Kotlin.
- **Repeated schedule titles:** Always match synced programs by both title/ID and circular time distance (`ScheduleSync.circularMinuteDiff`).

## 2. Keep Logic Testable on the JVM

- Put pure logic behind small seams (injectable clock, `OkHttpClient`, `OutputStream`, or pure input/output functions) rather than coupling to Android `Context` or global singletons.
- Add or update unit tests under `app/src/test/java/com/oforomar/radiorecorder/` using `MockWebServer` and local fixtures—never call live network endpoints from unit tests.

## 3. Run Full Verification

Run the full Gradle verification command and ensure zero test failures, lint errors, or compilation errors:

```bash
# Linux / macOS
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug

# Windows
.\gradlew.bat --no-daemon testDebugUnitTest lintDebug assembleDebug
```

If local JDK 17 / Android SDK 35 is not configured on the current machine, open a PR so `.github/workflows/ci.yml` runs the full suite before merging to `main` (merges to `main` automatically publish a release APK).
