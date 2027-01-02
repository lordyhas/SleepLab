# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Run Commands

```bash
# Build debug APK
./gradlew assembleDebug

# Run unit tests
./gradlew test

# Run a single unit test class
./gradlew :app:test --tests "com.lordyhas.sleeplab.ExampleUnitTest"

# Run instrumented tests (requires connected device/emulator).
# Keep the flag: without it Gradle uninstalls the app afterwards, wiping recorded nights on the phone.
./gradlew connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true

# Lint
./gradlew lint

# Clean build
./gradlew clean assembleDebug
```

The app must be tested on a **physical device** — emulators lack proper microphone input for the core snore-detection feature.

## Architecture

Single-module Android app (`app/`) using MVVM + Clean Architecture. Three layers:

### Data layer (`data/`)
- **Entities**: `TreatmentEntity`, `SleepSessionEntity`, `SnoreEventEntity`, `NoiseSampleEntity`
- **DAOs**: One per entity under `data/local/dao/`
- **Repositories**: Thin wrappers around DAOs under `data/repository/`
- **`SettingsRepository`**: SharedPreferences-backed `StateFlow`s for user preferences — manual threshold, auto-calibrate toggle, and tonight's treatment choice (set on the Tonight tab, read when a night starts; resolve it with `SettingsRepository.resolveTreatmentId`)
- **`AppDatabase`**: Room DB v6, named `snore_tracker_database`. Schemas are exported to `app/schemas/` (commit them). **Every schema change needs a `Migration`** in `data/local/Migrations.kt`, appended to `ALL_MIGRATIONS` and covered by `MigrationTest` (androidTest). Only pre-release v1 databases fall back to destructive migration.
- **Factors** (`factors` + `session_factors`): built-ins have a `key` (`BuiltInFactors`, seeded by `MIGRATION_5_6` and the DB `onCreate` callback) and are named via string resources in `ui/components/FactorPicker.kt`; custom ones have a `name`. Tonight's picks live in `SettingsRepository.tonightFactorIds` and are attached by the service when a night starts, then cleared.
- **Per-night settings**: `SleepSessionEntity` stores the `thresholdDb` actually used and the measured `noiseFloorDb` (null = manual threshold), plus `note`, `morningRating` (1–5) and `scoreVersion` (1 = legacy `(avgDb+maxDb)/2`, 2 = `SnoreScore`; show scores via `ui/util/NightScore.kt`, never assume one formula). Each `NoiseSample` stores the `thresholdDb` in force (null before v4). Delete a night with `SleepSessionDao.deleteNight` (removes its events and samples in one transaction).

- **Backup** (`data/backup/`): optional zip files in a folder the user picks (Storage Access Framework, no storage permission), which survive an uninstall. `BackupRepository` snapshots the database (main file + WAL copied inside a transaction, open night dropped), the settings (`SettingsRepository.export`; add new settings there and to `import`) and, only if asked, the clips. Restoring opens the backup with Room, so older ones go through `ALL_MIGRATIONS`, then replaces all rows in one transaction. `BackupNames` (pure, unit-tested) keeps one backup a day for 3 days **per install**: a reinstalled app never rotates away earlier backups. `BackupPreferences` is its own file, excluded from Android's backup. `BackupJobService` runs 2 min after nights, treatments or factors change (observer in `SleepLabApp`); nothing else should trigger automatic backups.

### Service layer (`service/`)
- **`SleepTrackingService`**: Foreground service that manages the sleep session lifecycle (creates/completes `SleepSession`, records `SnoreEvent` and `NoiseSample` rows, holds `PARTIAL_WAKE_LOCK`)
- **`AudioAnalyzer`**: Reads `AudioRecord` at 16 kHz mono PCM-16 in fixed 100 ms frames (timestamped from the stream) and wires the pure detection classes below together. dB values are relative (`20·log10(rms)`), not calibrated SPL — on the test phone a quiet bedroom reads ~5–10.
- **Detector**: **YAMNet** decides what is snoring (no setting; validated on real nights against the rules, which found a fraction of the snoring and some false alarms). The rules below only take over if the model fails to load, and otherwise run for the detection log alone. YAMNet has no level gate on purpose: it hears everything, every 0.5 s.
  - `YamnetClassifier`: Google's YAMNet (AudioSet, 521 classes) via LiteRT `Interpreter` (`com.google.ai.edge.litert:litert` 1.x; 2.x needs Kotlin ≥ 2.4 metadata). Model in `assets/yamnet.tflite` (MediaPipe float32 build, labels embedded): input 15 600 samples (0.975 s) in [-1, 1], output 521 scores; class 38 = Snoring. About 13 ms per window on the test phone.
  - `AudioAnalyzer` keeps the last 0.975 s as floats and every 5 frames hands a copy to a single worker thread (bounded queue, oldest dropped), so inference never stalls the microphone; results come back through a queue drained on the audio thread.
  - `YamnetSnoreTracker` (pure, unit-tested): hysteresis on the Snoring score (start ≥ 0.3, continue ≥ 0.15); each window counts for one 0.5 s hop; runs are cut into bursts of ≤ 10 s.
  - `DetectionLog`: one CSV per night in `filesDir/detection_logs/night_<id>.csv` (no audio; excluded from backup): every YAMNet window (Snoring, Snort, Breathing, Cough, Speech, top class, inference time) plus the bursts YAMNet reported (`Y`) and those the rules would have reported (`R`). Pull it with `adb exec-out run-as com.lordyhas.sleeplab cat files/detection_logs/night_<id>.csv` to check a night.
- **`service/detection/`** rules (pure Kotlin, unit-tested with synthetic signals):
  - `AudioFeatureExtractor`: per-frame level + **low-band ratio** (energy in 60–500 Hz via biquad band-pass / total energy).
  - `SnoreDetector`: frames above threshold *and* low-pitched (ratio ≥ 0.55) form bursts (0.3–4 s); a burst is only reported once 3 bursts repeat at breathing cadence (2–9 s apart, regular). Lone noises, speech and long continuous noise are ignored.
  - `AdaptiveFloor`: with auto-calibrate, re-estimates the floor every 60 s from the last 5 min and moves the threshold by ≤ 2 dB per step.
  - `SnoreScore` (v2): share of the night snoring, weighted by loudness above threshold, √-curved to 0–100.
- **`service/clips/`** — opt-in snore audio (setting `clipsEnabled`, default off): `PcmRingBuffer` keeps 45 s of PCM in `AudioAnalyzer`; each confirmed snore yields a 30 s clip centred on it (ring buffer of 45 s), raised by `ClipGain` (peak to ≈ −1 dBFS, at most +40 dB) because the mic records a bedroom far too low to hear; `ClipBudget` (≤ 10/night, ≥ 5 min apart, loudest wins) decides what is kept; `AacClipEncoder` writes AAC `.m4a`. Clip work runs on a single-thread dispatcher in the service, one clip at a time under a `Mutex` from budget decision to attach (otherwise a clip evicted while encoding stays on disk and gets attached anyway). `ClipRepository` owns `filesDir/clips/<sessionId>/` and `snore_events.clipPath`, applies auto-delete (`clipRetentionDays`, on app start and after each night) and must be used to delete a night's clips. `clips/` is excluded from backup and device transfer.
- **Clip playback** (`ui/components/ClipPlayer.kt`): one `ClipPlayer` per screen (`rememberClipPlayer`: one clip at a time, pauses on `ON_STOP`, released on leave); every clip is shown with `ClipPlayerView` (play/pause, waveform from `ClipWaveformDecoder` + pure `ui/util/Waveform`, progress head, elapsed/total, tap or drag to seek). Don't add another player.
- **`service/bedtime/`**: `BedtimeSchedule` (pure clock maths: next occurrence, `stopAt` = wake-up time or the 12 h `MAX_SESSION_MS` cap), `BedtimeReminder` (inexact daily `AlarmManager.setWindow`; `BedtimeRescheduleReceiver` re-syncs on boot / time change; call `BedtimeReminder.sync` after changing reminder settings), `SleepTrackingTileService` (Quick Settings tile; stops directly, starts by opening the app because a microphone FGS must be started from the foreground). The start delay pauses calibration *and* detection in `AudioAnalyzer`.
- **Launch actions**: reminders and the tile open `MainActivity.launchIntent(context, LaunchAction.X)`; `AppNavHost` routes it to the Tonight tab and `TrackingScreen` starts the night through `rememberStartNightGate` (charger check → mic permission), never by calling the service directly.
- **`NoiseFloorCalibrator`**: Pure Kotlin (unit-tested). With auto-calibrate on, the analyzer feeds it the first 30 s of each night with detection paused; the floor is the 25th-percentile level and threshold = floor + 12 dB, clamped to 35–75 dB. The result is saved on the session and published in `TrackingState`.
- **Reliability**: a night is only closed in `stopTracking()`, so a process killed mid-night leaves a session with `endTime = 0`. `SleepLabApp.recoverInterruptedNights` (app start) closes those with `NightRecovery` (pure, unit-tested: end = last sample/event, score rebuilt from events) or deletes them if under 1 min. `AudioAnalyzer.start()` returns false when the mic can't be opened, and a stream that breaks mid-night is reopened (5 tries) before `onMicrophoneLost`; both end the night through `failTracking()` (`TrackingState.microphoneFailed` + a notification). `BatteryOptimizationCard` (Tonight tab and Settings) sends users to the system page to lift battery restrictions (no `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission).
- **`TrackingState`**: A `data class` held in a static `StateFlow` on `SleepTrackingService.Companion` — this is the shared state bus between the service and the UI; no binder/AIDL needed

### UI layer (`ui/`)
- **Tabs** (`AppNavHost`, routes in `Screen`): **Tonight** = `TrackingScreen`, which shows the live view while recording and otherwise its `idleContent`, `HomeScreen` (morning: last night's card + rating first; evening: start, treatment, factors, tips). Every start goes through `TrackingScreen`'s `rememberStartNightGate`. **Nights** = `NightsScreen` (full history by month, each row with a mini strip of the night and its score; short nights included). **Trends** = `AnalyticsScreen` (calendar, charts, insights, treatment comparison).
- **Pushed screens** (built on `ui/components/SubScreen`): `SettingsScreen` (gear on Tonight) and `TreatmentsScreen` (any "Manage"), both in `ui/screens/treatments/`; `SessionDetailScreen` (the night report).
- **Night report**: `SessionDetailScreen` groups snores into episodes with `ui/util/SnoreEpisodes` (≤ 60 s gap; one event = one breath). Only `SnoreEpisodes.significant` episodes (≥ 30 s and ≥ 3 snores) exist for the UI: lone snores are left out of the report, the chart and every total. The report never lists episodes or individual snores: it shows "Listen to your night", at most 10 of the loudest 30 s clips 5 min apart (`SnoreEpisodes.recordings`). dB tiles live in a collapsed "Technical details" card. The report and the list strips share `ui/util/NightTimeline` (pure, unit-tested): 10 s slots banded quiet / light / loud / very loud by dB above the threshold; a slot inside an episode counts as snoring, so "time snoring" there is episode time, not the stored burst sum. The chart (`NightIntensityChart`, own Canvas drawing, no chart library) is a smooth curve: quiet stays a low slate line, snoring rises and takes its band colour (horizontal gradient, fill faded downwards), the recordings are dots on it. It is touchable and shows the episode at that moment with the closest recording.
- **Short nights**: nights under 1 h (`ui/util/NightStats`) are listed but kept out of every statistic — use `forStats()` for averages, trends and insights.
- The Tonight tab shows a live badge when `trackingState.isTracking == true`
- **Design system**: dark-only night theme in `ui/theme/` (type scale with tabular figures, shapes, full M3 surface tokens, `snoreLevelColor()` severity bands). Shared composables live in `ui/components/` (`NightBackground`, `GlassCard`, `ScreenHeader`, `MetricTile`, `Pill`, `GaugeRing`, `HoldToConfirmButton`, `MorningRatingSelector`, `rememberMicPermissionGate`); duration formatting in `ui/util/Formatters.kt`. Reuse these instead of styling screens ad hoc.
- **Night screen**: `ui/screens/nightscreen/NightScreenActivity` — black, minimum-brightness clock shown while a night is recorded. The live view in `TrackingScreen` opens it after 30 s without a touch (setting `nightScreenEnabled`) or from its pill. It is a **separate activity on purpose**: it alone is shown over the lock screen (`setShowWhenLocked`), so only the clock, stop and "open app" are reachable while locked; `MainActivity` must never get that flag. It does not keep the display on.
- **Insights**: `ui/screens/analytics/Insights.kt` is pure, unit-tested maths (factor impact with ≥ 3 nights each side, week/month trends, rating breakdown, calendar). A night belongs to the evening it started (`nightDayKey` shifts by 12 h), so 00:30 counts for the previous day.
- **Insets**: the outer `Scaffold` in `AppNavHost` has zero content insets and only reserves the bottom bar. Tab screens add the status-bar padding themselves (`WindowInsets.statusBars`); screens with their own `TopAppBar` (Session detail, `SubScreen`) get it from that, and the bar turns solid on scroll. A status-bar scrim drawn last in `AppNavHost` keeps the clock readable over scrolled content.

### Dependency injection
**Hilt is not used**. `SleepLabApp` is a manual DI container — repositories are exposed as lazy properties and ViewModels pull them via `SleepLabApp.instance.*Repository`.

## Key Technical Details

- **minSdk 24**, **compileSdk/targetSdk 37**, Kotlin 2.2.10, AGP 9.3.3
- Annotation processing uses **KSP** (not kapt)
- `NoiseSample` rows are recorded every 10 seconds (the mean level over those 10 s) for the night timeline chart
- All user-facing text lives in `res/values/strings.xml` (EN) and `res/values-fr/strings.xml` (FR); add every new string to both. Escape apostrophes as `\'` or use the typographic `’` — a bare `'` fails `mergeDebugResources`.

## CI / release

- `.github/workflows/ci.yml`: unit tests + lint on every PR and on `main`.
- `.github/workflows/release.yml`: only on pushes to `production` — tests, lint, signed APK (no AAB until the app goes to the Play Store), GitHub Release tagged `v<versionName>` (fails if the tag exists, so bump `versionName`/`versionCode` first).
- Release signing in `app/build.gradle.kts` reads an untracked root `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or the `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD` environment variables; without them release builds are unsigned. Never commit a keystore or its passwords.

## Related repository

Model training lives in a separate repository, [lordyhas/snore-detection](https://github.com/lordyhas/snore-detection) (PyTorch, mel spectrograms, mobile models exported to ONNX). SleepLab currently ships Google's YAMNet; a model of our own from that repository can replace it later behind the same `AudioAnalyzer` hook. The per-night detection logs (and the clips) are the material to label for it.

## Roadmap

Planned work is in `docs/ROADMAP.md`, one phase per branch/PR, each tested on a physical device before the next starts.
