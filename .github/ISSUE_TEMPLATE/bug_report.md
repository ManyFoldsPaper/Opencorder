---
name: Bug report
about: Report something that does not work as documented
labels: bug
---

**What happened**
<!-- A clear description of the actual behaviour. -->

**What you expected**
<!-- What should have happened instead. -->

**Steps to reproduce**
1.
2.
3.

**Device and build**
- Device model:
- Android version / API level:
- Opencorder version (from Settings → About):
- Storage destination in use:
- Audio source in use:
- Build: GitHub release / self-built (commit):

**Logs**
<!--
adb logcat -c ; reproduce ; adb logcat -d > opencorder-log.txt
Attach or paste relevant lines (recording service/MediaCodec/MediaMuxer errors).
-->

**Checklist**
- [ ] I checked the known limitations in COMPATIBILITY.md.
- [ ] This is not about capturing DRM/protected/secure content (not supported by design).
- [ ] I did not include private information in logs.
