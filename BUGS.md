## BACKEND-R6 — cached launch-thread retirement terminates live worker (2026-12-04)

Confirmed: the experimental worker's Linux parent-death guard followed a cached
Java launch thread. Its 60-second idle retirement sent SIGTERM while the JVM was
alive; SDL returned zero and the backend misreported COMPLETED. Fixed with a
session-owned process-creating thread retained until reaping, existing orphan
protection intact, and explicit unexpected-exit failure classification.
[Ownership architecture](docs/backend/PHASE2_IMPLEMENTATION.md#session-owned-process-lifetime-2026-12-04).
No executor-timeout increase, native rebuild, API/GUI/protected-worker change.
Automated and live/package results belong in the newest PORTING entry. Remote
visibility and the non-reproduced original pacing-discard gap remain separate.

## BACKEND-R5 — remote-view visibility and pending physical acceptance (2026-12-04)

The original invisible-window report was through Windows VNC then KRDP, not an
observer at the physical panel. Do not equate that remote view with a confirmed
native visibility defect. KWin/native output facts and decoder counters cannot
prove panel presentation. The later unattended comparison confirms awake physical
DP-1/fullscreen mapping and native hardware streaming with KRDP disconnected;
physical video/audio/input observation remains pending. Remote administration is
not a DELOS dependency or performance target. Keep window/pacer changes evidence-led.
[Native/remote evidence and limits](PORTING.md#unattended-native-output-comparison--2026-12-04),
[physical procedure](docs/backend/PHASE21_PHYSICAL_TEST.md). BACKEND-R6 separately
supersedes the previously unknown 60-second shutdown trigger.

## BACKEND-R4 — failure supervision follow-up (2026-12-04)

Recorded native failures previously left supervision running until exit/readiness
timeout; late readiness could mark that failed session STREAMING. A disconnect race
could suppress a nonzero exit observed before stop. Fixed with failure-aware wait,
late-ready guard and pre-stop exit preservation. Regressions cover failed launch,
post-readiness failure/reaping/admission reuse, zero-exit NO_VIDEO and exit/disconnect
race. These fixes do not establish the cause of the reported physical game failure.
Latest physical native log proves accepted Desktop stream and rendering counters;
visible window/game/input and the 59s shutdown trigger remain unknown. See
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md). Keep worker unchanged.

## BACKEND-R3 — real startup times out before IPC (Phase 2.1)

Physical 520a9e398: offline probe passes, real 1080p60 H264 fails before hello
with five-second socket timeout and eventual exit 137. No matching kernel OOM
reported. Real initialization previously ran platform/EGL, SDL and Qt before IPC;
probe skipped them. Move authenticated bootstrap ahead of platform work; retain
five-second deadline and authentication. Separate log redirection and competing
write offsets hid diagnostics. Fixed early stage labels and append logging added.
Exact physical blocking call and streaming acceptance remain pending. Do not retry
by merely increasing the timeout. Current design: [implementation](docs/backend/PHASE2_IMPLEMENTATION.md).

# Linux port bug status

## Local backend branch — Phase 2 implementation

BACKEND-R2 fixed locally: fatal LinkageError during launch/wait/cleanup is recorded
as failure in API 1; API 2 also preserves primary and cleanup failures. Automated
fatal-error regressions pass. This is not a published fix. Current hardened service,
quarantine/event/cancellation limits and physical gaps are owned by
[Phase 2 implementation](docs/backend/PHASE2_IMPLEMENTATION.md).

## Active status — 2026-12-02

Use this section for current triage. Older sections below preserve historical
observations; their pending/OPEN labels do not override the current distinction
between the default worker and legacy native rendering. Preview readiness is in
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
