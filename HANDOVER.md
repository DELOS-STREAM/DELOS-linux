# Linux session handover

## 2026-12-02 — interface review and Phase 2 preparation

Permanent backend worktree: `/home/lee/projects/delos-linux/DELOS-linux-backend`,
branch `backend/phase1-interface`. Preserved Phase 1 commits d1802cfce/b910ba25b and
all 3,647 files/modes/symlink targets. Cross-device relocation required a verified
copy and git worktree repair; temporary duplicate removed only after verification.
The original dirty linux-native checkout and protected worker remain unchanged.

- [Review](docs/backend/INTERFACE_REVIEW.md): application-scoped admission, failure
  semantics, cancellation/cleanup, event delivery, capability combinations and
  menu/window ownership need work before freezing the GUI contract.
- [Concise developer spec](docs/backend/COMPOSE_INTEGRATION.md): proposed API 2.0,
  independent of unchanged Phase 1 API 1 and proposed native IPC 1.0. No developer
  sign-off or independent new GUI specification was available.
- [IPC plan](docs/backend/PHASE2_PLAN.md): private Unix socket/stdin bootstrap,
  typed messages, bounded queues/deadlines, offline fixtures first; supersedes
  Phase 1's unimplemented extra-descriptor sketch.
- [HD 630 benchmark](docs/backend/HD630_BENCHMARK.md): matched A/B/C runs,
  120 s warm-up plus 600 s measured window, explicit instrumentation limits;
  prepared only, no real stream or camera measurement performed.
- Review fixture reproduced BACKEND-R2: LinkageError can yield apparent success.
  BUGS.md links to owning review/evidence. No application source fixes made.
- After relocation: 15 standalone backend and 4 benchmark-tool tests pass;
  original 24 desktop regressions/compile are prior Phase 1 evidence, not rerun.
  Current exact verification/document results belong in PORTING.md.

Next: agree API/settings/window boundary with original developer, then authorize
service hardening and fixture IPC work. Native IPC/app-ID/readiness changes need
separate explicit worker rebuild approval. Preserve API 1 rollback and both worker
source provenance/licences. No GUI changes, worker rebuild, push or release.
Physical Intel/AMD/NVIDIA/Deck, audio/input and window handoff acceptance still pending.
