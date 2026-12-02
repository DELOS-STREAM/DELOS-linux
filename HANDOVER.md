# Linux session handover

## 2026-12-02 — workflow and build audit

Scope: persistent documentation and build investigation only. No app feature,
bug fix, worker rebuild, package installation or new preview. Current repository,
release and Preview 29 readiness are in [PROJECT_STATE.md](PROJECT_STATE.md);
do not infer them from version fields or conversation history.

Completed: consolidated AGENTS navigation/workflow; added architecture, state,
decisions, testing, release and build-performance guides; clarified active BUGS
versus historical evidence; added a dated PORTING audit entry. Commands/results
belong in [the build audit](docs/LINUX_BUILD_PERFORMANCE.md), not duplicated here.

## Preserve existing work

The audit began with nine modified tracked files and eleven untracked files.
AGENTS.md's prior permanent instructions are incorporated into the documentation
change. All other pre-existing files must remain unchanged and unstaged:

- `UPSTREAM_SYNC.md`; `linux-desktop/build.gradle.kts`; Arch `PKGBUILD` and
  `package-arch.sh`; Linux `RELEASE_CHECKLIST.md`, `delos-linux-preview.sh`,
  `smoke-packaged-runtime.sh`; desktop `Main.kt`.
- Untracked draft: `DesktopSettingsModel.kt`, `LinuxWindowMode.kt`,
  `X11Fullscreen.kt`; `FullscreenRegressionTest.kt`, `LauncherTest.kt`;
  `FullscreenSmoke.java`; `WINDOW_MODE.md`, `JNA_NOTICE.txt`, `package-source.py`.
- Two unrelated root files: `treaming diagnostics` and
  `eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`
  Their names do not establish repository status; preserve them without staging.

Local audit logs/baseline hashes are under `/tmp/delos-workflow-audit-20261202`;
they are temporary and must not be committed. Saved P29 JUnit XML is under
`linux-desktop/build/test-results/test`. The old compositor smoke has only
`/tmp/delos-preview29-kwin/result` (`1`) and its invocation script; no error trace
was found there. Do not count it as passed or retry blindly.

## Next assigned session

1. Recheck branch/status/remotes and remote tip, then read the relevant BUGS
   entry. Fetch/review Android before any resumed preview fix/compilation.
2. If authorized to resume P29, capture the compositor-smoke failure with its
   assertion/stderr and identify the root cause. Preserve the pinned worker.
3. Finish focused window/launcher regressions and extracted-package checks;
   update release notes/evidence and publish only once P29 is complete.
4. Stop for [physical acceptance](TESTING.md#evidence-and-acceptance). Do not
   start Preview 30 without the maintainer's next instruction.

Documentation validation and commit/push results are recorded in the dated
PORTING entry. Use `git log` and the remote ref for the exact documentation SHA;
the handover does not claim the pre-existing application draft is committed.

This clone has no configured Git author. Recent Linux commits use
`Codex <codex@localhost>`; use command-local `-c user.name=Codex` and
`-c user.email=codex@localhost` options with `git commit` when continuing that
agent identity. Do not change global/system
configuration or invent a maintainer identity to bypass the error.
