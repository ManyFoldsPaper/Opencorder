# Development Log

Chronological record of how Opencorder 1.0.0 was built, problems found, and what was
actually verified. Newest entries are appended at the bottom.

## Environment

- Host: Linux x86_64 (Arch-based), `/dev/kvm` present.
- JDK: Temurin 17 (`/home/rayyan/AITOOLS/android/jdk`) used for all Gradle runs.
- Android SDK: platform `android-35`, build-tools `35.0.0`.
- Gradle: 8.13 wrapper; AGP 8.7.3; Kotlin 2.0.21.
- No physical Android device was connected at any point.

## 2026-12-18 — Scaffolding and implementation

- Created the single-module project (`:app`), package `com.opencorder.app`, minSdk 26,
  target/compileSdk 35, JDK 17 toolchain, Compose Material 3 (BOM 2024.12.01), R8 release
  build with resource shrinking, release signing via committed `keystore/opencorder.jks`.
- Wrote core models (`QualityPreset`, `AudioSource`, `OrientationMode`, `StorageKind`,
  `RecordingConfig` with effective/clamped values, `ConfigOptions`).
- Wrote `VideoConfigCalculator` (short-edge sizing, 16-px alignment, fallback ladder) and
  `EncoderSelector` (hardware-first H.264 selection, capability checks, size-only pass).
- Wrote `MuxerController` (synchronised MediaMuxer access, bounded pending queue until all
  tracks are added, strictly increasing PTS per track).
- Wrote `RecordingEngine`: MediaProjection → VirtualDisplay(surface) → MediaCodec H.264
  surface input → muxer; optional AudioRecord → AAC-LC; pause by surface detach + PTS shift;
  audio EOS via frame-count timestamp; bounded joins and forced codec stop on timeouts.
- Wrote `RecordingService`: foreground service started and foregrounded *before*
  `getMediaProjection`, `mediaProjection` (+ `microphone` on API 30+) FGS types, ongoing
  notification with chronometer/pause/stop, 5-second free-space monitor, publish-on-stop,
  fallback handling, library insertion, shared `RecordingStateHolder` updates.
- Wrote `AudioCapture` (mic, `AudioPlaybackCapture` API 29+, legacy `REMOTE_SUBMIX` for
  optional root helper), `StorageLocations`, `RecordingPublisher` (app library, MediaStore
  shared Movies, SAF tree, with fallback to app library), `RecordingsRepository` (JSON
  index, prune, rename, delete), `ThumbnailLoader` (single-thread decoder + LruCache).
- Wrote `RootManager` (real `su -c id` detection, module-presence check, reversible
  systemless module install/remove for API 26–28 only) and `OpencorderTileService`
  (`PendingIntent` overload on API 34+).
- Wrote `MainActivity`, `SettingsStore`, `OpencorderApp`, Compose theme/components and Home,
  Library, Settings screens; manifest with no `INTERNET` permission; adaptive icon and
  notification icon vectors; backup exclusion rules.
- Policies written into the code and docs: protected content is never bypassed; root mode
  is optional and only for the legacy audio helper; recording is always user-initiated.

### Problems found and fixed during implementation

- Audio muxer track index was initially a local; moved to a volatile field shared by
  drain/write path so the muxer receives the right track index.
- First `compileDebugKotlin` failed on three small errors (missing `Column` import in the
  root composable; unused/broken destructuring helper in Settings; Quick Settings intent
  constant handled via literal action with fallback). Fixed; debug build then succeeded.
- Moved launcher icons from `mipmap-anydpi` to `mipmap-anydpi-v26`: adaptive icons are
  API 26+ resources, so this is the correct qualifier (initial move to unqualified
  `mipmap-anydpi` broke release resource linking; corrected).
- `ThumbnailLoader`: removed an always-true null check flagged by the compiler.
- `RecordingService`: added missing `executor.shutdown()` in `onDestroy`; removed redundant
  chronometer arithmetic.
- `RecordingEngine.audioLoop`: simplified loop exit logic to a single `while (true)` with
  `stopRequested` break points.
- Added a free-space gate in `MainActivity.initiateRecording()` (refuse to start when less
  than max(150 MB, one minute estimate) is available), matching the docs and checklist.
- Lint: added suppression for `StartActivityAndCollapseDeprecated` on the legacy-only
  Intent path (API < 34), guarded `FOREGROUND_SERVICE_TYPE_MICROPHONE` to API 30+, and
  documented the `REMOTE_SUBMIX` constant usage. Release lint passes with 0 errors.

## 2026-12-18 — Builds, tests and packaging

- `./gradlew :app:assembleDebug` — success.
- `./gradlew :app:testDebugUnitTest :app:assembleAndroidTest` — first run: 26 tests, 2
  failed; both were wrong expectations in the tests, not production defects:
  - `CoreLogicTest.unique file names...` expected `rec.mp4` for a name that did not exist
    in the temp dir (the function correctly returned the free `fresh.mp4`).
  - `VideoConfigCalculatorTest.ladder...` assumed a 360 request produces only `[360]`,
    but the ladder intentionally includes lower fallbacks `[360, 240]`.
  Tests were corrected; second run: **26 tests, 26 passed, 0 failed**; androidTest APK
  compiled.
- `./gradlew :app:assembleRelease :app:lintRelease` — success; lint 0 errors.
- Release APK inspected:
  - `app/build/outputs/apk/release/app-release.apk`, **1,205,857 bytes**.
  - `apksigner verify --verbose`: verifies; APK Signature Scheme **v2: true** (v1/v3 not
    enabled by AGP defaults for minSdk 26).
  - `aapt2 dump badging`: package `com.opencorder.app`, versionCode 1, versionName 1.0.0,
    compileSdk 35, targetSdk 35, minSdk 26, four ABIs listed (only AndroidX graphics path
    stub native library), launchable `MainActivity`, application label `Opencorder`.
  - Requested permissions: `RECORD_AUDIO`, `FOREGROUND_SERVICE`,
    `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `FOREGROUND_SERVICE_MICROPHONE`,
    `POST_NOTIFICATIONS`, `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28), plus AndroidX's
    internal `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. **No `INTERNET`.**
  - The platform implies `READ_EXTERNAL_STORAGE` (maxSdk 28) from `WRITE_EXTERNAL_STORAGE`;
    it is not separately requested and is only relevant on Android 8–9 legacy shared
    storage.

## 2026-12-18 — Emulator attempt and device testing

- No physical Android device was connected (`adb devices` empty). No hardware encoder,
  microphone, SD card slot or root environment was available for manual testing.
- Installed the Android emulator and an API 35 x86_64 system image via `sdkmanager` to
  attempt an automated smoke test. Outcome and any results are recorded below once the
  download/run completes (see "Emulator run" section appended at the end of this file and
  the release notes).

## What remains unverified after 1.0.0

Recorded here so future maintainers do not mistake unit tests or docs for device proof:

1. End-to-end screen recording on physical hardware (hardware encoder, pause/resume output
   integrity, audio/video sync over long recordings, rotation behaviour).
2. Real microphone and `AudioPlaybackCapture` capture; protected/opted-out app behaviour.
3. SD-card hot-removal and SAF permission revocation during publish (logic is tested only
   by reading and fallback design, not on a card).
4. MediaStore legacy path on Android 8–9 and permission-denied handling.
5. Quick Settings tile behaviour on OEM skins.
6. Root helper module install/boot/removal on a rooted Android 8–9 device (experimental).
7. CPU/memory/battery benchmarks on low-end devices.

## 2026-12-19 — Emulator verification run (API 35) and timestamp fix

A previous emulator attempt was interrupted by a host crash; the AVD `opencorder35` was
relaunched (`-no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -memory 3072
-cores 4`, Android 15 / API 35, x86_64, 1080×2400) and booted in 54–81 s. No physical
device was available.

- Installed the signed release APK (`adb install -r`) and drove the UI with
  `uiautomator dump` + `adb shell input tap`; captured real screenshots into
  `docs/screenshots/` (`home.png`, `library.png`, `settings.png`, `settings-storage.png`).
- **Instrumented tests on emulator:** `./gradlew :app:connectedDebugAndroidTest` →
  "Starting 3 tests on opencorder35(AVD) - 15 / Finished 3 tests",
  `tests=3 failures=0 errors=0 skipped=0` (`AppInstrumentedTest`). This installs the debug
  app + test APK; the release APK was reinstalled afterwards.
- **Recording smoke test 1 (pre-fix, release APK):** Start → notification-permission
  prompt (ALLOW) → MediaProjection "Entire screen" → START. Foreground notification
  (`Recording screen`, `720×1600 · 30 fps · No audio`) appeared; in-app pause showed
  "Paused", resume continued; Stop published
  `Opencorder_20261219_135711.mp4` (183,008 bytes) to the app library and Library UI.
  `ffprobe` showed 46 video frames spanning 0–29.95 s with container duration 30.227 s
  (MediaMuxer/MP4 rebased the single track), **but the library index recorded
  `durationMs` = 180,741 ms (3:00)** — the raw MediaCodec timestamps (absolute monotonic
  clock) had been passed straight to the muxer and used for the duration. The Library
  screen therefore displayed `03:00 · 720×1600 · 179 KB` for a 30 s clip. A second ~9.6 s
  recording was indexed as 387,156 ms. **Root cause:** MediaCodec surface input stamps
  frames with the device's monotonic clock; `RecordingEngine` shifted only paused
  intervals, never rebased to the first frame, and did not exclude paused time from its
  duration, while the audio track starts at zero (so video and audio timestamps were on
  different origins).
  - **Fix:** added pure-logic `PtsNormalizer` and 6 unit tests; `RecordingEngine` now maps
    every video PTS to `(raw - firstRaw)` minus accumulated paused time, leaving frames
    in flight at resume unshifted. Library duration is computed from mapped timestamps.
- **Rebuild + tests:** `./gradlew :app:testDebugUnitTest :app:assembleRelease` — BUILD
  SUCCESSFUL; **32 tests, 32 passed, 0 failed** (12 `VideoConfigCalculatorTest`,
  14 `CoreLogicTest`, 6 `PtsNormalizerTest`); release APK **1,205,857 bytes** (unchanged
  size, new content/checksum).
- **Recording smoke test 2 (post-fix, release APK reinstalled after `pm clear`):**
  ~10–11 s recording (notification permission granted again after clear, then "Entire
  screen" → START → timer showed `Recording 00:10` → Stop). Library entry
  `Opencorder_20261219_141045.mp4`: 11,586 ms, 116,917 bytes. `ffprobe`: H.264 720×1600,
  24 frames, first video PTS `0.000000`, last PTS `10.795856`, container duration
  `12.236 s` (~1.4 s stop lag on the software emulator). Video timestamp inflation is
  fixed. No audio track ("No audio").
- **UI check:** another short (~8 s) recording via the UI; Library screen showed
  "1 recording · 110 KB", duration `00:08`, `720×1600`, thumbnail from the real MP4,
  date and "No audio". Home showed "Saved: …mp4" and latest-recording card after Stop.
- **Still not exercised:** audio (emulator `-no-audio`), hardware encoder, Shared
  Movies/MediaStore output, SAF SD-card output and removal, low-space auto-stop, Quick
  Settings tile, notification action buttons (in-app buttons used), consent cancel,
  rotation mid-recording, Library play/share/rename/delete actions, root mode,
  Android 8–9 paths. The "What remains unverified" list above still applies to physical
  hardware; the emulator run only adds evidence for API 35, software H.264, no-audio,
  app-library recording with pause/resume and stop.
