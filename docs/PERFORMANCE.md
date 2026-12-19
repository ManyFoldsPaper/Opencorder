# Performance & Footprint

This document separates **measured** numbers from **design expectations**. Only numbers
under "Measured" were actually observed; nothing else is a benchmark claim.

## Measured (release 1.0.0 build, 2026-12-18; updated 2026-12-19)

| Metric | Value | How measured |
|---|---|---|
| Release APK size | **1,205,857 bytes** (1.15 MiB) | `stat` on `app-release.apk` built by `./gradlew :app:assembleRelease` |
| Release APK native libraries | none from Opencorder; only `libandroidx.graphics.path.so` (4 ABIs) | `unzip -l`, `aapt2 dump badging` |
| Debug APK | 8–10 MB larger than release (unminified Compose tooling included) | build outputs |
| Release build time (cold, cached dependencies) | ~3 min 16 s incl. Lint on this machine | Gradle output |
| JVM unit tests | 32 tests (12 config, 14 core logic, 6 PTS normaliser) | Gradle XML reports |
| Instrumented tests | 3 tests, 3 passed on Android 15 (API 35) x86_64 emulator | `connectedDebugAndroidTest` XML report |
| Emulator recording smoke test | ~11 s record/pause/resume/stop with signed release APK produced a 116,917-byte H.264 720×1600 MP4, PTS 0–10.80 s, container 12.24 s (software encoder, static screen, no audio) | `ffprobe` on pulled file; see `TESTING.md` |
| DEX/method visibility | R8 full mode off; shrinking enabled | `app/build.gradle` |

APK size is dominated by Compose runtime/UI/Material 3 and the Material Icons Extended
subset kept by R8. There is no native code, no WebView, no image loader and no network
library.

## Not measured

Runtime figures on physical devices — memory (PSS), CPU, battery drain, thermal impact,
frame rate stability and long-recording file integrity — were **not** benchmarked on
hardware in the 1.0.0 cycle because no physical Android device was available. The release
notes say so. Treat any runtime claim below as design intent, not a measurement.

## Design measures taken for low-end devices (2–4 GB RAM, Android 8+)

| Area | Measure |
|---|---|
| Capture path | `MediaProjection` → `VirtualDisplay` surface → `MediaCodec` surface input directly. No screenshots, no `ImageReader`, no RGBA frame copies, no software scaling in the app. |
| Encoder | Hardware H.264 encoder is preferred; software (`OMX.google`/`c2.android`) is only used if no hardware encoder accepts a size. The chosen size is capability-checked, falling back to smaller sizes instead of failing. |
| Codec instances | At most one video encoder, one AAC encoder, and (optionally) one `AudioRecord` per recording. All are released on stop. |
| Threads | Engine uses one worker for setup/finalise, one video drain thread, one audio thread (only with audio). No polling loops while idle. |
| Storage check | 5-second interval while a recording is active; nothing runs when idle. |
| Memory | Library index is a small JSON list. Thumbnails use an `LruCache` capped at 1/16 of the heap (4–32 MB) and decode one image at a time on a single background thread, only for visible rows. |
| Audio buffers | 4096-byte PCM reads (≈46 ms) + one encoded output buffer at a time. |
| Idle behaviour | No services, receivers, jobs or alarms registered at boot. The tile and recording service are the only declared components. |
| Screen-on | A screen recording necessarily keeps the display awake/active while recording (the user is using the device). The app does not hold its own wakelock; it relies on the foreground service and active projection. |
| Battery | During recording, battery cost is dominated by the hardware video encoder and display. Bitrate presets let users lower encoder work (Low: 2 Mbps, 480p, 24 fps). |
| UI | Compose only; no navigation library, no image loading library; icons tree-shaken by R8. |
| APK | R8 minification, resource shrinking, no native code. |

## Practical expectations during recording

At the **Balanced** preset (720p class, 30 fps, 4 Mbps video, 0–128 kbps audio) the output
file is roughly **30 MB per minute** of recording. At **High** (1080p/30/8 Mbps) it is
roughly 60–61 MB per minute. At **Low** (480p/24/2 Mbps) roughly 15 MB per minute. These
are arithmetic from the configured bitrates, not measured file sizes; actual files vary
with VBR and container overhead. Opencorder stops a recording automatically if the
destination runs below 50 MB free (and refuses to start below 150 MB or one minute's
estimated size).
