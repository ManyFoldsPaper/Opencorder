# Testing

## Summary for 1.0.0

| Check | Command | Result |
|---|---|---|
| JVM unit tests | `./gradlew :app:testDebugUnitTest` | **26 tests, 26 passed, 0 failed** (12 `VideoConfigCalculatorTest`, 14 `CoreLogicTest`) |
| Instrumented test compilation | `./gradlew :app:assembleAndroidTest` | **Passed** (`app-debug-androidTest.apk` built) |
| Instrumented tests executed on device/emulator | `./gradlew :app:connectedDebugAndroidTest` | See "Device/emulator runs" below — **not executed unless recorded there** |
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

## What the instrumented tests cover (compile-only unless run)

`app/src/androidTest/java/com/opencorder/app/AppInstrumentedTest.kt`

- `SettingsStore` persists preset, root mode, SAF URI/label and storage kind
- manifest requests recording permissions and **no** `INTERNET` / `ACCESS_NETWORK_STATE`
- `RecordingStateHolder` active-state transitions

They require a connected Android device or booted emulator (`connectedDebugAndroidTest`).

## Device/emulator runs

The build environment had `/dev/kvm` and network access to Google's SDK repository. An
Android 35 x86_64 emulator was downloaded and used for the runs recorded in
[DEVELOPMENT_LOG.md](../DEVELOPMENT_LOG.md). Headless emulators have no real camera,
microphone or hardware H.264 encoder path identical to phones; results are labelled by
environment there. Physical-hardware testing (real hardware encoder, SD card, root helper,
low-end performance) was **not** performed for 1.0.0 and is listed as outstanding in the
release notes and [COMPATIBILITY.md](../COMPATIBILITY.md).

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
