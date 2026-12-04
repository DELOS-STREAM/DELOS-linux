# Current Linux backend source handoff

Updated 2026-12-04. Current owner: [source handoff](docs/backend/SOURCE_HANDOFF.md).
Next action: [HANDOVER.md](HANDOVER.md). Architecture/contract:
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md) and
[API 2 integration](docs/backend/COMPOSE_INTEGRATION.md).

Initial source delivery was pushed and independently verified on 2026-12-04:
`b3aec68bfa250405fc6d6d7addb2800834afcee8` matched local and remote
`lee/backend-fixes`. The push created the branch without force or tags;
remote main and linux-native hashes were unchanged. A subsequent documentation-only
commit records this receipt; consult the branch tip for the latest handoff.

User clarified that Michal wants our existing backend work delivered to the official
Linux repository's `lee/backend-fixes` branch; he will integrate it himself.
This branch starts from our original `backend/phase1-interface` history, common
base `aedb5ff4c`, through `4414a78ac`, plus preserved tooling and handoff documentation.
The separate rewritten-engine review remains local under
`review/michal-native-baseline-20261204` at `b96989b62`; it is not merged here.
No push to main/linux-native, force push, release, package publication or install.

API 1 baseline, API 2 application service, IPC 1 experimental native worker,
startup/failure/lifecycle fixes, benchmark methodology and prior native-output
results are included. The 60-second creating-thread retirement defect is fixed
without removing parent-death protection. See the handoff for exact commit inventory.
The original GUI's only committed delta is historical backend delegation/source
wiring, not visual changes. Do not transplant that Main.kt into Michal's new GUI.

Current verification: 70 Java backend tests and 10 tooling tests passed;
173 desktop tests passed with zero failures/errors/skips.
The unchanged serialized native retry passed all 25 checks. The initial
three-second probe-stop timeout remains documented; its cause is unconfirmed.
Initial native retry evidence is retained rather than hidden. Tests do not establish
controlled moving 1080p60 or human-observed physical gameplay acceptance.

All 29 pre-existing dirty files and worktrees are preserved. The two completed
player-server fixes are copied/committed here; originals remain dirty in the old
worktree. The protected worker and existing packages remain unchanged. No native
worker rebuild or new benchmark/stream is part of this source-delivery task.
