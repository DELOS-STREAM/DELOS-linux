# Current Linux project state

Updated 2026-12-02 for local backend Phase 2 preparation; Preview 32 is the rollback release. Handover: [HANDOVER.md](HANDOVER.md).
Evidence: [PORTING.md](PORTING.md); parity owner: [UI comparison](docs/LINUX_UI_PARITY.md).

## Backend review and Phase 2 preparation — local only

Permanent worktree: `/home/lee/projects/delos-linux/DELOS-linux-backend`, branch
`backend/phase1-interface`. Both Phase 1 commits and all 3,647 worktree files were
preserved during relocation. Original dirty linux-native source remains untouched.
Migration evidence and checks belong in PORTING.md.

[Interface review](docs/backend/INTERFACE_REVIEW.md) finds API 1 unsuitable to freeze
without service ownership, failure/cancellation and event-contract hardening.
An offline driver LinkageError reproduced a false successful terminal result;
recorded as BACKEND-R2 in BUGS.md, not fixed in this documentation-only task.
[Developer specification](docs/backend/COMPOSE_INTEGRATION.md) proposes API 2.0;
[IPC plan](docs/backend/PHASE2_PLAN.md) is design only. No new GUI plan or developer
sign-off was supplied, so compatibility is assessed against existing Android contracts.
The [physical HD 630 runbook](docs/backend/HD630_BENCHMARK.md) is prepared, unexecuted.
No source edits, worker rebuild, push or publication. Next: interface agreement,
then service hardening/fixture IPC; native changes require separate rebuild approval.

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
