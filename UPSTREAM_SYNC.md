# Android upstream synchronization

Every Linux preview/release records a review here, including reviews with no new
changes. Fetch commits and tags before implementation or compilation; integrate
applicable changes before final packaging. Follow [AGENTS.md](AGENTS.md) and the
[Linux release checklist](linux-desktop/package/linux/RELEASE_CHECKLIST.md).

## 2026-12-01 — Linux Preview 27

- Official repository: <https://github.com/DELOS-STREAM/DELOS-android>.
- Latest stable Android release: [1.6.0](https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v1.6.0), published 2026-11-30 22:53:55 UTC.
- Release commit: `f3c5b162f2c414416dd8ee13113f5dc0118c30ce`.
- Latest reviewed upstream tip: `8742cee0efbebc49a1a9a29ceb146f28d89fb941`.
- Previously reviewed revision: `970cc272f319d76ac91b76df3f05ba8178b41516`, recorded in PORTING.md's Android parity pass on 2026-11-29. The Linux Android source baseline remains 1.3.3; this is a selective review, not a claim that all Android 1.6 features are implemented.
- `git fetch origin --tags --prune` succeeded before source edits/builds. The GitHub latest-release API independently confirmed the release and publication date.
- Reviewed the intervening commit log/diff, 1.5/1.6 changelog and release notes,
  CONTRIBUTING.md, ENGINEERING_RULES.md, GUI/performance/input/settings changes.
  Upstream has no AGENTS.md. CONTRIBUTING.md and ENGINEERING_RULES.md have no
  intervening changes. Post-release commits concern Discord support automation
  and the new NOT_VERIFIED.md index, not the streaming client.

### Integrated or already applicable

- Android `ArtDecode` (`b0037eb16`): Linux artwork decode now uses a dedicated
  background-priority executor, capped at two threads on this 8 GB target.
  Network requests retain their existing coordinator, priority and cancellation.
- Android row navigation, identity-keyed PC/app items, immediate focus callbacks
  and restoration informed the Linux focus correction. Discovery insertion no
  longer controls traversal order; screens and modal layers own separate focus.
  This fixes a Linux-specific registry defect; it is not a cherry-pick of the
  unrelated Android ring animation fix.
- Android's settings order (resolution, frame rate, bitrate, codec) and lack of
  touch-only settings on a device without touch already match the Linux subset.
- Explicitly reviewed application selection in Android PcRepository/GameLauncher,
  NvHTTP and the pinned Moonlight worker. No intervening upstream app-ID/UUID
  mapping or PC-selection fix resolves the Linux reports. Preview 27 adds
  authenticated identity verification and ambiguity rejection at worker handoff.

### Excluded Android-specific changes

- MediaTek operating-rate and finite MediaCodec retry fixes (`3eca28562`): Linux
  uses the verified VAAPI/FFmpeg worker, not MediaCodec. No worker/native changes.
- Android TV leanback detection, ADPF input boost, battery broadcast handling,
  TV remote classification/colour-key/tutorial mapping: Android platform APIs.
  An Intel KDE computer driving a TV is not an Android TV device.
- Android DualSense USB ownership/replug and Joy-Con/merged Switchroot rumble:
  Linux uses SDL and the existing native streaming worker's controller path.
- Discord bot, Android build/bench variants, APK release metadata and localization
  changes to unported Android-only features: outside the native desktop runtime.
- No changed GameStream authentication/encryption code or new security advisory
  was found in the reviewed interval. Android 1.4.1's malformed PlayStation key
  validation/log scrubbing remains relevant only when PlayStation is ported.

### Deferred features and reasons

- TV cached backdrop, static art/Contour, removed glass/glow, TV loader and
  restricted stream-menu tiles: platform-specific performance policy. Preserve
  the accepted animated KDE interface and measure it before adopting this look.
- Shared live-bounds ring glide (`f7ce35194`), held context-menu look and selective
  cover recomposition: Linux currently draws item-local rings and uses a simpler
  shelf. Port the shared motion infrastructure in a separately validated milestone.
- 144/165/240 FPS, full per-game settings/menu auto-save, haptics, PlayStation
  Remote Play and DELOS Tide remain deferred with their capability/UI/backend
  dependencies. Preserve the tested 1080p60 worker and frame pacing defaults.
- Android application sources were not wholesale replaced. Android SDK tests
  were not run; the independent Linux suite exercises its reused Kotlin sources.

Physical validation of Preview 27 remains required. A future review must compare
against `8742cee0efbebc49a1a9a29ceb146f28d89fb941`, even if no changes are found.
