# Backend lifetime fix — 2026-12-04

Current assignment authorizes local implementation, complete regressions, new
experimental packages and >=5-minute live/Moonlight comparison. No push, publish
or installation. Work remains on backend/phase1-interface; original GUI worktree
and protected workers are preserved.

BACKEND-R6 is fixed with a dedicated process owner that outlives launch executor
retirement, retains the unchanged native parent-death guard, and joins before
private-file cleanup. Unsolicited native ENDED/zero exit cannot report COMPLETED.
API 2, IPC 1 and Compose contract unchanged. Owner architecture:
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md#session-owned-process-lifetime-2026-12-04).

Standalone backend/tool checks pass: 70 Java + four tool. Initial complete native
run passed 24 checks; final packaged run also covers a STREAMING service fixture
held across the 65-second native ownership test. Full desktop suite passes: 173,
zero failures/errors/skips, 2m30s. Initial checks stopped at missing unchanged
native submodule and smoke binary in this worktree. Exact source/library/smoke
artifact equivalence was verified before native reuse; final wrapper excludes
only buildNativeAdapters and runs smoke plus pinned-worker verification. Package
and live results will replace this current status before final handoff.

Earlier dated handovers below are superseded for the 60-second shutdown only.

# Invisible-window investigation — 2026-12-04

Maintainer confirms no streaming window appeared. Latest native log shows SDL
SHOWN event/display 0, Intel iHD VAAPI/EGL and actual decode/render-call counters.
This does not prove compositor visibility. Control error 4 occurs after teardown
begins; trigger unknown. No speculative window/renderer fix. Same inherited display
variables and hidden Qt connection screen as retained desktop worker.

Added safe Java environment evidence and minimal experimental worker diagnostics:
bounded SDL window flags/geometry/output changes, first decode/render markers.
Necessary because previous telemetry lacked visibility evidence. Protected worker
and GUI untouched; no API/IPC changes. Next: physical-terminal windowed/fullscreen
comparison with captured client JSON and private native logs using
[runbook](docs/backend/PHASE21_PHYSICAL_TEST.md). 89 backend/tool/native and 173 desktop checks pass in final runs. One pre-marker
handshake failure remains documented; retry and packaged tests pass. Verified
91e10be4a portable/Arch/source packages and checksums: newest PORTING entry. Physical cause remains unresolved; no success claim.

# Phase 2.1 follow-up — 2026-12-04

Latest private physical log shows accepted Desktop launch, VAAPI/Wayland packet
receive and rendering counters; earlier IPC timeout is superseded. Exact observed
window/game/input failure and 59s disconnect trigger remain unconfirmed. No saved
client result. Do not equate native counters with physical presentation acceptance.

Fixed backend failure supervision/late readiness and exit/disconnect race only;
worker unchanged, no rebuild, GUI untouched, API/IPC unchanged. New regression cases
exercise prompt stop/reap, admission reuse, late readiness, NO_VIDEO and exit race.
All 88 backend/tool/native checks and 173 desktop tests pass in final runs;
4cb54cbd7 portable/Arch/source archives and extracted verification pass. Two earlier
concurrent native timing failures remain recorded. Evidence belongs in newest PORTING entry. Next action:
physical retest with saved client JSON and private native diagnostics, specifying
whether Desktop appears and whether a game is selected inside it. No push/install.
Earlier handovers below remain dated evidence.

# Phase 2.1 handover — 2026-12-03

Local backend/phase1-interface only. Physical 520a9e398 real stream failed before
IPC; all earlier discovery/profile/probe passes remain maintainer-reported.
Authenticated bootstrap now precedes platform/EGL/SDL/Qt and profile/discovery.
Fixed sanitized startup labels, private unified append diagnostics and distinct
connect/exit/authentication failures. API 2/IPC 1 and Compose contract preserved.
Exact physical blocking initializer remains unconfirmed; no physical stream passed.

Backend tests: 61 Java + four tool + 19 compiled-native checks pass, including real
non-probe delayed-start and delayed-initialization cancellation. One native run
transiently timed out before markers; rerun passed, retained in session evidence.
Desktop full suite: 173 pass, zero failures/errors/skips. Local de2579fdf portable,
Arch, corresponding source archives/sidecars and extracted verification pass;
see latest PORTING entry for names/hashes. No physical streaming success claimed.
Original checkout untouched; both protected worker hashes verified unchanged.
Next: test new portable on physical KDE using existing private paired profile;
retain private diagnostics and require moving video/audio/input before acceptance.
No push/publication/install. Earlier Phase 2 evidence follows for provenance.

# Linux backend handover

## 2026-12-02 — API 2 Phase 2 experimental implementation

Permanent worktree `/home/lee/projects/delos-linux/DELOS-linux-backend`, branch
`backend/phase1-interface`. User authorized provisional API 2 and separate native
experimental build. Original dirty linux-native checkout and protected worker
remain preserved; no GUI switch, push, tag or release.

[Implementation](docs/backend/PHASE2_IMPLEMENTATION.md) owns architecture/limits;
[developer integration](docs/backend/COMPOSE_INTEGRATION.md) is the actual Java
surface; [IPC 1](docs/backend/IPC_V1.md) owns the wire contract;
[installation](docs/backend/EXPERIMENTAL_INSTALL.md) describes local artifacts.
Service is GUI-independent/application-owned, with JVM-wide admission, cancellation,
quarantined cleanup, bounded observers/controls, native readiness/telemetry/input
ownership. BACKEND-R2 fatal-error regression fixed locally, including retained API 1.
Worker reuses pinned Moonlight paths and is built under a separate experimental name.
No video/audio frames enter Java. Host quit/live bitrate and HDR/AV1 remain unsupported.

Final backend checks: 82 pass (61 service/wire/profile/API1, 17 compiled offline native
IPC/protocol, four benchmark-tool). Targeted desktop compile/regressions also pass;
24 desktop tests pass. Final local packages use source commit 520a9e398; portable
`delos-backend-experimental-api2-520a9e398-x86_64.tar.gz` and separate Arch package
are in linux-backend/build/distributions with corresponding sources/sidecars.
Checksums/extracted launchers/17 stripped-worker probe tests/source-byte comparisons
pass. Original 21 dirty files and both protected worker hashes reverified unchanged.
Exact commands, package names and hashes belong in PORTING.md.
Offline protocol tests do not establish hardware, sound or visible frame output.

Next: install the separate local experiment on the HD 630 machine and follow the
[matched A/B/C/D runbook](docs/backend/HD630_BENCHMARK.md). Require real pinned app
launch, moving video/hardware decoder, audio/controller, menu focus/capture and
repeated normal/error cleanup before performance claims. Obtain original developer
review of provisional API 2 before GUI integration. AMD/NVIDIA/Deck/Gamescope and
ABI acceptance remain separate. Optional CUDA interop was not compiled in this
artifact; NVDEC acceptance is not claimed. Keep original rollback available.
