# Backend source handoff — 2026-12-04

Initial source delivery was pushed and independently verified on 2026-12-04:
`b3aec68bfa250405fc6d6d7addb2800834afcee8` matched local and remote
`lee/backend-fixes`. The push created the branch without force or tags;
remote main and linux-native hashes were unchanged. A subsequent documentation-only
commit records this receipt; consult the branch tip for the latest handoff.

Use `/home/lee/projects/delos-linux/DELOS-backend-export`, branch `lee/backend-fixes`.
User authorized pushing our existing backend improvements to official `linux`
(https://github.com/DELOS-STREAM/DELOS-linux.git), only this branch. Michal owns
merging/integration. Do not merge his rewritten backend, push main/linux-native,
force-push, publish releases or install packages. Read
[source handoff](docs/backend/SOURCE_HANDOFF.md) for scope, contracts, test commands,
limits and commit inventory. Old no-push statements are historical; release and
installation restrictions remain current.

The original 17 backend commits through `4414a78ac` are preserved. Added player
path fix `574643501` copies two pre-existing dirty helper changes plus documentation.
The previous local native-engine review is preserved on
`review/michal-native-baseline-20261204` (`b96989b62`), outside this branch's ancestry.
The original backend and GUI worktrees retain all 29 dirty files byte-for-byte;
private snapshots and fresh logs: `/tmp/delos-backend-export-20261204`.

Fresh results: 70 backend Java + 10 tooling checks passed; desktop 173 tests passed,
zero failures/errors/skips.
The unchanged serialized native retry passed all 25 checks. The initial
three-second probe-stop timeout remains documented; its cause is unconfirmed. Full evidence and known issues
belong in the source handoff. Protected worker SHA256 remains
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
No experimental worker rebuild; tested binary verified against the original
immutable package after stripping a temporary copy. No source package/binary uploads.

After delivery: Michal reviews/selects service/lifecycle invariants, IPC/hooks and
regressions. API 2 remains provisional; old Compose stays API 1 in this branch.
Physical moving 1080p60, frame pacing/CPU/GPU measurements, observed video, audio,
controller and focus/capture acceptance remain pending. Historical ~22 FPS Desktop
source comparisons do not validate 60 FPS gameplay. KRDP remains administration only.
