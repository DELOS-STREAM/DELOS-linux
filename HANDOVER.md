# Linux session handover

## 2026-12-15 — #42 fixed; stop at physical acceptance

Session scope overrides historical release/branch instructions: no Preview 41,
packaging, release, tag or main merge. Isolated checkout `/tmp/delos-issue42`,
branch `linux-native`, based on Linux main `c11968fa2fcab611d7b263fd81880adc0d5d086d`.
The original Preview 32 linux-native checkout and its 21 dirty/untracked paths
are preserved; no checkout/reset/stash/staging there. All sealed Preview 40,
held and rollback artifacts are untouched. No worker/native library rebuild.

Fix commit: `16d922eea733107f2ef8b508791c699187588a16` (#42). Capture/log/free
GError with operation, desktop UTF-8 text, domain/code; retain both ScreenSaver
paths, Portal fallback and nonfatal streaming. Portal refusal/timeout also logged.
Fourteen focused JUnit tests passed (11.5 s total compiler/test run): real GLib
error/variant allocation, error release, fallback, refusal/timeout, release failure
and five existing async lifecycle cases. The initial fixture callback-index error
was corrected before the passing run. No full regression, Gradle app/native build,
packaging, hardware stream or physical acceptance performed.

Exact executed harness: `python3 /tmp/run-delos-idle-tests.py` (cached Kotlin 2.4.21
K2JVMCompiler, JVM 17 target, 512 MiB compiler/256 MiB test heap; JNA 5.6.0,
JUnit 4.13.2 and existing Preview 40 JAR only for unchanged DiagLog linkage).
It compiles only LinuxIdleInhibition/StreamIdleInhibitor and their two test classes,
then runs JUnitCore. The test source is committed; the temporary harness/output
stays outside the repository. Standard future focused selection:
`./linux-desktop/gradlew test --tests '*LinuxIdleInhibitionTest' --tests '*StreamIdleInhibitorTest' --offline --console=plain --no-daemon --max-workers=1`.
That command was not run here; its normal native prerequisites still apply.

PR #41 is merged at `47de0246e6c6b812e3d401c5d0f433bcf5d89ae2`;
Linux main has no changes after the supplied checkpoint. Android reviewed through
`2b431ad3411c9fdbd021a67d598128d81f2577dc`. Tutorial remaster, first-use hints,
AYN glyphs and new responsive refinements are deferred; benchmark/shared earlier
layout work is already carried. No Android-owned source/resource edits.
Merge-tree dry run finds `third_party/CHECKSUMS.sha256` conflict; no merge attempted.
Details belong to [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).

**Next action: Lee's physical tests only.** Commands and acceptance steps are in
[the physical gate](docs/LINUX_STREAM_ACCEPTANCE.md#limited-physical-gate--2026-12-15):
full timeout/menu hold and post-disconnect sleep, responsive GUI/controller,
matched HD 630/Moonlight performance, persisted GPU classification, Deck Desktop
and Gaming Mode. The sealed Preview 40 cannot verify the new #42 diagnostic text.
Do not infer physical passes or 1.7 readiness from these targeted tests.

Older handover sections below are historical and do not authorize more work.


> **Branch rule (owner, 2026-12-12):** all work happens on branches from `main` and is merged into `main`; `linux-native` is frozen, never push to it. [AGENTS.md](AGENTS.md) and [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md) are the rules; older notes here that say otherwise are obsolete.

## Idle diagnostic draft PR #43 — 2026-12-16

Draft [PR #43](https://github.com/DELOS-STREAM/DELOS-linux/pull/43), code commit
`39fdf2946b57ab5f813cd556245c56368b3278bb`. Branch pushed and draft status
verified after explicit authorization. No merge, tag or release.
Based on main `2a1ae06e17c47efd83d40e11864b29ed3e083fc5`. Reapplies only the
Linux source/tests from `16d922eea733107f2ef8b508791c699187588a16` for #42.
Fourteen focused JNA/native-error and async lease tests pass against this base;
no application/native build, full suite, package, merge or release. Real GLib
GError/GVariant allocations are used with controlled desktop responses; the
unchanged diagnostic logger links from the existing sealed test JAR.
Full timeout, post-disconnect display sleep and SteamOS Desktop/Gaming Mode remain
physical acceptance requirements. The separate installer PR is independent.

## Preview 39 published — maintainer physical acceptance next

Download: https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-39

Experimental pre-release, latest disabled. Tag/source commit:
`e292287e6ed4e2c210deb8acefa0640faa865555`. All 20 uploaded assets match their
sealed local SHA256 digests, names and sizes;
[full verification](docs/LINUX_PREVIEW_39_PUBLISHED_ASSETS.json). Main and stable
status are unchanged. No tag/asset replacement or 1.7 final publication.

Local release assets: `linux-desktop/build/distributions/preview39-rebuild4`,
with Arch package in `arch/`. Portable, Arch, SteamOS bundle, recursive DELOS/worker
sources, native/GCC/Rust/OpenJDK sources, guide and checksum files are uploaded.
All original/held Preview 39 and rollback packages remain preserved. The other
checkout and unrelated projects/services are untouched. Publication privacy and
corresponding-source blockers are resolved; see the audit for exact evidence.

Automated results remain 674 passed/one HDR-window skip/zero failures. Final strict
GPU validation delivers/draws 240/240 with no CPU maps/transfers, p95 0.94 ms.
Fifteen packaging regressions, all four Zstd upstream tests, C/Fortran OpenMP,
portable/Arch runtime/privacy and imported SteamOS/Valve WSI checks pass.

Stop development for physical acceptance. Use the attached Steam Deck guide for
Desktop/Gaming Mode, built-in controls, AMD decode, 800p60/90 as supported, OLED
HDR and suspend/resume/reconnect/statistics. On HD630 compare Preview 34/35/39 and
Moonlight with matched settings and overlay on/off. Recovery remains **No
deliberate change / unsure**. Physical slowdown/recovery, Deck and HDR remain
release blockers; current Intel monitor cannot test HDR. Existing #10/#16 parity
gaps/new Auto surround and the DELOS lead's model/runtime coordination are still pending.

The sections below preserve preparation evidence; publication next steps in them
are superseded by this current record.

## Installer recovery draft PR #44 — 2026-12-16

Branch `bugfix/installer-runtime-recovery` is based on main
`2a1ae06e17c47efd83d40e11864b29ed3e083fc5`, independent of the #42 diagnostic PR.
Adapts the Preview 40 helper from `97c14e00cb0b4c7ab749f27ec639168f7d414239`
to current stable names. Runtime/native validation precedes atomic replacement;
retained version directories, external helper and receipt support rollback and
interruption recovery. Stable and preview installs/data remain separate. Upstream
Steam, Kishi, stable Flatpak and all-format uninstall behavior is retained; only
portable removal gains the same transaction lock.

Seventeen transaction/migration fixtures and 49 existing installer checks pass;
three shell scripts pass bash syntax checks. No full suite, application/native
build, new package, real-profile installation, merge or release. The new code is
not in any sealed Preview 40 or existing release artifact. Explicit authorization then allowed the two feature-branch pushes and draft PRs.
Draft [PR #44](https://github.com/DELOS-STREAM/DELOS-linux/pull/44) contains code
commit `3aaee4b10821d78bf8d632b39f188e6c72f0571b`; its separate #42 companion is
[PR #43](https://github.com/DELOS-STREAM/DELOS-linux/pull/43). Both draft states and
remote code SHAs were verified. No merge, tag or release.

[Recovery contract and commands](linux-desktop/package/linux/INSTALLATION_RECOVERY.md).
Physical acceptance: real packaged upgrade/rejection/rollback with retained
profiles/pairing, native dependencies and Java child processes on target systems;
Steam shortcut/desktop registration and preview coexistence; Deck Desktop/Gaming
Mode. Process-interruption recovery does not claim power-loss durability.

## Preview 39 — final publication preparation

Final validated candidates: `linux-desktop/build/distributions/preview39-rebuild4`.
Original Preview 39, held rebuilds 1–3 and all Preview 34/35 rollback packages are
preserved. Work remains in DELOS-settings-parity; the other checkout is untouched.

Completed: native compiler-path remediation; Python-cache archive exclusion and
artifact regression; exact native/JDK/static Rust source closure; 143 JVM/Skia
notices; guarded same-version Zstd/OpenMP source replacements. No worker rebuild,
system installation, unrelated service change, speculative runtime or model work.
Detailed source hashes/provenance and limits: [publication audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).

Validation: 674 passed/one HDR-window skip/zero failures; old app/native JAR entries
unchanged. Fifteen packaging regressions, four Zstd upstream tests and C/Fortran
OpenMP checks pass. Portable/Arch cache/privacy, runtime/JNI/launcher checks pass.
Final Flatpak import/export, independent Valve WSI ABI, all native/notice hashes,
800p codec controls and strict 240/240 GPU delivery/draw pass with no CPU maps or
transfers; available-to-draw p95 0.94 ms. Thresholds remain unchanged.

Packages retain standard Preview 39 filenames inside rebuild4: portable tar.gz,
Arch package under arch/, SteamOS Flatpak; recursive DELOS sources, native/GCC,
Rust and OpenJDK source archives; matching sidecars and Steam Deck guide.
Final recursive source generation/seal and authorized push/pre-release publication
are next, then compare every uploaded digest. Use `main` and a new
preview-39 tag only, pre-release=true/latest=false. Publication evidence will be
recorded separately; this checkpoint claims no remote write.

Physical acceptance remains pending: matched HD630 Preview 34/35/39/Moonlight,
overlay enabled/disabled, slowdown/recovery, Deck LCD/OLED Desktop/Gaming modes,
controls, AMD decode, 800p60/90 where supported, suspend/resume/reconnect and HDR.
Recovery is **No deliberate change / unsure**. The Intel monitor cannot test HDR.
No 1.7 release readiness or full functional/GUI parity is claimed. Use the shipped
Steam Deck guide; never disable SteamOS read-only mode. Existing #10/#16 capability
gaps remain listed below/in release notes; new upstream Auto surround is deferred.
Coordinate the DELOS lead's model/format/runtime requirements before AI integration.

## Historical checkpoints — superseded by the current audit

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
  no model is trained and no inference runtime is selected for the DELOS lead's proposal.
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
operators, colour/precision, memory and latency budget with the DELOS lead before any
AI runtime decision; [integration contract](docs/LINUX_AI_UPSCALING.md).
