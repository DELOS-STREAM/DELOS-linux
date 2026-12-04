# Checkpoint and moving-source stage prepared — 2026-12-04

Local tag backend-experimental-checkpoint-20261204 preserves 62ad1f749 evidence and
39ade46eb immutable code/packages; exact identities in
[checkpoint manifest](docs/backend/CHECKPOINT_2026-12-04.json). No application, GUI,
native/architecture change, rebuild, install, push or publication. New work is
validation tooling/source assets and documentation only; eight tooling tests pass.

Original 1080p60 clip is verified: 60s, 3,600 distinct decoded frames, SHA in newest
PORTING entry. Windows source player must be opened fullscreen/looping on the actual
Sunshine PC. File FPS does not prove playback/capture FPS. No new game/moving-source
measurement yet. A named game would need its exact repeatable benchmark/replay and
fresh authenticated single-app profile; never silently substitute a menu.

Temporary helper delos-motion60-player-20261204 serves only stimulus/player on LAN
and existing Tailscale, port 8765, explicit peer allowlist; one-hour lease. Restarted
after Windows reachability report. Host-side HTTP 200/206 and Windows Tailscale route
verify; actual Windows browser success/playback remains pending. No firewall,
network or KRDP configuration changes. Existing RDP remains disconnected.

Gate delos-moving60-validation-recovery-20261204 waits for actual Windows 60-FPS
fullscreen telemetry + no RDP capture, then pilot-checks reference delivery and runs
120s settling + 600s observation per native client. Status:
/tmp/delos-moving60-validation-20261204/stage-status.json (currently waiting).
Private controller/runner are /tmp/delos-moving60-stage.py and
/tmp/delos-moving60-runner.py; no static Desktop run is counted as this stage.

[Method and limits](docs/backend/MOVING_60FPS_VALIDATION.md),
[status report for Michal](docs/backend/INTERFACE_REVIEW.md#status-for-michal--2026-12-04),
[actual preparation evidence](PORTING.md#experimental-checkpoint-and-moving-source-preparation--2026-12-04).
Report prepared, not sent. Next: user opens the controlled source or identifies
specific game/replay; inspect live source/gate state before any performance claim.
Keep physical observation/audio/controller/60-FPS acceptance pending. Older native
and remote-control results below remain separate dated evidence.

# Native disconnected comparison complete — 2026-12-04

KRDP is administration only; native CachyOS / physical KDE Wayland / HD 630 decode /
DP-1 output is the target. User closed RDP; both unattended tests completed with
zero RDP clients/inactive capture and awake unlocked 1080p60 DP-1 throughout the
guard samples. Initial KWin inventories verified fullscreen mapping for each client.
KRDP server stayed available. Temporary
KDE power/screensaver inhibitors released afterwards; saved configuration unchanged.

Existing package 39ade46eb: DELOS 316.52s, native incoming/decoded/rendered
21.85 FPS / 21.85 FPS /
21.81 FPS, pacing discards 0.01%.
Installed Moonlight: 316.70s,
21.66 FPS / 21.66 FPS /
21.66 FPS, pacing discards 0.00%.
Both intentional stops exit 0; DELOS CANCELLED/no failures, owner remained alive.
Full methods, CPU/GPU/RSS and limits: newest
[PORTING entry](PORTING.md#unattended-native-output-comparison--2026-12-04).
Private summary `/tmp/delos-native-physical-20261204/disconnected/summary.json`.

Keep earlier RDP-connected controls separate. DPMS was found off; the awake
fullscreen connected controls rendered all ~22 received FPS, but this does not
isolate DPMS/fullscreen/capture causality. No RDP-specific product tuning. No source,
GUI/protected worker changes, rebuild, install, push or publication this session.

Physical visibility/audio/controller, controlled moving 60-FPS game, TV/Deck and
end-to-end latency acceptance remain pending. Next test should supply a known
60-FPS moving scene and physical observer; native/remote counter data alone are
insufficient. Existing lifetime fix/tests/packages remain valid. User may reconnect
RDP normally; no active benchmark needs preserving. Earlier handovers follow.

# Backend lifetime fix verified locally — 2026-12-04

Implementation/package source `39ade46eb`, backend/phase1-interface. No push,
publication or installation. GUI/API 2/IPC 1/Compose contract and protected/native
workers unchanged. A dedicated process-creating owner thread survives cached
executor retirement and joins after reaping; the native parent-death guard remains
armed. Unexpected native end/zero exit is a failure. Architecture:
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md#session-owned-process-lifetime-2026-12-04).

Checks: 99 backend/tool/native and 173 desktop pass, plus SDL smoke and pinned
worker verification. Desktop reused exact verified unchanged native artifacts
because this isolated worktree lacks the common-c submodule/smoke output; initial
setup failures and native-reuse hashes are recorded. Portable/Arch/source packages
and SHA256 sidecars, extracted launchers/symlinks/probes, 25 packaged native checks,
licenses and exact recursive corresponding-source bytes pass.

Packaged DELOS streamed 316.65s beyond readiness: normal disconnect,
exit 0/CANCELLED, no failures; owner thread survived every observation beyond 60s.
Native incoming/decoded/rendered: 21.53 FPS /
21.53 FPS / 9.99 FPS; valid installed
Moonlight reference: 21.73 FPS /
21.73 FPS / 9.99 FPS over 316.74s.
Live unsolicited worker termination reports FAILED, not COMPLETED. Full results,
checksums, invalid first reference capture, timings and limits: newest
[PORTING entry](PORTING.md#backend-process-ownership-fix--2026-12-04).

Unresolved: remote visibility and low-FPS/pacing symptoms remain separate. No
physical panel/audio/controller/gameplay or full 60 FPS acceptance is claimed.
Original 21 dirty paths and pinned worker hashes are preserved. Next action:
maintainer review of this local package and a separately scoped visibility/pacing
investigation. Do not push, publish or install without the next instruction.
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
