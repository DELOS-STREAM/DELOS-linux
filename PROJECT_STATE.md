# Current Linux project state

Updated 2026-12-04 for local backend process ownership; Preview 32 is the rollback release. Handover: [HANDOVER.md](HANDOVER.md).
Evidence: [PORTING.md](PORTING.md); parity owner: [UI comparison](docs/LINUX_UI_PARITY.md).

## Preserved checkpoint and next validation stage

Local stable experimental checkpoint tag backend-experimental-checkpoint-20261204
preserves 62ad1f749 evidence and 39ade46eb code/packages. GUI/backend architecture
unchanged. Moving 1080p60 source and guarded comparison are prepared; actual Windows
playback and reference 60-FPS delivery remain prerequisites, not new passing results.
Michal's concise integration status is in docs/backend/INTERFACE_REVIEW.md. Current
checkpoint assets, source eligibility, helper/gate state and limits belong in newest
PORTING/HANDOVER and docs/backend/MOVING_60FPS_VALIDATION.md. No publish/install/push.

## Native physical-output target

KRDP is remote administration only, not a DELOS requirement/dependency. Target:
native CachyOS / physical KDE Wayland / HD 630 hardware decode / physical output.
Connected diagnostics, unattended disconnected output and physical gameplay
acceptance are separate. A sleeping DP-1 was found; awake fullscreen connected
controls now render all received frames, without product changes. User-disconnected native output
comparison now completed for both clients (>5min each), with awake DP-1, zero RDP
clients/inactive capture, native hardware decode and fullscreen mapping verified.
Physical gameplay/60-FPS source acceptance is still pending. Current native results
and separately labeled remote controls belong in PORTING/HANDOVER.

## Backend Phase 2 — local experimental implementation

Current local work fixes confirmed BACKEND-R6: cached launch-thread retirement
triggered the worker's parent-death SIGTERM at 60 seconds. A dedicated session
process owner retains orphan protection and reaps before cleanup; unexpected
native zero exits fail. API/IPC/Compose and protected worker unchanged. Verified local portable/Arch/source packages and a >5-minute packaged stream
are recorded in the newest PORTING entry and HANDOVER. Remote visibility
remains separate. No push/publication/install authorized for this experiment.

Permanent worktree `/home/lee/projects/delos-linux/DELOS-linux-backend`, branch
`backend/phase1-interface`. Maintainer approved working API 2 (provisional for GUI
review) and a separate experimental worker build. Original dirty checkout and
protected worker are preserved; GUI still uses API 1. No push/publication.

[Implementation](docs/backend/PHASE2_IMPLEMENTATION.md): application-owned service,
fatal-error fix, neutral models, bounded lifecycle/events/controls, private typed IPC,
numeric app identity, readiness/telemetry and native input ownership. Reuses existing
Moonlight media paths. [Integration](docs/backend/COMPOSE_INTEGRATION.md) and
[installation](docs/backend/EXPERIMENTAL_INSTALL.md) describe the current surface.
Tests/packages and their actual evidence belong in PORTING.md. Physical HD 630,
AMD/NVIDIA/Deck streaming, focus/audio/controller and performance acceptance remain
pending. The [HD 630 runbook](docs/backend/HD630_BENCHMARK.md) now includes path D.

## Backend Phase 1 — local interface proposal

User authorized a separate local branch and implementation; no push/publication
until the interface is agreed. Branch `backend/phase1-interface`, isolated worktree
`/home/lee/projects/delos-linux/DELOS-linux-backend`, based on `aedb5ff4c`. Original dirty linux-native
checkout preserved; no unrelated GUI changes included in commits.

GUI-free Java service/client, Linux session coordinator extracted from Main.kt,
versioned interface/IPC proposal, benchmark runner and hardware matrix:
[backend architecture](docs/backend/ARCHITECTURE.md). The pinned worker and native
media code remain unchanged. New control-plane readiness/statistics/live controls
are explicitly unavailable with the legacy worker; no physical benchmark run.
Checks and limits are in PORTING.md. The review above supersedes the Phase 1 next action.

## Published rollback baseline — Preview 32

Maintainer authorized continued UI work. Original Android remains the reference.
LibraryArtwork.kt adapts optional SteamGridDB static cover/wide/hero/logo and DELOS
IGDB service contracts with exact unique matches, XDG cache, bounded image files,
128MiB provider image budget and role-scaled textures. No credentials are stored
or bundled. DELOS_STEAMGRIDDB_API_KEY and DELOS_METADATA_URL are both absent from
this development environment; live external services are unverified.

Selected enrichment is debounced; Sunshine decoding loads nearby games in batches
of two with selected cover first, retaining disk cache and bounded memory. Actual
Sunshine art remains available as fallback. Featured wide/logo/hero presentation,
shared host/game gliding rings and search across supported settings rows added.
The original worker and all Preview 29/30/31 window/return/launcher fixes remain.

Published [Preview 32](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-32)
at `dcb1bec781bc1d1f2bb8464155527fbbbc0c4515`. Public non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes and five downloaded
checksum sidecars verify the archives. Recursive source verification: 3,473 exact
committed blobs/modes. Full suite: 173 pass, zero failures/errors/skips; both
extracted runtime checks and virtual KWin normal/immediate-error return pass.
Twelve comparison PNGs include clearly labelled original artwork fixtures at all
three requested sizes. All 56 older distribution files retain saved hashes.

Automated/package/publication evidence belongs in PORTING.md. Assets: portable,
Arch, exact recursive DELOS sources, worker sources, twelve comparison PNGs with
original clearly labelled artwork fixtures, relative SHA256 sidecars and notes.
No artifact, screenshot, credential or local configuration committed.

## Pending acceptance and limitations

Physical acceptance of Previews 29–32 remains pending, not passed: real KDE worker
normal/error return and focus, Xbox, audio, sustained HD 630 VA-API/EGL, TV and
Steam Deck. Actual Android-device comparison and HD 630 responsiveness measurements
remain pending. Offline artwork/HTTP fixtures are not live provider/gameplay proof.

Unrelated GUI work remains with its owner. Incomplete: manual/animated artwork selection, full IGDB details, ranked/alias
settings search, full impact/help catalogue, eager row virtualization, Android
focus scroll-carry/shadows and launch/exit choreography. The new backend assignment supersedes the earlier stop-after-publication instruction.

Preserve unrelated untracked FINAL_REPORT.md, `treaming diagnostics`, and
`eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Official origin/linux remotes unchanged; push only linux-native/new preview tag.
