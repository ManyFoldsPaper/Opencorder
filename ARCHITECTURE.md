# Opencorder Architecture

## Goals and constraints

1. **Zero-copy capture path.** Frames go display → `VirtualDisplay` surface → hardware
   H.264 encoder → `MediaMuxer`. The app process never decodes or copies a frame.
2. **Small footprint.** One Gradle module, no DI framework, no database, no navigation
   library, no DataStore, no native code, no network stack. State is held in a handful
   of singletons and `StateFlow`s.
3. **Correct platform lifecycle.** Foreground service ordering for Android 14/15,
   per-session MediaProjection consent, graceful cleanup on crashes or revoked consent.
4. **Honest failure modes.** Every failure produces a user-visible message and leaves no
   corrupt file in the library.

## Project layout

```
app/src/main/java/com/opencorder/app/
├── MainActivity.kt            Permission + consent flow, hosts Compose UI
├── OpencorderApp.kt           Application: background library load + staging cleanup
├── core/Models.kt             Pure Kotlin models: presets, sources, config, options
├── recording/
│   ├── VideoConfigCalculator.kt  Pure size math (short-edge based, 16px alignment)
│   ├── EncoderSelector.kt        MediaCodec encoder + capability selection
│   ├── MuxerController.kt        Thread-safe MediaMuxer wrapper, pending queue
│   ├── RecordingEngine.kt        VirtualDisplay + video/audio encode + pause/resume/stop
│   ├── RecordingService.kt       Foreground service, notifications, storage monitor, publish
│   └── RecordingState.kt         RecordingUiState + process-wide StateFlow
├── audio/AudioCapture.kt      AudioRecord factory (mic / playback capture / REMOTE_SUBMIX)
├── storage/
│   ├── StorageLocations.kt    App library dir, staging dir, removable volumes, free space
│   └── RecordingPublisher.kt  Publish staging file to app library / MediaStore / SAF tree
├── recordings/
│   ├── RecordingsRepository.kt  JSON index in filesDir + rename/delete/URI helpers
│   └── ThumbnailLoader.kt       Single-thread decoder + bounded LruCache
├── root/RootManager.kt        su detection, diagnostics, reversible Magisk module install
├── quicksettings/OpencorderTileService.kt  TileService bound to recording state
├── settings/SettingsStore.kt  SharedPreferences-backed settings with StateFlow
└── ui/                        Compose Material 3 screens (Home, Library, Settings, Theme)
```

Single `:app` module: a multi-module split would add build complexity without enforcing
anything useful at this size. Packages mirror responsibilities instead.

## Runtime flow

```
MainActivity.initiateRecording()
   ├─ check free space (≥ max(150 MB, 1 minute estimate))
   ├─ request RECORD_AUDIO / WRITE_EXTERNAL_STORAGE (API<29) / POST_NOTIFICATIONS
   └─ MediaProjectionManager.createScreenCaptureIntent()  ──► system dialog
          │ RESULT_OK(resultCode, data)
          ▼
RecordingService (foreground: mediaProjection [| microphone])
   ├─ ensureForeground(notification)            ← BEFORE getMediaProjection (Android 14+)
   ├─ getMediaProjection(resultCode, data)      ← token used exactly once
   └─ worker thread: startEngine()
          ├─ EncoderSelector.selectVideoEncoder(display size, orientation, preset)
          ├─ AudioCapture.createRecord() + AAC encoder  (optional; failure ⇒ video-only + note)
          ├─ MediaMuxer(stagingFile) + MuxerController(expectedTracks)
          ├─ MediaCodec video configure(surface) → inputSurface → start()
          ├─ projection.registerCallback()        ← BEFORE createVirtualDisplay (Android 14+)
          └─ projection.createVirtualDisplay(..., inputSurface, ...)
                 │
        ┌────────┴─────────┐
        ▼                  ▼
  video drain thread   audio thread (optional)
  dequeueOutputBuffer  AudioRecord.read(4096) → AAC encoder → drain
        └────────┬─────────┘
                 ▼
          MuxerController.write()  (pending queue until all tracks registered, then muxer.start())
```

### Pause and resume

`pause()` detaches the display surface (`virtualDisplay.setSurface(null)`) and sets a
volatile flag; the audio thread stops its `AudioRecord`. `resume()` accumulates the
paused duration and records a timestamp boundary, then reattaches the surface. Video
sample timestamps at or after the boundary are shifted down by the total paused time;
audio timestamps come from the PCM frame counter and need no adjustment. `MuxerController`
additionally forces strictly increasing timestamps per track.

### Stop and finalise

`ACTION_STOP` (or system projection revocation, engine failure, low storage) moves the
session to `FINALIZING` and schedules `finalizeRecording()` on the service worker:

1. Release the VirtualDisplay, call `signalEndOfInputStream()` on the video encoder.
2. Drain threads finish on `BUFFER_FLAG_END_OF_STREAM` (bounded joins, forced codec stop
   on timeout).
3. Stop/release encoders, audio record and surface; unregister projection callback.
4. `MuxerController.finish()` stops the muxer; `MediaMuxer.release()` closes the file.
5. If the result is successful: `RecordingPublisher.publish()` moves/copies the staging
   file to the chosen destination, adds a `RecordingEntry` to `RecordingsRepository` and
   updates `RecordingStateHolder` (IDLE + "Saved: …").
6. Otherwise: delete the staging file and set `ERROR` with a message.

System revocation or an unexpected service destruction still finalises/discards cleanly;
the next app start deletes any leftover staging file.

### Storage publication

| Destination | Mechanism | Failure behaviour |
|---|---|---|
| App library | rename (fallback copy) into `Android/data/<pkg>/files/Movies/Opencorder` | error shown, staging kept until deleted |
| Shared Movies (API 29+) | MediaStore insert with `IS_PENDING=1` → copy → `IS_PENDING=0` | delete pending row, fall back to App library with warning |
| Shared Movies (API 26–28) | `Movies/Opencorder` + MediaStore row (needs `WRITE_EXTERNAL_STORAGE`) | fall back to App library with warning |
| SD card folder (SAF) | persisted tree URI + `DocumentsContract.createDocument` | delete partial doc, fall back to App library with warning |

## State management

* `SettingsStore` — singleton wrapping `SharedPreferences`; exposes `StateFlow<AppSettings>`.
* `RecordingStateHolder` — in-process `StateFlow<RecordingUiState>` written by the service
  and read by Compose and the tile. Because the service runs in the same process, no
  binding or IPC is needed.
* `RecordingsRepository` — `StateFlow<List<RecordingEntry>>` backed by `library.json`.
  All I/O is synchronous and called from background dispatchers/threads.
* `ThumbnailLoader` — `LruCache` sized to at most 1/16 of the heap (4–32 MB), one daemon
  thread, callbacks posted to the main looper.

## Key decisions and trade-offs

| Decision | Why | Trade-off |
|---|---|---|
| SharedPreferences instead of DataStore | Zero extra dependency, synchronous writes are fine for ~12 keys | No async transaction API (not needed) |
| JSON file instead of Room | A few hundred entries at most; avoids ~1 MB of dependencies and KSP | Linear rewrite of the index on change |
| Compose + Material 3 + icons-extended | Modern UI, dynamic colour; R8 strips unused icons | Compose runtime adds ~0.6 MB to the APK — acceptable at 1.15 MB total |
| Single module | Faster builds, simpler releases | Less compile-time isolation |
| Stage-then-publish storage | A recording in progress never depends on SD-card/MediaStore availability | Copy cost for SD card/shared destinations at stop (fast rename for app library) |
| Short-edge resolution model | Adapts to modern tall screens while staying predictable | "720p" on a 20:9 phone is 720×1600, not 1280×720 |
| Fixed orientation per session | Encoder reconfigure mid-stream would risk glitches/corruption | Rotating mid-recording keeps the starting frame orientation; start a new recording to switch |
| `mediaProjection` FGS started before consent token use | Required by Android 14+ | On failure, service must tear itself down cleanly |
| Tile launches activity to start | Consent dialog and Android 15 visible-app requirement | Starting from the tile is a two-tap flow when idle; direct stop when recording |
| Manual release of MediaMuxer / codecs | Old devices vary in flush/EOS behaviour; bounded joins prevent hangs | Slightly more code in `RecordingEngine.stop()` |

## Deliberate non-dependencies

No OkHttp/Retrofit, no Firebase, no Play Services, no Glide/Coil, no Hilt/Koin, no
WorkManager, no Room, no DataStore, no Accompanist, no navigation-compose. Every
capability is implemented with the Android framework or AndroidX libraries already
required by Compose.

## Testing seams

Pure logic (`VideoConfigCalculator`, `EncoderSelector.isLikelyHardwareName`,
`RecordingConfig` effective values, `RecordingUiState.elapsedMs`, file-name
sanitising/uniqueness, `AppSettings` estimates) is isolated from Android framework
objects and covered by JVM unit tests. Framework-bound code is exercised by the emulator
smoke script and the manual device checklist (see `TESTING.md`).
