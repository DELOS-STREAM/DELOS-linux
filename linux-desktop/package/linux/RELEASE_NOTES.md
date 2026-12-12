# Preview 39 — local Linux and SteamOS test candidate

Preserves Preview 34/35 rollback packages and the Preview 38 performance fixes.
This candidate remains blocked on physical acceptance of the Preview 35 versus
Moonlight discrepancy. Recovery is **No deliberate change / unsure**. No overlay,
remote desktop or settings action is assigned as its cause.

Confirmed fixes and parity work:
- FFmpeg packet-owned metadata keeps delayed/reordered decoded pictures paired
  with their own identity/timestamp through flush; a B-frame regression fails
  before correction and passes after. Route transitions reach diagnostic logs.
- Top-center alignment now reaches SDR drawing, mouse/touch mapping and HDR
  crop/screenshot/ambient placement. FIT/FILL/STRETCH native/JVM checks retain
  centered controls. HDR API version 9 records the new placement semantics.
- NetworkManager's read-only metered state selects Android's saved metered
  bitrate; unknown/unavailable state preserves the normal bitrate. Request and
  statistics use the launch/host-confirmed target.
- Clipboard privacy carries PR #15 / 5119de26a by waspsoton / ChatGPT and Codex's
  458c5a4a6 redaction follow-up. The KDE hint is advisory; it is not clipboard
  access control. Clear-default special keys already work; fresh-load coverage
  now verifies defaults and imports.

A separate local SteamOS Flatpak bundle uses Freedesktop 26.08 and the independent
Valve gamescope WSI layer. It does not use Moonlight Qt at runtime or expose the
host OS tree. First installation may download the runtime/graphics extensions.
Portable/Arch CachyOS packaging remains available. See STEAMOS_TESTING.md for
Desktop/Gaming Mode installation, 800p60/90, built-in controls, AMD VAAPI, OLED
HDR, suspend/resume, reconnect and statistics tests.

Not verified: Steam Deck LCD/OLED hardware, actual AMD decode/rendering, Game Mode
HDR/WSI compatibility, suspend/resume and live reconnect, matched overlay on/off
cost, physical latency and the cause of intermittent degradation/recovery.
Deck brightness/zoom/direct-touch menu controls, PS parking, Warp/Warp2, VRR,
diagnostics sharing and Android-only settings visibility remain parity gaps.
Shared app/ and shell-desktop/ match Android 3f6a6b03d. No AI model/runtime is
selected or trained. Native bundle dependency build recipes/source provenance
need public-distribution review. Performance thresholds are unchanged.

Full results, artifact/source checks and limits are recorded in PORTING.md and
HANDOVER.md. No installation, push, tag, publication or release approval is implied.

---

# Preview 38 — local performance investigation candidate

The Preview 35 discrepancy remains a 1.7.0 acceptance blocker. Recovery is
**No deliberate change / unsure**. No overlay, remote desktop or settings action
is assumed to explain it. Controlled physical reproduction remains pending.

Includes the decoder label/count/timing diagnostics and paced GPU-capacity fix
from the intermediate local candidates below. Adds the reviewed linear GL
import correction from local 8c1dc3a06 (Codex / waspsoton). It fixes a reproduced
1080p60 HEVC readback failure that forced CPU fallback. The required-GPU test
failed before correction and passes with all 240 measured frames on the GPU.
The conformance gate, CPU fallback and performance thresholds are retained.
This synthetic result does not establish the physical incident's cause.

Preview 34/35 and intermediate 36/37 packages are preserved. Use this candidate
for the later matched comparison. HDR physical testing is unavailable on the
current monitor. Delayed/reordered FFmpeg correlation remains unvalidated.
No publication, installation or release approval is implied. Evidence and limits:
PORTING.md and docs/LINUX_PERFORMANCE_DISCREPANCY.md.

---

# Preview 37 — local performance investigation build

The Preview 35 versus Moonlight discrepancy remains a 1.7.0 acceptance blocker.
Recovery is recorded as no deliberate change / unsure. This build corrects
telemetry and a reproduced GPU-capacity fallback defect; it does not establish
the cause of the physical slowdown or spontaneous recovery.

The overlay shows the selected decoder backend while route diagnostics retain
full details. New diagnostic samples distinguish decoder queue/preparation from
codec work, actual decoder output from presentation, raw frame counts and the
requested stream/overlay configuration. Decoder status notifications track path
changes and first hardware confirmation instead of every growing frame count.

Full paced GPU slots consume a presentation drop instead of copying the same
frame through CPU planes. Current pacing state is checked after mode changes;
unpaced slot selection and unsupported-path CPU fallback remain available.
The regression uses synthetic 1080p60 HEVC and tests both pacing transitions.

Preview 34/35 remain rollback packages. Preview 36 is an intermediate local
candidate; use Preview 37 for the controlled diagnostic reproduction. Performance
thresholds are unchanged. Physical overlay on/off and matched client comparisons
remain pending. The current monitor cannot provide HDR physical acceptance.
Delayed/reordered FFmpeg frame correlation remains unvalidated. Validation and
limits belong in PORTING.md and docs/LINUX_PERFORMANCE_DISCREPANCY.md.
No publication, installation or release approval is implied.

---

# Preview 36 — local performance investigation build

The Preview 35 versus Moonlight discrepancy remains a 1.7.0 acceptance blocker.
The maintainer reports no deliberate change / unsure when performance recovered.
This build does not claim that overlay use or a settings change caused recovery.

The decoder field now shows the selected backend, and diagnostics identify the
FFmpeg codec and first hardware output. Decoded counts actual decoder outputs
instead of frames delivered to presentation. Diagnostic samples separate core
queue/preparation time from codec work, retain combined decode timing, and log
raw counts plus requested stream/overlay settings. Decode timing is not simply
hardware execution time; estimated presentation is not measured panel latency.

A full GPU presentation queue now drops that presentation instead of copying the
same hardware frame through CPU planes. A real synthetic 1080p60 HEVC regression
reproduced 24 unnecessary CPU requests for 24 refused GPU slots before the fix.
Unsupported direct-render paths still use the existing CPU fallback. Decoder
status notifications no longer fire for every growing hardware-frame count.

Existing performance thresholds remain unchanged. Validation evidence and limits
belong in PORTING.md and docs/LINUX_PERFORMANCE_DISCREPANCY.md. Preview 34 and 35
packages are preserved. Matched live Preview 34/35/36 and Moonlight runs, overlay
on/off, actual live decoder/copy paths and spontaneous recovery remain unresolved.
The current monitor cannot provide physical HDR acceptance. Delayed/reordered
FFmpeg output correlation is not validated by the no-B-frame fixtures.
No publication, installation or release approval is implied by this local build.

---

# Preview 35 — local 1.7 preparation package

The shared Android interface is synchronized to fe59c4a18. Compact statistics use
one swipeable row, unsupported readings are hidden, and the launch tunnel shows
SDR or HDR from the request before negotiation and the active format afterwards.
PC total latency now includes the matching frame's completion-to-present estimate,
half the network round trip and host processing when available. Missing timing
remains a dash. Repeated redraws do not add complete-to-present samples.

Preview 34 resolution scale, full colour range and controller battery preferences
are retained. Its portable/Arch packages and Preview 33 rollback packages are
preserved. No new inference runtime or Linux AI model path is enabled.

Full regression validation after synchronization and timing changes: 657 tests,
656 passed, one HDR-window test skipped, zero failures/errors. A first run without
the existing desktop authorization used raster scenes and failed the two known
throughput tests; the authorized run passed unchanged thresholds. These synthetic
results are not physical streaming acceptance. Further native-callback checks and
local package verification are recorded in PORTING.md when complete.

This is an unpublished local preview, not 1.7.0 release acceptance. Remaining
functional parity gaps are recorded in docs/LINUX_STREAM_SETTINGS_PARITY.md.
Offline polling needs an Android-first correction; self-discovery is not yet
confirmed. PlayStation complete-to-present timing remains unavailable. Physical
HD 630 streaming, audio/input, fullscreen/error return, GUI comparison and model
coordination remain pending. JDK 22+ launcher-exit validation is unverified on this
JDK 17 machine. No installation or publication is authorized by this package.

---

# Preview 34 — local streaming settings test package

Full colour range now reaches MoonBridge instead of always requesting limited
range. The controller battery-report preference now gates native SDL reports.
Defaults remain limited colour range and battery reports on. Preview 33's saved
20–200 percent resolution scaling is preserved. The clipboard branch is separate
and is not included in this settings package.

Validation: 28 targeted tests passed. Full Linux suite: 650 tests, 649 passed,
one HDR window test skipped, no failures or errors. The two previously failing
throughput tests expose environment and startup/order sensitivity. Both tests
pass on unchanged baseline production code with authorized offscreen GL and
explicit warm-up. They now log warm-up separately from a full independent
360-frame measurement. No measured throughput thresholds were changed.
These offscreen synthetic tests are not physical streaming acceptance.

Controlled 1080p60 comparison against Moonlight Qt is documented in
LINUX_STREAM_ACCEPTANCE.md in the source tree. Actual host colour range and scale,
VA-API playback, controller battery events, audio/input response, fullscreen
normal/error return and CPU/GPU utilization remain physical acceptance work.
Top-center alignment and metered-network bitrate mapping remain incomplete.
Only JDK 17 is available here; the documented JDK 22+ launcher-exit requirement
remains unverified. No package installation, system update or publication.

---

# Preview 33 — local settings test package (10 December 2026)

This is an unpublished development package for resolution-scale validation.
The saved PC resolution scale now reaches the launch request over the full
Android range of 20–200 percent (default 100). Fresh-load and launch-query
regressions are covered. Clipboard PR #15 and its follow-up remain on a separate
branch and are not included in this settings package.

Validation: full Linux run 648 tests, 643 passed, 2 failed, 3 skipped. Remaining
failures are H.264 and PyroWave frame-drawing throughput assertions in the
headless pipeline. Python benchmark tools: 15 passed. Physical KDE fullscreen,
controller, audio and sustained HD 630 VA-API acceptance remain unverified.
No Moonlight Qt performance comparison was performed in this session.

Full-range negotiation, top-center alignment and controller battery preference
propagation remain unresolved. Existing notes below describe prior work and
must not be read as acceptance of these settings. The packaging host only has
JDK 17; the documented JDK 22+ launcher-exit requirement is not validated here.
Do not treat this archive as a production release.

---

# DELOS for Linux Preview

## Next preview (unreleased)

- **Surround sound**: 5.1 and 7.1 from the Audio setting reach the right speakers. On headphones or stereo speakers DELOS mixes
  surround down to stereo, as Android does.
- **One way to stream**: DELOS always streams in its own window with its own stream menu and overlay. The separate
  Moonlight window that earlier previews could use is gone, so the download is smaller and no Qt libraries are needed.
- **Stream menu on the Steam Deck**: the back buttons are the controller shortcuts: R4 opens the stream menu and closes it
  again, L4 is Guide, R5 turns mouse emulation on or off and L5 is Task View. A swipe up from near the bottom of the touch
  screen opens the menu too.
- **Controller shortcuts like on Android**: double Start opens the stream menu, holding Start turns mouse emulation on or off,
  and Start+Select is Guide on a pad without a Guide button.
- **Gyro aiming**: PlayStation controllers send their motion sensors to the PC, with the same Gyro smoothing as on Android.
  Other controllers, the Steam Deck too, stay Xbox controllers on the PC with Xbox buttons, sound and rumble; turn on
  "Gyroscope on other gamepads" to use their gyro, and the PC then sees a PlayStation controller.
- **PlayStation touchpad**: the touchpad click and touches reach the game, or move the mouse with "Touchpad as mouse".
- **Steam Deck trackpads**: the right trackpad moves the PC's mouse and its click is a left click; the left trackpad scrolls,
  as in Steam's desktop mode. The Deck stays an Xbox controller on the PC. On a PlayStation both trackpads are the touchpad.
- **Controller settings work in the stream**: dead zone, swapped face buttons, rumble feel and strength, controller battery,
  Right Alt as Command and the mouse's back and forward buttons now do what they say.
- **DualSense light and triggers**: games can set the light bar colour and the adaptive triggers.
- **One version**: About shows DELOS's version with the Linux preview number, for example "1.6.3 (Linux preview 32)", and
  the package carries the same version.
- **Updates**: DELOS checks for new Linux previews and offers to open the release page.
- **Pairing links**: art:// links from your PC (pairing with a code, starting a game) open in DELOS. If DELOS is already
  running, the link goes to its window.
- **Leaving with a controller**: B on the start screen closes DELOS, as on Android. The mouse's back button works as Back.
- **Steam and Game Mode**: Links open in Steam's browser, and sharing the diagnostic log saves it to Downloads. Big Picture
  on a TV uses the TV look. The installer can add DELOS to Steam.
- **Settings**: New "Open in full screen" row under Display (not shown when Steam keeps DELOS full screen). The Haptics row
  is hidden, because DELOS for Linux has no haptics of its own yet.
- **PlayStation Remote Play**: swipe to the PlayStation side and play your PS5 or PS4 in DELOS's own window, with the same
  loader, stream menu and statistics as a PC. Sign in to PlayStation Network in your browser, then copy the address of the page
  you end on: DELOS picks it up from the clipboard. A DualSense keeps its light bar, adaptive triggers, touchpad and motion; on
  USB its haptics play on its voice coils, otherwise they become rumble. On the Steam Deck, Select taps the touchpad and held is
  Create, L4 is the PS button and R4 opens the stream menu. Gyro aiming, the microphone and rest mode from the menu work as on
  Android.
- **Fixes**: A controller's or mouse's battery no longer shows as the computer's battery. The file picker opens over the
  DELOS window. Game Mode gets a fix for keyboard and controller focus.
- **Stream menu from the keyboard**: Ctrl+Alt+Shift+M opens the stream menu, so you can reach Disconnect and Quit without a
  controller. Settings and the tutorial mention it.
- **On-screen keyboard**: The stream menu's Keyboard tile shows the DELOS keyboard over the game; use it with a controller, a
  finger or the mouse. Under Steam, More → Open Steam keyboard opens Steam's keyboard instead. Text fields you open with a
  controller or a finger show the DELOS keyboard too.
- **Typing on other layouts**: Czech, German and other keyboards type on the PC what their keys say, when the PC uses the same
  layout; characters without a key are sent as text. A held key no longer sends extra repeats to the PC.
- **System keys**: While the mouse is captured or DELOS is full screen, keys like Super and Alt+Tab go to the PC.
- **Closing during a stream**: Closing DELOS while you play ends the stream cleanly, so no key or button stays pressed on the PC.
- **HDR streaming**: on an HDR screen (a KDE or GNOME desktop on Wayland, or the Steam Deck in Game Mode) the HDR switch
  now appears in the settings, and PC and PlayStation games stream in HDR. HDR looks and feels like any other stream: the
  launch and its tunnel, the arrival, the stream menu (also with R4 on the Steam Deck) with its blur, toasts, statistics and
  screenshots are the same, the menu is as bright as the rest of the screen, and the Frame pacing setting works as usual.
  The game appears once, already in HDR, without a stutter at the start or when the menu first opens, and the stream ends
  without a flash. The stream opens on the screen DELOS is on.
- **Volume dial**: The volume keys show DELOS's own volume dial and change the computer's volume, as on Android. On a KDE
  desktop (also the Steam Deck's Desktop Mode) this works while a stream holds the keyboard (full screen or mouse captured);
  otherwise KDE keeps the keys. In Game Mode Steam always handles the volume buttons and shows its own display.
- **PyroWave**: where the computer's graphics card supports Vulkan 1.3 (the Steam Deck does), "PyroWave" appears under
  Settings → Video codec, with its 4:2:0 or 4:4:4 choice, as on Android. The PC needs a PyroWave host (Vibepollo); without one
  the stream uses the usual codecs. PyroWave streams in SDR for now: with HDR on, the stream stays SDR and says so. Fast
  V-Sync and Phase lock are not offered with PyroWave, and its upscaler is not in DELOS for Linux yet.
- **Ambient mode**: the black bars around a game that does not fill the screen can show a soft background made from the game
  itself: a blurred copy of the picture, or a glow from its bright edges, as on Android. Turn it on in Settings → Appearance or
  in the stream menu under More → Visuals. It works in HDR streams too.


## Preview 32 — game artwork and optional metadata (2026-12-02)

- Optional SteamGridDB static cover/wide/hero/logo and DELOS IGDB metadata adapters,
  exact-title matching, persistent caches and graceful Sunshine fallbacks.
- Featured wide card, game logo and hero background presentation; selected art
  crossfades while retaining the existing shelf and original fonts/colors.
- Nearby Sunshine images load progressively in two-item batches; selected-game
  enrichment is debounced and decoded textures/memory are bounded.
- Shared gliding focus rings extend to host circles and game cards. Settings
  search now covers supported rows across tabs.
- Twelve updated screenshots at 1080p/4K/1280×800 include clearly labelled original
  offline artwork/metadata fixtures. They are not provider or Android-device proof.
- Streaming worker and all Preview 29/30/31 window, return and launcher fixes retained.

Optional runtime configuration: DELOS_STEAMGRIDDB_API_KEY and DELOS_METADATA_URL.
Neither was configured during development; no keys or endpoints are bundled.
Live external provider acceptance remains pending. Never put keys in release files.

Remaining differences: manual/animated artwork selection, full IGDB game details,
ranked/alias settings search, full impact chips, eager row composition, provider
cache management UI, full Android focus carry/shadows and launch/exit choreography. Physical
acceptance of earlier previews and P32 remains pending (Xbox, real disconnect/focus,
audio, sustained HD 630 VA-API/EGL, TV/Steam Deck). Actual Android-device comparison
and startup/scroll performance measurements remain pending. See docs/LINUX_UI_PARITY.md.

## Preview 31 — welcome, profiles and settings context (2026-12-02)

- Android greeting, original avatar profile chip, real profile switching, and
  Pair a new PC circle on the host shelf.
- Pairing entry, profiles, session conflicts and exit use shell side overlays;
  controller B/Escape dismiss the top layer and restore focus.
- Settings adds a contextual right panel/compact help dock, current-tab search,
  a shared gliding row ring and qualitative bitrate network bars.
- Reuses Android device/help XML, avatar artwork, fonts/icons, colors and motion.
- Preview 29/30 fullscreen, disconnect, shelf and progressive Sunshine art fixes
  preserved; streaming worker unchanged.

Remaining differences: SteamGridDB/IGDB (key/service configuration and Linux
adapters still needed), dedicated game hero/logos, global ranked settings search,
full impact/help catalogue, gliding cover/circle rings and launch/exit transitions.
This is an incremental parity preview, not complete Android parity. Full comparison
and developer map: docs/LINUX_UI_PARITY.md in corresponding sources.

Offline screenshots at 1080p, 4K and 1280×800 are Linux adapter fixtures, not real
Sunshine discovery or Android-device comparisons. Physical acceptance of Previews
29 and 30 remains pending; Preview 31 likewise needs KDE disconnect/fullscreen,
Xbox navigation, audible audio, sustained HD 630 VA-API/EGL and Steam Deck tests.

## Preview 30 — Android shelf and focus geometry (2026-12-02)

- TV/desktop libraries use Android's standard cover sizes and shelf position;
  handheld screens retain the shared compact layout solver.
- Focused covers have room for their ring; rounded corners scale with the stage.
- Host circles reuse Android size, spacing and focus animation. Settings rows
  use full-row glass focus targets and the prescribed 18-pixel gap.
- Loaded Sunshine covers remain visible across library refreshes; all returned
  apps remain eligible for bounded progressive background loading.
- Offline Linux comparison captures cover hosts, library, settings and exit at
  1920×1080, 1280×800 and 3840×2160. They are fixtures, not Android-device captures.
- Preview 29 fullscreen/disconnect/launcher fixes and pinned worker preserved.

This is a parity increment, not complete Android parity. Profile/start composition,
SteamGridDB/IGDB, full settings help/search/gliding plates, context menus and some
background/glass/motion details remain different. See docs/LINUX_UI_PARITY.md in
corresponding sources for the complete comparison and handover.

Physical Preview 29 acceptance remains pending. Preview 30 likewise needs real
KDE/4K TV fullscreen and disconnect/focus tests, Xbox navigation, audible audio,
sustained Intel HD 630 VA-API/EGL gameplay and Steam Deck testing. Automated
rendering is not hardware or startup/performance acceptance.

## Preview 29 — fullscreen preferences and installed launchers (2026-12-02)

- F11 and Settings share one saved Display mode. Changing another setting no
  longer overwrites the F11 choice; the preference survives a fresh launch.
- The KDE/XWayland shell requests compositor-managed fullscreen and restores
  the chosen mode after worker exit, including fast failure during minimization.
- Installed and user-local launcher symlinks resolve the bundled Java runtime.
- Packages include JNA notices and corresponding DELOS recursive sources are
  supplied as a separate release asset. The pinned Preview 26 worker is unchanged.
- Automated settings/launcher tests and virtual KWin assertions cover persistence,
  fullscreen geometry/decorations, normal handoff and immediate failure return.
  Exact final suite/package results are recorded in PORTING.md.

Pending physical acceptance: KDE menu and /usr/bin launch on the 4K TV; F11 and
Settings across restart/reboot; real gameplay disconnect/error return, focus and
Alt-Tab; Xbox navigation during discovery; audio, pairing/Tailscale, GoldenEye/Cemu
identity and sustained 1080p60 VA-API/EGL playback. Virtual compositor checks do
not establish physical gameplay acceptance. Steam Deck, other GPUs/compositors
and multi-monitor behavior remain untested. Existing feature gaps remain in BUGS.md.

## Preview 28 — Android interface parity pass (2026-12-01)

Preview 28 follows the Android v1.6.1 interface and settings vocabulary while
keeping the verified Preview 27 streaming worker and media path unchanged.

- The live Game Library now uses Android's shared `HomeCompact` responsive layout
  geometry for the featured wide card, portrait cards, title/info spacing and
  controller hint row. Card sizes adapt to 1280×800, 1080p and 4K stages rather
  than staying at a fixed 450-pixel height.
- Selected Sunshine artwork remains visible as the background hero, and the
  selected title, live Running status and host label use original DELOS
  typography, colors and focus treatments.
- Settings tabs use the official Android `SettingsTab` icon set and order.
- Host circles scale for shorter displays. The library footer includes Xbox A
  launch and B back prompts alongside keyboard guidance.
- Added responsive geometry and Compose rendering regression tests.
- No decoder, renderer, audio, network, Moonlight worker or streaming setting
  behavior changed. The pinned worker hash remains
  `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.

The Linux interface remains an adaptation: Android-only SteamGridDB/IGDB
metadata, dynamic game logos and wide artwork are unavailable in the current
Linux library data path; host-provided portrait art is used. Physical GUI and
controller verification on CachyOS and Steam Deck remains pending. Preview 28
is a development pre-release, not a claim of complete parity or Steam Deck
support.

## Preview 27 — controller focus and launch identity (2026-12-01)

Local test build; **not approved for publication until maintainer physical tests**.
Android 1.6.0 release `f3c5b162f2c414416dd8ee13113f5dc0118c30ce` and upstream
`8742cee0efbebc49a1a9a29ceb146f28d89fb941` reviewed. See bundled UPSTREAM_SYNC.md.

- PC/game focus uses stable identities and logical rows, preserves focus during
  discovery/library refresh and restores it on return. Paired PCs are preferred.
  A opens the focused item; dialogs own controller navigation and B dismissal.
  Same-poll duplicate directions are coalesced. Add PC has controller text entry.
- Launch revalidates the selected app against fresh authenticated host data and
  rejects stale identities or duplicate worker titles. Diagnostic metadata ties
  title/ID/UUID, artwork ID and worker profile together without logging secrets.
  The GoldenEye/Cemu report remains open pending Windows evidence; see
  CONTROLLER_AND_LAUNCH_DIAGNOSTICS.md for exactly what to collect.
- Android's dedicated background artwork decode policy is adapted to Linux with
  at most two threads. Animated backgrounds, glass, branding, settings and the
  fast startup path are preserved. Android TV visual restrictions are deferred.
- Permanent upstream review and serial-build rules are in AGENTS.md and
  RELEASE_CHECKLIST.md. The verified P26/P25 worker is unchanged (SHA256
  `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`).
- Preview 26 physical evidence: first Compose frame 2,114 ms; visible window
  2,885 ms; retained pairing, Docker filtering, Tailscale, smooth GoldenEye and
  clean worker/application shutdown. Reboot-cold startup remains untested.
  P25 baseline: 59.11 render FPS, 0.57 ms decode, 2.45 ms render, 1 ms network,
  0% frame loss, 0.05% jitter loss. These are not Preview 27 measurements.

Physical controller navigation, Windows launch identity, reboot-cold startup,
fullscreen/F11 and sustained VAAPI/EGL/audio/gameplay need P27 retesting. Existing
SteamGridDB/IGDB enrichment, full per-game settings, stream overlays, streaming
on-screen keyboard, PyroWave/SGSR UI integration and other hardware remain
incomplete or unverified. Preserve the Preview 25/26 rollback packages.

## Preview 26 — startup, fullscreen and discovery reliability (2026-12-01)

- Normal startup now opens PC selection directly when a saved paired host
  certificate is available. First-run onboarding remains for new users, and
  backing out from the host screen does not unexpectedly reopen onboarding.
- The desktop window uses the official DELOS icon, starts in borderless
  fullscreen by default, and keeps the persisted Fullscreen/Windowed preference
  and F11 toggle.
- Startup diagnostics now distinguish initial Compose commit, first draw start,
  completed frame callback and AWT window mapping. The packaged window smoke
  waits for mapping instead of assuming that a draw callback means visible.
- mDNS skips Docker/container bridge interfaces while retaining Tailscale,
  WireGuard and other VPN interfaces. Duplicate validations are coalesced per
  service and successful validation is rate-limited for one minute.
- The verified Preview 25 Moonlight worker is reused byte-for-byte; its expected
  SHA-256 is `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
- Physical streaming, fullscreen behavior, startup latency and controller
  navigation require maintainer retest before Preview 26 release. Preview 25
  gameplay was physically verified at 1080p60 on Intel HD 630: 59.15 incoming
  and decode FPS, 59.11 render FPS, 0.57 ms decode, 2.45 ms render, 0.17 ms
  queue delay, 1 ms network latency, 0% network loss and 0.05% jitter loss.
  Preview 25 remains the rollback baseline.
- The automated suite currently reports 132 tests passing with no failures,
  errors or skips. The packaged-runtime smoke confirms `java`, `jexec` and
  `jspawnhelper` are executable and that `ProcessBuilder` starts a child.
- A cold graphical smoke took 17.3 seconds to map its window. A subsequent run
  mapped in 2.58 seconds; the first draw callback was 2.36 seconds. The selected
  Skia RuntimeEffect compiled in 9 ms, so it does not explain the cold-start
  outlier. The first-run delay remains unexplained and Preview 26 does not claim
  a reliable cold-start target below five seconds. JFR could not be used because
  the trimmed bundled runtime omits `jdk.jfr`.

Install Preview 26 manually with:

```sh
sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-26-x86_64.pkg.tar.zst
```

Rollback to the preserved Preview 25 package with:

```sh
sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-25-x86_64.pkg.tar.zst
```

Build with `./linux-desktop/gradlew test jar createDistributable
packagedRuntimeSmoke writeLinuxTarChecksum --console=plain --no-daemon
--max-workers=1 --offline -x buildMoonlightQtWorker -x buildNativeAdapters`,
then run `linux-desktop/package/arch/package-arch.sh`.

## Preview 25 — runtime packaging and startup readiness

- Preview 24 physical playback on the CachyOS Intel HD 630 / KDE Wayland test
  system measured incoming and decoded video at 59.06 FPS, rendering at 57.81
  FPS, 0.00% network frame loss, 0.10% jitter frame loss, 1 ms average network
  latency, 0.22 ms average frame queue delay and 2.68 ms average render time.
  VA-API hardware decoding and EGL/GLES presentation were confirmed. These
  results apply to that tested setup, not all hardware.
- The bundled Java runtime's `bin/java`, `lib/jspawnhelper` and `lib/jexec`
  retain executable permissions through the tarball and Arch package. A
  packaged-runtime smoke test starts a child process through `ProcessBuilder`
  after extracting the distribution.
- The app launcher invokes bundled Java directly instead of the JDK jpackage
  native launcher. The available SIGABRT stack identified
  `__cxa_pure_virtual` in `Logger::log` from `libapplauncher.so` during native
  launcher teardown. The packaged ProcessBuilder smoke checks that the launcher
  teardown diagnostic does not occur on this path.
- Normal startup skips legacy native graphics probes when the bundled
  Moonlight worker is selected. Explicit `--graphics-diagnostics` and
  `--graphics-benchmark` remain available; `DELOS_STREAM_ENGINE=native` keeps
  the experimental native engine diagnostics.
- The diagnostic launcher resolves both app-image and installed `bin/`
  layouts. Frame pacing is persisted and passed consistently using Moonlight's
  `--frame-pacing` / `--no-frame-pacing` argument and profile setting. It
  defaults Off, matching Moonlight Qt.
- Startup logs include JVM entry, Compose launch and first-frame callback
  timing, with an explicit five-second target result. A Compose callback does
  not prove compositor presentation.

Preview 25 remains the rollback baseline. Preview 25 verification completed: 129 tests passed with zero
failures/errors/skips; SDL dummy video drew 24/24 frames; package extraction,
executable modes, ProcessBuilder launch, and both diagnostic script locations
passed. The Moonlight worker and native bridges embedded in the package match
the build outputs. Install manually with:

```sh
sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-25-x86_64.pkg.tar.zst
```

SHA-256 sidecars are provided beside the tarball, Arch package and Moonlight Qt
corresponding-source archive.

## Preview 24 — bundled DELOS-owned streaming worker and Android library polish

- The default DELOS game-launch path now starts a bundled, internally managed
  Moonlight Qt 6.2.0 worker. DELOS retains host/library UI; worker mode hides
  Moonlight's QML window and dialogs while Moonlight's SDL/FFmpeg/VA-API/EGL,
  audio, pacing and controller stack own the gameplay session.
- The worker is built from the pinned upstream submodule and a maintained DELOS
  patch with at most two native jobs, then embedded in the DELOS JAR and
  extracted into the user's private XDG cache. An external Moonlight install
  and temporary build path are not runtime requirements.
- The existing paired DELOS identity and pinned host certificate are passed in
  a private temporary profile. Normal Disconnect no longer requests remote
  application termination. Worker errors return to DELOS; host switching
  remains guarded by the DELOS confirmation flow.
- The home library now gives selected artwork more presence, reduces the gap
  above the game shelf and removes raw GameStream IDs and redundant technical
  badges from normal game presentation.
- Source/build integration is automated, but the Preview 24 bundle, worker
  launch/error path and user-owned select-to-game-to-library lifecycle require
  complete regression, package and physical CachyOS verification. BUG-010,
  BUG-014 and seamless-worker acceptance remain open until physically verified.
- Clean verification: 128 automated tests passed (0 failures/errors/skips), SDL
  dummy smoke rendered 24/24 frames, bundled JNI smoke passed, Moonlight Qt
  worker compiled and JAR/distributable/Arch package builds completed. The
  package embeds the rebuilt worker and native bridges; their hashes match the
  build outputs. Tar, source archive and Arch package SHA-256 sidecars verify.
- Install manually with `sudo pacman -U
  linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-24-x86_64.pkg.tar.zst`.
  Launch through the DELOS menu or `/opt/delos-linux-preview/bin/delos-linux-preview`;
  diagnostic launch is `/opt/delos-linux-preview/bin/delos-linux-diagnostics`.

## Preview 23 — EGL context ownership and automatic presentation routing

- Fixed an automatic-selection split where startup diagnostics could select
  VA-API/EGL DMA-BUF while the live session independently mapped that selection
  to Compose. One shared selection mapping now flows through Kotlin renderer
  setup and JNI; explicit `DELOS_VIDEO_PRESENTATION` overrides remain usable.
- EGL capability probes explicitly detach their temporary context before
  destruction. Stream setup avoids a redundant `SDL_GL_MakeCurrent`, captures
  SDL's EGL failure text at the failing operation, then detaches the context
  before handing it to a dedicated native render thread.
- The native presentation worker owns EGL/GLES rendering, DMA-BUF import and
  swaps for its lifetime. JNI frame callbacks now enqueue reference-counted
  frames into the bounded latest-frame queue instead of scheduling per-frame
  rendering on the AWT/Compose event thread. The SDL window remains created and
  destroyed on its owner thread.
- Regression coverage ensures diagnostics and live selection resolve to the
  same EGL route with or without an SDL benchmark cached, and that explicit
  Compose overrides are respected.
- `./linux-desktop/gradlew test jar --console=plain --no-daemon --max-workers=2
  --offline`: PASS, 125 tests, 0 failures/errors/skips; native bridge compiled.
- This does not establish successful EGL initialization, DMA-BUF import, or
  sustained gameplay on Wayland. BUG-010 and direct presentation performance
  remain open for physical validation. Preview 22 remains the rollback package.

## Preview 22 — experimental direct video presentation

- Added an experimental NV12 VA-API surface export and direct EGL/GLES renderer
  using DRM PRIME/DMA-BUF and EGLImage. It retains FFmpeg frame references and
  exported resources through GPU fences, bounds queued frames, preserves aspect
  ratio and uses fullscreen VSync presentation.
- Automatic graphics selection can choose the initialized VA-API/EGL DMA-BUF
  pair. Failed initialization or frame import leaves Compose/BGRA fallback
  available. The direct path has not yet been physically verified on Wayland.
- Library artwork now loads progressively for all actual host applications,
  independent of current focus, using bounded requests and the existing XDG
  cache/session pause behavior.
- Added regressions for direct VA-API/EGL selection, EGL rejection fallback and
  optional JNI renderer callbacks. BUG-010 remains open pending sustained visible
  gameplay verification.
- Clean build verification: 124 automated tests passed with no failures,
  errors or skips. The headless SDL smoke/benchmark used the dummy video driver;
  this does not verify Wayland panel presentation.

## Preview 21 — graphics selection and controller navigation

- Fixed the graphics inventory parser so FFmpeg hardware configurations with
  `0x`-prefixed method masks remain eligible. Automatic selection now models
  API/configuration support, device creation, transfer/conversion paths and
  measured SDL renderer performance separately. Copy estimates no longer make
  software/software the default winner.
- The live session passes the selected FFmpeg hardware API and renderer choice
  to the decoder and native SDL startup. Decoder initialization/frame output
  and SDL startup remain runtime gates; failures retain the software decoder
  and Compose presentation fallback. `DELOS_VIDEO_PRESENTATION` and
  `DELOS_SDL_RENDERER` diagnostic overrides remain available.
- Analogue left-stick navigation on host selection now samples controller axis
  state continuously and repeats navigation after a short hold. D-pad input,
  local controller navigation and remote gameplay forwarding keep their
  existing mappings.
- `--graphics-diagnostics --size WIDTHxHEIGHT --fps N` runs a moving-frame SDL
  benchmark and reports throughput, pacing, upload/presentation timing and CPU.
  The benchmark is not a substitute for visible Wayland/X11 or live-game
  verification. BUG-010 and Vulkan/OpenGL presentation performance remain open.

Build: `./linux-desktop/gradlew clean test jar createDistributable writeLinuxTarChecksum --console=plain --no-daemon --max-workers=2`

Package: `linux-desktop/package/arch/package-arch.sh`

This is an early native Linux development build of DELOS Android 1.3.3, built
for x86-64 with Compose Desktop, the original Moonlight common C engine, FFmpeg,
Opus, SDL2 and Skia. It is not a finished game-streaming release.

## Included

- Preview 18 records the physical Preview 17 report: local and remote Xbox
  Elite Series 2 input, Sunshine authentication, and a GoldenEye 007 launch were
  confirmed. The remote game continued on the Windows display while DELOS video
  froze. The log shows 6,718 frames delivered and 5,964 Compose draw callbacks
  before a native clean termination (error 0); the streaming screen stayed up.
  Those counters do not prove physical presentation. The native termination
  callback now claims cleanup once, dispatches to the UI thread, returns to the
  library and reuses asynchronous resource cleanup. This fixes the observed
  stuck screen after termination, but does not claim sustained playback.
- An opt-in `-Ddelos.video.immutableFrames=true` mode copies each decoded frame
  into a distinct immutable Skia bitmap, isolating mutable-buffer and texture
  caching behavior. A diagnostic overlay can show frame number, dimensions,
  decoder backend, renderer request, Compose draw rate and dropped frames.
  Compose explicitly labels draw callbacks as distinct from compositor output.
  Renderer A/B and immutable-frame mode still require physical testing.
- VA-API device probing no longer prefers Intel by PCI vendor or assumes a
  fixed render node. It enumerates runtime DRM render nodes and attempts FFmpeg
  VA-API initialization; software fallback remains. `--graphics-diagnostics`
  reports distribution, kernel, session, graphics devices and Skiko's requested
  API. NVIDIA NVDEC, AV1, Vulkan Video and cross-GPU zero-copy are not included.
  See `GRAPHICS_COMPATIBILITY.md` for the matrix and A/B instructions.
- Preview 17 remote controller forwarding is now physically verified on the
  Xbox Elite Series 2: buttons, sticks and triggers controlled GoldenEye 007.
  Other controller families remain untested.
- Startup `pure virtual method called` output remains tracked. The existing
  investigation attributes it to JDK 17 jpackage `LinuxLauncherLib.cpp:dcon()`;
  Preview 17 exited with status 0. Preview 18 does not suppress the message.
- The Preview 17 termination code 0 is Moonlight's normalized graceful
  termination, not a decoder error. The old bridge omitted Moonlight's log
  callback and therefore missed the raw Sunshine reason. Preview 18 forwards
  only the `Server notified termination reason` line; other upstream debug
  lines remain filtered to avoid logging session URLs. Capture another physical
  session to identify the host's exact close reason.

- Preview 17 fixes remote controller setup and local action interception. Stream
  launch requests now advertise the primary virtual controller (`gcmap=1`), and
  SDL announces player 0 with its detected Xbox/PlayStation/Nintendo type through
  `LiSendControllerArrivalEvent()` before forwarding changed button, axis and
  trigger state through `LiSendMultiControllerEvent()` with active mask `0x0001`.
  During gameplay, ordinary pad actions no longer navigate or activate DELOS UI;
  the explicit Back+Start chord still opens the controller-accessible exit
  confirmation. Timestamped, session-correlated counters report SDL-captured
  state changes, native packets queued/accepted/failed, registration attempts,
  state mapping and native API return codes. API return 0 confirms Moonlight
  queued the event, not that Sunshine acknowledged it; Preview 17 physical
  testing subsequently confirmed successful remote Windows gameplay.
- Preview 16 investigates the Preview 15 fatal JVM report and core dump. PID
  1903392 crashed on `AWT-EventQueue-0` in Skia's
  `SkImages::RasterFromBitmap()` while Compose painted a game-stream
  `ImageBitmap`; its backing Skia bitmap could be released by native stream
  cleanup on another thread. Renderer buffers are now retained across Compose
  surface disposal and any in-flight draw, then released on the AWT event queue
  after two queue turns. Resolution-replaced buffers follow the same lifetime.
  Disconnect switches the UI to the host library before asynchronous native
  teardown and holds background artwork until teardown finishes. This is a
  source-level mitigation and still requires physical playback/return-to-menu
  verification; BUG-010 remains open.
- Preview 16's local video smoke test samples B/G/R pixels (not alpha), requires
  changing frame content, and reports a content hash and RGB sample counts.
  Periodic native diagnostics now report the same content evidence in addition
  to packet, decode, mapping, delivery, drop and error counters. Compose draw
  callback counts are explicitly not described as compositor or physical
  presentation confirmation.
- Preview 15 preserves the Preview 14 decoder ownership fix and session-correlated
  native/Compose presentation diagnostics. BUG-014 now treats any authenticated
  `*_SERVER_BUSY` host state as an active session, even when `currentgame` and
  `currentgameuuid` are absent. An exact selected app match resumes; a different
  or unidentified active session requires a user decision. Confirmed switching
  sends `/cancel`, refreshes authenticated serverinfo and launches only after
  the host reports idle. Regression tests cover idle launch, matching resume,
  different/unidentified busy sessions, cancellation and quit verification.
  BUG-010 (sustained visible playback) and BUG-014 (correct physical game
  selection) remain open pending testing on CachyOS.
- Preview 14 investigates the native video failure using the provided CachyOS
  cores. PID 379588 faulted on Moonlight's `VideoDec` thread inside
  `av_hwframe_transfer_data()` while another thread was executing
  `LiStopConnection()`. Moonlight calls the renderer stop callback before it
  joins `VideoDec`; the prior Linux callback flushed the same FFmpeg context at
  that point. Stop now blocks new submissions without flushing, and decoder
  setup/submit/cleanup are serialized until Moonlight joins the video thread.
  VA-API frames now try the read-map path used by Moonlight Qt before the
  software-frame transfer fallback. These changes require Intel hardware and
  sustained physical playback verification.
- Preview 14 emits session-correlated counters every five seconds and at video
  stop for received packet fragments, submitted decode units, decoded frames,
  VA-API maps/transfers, JNI-delivered frames, dropped units/frames and errors.
  The Compose surface separately reports delivered versus actually drawn frame
  counts and logs its first Compose draw. This distinguishes decoder output
  from screen rendering.
- Core PID 607994 is separate from the video failure: GDB identified the main
  launcher thread aborting in JDK 17 jpackage's `LinuxLauncherLib.cpp:dcon()`
  unload hook, where its logger dispatches to a destroyed virtual sink. It is a
  launcher shutdown fault; it does not account for the VideoDec transfer fault.
- Preview 14 fixes active-app matching when `currentgameuuid` or an app UUID is
  absent. A busy host resumes only an exact nonzero app ID match or an exact
  nonempty UUID match; a different active app opens the Resume Existing / Quit
  Game and Launch confirmation. Quit-and-launch rereads authenticated server
  info after `/cancel` and launches only after the host reports idle. Disconnect
  stays client-side; Quit Game is the explicit remote termination action.
- The Arch package includes `delos-linux-diagnostics.sh`. It tees full Kotlin
  and native decoder stdout/stderr to an XDG state log, directs HotSpot fatal
  errors to a per-run `hs_err_pid` file, and records the application exit
  status. Session IDs, decoder backend, first-frame events and shutdown reasons
  remain in the captured logs. BUG-010 remains open pending physical streaming
  verification.
- Preview 12 fixes BUG-014 launch selection. Linux logs the authenticated host
  state/current game and selected app before choosing `/launch` or `/resume`;
  stale game IDs on a free host no longer cause resume. If a different app is
  active, DELOS offers Resume Existing or a confirmed Quit Game and Launch
  action. Disconnect only stops the client stream. Quit Game has separate
  confirmation and verifies the host is no longer busy. The library marks the
  active app. Local mutual-TLS regressions cover idle launch, matching resume,
  cancelled switches and failed quit verification. This flow still needs
  physical verification against Lees-Pc.
- Preview 11 addresses BUG-013 after auditing Linux networking against the
  original Android `NvHTTP`. Both now use OkHttp 5.5.1, the same paired client
  certificate, exact host-certificate pin, no-proxy setting, short-lived
  connection-pool policy, per-request timeouts, and fully closed response
  bodies. The launch UI no longer performs a redundant authenticated
  `/serverinfo` immediately before `prepareSession()` performs the required
  single host-state check. A diagnostic mode tests repeated authenticated
  requests without logging credentials. On Lees-Pc, 20/20 sequential pinned
  HTTPS serverinfo requests succeeded (first 360 ms, subsequent 61–93 ms),
  followed by the real 16-app authenticated library and Cemu artwork (1,673,259
  bytes). Each request used a new HTTP/1.1 connection, consistent with the
  Android client's zero-idle-connection policy. This verifies GameStream HTTP
  transport only; a sustained game session still requires physical gameplay.
- Preview 10 fixes BUG-011/BUG-012 launch traffic contention and timeout
  handling. Discovery probes are quiesced before session setup; background box
  art is capped at two global downloads and paused/preempted for the selected
  host while launching and streaming. Linux launch/resume timing now matches
  Android DELOS: 5-second connect timeout with no read timeout. If a launch
  request times out, DELOS checks authenticated pinned host state and resumes
  only if the host confirms the selected app is already running; it never
  blindly repeats `/launch`. Artwork resumes after returning to the library.
  Existing pairing identity and certificate pinning remain in use. Live timing
  and sustained playback still need verification against Lees-Pc.
- Preview 9 fixes BUG-010 lifecycle hazards and adds shutdown diagnostics. The
  controller action collector survives ordinary screen state updates, duplicate
  app activation is rejected while launch/stream startup is active, and
  cancellation cleanup is idempotent. Shutdown reports include timestamp,
  session ID, reason and caller stack; decoder and first-frame diagnostics share
  the session ID. The immediate post-frame shutdown has not yet been reproduced
  on the CachyOS machine, so the new trace should identify its caller if it
  recurs.
- Preview 8 fixes BUG-009: each real host app is an original-DELOS-style
  horizontally scrolling cover tile, and mouse, keyboard and controller A
  activation starts the actual GameStream app ID directly. It fetches real box
  art from the paired host's `/appasset` endpoint over pinned mutual TLS, stores
  it per host/app in private XDG cache, and uses original DELOS title-based
  fallback art when the host has none. Host app title, ID and HDR capability are
  shown without synthetic metadata. Defaults are 1920×1080 at 60 FPS, H.264,
  20 Mbps, stereo, HDR and PyroWave off, with VA-API preferred and software
  fallback. Launch/resume, RTSP stages, decoder, first frame, audio and SDL
  controller diagnostics are included. Live playback, first frame, audio and
  controller forwarding still require verification against Lees-Pc. Full
  SteamGridDB/IGDB enrichment remains unported.
- Preview 7 fixes stalled host library loading: selecting a paired PC starts one
  bounded authenticated load independent of mDNS updates, serializes requests on
  its transport, and offers controller-accessible Retry and Back after timeout
  or failure. Only real `/applist` results are cached per host in the XDG cache;
  cached results remain visible during refresh or network failure. Diagnostics
  include the authenticated app-list endpoint and returned count, and duplicate
  mDNS validation callbacks are coalesced. This is covered by local protocol,
  cache, discovery and UI regression tests. Retrieval from the physical
  The physical Vibepollo host was confirmed to return 16 real applications.
- Preview 6 verifies saved pairs with the same pinned HTTPS `/serverinfo` request
  used by Android DELOS. Some hosts report `PairStatus=0` over unauthenticated
  HTTP even after pairing. Only authenticated HTTPS status can authorize app-list
  and launch requests; certificate mismatch/HTTP 401 falls back to unverified
  HTTP for repair discovery without replacing the saved pin. A failed app-list
  fetch can be retried without repeating PIN pairing, and custom HTTPS ports
  persist for reconnects. mDNS interface selection logs are emitted once per
  interface decision. Successful app retrieval is covered by a mutual-TLS local
  regression test; real Vibepollo app-list retrieval was physically confirmed.
- Preview 5 fixes the Android-compatible pairing endpoint sequence: all intermediate
  certificate exchanges use the host HTTP port, and the final pair challenge uses
  pinned HTTPS. Pairing diagnostics report the stage and endpoint without logging
  request parameters, PINs, certificate contents or keys. Failed attempts retain
  the generated PIN and show an ended state. Physical pairing is still unverified.
- Starts fullscreen by default, persists windowed/fullscreen preference, supports
  F11, and provides an Exit DELOS confirmation accessible from controller menu
  actions and the Devices screen. Confirmed exit closes pending host requests and
  stops native streaming resources before shutdown.
- Preview 4 fixes GameStream PIN pairing to generate and display a client PIN,
  wait for the host's certificate response with cancellation and timeout, and
  continue to the host's game list after successful pairing. The real host-side
  PIN exchange has not yet been physically verified.
- Preview 3 fixes Sunshine discovery for valid server versions such as
  `7.1.431.-1`, retains validated hosts that are not paired yet, and logs the
  selected mDNS interfaces and serverinfo validation outcome. Verified against
  a real Sunshine host on Ethernet; this verifies discovery only, not streaming.

- DELOS boot, home/library preview, host discovery, PIN pairing and host app
  enumeration.
- Native GameStream connection setup, H.264/HEVC FFmpeg decode, VA-API
  preference with software fallback, Opus output through PulseAudio-compatible
  servers, and native stream input callbacks.
- SDL2 controller navigation/forwarding, rumble callbacks, keyboard and mouse
  forwarding (including high-resolution vertical scrolling and focus-loss key
  release), persistent stream settings, profile-scoped appearance settings,
  saved manual GameStream hosts, and a bundled Java runtime.
- Selecting a different app now follows DELOS Android's `/cancel` then `/launch`
  path and checks authenticated host state before continuing.
- Per-user install/uninstall scripts and native library extraction to XDG cache.

## Known limits

- BUG-005, BUG-006 and BUG-007 remain open tracking items pending issue-specific
  acceptance criteria and/or physical verification. SteamGridDB and IGDB metadata
  integration is not implemented. BUG-010/011/012 still need physical
  confirmation under sustained gameplay.
- Sunshine mDNS discovery and `/serverinfo` validation were verified against a
  live host. Pairing, game launch, playback, controller forwarding, and Intel
  HD 630 acceleration still need live-session verification.
- Rich SteamGridDB/IGDB game metadata, per-game settings, stream overlays and
  on-screen keyboard are incomplete. The host-backed app library and host
  artwork request/cache are implemented.
- H.264/HEVC decode, audio output and input paths need live-session testing.
- This build has not been validated under KDE Wayland or X11. The JDK 17
  jpackage launcher emits a shutdown diagnostic in this environment.

## Install

Check the adjacent SHA-256 file before extracting. Run `./install-user.sh` from
the extracted archive to install under `~/.local`; run `./uninstall-user.sh` to
remove the application and launcher. For Arch/CachyOS, use the repository's
`linux-desktop/package/arch/package-arch.sh` helper to make a checksummed local
pacman package from the tarball.
# Preview 19 — Native presentation experiment

- Added an opt-in SDL2 fullscreen video presentation path with a bounded,
  latest-frame queue, aspect-fit output, vsync request, and software renderer
  fallback. Compose/Skia remains the default and automatic fallback.
- Added SDL presentation diagnostics for queue submissions, rendered/skipped
  frames, failures, render FPS and local decode-to-render delay.
- Kept the current FFmpeg BGRA output contract, so this preview does not yet
  provide native YUV textures or zero-copy VA-API presentation. The extra SDL
  frame copy and Wayland/X11 behavior require physical testing.
- Moonlight Qt's renderer source was reviewed but not copied; extracting it
  would retain dependencies on its Qt-facing window, session, overlay and
  decoder abstractions. DELOS continues to depend only on its existing SDL2 and
  FFmpeg system libraries.
- BUG-010 remains open. Preview 19's renderer comparison and sustained visible
  gameplay have not been physically verified.
# Preview 20 — Capability-driven graphics foundations

- Added graphics inventory for DRM devices/drivers, FFmpeg decoder profiles and
  hardware configurations, SDL renderer formats, display server and monitor
  refresh rates.
- Added a compatibility-aware decoder/renderer ranking model, runtime failure
  progression and sustained degradation tests. Vulkan has no API-name ranking
  bonus; actual measured performance is preferred when available.
- FFmpeg AUTO now attempts runtime-exposed hardware configurations, including
  optional CUDA/NVDEC where supported by the system FFmpeg, then software.
- SDL renderer initialization records failure reasons. SDL presentation reports
  render FPS, frame-interval jitter, local delay, skips/errors and process CPU;
  three consecutive degraded windows trigger a one-way Compose fallback.
- Limits remain: SDL native output is BGRA/copy-based; max decoder dimensions,
  VA-API profile queries, GPU utilization, Vulkan/EGL/DMA-BUF interop and visible
  cross-GPU performance remain unverified or unimplemented. BUG-010 stays open.
- The packaged runtime smoke loaded the bundled JNI bridge, Moonlight core and
  SDL adapter. The known jpackage `pure virtual method called` shutdown message
  still appeared before the smoke success line; startup stability is open.
