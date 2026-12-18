# Compatibility Matrix

Opencorder 1.0.0 · minSdk 26 (Android 8.0) · targetSdk/compileSdk 35 (Android 15).

## Android versions

| Capability | 8.0–8.1 (26–27) | 9 (28) | 10 (29) | 11–12 (30–31) | 13 (33) | 14 (34) | 15 (35) |
|---|---|---|---|---|---|---|---|
| Screen recording (MediaProjection) | Yes | Yes | Yes | Yes | Yes | Yes, per-session token, FGS first | Yes, must start FGS while visible |
| Hardware H.264 surface encoding | Yes (runtime-detected) | Yes | Yes | Yes | Yes | Yes | Yes |
| Pause / resume | Yes | Yes | Yes | Yes | Yes | Yes | Yes |
| Microphone audio | Yes | Yes | Yes | Yes | Yes | Yes (+ `microphone` FGS type) | Same |
| Device playback audio | No (root helper only) | No (root helper only) | Yes (`AudioPlaybackCapture`) | Yes | Yes | Yes | Yes |
| Root helper for device audio | Experimental, untested on hardware | Experimental, untested on hardware | Not needed / hidden | n/a | n/a | n/a | n/a |
| App library storage | Yes | Yes | Yes | Yes | Yes | Yes | Yes |
| Shared Movies via MediaStore | Legacy + `WRITE_EXTERNAL_STORAGE` | Legacy + `WRITE_EXTERNAL_STORAGE` | Scoped MediaStore (`IS_PENDING`) | Yes | Yes | Yes | Yes |
| SD card folder via SAF | Yes | Yes | Yes | Yes | Yes | Yes | Yes |
| Quick Settings tile | Yes (basic state) | Yes | Yes (label + subtitle) | Yes | Yes | Yes (`PendingIntent` overload) | Yes |
| Ongoing notification | Channel, low importance | Yes | Yes | Yes | Needs `POST_NOTIFICATIONS` to be visible (optional) | Yes | Yes |
| Dynamic colour UI | No (static Material 3 palette) | No | No | No | No | No | No (API 31+ only; 12+) |

Dynamic colour (Material You) is used on Android 12+ when available. Dark theme follows
the system on every supported version.

## Audio sources

| Source | Status | Notes |
|---|---|---|
| No audio | Supported | Default. |
| Microphone | Supported, all versions | 44.1 kHz mono, AAC-LC 96–256 kbps. Needs `RECORD_AUDIO`. |
| Device audio (playback) | Supported, Android 10+ | Captures `USAGE_MEDIA`, `USAGE_GAME`, `USAGE_UNKNOWN`. Apps can opt out; DRM audio stays silent. |
| Device audio via root helper | Experimental, Android 8–9 only | Requires root (Magisk/KernelSU), module install, reboot. Uses `REMOTE_SUBMIX`. Not verified on physical hardware in the 1.0 cycle. |
| Mixed microphone + internal | Not implemented | The two sources are separate; mixing is planned for a later release. |

## Video

| Item | Support |
|---|---|
| Container / codec | MP4, H.264 (AVC) + AAC-LC |
| H.265 / HEVC | Not in 1.0 (encoder interface prepared for a future option) |
| Resolution | Short-edge based: 480p, 720p, 1080p, 1440p class; 480–1440 in presets/custom capped by display |
| Frame rate | 24, 30, 60 fps (must be accepted by the chosen encoder) |
| Video bitrate | Presets 2/4/8 Mbps; custom 0.5–50 Mbps (2–24 Mbps offered in UI) |
| Orientation | Fixed at start (Auto/Portrait/Landscape). Rotating the device during recording does not reinitialise the encoder; the starting orientation is kept. |
| Multiple displays / external monitors | Only the default display is captured (MediaProjection limitation). |
| Secure / DRM content | Not captured, by design. |

## Devices / ABIs

* No native code in Opencorder. The APK contains only four tiny `libandroidx.graphics.path.so`
  stubs from AndroidX; all four ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) are included.
* Hardware encoder selection is capability-based. If the requested size/rate is not
  supported, the next smaller short edge is chosen automatically, down to 240p; if no
  encoder supports anything, starting fails with a clear message (no crash).
* Android Go devices: supported (same API surface), subject to encoder capabilities.

## Known limitations (1.0.0)

1. Mid-recording rotation keeps the starting orientation.
2. Mixed mic + internal audio is not available.
3. Device playback capture is subject to Android's opt-out rules; protected audio is silent.
4. Root helper is experimental and unverified on physical rooted hardware.
5. On Android 8–9, shared-Movies saving needs `WRITE_EXTERNAL_STORAGE`; if denied, the
   recording falls back to the app library.
6. SD card auto-selection is not possible on scoped storage (SAF requires a user pick);
   Opencorder detects the card and asks you to pick a folder once.
7. Long recordings rely on the device's storage speed and free space; the service stops
   gracefully when less than 50 MB remains.
8. Screen recording of audio/video may itself appear in the recording when recording
   from inside the Opencorder UI (system-wide capture); use the tile or switch apps
   quickly if that matters. (Normal for all MediaProjection recorders.)
9. Verified hardware: see `TESTING.md` for exactly which Android version/device class
   was tested for this release.
