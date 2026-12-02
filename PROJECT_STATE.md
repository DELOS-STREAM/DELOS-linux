# Current Linux project state

Audit: 2026-12-02. Read this short snapshot and [HANDOVER.md](HANDOVER.md) first;
load other documents only for the assigned task. Historical evidence stays in
[PORTING.md](PORTING.md); active defects stay in [BUGS.md](BUGS.md).

## Repository and published baseline

- Working branch: `linux-native`. Application baseline and fetched
  `linux/linux-native` at audit start: `ae75b5aab40c524bbe609bcca4507d6e63d792df`
  (Preview 28). Subsequent workflow documentation commits do not change that app.
- Remotes verified: `origin` → `https://github.com/DELOS-STREAM/DELOS-android.git`;
  `linux` → `https://github.com/DELOS-STREAM/DELOS-linux.git`. Preserve both.
- Other local branches: `main` at `64106b84e`, `preview-23-rollback` at
  `77f1091b2`; neither was changed. No upstream merge/rebase occurred.
- Newest public release: [Preview 28](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-28),
  published 2026-12-01 17:44:54 UTC, pre-release, not draft. Its annotated tag
  resolves to the application baseline above. GitHub's `target_commitish=main`
  is not the tag's resolved commit.
- All six attached assets report `uploaded`: portable package, Arch package,
  worker source archive and their SHA256 sidecars. All six API digests match
  local bytes; archive sidecars use relative filenames. Assets were not
  downloaded again. No explicit DELOS recursive-source archive is attached;
  GitHub's automatic source archive does not include recursive submodules.
- The Linux open-issues API returned only dependency-update PR
  [#1](https://github.com/DELOS-STREAM/DELOS-linux/pull/1), no open bug issues.
  Local BUGS.md remains the detailed bug record; no PR was merged.

## Preview 29 is unfinished

Draft scope: fullscreen preference ownership, compositor handoff/return and
launcher symlink resolution, plus associated tests/packaging. Version fields
already say 29. No Preview 29 distribution, tag or release was found.

Existing JUnit XML from 2026-12-01 19:17 UTC reports **163 tests, zero failures,
errors or skips**, including fullscreen and launcher tests. This is saved evidence,
not a rerun or proof that every current draft file is verified. A saved compositor
smoke result is exit `1` without its diagnostic output: unresolved, not passed.
Release notes still lead with Preview 28. Packaging and physical acceptance are
incomplete. The worker and 17 other artifacts/native files match the prior
Preview 29 baseline hashes (18/18); no native rebuild occurred in this audit.

The unfinished implementation, tests, packaging scripts, UPSTREAM_SYNC.md entry
and two unrelated untracked root files remain outside the documentation commit.
Do not stage them wholesale, delete them or treat this checkout as clean.

## Upstream and priorities

Official Android fetch completed 2026-12-02. Latest release remains
[v1.6.1](https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v1.6.1), commit
`05deaf74c04e58781f19933e7859ed03492482d4`. The draft Preview 29 review in
[UPSTREAM_SYNC.md](UPSTREAM_SYNC.md) ends at
`89cd1aff8b3c6e923e6e3b6d1d0bb48555973aa8`. The new tip
`b44b1e4a38e35f9dc62683c420206a4cfe230c96` changes only Discord-bot issue tracking
and its tests; its full diff was reviewed, with no Linux integration applicable.
This audit is not a new preview synchronization entry. Fetch/review again when
authorized to resume Preview 29 and record that review before compilation.

This session delivers documentation and a build audit only. No Preview 30 or
new application feature is started. Recommended next assignment: investigate
the existing Preview 29 compositor-smoke failure, then finish that preview's
bounded regression/package checks and publish under [RELEASE_PROCESS.md](RELEASE_PROCESS.md).
Physical tests in [TESTING.md](TESTING.md) remain pending and do not block a
completed development pre-release. Stop after publication for maintainer tests.
