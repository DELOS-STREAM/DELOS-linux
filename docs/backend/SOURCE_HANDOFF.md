# Backend source handoff for Michal — 2026-12-04

Destination: [DELOS-STREAM/DELOS-linux, lee/backend-fixes](https://github.com/DELOS-STREAM/DELOS-linux/tree/lee/backend-fixes).
This branch delivers **our existing external-worker backend improvements** for
Michal to integrate. It does not merge his rewritten in-process MoonBridge engine.
No release, binary publication, installation, main or linux-native push is part
of this handoff. The API remains provisional for integration review.

## Verified delivery

Initial source delivery was pushed and independently verified on 2026-12-04:
`b3aec68bfa250405fc6d6d7addb2800834afcee8` matched local and remote
`lee/backend-fixes`. The push created the branch without force or tags;
remote main and linux-native hashes were unchanged. A subsequent documentation-only
commit records this receipt; consult the branch tip for the latest handoff.

## History and scope

The branch retains all 17 original backend commits from common base `aedb5ff4c`
through `4414a78ac`, plus the preserved player-path fix `574643501` and this
handoff's documentation. No original commit was rewritten or squashed. Direct
queries after fetching the official Linux repository found no existing remote
`lee/backend-fixes`; the initial push created it without force. Future updates
must preserve its remote history.

The previous local architecture-review branch is preserved as
`review/michal-native-baseline-20261204` at `b96989b62`. Its rewritten-engine base
and its documentation commit are **not ancestors** of this export branch.
Original worktrees and all 29 dirty files were snapshotted, retained in place,
and checked against their saved hashes. The two temporary-player helper fixes
were copied to an isolated export checkout; their originals remain uncommitted.

| Improvement | Original commit / source |
| --- | --- |
| Phase 1 GUI-independent Java 17 lifecycle service, standalone client/benchmark tools and desktop adapter | `d1802cfce` |
| Interface/IPC proposal, review and integration contract | `b910ba25b`, `7c7becbfc`; API 2 contract supersedes the initial proposal |
| Phase 2 service, typed API 2, authenticated IPC 1, independent native worker and regressions | `47dbdb4ec` |
| Decoder readiness separated from presentation | `520a9e398` |
| Authenticated bootstrap before Qt/SDL/platform initialization, startup diagnostics | `de2579fdf` |
| Failed-session supervision, terminal-event draining and disconnect/exit failure preservation | `4cb54cbd7` |
| Native display/window environment diagnostics | `91e10be4a` |
| Deterministic child ownership through reaping; retain parent-death protection; unexpected zero exits fail | `39ade46eb` |
| Packaged-lifetime and native/RDP-separated benchmark evidence | `3cc450d9c`, `f628840d7`, `62ad1f749` |
| Experimental checkpoint and controlled moving-60-FPS tooling/gates | `4414a78ac` |
| Actual player.html, root/index aliases, path diagnostics and two regressions from preserved work | `574643501` |

Other original commits in the range are package/physical-test findings and interface
documentation. The complete inventory is available with
`git log --reverse --oneline aedb5ff4c..lee/backend-fixes`.
The baseline is the old Linux implementation already shared in repository history;
it is not a replacement tree of Michal's current GUI.

## Architecture and worker integration

Java 17 owns session orchestration; native Moonlight Qt 6.2.0 owns all decoding,
AVFrame/surface lifetime, renderer/pacing, audio, window and gameplay input. No
video, PCM or controller sample stream crosses Java/IPC. Phase 1 API 1 remains a
rollback/reference adapter. API 2 is an application-owned BackendService with a
platform driver, immutable requests/snapshots, operation deduplication, generation
IDs, JVM-wide admission, typed failures and cleanup quarantine/recovery.

The experimental executable is independent of the protected original worker.
Build inputs are pinned Qt commit `de2467e433821664cdd2224aad8c89a625be1ad9`, the
original DELOS worker patch, `linux-backend/native/experimental-worker.patch`,
and `delosipc.cpp/h`. It uses a private source/build copy. Upstream implementation
and licensing/attribution remain intact. No dependency on the sibling reference
Moonlight installation is added at runtime. Build/package provenance and external
library dependencies: [native SOURCE](../../linux-backend/native/SOURCE.md).
The protected original worker remains SHA256
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.

The only desktop source changes relative to the common base are deliberate
Phase 1 wiring: `Main.kt` delegates host preflight/process waiting/cleanup to
`WorkerBackendCoordinator`, the new coordinator adapts existing Linux models,
and Gradle adds the standalone Java sources. There are no layout, theme, asset,
widget or Android changes in our delta. These wiring changes are historical
integration examples: **do not transplant the old Main.kt into Michal's new GUI**.
Michal can select the service, lifecycle invariants, tests and worker hooks independently.

## Streaming lifecycle and interface

Read [API 2 integration contract](COMPOSE_INTEGRATION.md) and
[implementation](PHASE2_IMPLEMENTATION.md) before integration. Do not combine the
initial API 1 proposal with the implemented API 2 as if they were the same API.

1. Validate capabilities, immutable resolved settings and private one-host/one-app
   credential binding. Native launch revalidates numeric app ID against a fresh
   app list over pinned mutual TLS. No title-based replacement/destructive retry.
2. Admit one session, create private runtime lease/socket/profile, start the child
   on `WorkerProcessOwner`, authenticate IPC, then allow native platform startup.
3. CONNECTING → STREAMING requires connection success, a decoded frame and an
   upstream render-call return. This is submission evidence, not panel presentation.
   Decoded readiness remains available independently. Audio readiness is initialization.
4. Keep the creating owner thread alive until its child is reaped. Linux
   PR_SET_PDEATHSIG remains armed; JVM executor retirement cannot kill an active
   session, while backend death still terminates the worker.
5. Disconnect/cancellation requests bounded stop, waits for exit and drains terminal
   messages, releases/reaps resources and cleans private state. Intentional disconnect
   leaves the host app running. Unexpected worker termination, including unsolicited
   zero exit, is FAILED rather than COMPLETED. Primary and cleanup errors survive;
   unconfirmed cleanup quarantines new admission until explicit recovery.

IPC 1.0: owner-private AF_UNIX socket, same-UID peer credentials, 256-bit per-launch
stdin token, strict UTF-8 NDJSON (64 KiB maximum, bounded depth, duplicate-key
rejection), version/session/generation/sequence checks, bounded command/replay caches.
Authentication precedes Qt/SDL initialization. No network listener is introduced
by the backend. The optional moving-source HTTP fixture is a separately invoked,
explicitly allowlisted, temporary validation helper, not a backend service.

The service retains at most 64 lifecycle events and eight isolated observers;
statistics are latest-only, at most 1 Hz. Native counters distinguish decode from
submission; null metrics remain unavailable, not zero. Menu requests survive
snapshot resync. GUI/GAMEPLAY input handoff is applied/acknowledged on the native
SDL owner thread, with release, capture and focus semantics. Keep settings and
fullscreen intent owned outside the service; observed state must not overwrite them.

## Performance evidence and limits

Control-plane improvements bound work and avoid media-path interference: latest-only
telemetry, bounded history/observers/queues, nonblocking subscriber isolation,
selector-based IPC waits instead of 2 ms polling, and socket writes off media
callbacks/SDL command locks. The lifecycle fix enables sustained sessions; it is
not a decoder or render-speed optimization. Upstream pacing/decoding is retained.
No measured 60-FPS speedup or latency improvement is claimed.

Historical unattended native output, awake fullscreen DP-1, Intel VA-API, zero
RDP clients and no active KRDP capture, same 1080p60 target settings:

| Client | Duration | Incoming / decoded FPS | Rendered FPS | Pacing discards |
| --- | ---: | ---: | ---: | ---: |
| Experimental backend package `39ade46eb` | 316.52 s | 21.85 / 21.85 | 21.81 | 0.01% |
| Installed Moonlight Qt 6.2.0 | 316.70 s | 21.66 / 21.66 | 21.66 | 0.00% |

The Desktop source delivered about 22 FPS. The backend's 300-second telemetry
window showed equal decoded/submission increases; unequal short samples are not
proof of drops. No controlled moving 60-FPS comparison has completed. KRDP was
administration only; remote capture controls remain separate from native output.
DPMS/asleep output confounded earlier low render-rate observations. No product
code or permanent system setting was changed to address that. Hardware/counters
and compositor mapping do not establish human-observed video, audio or input.
The complete evidence, including separately labelled RDP controls, remains in
PORTING and [HD 630 benchmark](HD630_BENCHMARK.md).

## Current automated verification

Fresh verification was run from the isolated export checkout, reusing the pinned
Gson dependency and unchanged experimental executable, with separate build outputs.
No host/game/display stream was started. Standalone javac/Java heaps are capped at
256 MiB; desktop Gradle uses one worker, configured 1536 MiB heap/512 MiB metaspace,
768 MiB test heap/one fork and native compilation at most two jobs.

| Command/check | Actual result |
| --- | --- |
| `linux-backend/tools/backend test` | PASS: API 1 18, API 2 service 30, wire 13, profile 6, owner 3 = **70**, failures 0 |
| `python3 -m unittest discover -s linux-backend/tools -p 'test_*.py' -v` | PASS: **10**, including player file/aliases and absolute-target request regressions |
| `linux-backend/tools/backend native-test /path/to/delos-stream-worker-ipc1` | Final serialized retry PASS: native integration **11** + protocol **14** = **25**, failures 0 |
| `./linux-desktop/gradlew test --offline --no-daemon --max-workers=1 --console=plain` | PASS: **173** tests / 36 suites, zero failures/errors/skips, 7m33s; includes unchanged core/adapters build, SDL smoke, protocol and window/fullscreen regressions |
| Protected original worker digest | PASS: unchanged `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`, never rebuilt |
| Source/history content audit and original dirty-file hashes | PASS within the audit scope below |

Set `DELOS_GSON_JAR` to the pinned Gson 2.11.0 JAR before standalone commands;
expected SHA256 `57928d6e5a6edeb2abd3770a8f95ba44dce45f3b23b7a9dc2b309c581552a78b`.
The reused unstripped test worker SHA256 is
`fe2e2c83896a5207f21e5a0b6d5008cf82129554d512492f9c4841e7b0d2c9c9`.
Stripping a temporary copy reproduced the immutable packaged worker byte-for-byte:
`e6b48205178ebea8f5cb7f92e7894819a94779fcd1d997dea0dd2ad4aaf88173`.
The current delosipc.cpp/h also match the retained experimental build sources.
No native worker rebuild, package build or installation was needed.

**Initial native failure retained:** the first native attempt ran alongside desktop
compilation. It passed cached-executor retirement and the fake service's 65-second
STREAMING lifetime, then failed `Long probe did not stop` at the existing
three-second probe-exit assertion. After desktop finished, the entire unchanged
native suite passed once with the same binary and deadlines. This shows an
intermittent timeout; concurrency is a possible confounder, not an established
root cause. Do not claim the initial attempt passed, relax the timeout to hide it,
or call the issue fixed. If it recurs, retain the probe log/stack before fixture
cleanup and investigate shutdown versus scheduling. No speculative code change
was made for this handoff.

The 65-second native test uses an offline protocol probe and separately exercises
fake-service STREAMING state; it proves lifetime invariants, not actual media
presentation for 65 seconds. Backend-death tests cover orderly/forced termination;
worker-death tests cover failure classification and subsequent admission. Other
regressions cover readiness failure, exit/disconnect races, cancellation before/
during connection, deduplication, malformed/authentication frames, cleanup quarantine,
recovery, bounded subscribers and repeated resource cleanup.

The 433/319 test counts from the separate rewritten-engine review belong to
`b96989b62` and are not verification of this older backend branch. Raw fresh logs
remain local; do not conflate automated tests or old native-output measurements
with pending physical acceptance.


## Content audit and preservation

All backend commit deltas from `aedb5ff4c` were inspected, including added lines
through the original 17-commit history. No credential values, private identities,
local configuration, screenshots, videos, packages, JARs, compiled native files,
cache directories or generated build outputs are added by our changes. The
private-key-header match is a literal parser delimiter in Profiles.java, not
key material. Offline certificates used by tests are generated temporarily.
The benchmark example is a template, not a live configuration. No pairing profile
or private test log is committed. This audit covers our delta; it is not an audit
of every pre-existing Android repository blob.

The two newly committed helper files exactly preserve the original dirty versions.
The GUI changes already dirty in the original checkout were never copied or staged.
Private preservation snapshots and raw logs remain under
`/tmp/delos-backend-export-20261204`; build outputs remain ignored and local.
No protected worker or native media implementation was rebuilt for this handoff;
the isolated desktop suite compiled its own unchanged native adapters/common-c.

## Known limitations and integration priorities

* API 2/IPC 1 are provisional. The branch's old Compose client stays on API 1;
  API 2 is not wired into Michal's rewritten streaming engine. Decide which
  boundaries/invariants fit that engine before integration; do not merge wholesale.
* External native window, not a foreign-surface embedding API. Physical Wayland
  focus/capture/overlay ordering, fullscreen return and input ownership need tests.
* Unsupported operations remain explicit: remote quit/runtime bitrate provider,
  app UUID requests, fractional FPS, AV1/HDR, custom display/audio route, VRR,
  text/keyboard injection, PyroWave and SGSR. Do not advertise approximations as support.
* Native decode/submission counters are not compositor/panel frames; GPU time,
  physical presentation latency, dropped frames and audio latency remain unavailable.
* Controlled moving 1080p60, CPU/GPU utilization/pacing distributions and physical
  acceptance remain pending. The prepared player/gates do not certify Windows
  playback or source capture cadence.
* Still required physically: sustained native HD 630 gameplay on an awake display,
  visible motion, audible audio/AV sync, controller/rumble, keyboard/relative mouse,
  focus/menu/capture transitions, reconnect/error paths and display wake/fullscreen
  recovery. Keep RDP visibility issues separate from lifecycle correctness.
* An intermittent three-second long-probe shutdown timeout occurred on the first
  native run; one unchanged serialized full retry passed. Cause remains unconfirmed.
  Keep the failure and retry visible when interpreting the baseline.

Integration order: review contract and ownership/cleanup tests; select reusable
pieces with Michal; keep a green backend/native baseline; then perform controlled
moving 1080p60 reference comparisons before optimizing a demonstrated bottleneck.
No new architectural or GUI implementation changes are included in this delivery.
