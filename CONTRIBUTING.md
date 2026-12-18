# Contributing to Opencorder

Thanks for wanting to help! Opencorder values small, correct, well-tested changes over
large feature drops.

## Ground rules

* Be respectful — see [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
* Opencorder stays lightweight: no new dependency without a clear, documented benefit.
* No network access, analytics, ads, trackers, or telemetry will be accepted.
* No attempts to bypass screen-capture consent, `FLAG_SECURE`, DRM or SELinux.
* Security issues go through the private process in [SECURITY.md](SECURITY.md), not
  public issues.

## Ways to contribute

* **Bug reports** — use the bug report template; include device, Android version,
  steps, expected/actual behaviour and logs (`adb logcat -s Opencorder RecordingService`
  or a full logcat around the failure).
* **Device compatibility reports** — the "Device test report" template. Reports from
  low-RAM or old devices are especially valuable.
* **Translations** — keep string changes minimal and report them in the PR.
* **Code** — pick an issue or propose one first for anything larger than a bug fix.

## Development workflow

1. Fork and create a branch (`fix/pause-timestamp`, `feature/...`).
2. Read [DEVELOPMENT.md](DEVELOPMENT.md) and [ARCHITECTURE.md](ARCHITECTURE.md).
3. Make the change with focused commits.
4. Run `./gradlew testDebugUnitTest lintRelease assembleDebug`.
5. If you touched the recording engine, service, storage or tile, test on a real device
   (or at least an emulator with API 34/35) and describe what you exercised.
6. Update docs (`CHANGELOG.md` under "Unreleased", `DEVELOPMENT_LOG.md` for notable
   findings) and open a pull request using the template.

## Pull request expectations

* Explains **what** and **why**, including performance impact (memory, APK size, CPU on
  the capture path).
* Adds or updates unit tests for pure logic.
* States clearly which devices/emulators were used for testing and what was not tested.
* Does not increase APK size noticeably without justification.

## Coding style

Kotlin, 4 spaces, official Kotlin code style, no wildcard imports. Follow the patterns in
the surrounding files. Comments should explain non-obvious platform constraints (why a
lock exists, why an API order matters), not restate code.

## License

By contributing you agree that your contributions are licensed under the Apache License
2.0 (see `LICENSE`).
