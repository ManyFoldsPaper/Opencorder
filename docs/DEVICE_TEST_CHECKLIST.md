# Device & Emulator Test Checklist

Opencorder touches platform APIs that JVM tests cannot exercise (MediaProjection, hardware
encoders, SAF, MediaStore, TileService). Use this checklist before every release and when
changing the recording engine, service, storage or tile.

Record the result honestly in the release notes / `DEVELOPMENT_LOG.md`:

- Device model, Android version/API level, build fingerprint (`adb shell getprop ro.build.fingerprint`)
- Build tested (`1.0.0` release APK or a specific commit's debug APK)
- For each item: Pass / Fail / Not tested, with logs for failures

> **1.0.0 status:** the full checklist was **not** completed on physical hardware. On the
> Android 15 (API 35) x86_64 emulator (`-no-audio`, software H.264 encoder) only these
> items were exercised and passed: release APK install/launch, Home/Library/Settings
> rendering and navigation, "No audio" record → pause → resume → stop, app-library
> publish/index/library display, and permission hygiene (`INTERNET` absent). Everything
> else below is untested — see `TESTING.md` and `DEVELOPMENT_LOG.md` for exact results.

## A. Fresh install and UI

- [ ] Release APK installs cleanly and launches without crash on Android 8 / 10 / 12 / 14 / 15.
- [ ] Light and dark themes both render; Material You colours apply on Android 12+.
- [ ] Bottom navigation switches between Record, Library, Settings; state survives rotation/background.
- [ ] Library, Settings and Home scroll and rotate without clipping or crashes.
- [ ] No `INTERNET` permission shown in system app info.

## B. Recording: normal mode

- [ ] Low, Balanced, High, and Custom presets each start and stop.
- [ ] Custom resolution/fps/bitrate/orientation changes take effect (verify output with `ffprobe`/MediaInfo).
- [ ] Encode size is 16-pixel aligned and respects the screen aspect ratio.
- [ ] ScreenCapture consent dialog shows every time; cancelling it shows a message and no notification remains.
- [ ] Status bar privacy indicator and ongoing notification show while recording.
- [ ] Notification buttons pause/resume/stop work; in-app buttons stay in sync.
- [ ] Pause for ~10 seconds, resume, stop: final MP4 is playable, duration excludes the pause, no long frozen frame, audio/video stay in sync.
- [ ] Rotate the device mid-recording: existing recording continues in its starting orientation; a new recording uses the new orientation.
- [ ] Recording survives pressing Home, switching apps, and locking/unlocking the screen for 5+ minutes.
- [ ] Output plays in the in-app viewer and a third-party gallery player; duration, resolution, size and thumbnail are correct in Library.
- [ ] Library: rename, delete (file disappears), share (chooser opens, receiving app can read), play, refresh.
- [ ] Revoke screen capture from the system (status bar chip or second consent) while recording: recording finalises or discards cleanly and no notification remains.
- [ ] Force-stop the app while recording: no notification after restart, orphan staging files removed on next start.
- [ ] Rotation orientation is fixed, and the encoder actually starts on this device (no "no encoder" error).

## C. Audio

- [ ] No audio: MP4 has no audio track, plays everywhere.
- [ ] Microphone: audio recorded, in sync (±150 ms), notification uses microphone FGS type on Android 10+.
- [ ] Deny `RECORD_AUDIO`: start is blocked with a clear message asking for permission.
- [ ] Device audio on Android 10+: play music/video from another app, record, audio present and in sync; apps that opt out are silent.
- [ ] Device audio on Android 10+ when a source is protected (DRM): track is silent, video records fine.
- [ ] Device audio on Android 8–9 without root helper: unavailable/disabled in Settings.
- [ ] Device audio via root helper (if available, Android 8–9): install, reboot, select source, record; verify audio. **Experimental — record result.**
- [ ] Remove root helper, reboot: package is no longer a system app, recordings still work normally.

## D. Storage

- [ ] App library (default): recording lands in `Android/data/com.opencorder.app/files/Movies/Opencorder`, library lists it, reinstall/clear data removes it.
- [ ] Shared Movies on Android 10+: recording appears in `Movies/Opencorder` visible to gallery apps and via USB/MTP; no `READ_EXTERNAL_STORAGE` prompt.
- [ ] Shared Movies on Android 8–9 without storage permission: permission requested; if denied, message shown and nothing written.
- [ ] Shared Movies on Android 8–9 with permission: recording appears in public `Movies/Opencorder`.
- [ ] SD card folder: pick a folder on the removable card (SAF picker), start StorageKind=SD card folder, record; file appears in that folder and is listed in the library.
- [ ] Remove the SD card or revoke the tree permission, then record: stop still succeeds, file falls back to App library with a clear warning, library entry points at the app library copy.
- [ ] Low storage: with <150 MB free (or below estimate) start is refused with a message; while recording, drop below 50 MB and verify recording stops and saves.
- [ ] Staging directory is empty after every clean/aborted/publish-fallback run.
- [ ] Corrupt or delete a library file externally, then refresh: entry is pruned without crash.

## E. Quick Settings tile

- [ ] Tile can be added from the Quick Settings edit screen.
- [ ] Tap tile when idle: MainActivity opens and the consent dialog appears (two taps, by Android design).
- [ ] Tap tile while recording: recording stops; tile returns to inactive; notification disappears after finalisation.
- [ ] Tile state updates while recording/paused and after stop.

## F. Root mode (optional)

- [ ] Root mode off by default; no `su` invocation occurs while off (check logs).
- [ ] Enable root mode unlocked: root shell reported "Available"; locked/unrooted: "Not granted"; denial does not break the app.
- [ ] Android 10+: helper buttons are not offered, with explanatory text.
- [ ] Android 8–9 rooted with Magisk/KernelSU: install helper shows success, reboot makes "Running as system app" Yes, audio source enabled; remove helper + reboot reverts.
- [ ] Non-Magisk root solutions: install fails gracefully with a clear message and no partial module left behind.

## G. Compatibility spot checks

- [ ] Low-end device (2–4 GB RAM, 2019–2021, Android 8–11): UI remains responsive; recording does not stutter excessively at Low/Balanced.
- [ ] Tall 20:9 screen: 720p preset yields e.g. 720×1600 or 720×1552 (16-px aligned), not 1280×720.
- [ ] Tablet/foldable: display size and orientation are detected on recording start.
- [ ] Screen with `FLAG_SECURE` (e.g. banking app): contents appear black in the recording and the recorder does not crash.
