# DELOS native Linux port

Work in this repository on `linux-native`. The objective is a genuine native Linux
port of DELOS Android 1.3.3, initially for CachyOS x86-64 / KDE Plasma Wayland.
Preserve the Android application, GPL-3.0 license, attribution, and working native
Moonlight common C and PyroWave implementations. Moonlight Qt in the sibling
directory is reference material only: never replace DELOS with it or depend on it
at runtime. Do not use Android emulation or Waydroid.

Reuse original Kotlin/Compose components, data and assets wherever practical.
Preserve the console interface, game library, animated backgrounds, themes,
glass/blur, Unbounded/Figtree fonts, Phosphor icons, focus animations, controller
navigation, SteamGridDB art, game information, profiles, per-game settings,
stream menus, launch/exit animations, keyboard, PyroWave and feasible SGSR modes.
Do not redesign the interface unnecessarily. Keep upstream changes small.

## Read only what the task needs

Start with [PROJECT_STATE.md](PROJECT_STATE.md) and [HANDOVER.md](HANDOVER.md).
Then select relevant sections from this map; do not read every document or scan
vendored sources, caches and build trees by default.

| Task | Read next |
| --- | --- |
| Locate components | [ARCHITECTURE.md](ARCHITECTURE.md), then named source files |
| Fix a defect | Relevant [BUGS.md](BUGS.md) entry and failed approaches; [TESTING.md](TESTING.md) |
| Change a boundary or policy | Relevant [DECISIONS.md](DECISIONS.md) entry |
| Build/performance | [Build audit](docs/LINUX_BUILD_PERFORMANCE.md), desktop Gradle files |
| Package/publish | [RELEASE_PROCESS.md](RELEASE_PROCESS.md), [release checklist](linux-desktop/package/linux/RELEASE_CHECKLIST.md), newest [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md) entry |
| UI work | [GUI index](docs/GUI.md), then applicable `docs/gui/SHELL_ARCHITECTURE.md`, `START_AND_HOME.md`, `SCREEN_SHAPES.md`, `MOTION_AND_COLORS.md`, `CONTROLS_AND_TEXT.md` sections |
| Settings/stream quality | [SETTINGS.md](docs/SETTINGS.md), [STREAM_QUALITY.md](docs/STREAM_QUALITY.md), relevant Linux adapter |
| Historical evidence | Search [PORTING.md](PORTING.md) for the specific preview/bug; do not load the whole ledger |

These files are persistent project memory. Maintain them in the same session as
the work; never rely on conversation history. Each fact has one owner; link to
it elsewhere. Keep PORTING.md as dated milestone/build/test evidence with links
to current architecture, decisions, bugs, commands and next tasks.

## Mandatory workflow

1. Read this file and only the documentation relevant to the assignment.
2. Check branch, status, remotes, recent commits and active builds. Record existing
   dirty paths and preserve them; no reset, wholesale staging or overwriting work.
3. Establish scope and acceptance criteria; use available context before asking.
4. Investigate the root cause before edits. For previews, review Android upstream
   first as required by RELEASE_PROCESS.md; check for an applicable upstream fix.
5. Review failed approaches in BUGS.md/PORTING.md; retry only with new evidence.
6. Implement focused, reviewable changes; avoid unrelated refactoring/features.
7. Run relevant automated/regression checks. Add coverage for fixed defects,
   including fresh-load persistence, fullscreen handoff/error return and launcher
   symlinks when affected. Test extracted artifacts for packaging changes.
8. Update the owning documentation and dated evidence with actual results/limits.
9. Update HANDOVER.md with changes, checks, unresolved work and the next action.
10. Review the diff, stage intended paths, commit and push authorized work to
    `linux`/`linux-native`. Never force-push or include another developer's work.
11. Publish every successfully completed development preview under RELEASE_PROCESS.md.
    Documentation-only work does not require a version bump or preview release.
12. Identify pending physical acceptance explicitly. After preview publication,
    stop development for maintainer tests until the next instruction.

For collaboration, agree file ownership or use an isolated worktree on an
explicit assignment. Share no build outputs across simultaneous builds; recheck
status/diff immediately before staging and before pushing. Use targeted `rg`,
short output and named tests. Keep handovers concise and replace stale current
status; preserve dated historical evidence with explicit supersession notes.

## Build and application invariants

- Keep the desktop build independent of Android SDK. Use one desktop wrapper
  invocation at a time; its nonblocking lock must stay intact. Inspect/monitor
  existing work before starting. Avoid clean builds; reuse matching artifacts.
- Native compilation has **at most two jobs**. Release Gradle has **one worker**;
  retain the existing heap/metaspace/test caps. See TESTING.md for the physical
  8 GB Intel HD 630 machine and the Moonlight Flatpak performance reference.
- Reuse the verified Preview 26 worker, SHA256
  `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
  Never rebuild without explicit maintainer approval. Only after approval may
  `-PapprovedWorkerRebuild=true` enable the task. If it needs changes, record
  evidence/proposed fix and continue independent authorized work.
- Preserve native Moonlight common C and PyroWave libraries in `build-linux/core`
  and `build-linux/pyrowave`. Preserve the PyroWave CMake fix removing unavailable
  `pyrowave_c_test.cpp` and `pyrowave_c_interop_test.cpp` targets.
- Fullscreen intent has one settings owner shared by F11, Settings and session
  launch. Never persist compositor state, minimization or handoff as a preference.
  Restore the saved mode after worker exit, including errors. Maximization alone
  is not fullscreen. Compositor assertions are not physical gameplay acceptance.
- Keep original screen fixtures explicitly labeled previews; never imply they
  perform real discovery, pairing or streaming. Preserve the streaming engine
  and Android sources during shell/window/packaging-only work.

## Publication and safety boundaries

Official remotes: `origin` is `https://github.com/DELOS-STREAM/DELOS-android.git`;
`linux` is `https://github.com/DELOS-STREAM/DELOS-linux.git`. Before each preview
or release, fetch Android with `git fetch origin --tags --prune`, review release
notes/instructions and all changes since the last UPSTREAM_SYNC.md review, port
applicable changes selectively and record integrations/exclusions/deferrals even
when unchanged. Never blindly merge or rebase Android main.

Standing authorization requires every completed preview to be committed and
published to `linux` as a uniquely named GitHub **pre-release**, with portable
and Arch packages, corresponding DELOS/worker sources, relative-name SHA256
sidecars and release notes. Push only branch `linux-native` and the new preview
tag on its exact commit. Verify remote SHA, pre-release status, assets and
checksums. Preserve rollback packages; never force-push, move tags, overwrite
previous assets, push Android origin or silently promote to stable. Pending
physical tests do not block a completed development pre-release.

Do not commit binaries, screenshots, caches, credentials or local configuration.
Do not modify unrelated projects, auto-install packages or change system
configuration. Other remote writes need user authorization. Record compilation,
headless rendering, compositor checks and real hardware streaming separately;
never claim a test passed without evidence.
