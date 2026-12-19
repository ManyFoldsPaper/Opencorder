# Testing

## Summary for 1.0.0

| Check | Command | Result |
|---|---|---|
| JVM unit tests | `./gradlew :app:testDebugUnitTest` | **32 tests, 32 passed, 0 failed** (12 `VideoConfigCalculatorTest`, 14 `CoreLogicTest`, 6 `PtsNormalizerTest`) |
| Instrumented test compilation | `./gradlew :app:assembleAndroidTest` | **Passed** (`app-debug-androidTest.apk` built) |
| Instrumented tests executed on emulator | `./gradlew :app:connectedDebugAndroidTest` | **3 tests, 3 passed, 0 failed** on `opencorder35` (Android 15 / API 35, x86_64 emulator, debug build) |
| Emulator recording smoke test (signed release APK) | manual/scripted via `adb` on `opencorder35` | **Passed with one bug found and fixed** — see "Device/emulator runs" |
| Debug build | `./gradlew :app:assembleDebug` | **Passed** |
| Release build (R8 + resource shrinking) | `./gradlew :app:assembleRelease` | **Passed** |
| Android Lint (release, errors fail build) | `./gradlew :app:lintRelease` | **Passed** (0 errors; warnings listed in `DEVELOPMENT_LOG.md`) |
| Release APK signature | `apksigner verify --verbose` | **Valid** APK Signature Scheme v2 |
| Manual device checklist | `docs/DEVICE_TEST_CHECKLIST.md` | **Not completed on physical hardware** in the 1.0.0 cycle (no physical device available) |

The exact emulator/device runs performed, including what passed and what failed, are in
the [Development Log](../DEVELOPMENT_LOG.md). Nothing in this document is a claim about
hardware that was not actually run.

## What the JVM unit tests cover

`app/src/test/java/com/opencorder/app/VideoConfigCalculatorTest.kt` (12 tests)

- 16-pixel alignment (`align16`) and aspect-ratio-preserving sizing for portrait/landscape displays
- forced Portrait/Landscape output sizes and transpose symmetry
- capping requested resolution at the display's short edge
- descending short-edge fallback ladder (deduplicated, bounded)
- invalid display dimensions rejected

`app/src/test/java/com/opencorder/app/CoreLogicTest.kt` (14 tests)

- effective values of Low/Balanced/High presets and Custom clamping bounds
- `customized()` carries effective values into Custom
- enum parsing fallbacks for corrupt/unknown preferences
- human-readable bitrate labels
- storage estimate per minute with and without audio
- storage location labels
- `EncoderSelector.isLikelyHardwareName` software/vendor name classification
- `RecordingUiState` active-phase flags and elapsed-time calculation across pause
- file-name sanitising, `.mp4` enforcement, and collision-free unique names (temp directory)
- custom config estimated bitrate

**Injected bugs during testing:** none. Two initial test failures were incorrect expected
values in the tests themselves (a unique-name test expected renaming of an unused name, and
a ladder test assumed only one candidate for a 360 request); the tests were corrected to
match the intended, documented behaviour. The production code did not change for those.

`app/src/test/java/com/opencorder/app/PtsNormalizerTest.kt` (6 tests)

- rebases raw monotonic-clock video timestamps to a zero-based recording timeline
- subtracts paused intervals from video timestamps (single, long and multiple pauses)
- leaves pre-pause in-flight frames unshifted across the resume boundary
- `reset()` starts a fresh timeline

These tests were added after the emulator smoke test exposed the raw-timestamp bug
described under "Device/emulator runs".

## What the instrumented tests cover

`app/src/androidTest/java/com/opencorder/app/AppInstrumentedTest.kt`

- `SettingsStore` persists preset, root mode, SAF URI/label and storage kind
- manifest requests recording permissions and **no** `INTERNET` / `ACCESS_NETWORK_STATE`
- `RecordingStateHolder` active-phase transitions

They require a connected Android device or booted emulator (`connectedDebugAndroidTest`).
Result for 1.0.0: **3 tests, 3 passed, 0 failed** on the `opencorder35` AVD.

## Device/emulator runs

Environment: `opencorder35` AVD (Pixel 6 profile, Android 15 / API 35, x86_64, 1080×2400,
3 GB RAM, 4 cores), started with
`emulator -avd opencorder35 -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -no-metrics -memory 3072 -cores 4 -camera-back none -camera-front none`
(KVM-accelerated; `-no-audio` means microphone / device-audio capture could not be
validated). No physical Android device was available.

What was actually run and observed:

1. **Instrumented tests** — `./gradlew :app:connectedDebugAndroidTest`:
   "Starting 3 tests on opencorder35(AVD) - 15 / Finished 3 tests"; XML result:
   `tests=3 failures=0 errors=0 skipped=0`.
2. **Install + launch of the signed release APK** — `adb install -r app-release.apk`
   succeeded; `MainActivity` launched; Home, Library and Settings screens rendered and
   were captured as screenshots in `docs/screenshots/`.
3. **Real recording via the system consent dialogs** — tapped Start recording, granted the
   Android 15 notification permission prompt, chose "Entire screen" in the MediaProjection
   dialog, confirmed START. The foreground notification appeared ("Recording screen",
   `720×1600 · 30 fps · No audio`), the in-app timer ran, pause froze the timer (showing
   "Paused") and resume continued it, and Stop finalised the file. The saved MP4 was
   published to `Android/data/com.opencorder.app/files/Movies/Opencorder/`, listed in
   `library.json` and shown in the Library screen with a thumbnail, duration, resolution,
   size and "App library · No audio" label.
4. **MP4 inspection with `ffprobe`** — first run (pre-fix) exposed a real bug: video
   packets carried raw monotonic capture timestamps (device uptime), so a ~30 s recording
   was reported as 3:00 (the second, ~9.6 s recording was indexed as 387,156 ms) and would
   not align with zero-based audio timestamps. Fixed by adding `PtsNormalizer` (6 unit
   tests). After the fix and rebuild, a ~10–11 s recording produced a valid H.264
   (720×1600, 24 frames) MP4 whose first video PTS is `0.000000`, last video PTS is
   `10.795856`, container duration is `12.236 s` (stop lag on the software-encoder emulator
   included), and whose library entry records 11.586 s. No audio track, as "No audio" was
   selected.
5. **Not exercised on the emulator:** audio capture (emulator launched `-no-audio`, no real
   microphone), hardware H.264 encoder (emulator uses software `c2.android`/OMX.google
   encoder), Shared Movies / MediaStore output, SAF SD-card output and removal, low-space
   stop, Quick Settings tile, notification action buttons (the in-app pause/resume/stop
   buttons were used), cancel-consent path, rotation mid-recording, playback/share/rename/
   delete in the Library UI, root mode, Android 8–9 legacy paths.

Physical-hardware testing (real hardware encoder, audio capture and A/V sync, SD card, root
helper, low-end performance, OEM Quick Settings tile) was **not** performed for 1.0.0 and
is listed as outstanding in the release notes and
[COMPATIBILITY.md](../COMPATIBILITY.md).

## Running tests

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :app:testDebugUnitTest                # JVM unit tests (HTML: app/build/reports/tests/testDebugUnitTest/)
./gradlew :app:lintRelease                      # Android lint
./gradlew :app:assembleAndroidTest              # compile instrumented tests
./gradlew :app:connectedDebugAndroidTest        # run instrumented tests on a connected device/emulator
```

## Manual testing

Use [docs/DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md). At minimum, before a release
that touches the recording path, run sections B, C and D on a physical device, and inspect
the output MP4s with `ffprobe` or MediaInfo (streams, duration, frame rate, timestamps, audio sync).

## Test design principles

- Pure logic must be testable on the JVM without Robolectric; keep Android framework objects
  out of calculators, models and naming helpers.
- Never mock the encoder/muxer to "prove" recording works; record on a real device and
  inspect the file.
- Every bug found on device gets a unit test if it can be expressed as pure logic.
- Do not report test counts you have not run.
