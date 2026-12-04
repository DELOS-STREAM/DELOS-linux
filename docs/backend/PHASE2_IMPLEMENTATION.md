# Provisional API 2.0 experimental backend

Current source delivery: `lee/backend-fixes`; [handoff](SOURCE_HANDOFF.md) owns the
latest audit/tests and integration considerations. The original branch/package
chronology below is retained. Source push is authorized; binary releases and
installation are not. No rewritten Michal backend is merged into this implementation.

Implemented locally on `backend/phase1-interface`, 2026-12-02. The maintainer
approved API 2.0 as the working development contract and explicitly authorized a
separate experimental worker build. Original GUI developer review is still pending.
This is a local test package, not a published preview or stable release.

## Implemented boundary

`org.delos.backend.v2` is a Java 17 control plane, with Gson 2.11.0 only in the
IPC/client layer. API models and service do not import Compose, Kotlin, AWT,
Android or DELOS desktop models. The existing GUI remains on its existing path;
there is no automatic switch of the GUI to API 2.0.

- `Api`: immutable host/app/credential references, rational frame rate, requested
  configuration, capability evidence, typed control/results, state snapshots,
  lifecycle events, metrics and failures with bounded detail maps.
- `BackendService`: application-owned service with shared admission across its
  instances in the same application JVM, operation deduplication, generations,
  readiness timeout, bounded cancellation/reaping/cleanup and explicit quarantine
  recovery. Launch/wait/cleanup failures, including LinkageError, cannot produce
  a successful result. Primary and cleanup errors are retained separately.
- `Handle.watch`: isolated background subscribers, a 64-event history, explicit
  resync on a sequence gap, retained terminal snapshot and distinct menu-request
  events. Unsubscribing does not stop the stream. Telemetry is latest-only and
  cannot grow lifecycle history. Slow subscribers cannot block media or supervision.
- `IpcWorkerDriver`: validated private paired profile, server UUID/address/port/app
  binding, experimental worker checksum/marker verification before launch,
  private runtime lease, authenticated local socket, supervision and orphan cleanup.
- `Client`: standalone capabilities/probe/profile preparation/streaming commands.
  No SDK, Gradle or Compose runtime is needed by the packaged client; Java 17+
  with `jdk.net` and the declared system native dependencies are required.

The original API 1 remains available for rollback/benchmarking. Its fatal-error
handling is also fixed, with regressions for launch, wait and cleanup. Broader
API 2 hardening is not retrofitted into the legacy API or the original checkout.

## Native worker integration

Base: pinned Moonlight Qt 6.2.0, commit
`de2467e433821664cdd2224aad8c89a625be1ad9`, original DELOS worker patch plus a
focused experimental hook patch and `delosipc.cpp/h`. The protected executable
SHA256 remains `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
Only `delos-stream-worker-ipc1` is rebuilt and packaged here.

Upstream still owns decoding, AVFrame/surface lifetime, renderer choice, pacing,
audio, SDL window and gameplay input. No frames, PCM buffers or controller sample
stream pass through Java/IPC. Media hooks only publish native counters/facts.
The worker uses numeric app ID and revalidates it against a fresh pinned mutual-TLS
app list using upstream NvHTTP before launch; cached profile entries are not the
source of authority. Missing/duplicate IDs and host conflict become structured errors.

IPC 1.0 uses a fresh owner-private Unix socket, same-user peer credentials and a
256-bit per-launch stdin token. stdout/stderr remain private diagnostics. Frames
are strict UTF-8 NDJSON, <=64 KiB, bounded depth, duplicate-key rejection, explicit
major/generation/sequence checks and bounded request/result storage. Native socket
writes are outside the SDL command lock and media callbacks. Java uses NIO selectors
rather than periodic 2 ms polling. Parent death terminates the experimental worker;
known dead leases are conservatively cleaned on a later startup. Unconfirmed leases
are retained instead of deleting possibly live identity material.

Initial configuration is immutable and applied through upstream's proven CLI/settings
parser. The IPC start message selects the authoritative app ID; the SDK derives
both the CLI options and recorded startup options from one immutable request.
Runtime configuration changes other than advertised controls are not supported.
A disconnect wire acknowledgement means accepted; the API completion waits for
native exit, input cleanup, child reaping and private-file cleanup. Final native
error/state messages are drained before producing a terminal result.

## Readiness, observations and controls

STREAMING requires connection success, a decoded frame and an upstream render call
returning after submission. `presentationEvidence=upstream-render-call-returned`
is explicit: this is not compositor/panel presentation or measured input latency.
No probe fixture emits these video facts. Audio readiness means upstream Opus/SDL
initialization succeeded, not proof of audible output or audio latency.

At most once per second the worker reports cumulative decoded/submitted frames,
render-call microseconds, decoder/frontend/backend names, hardware selection,
negotiated video setup, audio initialization/channels/rate and window/input state.
GPU time, panel timings, dropped frames and audio latency are unavailable unless
there is an actual measurement source; null never means zero. Worker timestamps
are session-relative; service timestamps have a different clock domain.

Input ownership is acknowledged on the native SDL owner thread. GUI mode releases
keyboard, mouse and gamepad state and suppresses gameplay events; resume requires
observed focus and successful capture. Held axes resynchronize through upstream
mapping; held buttons require a fresh press. Guide or Ctrl+Alt+F10 emits a menu
request. Focus loss releases forwarding without pretending the GUI opened a menu.
Native window ID is process-local SDL metadata, not a foreign surface/embed token.
Compositor activation may return FOCUS_REQUIRED/CAPTURE_FAILED. No GUI overlay or
compositor bypass is implemented. The settings repository remains the sole owner
of saved fullscreen intent; observed window state is not persisted.

## Supported configuration and explicit limitations

Current adapter: H264/HEVC SDR, integer FPS, automatic/software decoder request,
upstream automatic renderer, fullscreen/windowed startup, VSync with optional
frame pacing, fit scaling and 2/6/8 audio channels. Hardware capability evidence
stays unknown until an actual stream; compiled code is not physical verification.
Unsupported options are rejected before launch, not silently approximated.

Not implemented: host-side runtime bitrate/remote quit provider, AV1/HDR control,
fractional-rate application, alternate display/audio routing, live resizing/VRR,
remote text/keyboard injection and PyroWave/SGSR integration. `quitRemoteApplication`
and unavailable controls return UNSUPPORTED; disconnect never intentionally
terminates the host app. App UUID validation is unavailable and nonempty UUID
requests are rejected; numeric ID plus paired server identity is used.

The built worker has VA-API/EGL, VDPAU and Vulkan/libplacebo paths. Optional CUDA
interop is not compiled (`HAVE_CUDA` absent); do not advertise NVDEC acceptance.
NVIDIA/AMD/Steam Deck and Gamescope require separate physical/ABI validation.
The package targets the build host's CachyOS/Arch x86-64 library ABI, not every
Linux distribution or an out-of-box SteamOS runtime.

## Validation and next acceptance

Standalone regressions exercise fatal errors, admission, cancellation, late launch,
cleanup quarantine/recovery (including blocked cleanup), event replay/observer
isolation, capability rejection, framing and private profile fresh-load binding.
Compiled-worker probes exercise authentication, telemetry without fake readiness,
error/end draining, input rejection before a session, parent death/orphan cleanup,
request replay and malformed/version/generation frames. These are explicitly
protocol fixtures; no streaming host, real decoder, audio device or display is used.
Actual counts/commands and package verification belong in the dated PORTING entry.

Physical acceptance remains: real pinned host/app ID, HD 630 VA-API/EGL moving video,
normal/error termination, focus/capture, Xbox input/rumble, audio sync/routing,
fullscreen return and sustained matched performance. Keep the published/installed
DELOS baseline available. Build/install/use: [experimental instructions](EXPERIMENTAL_INSTALL.md).

For benchmarking retain A=standard Moonlight Qt and B=protected direct worker.
The earlier C=legacy client with protected worker isolates the Phase 1 control
plane. Add D=API 2 plus experimental IPC worker; do not describe B/D as a pure Java
overhead comparison because D also contains native instrumentation. Optionally
compare the experimental binary with IPC disabled as another control, using the
same private profile/options. Record actual negotiated paths and all process costs.

## Phase 2.1 startup ordering (2026-12-03)

Experimental real startup now consumes stdin bootstrap, connects the private Unix
socket, validates the same-user peer, sends hello and waits for authenticated start
before platform/EGL detection, SDL, QGuiApplication, profile parsing or host discovery.
Probe retains its offline path. API 2 and IPC 1 wire contracts are unchanged; no
handshake deadline increase or authentication bypass. Cancellation before SDL is
handled by the independent IPC thread and bounded shutdown fallback.

Fixed startup labels go directly to stderr without Qt buffering; experimental
logging stays in the driver-owned private file instead of redirecting to a separate
Moonlight log. Java and child use append writes to prevent competing offsets from
overwriting diagnostics. Socket timeout, premature exit and authentication rejection
have distinct failure stages. Native session failure remains a separate wire error.
`DELOS_IPC_TEST_INIT_DELAY_MS` (1–10000) is an explicit native fault injection after
start acknowledgement, used only by regressions; it emits a fixed test label.

Confirmed defect: real startup placed the handshake behind potentially blocking
platform initialization, while probes bypassed that work. The exact initializer
that stalled on the physical machine is not confirmed by the seven-line log.
Exit 137 after timeout/forced cleanup is not evidence of kernel OOM. Physical
streaming success remains unverified; next test must retain the private log.

## December 4 follow-up: failure supervision

Latest available private physical log (December 3, experimental-16095527689959596210.log)
confirms authenticated Desktop app 881448767 launch acceptance, first audio/video
packets, VAAPI on Wayland and native counters near 39.5 rendered FPS. At 59 seconds
it records control connection failure 4 during shutdown. There is no saved client
JSON result to distinguish remote failure from user-initiated shutdown, nor evidence
of what appeared on screen. This does not establish physical acceptance or explain
a game launched inside Desktop. The preceding five-second IPC failure is superseded
by this later log. No worker modification/rebuild is justified by that evidence.

Service supervision now stops/reaps on recorded native failure, ignores late ready
callbacks after failure or cancellation, and preserves an exit already observed
before cancellation cleanup. An intentional termination triggered by cancellation
retains CANCELLED semantics. Zero exit without required video remains NO_VIDEO.
No API signature, IPC wire, Compose or native worker change. Admission, app identity,
mutual TLS and readiness requirements remain unchanged. start() returns an admitted
handle, not proof of a successful stream; completion and its failures are authoritative.

## Invisible physical window: diagnostics (2026-12-04)

Later clarification: the initial observation was through Windows VNC then KRDP,
not at the physical panel. The subsequent
[native disconnected comparison](../../PORTING.md#unattended-native-output-comparison--2026-12-04)
keeps those remote diagnostics separate from physical-output facts and still
pending observed gameplay acceptance. KRDP is not a backend dependency. The
following dated trace records the evidence available at its original investigation.

Confirmed maintainer symptom: no streaming window appeared. Prior log nevertheless
shows SDL matching display 0 at 0,0, SHOWN event (1), renderer recreation, Intel iHD
VAAPI, EGL/GLES shader setup and native decoded/rendered rates around 39.6/39.54 FPS.
The FFmpeg hook counts successful decoded AVFrames; pacer hook counts returned
render calls. Neither proves wl_surface mapping, compositor visibility or panel
presentation. Control failure 4 is logged after stopping input/audio begins; it
cannot explain the preceding 59 seconds of invisibility. Initial shutdown trigger
is unknown without client output. Do not call it the confirmed cause.

Standalone and retained desktop launches inherit DISPLAY/WAYLAND_DISPLAY/runtime;
both isolate config/cache/data and use --delos-worker, vsync and display mode.
Qt connection-window hiding predates IPC and is shared with the protected worker;
SDL creates its own window without HIDDEN. No evidence justifies changing visibility,
forcing XWayland or altering EGL/decoder paths. Standard Moonlight Qt GUI uses saved
settings/environment and is a physical comparison baseline, not a dependency.

Java now logs whitelisted display environment presence, endpoint existence and a
hash identifying runtime/display selection before launch. Experimental native
instrumentation adds bounded SDL window-state reports and first decode/render-return
markers. This minimal worker diagnostics change is necessary because existing
telemetry lacked shown/hidden/minimized/display geometry evidence. Protected worker,
SDL/EGL behavior, media, GUI and API 2/IPC 1 wire contract remain unchanged. No
visibility fix or physical success is claimed; next test compares windowed and
fullscreen in the same physical terminal. Current tool environment is wayland-1,
DISPLAY :0 and /run/user/1000 with a matching socket; this is not historical proof.

## Session-owned process lifetime (2026-12-04)

The 91e10be4a live investigation confirmed BACKEND-R6 independently of remote
visibility. Linux `PR_SET_PDEATHSIG` follows the **thread that created the child**,
not the JVM lifetime. The cached launch executor retired that thread after 60 idle
seconds, sending SIGTERM while the backend and session were still active. SDL
handled it and returned zero, so the previous supervisor called it COMPLETED.
The creating TID disappeared at 60.40 seconds while the JVM remained alive;
a separate debugger run identified that JVM as the signal's parent identity.
[Linux parent-death semantics](https://man7.org/linux/man-pages/man2/PR_SET_PDEATHSIG.2const.html).
This supersedes the earlier unknown 59/60-second shutdown trigger; it does not
resolve the invisible-window symptom or identify a frame-pacing defect.

`WorkerProcessOwner` now creates each experimental worker on a dedicated daemon
thread and waits there until child exit/reaping. The session driver retains that
owner, process and private runtime lease until cleanup. Launch and control pool
threads may retire normally; no executor timeout is increased. Cancellation is
registered before spawning, recorded even before process publication, and applied
to a late-created child. Launch failures complete ownership exceptionally. A
thread interruption forces/reaps the child rather than abandoning it. Cleanup
joins the owner before deleting private files; unconfirmed death remains quarantined.

The native `PR_SET_PDEATHSIG(SIGTERM)` guard is unchanged, as are the private IPC
EOF/parent checks and bounded pre-SDL cancellation. JVM crash/SIGKILL kills the
owner thread and therefore the native worker. Graceful backend shutdown uses the
existing disconnect, bounded force/reap and lease cleanup. Abandoned dead leases
are still recovered conservatively on a later launch. No GUI, protected worker,
API 2 signature, Compose ownership or IPC 1 wire change is required.

An unsolicited native ENDED in a real session is now WORKER_UNEXPECTED_EXIT even
when its exit status is zero. An unannounced zero exit after video readiness is
also a failure. Explicit API disconnect keeps CANCELLED semantics and drains
native messages before reaping; explicit offline probe exits retain NO_VIDEO or
their structured fixture failure. A native window close/remote session end without
an API disconnect is unsolicited and must be inspected as a failure, not assumed
successful from exit code zero. Error/failure codes use the existing contract.

Regression coverage includes a launch pool retired after 100 ms while the compiled
worker guard remains armed, 65-second native ownership/telemetry, cancellation
before spawn and during pre-SDL connection, launch failure, unexpected worker
termination, graceful/abrupt backend termination, repeated sessions and owner/file
cleanup. Protocol probes do not fabricate streaming readiness. Actual sustained
streaming and Moonlight comparison evidence belongs in the newest PORTING entry.
