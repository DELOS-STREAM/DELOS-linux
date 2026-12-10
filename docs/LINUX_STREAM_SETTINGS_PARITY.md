# Streaming settings parity

This audit covers the Android settings read at PC stream launch and the Linux
stream adapter on the Preview 34 branch. Android sources and desktop twins are
unchanged; Linux-specific mappings live in linux-desktop/. Physical application
by the host is a separate acceptance step (LINUX_STREAM_ACCEPTANCE.md).

| Setting | Android reference | Linux delivery / result |
| --- | --- | --- |
| Resolution, fps, bitrate | DelosStreamActivity.java stream builder | NativeStream.streamRequest -> LinuxStreamRequest -> launch mode and nativeStart; existing transport and stream tests |
| Resolution scale | DelosStreamActivity.java:743; preferences.xml:120–133 | Preview 33 forwards persisted 20–200%, default 100%; fresh-load and launch-query tests retained |
| Full colour range | MediaCodecDecoderRenderer.java:638–644; DelosStreamActivity.java:756 | Preview 34 forwards checkbox_full_range -> request -> JNI -> MoonBridge colour-range argument; native configuration dry-run shares the range conversion; default limited |
| Audio channels and host playback | DelosStreamActivity stream builder | Request carries channel count/mask and localAudio; existing stereo/5.1/7.1 tests and native audio smokes |
| Codec, Main10 and HDR | DelosStreamActivity stream builder | NativeStream.supportedVideoFormats and HdrSupport gate formats; existing tests cover decoder/display eligibility; no new HDR claims |
| Hardware decoder selection | Android decoder selection | Native graphics selection reaches FFmpeg; actual VA-API initialization must be confirmed from the run, not inferred from the preference |
| Frame pacing | Android frame pacing modes | Existing Linux modes unchanged; Warp/Warp2 are hidden by desktop capabilities; performance thresholds unchanged |
| Controller mask and multi-controller | Android ControllerHandler | Existing request/controller numbering path and tests unchanged |
| Motion, other-pad gyro, touchpad as mouse, dead zone, face swap | ControllerHandler | StreamInput -> SdlController.setPadOptions -> native SDL options; existing pad tests |
| Controller battery reports | ControllerHandler.java:4009 | Preview 34 forwards persisted checkbox_gamepad_enable_battery_report before forwarding starts; native reporting gate suppresses initial and periodic reports when off; default on; console sink never gets PC battery reports |
| Rumble | RumblePreferences / RumbleTranslator | Existing native pad sink and translator tests unchanged |
| Absolute/relative pointer, local cursor, touch mode | Android pointer handlers | Existing StreamInput / StreamTouch adapters; no new alignment behavior |
| Clipboard privacy | StreamClipboardSync.java | Separate PR #15 branch and follow-up 458c5a4a6; deliberately absent from settings packages |
| Display top-center alignment | DelosStreamActivity.java:473 | Still incomplete: Linux picture/pointer geometry and HDR presentation need one consistent mapping; no partial drawing-only change made |
| Metered-network bitrate | DelosStreamActivity.java:746 | Still incomplete: Linux request uses bitrate, without NetworkManager metered-state detection |
| Upscaler / frame generation | Android Vulkan renderer | Existing Linux capability exclusions retained; newer upstream Pearl/core-pointer work not imported in this session |
| Android-only orientation, display and IME options | shared SettingsDevice / SettingsCapabilities | Desktop capability layer owns visibility; no new platform-specific options exposed or shared sources edited; complete visibility parity remains a separate upstream-owned gap |

StreamingPreferencesTest reopens the JSON preference file before each read and
checks full-range propagation into native STREAM_CONFIGURATION and the battery
option through the same setter and native reporting predicate used by streaming.
These tests do not simulate a real host accepting a colour-range request or a
physical controller emitting battery events. Existing resolution-scale and
surround tests remain independent regressions.
