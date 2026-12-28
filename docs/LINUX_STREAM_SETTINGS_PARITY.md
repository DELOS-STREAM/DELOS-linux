# Streaming settings parity

## 2026-12-11 reconciliation with issues #10 and #16

Preview 34 scale/full-range/controller-battery changes remain on the branch.
The Deck charging-state fix cited in #10 is already in the integrated shared
baseline; its owner-reported Deck result is not HD 630 acceptance. Preview 39 selectively integrates the reviewed Linux clipboard privacy PR #15
and follow-up 458c5a4a6; compatible KDE managers receive the sensitive hint and
clipboard exception details are kept out of logs/toasts.

Shared sources now match Android 3f6a6b03d, including the compact statistics row,
metric applicability and tunnel SDR/HDR line. PC frame completion is paired with
its own decoded picture and SDR/HDR estimated refresh, then used by Android's
total formula (client + half RTT + host processing). A missing completion or
presentation estimate remains unavailable. Redrawing a picture does not add a
new complete-to-present sample. PlayStation completion is not instrumented and
its total remains unavailable. Present estimates are not physical panel timings.

No new values are fabricated for unavailable GPU colour/sharpen timings,
PyroWave backlog or frame generation; unsupported stage readings stay hidden.
Linux still disables DelosOutput; a future AI model/runtime needs coordination.
Requirements belong in [model integration contract](LINUX_AI_UPSCALING.md).

Preview 39 implements top-center picture/input/HDR placement and NetworkManager
metered bitrate selection, with fresh-load regressions. Clear-default special
keys are already implemented by shared SpecialKeys; a fresh-context integration
test now verifies defaults clear/restore while imported shortcuts remain.
Physical acceptance of those paths remains pending.

Release gaps remain: Deck stream brightness/zoom/direct-touch controls,
Warp/Warp2, VRR, diagnostics sharing and Android-only platform-option visibility. Sharing the GUI sources does not establish full functional parity.

This audit covers the Android settings read at PC stream launch and the Linux
stream adapter on the Preview 34 branch. Android sources and desktop twins are
unchanged; Linux-specific mappings live in linux-desktop/. Physical application
by the host is a separate acceptance step (LINUX_STREAM_ACCEPTANCE.md).

| Setting | Android reference | Linux delivery / result |
| --- | --- | --- |
| Resolution, fps, bitrate | DelosStreamActivity.java stream builder | NativeStream.streamRequest -> LinuxStreamRequest -> launch mode and nativeStart. Everything Settings offers is sent, as on Android; refused before the launch are only sizes above the decoder's 8192 pixels and, with H.264 forced, above 4096 (`NativeStream.unsupportedSize`, NvConnection.java:316). The bridge checks the same (`stream_limits.h`). `StreamRequestLimitsTest`, transport tests, `streamLimitsSmoke` |
| Resolution scale | DelosStreamActivity.java:743; preferences.xml:120–133 | Preview 33 forwards persisted 20–200%, default 100%; fresh-load and launch-query tests retained |
| Full colour range | MediaCodecDecoderRenderer.java:638–644; DelosStreamActivity.java:756 | Preview 34 forwards checkbox_full_range -> request -> JNI -> MoonBridge colour-range argument; native configuration dry-run shares the range conversion; default limited |
| Audio channels and host playback | DelosStreamActivity stream builder; Auto: DelosStreamActivity.java:754, SurroundAuto.kt | Request carries channel count/mask and localAudio; Auto asks for the default sink's channels (8+ → 7.1, 6 → 5.1, else stereo; no system spatializer on Linux); Settings shows what Auto gives now (SystemVolume -> DesktopAutoAudio, SurroundAuto.preview); stereo/5.1/7.1/Auto request tests and native audio smokes |
| Codec, Main10 and HDR | DelosStreamActivity stream builder | NativeStream.supportedVideoFormats and HdrSupport gate formats; existing tests cover decoder/display eligibility; a PC without HEVC or AV1 Main10 (ServerCodecModeSupport, NvConnection.java:304-308) is asked for SDR with Android's message, and the open HDR window shows the SDR picture; no new HDR claims |
| Hardware decoder selection | Android decoder selection | Native graphics selection reaches FFmpeg; actual VA-API initialization must be confirmed from the run, not inferred from the preference |
| Frame pacing | Android frame pacing modes | Balanced keeps the stream's cadence with one frame of slack (`RefreshFramePacing`, Android's RefreshRelease.java since 1.7.2); Warp/Warp2 ask the PC for twice or four times the frame rate with Lowest latency in the window, as Android's StreamDisplayPlanner (`LinuxStreamRequest.streamFramesPerSecond`), without an upper limit; performance thresholds unchanged |
| Controller mask and multi-controller | Android ControllerHandler | Existing request/controller numbering path and tests; the PC keeps its virtual controller after the stream (`gcpersist`) only with multi-controller off (DelosStreamActivity.java:775) |
| Motion, other-pad gyro, touchpad as mouse, dead zone, face swap | ControllerHandler | StreamInput -> SdlController.setPadOptions -> native SDL options; existing pad tests |
| Controller battery reports | ControllerHandler.java:4009 | Preview 34 forwards persisted checkbox_gamepad_enable_battery_report before forwarding starts; native reporting gate suppresses initial and periodic reports when off; default on; console sink never gets PC battery reports |
| Rumble | RumblePreferences / RumbleTranslator | Existing native pad sink and translator tests unchanged |
| Absolute/relative pointer, local cursor, touch mode | Android pointer handlers | Existing StreamInput / StreamTouch adapters; no new alignment behavior |
| Clipboard privacy | StreamClipboardSync.java:179–187 | Preview 39 carries PR #15 / 5119de26a and 458c5a4a6: KDE hint with synthetic regression; no exception payload logging; manager/device acceptance pending |
| Display top-center alignment | DelosStreamActivity.java:473–475; StreamContainer.onMeasure | Preview 39 applies the preference to SDR drawing, mouse/touch, HDR crop/screenshot/ambient geometry; native/JVM FIT/FILL/STRETCH regressions; physical acceptance pending |
| VPN and mobile connections | `HostRoute` | The selected interface decides: a tunnel, mobile connection, or known MTU below 1500 uses 1024-byte packets. A PC on the selected LAN subnet uses 1392 even if a VPN is active. When the route is unknown or off-link, the core decides. |
| Metered-network bitrate | DelosStreamActivity.java:545–547, 746; PreferenceConfiguration.java:822–825 | Preview 39 reads global NetworkManager Metered on the connection thread, bounded 750 ms; YES/GUESS_YES select meteredBitrate, unknown/unavailable preserve normal bitrate; PlayStation streams read the same state through PsRoutes.metered (PsStreams.install) for ps_metered_bitrate; fresh-load tests |
| Upscaler / frame generation | Android Vulkan renderer | Existing Linux capability exclusions retained; newer upstream Pearl/core-pointer work not imported in this session |
| Android-only orientation, display and IME options | shared SettingsDevice / SettingsCapabilities | Desktop capability layer owns visibility; no new platform-specific options exposed or shared sources edited; complete visibility parity remains a separate upstream-owned gap |

StreamingPreferencesTest reopens the JSON preference file before each read and
checks full-range propagation into native STREAM_CONFIGURATION and the battery
option through the same setter and native reporting predicate used by streaming.
These tests do not simulate a real host accepting a colour-range request or a
physical controller emitting battery events. Existing resolution-scale and
surround tests remain independent regressions.

## Shared-contract limits after the Preview 39 audit

Issues #10 (body and both comments) and #16 (body, no comments) were reread on
2026-12-11; their remote state is unchanged. No issue was edited or closed.
Shared app/ and shell-desktop/ still match Android 3f6a6b03d. The source-level
statistics row, applicability, DelosOutput/Tide/Pearl naming and tunnel labels
are present. Linux reports available stages and hides genuinely absent timings;
there is no fabricated GPU timer or AI runtime. Delayed decoder provenance is
now fixed; physical total-latency and overlay cost still need acceptance.

The shared StreamMenu explicitly returns touchscreen=false and
screenBrightnessAvailable=false. Linux cannot expose handheld brightness, zoom
or direct-touch sensitivity through that contract without changing the
Android-owned twins. The settings capability implementation hides VRR, Warp,
upscaler/frame generation, unsupported touch features and haptics, but does not
establish all #10 Android-only visibility requirements. Orientation, external
display policy, Android IME/event switches, second-display role and Material You
need an Android-first applicability change. Do not fix a legacy diagnostic UI
and claim the live shared shell is fixed.

PS parking follows Android (docs/LINUX_CONTROLS.md, PlayStation limits). Diagnostics export still uses
the desktop file/editor route rather than a share sheet. These are real remaining
functional gaps, not physical test passes. Steam Deck/SteamOS packaging and
acceptance are separate in [SteamOS notes](LINUX_STEAMOS.md).
