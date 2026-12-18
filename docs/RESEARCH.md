# Opencorder — Platform Research

This document records the Android platform research that drove Opencorder's design.
It is based on the public Android SDK/API documentation, the AOSP framework source
(`MediaProjectionManager`, `MediaProjection`, `VirtualDisplay`, `MediaCodec`,
`MediaMuxer`, `AudioRecord`, `AudioPlaybackCaptureConfiguration`, `TileService`,
`StorageManager`, `MediaStore`, `DocumentsContract`) and the behaviour of real devices
and emulators encountered during development. Where something could not be verified in
this environment it is marked as such.

## 1. Screen capture: MediaProjection

| Android | Behaviour that matters to a recorder |
|---|---|
| 5.0 (API 21) | `MediaProjectionManager.createScreenCaptureIntent()` + `getMediaProjection(resultCode, data)`. A `VirtualDisplay` renders the screen into a `Surface`. |
| 8.0 (API 26) | **Chosen minimum SDK.** `TileService`, notification channels, `MediaMuxer(FileDescriptor)`, `AudioRecord.Builder`, adaptive icons are all available. |
| 10 (API 29) | Foreground services gain types (`mediaProjection`). `AudioPlaybackCaptureConfiguration` adds sanctioned device-audio capture. `MediaProjection.Callback` is mandatory. |
| 13 (API 33) | `POST_NOTIFICATIONS` runtime permission; FGS task-manager notice. |
| 14 (API 34) | Strict ordering: the app must already run a `mediaProjection` foreground service **before** `getMediaProjection()`; a `MediaProjection.Callback` must be registered **before** `createVirtualDisplay()`; each consent result token can be used only once; `FOREGROUND_SERVICE_MEDIA_PROJECTION` permission required. Calling `getMediaProjection()` twice with the same token throws `SecurityException`/`IllegalStateException`. |
| 15 (API 35) | `mediaProjection` FGS must be started while the app is in a visible, user-initiated state. Starting it from a background broadcast or service is blocked (`ForegroundServiceStartNotAllowedException`). Edge-to-edge is enforced for targetSdk 35. |

**Design consequences**

* Consent is requested fresh for every recording from `MainActivity`. Tokens are never
  cached or reused.
* `RecordingService.onStartCommand` calls `ServiceCompat.startForeground()` for the
  `mediaProjection` (and, when the microphone is selected, `microphone`) type as its very
  first action, before `getMediaProjection()`. `RecordingEngine.start()` registers the
  projection callback before `createVirtualDisplay()`.
* The Quick Settings tile must open the activity when idle so the system can show the
  consent dialog; it can only stop a running recording directly. Silent initiation is
  impossible by design on modern Android and Opencorder does not attempt it.
* One `VirtualDisplay` per recording with `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, rendered
  directly to the encoder input `Surface`. No screenshots, no `ImageReader`, no CPU frame
  copies.

## 2. Video encoding

* `MediaCodec` with `COLOR_FormatSurface` feeds the encoder from GPU memory through the
  `VirtualDisplay` surface. This is the only zero-copy path for screen recording.
* Encoders are selected from `MediaCodecList(REGULAR_CODECS)` with hardware encoders
  preferred (`MediaCodecInfo.isHardwareAccelerated` on API 29+, name heuristic below).
* `VideoCapabilities.isSizeSupported()` and `areSizeAndRateSupported()` are queried
  instead of assuming that every device supports 1080p60. If the requested size is
  rejected, Opencorder walks a descending short-edge ladder (requested, 1080, 720, 480,
  360, 240) and then a size-only pass with a clamped frame rate. Only if no encoder
  accepts any candidate is an error shown.
* Frame dimensions are aligned to 16 pixels. Many older MediaTek/Qualcomm encoders
  require 16-pixel alignment (or at least 2), and the visual difference is negligible.
* H.264 (`video/avc`) in MP4 is the default because it is decodable by every Android
  device since 4.1. H.265 (`video/hevc`) would save bitrate on newer hardware but is
  not universally decodable and was deliberately left out of 1.0. The encoder
  abstraction (`EncoderSelector.MIME_H264`) is ready for it.
* I-frame interval is 1 second to keep seeking responsive and limit damage from frame
  loss. VBR is requested when `EncoderCapabilities.isBitrateModeSupported()` reports it;
  otherwise the codec default is kept.
* Timestamps are captured in microseconds from the surface. Pause/resume is implemented
  by detaching the display surface (`VirtualDisplay.setSurface(null)`) and subtracting
  the accumulated paused duration from frame timestamps, with a boundary so that frames
  already in flight before the pause are not shifted. Audio timestamps are derived from
  the number of PCM frames fed to the AAC encoder, which naturally excludes pauses.

## 3. Audio capture

| Source | API 26–28 | API 29+ | Requirements / caveats |
|---|---|---|---|
| Microphone | Yes | Yes | `RECORD_AUDIO`. FGS type `microphone` on API 30+ (on API 29 `mediaProjection` is sufficient). |
| Device playback (internal) | No public API | `AudioPlaybackCaptureConfiguration` + `AudioRecord` | `RECORD_AUDIO` and an active `MediaProjection` consent. Only `USAGE_MEDIA`, `USAGE_GAME`, `USAGE_UNKNOWN`; apps with `allowAudioPlaybackCapture=false` or `USAGE_ALARM`/`USAGE_VOICE_COMMUNICATION` are excluded; DRM/protected audio is silent. |
| Device playback via root | `AudioRecord` source `REMOTE_SUBMIX` | n/a | Only works for apps holding `android.permission.CAPTURE_AUDIO_OUTPUT` (signature\|privileged). Implemented as an optional, reversible systemless module for rooted Android 8–9. Experimental. |
| Mixed microphone + internal | n/a | Not implemented | Would need two AudioRecords and software mixing; left out of 1.0 to keep the audio path small and glitch-free. |

Audio is captured as 44.1 kHz mono 16-bit PCM in 4096-byte reads (≈46 ms) and encoded
with `MediaCodec` AAC-LC into the same MP4 as the video. `AudioRecord` is stopped while
paused so stale audio is not buffered. AAC bitrate is user-selectable (96–256 kbps).

If audio cannot initialise (for example the device rejects playback capture), the
engine reports the reason and continues video-only rather than failing the recording.

## 4. Storage

* Recording always writes to a staging file in the app's external files directory
  (`Android/data/com.opencorder.app/files/Movies/.staging`). This is fast, needs no
  permission, survives SD-card removal, and lets the muxer use a regular file path.
* On stop, the file is published to the selected destination:
  * **App library** — `Android/data/com.opencorder.app/files/Movies/Opencorder/`.
  * **Shared Movies** — MediaStore `RELATIVE_PATH=Movies/Opencorder` (`IS_PENDING`
    handshake) on API 29+; legacy public directory + MediaStore row with
    `WRITE_EXTERNAL_STORAGE` on API 26–28.
  * **SD card folder** — user-chosen via Storage Access Framework
    (`ACTION_OPEN_DOCUMENT_TREE`, persisted read/write permission) and
    `DocumentsContract.createDocument()`. Scoped storage means this is the only
    sanctioned way to write to a removable card.
* Any publish failure falls back to the app library and tells the user; the recording
  is never lost or corrupted by a removed card or revoked URI permission.
* Removable volumes are detected with `StorageManager.storageVolumes`
  (`isRemovable`). Android cannot grant SAF access without a user pick, so Opencorder
  detects the card, reports it in Settings and offers the folder picker; it never claims
  to auto-select an SD card.
* Free space is checked at start (blocked below 150 MB + one minute estimate) and
  monitored every 5 seconds while recording; below 50 MB the recording is stopped and
  saved. App start deletes leftover staging files from interrupted sessions.
* The library index is a small JSON file in app-private storage, not a database. Entries
  are pruned when their backing file/URI disappears.

## 5. Quick Settings tile

`TileService` (API 24+) with `android.service.quicksettings.action.QS_TILE`,
`TOGGLEABLE_TILE` metadata, exported with `BIND_QUICK_SETTINGS_TILE`.
`startActivityAndCollapse(PendingIntent)` is required on API 34+; the deprecated Intent
overload is used only below 34. Tile state reflects the shared `RecordingStateHolder`
state flow: ACTIVE while recording/paused, UNAVAILABLE while starting/saving, INACTIVE
otherwise. The label and subtitle are updated on API 29+.

## 6. Root mode and protected content

* Root detection executes `su -c id` rather than trusting the presence of binaries.
* `CAPTURE_AUDIO_OUTPUT` is `signature|privileged`. Copying an APK into `/system/priv-app`
  is not enough on Android 8+: it must also be listed in a
  `privapp-permissions-*.xml` allowlist (and be treated as a system app). The helper
  therefore installs (via Magisk/KernelSU's `/data/adb/modules/<id>/system/...` overlay)
  a copy of the app and a privapp-permissions file, then requires a reboot. Removing the
  module directory and rebooting reverts everything. `/system`, boot images and SELinux
  are never touched.
* On Android 9+ `ro.control_privapp_permissions=enforce` means a missing/invalid
  allowlist entry can cause a boot loop on some ROMs. This is documented as a risk; the
  helper is explicitly experimental and optional.
* Secure windows (`FLAG_SECURE`) and DRM-protected media are enforced by SurfaceFlinger
  and the media framework. No supported API exposes them, and Opencorder does not attempt
  to bypass them. Root mode is not a DRM bypass.

## 7. Compatibility summary

See `COMPATIBILITY.md` for the full matrix. Short version: Android 8.0 (API 26) through
Android 15 (API 35), arm64-v8a/armeabi-v7a/x86/x86_64 (no app native code; only a tiny
AndroidX support library), hardware H.264 preferred, software H.264 fallback allowed.
