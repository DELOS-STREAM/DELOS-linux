# Backend integration status and interface review

## Source delivery for Michal — 2026-12-04

The latest instruction authorizes our original backend history on `lee/backend-fixes`;
Michal will integrate it himself. Start with [source handoff](SOURCE_HANDOFF.md) for
current scope, regression results, audit and limits. The dated checkpoint status
below predates this source-branch delivery; it does not authorize binary releases.

## Status for Michal — 2026-12-04

**Stable experimental checkpoint for integration review; physical production
acceptance is pending.** Local annotated tag
`backend-experimental-checkpoint-20261204` points to `62ad1f749`; immutable
implementation/package source is `39ade46eb`. Portable, Arch and matching backend/
worker sources remain checksum-verified. Exact assets and rollback identity:
[checkpoint manifest](CHECKPOINT_2026-12-04.json). No push, publication or install.

**Boundary ready for review:** Java 17 API 2 / IPC 1 is application-owned and
independent of Compose. It owns admission, typed lifecycle/failures, cancellation,
process ownership/reaping, bounded observations, latest-only telemetry and native
input-mode acknowledgements. Decoder, renderer/pacing, audio and SDL input/window
stay native; frames/PCM/controller samples do not pass through the JVM. The
60-second parent-thread-retirement defect is fixed with deterministic process
ownership while retaining orphan protection. Unsolicited worker end cannot report
COMPLETED merely because its exit code is zero.

**GUI integration:** current GUI remains on API 1/protected worker. Michal's review
of the [API 2 contract](COMPOSE_INTEGRATION.md) remains required before wiring it.
Keep the service at application scope, consume snapshots/events asynchronously on
the UI dispatcher, inspect completion failures and preserve the external settings/
fullscreen owner. Native video remains a separate window; embedding/overlay ordering
is not promised. Menu/input resume requires real focus/capture acknowledgement.
No GUI changes or architectural changes were made for this validation preparation.

**Evidence:** checkpoint regressions passed 99 backend/tool/native checks and 173
desktop tests, plus extracted-package/source/launcher verification. Native HD 630 /
awake fullscreen DP-1, with KRDP client and capture absent, streamed >5min per client:
DELOS 21.85 incoming/decoded and 21.81 rendered FPS; Moonlight 21.66 at all stages.
Source delivery was only ~22 FPS, so this does not establish 1080p60 gameplay.
[Measured native results and limits](../../PORTING.md#unattended-native-output-comparison--2026-12-04).
KRDP is administration only, not a dependency or optimization target.

**Next validation:** deterministic 1080p60 moving clip verified as 3,600 distinct
decoded frames; real Windows fullscreen playback and reference 60-FPS delivery must
be established before long comparisons. Planned native comparison: identical H264 /
20 Mbps / stereo / hardware decode / fullscreen / VSync/frame pacing, no RDP capture,
120s settling + 600s observation per client. Record native FPS/pacing counters,
CPU/RSS/DRM engine utilization and termination/cleanup. Per-frame client timing
percentiles remain unavailable, not inferred from 1Hz averages.
[Moving-source procedure](MOVING_60FPS_VALIDATION.md).

**Remaining physical acceptance:** moving 60-FPS source and sustained gameplay;
actual visible video/corruption/stutter; audio route/sync; Xbox input/rumble/hotplug;
Guide/menu/capture and focus; normal/error fullscreen return, fresh-launch preference
restoration and repeated sessions; TV/Deck/other GPU/compositor matrices. Native
mapping/counters do not replace a physical observer. HDR/AV1/live host bitrate/quit,
text injection and PyroWave/SGSR extensions are not advertised by this adapter.

Prepared for Michal; not sent. The historical API 1 review below explains the
motivation; current API 2 implementation/contract supersedes its implementation status.

## Historical Phase 1 review — 2026-12-02

Reviewed 2026-12-02 against implementation `d1802cfce` and documentation
`b910ba25b`. No application, GUI or worker source changes in this review.

Conclusion: retain the native worker and Java control-plane boundary. API 1 is a
useful prototype, but is not ready to freeze as the new Compose GUI's contract.
The original developer's separate GUI design has not been supplied or approved;
compatibility here means the original Android contracts and the stated intent to
integrate an independent Compose GUI. Developer sign-off remains required.

## Findings, ordered by implementation priority

Source owners: [service](../../linux-backend/src/main/java/org/delos/backend/Backend.java),
[Linux coordinator](../../linux-desktop/src/main/kotlin/com/limelight/desktop/streaming/WorkerBackendCoordinator.kt),
[legacy standalone driver](../../linux-backend/src/main/java/org/delos/backend/LegacyWorkerDriver.java),
[desktop worker adapter](../../linux-desktop/src/main/kotlin/com/limelight/desktop/streaming/MoonlightQtWorker.kt),
[benchmark runner](../../linux-backend/tools/benchmark.py).

| ID / priority | Finding and consequence | Phase 2 response |
| --- | --- | --- |
| R1 / high | Coordinator.start creates a new Backend per call. Its launch ignores the neutral Request in favour of captured desktop types. Global session admission depends on Main.kt guards; the replacement GUI could start competing workers. | One application-scoped service with neutral HostRef/AppRef/CredentialRef, shared admission and injected host services. Keep Compose entirely outside the service. |
| R2 / high | Session.execute catches Exception, but a driver LinkageError escapes while finally can complete Result(false, null). A temporary offline probe reproduced an uncaught LinkageError and an apparent successful terminal result. | Ensure an unexpected driver failure cannot emit success; complete futures exceptionally or produce INTERNAL failure while preserving/rethrowing fatal JVM failures appropriately. Test launch, wait and cleanup separately. |
| R3 / high | Cancellation is a thread interrupt plus driver cooperation. Launch, await and cleanup have no service deadline. After cleanup failure the service releases its active slot even if a worker might still be alive. EOF/parent death is not handled by the unchanged worker as a structured contract. | Bounded cancellation, verified process reaping, quarantine admission if death is unconfirmed, combined primary/cleanup errors and explicit process-supervisor policy. |
| R4 / high | Application ID is checked in desktop preflight, then the worker resolves the title again. Standalone cached-profile checks are weaker and do not revalidate the live app list. | Numeric-ID native launch only after approval to patch/rebuild; until then retain exact fresh-ID and unique-title checks and report the residual race. Never silently choose a duplicate title. |
| R5 / high | No session/operation/generation identity in events; blocking awaits, snapshot polling and mixed typed exceptions cannot provide a stable GUI event model. Statistics is only an unused record. | Replayable state snapshot plus asynchronous operation results; explicit IDs/generations, typed conflicts/errors, independent coalesced telemetry and a Compose ViewModel adapter owned by the GUI developer. |
| R6 / high | Proposed extra inherited control/credential descriptors have no implementation through the current Java ProcessBuilder launcher. stdout/stderr are already merged into a private log. | Use a private Unix-domain control socket with a stdin bootstrap and independent diagnostic output; see the superseding IPC plan. |
| R7 / medium | Codec/hardware name sets cannot express codec/profile/bit-depth/renderer/device combinations, software fallback, HDR or unknown probes. Boolean softwareDecode/pacing and integer FPS cannot express Android options or fractional rates. | Versioned typed capabilities with evidence levels, rational rates, decode/presentation policy and requested/effective configuration with reasons. |
| R8 / medium | Live controls are untyped Object values; remote quit is rejected by current adapters. Host-dependent bitrate control, menu capture, text input and actual applied values are absent. | Typed capability-gated commands, explicit disconnect vs host quit, host controls separated from worker commands, and a settings ownership contract. |
| R9 / medium | Compose stream-menu/keyboard presentation over a separately owned fullscreen SDL window is unresolved on Wayland/Gamescope. No event transfers input ownership. | Agree external-window integration and prototype capture/release/focus acknowledgement before promising overlay parity. No per-frame video handoff to Compose. |
| R10 / medium | Identity is copied into temporary profiles; desktop chmod failures are swallowed and pre-launch setup failures can leave a profile behind. Logs have no bounded retention policy. Standalone profile parsing is not a general QSettings parser. | Fail closed on unsafe permissions, scope all setup under cleanup ownership, add orphan cleanup and retention limits. Keep the standalone profile client a controlled baseline exerciser. |
| R11 / measurement | Runner CPU/wall time includes startup/warm-up; GPU/presentation/RSS are absent. Executable/artifact hashes are taken after a run. Conditions are declarations, not proof of actual negotiated decode/render configuration. | Pin and verify artifacts before/after runs, independently record actual configuration and a measured interval, separate worker/supervisor resource cost. Preserve missing metrics as unavailable. |

R2 is a reproduced defect in the local Phase 1 branch; the other findings are
source-based architectural risks or missing contracts, not claims of observed
hardware failure. The protected streaming baseline is not implicated by the
Java driver fixture. No fix was applied during this review.

## Compose compatibility and ownership

Expose a Java 17 asynchronous core and a small optional Kotlin facade. The GUI's
ViewModel owns observation and screen state, not the worker lifetime. Recomposition,
collector cancellation, navigation and a dialog closing must not disconnect the
session. Explicit disconnect, application shutdown or service policy does.
StateFlow may represent the latest immutable snapshot; lifecycle history and
operation results must remain recoverable even when a collector is slow or absent.
Do not force Flow, Compose, AWT, a settings catalog or desktop discovery classes
into the core API. The host/pairing/settings services remain reusable, separately
owned dependencies, not rewritten protocol implementations.

The service enforces admission; the settings repository resolves a per-app launch
snapshot; the worker negotiates media; the GUI renders requested/effective state.
One saved fullscreen owner remains authoritative. Window observations are transient.

## Android feature parity coverage

Sources: [settings](../SETTINGS.md), [per-app inheritance and menu persistence](../PER_APP_SETTINGS.md),
[stream quality and host bitrate](../STREAM_QUALITY.md),
[stream menu](../gui/STREAM_MENU.md), [keyboard/input](../gui/CONTROLS_AND_TEXT.md).
These are extension requirements, not a claim the Linux worker implements them.

| Android behaviour | Contract required | Linux status / implementation rule |
| --- | --- | --- |
| Profiles, per-PC/app overrides, per-codec bitrate slots | Stable profile/host/app IDs, settings revision and immutable resolved launch options; separately typed live override intent | Preserve inheritance outside worker; never send private codec history as effective settings or write global preferences during launch. |
| Automatic/H264/HEVC/AV1, HDR, colour range/chroma | Negotiated codec/profile/depth/chroma/colour/HDR and explicit fallback policy | Legacy adapter offers only H264/HEVC SDR. AV1/HDR need verified capabilities and approved worker changes, not enum-only exposure. |
| Pacing modes, async decode, VRR and display/scaling | Requested mode IDs plus actual supported modes, rational refresh, display selection and unsupported reason | Retain upstream Linux pacing initially. Android Choreographer/MediaCodec/Surface semantics are not portable implementations. |
| Runtime bitrate and link guidance | Host control capability, requested/applied kbps, serialized cancellable operations, recommendation source/age | Host pinned HTTPS control is independent of worker IPC; unsupported Sunshine/Vibepollo combinations stay explicit. Bitrate is session-only. |
| Stream menus, virtual/full keyboard, mouse/touch | Menu-request event, input capture mode, release-all, bounded text/key commands and focus acknowledgement | Physical gameplay input stays in native SDL/common-C. Resolve external-window overlay behaviour before enabling controls. |
| Controller mappings, rumble, gyro/motion and smoothing | Per-device capabilities/IDs, host feature support, capture ownership and effective feedback/sensor policy | Preserve native controller implementation. Android phone sensors/USB/haptics require platform-specific capability mapping. |
| Audio channels/output/host playback | Requested/effective layout, output-device identity and fallback, mute/volume and routing capabilities | Retain upstream audio. Separate interface sounds from stream audio and never infer route success from channel count alone. |
| Statistics, encryption, diagnostics | Availability/source/window for metrics; channel-specific negotiated encryption and redacted diagnostic reference | Missing telemetry remains null/unsupported; never imply all video/audio encrypted or a swap equals a physical presentation. |
| PyroWave, SGSR/sharpen/supersampling | Namespaced optional extensions, applied mode, fallback/overload reason and GPU budget | Disabled in conventional adapter. Preserve implementations and licences; separate capability/acceptance gates. |
| Covers, fonts, glass, animations, discovery screens | No streaming/media ownership requirement | GUI responsibility; no backend redesign. Discovery/pairing services may be reused without exposing GUI models. |

Preserve the original persistence distinction: runtime bitrate does not save a
profile; menu upscaler/gyro intent can save per-app requested values using existing
rules. Automatic renderer fallback must not rewrite saved preferences. Backend
reports applied state independently; the settings owner decides persistence.

## Performance constraints to preserve

No frame/PCM buffers or continuous controller samples in IPC/JVM. Native media
callbacks publish bounded counters/flags without waiting for JSON, file I/O or GUI
consumers. No per-frame callback invocation into Compose. Event growth/poll-copying
is currently tiny because only lifecycle events exist; appending 1 Hz telemetry
forever would make ArrayList snapshots unbounded. Replace that model before adding
statistics. Do not put probing, logging or settings writes on the receive/render
thread. Measure startup separately from sustained CPU/GPU work. Continue using
upstream surface lifetime, decoder, pacing, audio and controller implementations.

Review output for the developer: [integration contract](COMPOSE_INTEGRATION.md).
Implementation sequence and acceptance: [Phase 2 plan](PHASE2_PLAN.md).
