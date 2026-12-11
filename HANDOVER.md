# Linux session handover

## Resumed publication audit — current

Privacy remediation and rebuilt candidate tests pass. Publication remains held
for replacement native-library acceptance, final JVM/Skia notice integration and
complete corresponding-source packaging. Of 103 recipes including JDK, 102 are
now authenticated; all 132 copied libraries match signed package bytes. Exact
remaining requirements, candidate paths and limits are maintained in
[the current publication audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).
Original/rebuilt candidates remain preserved. No remote writes have occurred.
Zstd completed all four upstream tests; both source replacements now pass ABI,
privacy and C/Fortran OpenMP functional checks. The all-format JVM/Skia supplement
and guarded replacement packaging are integrated. Final artifact/source packaging
and changed-artifact validation remain. Rebuild 3 was held for an accidentally
packaged Python cache; archive exclusions and a delivered-artifact regression
check now address it. Preserve rebuild 3 and package into a fresh directory. Do not publish the existing candidates
as licensing-cleared. Earlier sections below are historical checkpoints.

## Preview 39 — local development candidate, 2026-12-11

Continue in `DELOS-settings-parity`, branch `bugfix/10-settings-parity`.
The original checkout's unrelated dirty paths are preserved. Preview 34/35 and
intermediate 36/37/38 packages remain rollback artifacts. No reset, merge, push,
tag, publication, installation or service/system changes were performed.

Recovery remains **No deliberate change / unsure**. No overlay, remote desktop
or setting change is assigned as its cause. The physical performance discrepancy
still blocks 1.7.0 acceptance. No live Sunshine or PlayStation stream was started.

## Authorized publication remediation — in progress

Compiler prefix mapping is implemented and regression-covered, including a
failing negative control. Full rebuilt-native suite passes again: 674 passed,
one HDR-window skip, zero failures/errors; strict measured GPU delivery/draw is
240/240 with no CPU mappings/transfers. Same-preview outputs now support isolated
artifact directories, preserving sealed originals. Package rebuild/checks and
source/licensing clearance still determine publication; no remote write yet.

## Publication preflight — 2026-12-11

Explicit Preview 39 push/pre-release approval is recorded, but publication is
held: embedded native build paths fail the release privacy rule, and exact
external dependency/JDK corresponding-source clearance is incomplete. Remote,
permissions, clean snapshot, all four checksums, recursive source and test totals
were reverified. No remote write, merge or tag was made. Details and bounded
recipe results: [publication audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).
The [release-note draft](linux-desktop/package/linux/PREVIEW_39_RELEASE_NOTES.md)
is ready for review. Existing packages remain immutable; do not upload them as
privacy/license-cleared or overwrite them during remediation.

## Completed fixes

- Retain Preview 38's active decoder label, actual output/delivery counts,
  queue/work timing, coalesced status callbacks, bounded GPU-slot behavior and
  linear GL import correction. Synthetic GPU delivery no longer silently passes
  through CPU fallback.
- Fix delayed/reordered FFmpeg provenance using packet-owned metadata through
  output/flush. A 36-frame B-frame fixture reproduced only 34 distinct identities
  before correction. Route transitions now reach normal diagnostic logs.
- Apply top-center picture geometry consistently to SDR, absolute mouse/touch,
  HDR crop/screenshot/ambient and all scale modes. Native HDR API is version 9.
  Actual Compose pixels and centered controls have regression coverage.
- Select persisted metered bitrate from a bounded read-only NetworkManager query.
  Unknown/unavailable service preserves normal bitrate; diagnostics/statistics
  retain the launch/host-confirmed requested target.
- Carry clipboard privacy PR #15 / 5119de26a (waspsoton / ChatGPT) and Codex's
  458c5a4a6 exception-redaction follow-up. The KDE-sensitive hint is advisory.
  Fresh-load tests verify already-implemented clear-default keys preserve imports.
- Synchronize Android app/ and shell-desktop/ to 3f6a6b03d after the final fetch.
  Current Pearl is an edge-adaptive non-ML filter. Linux output stays disabled;
  no model is trained and no inference runtime is selected for Michal's proposal.
- Prepare a user-installable SteamOS Flatpak with the independent Valve WSI layer,
  runtime isolation, dependency/license inventory and LCD/OLED tester instructions.
  Broad host-OS access was rejected; the accepted route bundles the layer and
  exposes only the gamescope graphics socket, not the host OS library tree.

## Verification

| Check | Actual result |
| --- | --- |
| Full Linux suite, required-GPU mode, portable build/smoke | 675 total: 674 passed, one HDR-window skip, zero failures/errors; 9m 26s |
| Measured synthetic 1080p60 HEVC | 240 decoded/delivered/drawn, all GPU, zero CPU mappings/transfers |
| Geometry/privacy/preferences | Native FIT/FILL/STRETCH, actual Compose pixels, fresh loads, special-key import/default and seven clipboard cases pass |
| Flatpak packager regressions | Five passed, including preservation of existing output/sidecars |
| Android Pearl reference | 16 arithmetic/shader tests passed with source-extracted asset-path constants; no Android GLES compile/run |
| Tracked binary manifest | 776 binaries match saved hashes |
| Extracted portable and Arch | Java/ProcessBuilder, JNI/core/SDL and launcher/PATH/symlink checks pass |
| Final SteamOS bundle | Export/import commit matches; WSI ABI, engine/SDL, 800p HEVC VAAPI/software and strict 1080p60 GPU rendering pass on Intel/Freedesktop 26.08 |

Existing draw/FPS/p95 thresholds and build memory/job caps are unchanged. These
are automated component/container checks, not physical streaming acceptance.
Dated commands/results and source/archive evidence belong in [PORTING.md](PORTING.md).

## Local packages

| Purpose | Path relative to this worktree |
| --- | --- |
| CachyOS portable | `linux-desktop/build/distributions/delos-linux-1.6.3-preview-39-x86_64.tar.gz` |
| CachyOS Arch | `linux-desktop/build/distributions/arch/delos-linux-preview-1.6.3.preview-39-x86_64.pkg.tar.zst` |
| SteamOS test bundle | `linux-desktop/build/distributions/delos-linux-1.6.3-preview-39-steamos-x86_64.flatpak` |
| Exact recursive source | `linux-desktop/build/distributions/delos-linux-1.6.3-preview-39-source.tar.gz` |

Use matching relative-name `.sha256` sidecars. Never overwrite rollback packages.
Implementation commits: `1081effec` (Android sync), `1241088e6` (Linux fixes).
Application/packaging source: `922bcf590e64d1874f468891a79535b0a95c252a`.
All four Preview 39 sidecars verify. Source verification matched all 3,767
committed recursive blobs/modes. The final Flatpak imported to its exact exported
OSTree commit; all 132 native dependency hashes match. Preview 34/35 portable/Arch
and available source sidecars reverified. Final documentation follows that source
checkpoint; no code/package rebuild or older-asset overwrite was needed.

## Remaining release blockers and acceptance

The live discrepancy and intermittent recovery remain unexplained. GPU fallback
is persistent for a session and does not alone explain recovery in the recorded
connection. Queue/scheduling pressure, actual live paths, overlay overhead,
client-vs-network loss and metric boundary differences need matched evidence.
See [the performance audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md).

For HD 630, compare preserved Preview 34/35, Preview 39 and Moonlight with matched
1920×1080 HEVC SDR, 60 fps, 10 Mbps, source motion, display/pacing/audio/fullscreen
and recorded remote desktop state. Test overlay enabled/disabled; 30 s warmup,
120 s samples, repeated A/B/B/A. The current monitor cannot accept HDR. No panel
latency claim follows from the estimates.

For Deck LCD/OLED use [the tester guide](linux-desktop/package/linux/STEAMOS_TESTING.md):
Desktop/Gaming Mode, built-in inputs, 800p60 and OLED 800p90, AMD VAAPI/render
route, OLED HDR, suspend/resume, reconnection, statistics and total latency.
No read-only filesystem changes or sudo are required. Coordinate one test-host
connection at a time; no tester has been contacted or sent a package automatically.

Issue #10 remains open for handheld brightness/zoom/direct-touch menu APIs,
PS park/resume, Warp/Warp2, VRR, diagnostics sharing and Android-only visibility.
Shared twins require Android-first changes; do not patch the obsolete diagnostic
UI. Repeated discovery/offline polling also has a confirmed shared-source success
accounting problem; no speculative Linux-only filtering/backoff was applied.
Issue #16's UI/backend integration is present, but absent GPU/console stages
remain unavailable and physical parity/latency acceptance is pending. Details:
[settings parity](docs/LINUX_STREAM_SETTINGS_PARITY.md), [BUGS.md](BUGS.md).

SteamOS-specific limits, WSI compatibility and public dependency source/build
recipe review are in [SteamOS notes](docs/LINUX_STEAMOS.md). No Flathub release
or cross-GPU hardware pass is claimed. Coordinate the future model format,
operators, colour/precision, memory and latency budget with Michal before any
AI runtime decision; [integration contract](docs/LINUX_AI_UPSCALING.md).
