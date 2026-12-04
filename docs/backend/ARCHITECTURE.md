# Linux backend Phase 1

Current delivery: [source handoff](SOURCE_HANDOFF.md) on `lee/backend-fixes`. The
API 1 proposal below is historical; implemented API 2 owns the current service/IPC
contract. Source-branch publication is now authorized; binary releases are not.

Status: local proposal, API major 1, 2026-12-02. Interface agreement is pending.
No push, tag or release is authorized. This session's explicit branch/publication
constraints supersede the general preview workflow. The protected worker is
unchanged. See [interface](INTERFACE_V1.md), [benchmarks](BENCHMARKS.md) and
[hardware matrix](HARDWARE.md).

## Phase 2 implementation supersedes the proposal

The maintainer authorized provisional API 2 and a separate experimental worker.
[Implementation](PHASE2_IMPLEMENTATION.md) owns current architecture/limits;
[integration contract](COMPOSE_INTEGRATION.md) owns the actual Java surface.
API 1 below is retained for rollback; its fatal-error reporting is fixed.
The original GUI and protected binary are unchanged. No push/publication.

## Ownership

`linux-backend/` is plain Java 17 with no Compose, Android, Kotlin, Qt or native
build dependency. It owns session admission, ordered lifecycle events, worker
waiting, cancellation, cleanup, structured failures and unsupported operations.
`Backend.Driver` is the platform adapter boundary; `Backend.Running` owns one
worker's resources. A Backend instance admits one active session. Applications
should keep one service instance per adapter/identity context. Close requests
cancellation; `Session.await()` establishes that cleanup has completed. A launch
that returns after cancellation still has its resources closed. Cleanup is never
interrupted by repeated cancellation. Driver launch operations must respect the
cancellation flag or have bounded network timeouts.

`WorkerBackendCoordinator.kt` is the Linux/Kotlin adapter. It retains the existing
pinned HTTPS identity validation, authenticated app-ID/title validation and
explicit running-app conflict policy. It invokes the unchanged MoonlightQtWorker
adapter and returns the Java session handle. Main.kt retains presentation state,
artwork/discovery coordination and fullscreen restoration; it no longer contains
the default-worker host preflight, launch implementation, log parsing or process
wait/cleanup implementation. The old experimental JNI route remains unchanged.
Desktop public adapter parameters still use Linux model types; the Java API is
the independent contract for a replacement GUI. Splitting protocol/storage into
an independently packaged module is follow-up work, not a requirement to compile
the standalone Java client.

The native worker owns decoding, surfaces, presentation, pacing, audio and gameplay
input. No video frames, PCM samples or frame-by-frame callbacks enter the new JVM
control plane. PyroWave/SGSR are not connected to this adapter.

## Current adapters and rollback

- Desktop adapter: fresh authenticated app list, pinned certificate and explicit
  selection checks, same worker configuration and window handoff as the baseline.
- Standalone legacy adapter: explicitly supplied owner-private QSettings profile,
  exact worker SHA verification, host/port/single cached app-ID/title matching,
  temporary private config and process cleanup. It cannot perform fresh host-list
  validation and supports simple unescaped titles only. Use only a freshly prepared
  profile for a controlled host; it is a baseline exerciser, not a pairing tool.
- Both adapters report CONNECTING on worker creation. Neither invents STREAMING,
  hardware verification, performance statistics or live controls.

The pinned executable is SHA256
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
The existing worker and DELOS source provenance remain in
[worker provenance](../../linux-desktop/native/MOONLIGHT_WORKER_SOURCE.md).
Native libraries/core/PyroWave were neither rebuilt nor removed. No new third-party
code was copied. Java and tooling additions use GPL-3.0-or-later notices; existing
Moonlight licences and source distribution obligations remain intact.

Work is isolated on `backend/phase1-interface` in `/home/lee/projects/delos-linux/DELOS-linux-backend`, based
on `aedb5ff4c`. Original checkout stays on linux-native with its pre-existing dirty
paths unchanged. Those unrelated changes are not included in local commits. This
also provides rollback: continue using the original checkout and published Preview
32. No version bump, package replacement, deployment or release was performed.
The isolated branch does not include the uncommitted GUI work; patch applicability
and integration compile are checked separately where recorded in PORTING.md.

## Follow-up after interface review

1. Agree DTOs, readiness definition, errors and disconnect/quit semantics.
2. Benchmark the unchanged worker and standard Moonlight Qt on HD 630.
3. Approve a worker rebuild separately before implementing IPC and app-ID launch.
4. Add negotiated readiness/statistics/controls using the existing native engine.
5. Validate AMD/NVIDIA/Deck; evaluate PyroWave/SGSR in isolated adapters only after
   the conventional path has physical acceptance.

Qt removal is not part of Phase 1. The existing internal worker still uses Qt/QML
startup; the sibling checkout remains reference material, with no runtime use.
