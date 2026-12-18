# Security Policy and Security Model

## Reporting a vulnerability

Please report security issues privately through GitHub's **Security → Report a
vulnerability** feature on this repository (or open a minimal issue asking for a private
channel if that is unavailable). Do not include exploit details in a public issue.
We aim to acknowledge reports within 7 days.

Supported versions: the latest 1.x release.

## Security model

Opencorder is a local screen recorder with no network permission. The relevant attack
surface is therefore limited to:

1. **MediaProjection consent.** Screen capture is only ever started from an explicit
   user action (record button or Quick Settings tile), using the system consent dialog
   every session. Consent tokens are never cached, reused, persisted or shared. There is
   no hidden recording, no auto-start receiver and no background service that could
   capture without the visible foreground notification and system indicator.
2. **Foreground service ordering.** On Android 14+, the `mediaProjection` foreground
   service is started before `getMediaProjection()` and a `MediaProjection.Callback` is
   registered before `createVirtualDisplay()`. This matches the platform's security
   requirements rather than working around them.
3. **Protected content.** Opencorder never tries to capture secure windows
   (`FLAG_SECURE`), DRM video, payment or authentication screens. Requests to do so are
   out of scope. Root mode is not a security bypass.
4. **Storage.** Files are written into app-private directories, MediaStore or a
   user-selected SAF tree. FileProvider exposes recordings read-only to apps the user
   explicitly shares to. File names from the rename dialog are sanitised; no path
   traversal is possible (separators and control characters are replaced).
5. **Manifest exposure.** Only `MainActivity` (launcher) and `OpencorderTileService`
   (guarded by `BIND_QUICK_SETTINGS_TILE`) are exported. The recording service and
   FileProvider are not exported. No broadcast receivers are declared.
6. **Permissions.** Only recording-related permissions are requested (see README).
   There is no `INTERNET` permission and no dynamically registered exported receiver
   that handles untrusted intents.
7. **Backups.** `allowBackup=false` plus a `dataExtractionRules` file excluding all
   domains so recordings metadata and settings are not copied into cloud backups.

## Root mode: scope, risks and reversal

Root features are opt-in, disabled by default and implemented as a narrow, auditable
allowlist in `root/RootManager.kt`.

### What root mode does

* **Detection:** executes `su -c id` and checks for `uid=0`; reports the `su` binary and
  the result. Runs only when root mode is enabled in Settings.
* **Optional privileged audio helper (Android 8–9 only):** runs a single generated shell
  script with root that creates `/data/adb/modules/opencorder_privapp/` containing:
  * `module.prop`
  * `system/priv-app/Opencorder/Opencorder.apk` (a copy of the currently installed app)
  * `system/etc/permissions/privapp-permissions-opencorder.xml` granting
    `android.permission.CAPTURE_AUDIO_OUTPUT` to the app's package name
* **Removal:** `rm -rf /data/adb/modules/opencorder_privapp` and a reboot.

### What root mode never does

* It never modifies `/system`, `/vendor`, boot images or recovery.
* It never disables or weakens SELinux or `ro.control_privapp_permissions`.
* It never overwrites user data or unrelated system files.
* It never runs arbitrary user-supplied shell commands. The only root commands are the
  fixed detection, install and removal scripts in `RootManager.kt`.
* It never bypasses secure-window/DRM protections.

### Risks you accept by enabling the helper

* The helper relies on Magisk/KernelSU systemless overlays (`/data/adb/modules`). Other
  root solutions may not support it; the install script fails cleanly if
  `/data/adb/modules` is missing.
* Adding a package to `priv-app` with a permission allowlist touches early boot package
  scanning. A malformed module could affect boot on some ROMs. Removal via recovery
  (delete the module directory) is always possible.
* `REMOTE_SUBMIX` behaviour differs between OEM audio HALs. The helper is **experimental**;
  1.0.0 has not verified it on physical rooted hardware (see `TESTING.md`). If the audio
  track cannot start, the app says so and records without audio.
* The helper is only meaningful on Android 8–9. On Android 10+ device audio is captured
  through the public `AudioPlaybackCapture` API and the helper buttons are hidden.

### Boot-time considerations

The module is placed directly in `/data/adb/modules/` (not `modules_update/`). It takes
effect on the next reboot. "Remove helper" deletes the directory; until the next reboot
the mounted copy remains active.

## Data integrity

* In-progress recordings are written to a staging file; only successfully finalised
  files are published to the library.
* Failed or interrupted sessions delete their staging file; stale staging files are
  cleaned on next start.
* Publishing failures (SD card removed, URI permission revoked, MediaStore error) fall
  back to the app-private library and surface a warning, so recordings are not silently
  lost.

## Out of scope

* Attacks that require an already-compromised device, root malware, or a malicious root
  manager.
* Physical-access attacks.
* Other apps with `READ_EXTERNAL_STORAGE`/MediaStore access reading recordings you
  deliberately saved to shared storage.
