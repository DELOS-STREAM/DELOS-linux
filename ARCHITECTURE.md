# Linux architecture

This is the native Linux port of DELOS. Since 2026-12-04 the fork carries DELOS for Android `main` (1.6.3 and later) unchanged under `app/`, and the Linux client compiles more and more of that Android shell instead of keeping its own copies (plan: issue #2; current step: #3).
Selective Android integrations are recorded in [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).
Current delivery status belongs in [PROJECT_STATE.md](PROJECT_STATE.md).

## Component map

| Component | Source and responsibility |
| --- | --- |
| Android application | `app/`; preserved Android implementation and UI reference. Its root Gradle build is separate. |
| Desktop build | [linux-desktop/build.gradle.kts](linux-desktop/build.gradle.kts); independent Kotlin/JVM + Compose Desktop build, JDK 17, no Android SDK. It compiles the Android sources and tests listed in [shell-desktop/shared-sources.txt](shell-desktop/shared-sources.txt) and `shared-tests.txt`, plus the desktop twins in `shell-desktop/src/main/kotlin` (see below). Resources reuse Android fonts, artwork, strings and licenses. |
| Shell | `linux-desktop/src/main/kotlin/com/limelight/desktop/Main.kt` and desktop Compose adapters; DELOS navigation, library, preview screens, settings and focus. |
| Host/protocol | Desktop `discovery/` and `protocol/`; JmDNS discovery, Android-compatible pairing, OkHttp GameStream requests, pinned mutual TLS, authenticated app identity. |
| Persistence | Desktop `storage/`; XDG settings, profiles, known hosts and real host artwork/app caches. Pairing material is private local data, never documentation or fixtures. |
| Stream session | Desktop `streaming/NativeStream.kt`, the in-process engine (the only one since 2026-12-04, DELOS-linux#6): the shared MoonBridge core in DELOS's process, FFmpeg/VA-API decoding, the video drawn in DELOS's window under the shell's own stream interface, SDL audio and controllers. |
| Controller rumble | `linux-desktop/.../desktop/input/PadRumble.kt` (the rumble feel) to SDL, or for a Razer Kishi V3 Pro (XL) to its haptics interface through hidraw (`RazerHapticsHidraw.kt`, the shared `binding/input/razer/` encoder; udev rule `linux-desktop/package/linux/70-delos-razer-kishi.rules`). |
| JNI/native adapters | `linux-desktop/src/native/`; the core bridge (decoder, VA surface export, audio), SDL controllers and the trailer decoder. Core builds live in `build-linux/core`, adapters in `linux-desktop/build/native`. |
| PyroWave | Original `app/src/main/jni/pyrowave/`, existing native build in `build-linux/pyrowave`; preserve the CMake fix removing unavailable test sources. Compiled libraries do not establish Linux UI/stream integration. |
| Distribution | `linux-desktop/package/`; bundled Java app image → portable tar → Arch package. System graphics/audio/Qt libraries remain runtime dependencies. |

The normal path is shell → authenticated host/app selection → in-process stream
in the shell's window → shell return. The host library uses real Sunshine artwork. Fixtures
are limited to explicitly named previews/tests. Full SteamGridDB/IGDB, per-game
settings, stream menus/keyboard and PyroWave/SGSR parity remain incomplete; use
[BUGS.md](BUGS.md) for current limitations.

The Moonlight Qt worker that streamed Previews 24–32 was removed on 2026-12-04
(DELOS-linux#6) after the engine matched the official Moonlight Flatpak; its
history stays in git and [PORTING.md](PORTING.md). The [graphics architecture](linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md)
also documents earlier native rendering work; consult its preview context.

## Sharing the Android shell (since 2026-12-04)

One source for both platforms. The rules:

- **`app/` is DELOS for Android, byte for byte.** Changes to shared code are made in the Android repository and
  arrive here by merging Android `main`. The Linux workflow ([.github/workflows/linux.yml](.github/workflows/linux.yml))
  fails when `app/src/main/{java,res}` differs from Android `main`.
- **`shell-desktop/` (it comes from the Android repository) says what Linux shares.** `shared-sources.txt` lists the
  Android files Linux compiles unchanged; `src/main/kotlin` (and `src/main/java`) holds the desktop twins of the
  `*.android.kt` files, with the same names and API; `pending-twins.txt` holds back twins whose shared counterparts
  do not build yet; `src/standin/kotlin` keeps simplified Stage and Backdrop until the real ones (which need most of
  the shell) build. The Android gate runs `./gradlew -p shell-desktop test`, so an Android change that would break
  the Linux build fails in Android first. `shell-desktop/gen_buildconfig.py` writes the desktop `BuildConfig`.
- **The platform layer** (`app/src/main/java/com/limelight/shell/platform/`): Android types the shell passes around
  are aliases there (`Context`, `SharedPreferences`, `Intent`, `KeyEvent`, `MotionEvent`, `InputDevice`, `Handler`,
  `Log`, `Configuration`, `LocalContext`, `BackHandler`, ...); Linux has classes with the same names and the members
  the shell uses. `ShellText` is the text of the current language (an alias of `Resources` on Android, generated
  from the same strings here). `ShellKeys` holds Android's key codes, so SDL input maps to the same numbers.
  Android-only code moves to `*.android.kt` files next to the shared ones, behind small plain-Kotlin APIs.
- **Growth is leaf first**: platform, `shell/ui`, data and settings, screens, the shell root. A file joins the list
  when it and everything it uses compile for the desktop; Android-only files will be named `*.android.kt`. As shared
  screens arrive, the Linux look-alikes (`Main.kt`, `*Content.kt`) are deleted.
- **What stays Linux's own**: the back end (discovery, pairing transport, stores, the stream engine, native adapters,
  packaging), the window and input glue, and the Linux-only extras listed in the back-end review on #2.
- **Building on a Mac** (development only): `./linux-desktop/gradlew test -x buildNativeAdapters
  -x configureMoonlightCore -x buildMoonlightCore -x sdlVideoSmoke` with a JDK 17 installed compiles and runs the JVM tests; the native tests need Linux.

## Preview 29 boundary

Preview 29 adds `DesktopSettingsModel.kt`, `LinuxWindowMode.kt` and
`X11Fullscreen.kt`: one saved mode shared by F11/settings/session launch,
KWin/EWMH requests for the XWayland shell, and restoration after worker exit.
The compositor and regression evidence is recorded in [PORTING.md](PORTING.md).
Ownership requirements are in [DECISIONS.md](DECISIONS.md); release readiness is in
[PROJECT_STATE.md](PROJECT_STATE.md). No streaming-engine change is authorized by
a shell/window fix.

## Preview 30 UI boundary

[Android comparison and handover](docs/LINUX_UI_PARITY.md) owns the UI differences.
LibraryLayout.kt selects shared HomeStandard/HomeCompact geometry; the additional
CircleRowFit.kt allowlist reuses original host sizing/spacing/focus constants.
DeviceFlowContent.kt adapts host, library and settings; Main.kt retains decoded
artwork across app-list refreshes. UiComparisonTest captures these real adapters
with offline fixture data. No worker, protocol, decoder, audio or native changes.

## Preview 31 UI boundary

ParityComponents.kt adapts Android profile/side-layer/help shapes and bundled
resources; GlidingFocus.kt owns the settings ring. DeviceFlowContent.kt consumes
those adapters; Main.kt wires real profiles and top-modal Escape. Detailed
Android references/remaining gaps: [UI comparison](docs/LINUX_UI_PARITY.md).
No native, protocol, worker, fullscreen settings or window restoration changes.

## Preview 32 library boundary

LibraryArtwork.kt adapts Android provider contracts using existing OkHttp and
Gson (upstream Gson notice bundled). Main.kt owns debounced selected enrichment
and bounded nearby Sunshine image loading; DeviceFlowContent.kt renders provider
hero/wide/logo with Sunshine fallback. GlidingFocus.kt supports circles and covers.
Tests/fixtures and remaining parity: [UI comparison](docs/LINUX_UI_PARITY.md).
No streaming worker, native, fullscreen intent or restoration changes.
