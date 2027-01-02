# Stream quality

Current Linux/Android reconciliation (2026-12-11): Android 3f6a6b03d replaced the
older Pearl/FSRCNNX implementation with the edge-adaptive pipeline described in
[PEARL.md](PEARL.md). The Linux adapters still disable DelosOutput; historical
SGSR/backend descriptions below do not enable that feature. Current Linux
applicability and remaining gaps are in [settings parity](LINUX_STREAM_SETTINGS_PARITY.md).


## Purpose

What Delos does to the quality, smoothness and latency of a stream on the device: bitrate changes during a stream,
Phase lock, Fast V-Sync and decoding, encryption, the link test and bitrate recommendation, the upscaler,
DELOS Tide frame generation, Ambient mode, variable refresh rate, gyro smoothing and the latency work. Each section specifies the current behavior.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Runtime bitrate, Fast V-Sync, asynchronous decoding, thread scheduling | The removed SGSR2-DV: [SGSR2_VIDEO.md](SGSR2_VIDEO.md) |
| Stream encryption as the stream negotiates it | The security model as a whole: [SECURITY.md](../SECURITY.md) |
| PyroWave diagnostics, link guidance and the link test | The rows and pages that show these settings: [GUI.md](GUI.md), [SETTINGS.md](SETTINGS.md) |
| DELOS Pearl, Sharpen only, supersampling, variable refresh rate, gyro smoothing, latency | Rumble: [RUMBLE.md](RUMBLE.md); DELOS Pearl in depth: [PEARL.md](PEARL.md) |

What was checked on a device, and when, is in the "Evidence" sections at the end. Ideas taken from other projects
are credited in [CREDITS.md](CREDITS.md).

## Video packet size

`NvConnection` checks the interface selected by the route to the PC, not just the active network.
A tunnel, mobile connection, or known MTU below 1492 uses 1024-byte video packets. A PC on the
selected LAN subnet still uses 1392-byte packets when a VPN carries other traffic. If route lookup
fails, the existing network and address checks decide.

## Runtime bitrate

Runtime bitrate is PC-only. PlayStation keeps its session bitrate and shows a Brightness tile instead;
brightness is under More on a PC. PlayStation encryption is specified in [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md),
not by the PC negotiation table below.

The stream menu's **Bitrate** page (a popover above the menu bar) previews 1–1000 Mbps and sends **Apply** over the existing pinned,
client-certificate HTTPS connection to Vibepollo's `/bitrate?bitrate=<kbps>`. No common-c protocol
extension or host modification is needed. Requests run off the UI thread and only one runs at a time.
The host's XML status must indicate success, and its returned bitrate is the authoritative value.
The installed Vibepollo 2.0.1 implementation caps this command at 500 Mbps (and its configured ceiling).
The menu reports the applied value rather than pretending that an unclamped request was accepted.

Changes affect the current stream only; profile/per-app defaults are not overwritten. Unsupported
hosts, missing sessions, permission errors and connection failures report a message without claiming
success. The stream stays connected. Source: Vibepollo `src/nvhttp.cpp::setBitrate` at installed host
commit `66e169c325dab73e4e780fe34ac3c613af4cdf52`.

## Stream encryption

Delos shows whether video, audio and control are encrypted; encryption of video and audio is decided by the host.

What Delos asks for and what decides the result (`moonlight-core/callbacks.c`, `SdpGenerator.c` in
moonlight-common-c):

| Part of the connection | Delos asks for encryption | It is encrypted when |
|---|---|---|
| App list, launch, the session key, runtime bitrate (HTTPS) | always | always: TLS with the PC's certificate pinned at pairing |
| Controller, keyboard and mouse input | always | always, with the session key |
| Control stream | always | the host supports the encrypted control stream |
| Audio | always | the host offers audio encryption |
| Video | on devices whose CPU has AES instructions | the host offers or requires video encryption |
| Stream setup (RTSP) | not chosen by Delos | the host hands out an encrypted session address (`rtspenc://`) |

Delos cannot switch video or audio encryption on by itself: the host decides, and a host may leave them in clear
on a local network. The state is information for the user, who can then change the host's setting. Delos does
not refuse a stream whose video or audio is in clear and has no setting that forces encryption. The security
model as a whole is in [SECURITY.md](../SECURITY.md).

## Choosing frame pacing

The frame-pacing help describes each mode in all ten app languages.
**Lowest latency** (`latency`) remains the default and is recommended for most people.

| Choice | Behavior and selection guidance |
|---|---|
| Lowest latency | Shows the newest decoded frame immediately; may stutter. Start here. |
| Balanced | Hands each decoded frame to the display for the refresh one stream frame after the one before, never before the first refresh it can make; a frame that comes a little early waits there, so arrival jitter of up to a frame drops nothing (#324). Try it when Lowest latency stutters. |
| Balanced with FPS limit | PC streams only. Requests fewer frames near display refresh; frames are shown in order, as Smoothest video. |
| Smoothest video | Shows every frame in order, which adds buffering and latency for steadier delivery; a queue that persists half a second is cut by one frame. |
| Warp Drive / Warp 2 | PC streams only. Request 2× / 4× FPS. Both need spare PC GPU capacity; device support varies. |
| Phase lock | Experimental. Briefly waits for late frames; needs frame timing (a pacing timer) set up on the host as well. Not available for PyroWave or PlayStation streams. |
| Fast V-Sync (Nano Pacer) | Paces at the lower of stream FPS and display refresh. Not available for PyroWave; available for PlayStation streams. |

A console stream offers Lowest latency, Balanced, Smoothest video and Fast V-Sync (`PsPrefs.FRAME_PACING`). The other
modes ask the host for something a console does not do; [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md), item 27, says what a
stored one becomes.

These are selection hints, not measured promises of smoother video or lower latency on a particular device.
The timing modes and their verification limits are described below.

## Frame pacing on Linux

Lowest latency is the default. Both windows, SDR and HDR, share one implementation (`StreamPacing`). Balanced keeps the
stream's cadence with one frame of slack, Android's rule since 1.7.2 (`RefreshRelease.Policy.NEWEST`, #324, below),
in `RefreshFramePacing`. Smoothest video and Balanced with FPS limit select queued pictures in order;
the latter applies Android's cap to PC stream requests without changing PlayStation's 30/60 FPS choices. Fast V-Sync
uses the NanoPacer stability and stream timestamp rules, keeping only the newest picture while it waits.

Lowest latency draws a picture as soon as it is decoded. When two pictures came within one refresh it used to draw both, the
compositor showed only the second and the next refresh often had nothing new. The second is now held for the next refresh, one at
most and replaced by a newer one, as Android's Phase lock holds a late picture (`holdPhaseLockOutput`). Android's own Lowest latency
still shows the newest at once. Without a readable display refresh nothing is held. `StreamPacingTest`, 900 frames on a simulated
clock whose phase sweeps across the refresh; lost is a picture nobody saw, the delay is from decoded to its refresh, on average:

| Stream, display, jitter | Lost before | Lost now | Delay before | Delay now |
|---|---|---|---|---|
| 60 FPS, 60 Hz, ±1 ms | 9 | 0 | 11.6 ms | 12.6 ms |
| 60 FPS, 60 Hz, ±2 ms | 19 | 0 | 11.6 ms | 13.6 ms |
| 60 FPS, 60 Hz, ±4 ms | 38 | 8 | 11.6 ms | 15.3 ms |
| 60 FPS, 90 Hz, up to ±4 ms | 0 | 0 | 8.9 ms | 8.9 ms |
| 90 FPS, 90 Hz, ±2 ms | 29 | 7 | 8.9 ms | 10.6 ms |
| 90 FPS, 90 Hz, ±4 ms | 59 | 38 | 8.9 ms | 10.8 ms |
| 120 FPS, 120 Hz, ±1 ms | 19 | 1 | 7.5 ms | 8.4 ms |
| 120 FPS, 120 Hz, ±2 ms | 39 | 24 | 7.5 ms | 8.5 ms |
| 120 FPS, 120 Hz, ±4 ms | 76 | 58 | 7.5 ms | 8.8 ms |

The window draws once a refresh, whatever else asks for a draw (the mouse, the statistics, an animation): each swap before the refresh is
over shows nothing and takes the window's buffers from the next picture (`PacedDraws`, both windows, every mode; Fast V-Sync and Phase
lock may draw again when the refresh's picture comes due). Except in Phase lock, a draw counts for a refresh when it begins 6 ms before it
(two thirds of a refresh on fast displays, at least 3 ms): gamescope on a Steam Deck took a swap that ended 4.5 ms before the refresh, and often none
later. When every picture has waited for its turn for half a second, the next one replaces the waiting one, so the delay of a stall does
not stay. `PacedDrawsTest` runs this on a simulated clock.

Steam Deck OLED in Game Mode, SDR HEVC 1280×800, one run each of 10 to 15 s without and with a moving mouse. New framebuffers are the
refreshes whose picture changed, read from the kernel's planes after each vblank:

| Stream, display | Version | Swaps per second | New framebuffers per second | Pictures drawn per second |
|---|---|---|---|---|
| 60 FPS, 60 Hz | 1.7.4 | 106 / 107 | 59.8 / 60.0 | 59.9 / 60.0 |
| | Now | 60 / 60 | 59.7 / 59.9 | 59.7 / 59.9 |
| 60 FPS, 60 Hz, full statistics | 1.7.4 | 61 / 60 | 59.2 / 59.3 | 60.0 / 59.9 |
| | Now | 60 / 60 | 59.4 / 59.6 | 59.5 / 59.6 |
| 90 FPS, 90 Hz | 1.7.4 | 91 / 90 | 87.8 / 87.6 | 89.9 / 89.9 |
| | Now | 90 / 90 | 89.8 / 89.4 | 89.8 / 89.4 |

[#68](https://github.com/DELOS-STREAM/DELOS-linux/issues/68) as the player saw it: DELOS started by Steam, SteamOS's own counter (Performance Overlay Level 1)
read from 20 pictures of the whole screen, one a second, frame limit 60 FPS (60 Hz) in the default profile, full statistics, the mouse moved
by Steam Input's Joystick Mouse. Lowest, typical and highest value:

| Version, frame pacing | Counter, quick menu closed | Counter, quick menu open |
|---|---|---|
| 1.7.4, Lowest latency | 93 / 102 / 106 | 82 / 104 / 108 |
| 1.7.4, Balanced | 154 / 163 / 170 | 138 / 170 / 185 |
| Now, Lowest latency | 54 / 60 / 62 | 60 / 60 / 62 |
| Now, Balanced | 54 / 60 / 61 | 60 / 60 / 62 |
| Moonlight 6.2.0 with V-Sync | 59 / 60 / 60 | 60 / 60 / 60 |

The SDR renderer has two pending picture slots in addition to the slot being displayed and the decoder's write slot.
An ordered mode trims a persistent backlog after half a second and drops an incoming picture if its queue is already
full. Waiting pictures do not block the decoder. Warp Drive and Warp 2 ask the PC for two and four times the frame rate,
without an upper limit, and show the newest picture.

A picture that waits is drawn halfway between the refresh before its own and that deadline
(`StreamPacing.drawFor`; at least 1.5 ms before the deadline on fast displays), as Android gives it a time half a refresh early. Drawn at the deadline itself, a timer that woke
a little late missed the refresh and the pictures behind it moved back too. `StreamPacingTest` runs the decoder, the
timer (up to 1.2 ms late) and the refreshes on a simulated clock, 900 frames whose phase sweeps across the deadline:

| Stream, display, jitter | 1.7.2 dropped | 1.7.2 uneven steps | Now dropped | Now uneven steps |
|---|---|---|---|---|
| 60 FPS, 60 Hz, ±2 ms | 20 | 23 | 0 | 1 |
| 60 FPS, 60 Hz, ±4 ms | 39 | 42 | 0 | 2 |
| 90 FPS, 90 Hz, ±2 ms | 31 | 33 | 0 | 1 |
| 120 FPS, 120 Hz, ±3 ms | 61 | 64 | 0 | 1 |
| 60 FPS, 120 Hz, ±4 ms | 0 | 426 | 0 | 6 |

Not verified on a device yet.

Phase lock is available for PC streams. Enable the frame timing timer on the Vibepollo host first. Linux reuses
Android's `PhaseLockDriver` with the window's DRM vblank estimate (or a nominal refresh timer). It keeps the newest
decoded picture, briefly waits for a predicted arrival when it can still make the refresh, and retries a missed
refresh rather than queueing old pictures. A console's stream does not offer Phase lock.

A console's stream paces by the rate that arrives (`ArrivalRate`, as on Android; `ConsoleRate` feeds it from the decoder's input): Balanced's
cadence and Fast V-Sync's clock follow a 30 fps game under a setting of 60 in both windows.

## Render-time release (#173)

Ported from the Linux presentation (DELOS-linux #6): the newest decoded frame wins at each refresh, and no frame
waits in the app for a display callback. It applies to GameStream and PlayStation streams alike (both decode in
`MediaCodecDecoderRenderer`) and to direct output and the upscaler's output.

| Mode | Before #173 | Now |
|---|---|---|
| Balanced | Decoded frames waited in a two-frame queue; each Choreographer callback released the *oldest*, so a frame that arrived just after a callback waited a refresh, and a steady one-frame delay could settle in. | The renderer thread releases the newest frame as it leaves the codec. A frame that can still make the next refresh (its latch deadline is ahead) is due at once (timestamp now): SurfaceFlinger's next latch takes it, and of two due frames it shows the newer (Moonlight's late latch, done by the compositor). Balanced's rule stays: at most one new frame per 80 % of a stream frame, so a 60 FPS stream on a 120 Hz display keeps an even cadence. A frame the rule moves to a later refresh is released with `target − period/2` and waits in the display, not in the app; a newer frame takes its place. The rule never holds two frames in a row: otherwise every frame after a held one would be one refresh after it and be held in turn, a steady extra refresh of delay (a 60 FPS simulation with ±5 ms jitter: 216 of 300 frames held, 10 ms average wait, against 27 held and 0.9 ms with the cap). With the upscaler the SDR swap presents at the same timestamp (as Phase lock). |
| Smoothest video, Balanced with FPS limit | Released at once with timestamp 0: never dropped, shown in order, so a backlog in the display could grow and stay. | Still timestamp 0 and in order. A backlog that held for half a second (every frame waited behind another) is cut by one frame: the newest frame is released with a real timestamp, and SurfaceFlinger drops the frame queued right before it (Moonlight Qt's pacer drops a queue that never falls back the same way). |
| Lowest latency, Fast V-Sync, Phase lock | Unchanged: Lowest latency already shows the newest frame at once; Fast V-Sync and Phase lock are deliberate pacers with their own comparison (`DelosPacing`). | |

**Balanced's cadence (#324, 1.7.2).** The newest-wins release above dropped a frame whenever arrival jitter put two
frames before one latch, and broke the 120 Hz cadence when a frame came late; a Lenovo Legion Y700 (Gen 3) showed it as
jitter in smooth camera pans after 1.7.0. Balanced now keeps the stream's cadence with one frame of slack
(`RefreshRelease.Policy.NEWEST`): each frame is aimed at the refresh nearest one stream frame after the one before
(60 FPS on 120 Hz: every second refresh; on 144 Hz: two and three refreshes in turn), never before the first refresh it
can make, and waits in the display (`target − period/2`), not in the app. A late frame is shown at the first refresh it
can make and the cadence goes on from there; only a frame more than one stream frame ahead of the first refresh it
could make (a burst, or the host's clock running ahead) takes the refresh of the frame still waiting, so the delay never
grows past one frame. This replaces the 80 % rule. A simulation of 3000 frames of a 60 FPS stream whose phase sweeps
across the latch, uniform jitter, latch 0.6 of a refresh before it (a one-off run of `RefreshRelease`;
`RefreshReleaseTest` keeps the properties: nothing dropped, an even cadence, at most a frame of extra wait):

| Display, jitter | 1.7.0 dropped | 1.7.0 uneven steps | Now dropped | Now uneven steps | Mean wait 1.7.0 → now |
|---|---|---|---|---|---|
| 60 Hz, ±2 ms | 4.3 % | 4.5 % | 0 | 0 | 18.2 → 20.0 ms |
| 60 Hz, ±4 ms | 8.2 % | 9.0 % | 0 | 0 | 18.2 → 21.8 ms |
| 90 Hz, ±2 ms | 6.5 % | 39.6 % | 0 | 49.9 % (the steady 1-2 pattern) | 17.1 → 16.8 ms |
| 120 Hz, ±2 ms | 0 | 8.0 % | 0 | 0 | 9.8 → 10.9 ms |
| 120 Hz, ±4 ms | 0 | 14.9 % | 0 | 0.1 % | 10.5 → 12.8 ms |
| 144 Hz, ±4 ms | 0 | 39.4 % | 0 | 40 % (the steady 2-3 pattern) | 8.1 → 12.7 ms |

The wait is from release to the refresh, latch margin included. Not verified on a device yet: the Odin A/B
(`ab_pacing new` before and after) and the reporter's Y700.

The refresh grid comes from a Choreographer frame callback on the "Video - Choreographer" thread: the callback's
hardware vsync plus a period is the next refresh, the display's presentation deadline before it is its latch deadline
(`RefreshRelease`, `PhaseLockDriver.legacyPresentationNs`). The callback only publishes the grid and takes part in codec
recovery; flushes, recovery and output-surface changes forget the waiting frame. The upscaler path already drew the
newest frame with V-Sync off (`FrameQueue`, `eglSwapInterval(0)`), so the Linux change of switching V-Sync off has no
Android counterpart.

### The rate a console's frames arrive at

A console is asked for 30 or 60 frames a second, and a 30 fps game may still arrive as 30 (measured: 29.6 to 29.9) under a
setting of 60. Paced as 60, every such frame is late for Balanced, which loses its slack against jitter, and Fast V-Sync
never locks. On a console's stream both therefore pace by the rate that arrives (`ArrivalRate`, switched on by
`VideoDecoderRenderer.followArrivalRate`); a PC's stream has no such estimate and paces by its setting.

- The estimate is 30 or 60, nothing else, and starts as the setting. It counts the frames in windows of half a second,
  from arrival to arrival, by the time each frame was complete.
- **Down to 30** after 20 windows (10 s) of 27 to 33 frames a second. Fewer frames (a stall, a loading screen) count for
  nothing, a window of 33 to 45 takes two counted ones back, one above 45 all of them. No frame for a second starts the
  count anew.
- **Up to 60** after two windows in a row above 36. It is quicker because pacing 60 frames as 30 drops every second one,
  while pacing 30 as 60 only loses the slack. A game that runs at 40 to 50 is paced as 60 for the same reason.
- Every change is one line in the log: `Pacing: frames arrive at 29.8 fps, paced as 30 instead of 60`.
- The decode thread writes it, the renderer thread reads one volatile number: no lock, nothing allocated per frame.

Who reads the stream's frame rate, and whether it follows:

| Reader | Follows | Why |
|---|---|---|
| Balanced's step (`releaseAtRefresh`, `RefreshRelease`) | Yes | The next frame's refresh is one stream frame after the last |
| Fast V-Sync's target (`NanoPacer.updatePacingMode`) | Yes | It locks only when frames come at the target |
| Judder in the statistics (`statsJudder`), stalls of the A/B (`AbRecorder.streamRate`) | Yes | At 30 under 60 every frame counted as a missed one, every second as a stall |
| Lowest latency, Smoothest video | No | They read no frame rate |
| Balanced before #173 (`doFrame`, the A/B's `legacy` run) | No | It stays what it is compared with |
| DELOS Tide | No | It measures the game's interval itself ([FRAME_GENERATION.md](FRAME_GENERATION.md)) |
| `Surface.setFrameRate`, with and without VRR, and Tide's multiple of it | No | The setting is a whole multiple of what arrives, so no picture is uneven, and a change in the stream could make a display switch its mode |
| The decoder's format and limits (`KEY_FRAME_RATE`, `DecoderFallback`) | No | They are the most the decoder must bear; a change needs a new decoder |
| The threads' work target (`LatencyThreads`) | No | The shorter time keeps the decoding fast |
| Pearl's bits per pixel (`PearlQuality`) | No | Counted per frame that came; the setting stands in only before the first |
| Frame budget and device benchmark (`FrameBudget`, `GpuFit`) | No | They are kept per setting |

Not verified on a stream yet: Balanced and Fast V-Sync with a 30 fps game under 60, and whether a PlayStation sends such
a game as 30 frames or as 60 with repeats (then the estimate stays at 60, which is right).

### A/B measurement

Debug builds can measure a stream in the format of the Linux engine's A/B (`AbStats.kt`, `AbFrames`): a sample every
5 s and a summary when the stream ends, as `[A/B android] …` lines in the diagnostic log and in logcat
(`adb logcat -s DelosAB`). Intent extras on `ShellActivity` arm it (`StreamAb`): on an `art://launch` link or a plain
start of the Delos UI, for every stream of that process until `ab_pacing off` or the app is stopped. Release builds
ignore them.

| Extra | Values |
|---|---|
| `ab_pacing` | `new` (the current presentation), `legacy` (the presentation before #173), `off` |
| `ab_frame_pacing` | a stored mode name (`latency`, `balanced`, `cap-fps`, `smoothness`, `fast-vsync`, `phase-lock`) for the measured streams; the stored settings are not changed |
| `ab_seconds` | the stream ends itself after N seconds (it disconnects; the game keeps running) |

Metrics (a metric that could not be measured is left out of the line, never written as 0):

| Metric | Meaning |
|---|---|
| `receivedFps`, `decodedFps`, `drawnFps` | frames from the network, out of the codec, released to the display |
| `onePercentLowFps` | the 1 % low of the presented frames with direct output, else of the releases |
| `decodeMs` | Moonlight's decode time: the decode unit's enqueue time (its presentation timestamp) until the frame left the codec |
| `handOffMs` | the `releaseOutputBuffer` call |
| `frameWaitMs`, `frameWaitP95Ms` | the frame left the codec until it was handed to the display: its release, or its render timestamp when later (Moonlight Qt's frame queue delay). The display's own latch and scan-out are not in it |
| `presentMs`, `toPresentMs`, `toPresentP95Ms` | from the hand-over, and from the codec, until the display presented the frame (the codec's frame-rendered callback; direct output only). A callback time less than 1 ms after the hand-over is the codec echoing the render timestamp, not a presentation (the Odin's figures on 2026-12-05); then the metrics are left out |
| `lossPct`, `rttMs`, `rttVarMs`, `hostMs`, `cpuPct` | network loss, round trip, host processing, the process's CPU use in % of one core |

The summary adds the duration, the samples, `drops` (lost on the network, dropped before the release and replaced in the
display) and `stalls` (windows that drew under half the stream's rate). `tools/perf/android-ab-report.sh` prints the
last summaries side by side.

## Phase lock

**Phase lock** (`frame_pacing=phase-lock`, persisted mode ID 5) precedes Fast V-Sync in the
settings, per-app settings and stream-menu lists. The default remains Latency; existing mode IDs
and stored values are unchanged. Phase lock and Fast V-Sync take precedence over Balanced LFR.
Neither choice is offered for PyroWave, whose Vulkan renderer presents each frame as soon as it is decoded. PlayStation streams do not offer Phase lock
(owner, 2026-12-05): it needs frame timing on the host, which a console has not. The PS settings leave it out
(`PsPrefs.FRAME_PACING`), a stored Phase lock is reset to the default, Lowest latency (`PsPrefs.migratePacing`), and a debug
A/B Phase lock streams with Lowest latency (`PsPrefs.framePacing`).

`PhaseLockPacer` is an allocation-free timing model, not a codec or presentation implementation.
Its consumer supplies monotonic presentation and CPU deadlines, the refresh period, measured
remaining rendering work and the expected arrival time of the next decoded frame. The latest
safe drawing time is the earlier deadline minus rendering work and a 0.5 ms guard, capped before
the next callback. Unknown rendering work permits drawing an available frame immediately, but
never parking for an unmeasured budget. An expired budget is not clamped forward to the current time.

For a new refresh, an available frame yields `DRAW`; otherwise a predicted arrival within that
budget yields `PARK`. A frame arriving by the parked deadline can still join that refresh. A late
arrival or deadline expiry yields `EXPIRE`, never a submission into the expired refresh. Duplicate
callbacks cannot submit twice to the same target. Reset clears the timing epoch and counters.
The caller retains ownership of its newest decoded buffer and decides whether to keep it for
the next refresh; `EXPIRE` does not itself discard a buffer.

### Runtime wiring

`MediaCodecDecoderRenderer` drives the model through `PhaseLockDriver`, whose monitor is the
phase-lock state lock: every call holds it for a few assignments and never touches a codec,
Surface or EGL object.

- **Choreographer thread** ("Video - Choreographer", also Balanced's): on Android 13+ a
  `VsyncCallback` reads the frame timelines and publishes the earliest one whose deadline still
  leaves the work budget, the guard and 0.5 ms of wake-up slack (the preferred one when none
  does). Older versions use the frame callback: hardware vsync (frame time minus the app vsync
  offset) plus a period as the presentation, and the display's presentation deadline before it
  as the CPU deadline. The period is the display's refresh rate. It then unparks the renderer
  thread and takes part in codec recovery like Balanced's callback.
- **Renderer thread** owns every output buffer. Each step drains the ready outputs (the newest is
  held, older ones are released unrendered and counted as drops), asks the driver for a decision,
  then acts outside the lock: `DRAW` releases the held buffer with `releaseOutputBuffer(index,
  target − period/2)` (SurfaceFlinger shows a buffer at the first refresh whose expected present
  is not before its timestamp, so half a period pins it to the target refresh); a parked refresh
  waits in `dequeueOutputBuffer` until the latest drawing time; a held frame waiting for the next
  refresh parks the thread until the Choreographer thread unparks it; with neither, the codec is
  waited on as in the other modes. `EXPIRE` keeps the held buffer for the next refresh; after two
  expiries in a row it is released at once ("forced"), so a wake-up that is systematically late
  cannot freeze the picture.
- **Inputs**: the work budget is a slowly decaying peak of the measured time from the frame (or
  the wake-up for its refresh) to the return of the release, plus the DELOS output's frame-to-swap time, at
  most half a period; the expected arrival is the decoder output cadence (smoothed interval,
  stalls ignored, unknown after two silent intervals).
- **DELOS output**: the codec's release timestamp becomes the SurfaceTexture timestamp; with Phase lock the
  SDR swap passes it to `eglPresentationTimeANDROID` (now if already due or more than 100 ms
  ahead). The HDR SurfaceControl output presents as soon as the GL thread is done.
- **Reset**: codec flush/restart/reset (the held buffer is forgotten while the renderer thread is
  quiesced) and every output-surface change of the stream arrival.

### Measuring against Fast V-Sync

Debug builds (or the performance overlay) log one `DelosPacing` line a second in both Fast V-Sync
and Phase lock (`adb logcat -s DelosPacing DelosLatency`): released and dropped frames; with
direct output also presented frames (the codec's frame-rendered callback), repeated refreshes
(elapsed refreshes minus presented frames), late frames (presented more than half a refresh after
their target; Fast V-Sync's target is Nano Pacer's), unshown frames (released but replaced before
the display), the presentation offset to the target, submit-to-present and decoder-to-present
times. With the DELOS output the presentation figures come from `DelosLatency` (`avail->present`). Phase lock
adds its decisions per second (draws, parks, expires, skipped and forced refreshes) and the work
budget. Decision counters are not measured panel presentations.

The pure fake-clock tests cover the model, the driver's decision order, timeline choice, budget,
cadence, forced release and the statistics. Device acceptance requires comparable Fast V-Sync and
Phase lock runs on the Odin: identical stream/display rates and SGSR settings, after warm-up. No
latency advantage is established by the tests alone.

## Fast V-Sync and asynchronous decoding

**Fast V-Sync (Nano Pacer)** is a separate `frame_pacing` choice; the existing default remains Latency.
It estimates a stable cadence at the lower of stream/display rate, handles fractional display rates,
maps PTS to monotonic time and drains stale output while waiting. Delos bounds the final spin to
100 microseconds and makes the wait interruptible. Existing Balanced/LFR/Cap FPS/Smoothness/Warp paths
remain separate; Fast V-Sync takes precedence over the optional Balanced LFR switch. A frame that
arrives a full period or more late is presented at once instead of waiting another period.

**Presentation times.** On Android the timestamp a frame enters MediaCodec with, which Nano Pacer maps to monotonic time,
is the frame's local completion time on this device's monotonic clock for both sources: delos-common-c's `enqueueTimeUs`
(`PltGetMicroseconds()` when the reassembled frame is queued, `VideoDepacketizer.c`) for a PC, `PsConnection`'s
`completeUs` (`System.nanoTime() / 1000` when the reassembled frame is queued) for a console
(`MediaCodecDecoderRenderer.submitDecodeUnit` adds one fixed base to both). Neither carries the host's capture clock,
so the network's jitter is in both and Nano Pacer absorbs it the same way: it locks only on a steady 1:1 cadence of
decoder output (smoothed interval within 15 % of the target, 10 % at 90 Hz and above), keeps each target at least a
period after the previous one and slews the PTS-to-clock mapping slowly. A console stream whose cadence is not steady
(loss, a reconnect) leaves the pacer unlocked, and its frames are released at once as in Lowest latency. Its target follows
the rate that arrives ([above](#the-rate-a-consoles-frames-arrive-at)). Fast V-Sync
therefore stays available for PlayStation streams; it has not been measured in a console stream (no `DelosPacing`
record of one).

**Ultra-low-latency decoding** (`checkbox_ultra_low_latency`) adds the chip's own options to Android's `low-latency`. Snapdragon
devices from Android 13 on always decode with them and have no row for it (`MediaCodecHelper.alwaysUltraLowLatency`); if the decoder
refuses them, the next configuration without them is tried. Measured on an AYN Odin 2, HEVC 1080p at 120 fps, two runs each: decoding
4.2 to 2.0 ms at the median, 6.4 to 4.2 at the 99th percentile, the time from there to the display unchanged. Other chips keep the row,
off by default: their options are not measured.

Decode time in the statistics is stamped when a frame leaves the codec, before any pacer wait, so it does not include
time spent pacing. The client time of the total latency ends when the frame's release call returns, so a wait in the app
before the release counts and a render timestamp's wait in the display does not ([STREAM_MENU.md](gui/STREAM_MENU.md)).
The 1% low FPS is measured when frames are handed to the display (after `releaseOutputBuffer`), so it reflects
submission cadence, not the panel's presentation times.

**Asynchronous decoding** is an opt-in Stream setting. MediaCodec callbacks feed bounded input/output
queues instead of polling the codec. The existing submit/render/recovery threads consume those queues.
Generation guards and a closed acceptance gate prevent old indices crossing flush/reset/restart.
Flush resumes callbacks with `start()`, as required by MediaCodec; stop/reset/release detach callbacks.
Callback errors are handed to the render loop's recovery handling rather than swallowed or handled
by blocking the callback thread. Decode timestamp bookkeeping is synchronized between submit/output.
The output queue holds 32 frames, above any codec's own buffer count, so the codec's buffer pool is the
backpressure as in synchronous decoding. If the renderer stalls long enough to fill it (or the input
queue), the dropped output frame or left-out input index is counted and logged, not silent.

Both are MediaCodec features (H.264, HEVC, AV1); PyroWave decodes in its own Vulkan renderer.
These settings also participate in the per-app profile/launch snapshot mechanism.

The callback adapter and pacer are adapted from SicarioGaming/Starwire at
`87624983e78782ac6346c0f7369f68f39dfe1082` (GPL-3.0), which credits **derflacco / Artemide** for the
original async decoding and Nano Pacer. Reference flush-order regression tests retain that provenance.

## PyroWave diagnostics

PyroWave decodes and presents on moonlight-common-c's video receive thread, so a slow GPU frame also
stops the UDP socket from being read. The overlay's "Latency" is only the control-channel round trip and
"Lost frames" counts whole frames, so neither shows this. The full statistics panel (not the compact line)
therefore has a **Backlog** section for PyroWave, averaged over one-second windows:

- **Stall (recv thread) avg/max**: time spent inside one frame's submit call, i.e. how long the socket
  was not read. Several times the frame interval (8 ms at 120 FPS) means the kernel buffer can overflow.
- **Frame age at submit avg/max**: time since the frame's first packet arrived when the renderer starts on
  it. Growing values mean frames queue up behind a slow previous frame.
- **Receive to present avg/max**: the same age once the frame has been handed to the presentation queue.
- **Partial frames /s**: frames that arrived with missing packets (zero-filled). **Skipped /s**: frames
  the renderer dropped.

Reading it: high or growing stall and frame age = receiver/GPU backlog (lower bitrate or chroma
resolution, or a faster renderer); partial frames with a low stall = packets lost on the air or in the
network. In debug builds the same numbers, plus received KB/s, bitrate, chroma mode and the per-stage
waits (previous frame, swapchain image, submit+present), are logged once a second under the logcat tag
`DelosPyroDiag`, with a `start:` line (bitrate, chroma requested/negotiated, directSubmit, capability) and
the swapchain image count, present mode and pre-transform when it is created (with the present modes the surface
offers), and in the `present=` / `images=` / `preTransform=` part of the per-second line. The UDP receive buffer is set and
checked inside moonlight-common-c, which logs a warning only when the kernel clamps it; Delos reads the
grant back itself (see [Receive buffer and UDP drops](#receive-buffer-and-udp-drops)). Suggested A/B: 4:2:0 at
225 Mbps, 4:4:4 at 225, 4:4:4 at 270, and 4:4:4 at 150.

## Stream thread scheduling and performance hints (#75)

Thread scheduling is always on while a stream runs and has no setting; the decision is recorded in
[Evidence (2026-11-07): decisions](#evidence-2026-11-07-decisions). It changes where and how urgently the stream's
threads run, not what they do. The code is `LatencyThreads.java` and `latency_threads.c`; the shared core also raises its own
threads when they start (`ThreadProc` in `Platform.c`), for the platforms without that code.

### Thread priority

| Thread | Role | How it is found | Priority |
|---|---|---|---|
| `VideoRecv` | The video receive thread; for PyroWave it also decodes and presents | It is raised from its first decode-unit callback. For decoders that are not direct-submit, `VideoDec` is the thread that calls back, so `VideoRecv` is found by its thread name | nice -8 (`THREAD_PRIORITY_URGENT_DISPLAY`), the priority the MediaCodec render thread uses |
| `VideoRecv`, `VideoDec`, `InputSend`, `ControlRecv`, `ReqIdrFrame`, `InvRefFrames` | The core's receive, decode, input and recovery threads | They raise themselves when they start | nice -8, the same value; silently unchanged where the system refuses (a desktop Linux user without the right to lower nice) |
| `AudioRecv`, `AudioDec` | The core's audio threads | The same | nice -16 (`THREAD_PRIORITY_AUDIO`) |
| `InputSend`, `ControlRecv` | Threads that never call into Delos; without the raise they run at nice 0 | By their thread names (`/proc/self/task/*/comm`) when the connection has started | Raised the same way, to nice -8 |

### Big cores

1. Threads announce themselves with `LatencyThreads.register(tid)`: the receive thread, the MediaCodec
   `Video - Renderer` thread, the `CodecAsync` callback thread and the `Video - DELOS output` GL thread.
2. Each registered thread gets a `sched_setaffinity` mask of the high-capacity cores: every core with at least 60 %
   of the biggest core's `cpu_capacity` (the gold and prime cores of a Snapdragon 8 Gen 2).
3. The kernel still picks the core inside the mask. Nothing is pinned to the little cores.
4. Placement is skipped when any capacity value is unreadable, all cores are alike, or fewer than two cores qualify.
5. The capacities and the mask are logged once per process (`Delos latency threads: cpu_capacity [...]`).

### Performance hint session (ADPF, Android 12+)

| Property | Value |
|---|---|
| Session | One `PerformanceHintManager` session covers the registered threads |
| Target work duration | 0.6 x the frame period (5.0 ms at 120 FPS) |
| Lifetime | Only from the decoder's start to its stop or pause |
| Reported work | The receive thread's time per decode unit, as the mean of four frames. It is measured natively around the submit callback, so MediaCodec and PyroWave are both covered |
| Late registration | A session takes its threads at creation, so it is re-created when a thread registers later (a codec reset starting a new `CodecAsync` or DELOS output thread) |
| No support or an API failure | Logged once; the stream goes on without the session |
| Frame rate | The stream's frame rate is fixed for a connection. `LatencyThreads.setFrameRate` moves the target if a live change is ever added |

`setSustainedPerformanceMode` is deliberately not used: it caps clocks.

### Receive buffer and UDP drops

This part is evidence only: it changes nothing in the stream.

1. On the first frame the receive thread logs the receive buffer of every UDP socket of the process to
   `DelosPyroDiag`. The video socket is the largest.
2. The kernel reports twice the granted size, so about 5800 KB (23000 KB for PyroWave) is a full grant. Less means
   the kernel clamped the request.
3. moonlight-common-c does not expose the socket's descriptor, hence the scan of every socket.
4. Debug builds also read `/proc/net/snmp` once a second and log increases of `RcvbufErrors` (kernel buffer full)
   and `InErrors` to `DelosPyroDiag`. The counters cover the whole system, not only Delos.
5. Android may deny apps that file; one log line then says so.

### Cost

Higher and steadier CPU clocks for the stream's threads: more battery use and heat than without the scheduling,
most visible on a long 120 FPS session. The whole path is per stream, so nothing runs in the menus. If the device
throttles, the hint is a request, not a guarantee. The device procedure is in
[Thread scheduling device procedure](#thread-scheduling-device-procedure).

### Not implemented

| Candidate | Reason |
|---|---|
| `recvmmsg` batching of the UDP reads | It needs changes inside moonlight-common-c's receive loop (the fork). The saving (0.2-0.7 ms per frame) is only a guess until a trace shows per-packet syscall cost |
| Splitting receive from decode for PyroWave | A structural change to the single-threaded reassembly queue. It only avoids loss when a decode exceeds a frame interval, which the stall numbers must show first |
| The input path (1 ms mouse batching, reliable controller packets) | Protocol behavior, host-gated. For a handheld with its own controller the path is already short. Only the priority of `InputSend` and `ControlRecv` is raised |
| Socket marking (DSCP on the video socket) | It lives inside moonlight-common-c, and the downlink class is decided by the host's marking. Only the receive buffer and the drop counters are observable |

## PyroWave link guidance (#18)

PyroWave needs hundreds of Mbps and degrades into blur, not stalls, when the link falls short, so Delos tells the
user what the link carries instead of guessing.

| Part | Codecs |
|---|---|
| **Test link** and the recommendation | **Every codec** (H.264, HEVC, AV1, automatic and PyroWave): the probe measures the network, not the codec |
| The passive in-stream hint and the Link statistics block | PyroWave only (see [Passive hint (PyroWave only)](#passive-hint-pyrowave-only)) |

Everything is recommendation only. Delos never changes the bitrate setting by itself and never sends
`pyrowavePaceMbps` or `pyrowaveLinkMbps` to the host (no JNI plumbing exists for them). The code is
`app/src/main/java/com/limelight/shell/link/` (pure logic and the probe client) and the rows in
`shell/screens/LinkGuidanceRows.kt`.

### Link guidance shown to the user

| No. | Part | Where | Behavior |
|---|---|---|---|
| 1 | **Test link** | Settings, Stream tab, under the bitrate row | An active UDP probe against the PC. It runs only when the user presses it, never automatically and never during a stream: the host refuses probes while a stream session exists, answering HTTP 400 "Stop streaming before testing bandwidth". A cancellable portal says what is being tested ("Testing 250 Mbps · stay on Wi-Fi · B cancels") |
| 2 | **Recommended bitrate with a one-line reason** | Settings bitrate row, per-app bitrate row, stream menu Bitrate page | `Recommended: 225 Mbps · link carries up to 665 Mbps` (both numbers when the link has headroom). The help panel says it in one sentence: "Tested yesterday on Wi-Fi: carries up to 665 Mbps; 225 Mbps is enough for 1080p60 PyroWave 4:2:0.". Settings also offers **Use recommended bitrate**, which fills the bitrate on the user's press. The stream menu's row fills the slider on A and still needs Apply |
| 3 | **Passive in-stream hint** | The same row as the recommendation | A rolling ~5 s window of the renderer's own counters. When the link drops frames the recommendation becomes `Recommended: 135 Mbps · drops frames at 225 Mbps` and the help line says so |
| 4 | **Link block** | The full statistics panel | Received rate against the target bitrate, partial and lost frames per second, and a one-line verdict |

### The probe

The source of truth is Vibepollo `docs/pyrowave-protocol.md` ("Negotiation", "FEC-inclusive recommendations and UDP
calibration") and the host source (`src/pyrowave_udp_probe.h`, `nvhttp.cpp::getPyroWaveUdpProbe`). The conversion
is a port of `pyrowavebandwidth.h` (Nonary/moonlight-qt, identical in Vibepollo).

#### Host support

A paired HTTPS `/serverinfo` carries the fields below. `PyroWaveHostInfo` parses them on every poll into
`ComputerDetails.pyroWave`; the test re-reads `/serverinfo` fresh.

| Field | Status | Note |
|---|---|---|
| `PyroWaveUdpProbeVersion=1` | required | |
| `PyroWaveWireBudgetVersion=1` | required | |
| `PyroWaveCriticalFecPercentage` | required | 0..255 |
| `PyroWaveMinParityShards` | required | |
| `PyroWaveUdpHandshakeVersion=1` | optional | Selects the handshake |
| `PyroWaveHostLinkMbps` | read | The host's routed wired transmit speed, 0 for Wi-Fi/unknown. It is read as a ceiling |
| `PyroWaveBandwidthProbeBytes` | parsed | Only the legacy HTTPS download probe uses it, which Delos does not run |

A PC without the fields, or with a newer protocol version than this Delos knows, gets a sentence instead of a test
("This PC's Vibepollo cannot test the link yet. Update it."). The static recommendation is still shown.

#### Request

`GET /pyrowave-udp-probe?kbps=<5000..3000000>&port=<receiver port>&packetsize=1392&token=<32 lowercase
hex>&handshake=1` goes over the existing pinned, client-certificate HTTPS connection to the PC's address.

| Element | Value |
|---|---|
| Address | Resolved once, IPv4 preferred. The UDP receiver and the HTTPS peer use the same address |
| Token | Fresh per probe (16 random bytes) |
| Packet size | 1392, the streaming packet size |

#### Handshake

1. The host binds its UDP sender, sends a 32-byte token warm-up, flushes the HTTP headers with
   `X-PyroWave-Udp-Port`, and keeps the XML body pending.
2. Delos sends the 32-byte token from its receiving socket to that port every 100 ms until the first measured packet
   arrives. The host waits at most 1500 ms.
3. A host failure after the headers arrives as XML with `status_code=500`. A message containing "handshake" is
   reported as blocked UDP.
4. Hosts without handshake support get the legacy probe: no `handshake` parameter, and the source is checked by
   address only.

#### Probe packets

| Element | Value |
|---|---|
| Duration | Two seconds, paced in 1 ms groups |
| Wire charge of every packet | `packetsize + 134` wire bytes |
| UDP payload | `packetsize + 48`: ASCII token (bytes 0-31), big-endian sequence (32-35), filler |
| Response XML | `expected`, `sent`, `elapsedMs` |
| Accepted answer | `expected` must equal `kbps * 2000 / (8 * (packetsize + 134))` (integer division); otherwise the answer is rejected |
| Datagrams that count | Only exact-size datagrams from the PC (and, with the handshake, from the announced port) that start with the token. Duplicates and foreign packets never raise delivery |
| Wait after the response | 100 ms for late packets |

#### Scoring

`scoreProbe` scores one probe.

1. Arrival times come from `System.nanoTime()`, stamped right after `receive()` returns on a dedicated thread at
   `THREAD_PRIORITY_URGENT_AUDIO`. The Android socket has no kernel timestamps.
2. Delay is relative: transit = arrival less the packet's slot `ceil((seq + 1) * 2000 / expected) - 1` ms, so the
   clocks' offset cancels.
3. The rules are the **reference client's** (`pyrowavelinkpolicy.h`, `capacityQualified()`), not the stricter
   numbers in the host document (see
   [Where Delos follows the reference client, not the host document](#where-delos-follows-the-reference-client-not-the-host-document)).
4. Unsent packets count as lost.

A probe passes when every rule of the table holds.

| Rule | Limit |
|---|---|
| Packets the host sent | At least 98 % of the planned packets, and not more |
| Aggregate loss | < 2 % |
| Loss in each of the 20 sequence windows (100 ms) | < 5 % |
| Delay growth (mean transit of the last window less the first) | <= 2 ms |
| The host's `elapsedMs` | Within 2 % of 2000 |

**p99 transit variation above 4 ms is only a warning** ("Stable, a little jitter", shown in the success toast); it
never fails a probe.

#### Receiver

1. The receive loop allocates nothing, logs nothing and takes no locks: buffer, packet and the score array exist
   before the first datagram.
2. The receive buffer is requested at 8 MiB. The granted size is recorded, and logged in debug builds.
3. Scoring runs after the loop.
4. The loop's busiest datagram handling time and the granted buffer let a loss failure be attributed to this device
   ("This device could not receive 450 Mbps that fast"). That happens when the granted buffer is under 2 MiB or
   one datagram kept the loop busy for over 5 ms.

#### Debug log

Debug builds log one line per probe under the tag `DelosLinkTest`: rate, expected, sent, received, granted rcvbuf,
loss, worst 100 ms window, p99, growth, host elapsed, longest loop stall, authenticated packets, and PASS or FAIL
with the rule.

#### Search

`searchLink` is pure and tested with fake paths.

| Step | Rule |
|---|---|
| Start | The selected bitrate: the current bitrate setting, rounded down to 5 Mbps |
| Bounds | `PyroWaveHostLinkMbps` and 3 Gbps |
| Growth | x1.25 (rounded down to 5 Mbps) while probes pass |
| Failure | Bisect the passing/failing bracket down to 5 Mbps. A failing start bisects downwards to the 5 Mbps floor |
| Confirmation | Take 95 % of the best pass (rounded down to 5 Mbps) and measure it twice afresh |
| Failed confirmation | If either run fails, lower the rate by 20 % and test again (at most 32 attempts, down to 5 Mbps) |
| No confirmed rate | No result. The message names the last probe's real reason ("Lost 3.0% of the test packets at 450 Mbps", "This device could not receive 450 Mbps that fast", ...) and whether any rate passed once |
| Cancel (B) | Abandons everything measured |

The confirmed rate is a **total wire allowance**, the same unit as the bitrate setting.

#### Failure reasons

Every reason is readable text; no raw error is shown.

| Level | Reasons |
|---|---|
| Probe | Host too old or newer protocol, stream active, pairing denied (403), UDP blocked (no packets / handshake timeout), network error, timeout, host error, invalid result |
| Search | Host could not send fast enough, link lost packets, link too unsteady |

#### Stored result

1. The last confirmed test is stored per PC and kind of network (Wi-Fi / Ethernet / other) in the
   `delos_link_tests` preferences, with its date. An SSID needs a location permission, so the transport is the
   cheap stand-in.
2. It is shown with its age ("Tested yesterday on Wi-Fi") and only feeds the recommendation. It is never silently
   re-applied.
3. A network that was not tested shows "Not tested on Wi-Fi yet".

### Wire budget and recommendation

The host reserves the following from every wire allowance: one maximum feasible critical-FEC block (the largest
critical count with `critical + max(ceil(critical * fec / 100), minParity) <= 255` shards), packet rounding, IPv6,
encryption, Ethernet overhead and 3572 kbps for audio and control. `WireBudget` ports `pyrowavebandwidth.h`
(`maxCriticalParity`, `imageBytes`, `wireBytes`, `imageKbps`, `totalKbps`). It is only used to say how much
picture a tested budget carries ("about 102 Mbps of picture after FEC and overhead").

`recommend(...)` = `min(PyroWaveBitrate.recommendedKbps, tested wire budget, PyroWaveHostLinkMbps)`, rounded
down to 5 Mbps, never under 5 Mbps. The live drop hint can only lower it further. The bitrate setting is a total
wire allowance (Delos sends it as `configuredBitrateKbps`), as is the probe's rate, so they compare directly.

| Reason text | When |
|---|---|
| `not tested on this link` | No test on this link |
| `link carries up to N Mbps` | The link has headroom |
| `link carries N Mbps` | The link does not carry enough |
| `the PC's link is N Mbps` | The PC's link is the limit |
| `drops frames at N Mbps` | The live drop hint |

### Link guidance for ordinary codecs (H.264, HEVC, AV1)

Host support is the same check as for PyroWave: the paired `/serverinfo` must advertise
`PyroWaveUdpProbeVersion=1`.

1. The host source shows that the probe handler itself (`getPyroWaveUdpProbe`) asks for nothing but a paired client
   and no running stream, and for no PyroWave setting.
2. The `/serverinfo` fields are only written when the host's PyroWave encoder works on its capture adapter. A host
   without PyroWave support therefore does not advertise the probe, and Delos does not try it.
3. A host that does not advertise gets "cannot test the link yet" and, for an ordinary codec, no extra row at all.
4. The stored result is a wire budget, independent of the codec, so one test serves every codec.

The recommendation for an ordinary codec is `min(useful maximum, 65 % of the tested budget, 65 % of the PC's link)`,
never below 5 Mbps. With no test it is the app's own default bitrate (Moonlight's table: 20 Mbps at 1080p60, 40 at
1440p60, 80 at 4K60, shown as before). The constants are in `LinkPolicy` (**judgment, not measurement; verify on
the Odin**):

| Constant | Value | Reasoning |
|---|---|---|
| `ORDINARY_BUDGET_SHARE` | 0.65 | The test is a clean 2 s burst. A live stream adds FEC (Sunshine default 20 %, configurable higher), audio and control, and its rate control overshoots on scene cuts and keyframes; the 5 % confirmation margin is already in the tested budget. |
| `H264_CAP_FACTOR` | 3.0 x default | 60 Mbps at 1080p60: H.264 needs about half as much again as HEVC/AV1 for the same picture; the quality knee is around 40-60 Mbps. |
| `HEVC_CAP_FACTOR`, `AV1_CAP_FACTOR` | 2.0 x default | 40 Mbps at 1080p60, 80 at 1440p60. Automatic assumes this middle value. |
| `ORDINARY_MAX_KBPS` | 150 Mbps | The knee at 4K60 is about 100-160 Mbps, and hardware decoders (H.264 level 5.2, common HEVC profiles) top out near it. |

| Example | Recommended | Why | Reason text |
|---|---|---|---|
| HEVC 1080p60 on a link that carries up to 665 Mbps | 40 Mbps | The knee, not 65 % of the link | `link carries up to 665 Mbps` |
| H.264 on a link that carries 80 Mbps | 50 Mbps | 65 % of 80, below the 60 Mbps useful maximum | `link carries 80 Mbps` |

The stream menu shows the row for an ordinary codec only when a test exists (testing is done in Settings, before
connecting). Settings shows it when the PC can test or a result exists.

### Passive hint (PyroWave only)

Ordinary codecs show neither this hint nor the Link block: their loss counters are not equivalent.

| Codec | What its loss counters count |
|---|---|
| Ordinary codecs | The RTP queue repairs loss with FEC and recovers with IDR or reference invalidation. The frame-loss figure counts only frames dropped after all that |
| PyroWave | Partial and lost frames count every frame that arrived damaged |

A threshold calibrated on one would be meaningless on the other, so the hint stays PyroWave-only until it is
measured for the others.

Every second the PyroWave stats thread feeds `LinkMonitor` (also with the overlay off): frames, partial, lost
and skipped frames and the app's received rate, with the bitrate in force. The verdict covers the trailing
samples at the current bitrate (a bitrate change starts a fresh reading), at least 3 s and about 5 s:

| Reading | Verdict |
|---|---|
| (partial + lost) / frames >= 2 % | **Link drops frames at N Mbps, try M** (M = N less `clamp(4 x share, 10 %, 40 %)`, rounded down to 5 Mbps) |
| skipped / frames >= 2 % without the above | Device skips frames; the link is fine (no bitrate advice: it is not the network) |
| otherwise | Link keeps up |

The thresholds are named constants in `LinkPolicy` and are **not yet calibrated**; they are Delos's own
(`HINT_DROP_SHARE`, `HINT_CUT_PER_SHARE`, `HINT_MIN_CUT`, `HINT_MAX_CUT`, window and minimum seconds). The
received rate is `TrafficStats` of the whole app (video, audio, control and HTTP together), the same source as
the Bandwidth row but rx only; there is no video-only byte counter in Java. Expect it to read a few Mbps high.

### Reading the link guidance

| Observation | Meaning or action |
|---|---|
| Tested well above the format's need and no drops | Leave the bitrate alone |
| "link tested at 180 Mbps" under a 225 Mbps guide | The format will lose detail on this link. Use recommended bitrate, or lower the resolution or FPS for the full picture |
| Drops in the stream but a good test | The radio changed (distance, interference, roaming) or the device is the limit. Look at the Backlog block (stall and frame age) and at "Device skips frames" |
| Any test result | It is a snapshot of a 2-second burst on a Wi-Fi that swings with RSSI, roaming and power save. Repeat it before concluding anything, and expect variance of a few tens of Mbps |
| What the test proves | It measures UDP delivery only. It does not prove sustained smoothness, host encoding speed, frame-burst delivery or decoder load |

### Where Delos follows the reference client, not the host document

The reference client is Nonary's moonlight-qt (`pyrowavelinkpolicy.h`).

| Rule | Host document | Reference client | Delos |
|---|---|---|---|
| Aggregate loss | 0.1 %, a failure | loss < 2 % | The reference |
| Loss per window | 1 % per window, a failure | any 100 ms window < 5 % | The reference |
| Planned packets sent | all | at least 98 % of planned packets sent | The reference |
| p99 | p99 <= 4 ms, a failure | p99 > 4 ms is a warning only | The reference |
| Delay growth | delay growth <= 2 ms, a failure | delay growth <= 2 ms | The reference, kept as written: delay growth stays a failure (it detects a queue building up) |
| Start of the search | - | A ceiling bounded by the quality need | The selected bitrate (the bitrate setting) |

The device observation behind the choice of the reference rules is in
[Device checks (date not recorded)](#device-checks-date-not-recorded).

### Points the host documents leave open

| Point | What Delos does |
|---|---|
| The documents do not say how the wire allowance relates to the author's *image* recommendation in the bitrate setting | Delos treats the setting and the probe as the same wire unit and compares `recommendedKbps` directly (as the app's default bitrate already does). The FEC-inclusive conversion is therefore informational |
| "All planned packets sent": the host document says all, the reference accepts 98 % | Delos uses 98 % |
| The host's stream-active refusal is an HTTP 400 with the text "Stop streaming before testing bandwidth" (from the host source, not the document) | Delos matches the word "streaming". A probe running concurrently from another client gets the same answer |
| `PyroWaveCriticalFecPercentage` is documented 0..255 (the reference client accepts 0..100) | Delos accepts 0..255 |
| The client's routed wired link speed (`pyrowaveLinkMbps`) | Deliberately not measured or sent |

No measurement run of the link test is recorded; see
[Evidence (2026-11-07): link test on the Odin](#evidence-2026-11-07-link-test-on-the-odin) and
[Not verified](#not-verified).

## Ambient mode (#174)

Fills the bars around a fitted picture with a soft background made from the same picture. Settings: `checkbox_ambient_mode`
(off), `list_ambient_style` (`blur`, `glow`), `seekbar_ambient_opacity` (5–100 %, 60), `seekbar_ambient_blur` (20–100 px of
a 1920-pixel-wide screen, 40) and `checkbox_ambient_remove_letterbox` (off, [below](#remove-letterboxing-289)), in Settings → Appearance, the PlayStation settings' Appearance tab and the stream menu's
More → Visuals ([Stream menu](gui/STREAM_MENU.md)). Only Fit has bars; Fill, Stretch, a matching aspect ratio or a zoom that
covers the screen draw nothing.

The picture goes from the decoder straight to the stream's SurfaceView, so the fill does not touch the stream's path:
`AmbientLayer` shows a transparent TextureView over the stream container only while the mode is on and the picture leaves bars,
or Remove letterboxing is on (it is clear where the picture shows, so the SurfaceView's picture is seen through it, and later
overlays such as the statistics and on-screen controls stay above it), and `AmbientRenderer` copies the picture with
`PixelCopy` from the stream's surface, at most every 33 ms and one copy at a time, on its own thread with GLES 3.0:

| Style | What is drawn |
|---|---|
| Blur | The whole picture copied at the size where its part that covers the screen and the margin (twice the blur plus 40 px) is 1/12 of the screen; a two-pass Gaussian (standard deviation = the blur value); drawn into the bars with `saturate(1.15)` and the opacity |
| Glow | The picture at four pixels per slice along the two edges that face bars; each 2.5 % band averaged into 64 slices (top and bottom) or 36 (left and right); `AmbientGlow` smooths them (samples 300 ms, attack 150 ms, decay 700 ms, flare 120 / 600 ms, colour 250 ms; threshold `0.10 + 0.35 ×` the edge's mean luminance, contrast `min(1, 1.3 c^1.2)`, the edge's own hue and saturation at full value); a light field at 1/4 of the screen's size, one lobe per slice (reach `(bar + margin)(0.45 + 1.22 p^0.6)`, half-width `slice (1.8 + 1.4 p)`, intensity `min(1, 2.6 slice / half-width × p^0.6)`, flare and slow noise), each edge lighting only its own half, an exposure curve `1 − e^(−1.6 m)` on the brightest channel; blurred by 0.35 × the blur value, then the opacity |

A copy equal to the last one is no new frame: nothing moves while the game is paused. The rows are hidden where the stream
cannot draw the fill (`SettingsCapabilities.ambientHiddenKeys` with `DeviceFacts.ambientFill`: below Android 7.0). Limits: the
fill follows the picture about 30 times a second; an HDR picture's fill uses its 8-bit encoded values; where the picture is
presented through its own SurfaceControl layer (10-bit output of the upscaler and the arrival, PyroWave's HDR layer) the copy has
no picture and the bars stay black. Tests: `AmbientGlowTest`, `AmbientGeometryTest`, `AmbientSettingTest`, `AmbientLayerTest`.

### Remove letterboxing (#289)

Cuts off black bars a game draws inside its own picture (a film-like cutscene's letterbox, a 4:3 game's pillarbox) and fills
their place like the bars around the picture; the picture keeps its size and place. DELOS for Apple is the reference (built for
the iPad first by the owner's decision of 2026-12-13): the same `LetterboxDetector` rules and numbers, `LetterboxTrim`'s easing.
Every 100 ms (`LetterboxDetector.SAMPLE_INTERVAL_MS`) `AmbientRenderer` copies the picture twice more with `PixelCopy`: 32 pixels
wide at its on-screen height, and 32 pixels tall at its on-screen width (at most 3840). The copy's scaling samples sparse
columns and rows; each row's and column's brightest BT.709 luma is its profile. Profiles equal to the last ones are no new frame.

| Rule | Value |
|---|---|
| A bar's rows | every sample at most `BLACK_LUMA` 0.0625 (16/255 above black: compression noise) |
| Both bars of an axis | within `SYMMETRY` 1 % of each other; both cut by the thinner one |
| A real edge | a sample of at least `EDGE_LUMA` 0.15 within `EDGE_DEPTH` 2 % past each bar (a dark scene's soft edge is no bar) |
| Tells nothing | black all through (a fade), bars over `MAXIMUM_BAR` 30 %; bars under `MINIMUM_BAR` 1 % are none |
| New or thicker cut | the same measure (within `TOLERANCE` 0.4 %) for `SETTLE_SAMPLES` 10 samples in a row (a second); samples that tell nothing neither count nor break the run |
| Hysteresis | a cut part that stays at most `CONTENT_LUMA` 0.125 stays cut (noise, fades, dark scenes); brighter is picture, and the cut gives way after `RELEASE_SAMPLES` 3 samples |

`LetterboxTrim` eases the cut to each new value over `Motion.RING` (560 ms) on `Motion.Ease` (CSS `ease`) from wherever it
is, so the bars shrink away as the fill grows in and the picture grows back the same way; with reduced motion (Settings →
Appearance) it jumps. While it moves, the fill is drawn every 16 ms. `AmbientGeometry.trimmed` rounds the kept part inward to
whole pixels; a cut on the other axis than the screen's bars leaves bars on all four sides, `AmbientBars.rectangles` fills
them all and Glow lights the pair with the larger area. Blur and Glow sample the kept part only. With no bars to fill the
window is cleared once and left. Tests: `LetterboxDetectorTest`, `AmbientLayerTest`. Not verified: a stream of a letterboxed
cutscene on the Odin, and the cost of the extra copies in the `StreamPerf` lines.

DELOS for Linux draws the same fill inside its stream window's own drawing (`AmbientPass` in `linux-desktop`, reporting
`DesktopDecoders.ambientFill`): the frame being drawn is copied from either video route (a GPU slot on the window's GL, or the
CPU's 4:2:0 planes), at most every 33 ms and only when it is a new frame, with the same sizes, constants and shaders in SkSL; the
two-pass Gaussian is Skia's Gaussian of the same standard deviation. Its HDR stream window draws the fill in the presenter
(libplacebo, from the picture tone-mapped to SDR, as an SDR layer under the interface) with Android's shaders; the details are in
DELOS for Linux's graphics architecture.

## Frame generation

[DELOS Tide](FRAME_GENERATION.md) runs in the DELOS output for PC and PlayStation streams, PyroWave included
(see [Upscaler: DELOS Pearl](#upscaler-delos-pearl)). With Tide on and Upscaler Off, the stage remains as a sharpen-only
pass-through with zero sharpness. The Frame generation page saves its choice
only for the current PC stream; PlayStation saves it in `PsPrefs`. Per-app Settings can store the key.
See the linked specification for capability
checks, multipliers and limitations.

## Upscaler: DELOS Pearl

Since 2026-12-06 the upscaler is called **DELOS Pearl** (owner: the feature carries the name, like DELOS Tide; the
subtitle under the name says "Upscaler"). Its modes are **Pearl** (setting value `pearl`) and
[Sharpen only](#sharpen-only-mode). Pearl is DELOS's own edge-adaptive upscaler with a deblocking pre-pass and a
noise-gated sharpen (owner, 2026-12-11, after the MetalFX study; it replaced the FSRCNNX network Pearl ran from
2026-12-06), steered per pixel by a tiny trained network at half the stream's size that picks how strongly each part
of the picture is deblocked, smoothed, sharpened and lifted, also by the stream's measured bit rate and the upscale's
scale and its output height (the net Nacre, since 2026-12-13 Nacre 1.2, replacing `gq1`, picked in the Neural model setting; the weights are one generated file,
`assets/delos/nacre.json`, so a retrained net of the same layout replaces them without code changes); its pipeline,
constants, cost and evidence are in [PEARL.md](PEARL.md). The SGSR 1 and SGSR2-DV modes were
removed with Pearl's arrival (owner, 2026-12-06: one winning upscaler, as DELOS Tide is the one frame generator); a stored
`standard`, `high`, `temporal` or `temporal-quality` reads as Pearl. SGSR2-DV's design and measurements stay in
[SGSR2_VIDEO.md](SGSR2_VIDEO.md) as a record. The setting requires OpenGL ES 3.1; Pearl also needs float colour buffers
(OpenGL ES 3.2 or `EXT_color_buffer_half_float`) for the net.

`DelosOutput` owns its EGL context on a dedicated thread. MediaCodec renders into a SurfaceTexture;
a first pass resolves its transform/crop to a 2D image, then Pearl reconstructs and sharpens at the internal size.
SDR uses an RGBA8 intermediate and the final SurfaceView. The SurfaceView retains aspect-ratio and
input geometry, while interface/statistics/virtual-controls overlays remain outside the filter.
The surface is sized when the stream starts from the requested HDR; if the host then settles on 8-bit
video, the decoder asks `DelosStreamActivity` to give the surface its layout size before creating the output stage.

Ten-bit video uses an RGBA16F intermediate and **P010 AHardwareBuffer** output, via a child
SurfaceControl. This is required on the Odin: labeling an RGB layer as HDR is insufficient on its
display stack. The output stage's last fragment pass converts encoded RGB into limited-range BT.2020 YCbCr for
HDR (BT.709 when the host switches to SDR). Surface transactions carry the BT.2020 PQ dataspace and no
static metadata: the decoder's own output on the window carries none (the Odin's Qualcomm decoders; a
PlayStation stream has none at all), and a layer with different metadata is tone-mapped differently, a
brightness step whenever the stage comes or goes. A stage made by a live switch stores its picture in
the panel's orientation (`HdrOutputOrientation`): the output passes draw it turned and the layer
transform undoes the display's rotation. On the Odin's portrait panel a linear P010 layer that needs
rotating makes the composer set up a helper engine (IWE) first, and SurfaceFlinger composes the screen
on the GPU, with its own tone mapping, for about half a second: a brightness flash at every switch.
The stream arrival's output stays drawn unturned (its pass does not turn). The four-buffer pool honors SurfaceFlinger release fences;
when none is available it drops a frame rather than overwriting a held buffer. GPU completion is
currently synchronized with `glFinish()` before submitting the buffer; there is no CPU pixel copy.
This extra GPU synchronization must be measured on the device, not assumed free.

**Stream menu → DELOS Pearl** contains live On/Off, mode and sharpness controls. MediaCodec toggling
switches the output stage live, without a decoder reset or IDR (`OutputStageSwitch`): the stage is built
off the codec's threads, then the stage's EGL output leaves the window, `MediaCodec.setOutputSurface` moves
the codec (into the new stage's SurfaceTexture or onto the window) and the new stage's output connects last,
so the window has one producer at a time and keeps its last picture until the new output draws the next
frame; the stream picture never goes black. The replaced stage closes once the new output has shown a
picture (the new stage's first present, or the codec's first frame queued after the switch), because an
HDR stage's child layer covers the window until then; a new HDR stage clears the window under its layer
after its second picture. A failed switch falls back to the decoder reset.
PyroWave moves between the window and the stage between two frames, without resetting its decoder. Sharpness updates
presentation parameters without restarting either decoder. Live changes are session-only; initial
defaults remain in Display settings and may be overridden per game. Initialization/runtime failures
fall back to direct rendering and are exposed in the menu/logs; HDR is not silently converted to SDR.

Every change on this page is also kept, automatically: it applies live and, about 500 ms after the last change (a slider
drag or held D-pad writes once; the menu closing or the stream ending writes at once), the current upscaler on/off, mode,
sharpness and supersampling level are saved as the running app's own values (see
[PER_APP_SETTINGS.md](PER_APP_SETTINGS.md#the-stream-menu-saves-to-the-running-app)). Bitrate changes are not written.
A stream started without its launch identity writes to the profile.

PyroWave streams run the same stage (since 1.7.0): the PyroWave renderer presents its decoded frames into the stage's
SurfaceTexture (a Vulkan swapchain on `DelosOutput.getDecoderSurface()`, at the stream's size) while the upscaler or DELOS
Tide is on, and straight onto the window when both are off, so the lowest-delay path stays as it was. A live change
moves PyroWave with the same `OutputStageSwitch` (`PyroWaveRenderer.setOutput`, applied between two frames under the
renderer's frame lock; the replaced stage closes once PyroWave's first frame shows on the window, or after a second
without one). HDR reaches the stage as ten-bit RGB carrying the PQ values (the HDR10 colour space, or the BT.2020 PQ
dataspace on a plain ten-bit format), which the stage reads exactly as it reads MediaCodec's P010 frames; the stage's
own P010 layer presents it, and PyroWave's own P010 layer is used only on the window. The stage shows PyroWave's
frames as they arrive (no frame timestamp pacing) and paces only DELOS Tide's frames. A stage that fails moves PyroWave
back to the window with a live switch.
Pearl sharpens inside its own detail pass at the stream size (the Sharpness setting strengthens it). Zero adds no extra
sharpening, and Off disables reconstruction and sharpening. With Tide on, the stage stays for frame generation
as a zero-sharpness pass-through.

The statistics overlay shows the measured post-decoding processing time of the upscaler: the stage's smoothed GPU time
around a successful upscaler draw, plus, for PyroWave, its Vulkan conversion and draw timestamps. The total latency does
not add it separately: its client time already runs per frame until the stage's present of that picture returned
([STREAM_MENU.md](gui/STREAM_MENU.md)). Neither is a claim of complete input-to-photon latency.

### Sharpness

Sharpness strengthens DELOS Pearl's detail pass at the stream size, on top of Pearl's own look, for every codec: 0
keeps the net's own strengths, 100 adds 0.3 to its sharpen strength (capped at 1.4) and 0.15 to its clarity at every
pixel, linear in between ([PEARL.md](PEARL.md#sharpness)); the presentation pass
after Pearl only resamples. In Sharpen only it adds to that mode's own 50 % (`effectiveSharpness`: 50 + setting / 2).

### Sharpen only mode

Issue [#67](https://github.com/DELOS-STREAM/DELOS-android/issues/67). **Sharpen only** is the second Upscaler mode (setting value
`sharpen`, Mode row position 2) for sharpness without scaling: the internal size is the stream's resolution whatever
the supersampling level, and the only picture change is one contrast-adaptive sharpen pass using the existing
sharpness value (0 leaves the picture unchanged).
The Enabled toggle, the Mode row and Sharpness work live; the supersampling quality has no meaning in this mode, so
the stream menu hides that row and Settings disables it with "Not used by Sharpen only.". The mode is saved and
restored globally and per game like the others (`list_sgsr_quality=sharpen`);

**Algorithm.** One pass: FidelityFX CAS (contrast adaptive sharpening, AMD, MIT) on the
five-sample cross, per color channel, in the encoded domain (SDR gamma or HDR PQ code values, never linearized):

```
mn, mx = min / max of center e and its up b, left d, right f, down h
amp    = sqrt(clamp(min(mn, 1 - mx) / max(mx, 1e-4), 0, 1))   // less where the signal is near black or white
w      = -amp * 0.2 * sqrt(sharpness)                          // sharpness 0..1; 0 = off, 1 = CAS's strongest 1/5
out    = clamp((b + d + f + h) * w + e) / (1 + 4 w)           // the weights sum to 1, flat areas never change
```

CAS's own default peak is 1/6.5; the square root puts the middle of the slider (50 %) at 0.141 instead of the weak
0.1 a linear ramp would give. `SharpenOnly.java` is the CPU reference with unit tests of documented values; the
shaders evaluate the same steps and must be kept in step with it.

| Pipeline | Where | Passes per frame |
| --- | --- | --- |
| OpenGL ES (MediaCodec) | `assets/delos/sharpen_only.frag`, drawn by `DelosOutput` | the existing OES to 2D copy, then the sharpen pass straight into the window or the P010 layer |

It is GPU-only and keeps FP16 intermediates, the P010/PQ HDR output and the launch arrival pass (the arrival renders
the sharpened frame). PyroWave streams run the same pass in the same stage.

**Surface size.** Sharpen only must not enlarge anything, so the cost stays that of the stream's own pixels. SDR
MediaCodec output keeps the stream-sized SurfaceView buffers (`StreamSurfaceController.sizeStreamSurfaceForUpscaler`: a scaling mode
asks for the layout size, Sharpen only and turning the upscaler off for the stream's fixed size) and the HDR child layer is created at the
stream's size, not the display's; SurfaceFlinger scales the result to the view as it does for direct output.
PyroWave streams use the same stage at the same size. Because these sizes differ from the scaling modes', switching Mode
to or from Sharpen only (or enabling with a stored Sharpen only) rebuilds the output stage: a live stage switch like the
Enabled toggle.

**Measuring the cost.** The stage publishes what the mode costs, for every codec, for the next stream test:

- OpenGL ES: once a second, while the mode runs, one debug line under the log tag `DelosSharpen`
  (`adb logcat -s DelosSharpen`), for example
  `sharpen-only 1920x1080->1920x1080 sharpness=0.5 p010=true hdr=true timer=gpu | pass gpu avg=0.310 max=0.620 ms (n=119) | copy gpu avg=0.180 max=0.400 ms | cpu submit pass avg=0.040 max=0.200 ms copy avg=0.030 max=0.100 ms`.
  GPU time is an `EXT_disjoint_timer_query` time-elapsed query around the sharpen draw and around the OES copy that
  the direct output does not have; if the extension is missing (or a probe query errors) the line says
  `timer=cpu-submit` and only the CPU time of submitting the draws is reported. Disjoint GPU events discard the
  affected samples. The full statistics panel shows the row **Sharpen pass** (`0.31 ms avg / 0.62 max · copy 0.18 ms`,
  with `(CPU submit)` when no GPU timer exists).

The numbers are what the pass costs; they are not an input-to-photon measurement. Cost on the Odin at 1080p120,
the visual result, and the shader compile on the Adreno 740 are verified only by a stream test (issue #67).

### Native-resolution supersampling

With Pearl, a stream already matching the display uses supersampling instead of
same-resolution reconstruction. The live stream menu calls this mode **Supersampling** and offers two
levels, session-only unless saved: `1.33x` (stored value 1; the earlier label 1x is recorded in
[Evidence (2026-11-07): decisions](#evidence-2026-11-07-decisions)) reconstructs 1920x1080 into 2560x1440, while
`2x` reconstructs it into 3840x2160. A separate presentation pass reduces the internal image to the display
resolution.
The HDR path performs RGB-to-P010 conversion only after that reduction; intermediate RGB remains
FP16 and PQ-encoded, not linear-light or eight-bit SDR.

The level a stream starts with is the Display setting **Supersampling quality**
(`list_sgsr_supersampling_level`, 1 or 2, default 1; profile value with a per-app override). An unknown
stored value reads as 1.33x, and a 2x that does not fit falls back to 1.33x exactly as for the live choice.

The sizing policy tolerates a two-pixel Surface aspect-fit difference, checks the GPU texture limit,
and caps the internal target at 3840x2160. Native 4K therefore never attempts an unsafe 8K target.
Changing the level live resets only size-dependent upscaler resources, not the
network stream or decoder, for MediaCodec and PyroWave alike; a `2x` that does not fit falls back to `1.33x`. The
stream menu row shows the level in
effect, which is the request at once and `1.33x` after such a fallback, so one D-pad press moves it; it
does not wait for the renderer's next frame to apply the request. In HDR the P010 output is rebuilt
with the upscaler: the previous surface control stays on screen with its last picture until the rebuilt
output has shown its first frame, so a level or mode change holds the picture for the rebuild instead
of flashing black.

The full statistics panel reports the actual active target directly below the source resolution, for
example `Supersampled to: 2560 x 1440` or `Upscaled to: 1920 x 1080`. It reads the renderer's applied
dimensions, so a pending change or fallback is not reported as completed. On the Odin's Adreno 740,
the headless SGSR 2 temporal stage measured about 6.85 ms median / 7.39 ms p95 for 1080p-to-1440p and
10.23 ms median / 16.76 ms p95 for 1080p-to-4K. The first level is the default; the second is primarily
suited to 60 FPS streams.

The two-pass SurfaceTexture/2D approach was also reviewed against linckosz's Moonlight Android
PR #1567 (`37e7a00ce8cde55b936c9239d8e717336f55da63`); the lifecycle, live controls and P010 HDR output
here are implemented for Delos rather than copying that bridge's synchronous frame wait.

## Variable refresh rate (VRR / ARR)

Setting: Settings > Display > Variable refresh rate (`list_vrr`: Auto, On, Off; default Auto; also a per-app setting). The row
is hidden below Android 11 (API 30), where `Surface.setFrameRate()` does not exist. Most handhelds, including the AYN Odin 2,
have a fixed-refresh panel; nothing changes for them.

**What Android offers.** `Display.hasArrSupport()` (API 36, Android 16) says whether the display supports adaptive refresh
rate: the panel changes its refresh rate continuously (not in the steps of the display modes) to follow the content.
`Surface.setFrameRate(rate, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)` tells the system the frame rate
of the content, which the system uses to pick the refresh rate (on an adaptive panel, one that matches the content).

**What Delos does.** `DisplayVrr.detect` reads `hasArrSupport()` (false below API 36 and when the call throws);
`VrrMode.resolve(setting, reported)` makes VRR active (Auto: as reported; On: always; Off: never; always inactive below API 30).
When VRR is **not** active, `StreamDisplayPlanner` returns exactly the plan it returned before VRR existed (the planner tests
are the regression suite; `vrrInactiveEqualsThePlanBeforeVrr` runs a table). When it is active:

- `Plan.displayRefreshRate` (reported to the host as the client refresh rate, and the number Cap FPS pacing compares with) is
  the **peak** refresh rate of the supported modes at the chosen mode's resolution, not `min(current rate, chosen rate)`: an
  adaptive display's instantaneous rate can be low when the stream starts and rises with the content.
- `Plan.surfaceFrameRate` is the **true stream frame rate** (`Plan.pacedFrameRate`, before the warp factor) instead of the
  refresh rate of the best mode, so the system can match the content without pull-down.
- The display mode choice (`chooseMode`) is unchanged: the mode switch, the frame-rate compatibility and the change strategy are
  the same.

**What it does not do.** No change to the decoder, the pacing modes (Fast V-Sync, Balanced, Cap FPS, ...) or the host stream. The
Balanced pacing's Choreographer still ticks at the rate the system reports.

**Diagnostics.** The log line at stream start: `VRR: setting=auto, reported=true, active=true, surface frame rate=90.0,
planning rate=120.0`. Settings > About > Debug info > Displays: `Adaptive refresh rate: reported yes/no (...)` per display. The
statistics panel (compact line and full panel header) appends `VRR` after the FPS figure only while VRR is active.

**Not verified on a VRR panel.** Unit tests cover the planner, `VrrMode`, detection with a fake that
throws and settings plumbing; fixed-refresh behavior does not establish VRR hardware behavior. A measurement on a VRR
device (Android 16, panel reporting ARR) checks: (1) the log line shows `reported=true active=true` in Auto; (2) the
statistics overlay shows the `VRR` marker; (3) the frame delivery intervals (Perfetto frame timeline / `dumpsys SurfaceFlinger
--latency`) of a 90 and a 72 FPS stream are even, with no 3:2 pull-down pattern and no refresh above the stream rate it does not
need, compared with Off on the same stream; (4) a 60 FPS stream on a 120 Hz panel still reaches the panel as intended.

## Gyro smoothing (#77)

**Controls → Gamepad → Gyro smoothing** (`seekbar_gyro_smoothing`, 0..100, default 0) steadies the gyroscope before it is
sent to the host. 0 is off and the sensor path is then unchanged (the filter is never created). It acts on the gyroscope
only, never on the accelerometer, for both the external gamepad's sensors and the built-in device sensors
(`ControllerHandler.createSensorListener`). The stream menu (More → Gyro smoothing, steps of 5) changes it live and keeps it for this app as its per-app override (the profile is not written; the Settings slider sets the profile value and applies to the next stream, because Settings is not open during a stream).

**Live change and threads**: the menu writes the new strength into `PreferenceConfiguration.gyroSmoothing` (`volatile`) and
nothing else (no profile write). Each gyro sensor listener reads that field once per sample (a volatile read, never
`SharedPreferences`) and, when it differs from the filter's, calls `GyroSmoother.setStrength` on the sensor thread, which is the
only thread that ever touches the filter: no lock and no state hand-over. 0 to positive starts a fresh filter, positive to 0 is
an exact bypass (`filter` returns false and the original unfiltered code path sends the sample) and forgets the state, and a
change between positive strengths keeps the state, so there is no jump. Listeners created later (a controller that connects
mid-stream) start from the current value.

**Filter** (`binding/input/GyroSmoother.java`, pure and unit-tested): a One Euro filter per axis, one instance per sensor
listener (so per controller and per report rate; a new report rate starts a fresh filter), no allocation per sample. The
cut-off is `minCutoff + beta * |d|`, with `d` the rate of change of the angular velocity, itself low-passed at a fixed 1 Hz.
At rest and in slow aiming the cut-off stays near `minCutoff` and removes jitter; in a flick `|d|` grows, the cut-off opens
and the lag almost vanishes. It runs on the raw reading converted to deg/s (the unit the host receives, so `beta` is in Hz
per deg/s per second), before the display-rotation axis remapping, so a rotation never mixes the state of two axes. Samples
are timed with the sensor's own timestamps; the same timestamp repeats the last output, a gap above 250 ms or a timestamp
going backwards restarts the filter from the new sample.

**Mapping** (`t = slider / 100`): `minCutoff = 8 Hz * 0.025^t`, `beta = 0.02 * 0.25^t`.

| Slider | minCutoff | beta | Group delay at rest | Noise variance (rest, vs raw) | Lag of a slow 0.5 Hz, 30 deg/s sway | Lag of a 3 Hz, 300 deg/s flick | 0 to 300 deg/s in 100 ms reaches |
|---|---|---|---|---|---|---|---|
| 0 | off | off | 0 | 100 % | 0 | 0 | 300 |
| 1 | 7.71 Hz | 0.0197 | 21 ms | 10.9 % | 15 ms | 5 ms | 292 |
| 10 | 5.53 Hz | 0.0174 | 29 ms | 8.1 % | 15 ms | 5 ms | 291 |
| 25 | 3.18 Hz | 0.0141 | 50 ms | 4.9 % | 20 ms | 5 ms | 289 |
| 50 | 1.26 Hz | 0.0100 | 126 ms | 2.1 % | 30 ms | 10 ms | 286 |
| 75 | 0.50 Hz | 0.0071 | 316 ms | 1.0 % | 35 ms | 10 ms | 283 |
| 100 | 0.20 Hz | 0.0050 | 796 ms | 0.47 % | 45 ms | 10 ms | 278 |

Numbers come from `GyroSmootherTest` (200 Hz samples, white noise of 0.5 deg/s sigma, lag resolution 5 ms): the group delay
at rest is `1 / (2 pi minCutoff)`, which only matters for the first moments after a still hand starts to move; the
latency a player feels is the sway and flick columns. These are filter numbers, not measured input-to-photon latency.
Not verified without a real game on a handheld: how it feels in a game, and whether the host (Steam Input, emulators) already
smooths the data, which would make 0 the right choice.

## Network, input and audio delay

What the shared core and the audio output do about delay that builds up on the way. All of it is always on; none has a
setting.

| Mechanism | What it does | Code |
|---|---|---|
| Early loss reports (speculative reference frame invalidation) | A frame that has lost more packets than its parity repairs is reported from its own packets, not when the next frame starts (about one frame earlier). A packet that was only late turns this off for 30 s (upstream: 300 s); disorder in the first 30 frames, which most streams have, does not count | `RtpVideoQueue.c`, `tools/rtp_video_stats_test.sh` in the core |
| Unreliable input is not thinned out | ENet drops unreliable packets (motion, analog and pen samples) while the round trip time rises. On Sunshine hosts its throttle is told not to go down | `ControlStream.c` |
| Catching up after a stall | Playback and network run at the same speed, so the sound that piled up behind a Wi-Fi hiccup would stay late. When even the lowest backlog of 2 s is 10 ms or more above what the stream keeps (10 ms; a console stream: its chosen start depth), packets are shortened by 2 to 5 ms with a crossfade between similar places, at most every 80 ms (about 3 % faster, the same pitch), until the backlog is back. 80 ms are gone in about 5 s. A stream without a backlog is never touched. If the sound then runs dry, the next wait is 8 times as long, and after the third time the stream keeps its backlog | `AudioCatchUp.kt`: in `AndroidAudioRenderer` for PC streams on both outputs, in `PsConnection.AudioSource` for consoles. DELOS for Linux: in `StreamAudioCatchUp` for PC streams, which `linux_audio_renderer.cpp` asks before each packet plays; the backlog is what the sound server and the core's queue hold together, and the core's packets beyond 40 ms are left out as on Android |
| Filling up a dry output | A device whose clock runs faster than the PC's (by 0.2 %, for example) empties its output by a fraction of a millisecond many times a second. While less than one block of the output and 1 ms wait, a packet is made 2 to 5 ms longer with the same crossfade, at most every 80 ms. AAudio tells the least its ring held since the last packet; for an AudioTrack it is what was written less the playback head, and what the core's queue holds. On DELOS for Linux it is what the sound server's queue holds, for PC streams with the core's queue, and a block is the amount the server asks for at once; that server waits for 20 ms of sound each time it ran dry | `AudioCatchUp.refill`, `AndroidAudioRenderer` (PC and console streams). DELOS for Linux: `StreamAudioCatchUp` for PC streams, `ConsoleAudioOutput` for consoles |
| Repeated network pauses | Three pauses of 40 to 200 ms within 10 s (a radio that leaves the channel to scan) keep as much sound waiting as the longest one lasts and 10 ms more, at most 150 ms, with room for the burst after a pause. 30 s without one, the sound kept waiting is caught up with again. A single pause changes nothing | `AudioStalls.kt`: `AudioBacklog` for PC streams, `ConsoleAudio` for consoles. DELOS for Linux uses both, `AudioBacklog` in `StreamAudioCatchUp` |

A finished catch-up is one log line (`caught up N ms that a stall had left waiting`). A debug build logs ENet's throttle once a
second while unreliable input is sent (`Input throttle: 32/32 now, lowest 32 | …`); 32 of 32 means that nothing is dropped.
`-Pdelos.enetDefaultThrottle` builds the core with ENet's default for a comparison ([BUILDING.md](BUILDING.md#native-core-in-debug-builds)).

### Not implemented: asking the host for its VRR policy

Vibepollo reads the launch parameter `clientVrrRequested` and then uses a low-latency frame policy meant for clients with a
variable refresh rate. DELOS does not send it, because what it does to the game's frame rate and to a virtual display is not
known. To try it, on a Vibepollo PC:

1. Add `&clientVrrRequested=1` behind `gcpersist` in `NvHTTP.launchApp` (`NvHTTP.java`); DELOS for Apple has the same place.
2. The host's log must say `Client requested VRR low-latency stream policy`; without that line the host ignored it.
3. Compare the same scene with and without it: the time from a press to the picture (camera, the
   [procedure](#latency-measurement-procedure-not-run); the PC processing figure cannot show it), the game's own frame rate, and a
   4K virtual display at the stream's rate.
4. It is worth sending only if the press-to-picture time falls and the game's frame rate does not; then only while the
   client really runs a variable refresh rate.

## Latency (#75)

The mechanisms below are implemented. **Their effect on latency is not measured on the device** (see
[Not verified](#not-verified) and [Evidence (2026-11-07): decisions](#evidence-2026-11-07-decisions)). Everything
marked [INFERENCE] is derived from the source and from Android's standard behavior, not observed on the Odin. The
input-to-photon number can only come from the camera test in
[Latency measurement procedure (not run)](#latency-measurement-procedure-not-run). The in-app stage timestamps never
include the controller, network, host or decoding of the host side.

### Latency budget

Typical values in milliseconds, a handheld at 120 FPS on a 120 Hz panel. (doc) = from the SGSR measurements in this
document; everything else is [INFERENCE].

| Stage | Owner | ms |
|---|---|---|
| Controller poll and send | Android input | 1-4 |
| Host capture and encode | Vibepollo | 2-6 (shown as "PC processing") |
| Host capture and encode, PyroWave | Vibepollo | about 1-2 |
| Wi-Fi transit and jitter | network | 1-4 (round trip / 2) |
| Reassembly and FEC, MediaCodec | moonlight-common-c | below 1 |
| Decode | MediaCodec, low-latency Qualcomm decoder | 2-5 |
| Pacing wait | Latency and Balanced: about 0 in the app (Balanced's render timestamp may keep a frame in the display for its refresh, #173); Fast V-Sync: 0-8.3 by design | |
| Output stage, MediaCodec direct | codec to SurfaceView | none |
| Output stage, Sharpen only | listener thread hop, `updateTexImage`, OES copy 0.18 (doc) + sharpen 0.30 (doc) | about 0.7-1 |
| Output stage, SGSR 2 | 3.3-3.9 ms at 480p/720p to 1080p (doc, headless); 3.9-4.9 in play (doc) | |
| Output stage, supersampling | spatial about 1.3-2 at 1x (4K target 2.5-4 at 2x); temporal 6.85 at 1x, 10.23 at 2x (doc, headless, over the 8.3 ms frame at 2x) | |
| PyroWave | Vulkan decode about 3 (doc); receive to present 4-9 (doc) | |
| Compositor tail | SurfaceFlinger latch plus scan-out | 8-12 on average, up to one frame more when the latch is missed |

The compositor tail is the one a client cannot shorten by much:

1. A buffer queued at time t is latched at the next SurfaceFlinger latch point and scanned out at the following
   panel refresh: 1 to 1.5 frame periods plus half a scan-out for the screen center.
2. If the stream FPS equals the display rate, the phase between frame-ready and refresh is fixed for stretches of a
   session and drifts slowly (host and panel clocks differ by tens of ppm). A measured latency therefore wanders
   over a window of about one frame period across minutes.
3. Camera runs must be long enough or sample the trigger phase randomly.

### Render-path mechanisms

None of the mechanisms changes the picture, adds a setting or touches moonlight-common-c.

| No. | Mechanism | Where | Expected gain [INFERENCE] |
|---|---|---|---|
| 1 | Newest frame only in the DELOS output GL thread | `DelosOutput.draw`, `FrameQueue` | About 0 ms while the output keeps up. When the GPU work per frame exceeds the frame interval (SGSR 2 at 1x or 2x at 120 FPS, 4K supersampling) it removes the 1-3 queued frames, 8-25 ms. The depth depends on the codec's buffer count, which was not read. It costs frames per second only in that overloaded state |
| 2 | Fast V-Sync aware of the output stage | `NanoPacer.waitAndDrainLatest`, `DelosOutputPacing` | 0 to a few ms: it avoids a missed latch for a share of the frames (up to 8.3 ms each) with Fast V-Sync and the DELOS output. On the SDR path the estimate is CPU submit time and underestimates GPU completion; the cap bounds the damage of a wrong estimate |
| 3 | HDR output without `glFinish` | `delos_hdr_output.cpp` | 0.2-0.5 ms (one wake after the GPU is idle), and the next frame's `updateTexImage` and command recording overlap the previous frame's GPU work |
| 4 | GPU work in flight bounded to two frames | `GpuInFlight`, `DelosOutput.draw`, `delos_frame_timestamps.cpp` | Bounds the 70-140 ms measured with SGSR 2 at 4K to about 20 ms |
| 5 | Honest GPU time | `GpuInFlight`, `DelosOutput` | None; the numbers mean what they say |
| 6 | Frame budget note | `FrameBudget`, `FrameBudgetStore` | Tells the player in Settings, after a stream, when a combination dropped frames on the device |
| 7 | GL thread priority and EGL context priority | `DelosOutput` | None |
| 8 | PyroWave present observability | `pyrowave_renderer.cpp` | None by itself; it shows whether MAILBOX is used and whether the compositor rotates |
| 9 | Stage timestamps | `LatencyStages`, `DelosOutput`, `delos_frame_timestamps.cpp` | None; measurement only |

#### 1. Newest frame only in the DELOS output GL thread

1. The frame-available callback runs on its own thread and counts queued frames (`FrameQueue`).
2. A draw consumes every waiting frame with one `updateTexImage()` each and draws only the newest, so a stale frame
   is never shown while a newer one waits.
3. SGSR 2 sees the newest frame's timestamp, so one skipped frame does not reset its history. The history resets
   only when the gap exceeds its 50 ms limit, about 6 frames at 120 FPS.
4. The callback has to count on its own thread: on the GL thread the callbacks of frames queued behind a long draw
   are not delivered until that draw is over.

#### 2. Fast V-Sync aware of the output stage

1. The pacer releases a frame earlier by the smoothed frame-available-to-swap time of the DELOS output GL thread plus
   0.5 ms, capped at half a frame period and never before now.
2. The phase bookkeeping keeps the display target (`DelosOutputPacing`, `NanoPacer`).
3. Latency mode is untouched.
4. Balanced's render-time release (#173) is not adjusted: the GL thread draws the frame at once and presents it at the
   frame's render timestamp.

#### 3. HDR output without `glFinish`

1. The P010 buffer goes to the SurfaceControl transaction with an `EGL_ANDROID_native_fence_sync` fence, so the GL
   thread does not wait for the GPU.
2. Reuse stays protected by the transaction's release fences.
3. Without the extension the code falls back to `glFinish`.
4. Every fence descriptor is owned by exactly one place:

| Descriptor | Owner |
|---|---|
| The one passed to `setBuffer` | The transaction takes it |
| A `dup` per frame | The output keeps it and closes it when it signals, when its slot is reused or at teardown |
| The present fence of the transaction statistics | Closed the same way |

#### 4. GPU work in flight bounded to two frames

The device finding behind this bound is in
[Evidence (2026-11-07): GPU saturation by the temporal modes](#evidence-2026-11-07-gpu-saturation-by-the-temporal-modes).

1. Every frame the GL thread submits gets a native fence.

| Path | Fence |
|---|---|
| SDR | `eglCreateSyncKHR` with `EGL_SYNC_NATIVE_FENCE_ANDROID` plus a flush, polled with a zero timeout |
| HDR | The fence of the P010 hand-over |

2. With two frames still running, the draw is not queued. The newest frame stays in the texture and is drawn as soon
   as the GPU is free (retried every millisecond) or replaced by a newer one.
3. Latency therefore stays at about one to two GPU frames however slow the GPU is, at the cost of frames per second.
4. The bound is two, not one, because the CPU needs 4-6 ms per frame to record while the GPU needs about 10: with
   one the GPU would idle during every recording.
5. A fence that has not signaled after 250 ms is given up so a hung GPU cannot freeze the picture.
6. Frames dropped this way are the `GPU busy /s` figure of the Frame queue row.
7. Without native fences the GPU is waited for after every frame.
8. SGSR 2 history is unaffected: a dropped frame never reaches it.

#### 5. Honest GPU time

1. The Upscaling figure and the Fast V-Sync input are the GPU execution time of a frame from its fences: from the
   later of its submission and the end of the previous frame to its signal time. Queueing behind the previous frame
   is not counted.
2. The figure is not CPU submit time and not a backlog-dominated wall time.
3. Until the first fence is read, or without fences, it is the CPU submit time.

#### 6. Frame budget note

| Part | Condition | Action |
|---|---|---|
| Frame budget note | More than 5 % of the due frames (stream frames and DELOS Tide refreshes) missed over at least 30 s of one combination of settings in a stream | The help of the DELOS Pearl, supersampling and DELOS Tide rows notes it for that combination until a later stream with it keeps the budget ([FRAME_GENERATION.md](FRAME_GENERATION.md#frame-budget-note-2026-12-12)). Nothing appears during the stream and no setting is changed |

#### 7. GL thread priority and EGL context priority

1. The GL thread stays at `THREAD_PRIORITY_DISPLAY`.
2. `EGL_CONTEXT_PRIORITY_HIGH_IMG` is not used for the stream. Do not use it.
3. Reason: a high GPU priority lets the DELOS output context pre-empt the compositor's and the system UI's GPU work, and
   with the GPU saturated the whole system stuttered. The GL thread at urgent display priority and a high-priority
   EGL context were tried and **reverted**; see
   [Evidence (2026-11-07): GPU saturation by the temporal modes](#evidence-2026-11-07-gpu-saturation-by-the-temporal-modes).

#### 8. PyroWave present observability

Logging only: the present modes the surface offers and the chosen one, the swapchain image count and the
pre-transform. They are logged once when the swapchain is created and in the `DelosPyroDiag` line.

#### 9. Stage timestamps

The stages and the log lines are listed in
[Latency measurement procedure (not run)](#latency-measurement-procedure-not-run), step 2.

### Candidates not implemented

| Candidate | Reason |
|---|---|
| The reactive-mask texture as a single channel | OpenGL ES 3.1 allows only `rgba16f`, `r32f`, `rgba8` and a few integer formats for image stores. `r16f` and `r8` need an extension, `r32f` is not filterable without `OES_texture_float_linear`, and `rgba8` would quantize the mask and so change the picture. The gain is about 0.1 ms in the Quality mode only |
| The OES-copy fusion | No reason recorded |
| Cheaper SGSR 2 flow and a 2x cap | They change the picture (issue #74) |
| Front-buffer rendering | Risk; only after these mechanisms are measured |
| A different history format or a single-channel mask, to halve the memory traffic of the temporal path | An 8-bit history changes the picture and `R11G11B10F` has no alpha. It is left for a decision with a before/after picture comparison |

ADPF hint sessions are implemented: see
[Performance hint session (ADPF, Android 12+)](#performance-hint-session-adpf-android-12).

## Code map

| Path | Role |
|---|---|
| `app/src/main/java/com/limelight/binding/audio/AudioCatchUp.kt`, `AudioStalls.kt` | Catching up with the sound after a stall, filling up a dry output, sound kept waiting through repeated pauses |
| `linux-desktop/src/main/kotlin/com/limelight/desktop/streaming/StreamAudioCatchUp.kt` | The same rules on DELOS for Linux's PC sound output |
| `app/src/main/java/com/limelight/shell/link/` | Link test: `LinkProbeClient`, `LinkPolicy`, `LinkSearch`, `LinkRecommendation`, `WireBudget`; the passive hint: `LinkMonitor` |
| `app/src/main/java/com/limelight/shell/screens/LinkGuidanceRows.kt` | The Test link and recommendation rows |
| `app/src/main/java/com/limelight/nvstream/http/PyroWaveHostInfo.java` | Parses the PyroWave `/serverinfo` fields into `ComputerDetails.pyroWave` |
| `app/src/main/java/com/limelight/binding/video/MediaCodecDecoderRenderer.java` | MediaCodec decoding, pacing, asynchronous mode |
| `app/src/main/java/com/limelight/binding/video/ArrivalRate.java` | The rate a console's frames arrive at, for Balanced and Fast V-Sync |
| `app/src/main/java/com/limelight/binding/video/RefreshRelease.java` | Render-time release of Balanced, Smoothest video and Balanced with FPS limit (#173) |
| `app/src/main/java/com/limelight/binding/video/AbFrames.java`, `AbStats.kt`, `StreamAb.kt` | The A/B measurement's frame figures, its log lines and its debug switch |
| `app/src/main/java/com/limelight/binding/video/PhaseLockPacer.java`, `PhaseLockDriver.java` | Phase-lock timing model and runtime driver |
| `app/src/main/java/com/limelight/binding/video/AsyncCodecAdapter.java` | Callback queues and codec generation boundaries |
| `app/src/main/java/com/limelight/binding/video/Tide.java` | Tide frame generation in the GLES stage |
| `app/src/main/java/com/limelight/binding/video/UdpDropSampler.java`, `ThreadPlacement.java` | UDP drop sampling and CPU-capacity placement policy |
| `app/src/main/java/com/limelight/binding/video/NanoPacer.java`, `DelosOutputPacing.java` | Fast V-Sync; the earlier release for the DELOS output |
| `app/src/main/java/com/limelight/binding/video/DelosOutput.java`, `Pearl.java`, `DelosOutputDimensions.java` | The GLES output stage, DELOS Pearl and their sizes |
| `app/src/main/java/com/limelight/binding/video/FrameQueue.java`, `GpuInFlight.java` | The count of queued frames; the bound of GPU frames in flight and the GPU execution time |
| `app/src/main/java/com/limelight/binding/video/FrameBudget.java`, `shell/settings/FrameBudgetStore.kt` | The frame budget note |
| `app/src/main/java/com/limelight/binding/video/LatencyStages.java` | Stage timestamps |
| `app/src/main/java/com/limelight/binding/video/LatencyThreads.java` | Thread registration, big-core placement, the performance hint session |
| `app/src/main/java/com/limelight/binding/video/SharpenOnly.java` | The CPU reference of Sharpen only |
| `app/src/main/java/com/limelight/preferences/UpscalerMode.java`, `PyroWaveBitrate.java` | Upscaler modes; the PyroWave bitrate recommendation |
| `app/src/main/java/com/limelight/binding/video/VrrMode.java`, `DisplayVrr.java` | Variable refresh rate |
| `app/src/main/java/com/limelight/binding/input/GyroSmoother.java` | Gyro smoothing |
| `app/src/main/jni/moonlight-core/latency_threads.c`, `callbacks.c` | Thread priorities; the stream configuration, including the encryption request |
| `app/src/main/jni/pyrowave-renderer/` | The PyroWave Vulkan renderer (decode, colour conversion, presentation on the window or into the DELOS output stage, `pyrowave_renderer.cpp` present logging) |
| `app/src/main/jni/delos-output/` | The DELOS output's native parts: `delos_hdr_output.cpp` (the HDR P010 output and its fences), `delos_frame_timestamps.cpp` (frame fences and stage timestamps), `tide_frame_generation.cpp` (DELOS Tide's driver extensions) |

## Verification

Unit tests cover applied bitrate parsing and XML failures, Nano Pacer lock/reset/rate handling and
MediaCodec flush/restart generation ordering. Runtime bitrate is host/encoder-dependent; an HTTP
acknowledgement alone is not proof that every codec's measured traffic changes as requested.

A device check of this area: start HEVC at 720p with HDR, Fast V-Sync and async decoding, change the runtime
bitrate, and toggle DELOS Pearl/sharpness live. Check image orientation, HDR color/luminance, stable
frames, connection continuity and logs confirming the GPU/P010 path rather than fallback. Repeat with
SDR, the other pacing modes, async off, repeated toggles and stream reconnect/teardown. With PyroWave, toggle DELOS
Pearl and DELOS Tide live in SDR and HDR: the picture moves between the window and the stage without a black frame
longer than a moment, and the colours stay the same.

### Thread scheduling device procedure

The procedure needs the device. Compare a session with and without the scheduling on the same stream.

| Tool | What to look at |
|---|---|
| Perfetto | `sched` and CPU frequency counters: the receive thread on a gold or prime core, no little-core residency, no long runnable gaps. GPU frequency counters: the hint is expected to keep clocks from dropping between frames |
| `DelosPyroDiag` per second | Stall max, frame age at submit and receive-to-present p95/p99 are expected to fall. The mean may not move: the expected gain is in the tail. The `DelosLatency` lines of the render-side work in #75 give the same view for the MediaCodec path |
| logcat | The `DelosThreads` lines (`raised to nice -8: ...`) and the `Delos latency threads:` lines show what was applied |

### Latency measurement procedure (not run)

The procedure was not run: no input-to-photon number and no before/after comparison exists
([Evidence (2026-11-07): decisions](#evidence-2026-11-07-decisions)). It stays valid for whoever measures it.

1. **Camera (the only input-to-photon number).**
   1. Point a phone with 240 FPS slow motion at the handheld. At 240 FPS one camera frame is 4.2 ms.
   2. Delos has no built-in "latency flash" action. Press a controller button that makes a white flash on the host
      (a trivial full-screen window that turns white on a key, for example).
   3. Count camera frames from the physical press, or an LED on the controller, to the screen turning white.
   4. Do 30-50 presses at random intervals (so different refresh phases are sampled) and report median and p90.
   5. Measure once without the stream (the flash on the client's own screen) to know the camera and display floor.
   6. Do each configuration in the same session.
2. **In-app stages (no pixel reads).** Debug build, statistics overlay on.
   `adb logcat -s DelosLatency DelosSharpen DelosPyroDiag`:
   - `DelosLatency` once a second: `decode`, `pacing`, `avail->draw`, `draw`, `avail->gpu`, `avail->latch`,
     `avail->present`, each as avg/p95/max in ms with the sample count.

     | Stage or path | Meaning or source |
     |---|---|
     | `decode` | Codec submit to codec output |
     | `pacing` | Codec output to release |
     | The `avail->` stages | Count from the DELOS output frame-available callback |
     | `avail->present` | The "Render latency" row |
     | SDR | GPU, latch and present come from `eglGetFrameTimestampsANDROID` a few frames after the swap |
     | HDR | GPU from the fence signal time, latch and present from the SurfaceControl transaction statistics |
     | A stage the platform does not give | Has no entry |
     | Direct MediaCodec | Has `decode` and `pacing` only |

   - `DelosSharpen` once a second:

     | Field | Meaning |
     |---|---|
     | `queue pending avg/max` | - |
     | `age avg/max` | - |
     | `gpu avg/max` | GPU execution time per frame from the frame fences |
     | `in=` | Frames per second from the decoder |
     | `drawn` | - |
     | `skipped` | Frames skipped because a newer one was waiting |
     | `gpuBusySkipped` | Frames that waited for a busy GPU and were replaced |

     Pending above 1 on average, or skipped above 0, means the CPU side cannot keep up. `gpu avg` above the frame
     period (8.3 ms at 120 FPS) or `gpuBusySkipped` above 0 means the GPU cannot. Two lines under the same tag say
     when the overload governor acted (`overload: ...`, `SGSR 2 under load: ...`).
   - `DelosPyroDiag` (PyroWave): the existing numbers plus `present=` (MAILBOX or FIFO), `images=` and
     `preTransform=`.
3. **No code needed.**
   - `adb shell dumpsys SurfaceFlinger --latency "<layer>"` for per-frame desired and actual present times. Layer
     names come from `dumpsys SurfaceFlinger --list`; the HDR child layer is `Delos HDR`.
   - A Perfetto trace (`sched freq gfx view` categories, with the frame timeline) for GPU and CPU frequencies and
     missed refreshes.
   - `dumpsys SurfaceFlinger` for the composition type of the stream layer (device/overlay or client/GPU).

Verify each mechanism with the same measurement with and without it, one configuration per row, no change of the
stream between runs. Sub-millisecond changes cannot be seen by the camera; judge them with
`DelosLatency`/`DelosSharpen` and the p95. The in-app stage timestamps (`DelosLatency`, the "Frame queue" and
"Render latency" statistics rows) remain available for spot checks.

### Device checks (date not recorded)

With the host document's numbers as the pass rules of the link test
([Where Delos follows the reference client, not the host document](#where-delos-follows-the-reference-client-not-the-host-document)),
a clean 500+ Mbps Wi-Fi 7 link on the Odin ended with "too unsteady" (the message for a search whose last probe
failed on delay). The most likely cause [INFERENCE, no log was captured] is that Android's read-time arrival stamps
push p99 over 4 ms (and 0.1 % loss is tight for a phone's receive path), so no step passed.

### Not verified

- The effect of the latency work, and any input-to-photon latency: not measured
  ([Latency (#75)](#latency-75), [Evidence (2026-11-07): decisions](#evidence-2026-11-07-decisions)).
- The link test beyond one network: no variance between runs, no second network, no comparison of the
  recommendation with a real stream. The thresholds of the passive hint are not calibrated.
- The constants of the link guidance for ordinary codecs: judgment, not measurement.
- Memory traffic of the temporal modes: not measured.
- Variable refresh rate on a display that reports adaptive refresh: no such device was available.
- [Network, input and audio delay](#network-input-and-audio-delay): checked in unit tests and C harnesses only. How often a
  real Wi-Fi stream reports a loss early, lowers ENet's throttle or catches up with its sound, and how a cut sounds in a game,
  are for a device.
- Gyro smoothing in a game: the numbers are filter numbers from `GyroSmootherTest`.
- Sustained performance and heat in long sessions, for every upscaler mode.
- Any host other than Vibepollo on Windows.

## Related

- [SGSR2_VIDEO.md](SGSR2_VIDEO.md), [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md), [SETTINGS.md](SETTINGS.md), [GUI.md](GUI.md), [SECURITY.md](../SECURITY.md).
- Issues [#18](https://github.com/DELOS-STREAM/DELOS-android/issues/18) (link guidance), [#19](https://github.com/DELOS-STREAM/DELOS-android/issues/19) (PyroWave quality and performance), [#67](https://github.com/DELOS-STREAM/DELOS-android/issues/67) (Sharpen only),
  [#74](https://github.com/DELOS-STREAM/DELOS-android/issues/74) (SGSR reference check), [#75](https://github.com/DELOS-STREAM/DELOS-android/issues/75) (latency), [#77](https://github.com/DELOS-STREAM/DELOS-android/issues/77) (gyro smoothing), [#24](https://github.com/DELOS-STREAM/DELOS-android/issues/24) (variable refresh rate).

## Evidence (2026-10-26): first device feedback

AYN Odin 2 Portal Max, Vibepollo on Windows. The owner confirmed that Fast V-Sync, asynchronous decoding and
runtime bitrate changes work. SGSR's first
HDR test exposed a vertically inverted image and an enlarged/cropped viewport. The correction keeps the HDR
parent SurfaceView at its original stream buffer size,
maps the display-sized P010 child into that parent's coordinate space, and explicitly flips the raw
GL framebuffer vertically at presentation. Unlike an EGL window swap, raw SurfaceControl buffer
submission does not supply the GL-to-Android orientation conversion.

After the correction the owner confirmed that the HDR colors are good (judged by eye, not measured) and
reported little visual change
at 480p. Device logs show actual SGSR output from 854x480 to 1920x1079 (the SurfaceView's aspect-fit
size), with sharpness 100%; scaling is directly to the view, not a fixed 2x stage. The High Quality
variant was then added for comparison.

The upscaler comparison used 480p HDR as a deliberately difficult source. The owner preferred
`SGSR2-DV (Quality)` over the other three modes while asking to retain all four choices. The
improvement was modest and static source aliasing remains visible. A 1080p-to-4K comparison
would be a more representative upscale ratio; it was not done.

The High Quality build passed assembly, the unit tests of that day (62) and lint. Later device logs confirm
`SGSR quality: High Quality` actually rendered on the GPU/P010 path. This confirms shader
compilation/selection; no visual or sustained-performance acceptance of that mode is recorded.

## Evidence (2026-10-27): PyroWave SGSR 2 and AV1 recovery

PyroWave's Vulkan renderer runs its video-specific SGSR 2 reconstruction for SDR and HDR/P010.
The first full-resolution version added about 6.5-6.8 ms of GPU draw work and was visibly too latent.
Combining neighborhood reconstruction and YCoCg clipping removed the duplicate nine-sample pass;
the Odin then measured mostly 3.9-4.9 ms of draw work and sustained about 118-119 fps in the tested
720p-to-1920x1080 HDR stream. The owner confirmed substantially better latency (by feel, not measured),
correct HDR color and working live On/Off. The native status also keeps the menu toggle synchronized.

Adding post-processing timing initially exposed an unrelated lifetime hazard in asynchronous
MediaCodec input. A decoder recovery could invalidate a retained direct input buffer and the next
`put()` crashed inside `GetByteArrayRegion`/`memcpy`. Async mode now fetches the callback-owned buffer
for each frame instead of retaining it across a possible flush/reset. GL timer queries that triggered
the recovery were removed in favor of safe wall timing. On the corrected build, the owner started
AV1 with SGSR twice; both sessions kept the upscaler available and neither crashed. Device logs also
confirmed MediaCodec output at 1920x1080 for a 1280x720 source.

## Evidence (2026-10-28): PyroWave upscaler parity

Implemented: genuine SGSR 1 (Normal)/HQ, distinct temporal Quality activation/reconstruction,
presentation sharpening and matching saved/live controls/help. The native mode replaces the old
temporal-enabled boolean; requested settings remain separate from the actually applied mode.
Shaders are generated with `jni/pyrowave-renderer/shaders/build.sh`; no runtime shader compiler
or network dependency is introduced. GPU draw timestamps include all new post-decoding passes.

The ARM64/ARMv7 debug build, the unit tests of that day (80) and lint (0 errors) passed.
`PyroWaveGpuInstrumentation` passed real Vulkan shader readbacks on the Odin Adreno 740:
spatial constants/edges, bidirectional motion, Quality activation and distinct reconstruction,
history resets/scene changes, ten-bit BT.2020 preservation, zero/nonzero presentation sharpening
and HDR P010 packing. A second probe created the actual renderer, allocated/dispatched each mode
at both supersampling levels, checked applied state/Off teardown and rebuilt SDR → HDR → SDR.
No game, emulator or streaming connection was used.

These checks establish implementation and GPU correctness, not visual acceptance or sustained
game performance. The 118–119 FPS result above is specifically the first SGSR2-DV path,
not a benchmark for the HQ/Quality modes; no later acceptance of those modes is recorded.

## Evidence (2026-11-07): SGSR 1 reconstruction gain and Sharpness

Before the fixed reconstruction gain of 2.0, GLES used `0.5 + 1.5*s` (`1.25` at the default 50%), while native
used `0.5` plus a separate presentation sharpener. The historical audit is preserved in
[SGSR2_VIDEO.md](SGSR2_VIDEO.md#evidence-2026-11-07-sgsr-1-fixed-gain-follow-up). From this follow-up on, Sharpness
controls only the final bounded cross filter; SGSR2-DV/Video Quality and Sharpen only's CAS mapping are unchanged
by it. No build checks or device acceptance were made for this follow-up; the SGSR 1 pass was removed in 1.7.0
before its comparison was run.

## Evidence (2026-11-07): link test on the Odin

Not measured: no recorded run. The table that was meant to hold the results (three runs per place and band, with
a stream check at the recommended bitrate) was never filled, and issue
[#18](https://github.com/DELOS-STREAM/DELOS-android/issues/18) was closed without it. What is recorded: the test was used on
the Odin on one Wi-Fi 7 network on 2026-11-07 and reported about 700 Mbps (closing note of the issue), after the
pass rules had been changed as described under
[Where Delos follows the reference client, not the host document](#where-delos-follows-the-reference-client-not-the-host-document).
No variance between runs, no second network and no comparison of the recommendation with a real stream were
recorded. The constants for ordinary codecs and the thresholds of the passive hint are therefore judgment, not
calibration.

## Evidence (2026-11-07): GPU saturation by the temporal modes

Device finding, measured on the Odin with the first version of the latency work ([Latency (#75)](#latency-75)),
SGSR2-DV (Normal) at 2x supersampling (a 4K target), 120 FPS. The whole app and the system stuttered.

| Source | Reading |
|---|---|
| Upscaling figure | Peaked above 150 ms |
| `DelosSharpen` | `queue pending avg=1.0 max=1, skipped=0` (the SurfaceTexture queue was not the problem) |
| `DelosSharpen`, `draw` | 4-6 ms on average (maximum 41-50) |
| `DelosLatency`, `avail->gpu` | 60-130 ms |
| `DelosLatency`, `avail->latch` | 20-60 ms |
| `DelosLatency`, `avail->present` | 70-140 ms (maximum 290) |

Reading: the CPU submitted much faster than the Adreno 740 could execute (SGSR2-DV at 4K costs about 10 ms of GPU
time headless against an 8.3 ms frame), so 8-15 frames of work piled up inside the driver's command queue and the
swap chain, where neither the SurfaceTexture coalescing nor the pacer could see them. With the GPU saturated, the
compositor's and the system UI's GPU work waited behind it, which is the system-wide stutter [INFERENCE: the
stutter itself was not profiled]. A high EGL context priority made this worse by design and is gone: the GL thread
at urgent display priority and a high-priority EGL context were tried and reverted.

Consequences, in the code: the GPU frames in flight are bounded, the Upscaling figure is real GPU time, and the
user is told when the upscaler is too heavy
([Render-path mechanisms](#render-path-mechanisms), mechanisms 4, 5 and 6). A temporal mode at a 4K target (2x
supersampling) needs about 10 ms of GPU time per frame, so on the Odin it can only hold 60-90 FPS. What the bound
cannot do is create GPU time: a saturated GPU stays saturated, and the dropped frames are the price.

Memory traffic is the other candidate for a system-wide slowdown that a longer GPU queue does not explain (the GUI
was also slow with SGSR2-DV (Quality) at 1x). The estimate is [INFERENCE from the texture formats in
`SgsrTemporal`, not measured]:

| Per frame, temporal path | Size |
|---|---|
| Writes the RGBA16F history at the output size (8 bytes per pixel) | 71 MB at 4K, 16 MB at 1080p |
| Reads the previous history, and reads it again in the present pass | the same size each |
| The stream-sized RGBA16F reactive mask in Quality mode | plus 16 MB |
| Total at 4K | about 210 MB per frame, 25 GB/s at 120 FPS |
| Total at 1080p with Quality | about 50 MB (6 GB/s) |

The traffic is on a memory bus the CPU, display controller and decoder share. Halving it needs a different history
format (an 8-bit history changes the picture; `R11G11B10F` has no alpha) or a single-channel mask, so it is left
for a decision with a before/after picture comparison. The in-flight bound also keeps the GPU from running at
100 % when frames are being dropped anyway, but it does not leave headroom on its own; the load governor lowers
the flow work from 70 % of the frame period.

## Evidence (2026-11-07): decisions

| Subject | Record |
|---|---|
| Stream thread scheduling and performance hints | Decided 2026-11-07: always on while a stream runs, with no setting |
| Supersampling level label | The first level (stored value 1) was labeled 1x until 2026-11-07; its label is `1.33x` |
| Latency results (#75) | Not measured: no recorded run. Issue [#75](https://github.com/DELOS-STREAM/DELOS-android/issues/75) was closed on 2026-11-07 with the optimizations and the in-app instrumentation done and with the decision not to do the camera measurement. No input-to-photon number and no before/after comparison of any change of the latency work exists |
