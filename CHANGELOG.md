# Changelog

All notable changes to Opencorder are documented in this file.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

_Nothing yet._

## [1.0.0] — 2026-12-19

First public release.

### Added

- Screen recording via Android `MediaProjection` → `VirtualDisplay` → hardware H.264
  `MediaCodec` surface encoder → `MediaMuxer` (MP4).
- Foreground recording service with ongoing notification, chronometer, pause/resume and
  stop actions; Android 14/15 foreground-service and consent ordering.
- Automatic capability-based encoder and size selection (hardware first, descending size
  ladder, 16-pixel alignment, tall-screen aspect-ratio handling).
- Audio: microphone on all versions; device playback via `AudioPlaybackCapture` on
  Android 10+; graceful video-only fallback when audio cannot start.
- Quality presets Low / Balanced / High / Custom; orientation policy (Auto, Portrait,
  Landscape).
- Storage destinations: app library, shared `Movies/Opencorder` (MediaStore / legacy),
  and SD-card folder via Storage Access Framework with persisted permission; private
  staging, publish-on-stop, fallback to app library with warning; free-space checks at
  start and during recording; cleanup of interrupted sessions.
- Recordings library with lazy thumbnails, play, share, rename, delete and metadata.
- Quick Settings tile: launches the consent flow when idle, stops an active recording.
- Optional root mode: real `su` detection, diagnostics, and a reversible systemless
  privileged audio helper module for device audio on Android 8–9 (experimental).
- Compose Material 3 UI with dynamic colour, dark theme, Home / Library / Settings.
- Automated JVM unit tests, instrumented test sources, lint gate, GitHub Actions workflow.
- Documentation set (research, architecture, testing, compatibility, security, privacy,
  build and development guides) and this changelog.

### Fixed

- Video presentation timestamps are rebased to a zero-based recording timeline and exclude
  paused intervals, so MP4 duration no longer includes device uptime and stays aligned
  with audio timestamps (found and fixed during the Android 15 emulator smoke test).
