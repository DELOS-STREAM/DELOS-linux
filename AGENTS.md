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
