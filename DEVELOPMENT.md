# Development Guide

## Getting started

1. Read [ARCHITECTURE.md](ARCHITECTURE.md) and [docs/RESEARCH.md](docs/RESEARCH.md).
2. Install JDK 17 and Android SDK 35 — see [BUILDING.md](BUILDING.md).
3. Run `./gradlew testDebugUnitTest assembleDebug`.
4. Install the debug APK on a device or emulator: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

The debug build uses application ID `com.opencorder.app.debug` (so it can be installed
alongside a release build) and has no R8 shrinking.

## Code conventions

* Kotlin, 4-space indentation, official Kotlin style.
* Keep the capture path allocation-light: no per-frame object churn, no byte arrays of
  full frames in the engine (audio chunks are the only byte buffers, 4 KB).
* Never add a dependency without a concrete benefit and a note in `THIRD_PARTY_NOTICES.md`.
* Never add network permissions or network code.
* All blocking work (MediaCodec, MediaMuxer, `su`, file I/O, MediaMetadataRetriever)
  runs off the main thread: service worker executor, dedicated engine threads, or
  `Dispatchers.IO`.
* User-visible errors must be specific (what failed and what to do). No silent `catch {}`
  around user-facing operations; low-level cleanup catches are fine.
* `RecordingStateHolder` is written on the main thread (service posts from worker
  threads). Keep it that way.
* Pure logic that can be unit-tested belongs in objects without Android framework
  dependencies (`VideoConfigCalculator`, config models, naming helpers).

## Adding a setting

1. Add the field to `AppSettings`/`RecordingConfig` in `settings/SettingsStore.kt` or
   `core/Models.kt`.
2. Read and write it in `SettingsStore.read()` / `write()`.
3. Consume it where it matters (service, engine, publisher, UI).
4. Add a row to `ui/SettingsScreen.kt` and wire it in `ui/OpencorderApp.kt`.
5. Add a unit test for any parsing/clamping logic.

## Modifying the recording engine

`RecordingEngine` has strict threading rules:

* `start()` and `stop()` are called sequentially on the service worker thread.
* `pause()` / `resume()` are called from the main thread and only touch volatile flags,
  `VirtualDisplay.setSurface`, and the `ptsLock` state.
* The video drain thread and audio thread are the only writers to `MuxerController`.
* Never call `codec.stop()` from a drain thread. `stop()` joins threads first and only
  forces `codec.stop()` if a join times out.
* Keep `signalAudioEos`/`signalEndOfInputStream` paths so the muxer always receives EOS;
  otherwise the MP4 moov atom may be missing.

When changing anything here, test a pause/resume cycle and a 5+ minute recording on a
real device and inspect the output with `ffprobe`/`MediaInfo`.

## Git and commits

* Commits are small and descriptive (`recording: ...`, `ui: ...`, `docs: ...`).
* Update `DEVELOPMENT_LOG.md` for significant work, problems and tests performed.
* Do not commit `local.properties`, build outputs or APKs inside `app/build`.

## Release process

See the release checklist in [BUILDING.md](BUILDING.md). Every release must include the
release APK, source archive, SHA-256 sums and release notes, and must be tested at
least with the automated tests and the emulator smoke test.
