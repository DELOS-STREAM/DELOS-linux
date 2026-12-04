## Backend source delivery for Michal — 2026-12-04

Initial source delivery was pushed and independently verified on 2026-12-04:
`b3aec68bfa250405fc6d6d7addb2800834afcee8` matched local and remote
`lee/backend-fixes`. The push created the branch without force or tags;
remote main and linux-native hashes were unchanged. A subsequent documentation-only
commit records this receipt; consult the branch tip for the latest handoff.

User clarified source-push authorization: deliver our existing backend history to
`DELOS-STREAM/DELOS-linux` on `lee/backend-fixes`, without merging Michal's rewrite.
No main/linux-native push, force push, release, artifact publication or install.
Retained original 17 commits through `4414a78ac`; preserved dirty helper fixes are
committed as `574643501`. Previous local rewritten-engine review is preserved as
`review/michal-native-baseline-20261204` at `b96989b62`, outside export ancestry.
All original dirty work remains intact. Source audit found no credentials,
local config or generated artifacts in our delta; desktop changes are backend
wiring only. No layout, theme, resource or Android changes.

[Source handoff](docs/backend/SOURCE_HANDOFF.md) owns current architecture/contract,
commit inventory, source audit, actual verification, native timeout/retry and
physical limits. Java 70 and tooling 10 checks passed; desktop 173 tests passed,
zero failures/errors/skips.
The unchanged serialized native retry passed all 25 checks. The initial
three-second probe-stop timeout remains documented; its cause is unconfirmed. Historical evidence below
retains its original date/scope. No new physical stream or 60-FPS gameplay claim.

# DELOS native Linux port

## Experimental checkpoint and moving-source preparation — 2026-12-04

Local annotated tag `backend-experimental-checkpoint-20261204` preserves
62ad1f74916ce28cbbe320eb73d2373037289d40 (native validation evidence), including
immutable implementation/package source 39ade46ebd328a47f9e6c103802fd1fc70d048ae.
No tag move, force operation, push, publication or install. All four existing
portable/Arch/backend-source/worker-source archives and relative sidecars reverify.
[Checkpoint manifest](docs/backend/CHECKPOINT_2026-12-04.json) records exact hashes,
sizes, stripped/protected worker and extracted JAR identity. Existing rollback
archives and original dirty GUI worktree are preserved; application/GUI/native
source is unchanged. This is a stable experimental checkpoint, not stable release
or physical gameplay acceptance.

New validation-only tools generate/verify an original silent 1080p60 stimulus and
serve it on an expiring LAN/Tailscale helper. Generation used existing FFmpeg and
two encoder threads, no installs/builds: 60.000s, 1920x1080, H264/yuv420p, 60/1 FPS,
3,600 encoded and decoded frames; every decoded framemd5 is distinct. Clip SHA256
e6fb9370f7f67ea12f1e0fff0470bcda1318a8ba68c92cefe1e211281d587841.
Generated binaries/frame hashes remain ignored under
linux-backend/build/validation/moving60-20261204, never committed.

`python3 -m unittest discover -s linux-backend/tools -p 'test_*.py'`: eight pass
(four existing benchmark + four new source-helper tests). Actual HTTP range delivery,
path/peer restrictions, malformed/non-finite telemetry rejection and receiver-clock
recording are exercised. Initial tests emitted HTTPError cleanup warnings; test
responses now close explicitly and the final run is clean. FFmpeg/ffprobe/framehash
verification and HTTP 200/206 smoke checks pass. Product code unchanged, so the
checkpoint's 99 backend/tool/native and 173 desktop results are retained as dated
checkpoint evidence, not falsely claimed as newly rerun here.

Windows lists available game apps, but no repeatable 60-FPS benchmark/replay was
selected or started. The user was asked to choose a controlled clip or named game.
The generated file is only a stimulus: Windows fullscreen playback/cadence and
Sunshine delivery must actually qualify before long measurements. A 60-FPS file
or a game menu is not source-delivery validation.

The original temporary helper was running and listening on its correct LAN IPv4
address/8765 and returned local HTTP 200; Windows could not load it. The precise
LAN failure is unconfirmed: packet-filter reads lacked privilege and no rules
were changed. Existing Tailscale ping verified the Windows peer reaches the same
Sunshine LAN host. Restarted only the temporary source helper on 0.0.0.0:8765,
allowing that verified Windows LAN/Tailscale identity and local health checks.
Minimal peer/method/status logging exposes no request bodies, credentials or backend
artifacts. Player GET 200 and video byte-range 206 verify on LAN, Tailscale and
loopback. Windows-browser success/real playback telemetry is still pending, not
asserted from host-side probes. No permanent or temporary firewall/network rules,
VPN configuration or KRDP settings were changed; RDP remains disconnected.

Current helper unit delos-motion60-player-20261204 has a one-hour lease. The waiting
benchmark gate was safely stopped/reloaded before any stream, to recognize the
same Windows peer via its existing Tailscale address. Current gate unit
`delos-moving60-validation-recovery-20261204` waits up to 20min for fresh actual
Windows fullscreen 58–62 FPS callback telemetry and no active RDP capture. It then
uses a short Moonlight hardware/incoming-FPS pilot before the 120s warm-up + 600s
native comparison per client. It invalidates source/output/capture changes, never
forces a disconnect, and preserves source/checkpoint hashes. Original immutable
runtime lease extension was unsupported; the restarted helper retains its bounded
one-hour lease, sufficient for the fresh gate/test window.

Prepared private controller /tmp/delos-moving60-stage.py and runner
/tmp/delos-moving60-runner.py; live state
/tmp/delos-moving60-validation-20261204/stage-status.json. Current state is waiting
for moving source; no new moving-source FPS, pacing, CPU/GPU or stability result
is claimed. Procedure, source eligibility, measurements and limits:
[moving validation](docs/backend/MOVING_60FPS_VALIDATION.md). Keep native client
per-frame percentiles unavailable; host browser callbacks are not client latency.

[Concise integration status for Michal](docs/backend/INTERFACE_REVIEW.md#status-for-michal--2026-12-04)
is prepared in the repository, not sent. Original API 1 review is retained as
historical motivation; current API 2/IPC 1 contract is unchanged. Remaining physical
acceptance includes controlled moving 60-FPS gameplay, actual panel/video/audio,
Xbox/focus/menu/capture, normal/error fullscreen return and TV/Deck/other GPUs.
No architectural change is authorized merely by missing measurements.

## Unattended native-output comparison — 2026-12-04

User closed the RDP client. The prepared gate opened with zero established RDP
clients and no running KRDP PipeWire capture node, without stopping/reconfiguring
the server. Existing local experimental package source 39ade46eb and installed
Moonlight 6.2.0 ran sequentially, each for over five minutes after readiness/first
frame render setup. No build, install, source/GUI/native-worker change, push or
publication. This is native physical-output data, separate from connected controls.

Physical session 2 / wayland-1, sole enabled DP-1, 1920x1080 at 60 Hz, scale 1,
DPMS on and screensaver unlocked. Both clients used fullscreen native Wayland,
H264 at requested 1080p60 / 20000 kbps / stereo / VSync/frame pacing on / HDR off.
Actual Intel iHD / VAAPI + EGL hardware path confirmed. Temporary
`kde-inhibit --power --screenSaver` held the output awake only during the command;
no saved power/display/RDP setting changed. Read-only KWin snapshots confirm each
client fullscreen and unminimized on DP-1 at 0,0,1920x1080. This does not establish
direct scanout, physical panel visibility, audio or controller behavior.

The five-second guards remained valid throughout: DELOS 64 samples
spanning 317.96s and Moonlight 63 samples spanning
316.18s all had zero RDP clients, no active KRDP capture and an awake,
unlocked unchanged output. Worker input capture (the API's captureActive=true)
is distinct from inactive KRDP screen capture. KRDP itself remained available.

| Client | After readiness | Native incoming FPS | Native decoded FPS | Native rendered FPS | Pacing discards |
| --- | ---: | ---: | ---: | ---: | ---: |
| DELOS package 39ade46eb | 316.52s | 21.85 FPS | 21.85 FPS | 21.81 FPS | 0.01% |
| Installed Moonlight 6.2.0 | 316.70s | 21.66 FPS | 21.66 FPS | 21.66 FPS | 0.00% |

Native values are completed global video-window rates. DELOS's independent
299.785s telemetry window measured
21.7923 decoded and
21.7923 renderer-call returns/sec. Do not
subtract cumulative counters to claim exact drops: clocks/windows differ, and a
render-call return is not a physical presentation timestamp. Native pacing discard
percentage is an actual pacer counter, despite the upstream label network jitter;
it does not prove network jitter causation.

| Client | Decode | Frame queue | Render call including VSync | Host latency min/max/average | Network loss |
| --- | ---: | ---: | ---: | ---: | ---: |
| DELOS | 0.43 ms | 0.61 ms | 2.89 ms | 2.8/223.8/3.8 ms | 0.00% |
| Moonlight | 0.45 ms | 0.55 ms | 2.85 ms | 2.8/224.9/4.3 ms | 0.00% |

Steady sampling: 15s settling then 300s observation; CPU 100%=one fully busy core.
Separate RSS peaks are MiB and must not be summed as PSS. DRM figures are
per-client engine counter deltas, not total GPU/frame time; KWin fdinfo unavailable.

| Client | Native process CPU | KRDP CPU | KWin CPU | Native process peak RSS MiB | Video engine | Render engine |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| DELOS | 7.18% | 0.00% | 10.71% | 247.26 | 5.63% | 2.65% |
| Moonlight | 11.52% | 0.00% | 10.62% | 205.86 | 5.57% | 2.68% |

DELOS Java supervisor CPU 0.99%, peak RSS 89.43 MiB.
Full separate process/engine/RSS measurements remain in the sanitized private
`/tmp/delos-native-physical-20261204/disconnected/summary.json`; raw native logs may
contain session secrets and must not be shared. No decoder saturation is
established by these samples, and the delivered source rate remains about 22 FPS.

Both tests stopped intentionally and exited 0. DELOS API returned CANCELLED with
no failures, preserving normal disconnect semantics; its process owner survived
all 252 post-60s observations. Private session material was
reaped. The transient runner and KDE inhibitors released after completion; KRDP
server availability was preserved, so the administrator may reconnect normally.

Connected controls stay in the following dated entry. Their original ~10 rendered
FPS / ~52% pacing-discard measurements did not record physical DPMS throughout.
Later DPMS-off observation and invalid sleep-transition trial exposed a confound;
awake connected fullscreen controls reached 21.67/21.93 incoming=decoded=rendered
FPS with zero pacing discards. The disconnected native data above do not establish
a fixed RDP or DELOS render ceiling. Fullscreen, output power and inhibition were
not independently randomized across those earlier comparisons, so no single-cause
performance attribution is claimed and no RDP-specific optimization was made.

Limits: same Sunshine Desktop app/settings, but scene motion and host load were not
controlled; Flatpak runtime/library differences remain. This is not the runbook's
120s-warmup/600s randomized multi-round acceptance series, a 60-FPS moving-game
validation or input-to-photon measurement. Unattended KWin/native facts do not
replace an observer checking physical video, sound, focus and Xbox input. Next
native performance test needs a known moving 60-FPS source plus physical gameplay
observation; retain remote controls separately. No new package or source fix was
needed, and no push/publication/install is authorized.

## Native physical-output benchmark scope — 2026-12-04

User clarified that KRDP is remote administration only, not a DELOS requirement,
runtime dependency or performance target. Native CachyOS / physical KDE Wayland /
Intel HD 630 decode / DP-1 output is the target. Product/media/pacing/GUI code,
packages and RDP configuration are unchanged. Existing verified package source
39ade46eb is reused; nothing pushed, published or installed.

Read-only checks found the same active physical session 2 / wayland-1, one DP-1
1920x1080@60 output and one connected KRDP client with an active PipeWire capture
node. **DP-1 was DPMS off**, despite being enabled. This is a new confounder, not
retrospective proof of DPMS state throughout older runs. A transient `kscreen-doctor
--dpms on` succeeded without breaking the connection, but the first short native
fullscreen trial returned to DPMS off within seconds. That trial was invalidated:
5.94s wall / 3.23s after readiness, client status 143 from test cleanup; no performance
or gameplay acceptance is inferred from it. It remains in the private evidence.

Existing `kde-inhibit --power --screenSaver <benchmark-command>` then held temporary
inhibitors only for the command's lifetime; no saved power, lock, output, service or
RDP setting was changed. The valid short control used fullscreen native Wayland,
DP-1 awake/unlocked at 1920x1080@60, the same Sunshine Desktop, requested 1080p60
H264 / 20000 kbps / stereo / VAAPI / VSync/frame pacing. The RDP connection and
capture stayed active. There was 15s settling followed by approximately 60s sampling.

| Client | Seconds after readiness | Incoming | Decoded | Rendered | Pacing discards |
| --- | ---: | ---: | ---: | ---: | ---: |
| delos | 76.73s | 21.67 FPS | 21.67 FPS | 21.67 FPS | 0.00% |
| moonlight | 76.76s | 21.93 FPS | 21.93 FPS | 21.93 FPS | 0.00% |

Both clients exited 0 after planned stops; DELOS API returned CANCELLED without
failures. DPMS/lock/output and remote-capture conditions were sampled every five
seconds. The earlier approximately 10-FPS symptom is not a fixed DELOS or RDP
throughput ceiling. Awake output is an important comparison prerequisite. Since
fullscreen and temporary inhibition also differ from the prior windowed runs,
this is not a single-variable proof of DPMS causality. Source desktop motion was
uncontrolled and delivered approximately 22 FPS, so this is not 60-FPS gameplay
acceptance, an RDP optimization, or a native disconnected validation pass.

Private evidence `/tmp/delos-native-physical-20261204`; valid control summary
`awake-connected-inhibited-control/summary.json`, invalid sleep-transition trial
`awake-connected-control`. Read-only DPMS observation uses `kscreen-doctor --dpms
show`, not compositor enabled-output state alone. Screensaver was unlocked. Native
worker logs confirm Wayland fullscreen state; no direct-scanout or panel observation
is inferred from SDL/compositor facts.

### Unattended disconnected comparison prepared and armed

Transient unit `delos-native-disconnect-gate-20261204.service` waits up to 20 minutes
for natural RDP disconnection, zero established server-port-3389 clients, inactive
KRDP PipeWire capture and no other stream. It never closes a connection, stops or
reconfigures the server, changes firewall/network settings, or changes saved power
settings. Happy stays independent. The RDP server remains available for immediate
reconnection. The unit has a hard 2000s lifetime ceiling including measurement.

After a stable idle interval it runs existing DELOS then installed Moonlight, each
with 15s settling and 300s measurement, fullscreen on awake/unlocked DP-1 at 1080p60.
Command-scoped KDE inhibition releases on exit. Guards check client/capture and
physical display state every five seconds; reconnection, active capture, lock,
sleep or output/mode change invalidates and stops the trial. Native mapping is
checked with a temporary read-only KWin inventory script (fullscreen, unminimized,
DP-1, 1920x1080); it is unloaded afterwards. This still is not panel/gameplay proof.

Runner `/tmp/delos-native-physical-runner.py`, gate
`/tmp/delos-native-disconnect-gate.py`, summarizer
`/tmp/summarize-delos-native-physical.py`. Preparation outcome at f628840d7 was **waiting, not run**:
an established RDP client and active capture remain. Monitor
`/tmp/delos-native-physical-20261204/disconnected/gate-status.json`; completed
measurements will write `disconnected/summary.json`. No disconnected result or
native gameplay acceptance is claimed. If the gate expires, record that outcome;
do not force remote-access loss to manufacture a native result. A future run may
also require an unlocked physical session; the runner never unlocks it.

Next action: maintainer may close the Windows RDP client for approximately twelve
minutes while keeping Happy available, then request results; reconnecting is always
allowed and aborts/invalidates measurement. Record the actual disconnected condition,
DPMS/mapping and native incoming/decoded/rendered rates separately from all connected
controls. Full physical gameplay, moving-scene, audio/controller and TV/Deck acceptance
remain pending. No DELOS tuning for RDP was performed.

## Backend process ownership fix — 2026-12-04

Local backend/phase1-interface, based on 560ed8133; no push, publication or install
is authorized. Architecture and failure semantics are owned by
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md#session-owned-process-lifetime-2026-12-04),
bug BACKEND-R6. GUI/API/IPC and protected/native worker code are unchanged.
The shutdown trigger described as unknown in older entries is superseded here;
remote visibility remains unresolved.

Prior diagnostic evidence `/tmp/delos-compare-20261204`: original native rates
21.57 incoming/decoded, 9.98 rendered FPS, pacing discard statistic 50.33%.
Sequential short KRDP repeat: DELOS paced 22.06/22.06/22.06 and Moonlight 6.2.0
paced 21.73/21.73/21.73 incoming/decoded/rendered FPS; no pacing discards. Unpaced
DELOS 22.05 and Moonlight 22.46 at all three stages. KRDP CPU ~148–150% paced,
70–74% unpaced (100%=one core); client video engine ~4%. Those uncontrolled
Desktop runs do not establish cause or performance parity. Native jitter label
is pacerDroppedFrames/decodedFrames, not evidence of network causation. Worker
cumulative counters and native completed-window FPS have different clock origins.
No panel presentation or exact missing-submission drop count is inferred.

Confirmed lifetime evidence: debugger caught SIGTERM with live Java supervisor
identity; `/proc` child/thread mapping found creator TID 2421297 retiring at
60.399s while Java PID 2421274 stayed alive; worker PID 2421300 received SIGTERM,
Java/worker gone by 60.650s despite a 75s limit. Installed JDK bytecode confirms
cached-pool 60s keepalive. Dedicated WorkerProcessOwner now spawns/waits/reaps on
a retained session thread; native parent-death guard remains armed. Unsolicited
native end/zero exit is a failure. No timeout increase or speculative pacing fix.

Commands/checks: `linux-backend/tools/backend test` (70 Java: 18 API1, 30 service,
13 wire, six profile, three owner) and `python3 -m unittest discover -s
linux-backend/tools -p 'test_*.py'` (four tools) pass. Complete native suites use
`linux-backend/tools/backend native-test linux-backend/build/experimental/bin/delos-stream-worker-ipc1`;
initial 24-check run passes; final 25-check source and packaged runs pass with
the service STREAMING-state fixture across 65 seconds. No fixture emits real native video evidence.

Full desktop suite: 173 tests, zero failures/errors/skips, BUILD SUCCESSFUL in
2m30s using `./linux-desktop/gradlew test -x buildNativeAdapters --offline
--console=plain --no-daemon --max-workers=1`. Initial unexcluded attempt failed
CMake before tests because this worktree lacks the unchanged common-c submodule;
first reuse attempt lacked the smoke executable. Matching sources and exact
library hashes were verified against the original worktree, then only the matching
smoke build artifact was copied. Final wrapper runs real dummy-SDL smoke, 24/24
frames, and pinned-worker verification. Logs retained as ignored
`linux-backend/build/lifetime-*.log`; failed setup attempts are not test passes.

Both protected worker copies retain
620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27.
Unchanged experimental worker unstripped SHA256
fe2e2c83896a5207f21e5a0b6d5008cf82129554d512492f9c4841e7b0d2c9c9.
JNI bridge SHA256 4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce;
SDL controller 38319c4344d2edf027471aa52d673ba63cac924f913fe168a76244e78caf9a0b;
common-c 0b98d08eed77e891d2a48733025b67cef403f5f9d10ec6ba40eff90e506a81b7;
smoke e55cb4fee749f0cc7566228a75ed9878a69bbe85440e40321cf4dba20836541d.
Original 21 dirty paths are preserved, baseline hashes in
`/tmp/delos-lifetime-original-baseline.json`. Upstream local review is recorded in
UPSTREAM_SYNC.md. Package and >=5-minute live comparison results are recorded below separately
from these build/probe results.

### Verified package and sustained live evidence

Implementation/package source commit `39ade46eb`, local only. The final complete
backend/tool/native total is **99 passing checks** (70 Java, four tools, 25 native),
including the 65-second STREAMING service fixture and guarded native process held
across actual launch-pool retirement. The same 25 native checks pass with the
extracted portable JAR/worker; both archive formats' probes/launchers pass.
No experimental/protected native executable was rebuilt. Stripped experimental
worker SHA256 e6b48205178ebea8f5cb7f92e7894819a94779fcd1d997dea0dd2ad4aaf88173.

`python3 linux-backend/native/package.py` built portable, Arch, backend sources and
fully patched recursive worker sources. `/tmp/verify-delos-lifetime.py` verified
all relative-name sidecars, help/capabilities, absolute/relative/PATH symlinks,
Arch command target without installation, both offline probes, complete packaged
native regressions, dynamic dependencies, licenses, documentation links and exact
backend/worker source bytes. Extracted tree `/tmp/delos-package-check-sygu8hg9`.
The initial package attempt refused dirty sources after Git lacked an identity;
the local commit then used the existing Codex <codex@localhost> identity per-command,
without changing configuration. Older archives were preserved.

SHA256 sidecars (under linux-backend/build/distributions):

- `7b824fdec92c2948043972f425a951e14d74e60528d496163390180ca3207ad5  delos-backend-experimental-0.2.r1796388982.39ade46eb-1-x86_64.pkg.tar.zst`
- `815e08b7068fbed1177a7477b5dcffbfc705bc0af52b9d8d0016fb4a6f0153cb  delos-backend-experimental-api2-39ade46eb-x86_64-backend-source.tar.gz`
- `f7ab0a2b286a4755cbdd56464546a0f0b445d078a30c671ff8566006460bf456  delos-backend-experimental-api2-39ade46eb-x86_64-worker-source.tar.gz`
- `9ef2705a5d118f412542187334be8820f1081aa7c81770a4e74bfdf52b2c2f10  delos-backend-experimental-api2-39ade46eb-x86_64.tar.gz`

Live runner `/tmp/delos-lifetime-live.py` used that verified extraction, existing
paired Sunshine Desktop, the same connected KDE KRDP session 2 / wayland-1 / DP-1,
1920x1080 at requested 60 FPS, H264, 20000 kbps, stereo, windowed, VSync/frame pacing
on, HDR off. No build ran during measurement. Both clients actually selected
Intel iHD 26.3.5 / VAAPI and Wayland EGL. Native runtime SDL2-compat is 2.32.74,
installed Flatpak Moonlight 6.2.0 uses 2.32.75; both report SDL3 3.4.20. Flatpak
runtime/dependency differences remain confounders, not a pure backend overhead test.

There was a 15-second settling period after native readiness/first-frame render
setup and a 300-second sampling window before intentional test stop. Native FPS
below is the client's completed global video-window statistic, not the CPU window
or physical presentation. The actual desktop scene/motion was uncontrolled; this
is a sustained lifecycle diagnostic, not the runbook's randomized/warmed matched
performance acceptance series. RDP foreground state, audio, controller and actual
panel/remote visibility were not physically observed.

| Client | Seconds after readiness | Incoming | Decoded | Rendered | Native pacing discards |
| --- | ---: | ---: | ---: | ---: | ---: |
| DELOS package | 316.65 | 21.53 FPS | 21.53 FPS | 9.99 FPS | 52.50% |
| Moonlight 6.2.0 (valid repeat) | 316.74 | 21.73 FPS | 21.73 FPS | 9.99 FPS | 52.20% |

DELOS process-owning TID 2479531 remained alive throughout, including all
253 observations after 60s. Normal API disconnect: worker exit
0, client exit 0, CANCELLED with no failures (existing API semantics). Its
299.889s telemetry delta was
21.5079 decoded and
9.9837 renderer-call returns/sec.
These agree with the native result; cumulative worker clocks include startup and
native global averages use finalized windows, so they need not exactly match.
Neither counter measures KWin scanout or RDP presentation.

CPU during the 300s interval (100%=one core; Java additionally
1.09% in DELOS):

| Client | Worker/client CPU | KRDP CPU | KWin CPU |
| --- | ---: | ---: | ---: |
| DELOS package | 4.72% | 33.97% | 1.28% |
| Moonlight valid repeat | 9.14% | 34.06% | 1.31% |
| Moonlight first incomplete capture | 9.10% | 34.11% | 1.31% |

| Client | Decode ms | Queue ms | Render-call ms | Host latency min/max/average ms | Network loss |
| --- | ---: | ---: | ---: | ---: | ---: |
| DELOS | 0.44 | 24.15 | 0.64 | 2.9/223.6/5.2 | 0.00% |
| Moonlight valid repeat | 0.46 | 24.09 | 0.67 | 2.9/122.3/3.6 | 0.00% |

| Run | Worker/client peak RSS MiB | Java peak RSS MiB | KRDP peak RSS MiB | KWin peak RSS MiB |
| --- | ---: | ---: | ---: | ---: |
| DELOS | 247.83 | 89.17 | 142.82 | 179.35 |
| Moonlight valid repeat | 205.22 | n/a | 142.95 | 179.72 |
| Moonlight first incomplete capture | 205.16 | n/a | 142.95 | 179.65 |

| Run | Client render-engine % | Client video-engine % | KRDP render-engine % |
| --- | ---: | ---: | ---: |
| DELOS | 0.94 | 3.22 | 1.99 |
| Moonlight valid repeat | 0.96 | 3.25 | 1.99 |

All reported copy/video-enhance engine deltas and KRDP video-engine deltas were
zero in these two measurement windows. KWin engine counters were unavailable.

GPU figures come from unprivileged per-client DRM fdinfo engine deltas; KWin
fdinfo is inaccessible, so they are incomplete process attribution, not total GPU
utilization or GPU frame timings. RSS sums would double-count shared pages; values
above are separate process peaks. No Intel decoder saturation is established.

The first Moonlight attempt ran 316.21s after render setup but its
Flatpak wrapper was signaled with the process group (status -15); capture lost
native final statistics. Its CPU/GPU/RSS samples remain in summary.json; absent
FPS is unavailable, not zero. This attempt is excluded from the FPS comparison.
Only Moonlight was repeated using `/tmp/delos-lifetime-reference.py`, signaling
the actual native PID and allowing the wrapper to reap it and drain final output.
The valid repeat's wrapper exit was 0; the stop was intentional, not a
spontaneous streaming failure. No reference sample was silently discarded.

A separate real stream injected SIGTERM into worker PID 2501025 after readiness:
client exit 1, backend FAILED with WORKER_UNEXPECTED_EXIT and WORKER_FAILED;
worker exit 137 after bounded forced cleanup. This is failure
classification evidence, not a performance run. The automated zero-exit-after-video
case independently proves zero cannot imply COMPLETED. Normal disconnect, abrupt
backend death and repeated cleanup are covered separately by the native suites.

Private raw logs/results: `/tmp/delos-lifetime-live-20261204`; sanitized computed
results `summary.json`. Native logs can contain secrets and must not be published.
All test processes are stopped, private session directories reaped and the original
21 dirty files match their baseline hashes. No GUI or protected/native worker
changes, installation, RDP configuration change, push or publication occurred.

Both clients reproduced approximately 10 rendered FPS and 52% pacing discards
in the valid sustained runs. This is not unique to DELOS instrumentation or its
new Java lifetime owner. It does not distinguish shared native pacing behavior
from compositor/capture scheduling or desktop source behavior.

The lifetime defect is fixed independently of the remaining low incoming FPS,
pacing-discard/remote visibility symptoms. The comparison shows behavior in this
connected KRDP environment; it cannot isolate host-content/source pacing from
KWin/PipeWire/KRDP behavior without controlled motion and a physical/RDP-off control.
No speculative renderer/pacer change was made and no 1080p60 gameplay acceptance
is claimed. Physical window visibility, focus/capture, audio, Xbox, TV/Deck and other
GPU/compositor acceptance remain pending. Next action is maintainer review of the
local package, then separately scoped visibility/pacing diagnostics; no push,
publication or installation until authorized.

## Invisible native window investigation — 2026-12-04

Source/package commit 91e10be4a. Maintainer confirms no window appeared. Full trace
and limits: [implementation](docs/backend/PHASE2_IMPLEMENTATION.md); exact next
physical commands: [runbook](docs/backend/PHASE21_PHYSICAL_TEST.md).

Admission/worker invocation/private profile and authenticated numeric Desktop
selection succeed in latest physical log. SDL matches display 0 at 0,0, handles a
SHOWN event and recreates EGL/GLES+VAAPI renderer. First packets arrive; upstream
native counters record decoded/rendered rates 39.60/39.54 FPS and shaders initialize.
This establishes decode/render-call work, not compositor/panel visibility. Both
standalone and retained desktop client inherit display/runtime environment, isolate
config/cache/data, use --delos-worker, vsync and requested display mode. Shared Qt
connection-window hiding does not explicitly hide SDL's independent stream window.
Current tool environment wayland-1/:0 with existing runtime socket cannot establish
the environment of the previous physical launch. Flatpak Moonlight GUI remains the
physical reference with its own saved settings; it is not a runtime dependency.
Control failure 4 is logged after stopping begins, so it is teardown evidence,
not evidence explaining the preceding invisible window. Initial stop trigger unknown.
No root cause or physical visibility success is asserted without new evidence.

Minimal diagnostic changes only: Java whitelisted display-variable presence/socket
existence/display identity hash; native experimental worker bounded window ID/flags,
shown/hidden/minimized/focus/fullscreen/display/geometry reports and first decoded/
render-call markers. Existing telemetry lacked these facts, justifying focused
experimental instrumentation. No window/renderer/media behavior change, GUI change,
API/IPC change, protected worker rebuild, install, push or publication.

Checks: 66 Java (18 API1, 29 service, 13 wire, six profile) + four tool + 19 native
checks pass in final runs (89). New regression covers environment redaction/identity;
real non-probe cancellation asserts it cannot fabricate window/first-frame markers.
First native invocation failed pre-handshake with socket timeout and no native
markers; retained window-native.log. Isolated retry and stripped package run pass.
No timeout/authentication change; intermittent pre-marker launch remains a separate
unresolved issue. Full desktop suite: 173 tests, zero failures/errors/skips, BUILD
SUCCESSFUL in 3m37s. No automated test establishes physical presentation.

Experimental make -j1 reused existing objects. New diagnostic worker unstripped
SHA256 fe2e2c83896a5207f21e5a0b6d5008cf82129554d512492f9c4841e7b0d2c9c9.
Both protected workers retain 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27;
all 21 original dirty paths match saved baseline. Compose untouched.

Local distributions (linux-backend/build/distributions), relative SHA256 sidecars:

- delos-backend-experimental-api2-91e10be4a-x86_64.tar.gz
- delos-backend-experimental-0.2.r1796381823.91e10be4a-1-x86_64.pkg.tar.zst
- delos-backend-experimental-api2-91e10be4a-x86_64-backend-source.tar.gz
- delos-backend-experimental-api2-91e10be4a-x86_64-worker-source.tar.gz

Portable SHA256 0162364b3cdb03b9f822bdbcd63bd40f90f7e184c7c7f5e660f6606dd6e924a5;
Arch eaaa09c3385e8a4731edf595cecf6c099d39ff0308946cd458cdb34babac41bb.
Extracted help/capabilities, symlink launchers, both offline probes, 19 stripped-worker
checks, all sidecars, matching workers and recursive corresponding-source bytes,
licenses and documentation links pass. Script /tmp/verify-delos-window.py;
extraction /tmp/delos-package-check-spib881w. Logs ignored build/window-*.log.
Next: physical KDE terminal windowed/fullscreen comparison with saved client JSON,
new visibility diagnostics and working Moonlight baseline. Do not develop speculative
visibility fixes until those results identify the failing boundary.


## Phase 2.1 failed-game follow-up — 2026-12-04

Source/package commit 4cb54cbd7, local backend/phase1-interface. Backend-only fixes;
no native rebuild/change, GUI change, push, publication or install. See
[implementation](docs/backend/PHASE2_IMPLEMENTATION.md) and
[physical commands with captured client result](docs/backend/PHASE21_PHYSICAL_TEST.md).

Latest available private physical log experimental-16095527689959596210.log
(December 3) confirms authenticated IPC, Desktop app ID 881448767 selection,
accepted Sunshine gamesession, first audio/video packets, Intel iHD VAAPI/Wayland
and native rendering counters around 39.54 FPS. Control connection failure 4 is
logged at 59s during shutdown. No retained client JSON result or observed-screen
evidence identifies the trigger. This supersedes the earlier IPC-handshake-only
failure. Native counters do not prove physical presentation/game launch acceptance.
The specific reported physical failure remains unresolved pending screen symptom
and a captured client result; no fabricated physical root cause is claimed.

Confirmed service defects fixed: recorded native failure did not promptly stop
supervision; late ready after failure/cancel was accepted; disconnect could suppress
an already observed nonzero exit. Failure-aware stop/reap and late-ready guard,
pre-stop exit preservation fix those paths. No change to API 2/IPC 1 or admission,
mutual-TLS/app identity/readiness requirements. Zero exit without video stays NO_VIDEO.

Checks:

- backend test: 18 API1 + 28 service + 13 wire + six profile = 65 pass; four
  Python tool tests pass. Four new cases: pre-ready native failure/late-ready
  rejection, post-ready failure/reaping/admission reuse, zero-exit NO_VIDEO,
  deterministic nonzero-exit/disconnect race. Existing cancellation and cleanup
  regressions pass.
- Unchanged compiled worker: eight lifecycle + eleven protocol/startup tests pass
  in final isolated run; repeat against stripped packaged worker also passes.
  Two earlier concurrent runs failed telemetry deadline and control assertion;
  retained separately as phase21-followup-native.log/native-retry.log. Contention
  is a hypothesis, not an established cause. No timeout was increased.
- Full desktop suite: 173 tests/36 suites, zero failures/errors/skips; BUILD
  SUCCESSFUL in 3m35s using same offline one-worker command/exclusions as previous
  entry. Automated native media fixtures are not physical validation.
- All 21 original dirty paths match saved baseline. Protected copies remain
  620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27; experimental
  worker remains 8ea0640941379a72b2a9bb365ea65e4c8bf2897dc975d64a1c3d8a71582e6732.

Fresh artifacts in linux-backend/build/distributions, each with relative SHA256:

- delos-backend-experimental-api2-4cb54cbd7-x86_64.tar.gz
- delos-backend-experimental-0.2.r1796380930.4cb54cbd7-1-x86_64.pkg.tar.zst
- delos-backend-experimental-api2-4cb54cbd7-x86_64-backend-source.tar.gz
- delos-backend-experimental-api2-4cb54cbd7-x86_64-worker-source.tar.gz

Portable SHA256 55ab9fedf4c9cd46a2fb000b611d013c2dcee4e423903b3fc45f89e694d3d3b8;
Arch SHA256 023fb47eb7162a763765e38bda1aa21c4ca5a93acd62b113c7f8024e243236d2.
All sidecars, extracted launchers/help/capabilities/probes, symlink paths, identical
worker, native regressions, recursive corresponding source bytes and doc links
verify. /tmp/verify-delos-phase21-followup.py; extraction retained at
/tmp/delos-package-check-xxus0f5t. Logs: ignored build/phase21-followup-*.log.

Next: physical KDE retest with private client JSON and native logs. Clarify missing
window versus Desktop-without-game versus disconnection. No further feature work
until physical failure is understood. Older packages remain rollback artifacts.


## Phase 2.1 local startup reliability — 2026-12-03

Source/package commit: de2579fdf, backend/phase1-interface. No push, tag,
publication, installation or GUI change. Supersedes 520a9e398 for the next physical
backend test; older packages retained. [Design](docs/backend/PHASE2_IMPLEMENTATION.md)
and [exact physical commands](docs/backend/PHASE21_PHYSICAL_TEST.md).

Maintainer physical evidence: portable/capabilities, three-second probe, existing
Sunshine certificate authentication, authenticated app discovery and private paired
profile preparation PASS; real 1080p60 H264 Desktop FAIL before socket connection,
START_FAILED/ipc-handshake, eventual exit 137, about nine seconds. No matching
kernel OOM/segfault reported. Confirmed architectural cause: real path bootstrapped
IPC after platform/EGL/SDL/Qt initialization, while probe bootstrapped immediately.
Exact physical blocking call cannot be established from prior seven-line diagnostics.
Move authenticated IPC before those initializers; preserve five-second timeout,
peer/token validation and API 2/IPC 1 contract. Early fixed stderr stage labels,
experimental unified logs and append writes address hidden/overwritten diagnostics.
Socket timeout, premature exit, auth and start-command failures are distinguished.

Validation (actual):

- tools/backend test: 61 Java checks pass; Python unittest discovery: four pass.
- tools/backend native-test: eight IPC + eleven parser/startup checks pass. Two new
  cases use real non-probe entry: delayed start/cancel before Qt and authenticated
  start with explicit 10s initialization fault injection, then bounded cancellation.
- First native invocation failed with a pre-marker timeout; subsequent two runs
  pass, including final build and packaged stripped worker. No timeout was increased.
  Restricted socket execution also required running checks with local socket access.
- Full desktop `./linux-desktop/gradlew test --offline --console=plain --no-daemon
  --max-workers=1 -x configureMoonlightCore -x buildMoonlightCore
  -x configureSdlController -x buildNativeAdapters -x sdlVideoSmoke`: 173 tests,
  36 suites, zero failures/errors/skips; BUILD SUCCESSFUL in 5m20s. Reused copied
  existing Gradle distribution/cache after missing distribution and restricted
  network/socket attempts; no dependency/system installation.
- Incremental experimental build uses make -j1 and existing objects. Final worker
  unstripped SHA256 8ea0640941379a72b2a9bb365ea65e4c8bf2897dc975d64a1c3d8a71582e6732.
- All 21 original dirty paths match /tmp/delos-phase2-original-before.json; both
  protected workers retain 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27.

Artifacts in linux-backend/build/distributions:

- delos-backend-experimental-api2-de2579fdf-x86_64.tar.gz
- delos-backend-experimental-0.2.r1796281851.de2579fdf-1-x86_64.pkg.tar.zst
- delos-backend-experimental-api2-de2579fdf-x86_64-backend-source.tar.gz
- delos-backend-experimental-api2-de2579fdf-x86_64-worker-source.tar.gz

All four relative SHA256 sidecars verify. Portable hash:
162acf58125db7a301c65d4ca5e5f2d38f4ebf95a0fb4a9e13a850adaaf8f8cb.
Arch hash: 95d7e55c073d719592fad6f8ee84c3e7b04c6a8dcaf2f551fc7daca4b73456aa.
Extracted verification /tmp/verify-delos-phase21.py: capabilities/help, direct,
absolute/relative/PATH symlinks, portable/Arch offline probes, identical worker,
19 stripped-worker regressions, backend and recursive worker source byte comparisons,
licenses/Gson sources and packaged documentation links PASS. Extraction retained
at /tmp/delos-package-check-k8i182n0. Logs in ignored build/phase21-*.log.

Pending: physical KDE Wayland stream, moving video/hardware decoding, audio/input,
repeat normal/error cleanup. No physical streaming success or performance claim.




## API 2 final local packages and preservation — 2026-12-02

Implementation commits: 47dbdb4ec (service/native IPC), 520a9e398 (independent
first-decoded readiness). This later evidence-only commit does not change packaged
sources. Final artifact/source revision is 520a9e398. Earlier 47dbdb4ec packages
remain preserved but use the final 520a9e398 packages for physical testing.

Local outputs in permanent worktree `linux-backend/build/distributions/`:

- delos-backend-experimental-api2-520a9e398-x86_64.tar.gz
- delos-backend-experimental-0.2.r1796248341.520a9e398-1-x86_64.pkg.tar.zst
- delos-backend-experimental-api2-520a9e398-x86_64-backend-source.tar.gz
- delos-backend-experimental-api2-520a9e398-x86_64-worker-source.tar.gz

All four relative-name SHA256 sidecars pass. Portable SHA256:
8897a4ca2491abe2f0c4f8887e36fdad44a0adc9b834b6d876c001910a42a8ff.
Arch SHA256: 3684ca031c8d6963ca88eaafa486dbcfb9ebf172eeee9df47e54c293c5d5b86e.
Packaged stripped worker SHA256:
4221ffc820bf3e2246cd1784e73e1723851134515381d8c232f13888bbb0ea18;
only package copy stripped, experimental build and protected output preserved.

Verification extracted final portable/backend-source/worker-source and Arch into
/tmp/delos-package-check-7pcz5qgz, never system locations. Portable help/capabilities,
direct/absolute/relative/PATH symlink resolution pass. Portable and extracted Arch
one-second offline probes cancel cleanly with no fake STREAMING. Arch command's
absolute /opt target resolves inside package; tested through a temporary alias to
the extracted target, not by installing /usr/bin or /opt. Packaged worker bytes
identical between formats. All ldd dependencies resolve on build host (not proof
of target ABI compatibility); no Compose/Android/Kotlin library is needed by SDK.
NativeWorkerTest 8 + NativeProtocolTest 9 rerun successfully against stripped
portable worker using packaged SDK jar/Gson first on classpath. All corresponding
backend source files and fully patched recursive worker source files match build
inputs byte-for-byte; .git/cache material excluded, licenses/Gson sources present.
Packaged documentation links resolve. Verification command/script and logs retained
under /tmp/verify-delos-packages-final.py and ignored build/phase2-package-final-
verification.log; packager itself is committed/reproducible, binary identity across
hosts/toolchains is not claimed. Arch makepkg completed without dependency installs.

After readiness correction: backend 82 checks pass (18 API1, 24 service, 13 wire,
6 profile, 8 compiled IPC, 9 compiled parser, 4 benchmark). Final desktop test
rerun BUILD SUCCESSFUL in 17s, 24 tests, zero failures/errors/skips. Native worker
was not rebuilt for this Java-only follow-up. No physical host/GPU/audio/display
was exercised. Benchmark framework is prepared, not executed; no Moonlight-Qt
performance parity claim. Follow [installation](docs/backend/EXPERIMENTAL_INSTALL.md)
and the matched [HD 630 runbook](docs/backend/HD630_BENCHMARK.md).

Final preservation audit: all 21 original dirty-file hashes unchanged; original
checkout still linux-native/aedb5ff4c. Protected worker SHA256 in both worktrees
still 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27.
No Android/Compose source changed relative to preceding backend review commit.
All work locally committed on the separate backend branch; no push, release, tag,
system install or publication. API 2 stays provisional pending original developer
review. Physical HD 630 first, then AMD/NVIDIA/Deck/Gamescope and GUI integration.

## API 2 Phase 2 implementation — 2026-12-02

Maintainer approved API 2 as provisional working specification and explicitly
approved a separate experimental native worker build. This supersedes the review
entry's no-build/no-source scope below. Work remains local on backend/phase1-interface
in the permanent worktree; no GUI changes, push, tag, publication or system install.
[Implementation](docs/backend/PHASE2_IMPLEMENTATION.md), [integration](docs/backend/COMPOSE_INTEGRATION.md),
[IPC contract](docs/backend/IPC_V1.md), [provenance](linux-backend/native/SOURCE.md)
and [installation](docs/backend/EXPERIMENTAL_INSTALL.md) own current behaviour.

Implemented application-owned API 2, neutral DTOs, bounded asynchronous lifecycle,
controls/events, generation/admission, late-launch cancellation and cleanup quarantine/
recovery; fixed API 1 fatal LinkageError handling. New standalone CLI/profile helper,
authenticated private Unix IPC, numeric app launch with fresh authenticated app list,
readiness/1 Hz counters, native-window/menu/input ownership. Existing Qt/FFmpeg/media/
SDL implementations retained, no per-frame Java transfers. Unsupported host controls,
HDR/AV1/extensions/device routing rejected explicitly; no GUI integration switch.

Experimental worker built incrementally from pinned independent Moonlight source
with qmake6 release/disable-prebuilts and make -j1. Final unstripped SHA256:
76342c54ac9ba4b2f6ade2b8fa1322f0319b586dd0c2b941a5da22e5f4db4fb2.
Protected worker SHA remains 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27
in both worktrees. No protected rebuild or native JNI/core/PyroWave rebuild. Small
native hook changes affect only copied experimental source; upstream attribution
and corresponding sources retained. Intermediate compilation defects were fixed;
final build completed successfully. CUDA interop not compiled; NVDEC unverified.

Final verification: tools/backend test: API1 18, API2 service 24, wire 13,
profile 6 = 61 pass. tools/backend native-test against compiled experimental worker:
8 IPC + 9 parser tests pass in explicit offline probe mode only. Python benchmark
unittest discovery: 4 pass. Total backend/tool checks 82, zero failures. Logs are
ignored build/phase2-final-tests.log, not committed. No streaming host/display/audio
or hardware decoding was exercised by these probes. Capabilities retain unknown
hardware evidence. Four-way benchmark example now includes experimental D; no
physical benchmark run or performance equality claim.

Desktop final wrapper invocation: test with five selected suites
MoonlightQtWorkerTest, SelectedApplicationTest, FullscreenRegressionTest,
LinuxDesktopSettingsStoreTest, LauncherTest; offline/no-daemon/max-workers=1.
Unchanged copied native libraries reused via -x configureMoonlightCore,
buildMoonlightCore, configureSdlController, buildNativeAdapters, sdlVideoSmoke.
Kotlin/Java compilation and 24 tests pass, zero failures/errors/skips in five XML
suites; BUILD SUCCESSFUL 1m7s. Prior compileKotlin/compileJava also passed (1m36s).
No new GUI behaviour or physical window/fullscreen acceptance is inferred.
Script syntax and Python compilation pass. Source diff whitespace check passes
with *.patch excluded: its warnings are required unified-diff blank context markers,
not trailing whitespace added to native sources. Decoded readiness is also updated
from cumulative counters independently of presentation (one regression added).

Local packaging/extracted-artifact verification and final preservation audit are
recorded in the newer evidence entry above.
Physical HD 630 A/B/C/D sustained moving video, audio, Xbox/focus/capture,
normal/error cleanup, latency/CPU/GPU/RSS and AMD/NVIDIA/Deck remain pending.

## Permanent backend worktree and Phase 2 review — 2026-12-02

User requested permanent relocation, interface review and Phase 2 preparation;
no GUI/application source changes, worker rebuild, push or publication. Current
[review](docs/backend/INTERFACE_REVIEW.md), [developer spec](docs/backend/COMPOSE_INTEGRATION.md),
[IPC plan](docs/backend/PHASE2_PLAN.md) and [physical procedure](docs/backend/HD630_BENCHMARK.md)
own the findings/proposals. API 1 code remains unchanged; API 2.0 and IPC 1.0
are drafts requiring interface agreement and separate native rebuild approval.

Migration evidence: initial original checkout on linux-native at aedb5ff4c with
13 modified tracked and eight untracked paths. Snapshotted hashes of those 21
files. Backend branch clean at b910ba25b. Manifest of all 3,647 backend worktree
files (including ignored build outputs), modes and symlink targets saved before
relocation. Direct git worktree move failed with Invalid cross-device link;
this was a filesystem limitation, not an approval rejection. Copied all files
without overwriting a destination, verified exact manifest equality, repaired Git
worktree registration, checked HEAD b910ba25b and d1802cfce ancestry, then verified
both copies again before removing the temporary duplicate. Permanent path is
`/home/lee/projects/delos-linux/DELOS-linux-backend`; old /tmp path is historical.
Copied ignored Gradle build outputs may contain old absolute cache paths; no cache
rewriting or native rebuild was attempted. Standalone compilation verified source
usability after relocation.

Actual checks:

- Both original and relocated worker SHA256 match protected Preview 26:
  `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
- `DELOS_BACKEND_BUILD=/tmp/delos-phase2-validation linux-backend/tools/backend test`:
  Java 17 compilation, 15 tests pass, zero failures. Temporary build output only;
  permanent source worktree remains in the development directory.
- `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s linux-backend/tools
  -p test_benchmark.py -v`: 4 pass, 0 failures (0.084s). Fixture programs, no stream.
- Temporary Java review probe compiled against the preserved Phase 1 classes:
  Driver.launch throws LinkageError; uncaught handler observes LinkageError while
  Session.await returns cancelled=false, error=null. This confirms BACKEND-R2;
  it is not a passing regression or evidence of a native worker defect. Probe
  source/output stayed outside the repository. No fix applied in this review.
- No Gradle, native, package, compositor or physical gameplay tests run this turn.
  Earlier Phase 1 results remain dated evidence below, not newly established tests.

Final verification: all 21 original dirty files have exactly the initial path/hash
map; `git diff --exit-code b910ba25b -- linux-backend/src linux-backend/tools
linux-desktop app build-linux` passed. Both existing commits remain ancestors on
backend/phase1-interface. Markdown link checker over all 16 changed/new Markdown
files passed with zero broken links/anchors or structure warnings. Staged
whitespace check passed; changes are Markdown only.
No new GUI design document/sign-off supplied: compatibility is inferred from the
original Android settings, per-app, stream menu and quality contracts in this tree.
Benchmark preparation is not performance acceptance; all physical targets remain
pending. Original developer receives a concise shareable specification file; no
message/email or other remote write was sent.

## Backend Phase 1 local implementation — 2026-12-02

Explicit user assignment supersedes the earlier publication/branch instructions:
local `backend/phase1-interface` from `aedb5ff4c`, isolated worktree
`/tmp/delos-backend-phase1`; no push/tag/release until proposed interface agreement.
Original linux-native retains 13 modified tracked paths and eight untracked paths
reported at start. No original source was written. Its changes include GUI,
packaging and build edits plus FINAL_REPORT.md and the two unusual note filenames
already recorded in PROJECT_STATE.md. They are excluded from local commits.
`git apply --check /tmp/delos-phase1-integration.patch` in the original checkout
passed for the extraction's Main.kt/build.gradle patch; it was not applied there.
Compilation below is of the isolated baseline plus backend work, not the dirty GUI.

Implementation and limitations: [architecture](docs/backend/ARCHITECTURE.md);
contract: [API/IPC](docs/backend/INTERFACE_V1.md); commands and physical comparison:
[benchmarks](docs/backend/BENCHMARKS.md). Old Preview 32 publication evidence below
remains valid for that release; it does not describe this unshipped branch.

Actual checks:

- `linux-backend/tools/backend test`: javac --release 17, no Compose or downloads;
  15 tests, 0 failures. Includes normal/failed launch, error marker/nonzero exit,
  cancellation during launch/wait, repeated close, cleanup error, restart, unsupported
  codec/control/quit, version/config rejection, redaction and real child reaping.
- `python3 -m unittest discover -s linux-backend/tools -p test_benchmark.py -v`:
  4 pass, including timeout cleanup, output permissions, failure status and invalid
  conditions. Fixture programs only; not streaming performance evidence.
- Desktop wrapper `compileKotlin compileJava --offline --console=plain --no-daemon
  --max-workers=1`: BUILD SUCCESSFUL in 1m14s initially; retained heap/metaspace caps.
- Desktop wrapper `test --tests '*MoonlightQtWorkerTest' --tests
  '*SelectedApplicationTest' --tests '*FullscreenRegressionTest' --tests
  '*LinuxDesktopSettingsStoreTest' --tests '*LauncherTest'` with the common flags
  above and exclusions `-x configureMoonlightCore -x buildMoonlightCore
  -x configureSdlController -x buildNativeAdapters -x sdlVideoSmoke`:
  BUILD SUCCESSFUL in 1m29s. Parsed JUnit XML: 4+6+7+2+5 = 24 tests,
  0 failures/errors/skips. No compositor or physical gameplay claim.
- Exclusion evidence: no native/core source diff against aedb5ff4c; copied existing
  unchanged binaries into independent worktree build paths, never shared output
  directories. Worker `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`;
  core bridge `4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce`;
  SDL adapter `38319c4344d2edf027471aa52d673ba63cac924f913fe168a76244e78caf9a0b`;
  common C `0b98d08eed77e891d2a48733025b67cef403f5f9d10ec6ba40eff90e506a81b7`.
  Gradle's pinned-worker verification also passed. No native tasks or worker rebuild.
- Standalone `capabilities` and `verify-worker` commands passed; no session started.
- `git diff --check` passed. Final compile before the adapter cancellation guard also passed (52s); final
  adapter compilation/document link results recorded below.

Local implementation commit: `d1802cfce`. Final desktop compile after cancellation
guards: BUILD SUCCESSFUL in 35s. Final original-checkout patch applicability and
standalone capability/hash checks passed. Local Git author uses the same
`Codex <codex@localhost>` identity as recent commits via command-local options;
no global or repository configuration changed. Documentation validation:
`python3 tools/docs/check_links.py` over the ten changed/new Markdown files passed,
no broken links/anchors and zero structure warnings; staged diff whitespace check passed.

Physical baseline reproduction is prepared, not measured. Intel HD630 matched
Moonlight Qt runs, AMD/NVIDIA, Steam Deck Desktop/Gamescope, sustained playback,
audio, controllers, input-to-photon and actual normal/error fullscreen handoff
remain required. No source fetch, preview build, publication or package test was
performed because this is explicitly local backend development pending review.

## Preview 32 publication verified — 2026-12-02

Published [Preview 32](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-32)
at `dcb1bec781bc1d1f2bb8464155527fbbbc0c4515`. Public non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes and five downloaded
checksum sidecars verify the archives. Recursive source verification: 3,473 exact
committed blobs/modes. Full suite: 173 pass, zero failures/errors/skips; both
extracted runtime checks and virtual KWin normal/immediate-error return pass.
Twelve comparison PNGs include clearly labelled original artwork fixtures at all
three requested sizes. All 56 older distribution files retain saved hashes.

GitHub release API confirmed draft=false, prerelease=true and ten uploaded assets.
Compared each exact name/size/SHA256 digest with local bytes, then downloaded all
five sidecars and checked the corresponding archives. `git ls-remote linux`
confirmed branch and dereferenced preview-32 tag both resolve to the release
commit above at publication verification. Existing tags/assets unchanged; pushed
only linux-native and the new preview tag. Exact recursive source verification
includes all gitlink sources and executable modes.

Packages, DELOS/worker sources, screenshots/checksums and installation/known-issue
notes are available. No credential or local configuration included. Neither SGDB
key nor DELOS metadata URL was configured; live provider acceptance remains
pending. Physical P29–P32, HD 630 performance, audio/input, TV/Steam Deck and actual
Android-device comparison remain pending. Stop development for maintainer tests.

## Preview 32 development/package verification — 2026-12-02

Maintainer authorized Preview 32; previous physical acceptance remains pending.
Android review/configuration: UPSTREAM_SYNC.md. Current parity/contracts/limits:
docs/LINUX_UI_PARITY.md. No worker/native/Android edits. All 18 existing native/
worker/rollback baseline hashes match; 56 older distribution files independently
hashed for preservation. Worker remains 620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27.

Implemented optional SGDB static roles and DELOS IGDB service adapter; unique
exact-title matching, independent day freshness/60s failure backoff, bounded
atomic image cache/texture decode, 128MiB provider budget, cancellation for stream
priority. Sunshine disk art retained; nearby +/-8 decode window, two-item batches,
selected first, 48 covers/four enriched presentations in memory. Featured wide,
hero/logo/details, host/game glide and supported settings search across tabs added.

Evidence:

- Initial offline build stopped on uncached Gson annotation dependency. One
  deliberate dependency-resolution run fetched it, then Kotlin identified nullable
  selected title after hero optionality; fixed fallback. First full suite passed
  in 3m55s. No native/worker rebuild or clean invocation.
- Review found cancellation could start provider fallback after stream pause;
  deliberately stopped the first packaging invocation before any archive existed.
  Added cancellation generation/checks, selection disposal cancellation and blocking
  local HTTP regression proving no IGDB/image fallback request after cancellation.
  Also tested enabling a provider after unrelated fresh cache. Hero fixture text
  separated from transparent logo; game ring now follows actual focus.
- Final coordinated `./linux-desktop/gradlew test jar createDistributable
  writeLinuxTarChecksum packagedRuntimeSmoke --offline --console=plain
  --no-daemon --max-workers=1 -x buildNativeAdapters -x buildMoonlightQtWorker`:
  BUILD SUCCESSFUL in 4m15s, 12 executed/11 up-to-date tasks. JUnit totals 173,
  zero failures/errors/skips. Provider tests use local HTTP fixtures, not real
  SteamGridDB/IGDB credentials or service availability. Decode/window tests and
  twelve final PNGs at 1920×1080, 3840×2160, 1280×800 pass. Inspected library at all
  requested sizes; fixtures explicitly label original artwork and metadata.
- Portable smoke passes Java/jexec/jspawnhelper modes, real ProcessBuilder child,
  root/bin/usr-bin/PATH launcher/diagnostics resolution, JNI/core/SDL loading and
  pinned worker SHA. SDL sees zero controllers; not Xbox acceptance.
- Arch package and extracted smoke pass with the same runtime checks; no install.
- Final packaged JARs pass isolated virtual KWin fullscreen/decorations/floating
  size, normal handoff and immediate-error return in both modes. Temporary portal
  data retained in /tmp; no compositor state saved as preference.
- Gson/ErrorProne Apache notices already present in upstream bundled licenses.
  No API keys/service URL configured in environment; Android local.properties
  metadata URL absent (presence check only). No secrets persisted or published.

Logs live under /tmp/delos-p32*. Packages built once successfully; previous
artifacts preserved. Source/screenshot archives and publication verification follow.
Physical P29–P32, live provider service tests, actual Android-device comparison,
startup/scroll responsiveness and real HD 630 gameplay remain pending. Full
launch/exit choreography, manual/animated art picker, full metadata/search/impact
catalogue and eager row virtualization remain incomplete. Stop after publication.

## Preview 31 publication verified — 2026-12-02

Published [Preview 31](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-31)
at `b84f00b7d116b0050866736d2d20c1c451dd44b6`. Public/non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes, five downloaded sidecars
verify all archives. Recursive sources: 3,470 exact committed blobs/modes. Full
suite: 166 pass; focused capture/controller rerun: 3 pass. Both extracted runtime
checks and virtual KWin normal/immediate-error return pass. Twelve final comparison
PNGs cover 1920×1080, 1280×800 and 3840×2160. Physical acceptance remains pending.

`gh api repos/DELOS-STREAM/DELOS-linux/releases/tags/preview-31`: draft=false,
prerelease=true; all ten assets uploaded. Verified exact names/sizes/SHA256 digests
against local files, then downloaded all five SHA256 sidecars and checked archive
bytes. `git ls-remote linux` confirmed branch and dereferenced annotated tag both
b84f00b7d116b0050866736d2d20c1c451dd44b6 at publication. No existing ref/asset
moved or overwritten. Source helper and recursive blob/mode verifier passed.

Publication inputs: portable and Arch packages, full recursive DELOS source,
corresponding pinned worker source, twelve-PNG comparison archive, five relative
checksum sidecars and installation/known-issue notes. Final source/doc commit
pushed only to linux-native; new tag preview-31 pushed on that exact commit.
Stop development; maintainer physical acceptance of P29/P30/P31 and actual
Android-device comparison remain pending. No worker rebuild or physical claims.

## Preview 31 final packaging/capture checks — 2026-12-02

- Targeted `test --tests '*UiComparisonTest'` with common offline/one-worker/native
  exclusions passed: 3 tests, zero failures/errors/skips, 2m56s. Adds explicit SDL
  registry Down assertion to Resolution after initial focus frames; screenshot
  shows gliding ring on the row. Full 166-test reports preserved separately.
- Arch package build and extracted runtime smoke both exited 0; portable task
  assertions passed as recorded below. No package installed or overwritten.
- Final-JAR FullscreenSmoke under isolated virtual KWin exited 0: fullscreen,
  decorations/floating size, normal handoff and immediate worker error restoration
  pass in both modes. Temporary compositor data retained under /tmp to avoid the
  known portal-mount cleanup issue. Physical gameplay/focus remains pending.
- Twelve final PNGs captured at all three requested sizes; reviewed named host
  greeting/avatar/Pair circle, settings help and ring, side-overlay placement.
  No real Android-device capture. Source/screenshots and SHA verification follow.

## Preview 31 Android welcome and settings context — 2026-12-02

Maintainer explicitly authorized Preview 31 while P29/P30 physical acceptance is
pending. Android review/source comparison and deferred integration rationale:
UPSTREAM_SYNC.md and docs/LINUX_UI_PARITY.md. No Android/native/worker changes.
All 18 rollback/native/worker hashes from /tmp/delos-preview29-baseline.json match.

Implemented named greeting, original avatar profile chip and real profile
selection, Pair-new circle/manual-entry side layer, in-scene modal overlays,
settings current-tab label/value search, right help panel/compact dock, shared
settings ring with Android motion constants, bitrate network-cost bars. Original
device/help XML and avatar WebPs bundled. Sunshine shelf/artwork, window intent,
restore/disconnect and installed-launcher behavior preserved.

Validation:

- Early compile failed on unescaped Android `%1$s` in Kotlin; corrected. Next
  compileTest saw a helper added after main compilation began; finalized batch
  compiled together. No repeated successful packaging or native rebuild.
- Final coordinated `./linux-desktop/gradlew test jar createDistributable
  writeLinuxTarChecksum packagedRuntimeSmoke --offline --console=plain
  --no-daemon --max-workers=1 -x buildNativeAdapters -x buildMoonlightQtWorker`:
  BUILD SUCCESSFUL in 5m14s, 12 executed/11 up-to-date tasks. Saved final JUnit XML
  under /tmp/delos-p31-full-junit: 166 tests, zero failures/errors/skips. Session
  tool reported 143 after the successful summary; all task results verified.
- Portable runtime smoke passes executable Java/jexec/jspawnhelper, ProcessBuilder
  child, root/bin/usr-bin/PATH launcher and diagnostic symlinks, JNI/core/SDL load,
  pinned worker SHA. SDL has zero controllers: not physical Xbox acceptance.
- UiComparisonTest renders 12 offline adapter PNGs at 1920×1080, 1280×800 and
  3840×2160. Inspected host greeting/avatar/Pair circle, contextual settings and
  side overlay. These are Linux fixtures, not Android-device or Sunshine capture.
  Targeted follow-up saves explicit controller-Down row focus for the screenshots;
  its result and final Arch/compositor/publication checks follow below.

Remaining differences: dedicated hero/wide/logos, SGDB key/IGDB service adapters,
full impact/help catalogue/global search, host/cover glide and launch/exit motion.
Pending physical P29/P30/P31 acceptance includes KDE/TV and Steam Deck, real worker
return/focus, Xbox, audible audio and sustained Intel HD 630 VA-API/EGL; automated
assertions are not startup/performance/gameplay acceptance. Stop after publication.

## Preview 30 publication verified — 2026-12-02

Published https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-30
on `51bb9c1dd04fe8d7c72de1354f8293baf1131199`. Official linux-native and
dereferenced annotated tag matched that commit at publication verification.
GitHub API confirms draft=false, prerelease=true, ten assets uploaded; every
asset size and SHA256 digest matches local bytes. Downloaded all five sidecars
from GitHub and checked against their corresponding archives successfully.
Recursive DELOS source verification passed for 3,468 committed blobs/modes.

Branch push succeeded. First tag attempt omitted command-local identity and
failed; retried with `-c user.name=Codex -c user.email=codex@localhost`, no global
configuration change and no existing tag moved. Release created once with
`--verify-tag --prerelease`, installation/known-issue notes and ten assets.
Both package formats and sources plus twelve comparison PNGs are available.
No physical acceptance claimed; stop development for maintainer tests.

## Preview 30 UI parity increment — 2026-12-02

Maintainer authorized Preview 30; Preview 29 physical acceptance remains pending.
Android source/release review: UPSTREAM_SYNC.md. Comprehensive area comparison,
shared-source map and remaining differences: docs/LINUX_UI_PARITY.md.

Implemented Android standard/compact shelf selection, focus-ring viewport room,
stage-scaled card corners, shared host-circle size/gap/focus animation, reduced
host glow, compact host scrolling, full-row settings focus/glass with 18px gaps,
and retention of decoded Sunshine art across app-list refreshes. No backend,
native, Android source or worker changes. All 18 saved rollback/native/worker
hashes in /tmp/delos-preview29-baseline.json still match.

Checks and evidence:

- First test compile failed because CircleRowFit was added after source sync;
  fixed shared-source allowlist/accessor, then full suite passed (3m31s).
- After screenshot review corrected host glow/compact scroll and settings row
  focus. Final coordinated `./linux-desktop/gradlew test jar createDistributable
  writeLinuxTarChecksum packagedRuntimeSmoke --offline --console=plain
  --no-daemon --max-workers=1 -x buildNativeAdapters -x buildMoonlightQtWorker`
  reports BUILD SUCCESSFUL in 4m54s, 12 executed/11 up-to-date tasks. Final XML:
  165 tests, zero failures/errors/skips. Tool session later reported 143 after
  the successful summary; all named task outputs and runtime assertions verified.
- `UiComparisonTest`: 12 real Linux adapter captures, four views at 1920×1080,
  1280×800, 3840×2160. Offline fixture data; no Android SDK/device capture. Inspected
  handheld library/hosts/settings, desktop library/settings and 4K library. Initial
  missing backdrop in fixtures corrected. Remaining source/visual discrepancies
  documented; screenshots are release assets, never committed.
- `bash linux-desktop/package/arch/package-arch.sh` succeeded; extracted Arch
  `smoke-packaged-runtime.sh` passed. Both formats verify executable runtime files,
  real ProcessBuilder child, root/bin/usr-bin/PATH symlinks, JNI/core/SDL loading
  and pinned worker SHA. SDL reports zero controllers: not Xbox acceptance.
- Isolated virtual KWin using final packaged app JARs and FullscreenSmoke.java:
  fullscreen/decorations/floating-size, normal handoff and immediate-failure return
  pass in both modes. Cleanup could not remove temporary portal doc/by-app mount;
  harness cleanup status is not compositor assertion failure. Log in
  /tmp/delos-p30-compositor/result.log. No physical gameplay claim.
- Native exclusions justified by unchanged hashes and source diff. No clean,
  native/worker rebuild, package installation or system configuration change.

Release inputs: portable/Arch, recursive DELOS source, worker source, twelve PNG
comparison archive, relative SHA256 sidecars. Publication verification follows.
Physical Xbox, KDE TV, real disconnect/focus, audio, sustained HD 630 VA-API/EGL,
startup latency and Steam Deck acceptance remain pending for both previews.

## Preview 29 publication verification recovered — 2026-12-02

Supersedes the publication-next status below. No new application development or
package rebuild: Preview 29 already existed at continuation start. `gh api
repos/DELOS-STREAM/DELOS-linux/releases/tags/preview-29` confirms draft=false,
prerelease=true, eight uploaded assets. All asset sizes and GitHub SHA256 digests
match local bytes. `gh release download preview-29 --pattern '*.sha256'` to a
fresh /tmp directory succeeded; all downloaded sidecars match local archives.
`git ls-remote linux` confirms linux-native and dereferenced preview-29 both
`b508183fb1e4ae09362429e3cf616e6170c013b3`. Saved source verification reports
3,465 exact recursive committed blobs/modes. Existing JUnit XML totals independently
counted: 163 tests, zero failures/errors/skips; prior package/compositor logs
reviewed. No tests rerun because source and packaged bytes are unchanged.

Android refreshed to b1601e7cc (1.6.2); Android-only shader loading fix reviewed,
no applicable Linux change. Publication URL and pending physical acceptance are
in PROJECT_STATE.md and HANDOVER.md. Stop development for maintainer tests.

## Preview 29 development verification — 2026-12-02

Supersedes the unfinished-preview status in the workflow audit below. Publication
and source-archive verification follow this development gate; see current
[PROJECT_STATE.md](PROJECT_STATE.md) and [HANDOVER.md](HANDOVER.md).

Root-cause investigation: preserved existing draft and reviewed BUGS failed
approaches first. Original smoke exit `1` was from 19:13 on Dec 1; current adapter
source is 19:15 and JAR 19:16. No original stderr survives, so its exact cause
cannot be reconstructed. The unmodified current draft passed the original test.
A new control performs iconify and immediate restore in one EDT call: virtual
KWin leaves WM_STATE Iconic, `_NET_WM_STATE_HIDDEN`, AWT extended=1, and the test
fails at `immediate worker failure return`. The draft already waits for the
iconify acknowledgement before restoring; retained it without speculative edits.
Added an assertion requiring an actual deiconify event and restored compositor
state for fast failure in both window modes. Control fails; adapter passes.

Commands/results (linux-native, original draft plus focused test/packaging/docs):

- `git fetch origin --tags --prune`, release API/notes and full upstream delta
  reviewed before builds; Android 1.6.1, tip `b44b1e4a38e35f9dc62683c420206a4cfe230c96`.
  No applicable client changes; [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md).
- All 18 hashes in `/tmp/delos-preview29-baseline.json` match (rollback packages,
  core/adapters/worker); native sources unchanged. No native/worker rebuild.
- `./linux-desktop/gradlew test --tests '*LinuxDesktopSettingsStoreTest'
  --tests '*FullscreenRegressionTest' --tests '*LauncherTest' --offline
  --console=plain --no-daemon --max-workers=1 -x buildNativeAdapters
  -x buildMoonlightQtWorker`: exit 0, 34s, 14 tests, zero failures/errors/skips.
- Coordinated `./linux-desktop/gradlew test jar createDistributable
  writeLinuxTarChecksum packagedRuntimeSmoke` with the same common flags and
  exclusions: exit 0, 2m13s, 163 tests, zero failures/errors/skips (fresh JUnit XML),
  9 executed/14 up-to-date tasks. Existing memory limits/lock remain intact.
- `bash linux-desktop/package/arch/package-arch.sh`: exit 0, 24.01s. No install.
- `bash linux-desktop/package/linux/smoke-packaged-runtime.sh
  linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-29-x86_64.pkg.tar.zst`:
  exit 0. Both formats verify java/jexec/jspawnhelper/launcher modes, real child
  launch, root/bin diagnostics, temporary usr/bin links and unrelated-directory
  PATH launch, JNI/core/SDL and embedded worker SHA. SDL sees zero controllers;
  this is loading/initialization evidence only.
- Virtual compositor: isolated XDG directories, `QT_QPA_PLATFORM=offscreen
  dbus-run-session -- kwin_wayland --virtual --width 1280 --height 720 --xwayland
  --no-lockscreen --no-global-shortcuts --no-kactivities --exit-with-session`
  running JDK17 `FullscreenSmoke.java` with extracted portable `lib/app/*` and
  `-Dskiko.library.path` set there: exit 0. Fullscreen atom/monitor coverage/zero
  extents/floating-size restore, normal and immediate-error simulated handoff
  pass in both modes. `--reproduce-immediate-restore` control exits 1 as expected.
- JNA artifact SHA256 matches JNA_NOTICE; both JARs contain AL2.0/LICENSE.
  Packaged app includes DELOS GPL and upstream/worker/JNA attribution.

Initial sandbox attempts could not bind D-Bus or initialize Gradle lock networking;
reran those operations with approved escalation. No configuration/dependency
changes. First diagnostic rerun reused the old script and overwrote its result;
original exit `1` remains recorded above/in the prior audit. Subsequent logs and
results are separate under `/tmp/delos-p29-resume`, excluded from Git.

Physical acceptance remains pending in [TESTING.md](TESTING.md#evidence-and-acceptance):
4K TV/menu/installed launch, restart/reboot/F11/Settings, real worker return/focus,
Xbox navigation/discovery, pairing/audio/Tailscale, Windows app attribution and
sustained VA-API/EGL gameplay. No new hardware gameplay or startup performance
claim. Preserve rollback artifacts; stop after publication for maintainer tests.

## Workflow and build audit — 2026-12-02

Documentation-only milestone; application baseline remains Preview 28
`ae75b5aab40c524bbe609bcca4507d6e63d792df`. The unfinished Preview 29 source/test/
packaging changes are preserved outside this commit. No Preview 30, application
fix, native rebuild, full test rerun, packaging, installation or new release.

AGENTS.md now routes agents to task-specific documents and defines the mandatory
investigate/test/document/handover/commit/publish workflow. Current readiness and
remote/release audit: [PROJECT_STATE.md](PROJECT_STATE.md). Component map and
reasoning: [ARCHITECTURE.md](ARCHITECTURE.md), [DECISIONS.md](DECISIONS.md).
Active defects/failed approaches: [BUGS.md](BUGS.md). Procedures/hardware:
[TESTING.md](TESTING.md), [RELEASE_PROCESS.md](RELEASE_PROCESS.md). Continuation:
[HANDOVER.md](HANDOVER.md). These are the current owners; old sections below
remain dated evidence and do not override current status or build instructions.

Both official remotes were fetched without merging/rebasing. Android remains
v1.6.1; the one new commit after the draft P29 review is Discord-bot-only and
does not apply to Linux. The draft UPSTREAM_SYNC.md entry is preserved unchanged.
GitHub Preview 28's pre-release status and resolved tag commit were verified;
all six uploaded asset digests match local bytes. The missing explicit recursive
DELOS source asset is recorded for future release completion, not retroactively
overwritten. All 18 prior P29-baseline artifact/native hashes match; the approved
worker checksum is unchanged. DMI, CPU/RAM, GPU/i915, OS/kernel, installed desktop/
graphics/Java packages and Moonlight Flatpak were inspected; no controller,
display or gameplay acceptance was performed.

Four serial offline probes ran without compiling/packaging. Worker checksum task:
40.12 s without configuration cache, 22.89 s storing it, 6.71 s reusing it.
Release-graph dry run: exit 1 in 11.57 s, three packaging tasks capture unsupported
script objects. This is a compatibility finding, not a release-build failure or
a measured full-build speedup. Commands, limits and ranked recommendations are
in [the build audit](docs/LINUX_BUILD_PERFORMANCE.md). Build defaults stay unchanged.

Saved P29 JUnit XML reports 163 passing tests from 2026-12-01; not rerun here.
Saved compositor-smoke exit `1` is unresolved with no diagnostic output found.
No new physical test is claimed; next focused task is that failure's root cause,
only on the maintainer's next assignment. A completed preview must still be
published with pending physical acceptance disclosed, then development stops.

Validation: `git diff --check` and the staged equivalent passed. The repository
Markdown checker passed for all 11 intended documentation files, with no broken
links/anchors or structure warnings. Staged scope was checked explicitly; all
19 pre-existing files other than the consolidated AGENTS.md retain their initial
hashes. The pre-existing application draft remains uncommitted.

Documentation commit `c813ccfdeed4a843056716d5daf8d04e6fd1fcf5` was pushed normally
to the official `linux` remote's `linux-native` branch. GitHub's branch API returned
that exact SHA after the push. No tag or new preview release was created. This
delivery-record follow-up changes documentation only; use the remote branch for
its final commit SHA.

## Preview 28 — Android GUI parity and upstream v1.6.1 (2026-12-01)

Continues from Preview 27 commit `7ad1f57d7a1ce5c4b7915db0c5a7b3a0eda8b0c7`.
Android upstream was fetched before changes. The latest stable release and
reviewed tip are v1.6.1, commit
`05deaf74c04e58781f19933e7859ed03492482d4`; previous review was
`8742cee0efbebc49a1a9a29ceb146f28d89fb941`. Review details and exclusions are
in [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md). No Android merge/rebase occurred.

Preview 28 is a UI-only parity pass. The real host library now consumes the
original Android `HomeCompact` layout to scale shelf card dimensions and spacing
for short, 1080p and 4K stages. Selected Sunshine art is more visible behind the
title. The host chooser scales its circles for short displays. Settings tabs use
the original Android icon order, and the library displays A/Launch and B/Back
prompts. Existing Preview 27 focus ownership, stable identity, modal navigation,
authenticated launch verification and settings persistence are preserved.
No Moonlight worker, decoder, renderer, audio or network code was changed.

Regression coverage checks home geometry at 1280×800, 1920×1080 and 3840×2160,
and Compose rendering of the live library at Steam Deck and desktop dimensions.
The full suite passed **151 tests, 0 failures, 0 errors and 0 skipped**. The
single offline Gradle invocation completed in 3m43s; native adapters and Moonlight
core were up to date, and no worker or native rebuild occurred. The packaged
runtime smoke verified executable modes for `java`, `jexec`, and `jspawnhelper`,
started a `ProcessBuilder` child, and resolved both diagnostic launcher paths.
The Arch package build completed in 16s. Tarball, Arch package, and worker source
archive checksum sidecars each verified successfully.

The bundled worker SHA256 remains
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`; the packaged
worker matches it. The packaged `libdelos-core-bridge.so` also matches the built
bridge (`4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce`).
Artifacts are listed in `linux-desktop/build/distributions/`:

- `delos-linux-1.3.3-preview-28-x86_64.tar.gz`
- `arch/delos-linux-preview-1.3.3.preview-28-x86_64.pkg.tar.zst`
- `moonlight-qt-v6.2.0-delos-worker-source-preview-28.tar.gz`

Physical review of the visual changes and controller behavior remains pending;
the Steam Deck has not been tested. The Compose rendering test is not a physical
display or gameplay test. Preview 28 is a development pre-release, not a claim of
complete Android parity.


## Preview 27 — upstream review, controller focus and launch identity (2026-12-01)

Started from Preview 26 commit `cab46a5fb99c41008cf37565428188d99a633aad` on
`linux-native`. The maintainer's Preview 26 physical results supersede the
pending-test statements in the historical sections below: first Compose frame
2,114 ms, visible window 2,885 ms, retained host/pairing credentials, Docker
interface filtering, Tailscale discovery, smooth GoldenEye gameplay and clean
worker/application shutdown. Hardware: CachyOS/KDE Wayland, i5-7500, Intel HD 630,
8 GB, Xbox Elite; no NVIDIA GPU. Reboot-cold startup has not been tested.

Android upstream was fetched before edits/compilation. Latest stable release is
1.6.0, release SHA `f3c5b162f2c414416dd8ee13113f5dc0118c30ce`, reviewed tip
`8742cee0efbebc49a1a9a29ceb146f28d89fb941`, prior review
`970cc272f319d76ac91b76df3f05ba8178b41516`. [UPSTREAM_SYNC.md](UPSTREAM_SYNC.md)
records the review, adapted background artwork decoder, Android exclusions and
deferred features. AGENTS.md and the permanent Linux release checklist now
require this review before every preview/release, even with no upstream changes.
The Android tree was not merged/rebased or replaced.

Controller root causes: late-composed hosts appended after footer controls;
no-focus movement skipped index zero; unkeyed host/app loops reused positional
focus; root/item initial-focus effects competed; overlays shared a global list.
Preview 27 uses explicit logical row/column order, stable host/app keys, per-screen
restoration and modal isolation. First focus prefers a paired PC, A activates its
current callback, discovery refreshes preserve focus and returning restores its
identity. Keyboard arrows are consumed once by the focused control; SDL coalesces
identical directional actions within one poll without changing repeat timing.
Settings/profile/exit/quit flows were audited; Add PC supports controller address
entry. See [diagnostics](linux-desktop/package/linux/CONTROLLER_AND_LAUNCH_DIAGNOSTICS.md).

GoldenEye/Cemu remains physically unresolved. The selected `1801956417` ID is
stored with the title/UUID, artwork is keyed by host+ID, and IDX is not a launch
identifier. The native path sends the ID directly. The pinned worker accepts a
CLI title and resolves a case-insensitive name to an NvApp ID; its profile is
seeded with the selected tuple. Fresh authenticated preflight now rejects stale
or ambiguous mappings and logs non-secret associations. Missing UUID is valid.
Android uses its selected NvApp ID; standard Moonlight Qt's CLI uses the same
name lookup as the worker. These are source comparisons, not live A/B results.
The diagnostics document specifies Windows app-list/config/log evidence needed
to prove the outgoing worker appid and distinguish a wrong launch from a displayed
process name. No worker modification was justified or performed.

Build command (offline, one Gradle worker, existing 1536 MiB JVM / 768 MiB test caps):

```sh
./linux-desktop/gradlew test jar createDistributable writeLinuxTarChecksum packagedRuntimeSmoke --offline --console=plain --no-daemon --max-workers=1 -x buildNativeAdapters -x buildMoonlightQtWorker
linux-desktop/package/arch/package-arch.sh
```

The desktop wrapper now holds a checkout lock. A second nonblocking lock attempt
was rejected while the build ran; no second Gradle invocation was launched.
The initial sandbox attempt exited before compilation because Gradle could not
open its local lock socket; the authorised build required sandbox escalation for
local sockets. One compiler error (focus-registry declaration scope) was fixed
before retrying the terminated build. Successful native tasks were never rerun.
No system package/configuration changes, installs, pushes or publication.

Verification completed on 2026-12-01. The full Linux suite passed 149 tests
(132 prior tests and 17 new tests), with zero failures, errors or skips. SDL's
dummy renderer presented all 24 submitted frames. The successful Gradle build
took 201.67 s and Arch packaging took 20.65 s (222.32 s combined). There were
no concurrent Gradle builds, no clean build and no native compilation. The
later verification used the existing archives and did not run Gradle again.

Both extracted packages loaded the JNI bridge, adjacent Moonlight core (three
stages), and SDL. Both launched a ProcessBuilder child. The portable root and
installed-bin diagnostics paths passed, as did the diagnostics launcher in the
extracted Arch package. The runtime `bin/java`, `lib/jexec` and `lib/jspawnhelper`
and launchers were mode 0755. Both app JARs contained the verified worker with
SHA256 `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
The portable bridges matched the existing native build outputs. The GPL license,
worker provenance, patch and recursive corresponding sources were present.

One self-closing graphical smoke of the extracted portable package on KDE Plasma
with isolated preferences and zero saved hosts reached first Compose frame at
1,981 ms and AWT window mapping at 2,720 ms, measured from JVM entry. The SSH
environment initially lacked a display setting. The measurement used the active
local display. Reboot-cold startup and physical presentation remain outstanding.

**Worker wire check.** A standalone integration test ran the pinned executable
against a loopback test host requiring mutual TLS. The packaged client fetched
16 app records. The cached GoldenEye tile had a different IDX from the fresh
record and neither supplied a UUID. The host received exactly `/launch` with
`appid=1801956417`. Cemu was present under a different ID. The fixture then
refused streaming. The headless SDL dummy backend could not reach launch; the
test passed with the local display backend. No live Windows or gameplay
comparison was made. To reproduce from the repository root in a graphical
session with JDK 17, set `app` to the extracted portable package directory:

```sh
java -Xmx256m -cp "$app/lib/app/*" linux-desktop/tools/WorkerLaunchSmoke.java linux-desktop/build/native/delos-stream-worker
```

Preview 27 artifacts under `linux-desktop/build/distributions/` (all adjacent
relative-filename SHA256 sidecars verified):

| Artifact | SHA256 |
| --- | --- |
| `arch/delos-linux-preview-1.3.3.preview-27-x86_64.pkg.tar.zst` | `a80d55742b9831b1e80b5ba36725c6ec91e43b5f0b61fc8081fffc93718ac89c` |
| `delos-linux-1.3.3-preview-27-x86_64.tar.gz` | `7684bad2cabce42867524bc59d677bf8bef47b4a7656b169efddbfe86ec6fe03` |
| `moonlight-qt-v6.2.0-delos-worker-source-preview-27.tar.gz` | `48b3bb99200f61dd4bf83a8a2febfc3daf6897c0976c09cd3caa1fa48864aef1` |

Manual Arch installation and rollback, from the repository root:

```sh
cd linux-desktop/build/distributions/arch
sha256sum -c delos-linux-preview-1.3.3.preview-27-x86_64.pkg.tar.zst.sha256
sudo pacman -U ./delos-linux-preview-1.3.3.preview-27-x86_64.pkg.tar.zst
# Roll back to the verified Preview 26 when needed
sudo pacman -U ./delos-linux-preview-1.3.3.preview-26-x86_64.pkg.tar.zst
```

The original Preview 25 and 26 portable and Arch packages matched their pre-build
hashes after packaging.

The P25 physical baseline remains 59.11 render FPS, 0.57 ms decode, 2.45 ms render,
1 ms network, 0% frame loss and 0.05% jitter loss. Unchanged worker/native binaries
preserve the tested decode/presentation implementation; they do not establish
Preview 27 live performance. Required next tests: Xbox D-pad/stick/A/B through
all screens and modal dialogs, discovery updates and return focus, reboot-cold
startup, fullscreen/F11/persistence, Windows GoldenEye identity, sustained
VAAPI/EGL/audio/gameplay and clean shutdown. SteamGridDB/IGDB, full per-game
settings, stream overlays/keyboard and PyroWave/SGSR UI work remain deferred.
No Steam Deck or other-GPU physical tests were run. **Do not publish Preview 27
until the maintainer completes physical acceptance.**

## Preview 26 — startup, fullscreen and discovery (2026-12-01)

Preview 25 has passed physical gameplay testing. Recorded on the CachyOS Intel
HD 630 / KDE Wayland machine at 1080p60: incoming 59.15 FPS, decoding 59.15 FPS,
rendering 59.11 FPS, average decode 0.57 ms, render 2.45 ms, queue delay
0.17 ms, network latency 1 ms, network loss 0%, jitter loss 0.05%. The Preview
25 worker is reused unchanged in Preview 26; verified SHA-256 remains
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.

Preview 26 work: saved known hosts and pinned certificates are inspected before
startup. When a paired host exists, initial navigation goes directly to PC
selection; first-run onboarding remains when no paired host exists. Back from
PC selection offers exit confirmation for a paired installation. The window
uses the official DELOS icon and persisted fullscreen/windowed choice with F11
support. Startup timestamps separate configuration read, Compose launch, first
commit, first draw start, draw completion and AWT window mapping. The packaged
window smoke waits for AWT mapping (bounded at 12 seconds) rather than assuming
a draw callback made the window visible. The earlier 43.383-second observation
occurred during duplicate-build machine contention. A later P25 run measured
Compose launch at 184 ms and a first draw callback at 4,165 ms, but the prior
smoke's immediate visibility check did not measure actual window mapping.
Preview 26's cold graphical smoke mapped at 17.343 s and missed the target; a
subsequent run mapped at 2.580 s, with first draw callback at 2.359 s. In the
second run, settings, saved host records and paired identity checks took 1 ms,
14 ms and 40 ms respectively; profile model loading was 0 ms, and the Contour
Skia RuntimeEffect compiled in 9 ms. These measurements rule out those
operations as the source of the 17 s cold delay, but do not identify the cause.
The packaged runtime has no `jdk.jfr`, so JFR sampling could not be enabled.
Reliable cold-start under five seconds remains unresolved.

mDNS selection excludes Docker/container bridges while retaining Tailscale,
WireGuard and other eligible interfaces. Validation is coalesced per service
while in flight and successful resolution suppresses interface aliases for 60
seconds. Existing failure cooldown and host probing remain. Regression tests
cover this policy and paired-host startup routing. The final serial, one-worker
final code test/JAR/distribution/runtime-smoke run passed 132 tests with zero failures,
errors or skips in 2m22s. SDL dummy presentation delivered all 24 submitted
frames. Extracted tar/package smoke confirmed ProcessBuilder child launch,
JNI/core/SDL loading, launcher resolution and executable `java`, `jexec` and
`jspawnhelper` (0755). The native bundle task was up-to-date and the explicit
worker hash assertion passed; no worker or native adapter compilation ran.
Preview 25 artifacts remain intact. The final Arch package is `1.3.3.preview-26`;
its runtime modes and diagnostics launcher were inspected, and an extracted
package smoke launched a ProcessBuilder child and the bundled JNI/core/SDL
libraries. Packaged and built worker hashes matched exactly.

Preview 26 artifact SHA-256 values (all relative-name sidecars verified):

- Portable tarball: `5bc2a7b24de06e492f523cca8fc39928a920d7389a5d4483a547d3fd8f17f13f`
- Moonlight Qt corresponding-source archive: `48b3bb99200f61dd4bf83a8a2febfc3daf6897c0976c09cd3caa1fa48864aef1`
- Arch package: `8421aec4dd0d9a8175da76e9c11f13e734187c9e783d53ea019d824e435209ef`

Install manually with `sudo pacman -U
linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-26-x86_64.pkg.tar.zst`.
Rollback with `sudo pacman -U
linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-25-x86_64.pkg.tar.zst`.
No installation, system configuration change, or remote publication was made.

## Preview 25 — release preparation (2026-11-30)

Preview 24 has now been physically tested on the CachyOS Intel HD 630 / KDE
Wayland machine. Reported gameplay measurements: incoming 59.06 FPS, decoded
59.06 FPS, rendered 57.81 FPS, network frame loss 0.00%, jitter frame loss
0.10%, average network latency 1 ms, average queue delay 0.22 ms and average
render time 2.68 ms. VA-API decoding and EGL/GLES rendering were physically
confirmed for that system. This does not establish compatibility on other GPUs
or display servers.

Preview 25 release fixes: a DELOS shell launcher invokes the bundled JDK Java
executable directly, avoiding the JDK jpackage native launcher. The available
core-dump stack attributed the reported pure-virtual abort to
`__cxa_pure_virtual` called by `Logger::log` from `libapplauncher.so` during
native launcher teardown. The distribution copies the Java executable into
the runtime and its extracted-package `ProcessBuilder` smoke successfully
started a child through `lib/jspawnhelper`; no pure-virtual/terminate message
was emitted. Tar packaging explicitly preserves execute permission for
`java`, `jspawnhelper`, `jexec` and launchers; the Arch package repeats the mode
fix and was inspected to confirm all three runtime files are mode 0755.

Normal startup now skips legacy renderer discovery/benchmarks for the bundled
Moonlight worker, while explicit graphics diagnostics and the experimental
`DELOS_STREAM_ENGINE=native` path retain them. The diagnostics launcher supports
both app-image and installed `bin/` locations. Frame pacing is stored as a
preference, defaults Off (matching Moonlight Qt), and is sent identically in the
worker command and QSettings profile. Startup diagnostics report JVM entry,
Compose launch and first Compose frame callback against a five-second target;
the callback is not proof of compositor presentation.

Verification: the single capped offline build forced the regression suite,
JAR, distribution and package smoke to run while excluding
`buildMoonlightQtWorker`, `buildNativeAdapters` and source re-archiving. It
completed with 129 tests, zero failures/errors/skips; the SDL dummy-driver
smoke rendered 24/24 frames. The extracted tarball smoke verified `bin/java`,
`lib/jexec` and `lib/jspawnhelper` as executable, launched a real
`ProcessBuilder` child, and tested both app-image-root and installed-bin
diagnostic launcher locations. The Arch package built successfully. Embedded
Moonlight worker SHA-256 matches the known-good Preview 24 worker
(`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`) restored
from the checksum-verified Preview 24 package, avoiding an unverified worker
variant. The embedded native core bridge matches its build output
(`4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce`).

Preview 25 release artifact SHA-256 values:

- Tarball: `1cfc7f396ef21073c50dcb819c1d9a9bec1d91885b14dff770533d9f05ee6440`
- Moonlight Qt corresponding source: `e15dc9274272df98f05fe327d83cd5612e37546ff391846160a7553dbfb19a26`
- Arch package: `1b5b8fb9fecc77b3716f817d2c2a83012014cfcc944051caa636ce1dc964a024`

All three checksum sidecars verified. Preview 24 tarball and package were
preserved. The Preview 25 Compose draw timing was measured during the Preview 26
startup investigation, but AWT mapping was not measured. No remote push was
performed.

Release repository audit: `origin` still points to the Android repository and
`linux` to the official Linux repository; neither was contacted or pushed.
Tracked-file/history scans for private-key headers and common Git/API tokens
found no embedded credential. The one matching historical commit is the
Moonlight worker test, which generates its client identity under a JUnit temp
directory and asserts serialized PEM markers; no real private key is stored.
The tracked `tools/metadata-worker/set-secrets.ps1` is an uploader that reads
environment variables or ignored `local.properties`; it contains no values.
No private key/certificate/config files or native/release build outputs are
tracked; `gradle/wrapper/gradle-wrapper.jar` is the intentional Gradle wrapper.
Moonlight Qt v6.2.0 and recursively pinned source, its GPL-3.0 license,
provenance and DELOS patch are included in the corresponding-source archive.

## Preview 24 — DELOS-owned Moonlight worker integration (2026-11-30)

Changed the default launch route from DELOS's experimental native renderer to
an internally bundled Moonlight Qt v6.2.0 streaming worker. The worker source is
the upstream submodule pinned at `de2467e433821664cdd2224aad8c89a625be1ad9`,
plus `linux-desktop/native/moonlight-qt-delos-worker.patch`. Worker mode hides
Moonlight's QML window and dialogs and labels the SDL game window for DELOS.
DELOS continues to own host selection, library, pairing identity and session
confirmation. Set `DELOS_STREAM_ENGINE=native` only to use the experimental DELOS
renderer rollback path.

`MoonlightQtWorker` resolves a bundled executable from the JAR (or the local
Gradle build output), stages existing pairing material in a private temporary
profile, and removes the profile after the child exits. It no longer requires a
separate Moonlight installation or the previous `/tmp/delos-moonlight-build`
path. Normal Disconnect does not pass `--quit-after` and sets
`quitAppAfter=false`; the host application remains running. Worker error records
are consumed by DELOS and shown in the DELOS shell. The worker build script and
Gradle task cap native builds at two jobs. Runtime Qt, SDL, FFmpeg, audio and
graphics libraries are package dependencies; they are not bundled.

The application resources include Moonlight Qt's GPL-3.0 license, exact DELOS
patch and source provenance. The Arch package also carries a checksummed archive
of the pinned Moonlight Qt tree and recursive dependencies to accompany the
worker binary. No push or publication has been performed.

Android library parity adjustments in this milestone increase selected hero
art visibility, reduce the title/shelf gap and remove raw host app IDs and
redundant technical badges. The full Android library/settings parity work is
still outstanding; see `linux-desktop/ANDROID_INTERFACE_PARITY.md`.

Build commands: `./linux-desktop/gradlew clean test jar --console=plain
--no-daemon --max-workers=1 --offline`, then
`./linux-desktop/gradlew createDistributable writeLinuxTarChecksum
--console=plain --no-daemon --max-workers=1 --offline`; package with
`linux-desktop/package/arch/package-arch.sh`. Clean verification passed on
2026-11-30: 128 tests, zero failures/errors/skips; SDL smoke 24/24; bundled
worker compiled from the pinned source, JAR creation succeeded, and the native
bundle smoke loaded the core bridge. The worker linked with no missing `ldd`
dependencies. The package, tarball and corresponding-source archive checksums
verified. The installed package contains the diagnostic launcher. Embedded
worker, core bridge and controller bridge SHA-256 values match their rebuilt
files exactly. Package checksums:

- Tarball `7648f3cdac55e651bc0449037a985696e09710721a8ee995cc2b98aec02bf6ca`
- Moonlight worker source `e15dc9274272df98f05fe327d83cd5612e37546ff391846160a7553dbfb19a26`
- Arch package `361189f4686f741b81bd10f7aeff2e09a6a996449cafae03554363426c7341c5`

Rebuilt embedded hashes: worker `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`,
core bridge `4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce`,
and SDL controller `38319c4344d2edf027471aa52d673ba63cac924f913fe168a76244e78caf9a0b`.
Physical CachyOS verification is still required for hidden worker mode,
integrated game launch, 1080p60 playback, audio/input handoff, disconnect
behavior and repeated sessions. BUG-010 and BUG-014 remain open.

## Android interface parity — Linux adaptation pass (2026-11-29)

Compared the desktop shell with Android `origin/main` at
`970cc272f319d76ac91b76df3f05ba8178b41516` and its current GUI, shell, screen
shape, motion, controls, home and settings specifications. `linux-desktop` now
uses Android's circle-based host selection, official shared home cover geometry,
focused-game title/metadata hierarchy, dynamic blurred selected-artwork
backdrop, animated accent focus, Xbox A launch hint, home navigation actions,
profile selection and the eight official settings categories. The desktop
source sync continues to reuse original design tokens, fonts, symbols, stage
planning and pure layout logic without adding an Android SDK dependency.

This is a parity pass, not a claim of full Android UI equivalence. Linux uses
the available host box-art as the hero fallback. Separate SteamGridDB cover,
logo and hero assets, IGDB/SteamGridDB metadata, overview/filter/context-menu
flows, profile avatar management, and the full Android settings catalog/search
remain unported. The exact mapping and remaining work are in
[`linux-desktop/ANDROID_INTERFACE_PARITY.md`](linux-desktop/ANDROID_INTERFACE_PARITY.md).
Headless Compose checks cannot verify 1080p visual parity, controller comfort
from television distance, or Steam Deck scaling; physical display review is
still outstanding.

Verification for this pass: `./linux-desktop/gradlew test jar --console=plain
--no-daemon --max-workers=1 --offline` passed after retaining the existing
controller activation regression unchanged (125 tests, 0 failures/errors or
skips). The SDL dummy-driver smoke rendered 24/24 frames. These checks validate
headless composition and wiring only; no physical screenshot or live Sunshine
session was run in this build environment.

## Moonlight Qt native session reuse experiment (2026-11-29)

Reviewed the locally downloaded Moonlight Qt v6.2.0 source at commit
`de2467e433821664cdd2224aad8c89a625be1ad9`, its GPL-3.0 license, Linux build
configuration, CLI launch path, `Session`, SDL window, FFmpeg renderer/VA-API
sources and frame pacer. The end-to-end native session is tightly coupled to
Moonlight's SDL window and lifecycle; extracting only decoder/render classes
would repeat the ownership/context problems. A full upstream native build
completed in `/tmp/delos-moonlight-build` with no more than two build jobs.
This was source compilation only; no streaming session was started.

Added an opt-in `MoonlightQtWorker` process adapter and Kotlin tests. Set
`DELOS_STREAM_ENGINE=moonlight-qt` and `DELOS_MOONLIGHT_WORKER=/path/to/moonlight`
to exercise it. It stages DELOS's existing paired identity, pinned host
certificate and selected real app in a private temporary QSettings profile, then
lets the upstream CLI own the full SDL/FFmpeg/VA-API/EGL/audio/input session.
DELOS pauses discovery/artwork and hides its own window for the worker lifetime;
when the process exits, it removes the staged identity copy and returns to the
real host library. Default streaming still uses the current DELOS path pending
physical verification. The experimental subprocess's Qt/QML confirmation UI
is visible during setup/errors; a reduced DELOS-branded worker target is needed
before considering this a release architecture. DELOS `AUTO` decoding maps to
Moonlight's own `auto` policy; a forced-software preference maps to `software`.

The compatibility and license findings, reference pin, current dependency set,
test command and physical verification status are in
[`linux-desktop/MOONLIGHT_QT_REUSE.md`](linux-desktop/MOONLIGHT_QT_REUSE.md).
Moonlight's GPL-3.0 terms are compatible with the repository's GPL-3.0-or-later
license when the applicable notices and source obligations are retained. The
reference build and binaries are temporary research output and are not committed
or packaged. No external repository was changed.

Verification: `./linux-desktop/gradlew test jar --console=plain --no-daemon
--max-workers=1 --offline` passed with 128 tests, zero failures/errors/skips;
the SDL dummy video smoke passed 24/24. The experiment's process creation,
QSettings acceptance by the actual Moonlight binary, live authentication,
launch/resume, controller handoff, video/audio output and teardown have not yet
been physically verified.

## Preview 23 — EGL ownership and live renderer selection (2026-11-29)

Preview 23 addresses two reported graphics defects. Startup diagnostics and live
stream construction now use one renderer-to-presentation mapping, and the exact
selected route is passed through `NativeMoonlightConnection` to JNI. The
regression test exercises selection with and without an SDL benchmark entry and
checks that an explicit Compose override is preserved.

The EGL capability probe now unbinds its temporary context before destroying
it. Live EGL setup avoids an unnecessary make-current when SDL has already made
the new context current, records SDL's original EGL error text at the failing
operation, and unbinds before context transfer. A dedicated native render
thread binds the context and owns DMA-BUF import, GLES rendering, and swaps;
frame callbacks enqueue retained AVFrames on the bounded newest-frame queue
instead of scheduling rendering on the AWT/Compose thread. SDL window creation
and teardown stay on their owner thread. Preview 22 remains available as the
rollback release.

Verification: `./linux-desktop/gradlew test jar --console=plain --no-daemon
--max-workers=2 --offline` passed with 125 tests and zero failures, errors, or
skips; the native bridge linked successfully. This does not verify EGL context
handoff, NV12 DMA-BUF import, compositor presentation, or sustained 1080p60
playback on CachyOS. BUG-010 remains open. The user-provided SIGABRT/pure-virtual
launcher issue remains a separate investigation and is not masked by this fix.

Preview 23 builds use:

- `linux-desktop/build/distributions/delos-linux-1.3.3-preview-23-x86_64.tar.gz`
- `linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-23-x86_64.pkg.tar.zst`

Verification completed 2026-11-29: `test jar createDistributable
writeLinuxTarChecksum` passed (125 tests, zero failures/errors/skips); SDL dummy
video smoke passed with 24/24 frames. Native bridge rebuilt and linked. The
package diagnostic launcher and graphics/release documentation are present.
Tarball SHA-256:
`a4e5f1b0aa1c75b196780ce0505f196467d532739898c5cc9ec32c46d3fff2cc`; package
SHA-256:
`6d39d4228c8a97521fee5990ce81b799f073a59038dbacc3ad037c0d555eeb46`.
Both checksum files verify. The embedded `libdelos-core-bridge.so` matches the
rebuilt library (`4204140561356dc3e167c1735cf72b3b72e9842a473cb1a6257a508115f168ce`),
and the controller bridge also matches. Preview 22 remains available for
rollback; Preview 23 has not been installed or physically tested.

## Preview 22 — VA-API DMA-BUF presentation and library artwork (2026-11-29)

Preview 22 adds an experimental live presentation route for NV12 VA-API
surfaces: Moonlight Core → FFmpeg VA-API → `vaExportSurfaceHandle()` DRM PRIME
composed layers → EGL DMA-BUF `EGLImage` → GLES external texture → fullscreen
SDL window. The decoder retains an `AVFrame` reference, exports/validates the
DRM object/plane metadata and modifier, and holds its frame, exported descriptors
and EGL image until the GLES fence signals. The input queue is bounded to two
latest-wins frames and the in-flight GPU queue to four. Unsupported/nonlinear
modifier import, export, image creation or GLES rendering rejects this path and
falls back to the existing BGRA/Compose route. No VA-API-to-CPU transfer is
performed after a frame is accepted by the direct EGL route.

This is a first experimental implementation, not a resolution of BUG-010. The
physical CachyOS Wayland run must establish successful context transfer and
NV12 surface import and confirm moving gameplay remains visible at 1080p60.
Preview 23 keeps the SDL window lifecycle on its owner thread and moves EGL/GLES
frame work and swaps to a dedicated context-owning presentation thread. EGL
probing reports API/format availability, not proof of a live VA-API import or
panel presentation. The old software and Compose paths remain available for
fallback/comparison.

Source review used Moonlight Qt 6.2.0 (`v6.2.0`,
`de2467e433821664cdd2224aad8c89a625be1ad9`), particularly its `vaapi.cpp`,
`eglimagefactory.cpp`, `eglvid.cpp`, `renderer.h` and frame pacer. Its design
confirms VAAPI composed-layer export, DRM modifier/plane-aware EGL import,
YUV sampling, retained frame ownership and bounded frame pacing. Moonlight Qt
is GPL-3.0; no source files were copied into this implementation and the Linux
application remains GPL-3.0-or-later. References: [Moonlight Qt renderer
directory](https://github.com/moonlight-stream/moonlight-qt/tree/v6.2.0/app/streaming/video/ffmpeg-renderers)
and [Moonlight Qt license](https://github.com/moonlight-stream/moonlight-qt/blob/v6.2.0/LICENSE).

The home library now fetches actual paired-host box art progressively for every
visible app rather than downloading only the focused title. Existing per-host
serialization, global concurrency limit, XDG artwork cache, session preemption
and placeholder fallback remain in use. SteamGridDB/IGDB metadata and richer
Android-equivalent animated library detail panels are still outstanding.

Preview 22 clean verification: `clean test jar createDistributable
writeLinuxTarChecksum` succeeded with 124 tests, 0 failures/errors/skips. Native
SDL smoke drew 24 frames; its dummy-driver software benchmark reported about
60 FPS. The Arch package build succeeded. Package and tar checksums verified.
The embedded `libdelos-core-bridge.so` hash matches the rebuilt native bridge
(`28dc39aee1e31b893cc9b093080e3af7da7369af2f9b877971b4f900578d0d4a`), as does
the controller library. The diagnostic launcher is present in the package.

The `--graphics-diagnostics` run in this Codex session reported `session=tty`
and SDL `No available video device`; it selected VA-API decode plus Compose and
could not run a graphical benchmark or probe a live EGL window. This is not the
CachyOS KDE Wayland desktop validation. Preview 21 remains installed because
the local Preview 22 `pacman -U` operation requires the account password in an
interactive terminal. The Preview 21 package was copied to `/tmp` before the
clean build for rollback. The app-image `--bundle-smoke` passed with a writable
temporary XDG cache, loading the JNI bridge, bundled Moonlight core and SDL.
The default cache smoke initially failed only because the sandbox mounts
`~/.cache` read-only; bundle-load failures now report a sanitized reason.

Preview 22 artifact names (after successful rebuild):

- `linux-desktop/build/distributions/delos-linux-1.3.3-preview-22-x86_64.tar.gz`
- `linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-22-x86_64.pkg.tar.zst`

Preview 22 SHA-256: tarball
`c08fd3c35344c0d0f848cfa4afc68ba06e844cd69168a8a0f312ed0598c9cae2`; Arch
package `02e5113d3fd067d4230423e2c453afcaa42b2e28b87e470e570b53bc2a1bcb3a`.

## Preview 21 graphics selection and controller navigation (2026-11-29)

## Preview 21 graphics selection and controller navigation (2026-11-29)

Preview 21 includes the corrected manufacturer-independent graphics selector,
live decoder/renderer selection wiring, SDL/Compose fallback, and analogue
host-list navigation repeat handling. FFmpeg method masks with `0x` prefixes
are parsed correctly; available hardware decoder candidates are not dropped for
native pixel-format mismatches when a transfer/conversion route is possible.
Measured throughput, latency, jitter and CPU rank before copy estimates.
Manual Compose/SDL and decoder A/B controls remain available. This remains an
extensible selection foundation, not a claim of universal GPU support.

The left stick is sampled each controller poll because SDL emits axis-motion
events only when values change. After its dead zone, host-list navigation sends
an initial action and repeats after 360 ms at 125 ms intervals. Controller
disconnect clears axis repeat state. Remote input packet behavior and local
menu/controller separation are unchanged.

Clean verification command:
`./linux-desktop/gradlew clean test jar createDistributable writeLinuxTarChecksum --console=plain --no-daemon --max-workers=2 --offline`
passed: 122 tests, zero failures/errors/skips. The dummy SDL smoke rendered 24
frames without skips/errors; the moving-frame software renderer benchmark was
about 60 FPS with zero missed deadlines. This is headless software-renderer
evidence only.

Preview 21 artifacts:

- Tarball: `linux-desktop/build/distributions/delos-linux-1.3.3-preview-21-x86_64.tar.gz`
  SHA-256: `00db27f508c5506a1762d2915cdf46a0030e8fb6d9eec6d58b9f4e7cd689238b`.
- Arch package: `linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-21-x86_64.pkg.tar.zst`
  SHA-256: `4822289b144a55a858eb770a8db7f26093b149398bdc3727e72c8e2e43acf86f`.
- Both checksum sidecars verify. The diagnostic launcher is included. The
  bridge and SDL controller library embedded in the packaged app JAR match the
  rebuilt native files byte-for-byte: bridge
  `f763a172f06dcabd4826a6ba9e389f916b37d6a9f151ca25724a998eb27cb6e7`,
  controller `38319c4344d2edf027471aa52d673ba63cac924f913fe168a76244e78caf9a0b`,
  Moonlight common C `0b98d08eed77e891d2a48733025b67cef403f5f9d10ec6ba40eff90e506a81b7`.
  The packaged `--bundle-smoke` loaded Moonlight, the JNI bridge and SDL; the
  known JDK jpackage pure-virtual teardown warning remains visible.
- Install manually from the repository root with
  `sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-21-x86_64.pkg.tar.zst`.

The CachyOS graphical-session renderer benchmark and gameplay A/B remain for
manual testing. The prior Vulkan ~19.7 FPS report and OpenGL initialization
failure are unresolved pending captured graphical renderer errors and matched
physical measurements. BUG-010 remains open.

## Preview 20 graphics backend architecture (2026-11-29)

Preview 20 adds `LinuxGraphicsEngine`, the native runtime inventory and the
dedicated SDL presentation experiment. The Preview 20 follow-up fixes a defect
where the hardware-method parser failed to recognize FFmpeg's `0x`-prefixed
method masks and copy-first tie-breaking put software/software at the top. The
runtime report now separates bridge/API support, codec configuration,
device-context availability, decoder initialization, benchmark results,
rejection reason and selected candidate. It also benchmarks synthetic moving
BGRA frames through each SDL driver at a requested size/rate.

The automatic plan accepts hardware surfaces through supported candidate
transfer routes (NV12/YUV420P, optional swscale-to-BGRA, texture upload or
declared surface sharing) and marks unverified paths as potential until actual
decoder/frame initialization. Ranking prefers measured throughput, latency,
frame jitter and CPU, then device/renderer validation and acceleration; copy
estimates are only a last tie-breaker. No Vulkan name bonus is used. The chosen
decoder API and compatible renderer are passed into `NativeMoonlightConnection`
and its native FFmpeg/SDL setup. Runtime FFmpeg initialization/first-frame
validation remains authoritative, with software and Compose fallbacks.

Unknown profiles and limits stay unknown. FFmpeg's `AVCodecHWConfig` does not
publish max dimensions; VA-API profile/entrypoint and maximum-size queries remain
future work. Current stream output still maps/transfers and converts decoded
frames to BGRA; no decoder/renderer surface sharing is claimed. Runtime SDL
measurements include FPS, frame-interval jitter, texture upload time, present
blocking time, generated-to-present-call latency, queue drops/failures and
process CPU. Portable GPU utilization is explicitly unavailable. After three
consecutive degraded 5-second SDL windows,
the experimental renderer performs a single one-way, session-preserving fallback
to Compose; there is no backend cycling during gameplay.

Moonlight Qt review found its selection is more mature: it builds candidate
decoder/renderer combinations, checks decoded formats and export interop,
initializes renderers in ordered passes, records rejected renderer reasons, and
recreates the renderer across display/window events. Android DELOS initializes
MediaCodec selection using `MediaCodecHelper` plus the GL renderer preference,
checks H.264/HEVC/AV1 profiles before advertising formats, and handles Surface
output and display refresh/VRR planning. DELOS Linux uses these as design
references; Qt and Android implementations are not pulled into the Linux runtime.

Reports of about 20 FPS with Vulkan and OpenGL initialization failure are now
tracked as general renderer investigation: the available report gives no full
renderer initialization error, driver-selected device, frame-time distribution
or matched A/B trace, so it is not sufficient to attribute the cause to Intel or
to rank Vulkan above GL. Use `--graphics-diagnostics`, preserve full SDL/Skiko
logs, run the same live scene and stream settings, and compare measured frame
rate, jitter, local delay and process CPU. GPU utilization requires an installed
vendor tool/desktop monitor and is not currently portable inside DELOS.

The original Preview 20 package revision is `1.3.3.preview-20`; it predates the
follow-up selection fix and must not be used to validate this change. Hardware API initialization,
VA-API profile limits, SDL/Skia actual renderer execution, Vulkan, EGL, DMA-BUF,
NVDEC, AMD, multiple GPUs, handhelds, X11/Wayland visible presentation and live
frame pacing remain independently unverified. See
`linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md` and the compatibility
matrix. BUG-010 remains open.

Original Preview 20 verification: `./linux-desktop/gradlew clean test jar --console=plain
--no-daemon --max-workers=1 --offline` passed (118 tests, zero failures,
errors, or skips); the SDL dummy-driver smoke submitted/rendered 24 frames with
zero skips/errors. The distributable runtime image and Arch package built. Tar
SHA-256 is `2271bfabb02f05baa82ca6159f0535851d0bdf056539592bd50f02de5c27666e`;
Arch package SHA-256 is
`2effc74fbe16c23c1f07d09e40975f6db6b7e02b25728db751594f96048d169d`. Both
sidecars verify, and the packaged JNI bridge matches the rebuilt bridge at
`1c34d7e5b3bfbe3e743c4454dbfe86a303dd43df7ecf83c520c7d666010dae0e`. The
package contains the diagnostics launcher and graphics architecture document;
the packaged runtime `--bundle-smoke` loaded the bridge, Moonlight core and SDL
adapter. It printed the known jpackage `pure virtual method called` shutdown
message before reporting smoke success; startup stability remains open. The
package has not been installed or physically tested.

Graphics-selection follow-up verification: `./linux-desktop/gradlew test jar
--console=plain --no-daemon --max-workers=1 --offline` passed (122 tests, zero
failures/errors/skips). The dummy SDL benchmark rendered changing 320x180 frames
at approximately 60 FPS and recorded upload/present timing, jitter and CPU. A
1920x1080@60 runtime inventory on CachyOS reported VA-API and Vulkan device
contexts available and selected VA-API+Compose. SDL could not initialize because
that command ran in a TTY without a display, so it did not validate OpenGL,
Vulkan, Wayland presentation or the prior 19.7 FPS behavior. The application
selection is connected to live startup; the prior Preview 20 package does not
contain these changes and no replacement package has been built.

## Preview 19 native presentation experiment (2026-11-29)

An optional SDL2 native presentation path has been added beside the existing
Compose/Skia renderer. Select it with `DELOS_VIDEO_PRESENTATION=sdl`; select
`compare` to submit the same decoded BGRA frames to the SDL path and Compose, or
leave unset for the default Compose renderer. SDL keeps at most two copied frames
and discards the oldest when saturated, uses an accelerated vsync renderer when
available, falls back to SDL software rendering, and fits the source aspect ratio
into a fullscreen desktop window. Decode callbacks only copy into the bounded
queue; SDL window, event and rendering calls are driven by a Swing UI timer and
enforce one UI owner thread. This remains experimental and unverified on target
Wayland. SDL2 does not expose a portable way to dispatch native events through
every toolkit's UI thread; X11/Wayland window behavior, controller SDL event
queue coexistence, fullscreen transitions, and keyboard shortcuts while SDL
owns focus still require physical testing.

The current native decode boundary still converts FFmpeg frames to BGRA in
`FfmpegVideoDecoder`; Preview 19 does **not** claim native YUV texture upload,
zero-copy hardware surfaces or cross-GPU direct mapping. The SDL path therefore
adds a bounded CPU BGRA copy before texture upload. This deliberate first
experiment isolates whether presentation outside Compose/Skia avoids the observed
freeze while retaining the stable decoder/connection/audio/input path. The SDL
renderer should be extended to AVFrame ownership and YUV/NV12 textures only after
the SDL window/thread path is validated; VA-API frames must be mapped/transferred
with retained AVBufferRefs before asynchronous consumption. CPU/GPU usage and
visible presentation are not measured by software counters alone.

Upstream Moonlight Qt renderer review: its renderer abstraction is coupled to
Qt window/session/overlay/decoder APIs, so extracting the modules would also
pull in Qt-facing glue rather than just a standalone renderer. Its SDL renderer
maps/reads hardware frames into software-accessible frames when needed, uploads
common YUV420/NV12 formats to SDL textures and uses GPU YUV conversion where
available; it converts less-supported formats to RGB. Its generic SDL backend is
not treated as safe for arbitrary render-thread use. DELOS reuses this design
knowledge and system SDL2/FFmpeg APIs, not Qt source files or the Moonlight Qt
application. Moonlight Qt is GPL-3.0; DELOS is GPL-3.0, but this prototype does
not copy its source. If future extraction occurs, preserve per-file copyright,
license headers, attribution and GPL source-distribution obligations. See
`linux-desktop/package/linux/GRAPHICS_COMPATIBILITY.md` for current A/B controls.

Preview 19 package revision is `1.3.3.preview-19`. SDL versus Compose live
measurements (visible motion, FPS, pacing, skips, latency, CPU/GPU load) require
the physical CachyOS test and are intentionally not reported as passed here.
Verification: clean `./linux-desktop/gradlew clean test jar packageLinuxTar
writeLinuxTarChecksum --console=plain --no-daemon --max-workers=1 --offline`
completed successfully; 112 JUnit tests passed with zero failures/errors/skips.
The test lifecycle also runs `sdlVideoSmoke` using SDL's dummy driver: 24 moving
frames submitted and rendered, zero skips/failures. The Arch package checksum
and tarball checksum validate, and the bridge extracted from the packaged app
JAR has the same SHA-256 as the just-built native library. These are build and
headless checks only; BUG-010 remains open pending sustained physical playback.

Target: DELOS Android 1.3.3 → CachyOS x86-64, Intel i5-7500 / HD 630,
8 GB RAM, KDE Plasma Wayland, Xbox Elite Series 2, 4K television.
Branch: `linux-native`. GPL-3.0 and original attribution are retained.

## Current status (2026-11-29)

Preview 18 addresses evidence from the physical Preview 17 log without closing
BUG-010. Remote Xbox Elite Series 2 play, host authentication, and a GoldenEye
007 launch were physically successful. The log records 6,718 delivered frames,
5,964 Compose draw callbacks, changing sampled RGB content, zero decoder errors,
VA-API frame mapping, then native termination error 0 at 11:27:17. The terminal
callback only changed the status text; it did not switch to the library or run
cleanup. Preview 18 now dispatches an idempotent termination action to the UI
thread, which switches to the library before asynchronous teardown and restores
artwork/controller navigation. This explains and fixes the stuck stream screen
after termination. It does not establish the root cause of frozen visible video
while the remote game continued.

Moonlight's upstream `ControlStream.c` maps the extended host reason
`0x80030023` (server terminated/closed) to error 0 after video frames have
arrived. Preview 17 did not wire `CONNECTION_LISTENER_CALLBACKS.logMessage`, so
its trace only captured the normalized 0 and cannot prove which raw host reason
occurred. Preview 18 selectively forwards only Moonlight's
`Server notified termination reason` line; all other Moonlight debug output is
excluded because it can contain session URLs. On the next physical run, this
will distinguish a host-closed RTSP session from a client-initiated stop. The
existing 11:27 event is not evidence of a decoder crash.

The render investigation adds `-Ddelos.video.immutableFrames=true`, which makes
a deep immutable Skia copy of each native-decoded frame. It is diagnostic-only
because it allocates/copies every frame. Tests confirm the snapshot pixels stay
unchanged when the reusable source bitmap is overwritten. The production
triple-buffer path remains default. Renderer diagnostics distinguish native
delivery, latest-frame state, skipped frames before Compose draw, and draw
callbacks. Compose/Skia does not expose confirmation that a frame reached the
Wayland/X11 compositor or panel, so visible presentation remains a physical
check. An optional overlay reports frame number, size, decoder selection,
requested Skiko render API, Compose draw rate and drops.

VA-API enumeration is now vendor-agnostic: FFmpeg probes dynamically enumerated
DRM render nodes; a fixed Intel vendor preference and fixed render-node fallback
were removed. Initialization failures fall back to software. This is a generic
VA-API foundation, not completed NVIDIA NVDEC, AV1, Vulkan Video, GPU selection
across decode/presentation devices, or universal compatibility. See
`linux-desktop/package/linux/GRAPHICS_COMPATIBILITY.md` for the hardware matrix
and commands. The physical Xbox input path is now verified for the tested
GoldenEye session; BUG-014 is only partially verified because other switch and
resume cases still need physical testing.

The startup `pure virtual method called` message is present before Java's
`JAVA_TOOL_OPTIONS` startup line. Previous GDB work attributes the independent
launcher failure to JDK 17 jpackage's `LinuxLauncherLib.cpp:dcon()` logger
teardown; the Preview 17 run exited status 0. Preview 18 does not suppress it.
Distribution must validate a supported launcher/runtime and confirm the actual
process/core behavior again.

Preview 17 is built after Preview 16 testing found that the Elite Series 2
could navigate DELOS locally but did not control Windows games. Investigation
found two concrete problems: Linux sent `remoteControllersBitmap=0`/`gcmap=0`
when building the launch URL, and unlike Android DELOS/Moonlight Qt, it never
announced controller arrival to Moonlight. The stream UI also interpreted
gameplay A/B/X/Y, Start and D-pad actions as local navigation, with B able to
disconnect. Preview 17 reserves player 1, registers the SDL primary pad to
Moonlight player 0 with SDL's detected controller type, forwards state with `LiSendMultiControllerEvent`
and isolates gameplay actions from local UI except the explicit Back+Start exit
confirmation. It adds API result and controller-state counters. Return code 0
only means Moonlight queued an event, not that Sunshine received it. Arch
package `1.3.3.preview-17` is built and has not been installed. The Windows host
test is still required; the controller bug remains open.

Preview 16 was built after physical Preview 15 exposed a fatal Skia image
read during stream teardown and a frozen-looking return to the library. The
latest core is PID 1903392, not the earlier `VideoDec` failure. Fixes retain
Skia-backed native frame memory through Compose detachment/draw completion and
defer release to the AWT queue; UI navigation returns to the library before
native teardown finishes. Preview 16 also adds actual RGB frame-content
validation. The Arch package is `1.3.3.preview-16` and has not been installed.
BUG-010 and BUG-014 remain open until sustained visible playback and correct
game selection are physically verified on CachyOS. The controller-forwarding
bug remains open until Xbox input controls a remote Windows game.
The user confirmed both tested sessions completed RTSP, native connection
startup, Opus initialization and first-frame VA-API H.264 decoding, then ended
only through explicit Disconnect or Exit DELOS. Continuous visible playback
has not been verified; BUG-010 remains open. This environment has no `/dev/dri`,
so software samples and code paths can be tested here, but Intel VA-API changes
require another physical run.

BUG-010 investigation: the exact shutdown message is emitted by
`NativeMoonlightConnection.close()`. Its callers are deliberate Disconnect,
keyboard/controller exit shortcuts, confirmed Exit DELOS, owner-composition
disposal, and launch/connect error or coroutine-cancellation cleanup. The
screen-specific `DisposableEffect(screen)` only closes host discovery/transport;
normal screen recomposition and artwork state updates do not invoke stream
cleanup. A screen-keyed SDL `LaunchedEffect` was unnecessarily cancelling and
restarting its controller collector at navigation boundaries; it is now a
stable collector. Duplicate activation is rejected while launch or native
connection is active, and cancelled startup jobs perform non-cancellable,
idempotent resource cleanup. Shutdown requests now log an ISO timestamp, stable
session ID, explicit reason and Java caller stack trace. Native decoder setup
and first-frame logs include epoch-millisecond timestamps and that same session
ID, so a physical trace can correlate first frame to teardown. Regression tests
cover stable session identity and idempotent intentional shutdown. The user
confirmed the observed sessions stopped only through explicit
Disconnect and Exit DELOS, not an unexpected termination. Preview 9 diagnostics
remain available if another shutdown needs tracing.

Use `linux-desktop/package/linux/delos-linux-diagnostics.sh` (installed in the
Arch package at `/opt/delos-linux-preview/delos-linux-diagnostics.sh`) for a
streaming session that must be traced. It tees complete Kotlin and native
stdout/stderr to `${XDG_STATE_HOME:-~/.local/state}/delos-linux-preview/logs/delos-<UTC>.log` and
sets `-XX:ErrorFile` to a matching per-run `hs_err_pid%p-<UTC>.log` for fatal
JVM/native crashes. The application already writes the session ID, decoder
backend and first-frame event, connection termination code, and explicit
shutdown reason/caller trace to stderr; the script preserves those messages and
records the process exit status. HotSpot error reports and core dumps remain
diagnostic artifacts and are not committed.

GDB inspection of the physical core dumps identifies two distinct failures.
PID 607994 aborted in the JDK 17 jpackage launcher unload function
`LinuxLauncherLib.cpp:dcon()`: its global logger dispatched to a pure virtual
sink after that sink was destroyed. PID 379588's `VideoDec` thread faulted in
`av_hwframe_transfer_data()` while a separate thread was in `LiStopConnection()`.
The `VideoDec`/`LiStopConnection` overlap exposed that our stop callback flushed
the decoder before Moonlight interrupted and joined `VideoDec`. The older
HotSpot report `hs_err_pid379588.log` records the same libavutil fault and is
ignored by Git. Preview 14 removes that concurrent flush, serializes decoder
access, and follows Moonlight Qt's VA-API read-map-first strategy. Hardware
stability remains unverified until sustained CachyOS playback.

Preview 15 crash follow-up: the supplied JVM report
`hs_err_pid1903392-20261129T093300Z.log` and `coredumpctl` core for PID 1903392
identify a SIGSEGV in `SkImages::RasterFromBitmap(SkBitmap const&)` on
`AWT-EventQueue-0`, in Compose's `LayoutNodeDrawScope.drawImage` /
`PainterNode.draw` path. This is a native Skia use-after-release, not evidence
of a Compose deadlock. The stream was Cemu H.264/VA-API and had received over
10,000 decoded frames. VideoDec counters reported 10,041 hardware map
successes and no transfer/errors; those counts establish decode activity, not
that the display showed valid pixels. The deliberate BACK action was logged
before teardown; renderer cleanup then cleared/closed Skia bitmap slots from the
native shutdown callback while the Compose image could still be rasterized.
The separate PID 1903394 pure-virtual abort is the JDK jpackage logger-destruction
issue also seen in earlier cores, not the rendering fault.

Preview 16 addresses that evidence by keeping current and resolution-retired
Skia bitmaps until the Compose surface has detached and synchronous drawing has
finished. Bitmap destruction is queued to the AWT event thread and occurs after
two additional queue turns. Stream disconnection requests the APPS screen
immediately, performs blocking `LiStopConnection` on the IO dispatcher, and
resumes artwork only after shutdown. This prevents teardown from blocking the
visible navigation update. It is a targeted mitigation; only the user's
physical Preview 16 run can establish whether it resolves the observed crash
and frozen interface.

Decoder smoke checks now sample RGB values after FFmpeg BGRA conversion and
ignore alpha. The generated moving sample must contain nonblack RGB samples and
at least two distinct sampled frame signatures. Live diagnostics include
sampled RGB count, nonblack sample count, content hash and varied-content frame
count. `composeDrawCallbacks` is explicitly only a Compose draw callback; it
does not assert compositor acceptance or physical display. `coredumpctl` and
GDB commands used for this evidence were `coredumpctl info 1903392` and
`coredumpctl debug 1903392` with `info threads` / `thread apply all bt full`.

Preview 17 controller audit compared `ControllerHandler` and `NvHTTP` in the
Android source with Moonlight Qt's `SdlInputHandler`. Both request an active
player-0 gamepad mask and call `LiSendControllerArrivalEvent` with the mapped
controller type/capabilities before sending changes. Linux previously passed a
zero launch mask and only called the legacy `LiSendControllerEvent`, with no
arrival registration. Linux now requests mask 1, announces SDL's primary
controller as player 0 with the detected type and analog trigger/rumble
capabilities, and sends its button/axis/trigger state using
`LiSendMultiControllerEvent(0, 1, ...)`. SDL controller type detection reports
Xbox Elite as Xbox, PlayStation pads as PlayStation and Switch Pro pads as
Nintendo; unknown SDL types remain unknown.
Capture/forward/accepted/failure and arrival counters include timestamps,
session ID, mapping values and the actual native API return code. Return code 0
means the Moonlight common library accepted the event into its packet queue;
there is no client-side callback confirming Sunshine received it. A live
Windows game test is still necessary.

The SDL poller still emits local action codes to preserve menu navigation, but
the Compose action collector now ignores those codes during active gameplay.
Only the explicit Back+Start chord opens the controller-accessible exit
confirmation; ordinary A/B/X/Y, Start, D-pad and stick input remain gameplay
input. Outside streaming, the existing local navigation path is unchanged.

Preview 14 also corrects active-app matching when `currentgameuuid` or an app
UUID is absent. A busy host resumes only the selected running ID or a nonempty
matching UUID; a different active app uses the existing confirmation screen.
Follow-up BUG-014 state handling closes the remaining unsafe case: BUSY with
missing/zero app identity is not treated as idle and cannot trigger `/launch`.
It raises the same explicit switch decision; because the active app cannot be
identified, the UI allows confirmed Quit Game and Launch but does not offer an
unsafe guessed `/resume`. Disconnect still closes only the client stream, while
Quit Game sends `/cancel` and verifies a fresh authenticated serverinfo is idle.
The Android implementation and Moonlight Qt were reviewed: Android gates
`currentgame` on `_SERVER_BUSY` and offers quit-and-start/resume-other choices
in its game menu; Qt uses the same busy-state currentgame rule. Linux keeps this
explicit confirmation and checks fresh pinned serverinfo after the user
confirms `/cancel` before sending `/launch`.

The FFmpeg bridge logs five-second and final-stop counters correlated with the
native session ID: received packet fragments, submitted decode units, decoded
frames, VA-API maps and transfers, JNI-delivered frames, dropped units and
frames, and errors. Compose separately logs frames delivered to the renderer
versus frames drawn by its `Image` draw callback, including the first draw.
This distinguishes decoder output from screen rendering.

Preview 8 adds direct activation of each real host app, pinned-MTLS host box-art
retrieval/cache, 1080p60 H.264/20 Mbps defaults, authenticated existing-session
resume/launch/cancel handling, RTSP stage diagnostics, and controller-accessible
stream disconnection. The existing launch code already handed server-accepted
session data to `LiStartConnection`; BUG-009 was caused by library tiles only
selecting an app while the separate Launch action could fall below the visible
16-app list. The library is now an original-DELOS-style horizontal cover row
whose mouse, keyboard and controller activation uses the same direct launch
callback. The host app title, ID and HDR flag are shown as actual host metadata.
IGDB/SteamGridDB metadata and remote artwork services remain unported; current
art comes only from the authenticated host box-art endpoint, with the original
title-based DELOS fallback when it is missing. Live RTSP, first frame, audio and
input on Lees-Pc remain unverified.

The independent Compose Desktop build includes the original boot screen, an
explicit fixture-backed home/library preview, validated GameStream mDNS host listing, shared
DELOS PIN/certificate pairing, Linux client identity and pinned mutual TLS, and
authenticated host app-list retrieval. Host apps can be selected in the DELOS
screen. The paired transport now prepares the original DELOS `/launch` or
`/resume` request and returns the accepted RTSP URL plus ephemeral remote-input
key/settings for native startup. The app list now exposes an initial native
stream attempt using the FFmpeg/Skia video renderer and Opus/Pulse sink, with a
disconnect action. Linux profile/appearance
storage, SDL2 controller support, and a JNI bridge to Moonlight common are also
present. The stream surface forwards keyboard events and fitted video mouse
position/buttons through the original Moonlight input API. The bridge constructs
native server/stream configuration, exposes
the original `LiStartConnection`/`LiStopConnection` lifecycle, and dispatches
connection plus media callbacks to Kotlin. FFmpeg H.264/HEVC decoding, Skia
triple-buffer surfaces, and an aspect-fit Compose video surface are implemented
and locally sample-tested. Moonlight audio callbacks now decode Opus and
initialize a low-latency PulseAudio-protocol sink, including PipeWire-Pulse.
Stream defaults now persist through an owner-only XDG file and a DELOS-styled
settings screen controls resolution, frame rate, bitrate, codec, software versus
automatic VA-API preference, audio channels and fullscreen behavior.
The UI exposes a launch path for live testing; actual playback and a Sunshine
session have not been verified. This is a
**Linux port in development**, not a complete streaming client. The original
Android app is retained.

The Linux build now configures/builds the original Moonlight common C library
itself and embeds the core plus DELOS JNI adapters into the application JAR.
The native cache loader extracts those libraries beside each other so `$ORIGIN`
dependencies work outside the source tree. A jpackage app-image includes the
Java runtime; a checksummed tarball and user-scoped install/uninstall scripts are
produced. This packaging was exercised locally, but remains a development
preview.

Preview 5 addresses the pairing failure found during physical Preview 4 testing.
Comparing the complete exchange to Android `NvHTTP` showed that Android sends
`getservercert`, `clientchallenge`, `serverchallengeresp`, and
`clientpairingsecret` over HTTP; only `pairchallenge` uses HTTPS. Linux had
switched subsequent pair commands to HTTPS immediately after obtaining the host
certificate. With Sunshine 7.x this causes the 401 at **`clientchallenge`**.
The Linux transport now preserves Android's HTTP/HTTPS split and refuses an
authenticated `/applist` request unless the latest `/serverinfo` says
`PairStatus=1`. It does not disable TLS pinning or authentication. Pair-stage
diagnostics identify the stage, scheme and endpoint without logging PINs,
certificates, salts, challenge material, query arguments or keys. The client PIN
remains visible on failure, and the status changes from waiting to ended.
Protocol inputs otherwise continue through the shared Android `PairingManager`:
server-major-version selects SHA-256 for Sunshine 7.x (SHA-1 for older hosts),
the manager creates its 16-byte `SecureRandom` salt and derives the AES key from
salt concatenated with UTF-8 PIN; Linux supplies the persisted 16-hex client ID,
HTTP identity query parameters, and OpenSSL-style PEM certificate bytes with
Unix line endings. The certificate remains RSA-2048 / PKCS#8 private key. This
matches the original Android crypto provider. The shared protocol targets
Sunshine/Apollo/Vibepollo GameStream pairing. Sunshine discovery has been
physically verified, and the user has now confirmed Vibepollo's successful PIN
exchange. Post-pair app retrieval remains the current physical verification.

Preview 5 also defaults new installations to fullscreen, persists explicit
fullscreen/windowed choices, toggles with F11, and adds an Exit DELOS control.
Controller Menu/Secondary and the window close control open a DELOS confirmation;
confirming closes pending host requests, the native connection, controller
forwarding and renderer resources before application shutdown.

Preview 6 fixes BUG-004. Android `NvHTTP.fetchServerInfo()` uses pinned HTTPS
directly whenever a host certificate is stored. Its source notes that
`/serverinfo` can report `PairStatus=0` over HTTP even after pairing; only a
pinned HTTPS response is authoritative. Android falls back to unverified HTTP
only after a server certificate mismatch or HTTP 401, retaining the prior pin.
Linux now follows that behavior. A successful authenticated response must report
`PairStatus=1` before app-list or launch requests are allowed. An HTTP fallback is
explicitly unverified and cannot authorize those operations. The same persistent
client ID, certificate and private key are used for the five pairing stages,
post-pair HTTPS verification and authenticated app-list retrieval. The validated
HTTPS port is persisted with known hosts (schema v3; v1/v2 migrate with the
GameStream default) for reconnects. The Apps screen provides retry/reload without
repeating PIN pairing. mDNS interface decisions are logged once per interface
per process.

Preview 7 addresses BUG-008. Library retrieval now has a single in-flight
operation guard independent of discovery state, runs against one transport with
serialized authenticated requests, and is bounded by a 20-second overall
deadline. Leaving Apps cancels the load and closes its active request; timeout or
failure leaves Retry and Back available. Only successfully authenticated real
`/applist` responses are cached under the host's stable id in the XDG cache.
Cached entries can be displayed while refreshing and are retained after a
network failure; no fixture or synthetic games are inserted. Diagnostics now
log the authenticated `/applist` endpoint and returned application count.
Discovery also coalesces duplicate service-resolution callbacks, suppresses
stale validation results, and applies a short retry cooldown after failures, so
background mDNS events cannot restart a library load or flood the terminal.
BUG-005, BUG-006 and BUG-007 remain outstanding tracking items pending
physical verification or their issue-specific acceptance criteria. Preview 7
implemented discovery coalescing and a bounded app-library load, but that alone
does not establish that each separately tracked bug is resolved. No
SteamGridDB/IGDB metadata integration has been completed.

Preview 11 fixes BUG-013's redundant pre-launch authenticated request and aligns
Linux HTTPS transport behavior with the original Android OkHttp client. The
existing paired identity and certificate pin passed 20 sequential live
serverinfo requests to Lees-Pc, followed by its 16-app list and real Cemu box
art. This verifies control-plane HTTPS reliability for this sequence, not game
launch, RTSP or sustained stream stability.

## Preview 8: BUG-009 game launch and library presentation

Android `HomeScreen`/`GameOverview` treats A on the focused game as Play. Linux
previously only assigned `selectedAppId` and placed a separate Launch button
after the entire vertical list, so the action could be out of view with the 16
real Vibepollo apps. The screen is now a horizontally scrolling DELOS cover row;
activating a real app tile by click, keyboard or SDL A begins the launch and
keeps the server-provided app ID. Cover art is requested from `/appasset` using
the same pinned mutual-TLS identity, stored by host/app under the XDG cache, and
bounded by encoded-byte and decoded-dimension limits. Original DELOS title-based
fallback art is used when the host has no decodable art. The focused details
show the real app title, ID and HDR capability without invented genre/year
metadata. Full SteamGridDB/IGDB services and settings are not part of Preview 8.

Launch first confirms the paired identity over HTTPS, resumes when the selected
app is already active, cancels a different active app before launch, and sends
the accepted session URL and remote-input material to the existing native
Moonlight lifecycle. Session URLs and input keys are never logged. If native
RTSP startup fails after an accepted launch, Linux attempts authenticated
`/cancel` cleanup and shows/logs a meaningful failure. The Stream screen maps
controller B and its Disconnect pill to cleanup and return to the library; the
Select+Start shortcut remains available. Diagnostics identify launch/resume,
native connection stages, FFmpeg requested/active decoder and first frame,
Opus/Pulse output initialization and attached SDL controller count. All media
and network callbacks are real production paths; automated tests do not report a
successful live session.

## Preview 9: BUG-010 stream lifecycle diagnostics

Preview 9 keeps ordinary controller collection independent of screen state
changes, rejects duplicate application activation while a launch or native
connection is active, and makes coroutine-cancellation cleanup explicit,
non-cancellable and idempotent. Shutdown logs include a human-readable
timestamp, stable session ID, reason and Java caller stack. Native decoder setup
and first decoded frame logs include timestamps and the same session ID. A
lifecycle regression test checks stable session identity and repeated
intentional close. The physical immediate post-frame shutdown has not yet been
reproduced, so Preview 9 instrumentation should identify its trigger if it
recurs. BUG-005/006/007 and SteamGridDB/IGDB remain outstanding.

## Preview 12: BUG-014 launch/resume and host game selection

Compared Linux launch decisions with Android `NvConnection` and `NvHTTP`.
Before selecting a request, Linux now logs the authenticated host's raw
`currentgame`, server `state`, normalized active game ID and selected app ID.
Game IDs and UUIDs are treated as active only while the host reports a busy
state, so a free host launches even if it leaves stale game fields in XML. An
idle host receives `/launch`; a matching active app receives `/resume`. A
different active app raises a conflict and presents controller-accessible
choices to resume the existing library app or confirm Quit Game and Launch.
Declining the dialog sends no `/cancel` and no launch request.

The stream screen now has separate Disconnect and Quit Game actions.
Disconnect tears down the client RTSP/Moonlight connection but leaves the host
application alone. Quit Game requires confirmation, performs authenticated
`/cancel`, then verifies the paired host reports a non-busy state before
returning to the library. Switching games after explicit confirmation similarly
checks the host is idle before sending `/launch`; rejected quit requests or a
host that remains busy never launch the selected game. Existing apps are
preserved if native startup fails after `/resume`. The library labels the
currently running host app. Tests cover idle launch, matching resume,
different-app prompt/cancel, rejected quit, post-quit verification and the
explicit quit path. User physical testing had already confirmed the prior
sessions ended through explicit Disconnect and Exit DELOS, not unexpected
cleanup. Preview 12's changed game-switch workflow still needs physical
verification against Lees-Pc.

## Preview 11: BUG-013 authenticated HTTPS transport audit

The Linux HTTP adapter now uses the same OkHttp 5.5.1 client as Android
`NvHTTP`. The comparison confirmed Android builds a client with proxy disabled,
a zero-idle-connection pool, TLS mutual authentication, pinned-host certificate
validation, and fully consumed/closed response bodies. Linux now follows those
semantics, keeps `Call` ownership for cancellation, serializes access to one
transport, and logs connection reuse only in explicit diagnostic mode. The
previous `HttpURLConnection` implementation forced `Connection: close` and
created a fresh TLS context per request; neither offered pooled connection or
TLS-context reuse, and this matched Android's intentional no-idle-pool behavior
rather than explaining the timeout.

The launch failure did contain a redundant request: the UI called
`serverInfo()` and then `prepareSession()`, which calls `serverInfo()` itself
before inspecting current game state. The first request could succeed while the
unnecessary second request timed out before `/launch` was reached. The UI now
calls only `prepareSession()`, preserving its authenticated state check and
launch safety. Session cleanup's `cancelSession()` likewise owns its single
server-state validation. Discovery is stopped and awaited before setup; artwork
is paused for the session, and the serialized request lock prevents concurrent
operations on an individual transport.

Live diagnostics used the existing Lees-Pc identity and saved host certificate
pin without changing pairing material. Twenty consecutive authenticated
`/serverinfo` requests succeeded: 20/20, first response 360 ms, remaining
responses 61–93 ms. The transport opened a new HTTP/1.1 connection for each
request, matching Android's no-idle-pool setting. The following pinned
`/applist` returned 16 real apps in 58 ms, and Cemu `/appasset` returned
1,673,259 bytes in 236 ms. No launch or RTSP session was initiated by this
diagnostic. A sustained gameplay test remains necessary to confirm BUG-011/012
session behavior end to end.

`--transport-diagnostics 20` repeats this check using the saved Lees-Pc host,
identity and certificate pin, reports per-request latency and connection reuse,
then loads the real app list and Cemu artwork. It does not pair or change
credentials.

## Preview 10: BUG-011/BUG-012 launch traffic and timeout recovery

Before session setup, Linux stops mDNS discovery and waits for already-issued
bounded `/serverinfo` validation probes to finish. A host-scoped artwork
coordinator limits downloads to two globally and one per host. Launching a game
pauses that host's artwork work, disconnects an in-flight `/appasset` request,
waits for its completion and keeps artwork paused through native startup and
streaming. Artwork resumes when the user returns to the library or session setup
fails. The existing pinned TLS identity and certificate checks remain in place.

Android `NvHTTP` uses a 5-second connection timeout and no read timeout for
`/launch` and `/resume`; Linux now matches those values by default while test
cases can inject a finite read timeout. If a launch attempt raises a socket
timeout, Linux makes one authenticated pinned-HTTPS `/serverinfo` check. It sends
`/resume` only if that response confirms the selected app is active. If the app
is not active or the host state cannot be checked, it reports the uncertain
result and sends no second `/launch`. Tests cover art preemption and concurrency,
host-confirmed recovery via resume, and the no-blind-retry path. Live server
timing and sustained gameplay remain to be physically verified.

## Completed work

- Audited the Android build, shell design system and fixed-data preview harness.
  The upstream version is 1.3.3. Read the GUI architecture, boot/home, shape,
  controls, motion/palette specifications and relevant settings/stream sections.
- Confirmed existing core/PyroWave ELF x86-64 libraries and resolved dependencies.
  Preserved the pre-existing PyroWave CMake fix for two missing test source files.
- Added persistent project instructions in `AGENTS.md` and ignored native outputs
  and workspace-local Gradle downloads/caches.
- Bootstrapped a separate Gradle 9.7.0 project without loading the Android build.
  Pinned Kotlin and Compose compiler 2.4.21, Compose Multiplatform 1.12.2, JDK 17.
- Extracted the original boot composition and background shader strings into
  platform-independent source files. Android still uses these same components.
  Moved only the Android wallpaper-color lookup out of `Colors.kt`.
- Desktop compiles an explicit selection of original DELOS sources: boot content,
  colors, motion, stage planner, compact geometry, focus spacing, icons and shader
  programs. These are copied by Gradle into ignored generated directories, not
  maintained as forks.
- Added desktop resource loading for the original Unbounded/Figtree variable
  fonts, Regular/Fill Phosphor subsets, English strings and bundled licenses.
- Added desktop stage, Skia shader, Haze glass and pill input adapters, a windowed
  preview and a display-independent PNG rendering entry point.
- Fixed directional keyboard navigation in the desktop pill adapter. Compose's
  fixed-data scene test sends arrow keys directly to the focused node; the
  platform-neutral `FocusRow` only lays out children and does not itself provide
  desktop D-pad traversal. Desktop pills now register their ordered focus targets
  and explicitly route left/right/up/down to the adjacent target. The original
  failing assertion remains unchanged and passes.
- Generated and visually inspected the original 1280×720 boot raster. The DELOS
  logo, Contour shader, Unbounded wordmark, Figtree text and palette render in the
  headless Skia scene.
- Added a fixture-backed home/library preview using the Android debug fixture's
  12 visible games, running/last-played state, metadata, original `PlaceholderArt`
  component, original Phosphor glyphs, original stage sizing, wide first cover,
  keyboard/controller focus and game-information hierarchy. The fixture profile
  and host are marked as preview data; no launch or connection is faked. The
  original `HomeScreen` remains Android-coupled to repositories, artwork stores,
  metadata services and overlays, so this is an adapted screen composition, not
  yet the full shared `GameLibrary` implementation.
- Reused original `HomeStandard` and `HomeCompact` geometry directly and added
  the upstream home-layout tests to the desktop build. The 720×720 compact home
  raster and a real Compose right-arrow focus transition are covered in tests.
- Added `LinuxProfileStore`: XDG config-root profile records, profile-scoped
  original `Appearance` settings, validation, profile creation/selection/rename/
  deletion, inherited settings, owner-only POSIX permissions and atomic writes.
  First windowed launch creates a `Player` profile when none exists and reads its
  appearance. Settings now edits and immediately saves palette, light/dark theme,
  animated background, reduced motion and UI scale back to that active profile.
  The Settings screen can cycle through existing profiles and create another
  profile with an incrementing Player name; rename/delete/avatar selection still
  need the full original controller-first profile screen.
- Added an optional SDL2 JNI adapter using SDL's standardized game-controller
  mapping. It routes D-pad and left-stick edges, A/B/X/Y/Start through Compose
  focus/action handlers, supports SDL rumble and hotplug, and does not become a
  mandatory dependency for headless UI compilation. The adapter is built with
  CMake and a maximum of two jobs.
- Extended SDL2 streaming input to forward the primary mapped controller's
  buttons, D-pad, shoulders, stick clicks, triggers and analogue sticks through
  `LiSendControllerEvent`, sending only changed states with deadzone filtering.
  It sends neutral state on detach/session teardown to prevent stuck inputs.
  Host rumble and trigger-rumble callbacks reach SDL, and Select+Start exits a
  stream while either button alone remains available to the game. Standard SDL
  GameController mappings cover Xbox/PlayStation-compatible devices. Physical
  input, multiple simultaneous gamepads and remote rumble have not been tested.
- Added active-stream keyboard forwarding to Moonlight using tested AWT-to-Win32
  virtual-key mappings, including modifier state and stream-exit shortcuts.
  The fitted video surface maps mouse coordinates back into source-video space,
  forwards left/middle/right buttons and high-resolution vertical wheel deltas,
  and releases held buttons when the surface is disposed. JNI serializes input
  and connection stop; keys and buttons are also released on stream-window focus
  loss and normal native teardown. Live host input and behavior of particular
  keyboard layouts have not been verified.
- Added an XDG `desktop.properties` settings store with atomic owner-only writes,
  validation and round-trip tests. The host screen links a controller-navigable
  settings screen; its resolution, FPS, bitrate, codec, audio-channel count and
  decoder preference feed launch/session construction. Fullscreen toggles apply
  immediately to the desktop window. Settings changes are saved without putting
  secrets into this file.
- Made the standalone desktop build configure and compile the original
  `moonlight-common-c` source when needed, with the same two-job cap, and set
  relocatable `$ORIGIN` paths for the bridge/core libraries. Gradle embeds
  `libmoonlight-common-c.so`, `libdelos-core-bridge.so` and
  `libdelos-sdl-controller.so`; an XDG cache extractor checks bundled bytes
  and places them together so the JNI bridge resolves its Moonlight dependency
  without the ignored development build tree.
- Added a jpackage app-image with the Java runtime and upstream DELOS icon, plus
  a reproducible-order x86-64 tar archive, generated SHA-256 sidecar, desktop
  entry, and user-scope install/uninstall scripts. Install/uninstall and bundled
  native loading were exercised in isolated `/tmp` paths; no user or system
  installation was changed.
- Added an Arch/CachyOS `PKGBUILD` and helper which require and verify the
  tarball's SHA-256 sidecar, calculate the package source hash, and build a
  pacman package without installing it. The generated x86-64 package contains
  the app image, launcher, icon and runtime dependencies and has its own
  SHA-256 sidecar.
- Reused the Android project's existing JmDNS 3.6.5 dependency for Linux
  `_nvstream._tcp.local.` discovery, matching the Android `JmDNSDiscoveryAgent`.
  Only resolved records of that exact service type are considered. Each candidate
  is probed at its advertised HTTP port and shown only when `/serverinfo` returns
  a valid GameStream response with version and host identity. Probe requests have
  bounded timeouts and run on a two-thread executor. Results deduplicate by
  GameStream `uniqueid` and merge addresses. JmDNS uses the same active,
  non-loopback interface policy as Android DELOS, including its deliberate
  omission of the unreliable multicast-capability check. Diagnostics report
  selected/ignored interfaces, service records, candidate addresses, and
  serverinfo acceptance or rejection reasons. The live Devices screen starts/stops
  discovery with screen lifecycle and supports refresh. Selecting a host opens a DELOS-styled host action screen,
  four-digit PIN screen and host-specific app list. Discovery errors and the
  empty-network state are visible.
- Added a manual GameStream host entry on the same original-styled Devices
  screen. DNS names, IPv4, bracketed IPv6, and explicit ports are validated and
  checked against `/serverinfo` at the specified HTTP port before they route
  through the same host select, pair and app-list paths as mDNS results. Paired
  known hosts persist their GameStream id and friendly name; when absent from
  discovery they remain visible with an `OFFLINE · PAIRED` status. Online aliases
  are reconciled against saved hosts by server id. Unpaired stale manual entries
  are not presented as previously paired hosts.
  Entries persist in an atomic, owner-only XDG `known-hosts.properties` file;
  paired host certificates remain in their separate protected store. A
  controller-navigable on-screen keyboard for entering addresses remains
  outstanding.
- Extracted the original `PairingManager` protocol's transport boundary into
  `PairingTransport`; Android `NvHTTP` implements it, and Linux compiles and
  calls that same DELOS pairing state machine. Linux creates a persistent RSA
  client certificate/private key and stable 16-hex client ID under the XDG
  configuration directory, with owner-only permissions.
- Added Linux GameStream HTTP and pinned mutual-TLS transport. It queries
  `/serverinfo`, pins the host certificate for HTTPS trust and hostname checks,
  presents the client certificate, runs the original DELOS PIN challenge, stores
  the paired host certificate privately, and parses authenticated `/applist`
  entries. Network requests run off the UI thread and disconnect on leaving
  Pair or Apps.
- Ported the original Android `PcSetup`/`PinScreen` direction of the PIN flow:
  DELOS generates a cryptographically random four-digit PIN, displays it for
  entry on the host, and immediately starts the shared certificate-based
  `PairingManager` sequence while showing a waiting status. The initial host
  certificate request has a bounded two-minute timeout. Leaving the screen
  closes the pending request; errors expose retry with a fresh PIN. On a real
  successful response, the client saves the paired certificate and host record,
  fetches the host's app list, and advances automatically. No fake pairing
  success is used. Physical completion of the PIN exchange remains unverified.
- Added paired session preparation that rechecks host pairing and running-app
  state, resumes the selected app when it is already active, and otherwise uses
  the Android DELOS `/cancel` then `/launch` path for a different active app.
  After cancel, Linux re-queries pinned serverinfo and only proceeds when the
  host confirms that no app remains active. It sends the DELOS launch/resume
  query with resolution, audio, controller, HDR/virtual-display, core-version
  and fresh remote-input key parameters. It retains the accepted
  RTSP URL, server/GFE versions, codec capability flags, AES key and Android-
  compatible 16-byte input IV only in memory
  for future `SERVER_INFORMATION`/`LiStartConnection` setup. A
  mutual-TLS loopback host verifies `/launch` and response parsing; no real PC
  launch has been attempted.
- Extended `libdelos-core-bridge.so` to build `SERVER_INFORMATION` and
  `STREAM_CONFIGURATION` from the prepared Linux session, including server
  versions/codec flags, stream request, audio layout and the exact remote-input
  AES key/IV. It calls real `LiStartConnection`, `LiInterruptConnection` and
  `LiStopConnection` with serialized single-session ownership and interrupt
  handling. Lifecycle stage/error/start/termination/status callbacks and
  Annex-B video callbacks cross JNI into explicit Kotlin interfaces; Opus is
  decoded and played natively from Moonlight's audio callbacks. JNI does not
  forward native log messages or credentials;
  Kotlin key/IV arrays are zeroed immediately after the native start returns and
  on failure/close. The caller must provide real renderer callbacks and run
  startup off the UI thread.
- Added a host-free native ABI/configuration smoke (`--connection-smoke`) and
  synthetic JNI callback tests for lifecycle events, decode-unit bytes and
  cleanup. These initialize the structures/callback
  bridge only; they do not perform a GameStream handshake or claim a stream.
- Added FFmpeg/libavcodec H.264 and HEVC decoding to the native Moonlight bridge.
  VA-API is preferred when FFmpeg exposes a compatible codec/device path; Linux
  DRM render nodes are searched with Intel PCI vendor `0x8086` first, then other
  vendors, and `DELOS_VAAPI_DEVICE` can select a specific node. Initialization
  or decode failure falls back to FFmpeg software decoding. Hardware frames are
  transferred for BGRA conversion; software frames are converted directly.
  Contiguous Moonlight decode units use their native packet memory, aggregating
  only fragmented units.
- Added three Skia-owned BGRA pixel buffers exposed through JNI, resolution-change
  allocation, frame metadata delivery, and an aspect-fit Compose stream surface.
  Added generated H.264/HEVC tests and `--video-smoke h264|hevc FILE`; the local
  generated samples each decoded six 160×90 frames with non-black output. FFmpeg
  diagnostics distinguish requested acceleration from active decoding and count
  successfully transferred hardware frames. This environment reports active
  VA-API frames, but `/dev/dri` is not exposed to the shell, so the device/vendor
  and Intel HD 630 acceleration are **not verified**.
- Added native `libopus` multistream decode to Moonlight's audio callbacks, with
  PulseAudio-protocol playback through `libpulse`. This supports PulseAudio and
  PipeWire's `pipewire-pulse` compatibility server without a direct `libpipewire`
  dependency. Playback uses interleaved S16LE, defaults to the OS-selected output,
  caps the queue at 120 ms with a 30 ms target, handles Moonlight null-packet Opus
  loss concealment, and flushes stale queued audio if latency exceeds the cap.
  PulseAudio moves streams when sinks change; callbacks track sink moves and
  underflows. Pulse timing information and adaptive latency are enabled, but
  video is not yet scheduled against the audio playback clock. Server
  restart/reconnect and true AV sync still need implementation or live validation.
  Renderer submit, start, stop, reinitialization and teardown are now serialized;
  the JNI callback also guards renderer ownership so Moonlight cleanup cannot
  destroy it while an audio packet is being decoded. Pulse underflow and sink-move
  counters use atomics. This does not demonstrate active audio-server playback.
- Added `--audio-smoke`, which generates a stereo 440 Hz PCM tone, encodes eight
  20 ms packets with libopus, and decodes them through the production Opus
  multistream decoder. It validates PCM without opening an audio device and does
  not claim speaker playback.

## Architecture decisions

1. `linux-desktop/` is a separate Gradle root. No AGP, Android SDK, NDK, emulator,
   Moonlight Qt or Qt runtime is required for the desktop UI. The existing root
   Android Gradle wrapper/configuration is unchanged.
2. Reuse the checked-in Gradle wrapper JAR through a workspace-local bootstrap
   copy. Linux pins its own checksum-verified Gradle distribution. Gradle 9.7.0
   falls within Kotlin 2.4.21's documented compatibility range; the Android
   wrapper's 9.9.1 is beyond that range. References:
   [Kotlin compatibility](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html),
   [Compose compatibility](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html).
3. Compose Foundation/UI/Animation and DELOS's own components implement the UI.
   No Material widgets are used. Skia compiles the exact original AGSL/SkSL
   programs. Haze 2.1.0 supplies real desktop backdrop blur.
4. Share original source selectively before attempting a wholesale Android
   module migration. Desktop `Appearance.kt` is an explicitly attributed copy of
   the original model with Android resource/storage dependencies removed;
   desktop typography and controls adapt their original equivalents. This
   duplication must be reduced when resource/storage abstractions are extracted.
5. A Compose Desktop JVM application is a native Linux desktop application with
   native Skia and planned JNI session bindings, not a Kotlin/Native executable.
   Window-system behavior under KDE Wayland/XWayland requires hardware testing.
6. Build limits: two Gradle workers, in-process Kotlin compiler, 1536 MB Gradle
   heap, 768 MB test/application heap. All native builds use at most two jobs.
7. Streaming boundary: preserve DELOS `nvstream` protocol/pairing logic; replace
   Android platform calls with Linux adapters. JNI links the existing common C
   engine and FFmpeg/libavcodec H.264/HEVC with Intel-first VA-API discovery and
   software fallback. SDL handles desktop controllers. Skia-owned raster surfaces
   receive BGRA output. Native audio decodes Opus via libopus and outputs through
   libpulse, including PipeWire's Pulse-compatible server. Do not copy Moonlight
   Qt's application or make it a dependency.
   VA-API selection and physical Intel acceleration need target-machine validation.
8. Native JNI is split into an SDL2 controller adapter and a Moonlight bridge
   linked to `build-linux/core/libmoonlight-common-c.so`. A single native
   connection owns the global Moonlight core at a time. JNI carries video frame
   metadata to the Skia renderer; Moonlight callbacks decode and play Opus in
   native code. Native stream encryption
   follows Android's AES-acceleration policy (all streams with x86 AES-NI,
   audio-only otherwise); no key data is sent to app logs.
9. Native input is an SDL2 C++ JNI library; Kotlin owns the UI navigation action
   flow, while the adapter forwards primary SDL-mapped controller state directly
   through Moonlight common during active streams. Host rumble routes back through
   Kotlin to SDL. SDL's built-in mapping database avoids vendor-specific HID
   code. SDL2 is loaded opportunistically so the UI can still start if absent.
10. Linux profile/config files live under `$XDG_CONFIG_HOME/delos` (or
   `~/.config/delos`) as versioned Java Properties files. Each profile has its
   own appearance file. Writes use a temporary file, `fsync`, and atomic rename;
   POSIX permissions are set to owner-only where supported.
11. Preserve SGSR shaders and licensing. Spatial SGSR and the existing video
   reconstruction modes need independent Linux GPU tests; ordinary temporal
   game SGSR inputs are not available from a decoded stream.
12. Pairing remains the original Android `PairingManager`, using a small shared
   `PairingTransport` interface. Android `NvHTTP` remains its own transport;
   Linux uses `HttpURLConnection`, XDG identity files, client-certificate TLS,
   and exact server-certificate pinning.

## Build and preview commands

Run from the repository root with OpenJDK 17. First use downloads pinned Gradle
and Maven dependencies. No system package installation occurs. Unless the caller
sets `GRADLE_USER_HOME`, all Gradle caches stay in `.gradle-linux/`.

```sh
./linux-desktop/gradlew --version
./linux-desktop/gradlew test jar --console=plain
./linux-desktop/gradlew buildNativeAdapters --console=plain
./linux-desktop/gradlew run
./linux-desktop/gradlew run --args='--fullscreen'
./linux-desktop/gradlew run --args='--render build/previews/boot.png --size 1280x720'
./linux-desktop/gradlew run --args='--home-preview --render build/previews/home.png --size 1280x720'
./linux-desktop/gradlew run --args='--devices-preview --render build/previews/devices.png --size 1280x720'
./linux-desktop/gradlew run --args='--controller-smoke'
./linux-desktop/gradlew run --args='--core-smoke'
./linux-desktop/gradlew run --args='--connection-smoke'
./linux-desktop/gradlew run --args='--video-smoke h264 /path/to/sample.h264'
./linux-desktop/gradlew run --args='--video-smoke h264 /path/to/sample.h264 --software'
./linux-desktop/gradlew run --args='--video-smoke hevc /path/to/sample.hevc'
./linux-desktop/gradlew run --args='--graphics-diagnostics'
./linux-desktop/gradlew run --args='--audio-smoke'
./linux-desktop/gradlew run --args='--discovery-smoke'
./linux-desktop/gradlew run --args='--render build/previews/boot-light.png --light --palette MINT'
```

`run` paths are relative to `linux-desktop/`. The preview title identifies it as a
preview. F11 toggles full screen. Keyboard focus, Enter/Space and pointer clicks
exercise the boot pills; both boot actions open live device discovery. The
fixture-backed home/library is available only with explicit `--home-preview`.
Discovery runs only in the
windowed UI; headless `--render` output is deterministic and shows the offline
  empty state. Selecting a host opens the shared DELOS PIN pairing path and, after
  pairing, the host's actual app list. Selecting a game and activating Launch
  prepares the DELOS session, starts native Moonlight, and opens the FFmpeg/Skia
  video plus Opus audio screen. Escape, controller Back or Disconnect attempts
  clean native teardown. Preview 17 physically authenticated to Sunshine,
  launched GoldenEye 007, and forwarded working Xbox controls. The stream's
  visible video froze and Moonlight later reported a normalized graceful
  termination; sustained visible playback remains unverified.
`--controller-smoke` loads SDL2, initializes and polls the native adapter without
opening a graphical window; it reports the count of connected mapped controllers.

Current shader backgrounds: CONTOUR (original default), NEBULA, PLASMA, LAVA,
CAUSTICS, BOKEH, ORBIT, STILL. Other original backgrounds are rejected explicitly
until ported. All eight original palette identifiers are accepted.

## Tests and evidence

| Check | Result |
|---|---|
| Initial branch/status audit | `linux-native`; only tracked pre-existing edit was PyroWave CMake; native outputs were untracked |
| `file` + `ldd` for existing core and PyroWave | PASS: x86-64 shared objects, all dependencies resolved |
| User's previous Intel PyroWave validation | User-reported exit 0, before this session; not a new measured streaming result |
| Sandboxed PyroWave `--vid 8086 --roundtrip --timeout 30` | Exit 2 with no output; `/dev/dri` is absent in the sandbox. Elevated retry interrupted by server restart |
| Linux wrapper `--version` | PASS: Gradle 9.7.0 on OpenJDK 17.0.21.1, amd64 |
| Linux runtime dependency graph | PASS: pinned Compose/Kotlin dependency graph resolved; no Android SDK required |
| Initial Kotlin compile | Initial Skia wrapper/pointer API issues were fixed; subsequent full build passes |
| `./linux-desktop/gradlew test jar --console=plain` | PASS, 67 tests: desktop preview 10, FFmpeg decoder sample test 1, Skia renderer 1, Opus audio test 1, GameStream transport 5, native core/callback 2, profile store 2, desktop settings store 2, native bundle extraction 1, SDL mapping 1, key mapping 1, video pointer mapping 2, original HomeCompact 12, HomeStandard 5, Motion 11 and StagePlanner 10; 0 failures, errors or skips |
| `./linux-desktop/gradlew test jar --console=plain` after manual host UI | PASS, 70 tests; includes 3 manual host address/port parser cases; 0 failures, errors or skips |
| `./linux-desktop/gradlew test jar --console=plain` after known-host persistence | PASS, 73 tests; includes known-host round-trip, duplicate replacement, removal, validation and owner-only file permissions plus high-resolution wheel mapping; 0 failures, errors or skips |
| `./linux-desktop/gradlew test jar --console=plain` after BUG-001 discovery validation | PASS: 80 tests, 0 failures/errors/skips; covers exact service/serverinfo validation, custom advertised/manual ports, malformed/non-GameStream responses, unique server-id deduplication, offline paired-host visibility, saved identity/certificate aliases, and normal boot without fixtures |
| `./linux-desktop/gradlew test jar --console=plain` after Sunshine serverinfo compatibility fix | PASS: 82 tests, 0 failures/errors/skips; includes the exact physical Sunshine XML fixture (`7.1.431.-1`, all-zero MAC, `PairStatus=0`), asserts the host remains visible while unpaired, and checks the Android-compatible interface policy |
| `./linux-desktop/gradlew test jar --console=plain` after BUG-002 pairing workflow | PASS: 88 tests, 0 failures/errors/skips; covers four-digit Android PIN generation, PIN presentation, timeout and cancellation of an in-flight host request, retry/error messages, XDG identity and certificate persistence |
| `./linux-desktop/gradlew test jar --console=plain` after Preview 5 pairing/TV changes | PASS: 90 tests, 0 failures/errors/skips; includes HTTP-vs-HTTPS endpoint regression, stage-aware 401 errors, no pre-pair authenticated app-list request, Android-compatible PEM/identity checks, failed-flow PIN visibility, fullscreen preference persistence, and JAR creation |
| `./linux-desktop/gradlew test jar --console=plain` after Preview 6 post-pair verification | PASS: 92 tests, 0 failures/errors/skips; includes HTTP PairStatus=0 followed by mutual-TLS HTTPS success and app-list retrieval, authentication-failure fallbacks that do not authorize apps, persisted-identity restart/reconnect without PIN pairing, and custom HTTPS-port persistence |
| `./linux-desktop/gradlew test jar --console=plain` after BUG-008 library-loading changes | PASS: 97 tests, 0 failures/errors/skips; includes controller-driven timeout Retry/Back actions, authenticated request serialization and real-app parsing, cached real-library round-trip/replacement and host scoping, mDNS duplicate/stale candidate coalescing and cooldown retry, plus the full prior suite |
| `./linux-desktop/gradlew test jar --console=plain` after Preview 8 launch/library changes | PASS: 99 tests, 0 failures/errors/skips; includes keyboard/controller activation of exact host app IDs, authenticated host box-art retrieval/cache, old-default migration to 1080p60/20 Mbps, launch/resume/active-app handling, plus the full prior suite |
| `./linux-desktop/gradlew test jar --console=plain` after BUG-010 lifecycle diagnostics | PASS: 100 tests, 0 failures/errors/skips; lifecycle test covers stable session ID and idempotent intentional shutdown; C++ bridge was rebuilt during the preceding clean test run |
| Preview 18 clean build `./linux-desktop/gradlew clean test jar packageLinuxTar writeLinuxTarChecksum --console=plain --no-daemon --max-workers=1` | PASS: clean Kotlin/JNI/native build, JAR, bundled-runtime app image and portable tar; 112 tests, 0 failures/errors/skips. Includes independent immutable Skia frame pixel ownership, latest-state renderer delivery, multi-GPU inventory parsing, once-only native termination cleanup, existing H.264/HEVC moving-sample hardware-requested/software comparisons and the complete prior suite |
| Preview 18 graphics diagnostics | PASS: reports CachyOS/kernel/session, DRM nodes/devices when visible, and Skiko's requested API. The extracted app-image invocation reported no DRM nodes; decoder test initialization logged a device candidate but did not establish hardware frame production. No new hardware capability is inferred. |
| `--video-smoke h264 … --software` | PASS: generated 320×180 36-frame moving H.264 sample decoded and delivered all 36 frames with 0 drops/errors through the explicit software-only CLI path |
| Preview 18 tar and Arch package integrity | PASS: tar SHA-256 `65df5a95b05fe91c4b55c47e41704c679accf048212081a2c733a5aaeabb908d`; Arch package SHA-256 `a59445dbf4ee558b3f75827bf009b4caf72b5d5d18d066f90a2adfaa7918872e`; sidecars verify. Metadata reports `1.3.3.preview-18`. Embedded Moonlight core `0b98d08eed77e891d2a48733025b67cef403f5f9d10ec6ba40eff90e506a81b7` and JNI bridge `f49d4b7cb3c74c1b659d3c02c2597a9f748a8de5f569aac7b1ba1f7b804daef0` match clean outputs. Diagnostic launcher and graphics compatibility doc are present. Package was not installed. |
| Preview 18 packaged native bridge smoke | PASS: extracted package app-image `--bundle-smoke` loaded adjacent Moonlight core and SDL adapter; three Moonlight stages resolved. jpackage still printed the known pure-virtual launcher warning and returned success. |
| Settings and profile integration | PASS: reuses LinuxProfileStore for profile selection/creation and saves live palette/theme/background/motion/scale edits for the selected profile; settings layout scrolls when it exceeds the window |
| Original boot headless raster, 1280×720 | PASS; generated and visually inspected as `linux-desktop/build/previews/boot.png` (ignored build output) |
| Fixture home/library raster, 1280×720 | PASS; generated and visually inspected as `linux-desktop/build/previews/home.png` (ignored build output) |
| Compact home raster, 720×720 | PASS; generated and visually inspected as `linux-desktop/build/previews/home-compact.png` (ignored build output) |
| CMake SDL2 JNI build | PASS with `--parallel 2`; x86-64 ELF and all `ldd` dependencies resolved |
| Current `./linux-desktop/gradlew buildNativeAdapters --console=plain` | PASS; CMake configured and both SDL controller and Moonlight core JNI adapters are up to date; native compilation remains capped at two jobs |
| `./linux-desktop/gradlew run --args='--controller-smoke'` | PASS: SDL2 plus the Moonlight-linked streaming adapter initialized and polled; 0 mapped controllers attached during this run |
| `./linux-desktop/gradlew run --args='--core-smoke'` | PASS: JNI called three real core stage-name exports, launch query export and advancing native clock (0→25 ms); no connection was started |
| `./linux-desktop/gradlew run --args='--connection-smoke'` | PASS: real native initialization functions populated `SERVER_INFORMATION`, `STREAM_CONFIGURATION`, and callback tables; explicitly no host contacted |
| Native callback JNI test | PASS: lifecycle/status/error, synthetic video decode unit, rumble and trigger-rumble reached Kotlin; no host contacted |
| SDL Moonlight input adapter | PASS: native SDL adapter links Moonlight common and builds; JNI callback test verifies host rumble and trigger-rumble dispatch; no physical controller or live input stream available |
| Keyboard and mouse mapping | PASS: test suite includes AWT/Win32 key translation and aspect-fit pointer coordinates; native input route compiles; no Sunshine host available for end-to-end confirmation |
| Wheel and focus-loss input handling | PASS: wheel direction/fraction conversion has unit coverage, native high-resolution scroll and input-release JNI compile; runtime needs a focused live stream to verify |
| XDG stream settings | PASS: round-trip, defaults, range validation and owner-only permission tests; settings feed the selected stream request |
| `./linux-desktop/gradlew run --args='--bundle-smoke' --console=plain` | PASS: loaded the JAR-embedded bridge/core and SDL adapter from a temporary XDG cache; three native Moonlight stage names resolved; no physical controller or host used |
| `./linux-desktop/gradlew createDistributable --console=plain` | PASS: generated the x86-64 jpackage app-image with bundled Java runtime and DELOS launcher/icon |
| `./linux-desktop/gradlew writeLinuxTarChecksum --console=plain` | PASS: generated `linux-desktop/build/distributions/delos-linux-1.3.3-preview-x86_64.tar.gz` (68 MiB) and SHA-256 sidecar; checksum verified with `sha256sum -c` |
| Refreshed portable archive after release notes and native lifecycle hardening | PASS: tar includes release notes and user install scripts; SHA-256 sidecar verifies |
| Tar installer/uninstaller exercise | PASS in isolated `/tmp` HOME: copied app image, wrote/removes user desktop entry, ran the installed `--bundle-smoke`, removed the app tree |
| `linux-desktop/package/arch/package-arch.sh` | PASS: built `delos-linux-preview-1.3.3.preview-1-x86_64.pkg.tar.zst`; `pacman -Qip`/file listing verified metadata and launcher; SHA-256 sidecar verified; package was not installed |
| Preview 3 `writeLinuxTarChecksum` and Arch package build | PASS: built `delos-linux-preview-1.3.3.preview-3-x86_64.pkg.tar.zst`; `pacman -Qip` reports `1.3.3.preview-3`, and the SHA-256 sidecar verifies. Package was not installed. |
| Preview 5 jpackage/tar and Arch package | PASS: `createDistributable writeLinuxTarChecksum` succeeded; `package-arch.sh` built `delos-linux-preview-1.3.3.preview-5-x86_64.pkg.tar.zst`; `pacman -Qip` reports `1.3.3.preview-5`, and the adjacent SHA-256 sidecar verifies. Package was not installed. |
| Preview 6 jpackage/tar and Arch package | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh` succeeded; `pacman -Qip` reports `1.3.3.preview-6`; package SHA-256 `f37bfda6a29113e6d53d55f79eec4690ff83e82df2c97163d4458faca9b032e9` verified. Package was not installed. |
| Preview 8 jpackage/tar and Arch package | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh` succeeded; `pacman -Qip` reports `1.3.3.preview-8`; package SHA-256 `6240f975d2eb0e7790ef168ebb8408d32113636d771c88358bd14d84f2b64567` verified. Package was not installed. |
| `./linux-desktop/gradlew test jar --console=plain` after Preview 10 request coordination | PASS: 103 tests, 0 failures/errors/skips; includes discovery cancellation, artwork concurrency/preemption and launch timeout host-state recovery without a second launch |
| `./linux-desktop/gradlew test jar --console=plain` with Preview 11 transport changes | PASS: 103 tests, 0 failures/errors/skips; sequential pinned serverinfo regression performs 20 requests before authenticated app-list and artwork checks |
| `./linux-desktop/gradlew test jar --rerun-tasks --console=plain` release verification | PASS after fixing the surfaced Skia resize regression: 103 tests, 0 failures/errors/skips; replacement triple buffers are allocated before the prior targets are released, and the previous displayed frame is cleared |
| `./linux-desktop/gradlew test jar --console=plain` with Preview 12 game-selection changes | PASS previously: 103 tests, 0 failures/errors/skips; local mutual-TLS coverage includes idle launch, matching resume, declined switch, rejected quit, busy-state post-quit verification and explicit Quit Game |
| `./linux-desktop/gradlew run --args='--transport-diagnostics 20' --console=plain` | PASS against physical Lees-Pc at 192.168.0.42:47984 using existing paired identity/pin; 20/20 sequential HTTPS serverinfo requests (360 ms first, 61–93 ms remaining), 16 authenticated apps (58 ms), Cemu artwork 1,673,259 bytes (236 ms); each request opened a new HTTP/1.1 connection |
| Preview 11 release build | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh`; `pacman -Qip` reports `1.3.3.preview-11`. Tar SHA-256 `6246079efe3f9c615fd2a650b483d5a27e6fbedd161077c78cdaafa673c9ad49`; Arch package SHA-256 `c3ffc6adde403f0c5c69db802936b0587b47120c3b1ad9f218bd20a6c261bf82`; both checksum sidecars verified. Package was not installed. |
| Preview 12 release build | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh`; `pacman -Qip` reports `1.3.3.preview-12`. Final tar SHA-256 `f06b6f1382ff101dd09b3be9e1c781d8e7d15f62834e00af1ad55cef08a9dd16`; Arch package SHA-256 `c785959829c2edc0c3621f538857caa935ec3fadd4184a4fd713e6b41a70dd49`; both checksum sidecars verified. Package was not installed. |
| Preview 12 diagnostic rebuild, Arch revision 13 | PASS: forced native bridge rebuild, `test jar`, `createDistributable writeLinuxTarChecksum`, and `package-arch.sh`; `pacman -Qip` reports `1.3.3.preview-13`. Packaged diagnostic launcher is executable. Embedded bridge SHA-256 matches rebuilt `libdelos-core-bridge.so` (`12f2df463074f22364a05b7432143096ed572c1f66964f3864f44ad684f3b5e8`); SDL bridge also matches. Tar SHA-256 `4819b2bc6aefdc968dea673f1263275782e439797a5241dd8c00c87cfec54f5c`; Arch package SHA-256 `bf8b977cdcf5b98ac87240eb5baf9600770a1dcd582ffee56277860c40a7bf6e`; generated checksum sidecars match. Package was not installed. |
| `./linux-desktop/gradlew clean test jar --console=plain --no-daemon --max-workers=1` Preview 15 | PASS: clean rebuild including both native adapters; 104 tests, 0 failures/errors/skips. Coverage includes exactly 36 decoded and delivered H.264/HEVC frames across repeated decoder lifecycles, 8 renderer present/draw/stop/cleanup cycles, 5 native callback lifecycle repetitions, idle launch, matching resume, different-app confirmation, BUSY host with omitted currentgame fields, rejected quit, and fresh authenticated state verification before launch |
| Preview 16 `./linux-desktop/gradlew clean test jar --console=plain --no-daemon --max-workers=1` followed by `./linux-desktop/gradlew test jar --console=plain --no-daemon --max-workers=1` | PASS: clean Kotlin/native build and JAR, then complete rerun after adding the black-content rejection test; 106 tests, 0 failures/errors/skips. Includes H.264/HEVC multi-frame RGB-content validation, black video rejection, renderer bitmap-retention through resize/active draw/detach/AWT queue drain, and the existing connection/session regression suite |
| `XDG_CACHE_HOME=/tmp/delos-linux-native-cache ./linux-desktop/gradlew run --args='--bundle-smoke' --console=plain` | PASS: packaged JNI bridge loads adjacent Moonlight core; 3 core stages available; SDL initialized (0 controllers attached) |
| Preview 16 distributable / Arch package | PASS: archive checksum verified; `pacman -Qip` reports `1.3.3.preview-16`; diagnostic launcher is executable in package. Core bridge SHA-256 `85f8b58c87a2fd2c951153dd1af08ca0b74fd61bc4263babb03d3f0ced9f3c7b` matches build and packaged application JAR; SDL bridge SHA-256 `27314bd0112091432e9e6ec2815e5379ea9423ed514a6c5d4b1f7d86be75473a` likewise matches. Portable tar SHA-256 `f638df7478f9684ce9a1b3baa76179cc6a3a9dc2151d621db5df619b82e1c7e2`; Arch package SHA-256 `9f81fccafed2c34334c4036bd58de98635fe592a53b4ae8405cab5cd32441687`; both checksum sidecars verified. Package not installed. |
| `./linux-desktop/gradlew clean test jar --console=plain --no-daemon --max-workers=1` Preview 17 | PASS: clean Kotlin/native build and JAR; 108 tests, 0 failures/errors/skips. Controller coverage checks primary Xbox A/B/D-pad/paddle mapping, trigger/stick normalization, player 0 and mask 1, default launch `gcmap=1`, non-consumption of gameplay actions, and controller navigation of the explicit exit confirmation |
| Preview 17 bundled bridge smoke | PASS: bundled JNI bridge loaded its adjacent Moonlight core; 3 core stages available; SDL initialized with 0 controllers in the build environment |
| Preview 17 distributable / Arch package | PASS: tar and package sidecars verify; `pacman -Qip` reports `1.3.3.preview-17`; diagnostic launcher is executable in the package. SDL bridge SHA-256 `95c370c17db4e2bbb9d4020e9e841dd9ed743db0425572f3f146e9682a29e92d` and core bridge SHA-256 `85f8b58c87a2fd2c951153dd1af08ca0b74fd61bc4263babb03d3f0ced9f3c7b` both match their resources in the packaged app JAR. Tar SHA-256 `9961349708a7c8bd684e6d2919d70f06d0aaaea35371eefee1dd19acf5dc2670`; Arch package SHA-256 `8bd0b889206eade110ab7be3df18f9d35681c8122966dca4f006429d20f316fe`. Not installed; physical remote input remains unverified. |
| `coredumpctl info/debug 607994` | PASS: identified SIGABRT in JDK 17 `libapplauncher.so` unload hook `LinuxLauncherLib.cpp:dcon()`; main launcher thread calls `Logger::log()` after the logger sink's lifetime ends. Separate from video decode. |
| `coredumpctl info/debug 379588` | PASS: `VideoDec` TID 381656 faulted inside `av_hwframe_transfer_data()` from `convertDecodedFrame()` while another thread was in `LiStopConnection()`/`stopVideoStream()`. The earlier HotSpot report has matching `libavutil.so.61` frames. This evidence led to serialized decoder access and removal of the pre-join FFmpeg flush. |
| Preview 15 desktop distribution and Arch package | PASS: `pacman -Qip` reports `1.3.3.preview-15`; diagnostic launcher is packaged executable. Rebuilt `libdelos-core-bridge.so` SHA-256 `e8aa3433b14f2529ce1a83494180b096aa8e7d5ec4267136886dce0d8390283c`, matching the app JAR and distributable JAR resources byte-for-byte; SDL bridge SHA-256 `27314bd0112091432e9e6ec2815e5379ea9423ed514a6c5d4b1f7d86be75473a`. Portable tar SHA-256 `e93b6a5fa435fed9fa565d28d6c7eac0e420ba9abec7cc20e485c249b8004c02`; Arch package SHA-256 `3c820255d60107fc7ef30fb5a303e61b529249f3676adf7f929fb00074c1cbdb`; package checksum sidecar verified. Not installed. |
| Preview 9 jpackage/tar and Arch package | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh` succeeded; `pacman -Qip` reports `1.3.3.preview-9`; Arch package SHA-256 `a28f9bc863e8bd1f0ac15fb35caf1896dc4f21902860ccf8635fa87b3153286c` and portable tar SHA-256 `da72590480dc249978b60c4bfcec5bc1001a94d33b87671c679e6ce28d1215c4` verified. Package was not installed. |
| Preview 10 jpackage/tar and Arch package | PASS: `createDistributable writeLinuxTarChecksum` and `package-arch.sh` succeeded; `pacman -Qip` reports `1.3.3.preview-10`; Arch package SHA-256 `a0dd37588dd74f60cb1553abd58a274d5b49fc8767ee4e568f8a039f6590be77` and portable tar SHA-256 `c5d5af1a21640b237e3396224451c54bdcf25cc6d6f3c4dbb9000ec0dae69df6` verified. Package was not installed. |
| `./linux-desktop/gradlew packageDeb` | BLOCKED: JDK 17 `jpackage` reports `deb` as an unsupported output type before packaging; `dpkg-deb` and AppImage tooling are unavailable |
| jpackage launcher exit diagnostic | WARNING: installed JDK 17 launcher prints `pure virtual method called` / `terminate called without an active exception` on exit even for an independent minimal Java app-image; the command returns 0. This is reproducible with the environment's jpackage and is not unique to DELOS. |
| Generated stereo Opus smoke | PASS: eight 20 ms packets encoded from generated 48 kHz PCM plus one Opus PLC packet decoded to stereo PCM with nonzero checksum; no output device opened |
| Audio callback/lifecycle synchronization | PASS: native bridge rebuilt; renderer ownership and submit/lifecycle operations serialize, and Pulse callback counters are atomic; active PulseAudio concurrency remains untested |
| libpulse output adapter | PASS: native adapter compiles and links `libpulse`; no playback was attempted, so server connection and audible output are unverified |
| Integrated paired-app launch route | PASS: desktop app selection now prepares `/launch`, constructs `NativeMoonlightConnection` with the Skia video renderer, and provides native disconnect; no real host was contacted |
| Generated H.264 smoke sample | PASS: hardware-preferred and forced-software paths each decoded 6×160×90 frames with non-black BGRA; diagnostics distinguish `requested=vaapi active=vaapi` from `requested=software active=software`; Intel hardware unverified |
| Generated HEVC smoke sample | PASS: hardware-preferred and forced-software paths each decoded 6×160×90 frames with non-black BGRA; diagnostics distinguish requested from active decoder; Intel hardware unverified |
| Skia video renderer test | PASS: triple surface allocation, frame publication, and 1280×720 → 1920×1080 reallocation |
| Intel HD 630 VA-API | NOT VERIFIED: `/dev/dri` is absent in this shell environment; smoke output does not establish hardware acceleration |
| Native core bridge `file` + `ldd` + JNI symbols | PASS: x86-64 ELF; existing core and all transitive dependencies resolved; three JNI exports present |
| Linux mDNS adapter and interface selection | PASS against JmDNS 3.6.5. With network access, `enp2s0` (192.168.0.141) and active veth/bridge/Tailscale interfaces were selected, matching Android's policy; `lo` and the down `docker0` were ignored. Docker/Tailscale did not block Ethernet discovery. |
| `timeout 30s ./linux-desktop/gradlew run --args='--discovery-smoke' --console=plain` | PASS, process exit 0: discovered and validated physical Sunshine host `Lees-Pc` at 192.168.0.42:47989; the probe accepted appversion `7.1.431.-1`, host id `7B07F9D9-F6F6-FE2C-7310-325CCFC2A465`, and HTTPS port 47984. Smoke found 1 compatible host. |
| `curl -v --connect-timeout 5 http://192.168.0.42:47989/serverinfo` | PASS outside the network sandbox: connection from 192.168.0.141, HTTP 200, exact Sunshine XML supplied by the user. No network configuration was changed. |
| Linux identity and `/serverinfo` loopback tests | PASS: RSA certificate and stable ID persist, client key is owner-only, and serverinfo carries the DELOS identity query fields |
| Pinned mutual-TLS `/applist` loopback test | PASS: client certificate authenticated, paired host certificate pinned, and app title/ID/UUID/HDR parsed; this was a local test host |
| Paired `/launch`/`/resume` loopback test | PASS: launch and same-app resume send the expected parameters over pinned mutual TLS; server/GFE version, codec flags, remote-input AES key, Android-compatible IV and RTSP URL are retained; no real game was launched |
| Existing-app stop/switch loopback test | PASS: `/cancel` is followed by authenticated state recheck; a cleared host proceeds to launch, while an app still reported active is refused; no real game was stopped/launched |
| Changed host-certificate loopback test | PASS: stale pin never replaces the saved pin; only unverified server-info is used to allow DELOS's authenticated re-pair path |
| Headless DELOS devices-screen raster | PASS; `devices.png` generated and visually inspected; raster mode never starts mDNS |
| Physical Preview 17 controller and launch verification | PASS: Xbox Elite Series 2 buttons, sticks and triggers controlled GoldenEye 007 after Sunshine authentication and launch. Other controller families remain untested. |
| Sustained physical video presentation | NOT VERIFIED: user reports DELOS video froze while the game continued on Windows; the supplied trace ends with native graceful termination error 0. BUG-010 remains open. |
| Physical audio quality and A/V sync | NOT VERIFIED |
| Preview 18 GPU and renderer A/B | NOT RUN: current app build environment had no visible `/dev/dri` nodes or Sunshine display session. Requires CachyOS physical testing. |
| `./gradlew :app:compileDebugKotlin --max-workers=2 --console=plain` | BLOCKED: Gradle 9.9.1 ran, but Android SDK location is unavailable (`ANDROID_HOME`/`sdk.dir` not configured). No SDK was installed or system configuration changed. |

Installed pkg-config versions observed: libavcodec 63.24.100, libavutil 61.19.100,
libva 1.24.0, SDL2 2.32.74, SDL3 3.4.20, PipeWire 1.6.11, Opus 1.6.1.
Development library availability is not evidence of hardware decoding.

## Preview reuse findings

`app/src/debug/java/com/limelight/shell/ScreenPreviews.kt` has boot, start,
home, devices, pairing, settings, overlays and keyboard previews. Its
`PreviewFixtures.kt` contains a fixed 14-game library, five PCs, three profiles
and metadata. It also writes Android bitmaps and uses Android Context/preferences,
so the whole harness cannot simply be compiled on desktop. Boot shares its actual
composition; the visible 12-game home fixture is now ported into the desktop
preview. Next share more of the original `GameLibrary` composition and extract
repository/resource/artwork adapters while retaining explicit preview-only
behavior and isolated preview storage.

## Known limitations and missing functionality

- Home remains a fixed-data preview. The paired-host app library, host artwork,
  and direct launch are connected; richer metadata, filters, hide/reorder, and
  the original full game overview remain unimplemented.
- Profile/config persistence exists as a tested service; Settings can switch and
  create profiles, while rename/delete and original avatar/profile artwork flows
  remain unimplemented.
- SDL2 navigation and primary controller forwarding are connected to Moonlight.
  Preview 17 physically verified the Xbox Elite Series 2's buttons, sticks and
  triggers in GoldenEye 007. Other controller families, multiple remote pads,
  haptics and hotplug during gameplay remain unverified. Additional connected
  pads are detected by SDL but are not yet mapped to distinct remote slots.
- Keyboard, mouse position/buttons and vertical wheel events are routed to
  Moonlight. Live host behavior, non-US layouts, and focus-loss recovery beyond
  surface disposal remain unverified. Exit shortcuts are Escape,
  Ctrl+Alt+Q and controller Select+Start.
- Linux GameStream mDNS now discovers and validates the physical Sunshine host
  on `enp2s0`. The user physically confirmed Vibepollo PIN pairing. Preview 6
  corrects post-pair pinned HTTPS verification and app-list retries. The user
  physically confirmed the host's 16 real applications load. Apollo pairing
  still needs live verification. Preview 11 HTTPS and RTSP were physically
  reliable in tested sessions, with first video frames decoded; sustained
  gameplay and audio/input quality remain to be checked. BUG-013's duplicate
  serverinfo and HTTP transport differences have been fixed and live-tested.
  Preview 15's BUG-014 fix treats BUSY with omitted app identity as
  an active unknown session; source-level transition tests pass, but the rebuilt
  package still needs physical verification against Lees-Pc.
- Entering a manual host address currently uses a keyboard; the original DELOS
  on-screen keyboard and controller-first text entry have not yet been ported.
- The DELOS `/cancel`/launch switching path is covered by the local TLS host;
  real Sunshine/Apollo behavior and the protection against stopping another
  client's session still require live-host verification.
- Native `LiStartConnection`/`LiStopConnection` and callback plumbing are
  implemented. FFmpeg H.264/HEVC decoding, BGRA conversion, Skia buffer
  allocation, and Compose aspect-fit presentation are present and tested with
  local samples. Preview 17 physically reported active VA-API decoding and
  6,718 frames delivered before the session ended. The selected DRM/GPU device
  is absent from that old log; it does not attribute decode to HD 630 versus
  GTX 1050 Ti, or prove visible presentation. BUG-010 remains open.
- Native Opus and PulseAudio-protocol output are implemented and connected to
  Moonlight's callbacks. Preview 17 reports physical Opus initialization, but
  audible playback has not been confirmed. PipeWire-Pulse
  compatibility, audible output, server restart recovery and sink-change behavior
  remain unverified. The stream request currently uses stereo; the decoder
  accepts multistream layouts up to eight channels for future surround support.
- Video frames are presented as soon as decode completes; there is no audio-clock
  video pacer yet. PulseAudio timing and buffering are active, but end-to-end AV
  synchronization has not been implemented or measured.
- Physical VA-API frame mapping was reported, but the chosen GPU is not recorded
  and sustained visible output was not verified. Hardware-to-system-memory
  transfer and BGRA conversion still copy pixels; only the JVM byte-array frame
  copy is avoided. HDR tone mapping, color
  management, frame pacing, Wayland latency and 4K performance are unimplemented
  or unverified.
- No in-stream menu/overlay, on-screen keyboard or original animated launch/exit
  transition yet. Current settings are global defaults rather than per-game
  overrides.
- English resource reader currently serves the boot strings only; full locale,
  plurals and formatted-resource handling remain to be ported.
- Desktop pill/stage adapters retain the original dimensions and motion constants
  but do not yet implement every Android focus/press/entrance behavior.
- KDE wallpaper palette integration and the three non-shader backgrounds remain.
- No claims about 1080p/4K latency, HDR, performance, GPU acceleration or Wayland
  presentation. The jpackage tar and Arch package are smoke-tested; Debian and
  AppImage outputs are not available with the installed packaging tools.
- Android Kotlin compilation did not start because this environment lacks an
  Android SDK; the original app source changes are narrow extractions, with call
  signatures at the original screen entry point preserved.

## Next tasks

1. Install Preview 20 on the physical CachyOS machine with
   `sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-20-x86_64.pkg.tar.zst`;
   verify idle launch, matching resume, different-app confirmation, BUSY with
   unknown app identity, Disconnect preserving the host app, and confirmed
   Quit Game followed by idle verification. Capture timestamped diagnostics
   during sustained 1080p60 gameplay.
2. Run accelerated/software renderer A/B at identical quality settings. Compare
   mutable triple buffers with `JAVA_TOOL_OPTIONS=-Ddelos.video.immutableFrames=true`;
   correlate the overlay and frame checksum with visible motion on the TV. Keep
   BUG-010 open until sustained visible gameplay is confirmed.
3. Capture Moonlight's raw host termination reason in the new selective log;
   verify natural termination returns to the library and allows another launch.
4. Keep BUG-005/006/007/011/012 open until their acceptance criteria are checked.
5. Extend the live host-app library with SteamGridDB artwork and IGDB metadata;
   these services remain unported.
6. Validate the native window, controller focus and animated backgrounds under
   KDE Wayland; exercise the Xbox pad/rumble when connected.
7. Finish profile UI with rename/delete and original profile avatar assets.
8. Verify audio playback through PulseAudio and PipeWire-Pulse, including
   underruns, sink changes and teardown.
9. Validate H.264/HEVC VA-API on the target Intel HD 630, optimize transfer and
   presentation, and add frame pacing, HDR/color handling and resize polish.
10. Integrate PyroWave presentation and feasible SGSR paths; add stream overlays
    and settings after sustained standard gameplay is stable.
11. Test with a real Sunshine host at 1080p and 4K on the target machine; record
    actual decoder, latency and performance results.
12. Test the app-image launcher on target; address the known JDK launcher
    shutdown warning with a supported runtime. Produce AppImage/deb packages
    when packaging tools and supported package inputs are available.
13. Verify 1080p60 H.264 video, audible audio, Xbox input, session stability and
   clean disconnect against Lees-Pc before expanding the gameplay target.
