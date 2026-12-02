# Linux session handover

## 2026-12-02 — Preview 29 development verification

Current state: [PROJECT_STATE.md](PROJECT_STATE.md). Dated evidence and exact
commands: [PORTING.md](PORTING.md). Preview 29 development checks passed; final
source archive/publication verification is the remaining release action.

Retained the existing draft: shared settings, EWMH fullscreen, delayed iconify
handling, canonical launcher resolution and focused regressions. Added immediate
worker-failure compositor coverage and real runtime smoke for both archive
formats. No media/worker/native changes. Android review refreshed before builds.

Checks: targeted 14 tests and full 163 tests pass (no failures/errors/skips),
portable packaging/runtime smoke (2m13s), Arch build (24.01s) and extracted Arch
runtime smoke pass. Final packaged JARs pass virtual KWin fullscreen/decorations/
geometry, normal handoff and immediate failure in both modes. The bypass control
fails with Iconic/HIDDEN, demonstrating the race. The original smoke exit `1`
had no trace and cannot be conclusively attributed; no speculative app fix added.

Logs are temporary under `/tmp/delos-p29-resume`; do not commit them. The initial
rerun reused the old session script and overwrote its result file; the original
failure is retained in the previous dated audit. Subsequent runs save separate
results/logs. All 18 rollback/native baseline hashes match; pinned worker intact.

Next: commit intended source/docs, produce and verify recursive sources at that
exact commit, push only linux-native/new preview-29 tag, publish/verify pre-release
and record publication evidence. Then stop for the physical acceptance checklist
in [TESTING.md](TESTING.md#evidence-and-acceptance). Do not start Preview 30.

Preserve unstaged/untracked root files `FINAL_REPORT.md`, `treaming diagnostics`,
and `eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Use command-local `-c user.name=Codex -c user.email=codex@localhost` when committing;
do not change system/global Git identity. Git/Gradle/socket operations require
the appropriate sandbox escalation in this session.
