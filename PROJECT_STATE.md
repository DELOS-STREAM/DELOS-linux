# Current Linux project state

## 2026-12-15 — limited diagnostics fix, physical gate

Current session: #42 source fix `16d922eea733107f2ef8b508791c699187588a16`, based on
Linux main `c11968fa2fcab611d7b263fd81880adc0d5d086d`. Fourteen focused tests pass;
no full suite, application/native build, packaging, Preview 41 or main merge.
Preview 40 and rollback packages remain untouched. Android parity review and
outstanding tutorial/glyph/layout changes: [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).
Exact checks/limits and next action: [HANDOVER.md](HANDOVER.md).
Physical acceptance is pending. Older Preview 39/worker status below is historical.


> **Branch rule (owner, 2026-12-12):** all work happens on branches from `main` and is merged into `main`; `linux-native` is frozen, never push to it. [AGENTS.md](AGENTS.md) and [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md) are the rules; older notes here that say otherwise are obsolete.

Preview 39 is published as an experimental pre-release with latest disabled:
https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-39
All 20 uploaded assets match sealed local SHA256 digests. Source/privacy gates
are resolved for rebuild4; physical performance/recovery, Deck and HDR acceptance
remain pending. Development stops for maintainer testing. Current evidence:
[publication audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md) and [handover](HANDOVER.md).
Historical checkpoints below are superseded by the verified publication record.

## 2026-12-13 — main after Preview 39 (not in a published package yet)

Merged into `main` since Preview 39, from the Android merges and Linux ports: Razer Kishi V3 Pro / Pro XL rumble
(hidraw, the installer's device rule) with the stall recovery, Sensa HD haptics on the Kishi XL from PS5 and Vibepollo
waveforms, interface haptics on Linux controllers, wired DualSense voice-coil haptics, DELOS Pearl's Nacre 2 net, the
DELOS Tide pacing fix for a slowing GPU, the default resolution by screen class, the tablet library layout and the
1.7.0 bug fixes in the changelog. None of the controller features has run on Linux hardware yet (the Deck was offline).
Pearl and Tide run in Linux streams, so the HANDOVER note that the Linux Pearl output stays disabled is superseded.
Not on Linux yet: Ambient mode's Remove letterboxing renderer (DELOS-android#289; the shared setting exists).

## 2026-12-11 — Preview 39 publication preflight held

The maintainer explicitly authorized experimental pre-release publication.
Privacy and corresponding-source verification did not clear the current sealed
artifacts; no remote writes were made. [Publication audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md)
owns the findings, checksums, recipe results and remediation boundaries. Existing
automated results below remain valid; release readiness is not established.

## 2026-12-11 — local Preview 39 built and verified

Local Preview 39 completes the current automated fixes and portable/Arch checks:
674 passed, one HDR-window skip, zero failures/errors. Android app/shared shell
match 3f6a6b03d. Delayed frame provenance, top-center SDR/input/HDR geometry,
metered bitrate and clipboard privacy are corrected. Actual Compose pixels,
fresh-load settings and required-GPU HEVC have regression coverage.

The final SteamOS Flatpak passes exact export/import, native/ProcessBuilder,
independent Valve WSI loader ABI, VAAPI/software HEVC and strict GPU checks on
Intel/Freedesktop 26.08. Four archives and their sidecars verify; the exact source
archive matches 3,767 committed recursive blobs/modes. Evidence: HANDOVER/PORTING.
The [consolidated handover](HANDOVER.md) owns package paths, remaining parity gaps,
physical acceptance and next actions. [SteamOS notes](docs/LINUX_STEAMOS.md) separate
Deck-specific limits; no AMD/OLED hardware pass is claimed. Earlier checkpoint
sections below are historical and do not override the Preview 39 handover.

The physical discrepancy and intermittent recovery still block 1.7 acceptance.
Recovery is **No deliberate change / unsure**; overlay on/off testing waits for
the maintainer. Preview 34/35 rollback packages and the other checkout's dirty
work are preserved. No pushes, publication, installation or model/runtime choice.

## 2026-12-11 — physical performance blocker takes priority

Preview 35 launches, connects, plays 1080p and accepts Xbox Elite Series 2 input
according to the maintainer, but its large reported HEVC discrepancy against
Moonlight blocks 1.7.0 acceptance. Recovery is **No deliberate change / unsure**.
The monitor does not support physical HDR testing. Current evidence, telemetry
defects, GPU-slot pressure reproduction and remaining checks belong in
[performance audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md).

Diagnostic fixes and local Preview 38 full regression passed: 662 passed, one
HDR-window skip, zero failures/errors. Required-GPU HEVC: 240/240 GPU deliveries
and draws. Preserve Preview 34/35 and retain thresholds. Matched live and overlay-on/off reproduction is
for later; no agent live stream has been started. Publication needs approval.
The Preview 35 preparation summary below is historical development evidence.

2026-12-11: local Preview 35 is built and validated on `bugfix/10-settings-parity`,
continuing the verified Preview 34 baseline. Current changes, package names,
checks, limits and next action: [HANDOVER.md](HANDOVER.md). Dated evidence:
[PORTING.md](PORTING.md). No push, merge, tag, installation or publication.
Preview 34 and Preview 33 rollback packages retain verified sidecars; the
original linux-native dirty worktree is preserved.

Android app/ and shell-desktop/ are synchronized from fe59c4a18. PC total latency
uses correlated frame completion and estimated SDR/HDR presentation. Missing
values remain unavailable. The Preview 34 settings fixes are retained.
Full regression: 656 passed, one HDR-window skip, no failures/errors; follow-up
native/statistics checks: 19 passed. Both new extracted packages pass runtime,
JNI and launcher checks. These results are not physical streaming acceptance.

1.7.0 readiness is not established. [Settings parity](docs/LINUX_STREAM_SETTINGS_PARITY.md)
owns the functional gaps, [stream acceptance](docs/LINUX_STREAM_ACCEPTANCE.md)
the physical/release requirements, and [BUGS.md](BUGS.md) the polling findings.
[Model integration](docs/LINUX_AI_UPSCALING.md) requires coordination before any
new runtime or training. Physical streaming needs exclusive test-PC availability.
Publication remains gated on explicit approval.
