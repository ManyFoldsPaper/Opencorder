---
name: Device test report
about: Share what worked and what did not on your device (very valuable for compatibility)
labels: device-report
---

**Device**
- Model:
- Android version / API level:
- Build fingerprint (`adb shell getprop ro.build.fingerprint`):
- RAM / chipset (if known):
- Rooted? Root manager (Magisk/KernelSU/other):

**Build tested**
- Opencorder version:
- GitHub release APK / self-built debug / release:

**Results** — please mark pass / fail / not tested and add notes:

| Area | Result | Notes |
|---|---|---|
| App launches, light/dark theme | | |
| Low / Balanced / High preset recording | | |
| Output plays, duration/resolution/size correct | | |
| Pause → resume → stop | | |
| Rotation mid-recording | | |
| Microphone audio | | |
| Device audio (Android 10+) | | |
| Device audio via root helper (Android 8–9) | | |
| App library storage | | |
| Shared Movies storage | | |
| SD card folder (SAF), including removal/fallback | | |
| Low-storage stop | | |
| Quick Settings tile (start via activity, stop directly) | | |
| Library rename / delete / share / play | | |
| Root helper install / remove (if rooted) | | |

**Output inspection** (optional, e.g. `ffprobe` summary):

**Logs / comments:**
