# Linux session handover

## 2026-12-02 — Preview 31 Android welcome and contextual settings

Maintainer authorized Preview 31 while Previews 29/30 physical acceptance remains
pending. Do not mark them passed. Current status: PROJECT_STATE.md; commands and
release verification: PORTING.md. Full Android comparison: docs/LINUX_UI_PARITY.md.

Published [Preview 31](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-31)
at `b84f00b7d116b0050866736d2d20c1c451dd44b6`. Public/non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes, five downloaded sidecars
verify all archives. Recursive sources: 3,470 exact committed blobs/modes. Full
suite: 166 pass; focused capture/controller rerun: 3 pass. Both extracted runtime
checks and virtual KWin normal/immediate-error return pass. Twelve final comparison
PNGs cover 1920×1080, 1280×800 and 3840×2160. Physical acceptance remains pending.

UI map for the incoming developer:

- DeviceFlowContent.kt: live host/start, Pair-new form and profile side layers,
  real library, settings. Main.kt wires profile persistence and top-modal Escape.
- ParityComponents.kt: original-avatar profile chip, shell side overlay, settings
  help/search matcher and qualitative bitrate network indicator. Device/help
  English XML loaded by DelosStrings; original assets copied by processResources.
- GlidingFocus.kt: one settings ring, draw-time animation with shared Android
  Motion.ROW_FOCUS/Glide; first/reduced-motion placement snaps. Full Android
  scrolling carry/shadow is not ported; host/cover rings remain per-control.
- LibraryLayout.kt / shared HomeStandard/HomeCompact retain Preview 30 geometry.
  Sunshine progressive loading/caches and pinned streaming worker are preserved.
- UiComparisonTest renders real adapters with explicit offline fixtures at 1080p,
  4K and 1280×800, exercises resource/search/impact boundaries. Capture assets
  are released, never committed; no Android-device capture or gameplay acceptance.

Next UI work needs an explicit maintainer instruction after publication. Remaining:
SteamGridDB user-key/service adaptation, IGDB metadata service/model/cache adapter,
wide/hero/logos, full settings search/impact/help catalogue, gliding cover/host
rings, launch/exit motion. Inspect Android source before each component. Do not
invent credential defaults, placeholder metadata or a Linux design system.

Physical tests in TESTING.md remain next: fullscreen/F11 persistence, real worker
normal/error disconnect and shell focus, Xbox, audio and sustained HD 630 VA-API/EGL
against Moonlight. Steam Deck and actual Android-device comparison are pending.
Preserve unrelated untracked files listed in PROJECT_STATE.md; no worker rebuild.
