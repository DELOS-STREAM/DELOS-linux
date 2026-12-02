# DELOS API 2.0: integration specification

Working development contract, 2026-12-02; approved by the maintainer, provisional
until the original GUI developer reviews it. Implemented in
`org.delos.backend.v2` (Java 17). No Compose/Android/Kotlin model dependencies.
The current Compose application still uses API 1 and the protected worker.

## Ownership

Create one `BackendService` at application scope, with an `IpcWorkerDriver` and
injected `Credentials` resolver. `CredentialRef` resolves to an owner-private,
pinned one-host/one-app profile; it never contains key material. Discovery,
pairing, shared settings and persistence stay with their existing owners.
The backend supervises sessions; Moonlight owns decode, native window, pacing,
audio and SDL controllers. No media buffers cross the JVM.

## Implemented calls

| Java surface | Contract |
| --- | --- |
| `queryCapabilities()` | CompletionStage of supported paths/control names and unavailable reasons; current adapter reports hardware evidence UNKNOWN before a stream. No host/display parameter or hardware probe yet. |
| `start(StartRequest)` | CompletionStage of Handle; request carries operationId, HostRef(id/address/port), CredentialRef, AppRef(numeric appId/optional UUID/title), resolved Options, settingsRevision and conflictPolicy. Same ID/request returns the same handle; changed request is rejected. JVM-wide admission rejects another session or quarantined cleanup. |
| `Handle.snapshot()` / `changes(afterSequence)` | Immutable current state and bounded history with explicit resync when the cursor is too old/invalid. Snapshot retains requested/effective options, sessionId/generation, readiness, window/input facts, diagnostic reference and terminal result. |
| `Handle.watch(afterSequence, Consumer<Update>)` | Isolated asynchronous observer; close subscription on screen disposal, without stopping the session. At most eight observers, 64 retained events. Late observers can replay terminal state. |
| `Handle.latestStatistics()` | Latest sample, separate from event history. Poll at most once per second. Null means unavailable; counters are cumulative and source/clock domain are explicit. |
| `Handle.disconnect(operationId)` / `completion()` | Idempotent CompletionStage<Result>; completes after bounded stop/reap/cleanup attempts. Inspect failures: completion alone does not guarantee successful cleanup. Remote app stays running. |
| `Handle.applyControl(operationId, Control)` | CompletionStage<ControlResult>; deduplicated, bounded and capability-gated. Implemented `inputMode` GUI/GAMEPLAY; unsupported controls return UNSUPPORTED. |
| `quitRemoteApplication(HostRef, AppRef, operationId)` | Separate host operation; currently UNSUPPORTED, never silently mapped to disconnect or force launch. |
| `recoverCleanup(sessionId)` / `closeAsync()` | Explicit recovery from quarantine / application shutdown. Close is not a screen lifecycle operation. Keep the service available when recovery is required. |

Start/controls return promptly; handle exceptions asynchronously and dispatch
observer changes onto the Compose UI dispatcher. An optional coroutine facade can
adapt CompletionStage and watch; none is bundled yet. Keep the session handle in
an application-owned coordinator/ViewModel, not a composable. Terminal failures
carry stable code/stage/recoverability/details, with cleanup failures retained
alongside the primary failure. No raw native logs should be shown automatically.

## Configuration and readiness

`Options` carries dimensions, rational FPS, bitrate, codec/decoder/renderer/pacing,
fullscreen/HDR/display/scaling/VRR/colour, audio channels/route and extensions.
This adapter accepts integer FPS, H264/HEVC SDR, AUTO/SOFTWARE decode, AUTO renderer,
FRAME_PACING/VSYNC, default display/route, FIT and 2/6/8 channels. Other requests
are rejected, not silently converted. Nonempty app UUID, QUIT_AND_LAUNCH, AV1/HDR,
PyroWave/SGSR and remote runtime bitrate are unavailable. Numeric app ID is
validated against a freshly authenticated host app list. No destructive retry.

States: VALIDATING, CONNECTING, STREAMING, STOPPING, ENDED. Connection success,
first decoded frame and first upstream render-call return are separate facts;
STREAMING requires all three. A render-call return proves submission only.
Audio readiness reports Opus/SDL initialization, not audible output. Actual
renderer/decoder/hardwareDecode/window/display/focus/capture facts arrive from
the native worker; they do not certify zero-copy or physical latency.

## External window and input contract

Worker remains a separate native window; no embedded Compose surface contract.
Guide/Ctrl+Alt+F10 emits MENU_REQUESTED and transfers to GUI mode after releasing
gameplay keys/buttons/axes/capture. Observe `menuRequestSerial` as well as events
so resync cannot lose menu intent. GUI code displays/raises its own menu/window.
Request GAMEPLAY after restoring native focus; ACK requires focus/capture and may
reject when the compositor refuses it. Worker suppresses gameplay in GUI mode.
Physical Wayland/Gamescope overlay ordering and keyboard/controller navigation
still require acceptance. No automatic Wayland focus stealing is promised.

Settings remain outside the service. Resolve inheritance once per start, persist
only through the settings owner, and never replace saved intent with observed
fallback. Existing F11/settings fullscreen owner must restore its saved mode on
normal/error exit. Future Android parity uses the same neutral options/capability
boundary; host/display discovery, device routing, HDR/AV1, remote quit/bitrate,
text/keyboard and experimental extensions need future capability providers.

Build, limitations and physical checklist: [implementation](PHASE2_IMPLEMENTATION.md).
Local installation: [instructions](EXPERIMENTAL_INSTALL.md).
