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

Read `docs/GUI.md`, `docs/gui/SHELL_ARCHITECTURE.md`,
`docs/gui/START_AND_HOME.md`, `docs/gui/SCREEN_SHAPES.md`,
`docs/gui/MOTION_AND_COLORS.md`, `docs/gui/CONTROLS_AND_TEXT.md`,
`docs/SETTINGS.md`, and `docs/STREAM_QUALITY.md` for the area being ported.
The original screen previews are suitable for UI validation, but must remain
explicit previews: never pass fixture data or unimplemented actions off as real
discovery, pairing or streaming.

The target is an i5-7500 with Intel HD 630, 8 GB RAM, an Xbox Elite Series 2 and a
4K TV. Limit native compilation to **two jobs**; cap Gradle workers and memory.
Keep the Linux desktop build independent of the Android SDK. Do not commit
generated binaries, screenshots, caches, credentials or local configuration.
Do not install system packages, change system configuration, or push to remote
repositories without the user's approval. Do not modify unrelated projects.

Preserve the pre-existing PyroWave CMake fix removing the unavailable
`pyrowave_c_test.cpp` and `pyrowave_c_interop_test.cpp` targets. Existing libraries
are under `build-linux/core` and `build-linux/pyrowave`.

Make incremental, reviewable changes and run appropriate checks per milestone.
When the user requests it, create local Git commits for verified milestones; never
include generated build output or screenshots in those commits. Do not push.
Maintain `PORTING.md` with completed work, current status, architecture decisions,
build commands, actual test results, bugs, missing functionality and next tasks.
Distinguish successful compilation, headless rendering, hardware validation and
real streaming. Never claim a test passed unless it actually passed.

## Before every Linux preview or release

Fetch official Android upstream commits and release tags before implementing fixes
or compiling: `git fetch origin --tags --prune` (verify that origin is
`https://github.com/DELOS-STREAM/DELOS-android.git`). Review the latest release,
its release notes, repository instructions and all changes since the last entry
in `UPSTREAM_SYNC.md`. Check whether upstream fixes the issue being worked on.
Port applicable changes before final packaging; preserve Linux implementations
and never blindly merge or rebase Android main. Record the date, Android version,
release SHA, reviewed tip, previous reviewed SHA, integrations, exclusions,
deferrals/reasons and associated Linux preview in `UPSTREAM_SYNC.md`, even when
there are no upstream changes. Follow
`linux-desktop/package/linux/RELEASE_CHECKLIST.md` for every build.

Run one Gradle invocation at a time (the desktop wrapper takes a nonblocking
checkout lock). Inspect active builds before starting, monitor existing work,
reuse successful tasks/caches, avoid clean builds and cap Gradle at one worker
for release verification. Keep native compilation capped at two jobs. Reuse the
verified Preview 26 worker, SHA256
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`;
never rebuild it without explicit maintainer approval. The worker build task is
opt-in with `-PapprovedWorkerRebuild=true` only after that approval. Record evidence
and a proposed fix if it needs changes; continue independent work meanwhile.
Preserve rollback packages, use new artifact names, verify relative-name checksum
sidecars, extracted runtime permissions (including jspawnhelper), diagnostics,
native loading and the embedded worker checksum. Do not install automatically.
The maintainer's standing instruction requires each completed Linux preview to
be committed and published as a GitHub pre-release on the `linux` remote, with
package/source archives, checksums and release notes. Push only `linux-native`
to `linux`; never push to Android `origin`, force-push or overwrite an earlier
release. Mark physical acceptance as pending when it was not actually performed;
it does not block a development pre-release under this publication instruction.
