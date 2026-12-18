# Building Opencorder

## Requirements

| Tool | Version used for 1.0.0 |
|---|---|
| JDK | 17 (Temurin 17.0.21) |
| Gradle | 8.13 (via `./gradlew`) |
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21 |
| Android SDK Platform | 35 (`platforms;android-35`) |
| Android SDK Build-Tools | 35.0.0 |
| Platform tools | any recent `adb` |

Gradle 9.x is not used; AGP 8.7.3 requires Gradle 8.9–8.x. JDK 25 is not recommended
for AGP 8.7; use JDK 17.

## SDK setup

```bash
export ANDROID_HOME="$HOME/android-sdk"          # or wherever your SDK lives
export JAVA_HOME=/path/to/jdk-17
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```

`local.properties` (not committed) must point at the SDK:

```properties
sdk.dir=/absolute/path/to/android-sdk
```

## Commands

```bash
./gradlew assembleDebug             # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease           # signed, R8-minified, resource-shrunk release APK
./gradlew testDebugUnitTest         # JVM unit tests
./gradlew assembleAndroidTest       # compile instrumented tests
./gradlew connectedDebugAndroidTest # run instrumented tests on a device/emulator
./gradlew lintRelease               # Android lint; errors fail the build
```

## Signing

Release builds are signed with `keystore/opencorder.jks` (alias `opencorder`). The
keystore and its default passwords are intentionally public so that anyone can
reproduce a release build and so community builds are upgrade-compatible with GitHub
releases. **Do not reuse this key for anything else.** Override via environment
variables:

```bash
export OPENCORDER_STORE_PASSWORD=...
export OPENCORDER_KEY_ALIAS=...
export OPENCORDER_KEY_PASSWORD=...
```

For a fork that publishes its own releases, generate a new keystore and replace
`keystore/opencorder.jks` (or change `signingConfigs.release` in `app/build.gradle`).

## Release checklist

1. Update `versionCode` / `versionName` in `app/build.gradle`, `CHANGELOG.md` and docs.
2. `./gradlew clean testDebugUnitTest lintRelease assembleRelease`
3. Verify the APK: `apksigner verify --verbose app/build/outputs/apk/release/app-release.apk`
4. Install and run the checklist in `docs/DEVICE_TEST_CHECKLIST.md`.
5. Copy the APK to `dist/Opencorder-<version>-release.apk`, create the source archive:
   `git archive --format=zip --prefix=Opencorder-<version>/ -o dist/Opencorder-<version>-source.zip HEAD`
6. Write `dist/SHA256SUMS` with `sha256sum` for both artifacts.
7. `gh release create v<version> dist/* --title "Opencorder <version>" --notes-file <notes>`

## Reproducibility notes

* Dependencies are pinned to exact versions in `app/build.gradle`.
* R8 full mode is not enabled; resource shrinking is enabled for release.
* Build output is deterministic in content but not byte-for-byte reproducible across
  JDK/Gradle patch versions because of signing timestamps.
