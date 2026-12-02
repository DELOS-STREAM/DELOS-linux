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
exact counts, package/extraction results and hashes belong in PORTING.md.
Offline protocol tests do not establish hardware, sound or visible frame output.

Next: install the separate local experiment on the HD 630 machine and follow the
[matched A/B/C/D runbook](docs/backend/HD630_BENCHMARK.md). Require real pinned app
launch, moving video/hardware decoder, audio/controller, menu focus/capture and
repeated normal/error cleanup before performance claims. Obtain original developer
review of provisional API 2 before GUI integration. AMD/NVIDIA/Deck/Gamescope and
ABI acceptance remain separate. Optional CUDA interop was not compiled in this
artifact; NVDEC acceptance is not claimed. Keep original rollback available.
