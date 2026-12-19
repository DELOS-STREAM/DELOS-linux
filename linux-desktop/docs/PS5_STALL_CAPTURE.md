# Issue #50: PS5 stall capture

Continue on `fix/linux-170-post-release-bugs`, diagnostics checkpoint `33aa07961`.
No verified cause or behavioral fix. No new diagnostics or application-source
changes in this follow-up. The previous 33-test result remains historical evidence.
No tester trace, PS5 run or physical acceptance is available.

## Focused execution-path findings

- `PsStream.receiveLoop` decrypts/assembles video and calls `onVideoFrame` on its
  receiver thread. `PsConnection` offers the frame to a separate bounded feeder;
  overflow clears that queue and requests a keyframe. Linux shares this Android
  implementation unchanged (`PsStream.kt:274`, `PsConnection.kt:814`).
- Takion resend/congestion/feedback timers use a separate two-thread executor;
  heartbeat is once per second. Keyframe retry is once per second on the feeder.
  `requestKeyframe` sends reliable data without synchronously waiting for an ACK.
  The silence watchdog checks every 500 ms and reconnects after 10 s without
  audio/video callbacks. None establishes a periodic multi-minute blocking cause.
- Decode is synchronous in the feeder: `PsVideoDecoder` → `NativePsMedia` →
  `cbVideoSubmit`. The native decoder mutex remains held across FFmpeg submission
  and renderer callbacks. Existing evidence cannot decide whether that boundary
  blocks during the reported stalls. Presentation uses completion timestamps;
  no timestamp discontinuity has been observed in a tester trace.
- Receiver callbacks also dispatch haptics: `PsConnection.onHaptics` can open the
  Linux DualSense PCM output, retried at most every two seconds when unavailable.
  Playing haptics uses `blocking=false`; opening still enters native audio setup.
  A receiver-thread stack in that setup would distinguish a callback blockage
  from network silence. This is a conditional investigation boundary, not a
  reproduced defect or evidence about the tester's controller.
- No Chiaki reference checkout was found in the searched local project/tmp
  locations. Existing source comments cite Chiaki's IDR retry interval; no
  independent comparison to Chiaki source is claimed.

A synthetic lost-unit/FEC fixture and pacing discontinuity tests can check their
contracts; passing them cannot reproduce the reported multi-second live stall.
Further changes require the following capture. Keep picture quality, Pearl,
Tide, HDR, bitrate, resolution, buffers and pacing unchanged.

## Exact local build

Run from this existing worktree. It already contains the cached JVM dependencies
and native outputs used at `33aa07961`. One worker; no native rebuild:

```sh
./linux-desktop/gradlew test \
  --tests '*PsStreamPartsTest' --tests '*PsStreamHostTest' \
  --tests '*StageWatchTest' --tests '*RefreshFramePacingTest' \
  prepareLinuxLauncher --offline --console=plain --no-daemon --max-workers=1 \
  -x configureMoonlightCore -x buildMoonlightCore -x configureSdlController \
  -x buildNativeAdapters -x sdlVideoSmoke -x surroundSmoke -x videoPlacementSmoke -x hdrSmoke
bash linux-desktop/package/linux/check-native-deps.sh \
  linux-desktop/build/compose/binaries/main/app/delos-linux
./linux-desktop/build/compose/binaries/main/app/delos-linux/bin/delos-linux --process-builder-smoke
```

These native exclusions are for this prepared worktree, not a fresh checkout.
The reused native libraries originate from development checkout `7ec152e8f`.
The native source diff to `33aa07961` contains only `sdl_controller.cpp`; PS media
sources match, but this is not independent binary-provenance or GPU validation.
Do not accept current Kishi haptics or publish these reused binaries as a release.
The local image is not installed and does not replace stable 1.7.0.

## Launch and reproduce

Launch from a terminal in the graphical desktop session, not a headless SSH shell.
Use separate data/cache so the installed application/profile stays intact:

```sh
capture_root="$PWD/linux-desktop/build/issue50-capture"
mkdir -p "$capture_root"
XDG_DATA_HOME="$capture_root/data" XDG_CACHE_HOME="$capture_root/cache" \
XDG_CONFIG_HOME="$capture_root/config" XDG_STATE_HOME="$capture_root/state" \
  ./linux-desktop/build/compose/binaries/main/app/delos-linux/bin/delos-linux \
  >"$capture_root/console.log" 2>&1
```

1. Register the console in this isolated profile. In Settings → About, verify
   **Keep diagnostic logs** is on (default on). Match the tester's existing stream
   settings exactly; record GPU/driver, actual decoder/presenter, local/internet
   route, Wi-Fi/wired on both ends and controller/connection without assumptions.
2. Play moving content until two stalls or 20 minutes. Record each start/end time
   with timezone and whether audio, menu animation and controls continue. Do not
   clear logs or restart during a stall. End using Disconnect, not Rest mode.
3. Export the app diagnostics; raw files are under
   `$capture_root/data/delos/files/diagnostics`. Keep `console.log` too: native
   decoder/presenter output is separate from `DiagLog`.
4. During a persistent stall, capture JVM thread stacks if the JDK's `jcmd` is
   available: find the image's Java process using `jcmd -l`, verify its PID, then
   `jcmd <PID> Thread.print -l > "$capture_root/threads-during-stall.txt"`.
   Capture another after recovery. This observation is optional, not recovery.
   Review/redact endpoints, paths, tokens and pairing data before sharing captures.

## Exact events to correlate

Keep full surrounding logs: at least 30 seconds before and after each timestamp.

| Events/counters | Interpretation and next evidence |
| --- | --- |
| `PsStage` `stage=await-frame`, growing `sourceAgeMs`, flat `frame` | Submission receives no new pictures. Correlate PS `video 10 s:` loss/FEC/late units, `waiting for a keyframe`, `keyframe after`, and reconnect lines. Absence of these lines does not prove healthy reception: the video line is emitted only for loss/recovery/late units. |
| `waiting for a keyframe`; `keyframe after ... ms, ... requests`; decoder `DR_NEED_IDR` results | Actual recovery logs distinguish a keyframe wait. The current `PsStage` field is named **`idrRequests`** and counts decoder `DR_NEED_IDR` results, not all wire IDR requests/retries. |
| `PsStage` `stage=native-submit` for seconds | Feeder is inside synchronous native submission/output. Use the during-stall thread dump and `[DELOS video ...] counters` (`decodeUnitsSubmitted`, `decodedFrames`, `deliveredFrames`, drops/errors); five-second native counters can themselves pause while submission holds the mutex. |
| PS receive/feeder thread inside haptics/audio open or a callback lock | Receiver callback is blocked; lack of received pictures alone must not be labelled network loss. Confirm with stacks during and after recovery. |
| Increasing delivered frames, flat `composeDraws` | Investigate SDR draw scheduling/UI or surface state. Compose draw counts do not prove physical presentation. |
| `presenter=hdr` | Use existing HDR presenter counters/pass timings and thread stacks; flat Compose draws are expected for this path. |
| `timestampBackwards` increases | Investigate source/reconnect timing before altering pacing. A timestamp counter alone does not establish the stall cause. |
| `no packet for 10 s: reconnecting`; `reconnected`; `audio 10 s:` | Distinguish session recovery and audio concealment from an isolated video stall. |

An `await-frame` gap alone cannot distinguish packet loss, assembly failure,
keyframe gating and receiver-callback blocking. Do not add buffers or change
quality to conceal that ambiguity. Capture first; inspect only the implicated
stage next. No issue closure, merge, push or publication is authorized here.

## Verified local result, 2026-12-19

The command above passed **18 tests, zero failures/errors/skips**: PS assembly/FEC
and frame-loss range 4, PS bridge 6, diagnostic lifecycle/rate limits 3, pacing
including PTS discontinuity handling 5. This does not run Android's Robolectric
Takion loopback suites or reproduce a live PS5 stall. Application and test
compilation tasks matched the unchanged `33aa07961` sources and were up to date.
The local image build succeeded in 2m 3s, including the focused tests. An initial
invocation misplaced `--tests` after the packaging task and was rejected during
configuration; the corrected command above passed without a compile/test failure.

The local app image passes native dependency resolution on this machine and the
bundled Java `--process-builder-smoke` check. Native dependencies were not rebuilt.
No PS5 connection, GPU acceptance, picture-quality comparison or new latency
measurement was performed. The follow-up changes documentation only; performance
behavior and the existing diagnostics are unchanged.

Exact next action: use the isolated launch command above on the affected machine,
record two stalls with their times, and return the exported app diagnostics,
redacted native console log and during/after thread stacks. Inspect the implicated
stage only after that evidence arrives. No speculative code fix is committed.
