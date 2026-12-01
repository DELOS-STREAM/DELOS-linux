# Linux port bug status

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
