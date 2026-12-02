# Linux architecture

This is the native Linux port of the DELOS Android 1.3.3 source baseline.
Selective Android integrations are recorded in [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).
Current delivery status belongs in [PROJECT_STATE.md](PROJECT_STATE.md).

## Local backend interface review

The [Phase 2 review](docs/backend/INTERFACE_REVIEW.md) and
[developer integration specification](docs/backend/COMPOSE_INTEGRATION.md) assess
the implemented Phase 1 boundary. They are proposals; no GUI or media source was
changed during preparation. Current worktree/status belongs in PROJECT_STATE.md.

## Local backend Phase 1

The isolated development branch adds a GUI-independent control plane and moves
default-worker preflight/lifetime ownership out of Compose. Its proposed interface,
current limitations and rollback are owned by [backend architecture](docs/backend/ARCHITECTURE.md).
This is local development, not a published preview or worker media change.

## Component map

| Component | Source and responsibility |
| --- | --- |
| Android application | `app/`; preserved Android implementation and UI reference. Its root Gradle build is separate. |
| Desktop build | [linux-desktop/build.gradle.kts](linux-desktop/build.gradle.kts); independent Kotlin/JVM + Compose Desktop build, JDK 17, no Android SDK. Explicit `Sync` allowlists copy reusable Android sources/tests into generated directories. Resources reuse Android fonts, artwork, strings and licenses. |
| Shell | `linux-desktop/src/main/kotlin/com/limelight/desktop/Main.kt` and desktop Compose adapters; DELOS navigation, library, preview screens, settings and focus. |
| Host/protocol | Desktop `discovery/` and `protocol/`; JmDNS discovery, Android-compatible pairing, OkHttp GameStream requests, pinned mutual TLS, authenticated app identity. |
| Persistence | Desktop `storage/`; XDG settings, profiles, known hosts and real host artwork/app caches. Pairing material is private local data, never documentation or fixtures. |
| Default stream session | Desktop `streaming/MoonlightQtWorker.kt` launches bundled `delos-stream-worker`; worker owns SDL window, FFmpeg decoding, VA-API/EGL presentation, pacing, audio and gameplay input. DELOS owns the shell and paired identity. |
| JNI/native adapters | `linux-desktop/src/native/`; SDL shell input and preserved native Moonlight/FFmpeg/audio/rendering experiments. Core builds live in `build-linux/core`, adapters in `linux-desktop/build/native`. Their tests do not prove default-worker gameplay. |
| PyroWave | Original `app/src/main/jni/pyrowave/`, existing native build in `build-linux/pyrowave`; preserve the CMake fix removing unavailable test sources. Compiled libraries do not establish Linux UI/stream integration. |
| Distribution | `linux-desktop/package/`; bundled Java app image → portable tar → Arch package. System graphics/audio/Qt libraries remain runtime dependencies. |

The normal path is shell → authenticated host/app selection → isolated worker
process → shell return. The host library uses real Sunshine artwork. Fixtures
are limited to explicitly named previews/tests. Full SteamGridDB/IGDB, per-game
settings, stream menus/keyboard and PyroWave/SGSR parity remain incomplete; use
[BUGS.md](BUGS.md) for current limitations.

The worker is DELOS-owned packaging of pinned Moonlight Qt source, not a separate
Moonlight GUI installation or a dependency on the sibling checkout. Exact source,
patch and licensing: [worker provenance](linux-desktop/native/MOONLIGHT_WORKER_SOURCE.md).
The [graphics architecture](linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md)
also documents earlier native rendering work; consult its preview context.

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
