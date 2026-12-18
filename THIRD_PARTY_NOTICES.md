# Third-party notices

Opencorder's own source code is licensed under the Apache License 2.0 (see `LICENSE`).
At build time it links the following open-source libraries; they are not vendored in
this repository and are resolved by Gradle from Google Maven and Maven Central.

| Component | Version | License |
|---|---|---|
| Kotlin standard library & coroutines | 2.0.21 / 1.9.0 | Apache-2.0 |
| AndroidX Core KTX | 1.15.0 | Apache-2.0 |
| AndroidX Activity Compose | 1.9.3 | Apache-2.0 |
| AndroidX Lifecycle (runtime-compose, viewmodel-compose) | 2.8.7 | Apache-2.0 |
| Jetpack Compose (BOM) — UI, Foundation, Material 3, Material Icons Extended | 2024.12.01 (icons 1.7.6) | Apache-2.0 |
| JUnit (test only) | 4.13.2 | Eclipse Public License 1.0 |
| AndroidX Test / Espresso (androidTest only) | 1.2.1 / 3.6.1 | Apache-2.0 |

No third-party runtime code is copied into this repository. The Android system APIs
used (MediaProjection, MediaCodec, MediaMuxer, AudioRecord, TileService, StorageManager,
etc.) are part of the Android framework and are used under the terms of the Android SDK.

The launcher icon, notification icon, UI layout and all application code in `app/src`
were written for Opencorder.
