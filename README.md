# Opencorder

**A lightweight, open-source Android screen recorder that stays out of the way.**

Opencorder records the screen with Android's official `MediaProjection` API, pipes the
display directly into a hardware H.264 encoder, and muxes H.264 + AAC into a standard
MP4 — with no ads, no trackers, no analytics, no background services and no INTERNET
permission. The release APK is about **1.2 MB**.

- **Package:** `com.opencorder.app`
- **Version:** 1.0.0
- **License:** Apache License 2.0
- **Minimum Android:** 8.0 (API 26) · **Target:** Android 15 (API 35)

## Features

- **Normal mode (no root):** screen recording through `MediaProjection` with per-session
  system consent, foreground service notification, pause/resume, stop, and automatic
  crash/storage cleanup.
- **Hardware-first encoding:** H.264 via `MediaCodec` surface input; the encoder is
  chosen only after checking its reported size/frame-rate capabilities. Uses CPU-based
  encoding only if no hardware encoder accepts the configuration.
- **Audio:** microphone (all versions) or device playback via Android 10+
  `AudioPlaybackCapture`. Unavailable audio is reported and the recording continues
  without sound instead of failing.
- **Quality presets:** Low (480p/24 fps/2 Mbps), Balanced (720p/30 fps/4 Mbps), High
  (1080p/30 fps/8 Mbps), and Custom (480–1440p class, 24/30/60 fps, 2–24 Mbps video,
  96–256 kbps AAC). Tall screens keep their aspect ratio (e.g. 720×1600 on a 20:9 phone).
- **Storage selection:** app library, shared `Movies/Opencorder` (MediaStore / legacy
  public folder), or a user-picked SD-card folder through the Storage Access Framework.
  Recordings are staged privately and published on stop, so a removed SD card can never
  corrupt a recording. Free space is checked before starting and monitored while
  recording.
- **Recordings library:** lazy list with asynchronously decoded, memory-bounded
  thumbnails; duration, resolution, size, date, audio source and location; play, share,
  rename, delete.
- **Quick Settings tile:** tap to start (opens the consent flow) or stop a running
  recording.
- **Root mode (optional, experimental):** detects root by actually running `su`, and on
  Android 8–9 only can install a reversible systemless module that enables device-audio
  capture via `REMOTE_SUBMIX`. Root is never used for normal recording.
- **Modern minimal UI:** Kotlin + Jetpack Compose + Material 3, dynamic colour on
  Android 12+, automatic dark theme, accessible touch targets.
- **No network code at all.** The manifest has no `INTERNET` permission.

## Not included, by design

- No cloud upload, accounts, ads, analytics or crash reporting.
- No bypass of `FLAG_SECURE` windows, DRM or other protected content. Protected content
  stays black or silent. Root mode is **not** a DRM bypass.
- No mixed microphone + internal-audio track in 1.0 (the two sources are separate).
- No H.265/HEVC, no webcam overlay, no editing tools, no scheduled recording.
- No silent/background start: Android requires user consent for screen capture and
  Opencorder respects that.

See [COMPATIBILITY.md](COMPATIBILITY.md) for the full capability matrix and known
limitations.

## Screenshots

Screenshots below were captured with `adb exec-out screencap` from the signed 1.0.0 release
APK running on the Android 15 (API 35) x86_64 emulator used for the smoke tests, in the
default light theme ("No audio" was selected for the automated run; the emulator was
started with `-no-audio`).

| Home | Library | Settings |
|---|---|---|
| ![Home screen](docs/screenshots/home.png) | ![Recordings library](docs/screenshots/library.png) | ![Settings](docs/screenshots/settings.png) |

The library screenshot shows an actual recording produced on the emulator (software
H.264 encoder, 720×1600, no audio). Storage settings:
![Storage settings](docs/screenshots/settings-storage.png)

## Install

Download the signed release APK from the
[Releases](../../releases) page and verify its SHA-256 checksum from the release notes.

```bash
adb install Opencorder-1.0.0-release.apk
```

Or build it yourself — see [BUILDING.md](BUILDING.md).

## How to use

1. Open **Opencorder** and optionally pick quality, audio and storage in **Settings**.
2. Tap the big record button (or the **Opencorder** Quick Settings tile).
3. Grant microphone permission if you selected an audio source that needs it.
4. Approve Android's **screen capture** dialog. On Android 14+ you can choose a single
   app or the entire screen.
5. A status-bar indicator and an ongoing notification show the recording; use the
   buttons there or in the app to pause, resume or stop.
6. The finished MP4 is saved to the selected destination and listed under **Library**.

To add the tile: open Quick Settings → **Edit** → drag **Opencorder** into the active
tiles. Tapping it while idle opens Opencorder so Android can show its consent dialog;
tapping it while recording stops the recording immediately.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Requested only when the microphone or device-audio source is selected. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `FOREGROUND_SERVICE_MICROPHONE` | Required to keep a recording alive while you use other apps. |
| `POST_NOTIFICATIONS` (Android 13+) | Shows the ongoing recording notification. Denying it does not block recording. |
| `WRITE_EXTERNAL_STORAGE` (Android 8–9 only, `maxSdkVersion=28`) | Only when saving to the shared Movies folder on Android 8–9. |

There is **no** `INTERNET` permission. Screen capture itself is granted per session
through the system dialog, not through a manifest permission.

## Compatibility

Android 8.0 through Android 15 (API 26–35). The app contains no native code of its own
and runs on `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. Hardware encoding is preferred
and availability is detected at runtime; see [COMPATIBILITY.md](COMPATIBILITY.md).

## Root mode

Root mode is optional, off by default and completely separate from normal recording.

- On **Android 8–9**, the only OS-sanctioned way to capture device playback from an app
  is `AudioRecord` source `REMOTE_SUBMIX`, which requires the privileged permission
  `CAPTURE_AUDIO_OUTPUT`. Opencorder can install its own APK as a systemless
  Magisk/KernelSU module (`/data/adb/modules/opencorder_privapp`, containing
  `system/priv-app/Opencorder/Opencorder.apk` and a `privapp-permissions` allowlist
  entry) and remove it later. A reboot is required in both directions. `/system`, boot
  images and SELinux are never modified.
- On **Android 10+**, root adds nothing: device audio is captured natively with
  `AudioPlaybackCapture`.
- The helper is **experimental** and was not verified on physical rooted hardware during
  the 1.0 release cycle. Settings shows clear diagnostics so you can verify it on your
  device; the feature never pretends to work when the platform refuses it.

Details and risk notes: [SECURITY.md](SECURITY.md) and [docs/RESEARCH.md](docs/RESEARCH.md).

## Performance

- Release APK: **1.15 MB** (universal, all ABIs, R8 + resource shrinking).
- No frame copies through the app process: display → encoder surface → muxer.
- Thumbnails: single background thread, bounded `LruCache` (≤ 1/16 of heap), decoded only
  for visible items.
- No polling services, no wake locks held by the app, no periodic work. The only timer is
  a 5-second storage check while a recording is active.
- Measured numbers (and what could not be measured) are recorded honestly in
  [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Build

```bash
./gradlew assembleRelease       # signed release APK (R8 + resource shrinking)
./gradlew assembleDebug         # debug build
./gradlew testDebugUnitTest     # JVM unit tests
./gradlew lintRelease           # Android lint (errors fail the build)
```

Requirements: JDK 17, Android SDK platform 35 and build-tools 35.0.0. See
[BUILDING.md](BUILDING.md) and [DEVELOPMENT.md](DEVELOPMENT.md).

## Testing

- 32 JVM unit tests cover size calculation, capability/encoder selection heuristics,
  preset resolution, clamping, storage estimates, naming/sanitising, state/elapsed-time
  logic and video timestamp normalisation.
- 3 instrumented tests were executed and passed on an Android 15 (API 35) emulator
  (`connectedDebugAndroidTest`, which installs the debug app and test APK), covering
  settings persistence, manifest permissions and recording-state transitions.
- An `adb`-driven smoke test on the same emulator recorded, paused/resumed and stopped real
  screen recordings with the signed release APK and inspected the MP4s with `ffprobe`;
  audio, SD-card, hardware-encoder, Quick Settings tile, root and physical-device checks
  were **not** exercised. See [TESTING.md](TESTING.md),
  [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md) and
  [docs/DEVICE_TEST_CHECKLIST.md](docs/DEVICE_TEST_CHECKLIST.md) for exactly what was
  and was not executed for this release.

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md) — components, threading, data flow, decisions
- [docs/RESEARCH.md](docs/RESEARCH.md) — Android platform research per API level
- [BUILDING.md](BUILDING.md) — toolchain and build instructions
- [DEVELOPMENT.md](DEVELOPMENT.md) — development workflow and conventions
- [TESTING.md](TESTING.md) — test strategy and results
- [COMPATIBILITY.md](COMPATIBILITY.md) — capability matrix and known limitations
- [docs/PERFORMANCE.md](docs/PERFORMANCE.md) — size/memory/CPU measurements
- [SECURITY.md](SECURITY.md) — security model, root helper, protected content
- [PRIVACY.md](PRIVACY.md) — data handling (short: nothing leaves your device)
- [CHANGELOG.md](CHANGELOG.md) and [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md)
- [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)

## License

Apache License 2.0 — see [LICENSE](LICENSE), [NOTICE](NOTICE) and
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
