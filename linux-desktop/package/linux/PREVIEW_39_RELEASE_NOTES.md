# DELOS Linux Preview 39 — experimental testing release

Draft release notes. **Not published:** privacy/source audit gates remain open.
This is a development preview, not 1.7.0 final or a stable-release recommendation.

## Fixes

- Correct packet/frame correlation across FFmpeg reordering and delayed flush;
  retain active decoder, actual decoded/delivered/drawn counts, queue/work timing
  and estimated total latency. Missing stages remain unavailable.
- Retain GPU-capacity/drop handling and linear GL import fixes, with coalesced
  status callbacks and strict GPU delivery regression coverage.
- Apply top-center picture geometry across SDR, HDR, input mapping,
  ambient bars and screenshots; keep centered controls consistent.
- Honor persisted metered bitrate using a bounded read-only NetworkManager query;
  retain the requested/host-confirmed target in statistics.
- Carry clipboard privacy changes
  (by [@waspsoton](https://github.com/waspsoton),
  [#15](https://github.com/DELOS-STREAM/DELOS-linux/pull/15), ChatGPT)
  and Codex's exception-redaction follow-up. KDE's sensitive hint is advisory.
- Synchronize Android sources to `3f6a6b03d`; no AI model training or new inference
  runtime is included. Linux Pearl output remains disabled pending integration.

## Automated validation

674 tests passed, one HDR-window test skipped, zero failures/errors. Synthetic
1080p60 HEVC GPU validation delivered and drew 240/240 measured frames with zero
CPU mappings or transfers. Existing performance thresholds are unchanged.
Extracted portable/Arch runtime, JNI, ProcessBuilder and launcher checks passed.
These results are component checks, not proof of physical streaming performance.

## Steam Deck test packaging

A user-installable Flatpak targets Freedesktop 26.08 with independent Valve WSI
integration and retained notices. It needs no disabled SteamOS read-only
filesystem, sudo or system package changes. The runtime is a separate download.
Exact export/import, WSI ABI, 800p VAAPI/software fixtures and strict GPU rendering
were checked on Intel/Freedesktop; SteamOS, AMD and OLED are not hardware-verified.
Follow the attached Steam Deck installation/testing guide for Desktop/Gaming
Mode, built-in controls, 800p60, OLED 800p90, AMD decode, OLED HDR, suspend/resume,
reconnection, statistics and total latency.

## Outstanding issues and physical acceptance

The physical Preview 35 performance discrepancy against Moonlight and intermittent
slowdown/recovery remain unexplained and block 1.7.0 acceptance. Recovery is
**No deliberate change / unsure**; no action is assigned as its cause. Compare
Preview 34/35/39 and Moonlight under matched settings with overlay on/off. Do not
assume all reported latency or loss counters have identical boundaries.

Steam Deck LCD/OLED, actual AMD hardware decode, Desktop/Gaming Mode controls,
OLED HDR, suspend/resume and reconnection need physical acceptance. The current
Intel monitor cannot test HDR. A negotiated HDR flag or screenshot is insufficient.

Issue #10 still has handheld menu APIs, PS park/resume, Warp/Warp2, VRR,
diagnostics sharing, Android-only visibility and shared discovery/poll accounting
gaps. Issue #16 integration does not supply absent GPU/console timing or replace
physical parity acceptance. Coordinate Michal's future model/runtime requirements
before choosing an AI inference runtime.

Preserve Preview 34/35 and other rollback packages. No stable promotion, 1.7.0
final release or physical acceptance is implied. Existing Preview 39 artifacts
remain held for privacy and corresponding-source clearance; see the
[publication audit](../../../docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).
