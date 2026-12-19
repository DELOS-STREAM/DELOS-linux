# Linux 1.7.0 reports #49–#51

Investigation baseline: Linux main `075899b99`, 2026-12-18. Isolated branch
`fix/linux-170-post-release-bugs`. No release, merge, push, issue closure or
Android/Apple/shared-shell changes. The artwork feature branch is untouched.
No tester controller, distribution, session or diagnostic log is available.
No physical reproduction or acceptance is claimed. No symptom is marked fixed.

## #49: controller freezes — unresolved, instrumented

Both menus use `LinuxInput.pollPads`, `SdlController`, `SdlThread` and the AWT
thread. SDL's 65535-event queue starvation was fixed by `604ed3a1e` before 1.7.0;
that fix and its native queue regression already exist. Do not reapply it or
assign this report to it without a trace. The poll interval remains 4 ms.

The loop drains SDL work before polling, takes the native controller mutex,
forwards motion, queues shell/menu dispatch and pumps HDR events. A long SDL work
item, native mutex wait, blocking forwarding callback or UI event can stop progress.
An uncaught error can terminate the controller loop. These are possible failure
stages, not established causes. Focus checks intentionally reject events while
another window/sign-in owns focus; quick-menu transitions hold/release forwarding.
Device connection/removal and first mapped buttons already have log coverage.

Added `InputStage` diagnostics: independent daemon observations identify
initialization, SDL work, native poll, routing, motion, HDR event pump, queued AWT
work and pad-handler execution. One outstanding UI heartbeat at most, once a
second, can detect a blocked AWT thread even without a new button press. Warnings
begin after two seconds without stage progress and are limited to once per ten
seconds per watch, including recovery. A ten-second health snapshot counts raw
SDL records/buttons, mapped outputs and the last observed focus/stream/sign-in
route. No button content, addresses or credentials are logged. A fatal loop error
logs its class and is rethrown; no restart, suppression, reset or delay is added.

Collect exact build/installer version, controller/connection, distro/session,
freeze time, whether stick/buttons/keyboard/mouse still work, active window/menu,
and recovery behavior. Supply the DELOS diagnostic log around that time. If the
freeze persists, capture JVM thread stacks during it (redact private paths/data).
`poll sdl-work` points to queued SDL work, `sdl-poll` to native polling/locking,
`motion` to forwarding, and `ui awt-queue`/`pad-handler` to UI queue/handler work.
Normal poll health with changing buttons but no outputs/incorrect focus needs
routing/focus investigation. Poll health without changing button counts needs
native/device/event investigation; it does not prove a disconnect.

## #50: periodic PS5 stalls — unresolved, instrumented

Linux uses shared Android `PsConnection.VideoFeeder`: bounded frame queue,
nonblocking offer, queue clear/keyframe request on overflow, 100 ms dequeue wait,
keyframe retries once per second, HEVC reference recovery and audio jitter buffer.
Only after assembly does `PsVideoDecoder` join parameter sets and synchronously
submit to the Linux native FFmpeg/VA-API renderer/presenter. Native callbacks and
presentation share engine infrastructure with PC streams, but reception/recovery
are PS-specific. Stable PC streaming narrows the report; it does not identify a
PS network, decode or presentation cause. No buffer/quality/pacing changes made.

Added PS-only `PsStage` watches and ten-second snapshots while its decoder is
open, cancelled on cleanup: awaiting-frame versus native-submit, frame sequence,
last source-frame age, assembly interval, backwards completion timestamps,
DR_NEED_IDR results, delivered frames and Compose draw counters, plus presenter.
Counter reads are lock-free and never call JNI from the diagnostic thread.
`native-submit` silence localizes a blocking decoder/output callback path;
`await-frame` silence is upstream of submission (network, frame assembly or
keyframe gating). Growing IDR counts and existing `waiting for a keyframe` /
`keyframe after` logs distinguish recovery. Periodic snapshots show whether frames
reach the renderer and whether Compose draws advance. They do not prove physical
presentation. HDR uses its existing presenter counters/logs, not Compose draws.
An upstream gap alone cannot separate packet reception from frame assembly;
correlate existing PS loss/repaired/keyframe/audio and reconnect logs/statistics.

Collect GPU/driver and actual decoder/presenter, PS resolution/fps/codec/HDR,
connection route (local/internet), Wi-Fi/wired on both ends and stall timestamps.
Record whether audio/menu/controller input continues and supply log plus stream
statistics for before/during/after. Compare one wired run with identical quality;
do not increase buffers. Stage timing and a thread dump during native-submit
silence determine the next component to inspect. Network trace only if logs first
establish an upstream gap; redact endpoints/tokens. No PS5 hardware was available.

## #51: reported extra 5 ms — investigation only

There is no controlled evidence of regression. Gameplay controller forwarding
runs in SDL's native poll path, while menu keys travel through AWT. A nominal
4 ms polling period is not measured extra latency. Lowest-latency pacing keeps
the newest decoded frame without a paced queue; paced modes queue by refresh.
Decoder slots and presentation scheduling depend on mode, backend and SDR/HDR.
The existing DELOS stage/total figures include estimated presentation boundaries;
client statistics are not controller-to-display measurements and may use different
boundaries from Moonlight. No performance behavior was changed for #51.

Physical comparison: same Vibepollo host/app/moving content and host capture,
controller/transport, client machine, display/refresh, resolution, codec/profile,
bitrate, frame rate, SDR/HDR, decoder, fullscreen and equivalent pacing/V-Sync.
Match Pearl/Tide/sharpen/ambient effects; use effects off for the baseline and test
production settings separately. One stream at a time; 30 s warmup then 120 s samples
in A/B/B/A order, repeated. Record versions, GPU clocks/load, loss, delivered/drawn
fps and percentile decode/queue/render/presentation timing with overlays matched.
For actual input latency, use an electrical input marker and photodiode or a
calibrated high-speed camera aimed at the same display region, at least 30 events
per condition. Report median/tails and timing uncertainty (a 240 fps camera gives
4.17 ms frames and cannot substantiate a single 5 ms sample). Do not subtract
unmatched clients' displayed totals and label it input latency.

## Validation and limits

Targeted fake-clock tests cover quiet idle/close, two-second threshold, stage
attribution, cross-stage ten-second rate limit, recovery and advancing PS frames.
The focused Linux command also runs `SdlThreadTest`, `PadInputTest`,
`PadMenuButtonsTest`, `ShellFocusTest` and `PsStreamHostTest`. Native tasks are
excluded and existing development libraries from `7ec152e8f` are reused; their SDL
source predates current Kishi haptics. These checks do not establish native queue,
VA-API/HDR/Pearl/Tide, real controller/PS streaming or physical latency acceptance.
Full suite and hardware tests are deliberately not repeated for this diagnostic
patch. Physical acceptance requires a sustained tester session, menu transitions,
controller disconnect/reconnect, PS stalls correlated with these logs, and matched
PC streaming checks. Results follow.


Focused result: **33 tests passed, zero failures/errors/skips**, 7m 6s including
application/test compilation. StageWatch 3, SDL thread 1, controller mapping 9,
menu buttons 12, shell focus 2, PS bridge 6. The first compile attempt failed on
a diagnostic access through the renderer interface; that access was corrected
before the passing run. No failing test remains. Diff and documentation links pass.

```sh
./linux-desktop/gradlew test --tests '*StageWatchTest' --tests '*SdlThreadTest' \
  --tests '*PadInputTest' --tests '*PadMenuButtonsTest' --tests '*ShellFocusTest' \
  --tests '*PsStreamHostTest' --offline --console=plain --no-daemon --max-workers=1 \
  -x configureMoonlightCore -x buildMoonlightCore -x configureSdlController \
  -x buildNativeAdapters -x sdlVideoSmoke -x surroundSmoke -x videoPlacementSmoke -x hdrSmoke
```

Stop here pending tester diagnostics. No speculative fix, full suite, native
rebuild, hardware run, release package or publication is part of this checkpoint.
