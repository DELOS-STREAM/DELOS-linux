# Linux session handover

## 2026-12-02 — local backend Phase 1

User explicitly requested implementation on a separate branch and prohibited
pushes/releases until interface agreement. Do not publish this work or rebuild the
protected worker. Branch `backend/phase1-interface`, worktree
`/tmp/delos-backend-phase1`, base `aedb5ff4c`. Original linux-native dirty checkout
is untouched; its unrelated GUI edits/untracked files are not in these commits.

- Java 17 service/client in linux-backend; no Compose dependency or per-frame JVM
  traffic. Native worker still owns decoding, rendering, pacing, audio and input.
- WorkerBackendCoordinator extracts authenticated preflight and native-session
  orchestration from Main.kt; UI owns presentation and saved fullscreen intent.
- [Architecture](docs/backend/ARCHITECTURE.md), [API/IPC](docs/backend/INTERFACE_V1.md),
  [benchmarks](docs/backend/BENCHMARKS.md), [hardware](docs/backend/HARDWARE.md).
- Standalone backend tests: 15 pass; benchmark-tool tests: 4 pass; focused desktop
  regressions: 24 pass, zero failures/errors/skips. Desktop Kotlin/Java compilation
  passes. Exact commands/native reuse evidence belong in PORTING.md.
- Pinned worker SHA matches Preview 26. No worker/native rebuild, physical stream,
  compositor test, package extraction, benchmark comparison or release performed.
- Legacy adapter cannot confirm readiness, export structured statistics, apply live
  controls or explicitly quit the remote app. Proposed IPC is design only.
  Standalone profiles require explicit private test identity preparation; fresh
  authenticated app-list checks remain available only through the Linux adapter.

Next: review proposed API with the original GUI developer; run matched standard
Moonlight Qt / unchanged worker / backend-client HD 630 sessions. Seek separate
worker-rebuild approval before native IPC changes. AMD, NVIDIA, Steam Deck,
audio/controller/error-return and sustained hardware acceptance remain pending.
Published Preview 32 remains the rollback release; historical evidence in PORTING.md.
