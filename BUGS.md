# Linux port bug status

## 2026-12-15 — idle inhibition diagnostic detail (#42)

GIO calls discarded their GError, hiding desktop failures behind generic messages.
LinuxIdleInhibition now logs the operation, desktop UTF-8 message, domain and code,
and frees each GError in finally. Address, connection, variant and request cleanup
and both ScreenSaver paths / Portal fallback remain in place. Portal response
refusals and timeouts also have explicit diagnostics. Streaming remains available
when inhibition fails. No Android/shared resource change is required for Linux IPC.

Fourteen focused JNA/lifecycle tests pass, using real GLib errors/variants and
controlled desktop replies; no full suite or application/native build. Full timeout,
post-disconnect sleep and SteamOS acceptance remain pending; see
[physical gate](docs/LINUX_STREAM_ACCEPTANCE.md#display-idle-inhibition).

## Preview 39 — packaging privacy/source defects corrected

Native assertion paths and an accidentally copied Python bytecode cache exposed
local build paths. Prefix mapping, archive cache exclusions and a delivered-artifact
negative/positive regression correct both. Incomplete source/notice records are
closed in rebuild4 with authenticated retained inputs and two reviewed native
source builds. Original candidates remain preserved/held. Current evidence and
publication gates: [audit](docs/LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).

## Preview 35 — physical performance discrepancy (release blocker)

Maintainer gameplay/controller success does not clear the large HEVC FPS/latency
discrepancy against Moonlight. Recovery is recorded as **No deliberate change /
unsure**. Evidence, definitions, corrections and unresolved checks belong in
[performance audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md). Preserve Preview 34/35;
retain thresholds and publication approval gate. Physical HDR is unavailable.
Preview 39 corrects delayed/reordered frame provenance and retains route changes
in diagnostics. Synthetic/native checks pass; the physical cause is unresolved.

## 2026-12-11 — repeated discovery and offline polling investigation

The live shell uses shell-desktop's ComputerManagerService/JmDNSDiscoveryAgent
twins; Main.kt's LinuxHostDiscovery is a diagnostic smoke path. Do not apply a
fix only to that diagnostic adapter and call the live issue fixed.

The latest available diagnostic tail (at most 5,000 lines per file, one file)
contains 37 appeared events for one service, 25 blocking resolutions, four retry
resolutions and 545 offline warnings. The advertised service name does not equal
the client hostname; this does not prove or rule out an address alias. No host
names, addresses, authorization data or personal logs are retained here.

The live service queries mDNS every 1,000 ms and polls serverinfo every 1,500 ms
plus request time, with no offline backoff. runPoll returns true after publishing
OFFLINE even when the request failed; createPollingThread treats that as a
successful poll, resets offlineCount and advances lastSuccessfulPollMs. This
explains the observed repeated low retry counters (maximum two in that tail),
not actual recovery. The same pattern exists in Android main. Repeated mDNS
announcements alone do not establish a second stored PC or self-discovery.

No filtering/backoff change is made to the shared twins: Android owns those
sources. An Android-first correction should distinguish a completed notification
from a successful network response, test offline/recovery and lifecycle restart,
and preserve Wake-on-LAN/manual refresh behavior. A reproduction with private
address correlation is still needed before claiming self-discovery is fixed.

## Active status — 2026-12-02

Use this section for current triage. Older sections below preserve historical
observations; their pending/OPEN labels do not override current status. Since
2026-12-04 the in-process engine is the only stream path (DELOS-linux#6); the
Moonlight Qt worker entries below are history. Preview readiness is in
[PROJECT_STATE.md](PROJECT_STATE.md); procedures/environment in [TESTING.md](TESTING.md).

| Issue | Current evidence and next check |
| --- | --- |
| P29-WINDOW: fullscreen/persistence/return | Shared settings/EWMH draft retained and verified. Virtual KWin control reproduces late-iconify hiding after immediate restore; adapter and immediate-failure regression pass in both modes. The old exit `1` has no recoverable assertion and cannot be attributed conclusively. Physical acceptance remains pending. |
| P29-LAUNCHER: `/usr/bin` runtime lookup | Launcher resolves its canonical executable; direct/absolute/relative/PATH regression tests pass. Extracted-package results are recorded in PORTING.md. |
| BUG-017: host/controller focus | Preview 27 logical focus changes are included in Preview 28; physical Xbox navigation through asynchronous discovery, library/settings/dialogs remains pending. |
| BUG-014: GoldenEye/Cemu identity | Pinned worker sent selected `appid=1801956417` to the P27 mTLS fixture. Windows host configuration/process attribution and session switching still need physical evidence. |
| BUG-015: startup | P26 direct Java launch and smooth shutdown were maintainer-confirmed; reboot-cold latency remains unverified. Old jpackage destructor warnings concern the earlier launcher. |
| BUG-010/016: legacy native video/graphics | JNI/Compose/SDL/EGL experiments retain unresolved physical-presentation checks. They are not evidence that default-worker playback still freezes; P25/26 worker gameplay was maintainer-verified. |
| P32-UI: Android comparison | See [UI comparison](docs/LINUX_UI_PARITY.md) for the source-by-source review, implemented geometry/artwork/focus changes and remaining differences. Physical acceptance of Previews 29–32 and live external provider acceptance remain pending. |
| UI/feature gaps | SteamGridDB/IGDB and wide/animated art, full per-game settings, stream menu/keyboard, PyroWave/SGSR integration remain incomplete. Preserve Android parity; do not expose unimplemented actions as working. |
| Release documentation/assets | P29 notes describe the window/launcher changes and physical limits. Corresponding recursive DELOS sources are a required separate P29 asset; P28 assets remain preserved. |
| DECK-DPAD: D-pad and buttons stop, stick still moves | Steam Deck desktop, Steam's virtual "Microsoft X-Box 360 pad 0" (SDL 2.32 = sdl2-compat over SDL 3.4). Cause: the poll took only controller events off SDL's queue; the joystick's own events filled its 65535 places and SDL dropped every new event, while the stick, read as state, kept working. Fixed by draining the whole joystick/controller event page each poll; reproduced and fixed against sdl2-compat 2.32.74 with a native harness. Next: a long Deck session with stick use, the D-pad must keep working; the diagnostic log lists pads and their first presses. |
| DECK-TOUCH: a finger is a mouse (pointer hints, no swipe) | XWayland makes pointer events of a touch for AWT, and Compose's scrollables ignore a mouse's drag. Failed approach (604ed3a1e): raw touch events on the root window from an own X connection; a passive probe on the Deck saw no raw event at all, not even a trackpad click's: XWayland sends raw events only to the client of the focused window. a05f242e9: DELOS selects XInput 2.2 touch events on its own X windows (X then gives those touches to it and stops the pointer emulation) and hands them to the Compose scene as PointerType.Touch (reflection pinned to Compose, ComposeTouchTest); the home row then scrolled, but a swipe focused the cover it began on and settings lists did not follow the finger. The touch still drives X's pointer, so AWT gets pointer events at the finger (entering, moving); in Compose one focused the element under the finger as a hover does, and a mouse event between a finger's moves ends the finger's drag (a Compose scene test: 207 px of scroll without them, 0 with them). Those events are now dropped before AWT dispatches them (TouchShadow). The mouse pointer is hidden unless the mouse is the input. Next: on the Deck, swipe and fling every list from a row or a cover; the log names the dropped events ("Pointer event of a finger dropped"). |
| DECK-INFO: no game info | The Deck build had no DELOS_METADATA_URL (its BuildConfig strings are empty), so no game is matched and Home has no "Game info" and no overview, exactly as Android without the URL. generateBuildConfig did not count local.properties or the environment as inputs, so adding the URL later kept the old BuildConfig; it does now. |

### Reproduction and failed approaches

- **P29-WINDOW:** launch the shell; use F11/Settings, change another setting,
  restart, then exercise worker handoff/return in each mode including failure.
  Verify both saved intent and compositor state. Independent settings snapshots
  can overwrite F11 intent; observing AWT fullscreen/maximization is insufficient.
  The adapter handles a late iconify acknowledgement. A virtual KWin control
  reproduces immediate restore leaving WM_STATE Iconic; the adapter passes.
  The earlier smoke ran before the current source/JAR timestamps; its missing
  stderr prevents definitive historical attribution. Do not infer physical
  acceptance from these virtual assertions.
- **P29-LAUNCHER:** an installed `/usr/bin/delos-linux-preview` symlink previously
  looked for runtime paths under `/usr`, not the app image. Test a temporary
  `usr/bin` link to extracted packages, with real bundled Java. Direct-path
  launch alone misses this defect; do not install merely to reproduce it.
- **BUG-017:** select a paired PC using Right/stick while discovery updates, then
  enter/leave menus. Registration-order traversal, positional keys and competing
  initial-focus effects skipped/reassigned focus. Preserve P27's stable logical
  identities; do not repeat only the earlier stick-repeat fix.
- **BUG-014:** select GoldenEye with Cemu also listed; correlate selected ID,
  authenticated app list, outgoing worker request and Windows host process/log.
  Tile artwork, list index or displayed process name alone does not prove a wrong
  launch. The successful wire fixture gives no basis for rebuilding the worker.
- **Legacy video:** changing RGB samples, decode counters or Compose draw counts
  did not prove moving images on the panel. Keep the old decoder/lifetime/renderer
  hypotheses in their dated PORTING sections; require visible gameplay evidence
  before revisiting them. Headless SDL could not reach the P27 worker wire check;
  that check needed a graphical backend and still was not a real stream.
- **DECK-DPAD:** fill SDL's queue with joystick axis events and push a D-pad press
  (SdlControllerTest's queue smoke, native). Focus, window recreation and the D-pad
  mapping were ruled out: the stick's D-pad keys took the same delivery path and
  worked. Do not ignore the joystick event types instead of draining them: older
  SDL 2 releases build their controller events from those events.

For each new defect record symptom/repro, affected revision/backend, evidence,
root-cause confidence, attempted approach and result, and the next discriminating
test. Do not repeat a failed approach without new evidence. Build-specific
limitations and experiments are owned by [the build audit](docs/LINUX_BUILD_PERFORMANCE.md).

## Historical evidence

The following entries are retained from earlier previews. In particular the
final P26 pending-gameplay note is superseded by the P27 maintainer report above
and in PORTING.md; no new gameplay test was performed in this audit.

## Preview 28 GUI status (2026-12-01)

- **Android parity:** the real library now uses Android's responsive `HomeCompact`
  shelf geometry, clearer selected-game art, original settings tab glyphs, and
  A/Launch plus B/Back prompts. Host circles shrink on shorter stages. This is
  automated Compose coverage only; no Preview 28 GUI screenshot or physical
  CachyOS/Steam Deck test has been performed yet.
- **Artwork and game information:** live Sunshine portrait artwork is used and
  remains cached. SteamGridDB/IGDB providers, animated/wide cover variants and
  metadata/playtime services are still missing; no fixture data is shown in the
  normal app flow.
- **BUG-017 / controller focus:** Preview 27's identity-keyed logical focus
  registry and navigation tests remain. Physical Xbox navigation through paired
  hosts, asynchronous discovery, library and settings must still be verified.
- **BUG-014 / application identity:** Preview 27 proved the pinned worker sends
  `appid=1801956417` for the selected GoldenEye record to an mTLS test host. The
  Windows Sunshine process/application attribution remains physically open.
- **Streaming:** Preview 27 streaming and Preview 26 gameplay improvements are
  preserved without media-path edits. No Preview 28 gameplay run is claimed.


## Preview 27 current status (2026-12-01)

- **BUG-017 / PC focus:** Preview 26 physical testing still skipped the PC with
  Right while mouse selection worked. Root cause: registration-order global
  traversal, missing-focus off-by-one, positional identity and competing focus
  initialization; modal controls also shared the background registry. Preview 27
  implements keyed row order, focus restoration, modal isolation and same-poll
  duplicate-direction coalescing. Regression tests added; physical acceptance
  remains pending. [Trace and test procedure](linux-desktop/package/linux/CONTROLLER_AND_LAUNCH_DIAGNOSTICS.md).
- **BUG-014 / GoldenEye-Cemu:** remains open. The selected ID is `1801956417`;
  missing UUID is supported. Parser/cache/artwork/worker handoff were traced.
  Fresh authenticated identity checks reject stale or ambiguous selection, but
  the verified worker sent `/launch appid=1801956417` to a 16-app loopback
  mTLS fixture (see the Preview 27 test in PORTING.md). Windows launch-ID/process
  evidence is still needed to distinguish client mapping,
  host configuration and a displayed-name-only mismatch. No worker rebuild.
- **BUG-010 / default worker playback:** Preview 25 and Preview 26 smooth GoldenEye
  gameplay and clean shutdown are maintainer-verified on CachyOS/KDE Wayland,
  i5-7500/HD 630, 8 GB, Xbox Elite. Older legacy-native freeze evidence below does
  not describe the default verified worker. Other hardware remains unverified.
- **BUG-015 / startup:** Preview 26's direct-Java launcher and clean application
  shutdown were physically confirmed. Maintainer reports first Compose frame
  2,114 ms and visible window 2,885 ms versus earlier P25 43,383 ms. Reboot-cold
  startup is still untested. The historical jpackage-launcher warning below is
  retained as evidence, not a claim that the current direct launcher still fails.
- Preview 26 retained hosts/credentials, Docker filtering and Tailscale discovery
  passed the maintainer's physical test. Preview 27/28 should repeat host, audio,
  fullscreen/F11 and controller checks. These hardware checks are pending for
  Preview 28. No NVIDIA or Steam Deck test is claimed.

## BUG-010 — video freezes during live playback

**Status: OPEN; not physically resolved.** Preview 17's 2026-11-29 trace shows
6,718 frames delivered to the Kotlin renderer and 5,964 unique Compose draw
callbacks, changing RGB checksums, successful VA-API mapping, no decoder errors,
and a clean native termination callback (error 0) at 11:27:17. The callback did
not return to the library, leaving the final frame on the stream screen. This
explains the stuck UI after session end, but does not explain the earlier report
of frozen visible video while remote gameplay continued.

Moonlight's `ControlStream.c` maps the extended Sunshine termination value
`0x80030023` (server terminated/closed) to callback error 0 after frames have
arrived. Preview 17 did not wire Moonlight's log callback, so its trace lacks the
raw reason and cannot establish which host message caused that termination.
Preview 18 selectively logs only this non-sensitive termination-reason line;
other Moonlight debug output is not forwarded because it may include session
URLs. Capture the next live run to distinguish a host-closed RTSP session from
a client-initiated stop. The 11:27 event is therefore not evidence of a decoder
or renderer crash.

Preview 18 schedules idempotent asynchronous cleanup and a library transition
on native termination. It adds opt-in immutable frame copies to test mutable
Skia buffer/texture reuse, latest-frame replacement counters, and an optional
diagnostic overlay. These changes need physical A/B testing. Compose draw
callbacks are not proof of compositor or panel presentation.

Preview 22 adds an experimental direct VA-API NV12 → DRM PRIME/DMA-BUF →
EGLImage/GLES presentation path to avoid the prior CPU BGRA conversion and
Compose/Skia image handoff. Automated tests pass, but no sustained moving-image
test has validated actual panel presentation. Verify frame content and live
gameplay on CachyOS Wayland before closing this bug; Compose remains fallback.

## BUG-014 — application selection and remote session state

**Partially verified; keep open.** The user physically confirmed that Preview
17 launched GoldenEye 007 and the controller played it remotely. Idle `/launch`
is therefore verified for that title. Resume of the selected active title,
confirmed switching from a different active title, quit-state refresh, and
disconnect/reconnect cases still need host verification. The Preview 15
state-transition regression tests remain required.

## BUG-015 — JDK launcher `pure virtual method called`

**Known JDK 17 jpackage warning; keep tracked.** The Preview 17 log begins with
`pure virtual method called` and `terminate called without an active exception`
before Java's `JAVA_TOOL_OPTIONS` startup message. Prior GDB work attributes
this to the installed JDK 17 jpackage `LinuxLauncherLib.cpp:dcon()` teardown,
also reproduced using an independent minimal app-image; DELOS exited with
status 0. Do not suppress it. Verify with another supported JDK/runtime before
distribution.

## BUG-016 — hardware graphics candidates omitted from automatic plan

**Implementation corrected and included in Preview 21; physical renderer
verification pending.**
The FFmpeg bridge writes hardware method masks such as `0x2`, but the Preview
20 Kotlin parser passed the `0x` prefix to radix-16 parsing. It therefore
filtered advertised `HW_DEVICE_CTX` decoder configurations. The ranking also
used copy estimates before hardware status, making software/software appear
first. The parser now handles prefixed masks, probes FFmpeg device creation,
models hardware transfer and conversion routes, ranks sustained measurements
ahead of copy estimates, and selects/passes the candidate into live connection
startup. The diagnostic mode now reports decoder/renderer states and benchmarks
synthetic moving frames. Automated regression coverage passes; a graphical
Wayland/X11 benchmark is still required. Preview 21 contains this fix; manual
CachyOS testing remains outstanding.

## BUG-017 — analogue stick does not navigate the host list reliably

**Implementation corrected; physical verification pending.** SDL reports axis
motion when the stick value changes, so the previous edge-only forwarding
produced a single move and did not repeat while held. Preview 21 samples
left-stick state on each input poll and repeats after a 360 ms initial hold at
125 ms intervals. Native smoke regression checks cover horizontal and vertical
direction mapping and neutral input. Verify movement through multiple
discovered hosts with the Xbox Elite Series 2 on CachyOS.

## Physically verified

- Xbox Elite Series 2 local navigation and remote gameplay input (buttons,
  sticks and triggers) work. Preview 17 controller forwarding is resolved for
  this physical setup; other controller families remain untested.
- Sunshine authentication and a GoldenEye 007 launch were successful.
- The remote game continued running on the Windows host while DELOS's video
  display froze. This does not count as successful sustained streaming.

## Preview 26 verification items

- **Startup timing:** an earlier Preview 25 run reported Compose launch at
  184 ms and first draw callback at 4,165 ms. Preview 26's first cold smoke
  mapped at 17.343 s, while a subsequent launch mapped at 2.580 s. The
  Contour shader took 9 ms, and startup settings/profile reads were fast, so
  they do not explain the cold delay. The cause remains unresolved; the
  stripped runtime lacks `jdk.jfr` for flight recording. Do not claim the
  five-second target consistently met from the warm run alone.
- **Fullscreen and onboarding:** Preview 26's persisted fullscreen/windowed
  behavior, F11, borderless presentation, paired-host startup routing and
  controller back/focus behavior need physical retesting.
- **mDNS:** container interfaces are excluded and duplicate service probes are
  coalesced in code/tests. Verify direct Ethernet and Tailscale/VPN discovery
  after upgrading.
- **Streaming regression:** Preview 25's physical 1080p60 result is the
  baseline. Retest gameplay on Preview 26 before release; no Preview 26 physical
  result is claimed.
