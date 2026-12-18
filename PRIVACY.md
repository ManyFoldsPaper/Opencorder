# Privacy Policy

**Effective for Opencorder 1.0.0 and later.**

Opencorder is designed so that there is almost nothing to write a privacy policy about.

## What Opencorder collects

**Nothing.**

- No analytics, crash reporting, telemetry or advertising SDKs.
- No accounts, no identifiers, no device fingerprinting.
- The app does not declare the `INTERNET` permission. It is technically incapable of
  sending any data off the device.

## Where your recordings go

Recordings are written to the storage destination you choose in Settings:

1. **App library** — the app's private external files directory
   (`Android/data/com.opencorder.app/files/Movies/Opencorder`). Removed when you uninstall
   the app or clear its storage.
2. **Shared Movies / gallery** — `Movies/Opencorder` through MediaStore (or the public
   Movies folder on Android 8–9), visible to other gallery apps as you would expect.
3. **SD card folder** — a folder you explicitly pick with the system folder chooser. The
   app keeps read/write access to that folder until you tap "Forget folder" or revoke it
   in system settings.

Recordings leave the device only if **you** explicitly tap Share and pick a destination
app. Opening a recording in a player, sharing it or renaming it uses standard Android
intents and grants temporary read access to the app you choose.

## Data stored on the device

| Data | Location | Purpose |
|---|---|---|
| Recording settings | app-private `SharedPreferences` (`opencorder_settings`) | remember your choices |
| Library index (name, destination URI, size, duration, resolution, date, audio label) | app-private `library.json` | show your recordings without scanning the filesystem |
| Temporary staging file | app external files dir (`.staging/`) | holds the recording while it is in progress; removed after publishing or on next app start |
| Thumbnail cache | memory only (bounded) | library previews |

Android's backup and device-transfer are disabled for all of this data.

## Audio and screen content

* Screen and audio content are processed only to encode the video you asked to record.
  No frames or audio are analysed, uploaded or stored anywhere else.
* Protected content (`FLAG_SECURE`, DRM) stays black/silent by Android's design.

## Permissions

See the README permissions table. Microphone/system-audio data is only captured while a
recording is active after you explicitly selected an audio source. The foreground
notification and system privacy indicator are always shown during capture.

## Root mode

Root mode runs only local `su` commands to detect root and to add or remove an optional
systemless audio helper module. Nothing is transmitted. See [SECURITY.md](SECURITY.md).

## Children's privacy

The app collects no data from anyone, including children.

## Changes

If a future version ever changes any of the above, this document will be updated and the
change will be called out prominently in `CHANGELOG.md` and the release notes before it
ships.
