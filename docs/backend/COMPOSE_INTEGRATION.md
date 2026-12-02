# DELOS Linux backend: integration contract for the GUI developer

Review draft, 2026-12-02. This is a proposed API 2.0 contract, not an implemented
API or an agreed interface. Phase 1 API 1 stays unchanged; the new source-incompatible
DTOs require a separate major. Native worker IPC is versioned independently as 1.0.
No separate specification of the new GUI was available; please review this boundary
against the planned GUI before implementation.

## Who owns what

| Owner | Responsibility |
| --- | --- |
| Compose GUI / ViewModel | Screens, animations, artwork, menus, displayed errors, focus and subscription lifetime |
| Shared settings repository | Profile/host/app inheritance, saved fullscreen intent, per-codec history, launch snapshot and the original live-menu persistence rules |
| Backend service, one per app | Admission, host validation, app identity, operation ordering, session state, worker supervision, cancellation and cleanup |
| Native worker | Decode, native surfaces/window, presentation/pacing, audio and gameplay SDL input; no media buffers cross into Compose |

Reuse existing pairing, pinned TLS, discovery and settings logic through injected
services. The backend public API uses neutral identifiers, not Compose or desktop
model classes. PyroWave/SGSR remain optional, isolated extensions.

## Proposed surface

| Call or model | Required behaviour |
| --- | --- |
| `queryCapabilities(HostRef?, DisplayRef?)` | Async result: codec/device/renderer combinations, host features and control descriptors; distinguish unknown, advertised, initialized and session-confirmed evidence. |
| `start(StartRequest)` | Async admission result: handle or typed conflict/error. Request has clientOperationId, HostRef, CredentialRef, AppRef(appId, optional UUID, title), resolved options, settings revision and conflict policy ASK/RESUME_SELECTED/QUIT_AND_LAUNCH. |
| `SessionHandle.snapshot()` | Immutable latest state with sessionId, generation, sequence, app identity, requested/effective config, window/input state, diagnostic reference and terminal result if ended. |
| `SessionHandle.watch(afterSequence)` | Async lifecycle observation. Subscribe before/at admission; late collectors get snapshot plus a detectable gap/resync. Terminal result is retained until release. Observation cancellation does not stop streaming. |
| `disconnect(sessionId, operationId)` | Idempotent async stop; leave remote app running. Complete only after input release, child reaping and private-resource cleanup. |
| `quitRemoteApplication(hostRef, expectedAppRef, operationId)` | Separate, explicitly requested host operation; verify expected current app immediately before quit and return host-confirmed result. A host without atomic conditional quit retains a documented race. |
| `applyControl(sessionId, operationId, typedControl)` | Capability-gated result: requested and applied value, success/rejected/unsupported/restartRequired and reason. No silent fallback or persistence. |
| `closeAsync()` | Explicit application shutdown with bounded cancellation and terminal cleanup results. Never call it from recomposition or a disposable screen effect. |

Calls must return promptly and never block the UI thread. Java CompletionStage and
listener/snapshot interfaces are sufficient; provide an optional Kotlin coroutine
facade, with StateFlow for latest state and recoverable lifecycle/operation results.
No Compose dependency in the service or client. Session generation guards stop old
callbacks/controls affecting a new stream. Start retries are deduplicated by
operation ID; destructive retries are never automatic.

## Configuration and events

Options cover resolution, rational FPS, bitrate kbps, codec policy, decoder/device
policy, renderer policy, pacing mode, display/scale/VRR/HDR/colour request, audio
layout/route, controller/input policy and validated optional extensions. The
backend validates negotiated combinations and returns unsupported reasons.
Capabilities gate all new controls; the unchanged legacy worker must stay usable.
Unknown capability means unverified, not disabled hardware acceleration.

States: validating, connecting, streaming, stopping, ended. Connection-ready,
first-decoded-frame and first-presentation-submission are separate facts. Streaming
requires connection success and a first presentation submission; audio/input
readiness is reported independently. Submission never proves panel presentation.
The legacy adapter reports connecting and readiness=unknown until exit.

Errors have stable code/stage, operation/session identity, recoverability, redacted
message and separate cleanup errors. Keep full trusted exceptions/private logs
inside adapters. Host conflict contains expected/current app IDs for GUI prompts.
Telemetry is a separate latest sample at most 1 Hz, with availability, units,
window and clock-domain/source; no per-frame events or invented zero values.

## GUI integration rules and review gates

Create/obtain the service at application scope. Resolve a launch snapshot, start
once, keep the handle in the ViewModel and render its snapshot. Persist only
through the settings repository. Runtime bitrate stays session-only; menu
upscaler/gyro requested values follow existing per-app rules. Effective fallback
does not rewrite intent. F11/settings share one saved fullscreen owner; restore
its mode after normal/error termination, not from observed compositor state.

Agree how a Compose menu/keyboard gains focus over the separate SDL window on
Wayland/Gamescope. Worker emits menuRequested; it releases gameplay inputs before
acknowledging capture transfer. Resuming requires native focus/capture confirmation.
Do not promise an embedded video surface or send video through the JVM to solve it.

Before integration: approve models/error semantics, settings ownership and
menu/window behaviour. Before native IPC: separately authorize a worker rebuild.
Details and unresolved findings: [review](INTERFACE_REVIEW.md) and
[implementation plan](PHASE2_PLAN.md). No GUI changes, worker rebuild or publication
are part of this proposal.
