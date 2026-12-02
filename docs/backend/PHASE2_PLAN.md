# Phase 2 implementation plan

Historical preparation plan, 2026-12-02. The maintainer subsequently authorized
API 2 service hardening and a separate experimental build. Current implemented
behaviour and deferred features are in [PHASE2_IMPLEMENTATION.md](PHASE2_IMPLEMENTATION.md);
[IPC_V1.md](IPC_V1.md) defines the implemented wire contract.

Original preparation scope: No changes to GUI/application sources or protected
worker. Existing API 1 remains implemented; [API 2 integration draft](COMPOSE_INTEGRATION.md)
is proposed and source-incompatible. Worker IPC 1.0 is an independent version.
This plan supersedes only the transport sketch in the original
[API 1 proposal](INTERFACE_V1.md); historical implementation claims stay unchanged.

## Scope, gates and sequence

| Step | Work | Acceptance / authorization gate |
| --- | --- | --- |
| 0 — review | Agree neutral DTOs, settings ownership, error/readiness semantics and external-window interaction with original GUI developer | Record interface agreement explicitly; do not treat this review as approval. |
| 1 — service hardening | Application-scoped admission, async handles/events, generation/operation IDs, combined errors, bounded shutdown and fail-closed supervision; retain a legacy adapter | Tests reproduce and fix R1–R5 in the [review](INTERFACE_REVIEW.md); unchanged worker remains usable and no GUI changes needed. |
| 2 — protocol fixtures | Separate IPC module, schema/golden messages, Java codec and simulated worker, socket transport and deadlines | All tests run with an offline fixture; no native worker rebuild required. Reuse pinned Gson for the JSON module and Qt QJsonDocument later; core DTOs remain dependency-free. Declare/bundle the standalone JSON dependency explicitly. |
| 3 — baseline | Run the [HD 630 procedure](HD630_BENCHMARK.md) on standard Moonlight Qt, direct protected worker and service/legacy client | Record actual devices/renderers and matched conditions; no performance claim from fixture tests. May proceed independently of interface implementation. |
| 4 — native bridge | Add opt-in IPC bootstrap/control endpoints, numeric app-ID launch, native readiness/counters and disconnect acknowledgement | Separate explicit worker rebuild approval required. Build a newly named experimental worker; never overwrite/remove the pinned worker or alter its verifier. |
| 5 — controls and UI boundary | Typed host bitrate/quit operations, input capture/menu events and optional text/keyboard controls; prototype external-window focus | Capability-gated and agreed with GUI developer; physical Wayland acceptance before claiming stream-menu parity. No automatic host quit. |
| 6 — regression/performance | Compare experimental IPC worker with protected baseline and standard Moonlight Qt; exercise errors, repeated sessions, audio and controllers | No media-path rewrite unless matched evidence justifies it. AMD/NVIDIA/Deck acceptance stays separate. No push/publication under current authorization. |

Keep native Moonlight common C, FFmpeg surface ownership, renderers/pacer, audio,
SDL/controller database, PyroWave and licensing intact. Record upstream source
pins and the small experimental patch. Do not extract Qt or replace the streaming
engine in this phase.

## Structured IPC transport

Recommended: one local AF_UNIX stream socket per launched worker. The service
creates a short socket path under an owner-verified XDG_RUNTIME_DIR with a fresh
0700 subdirectory and socket mode 0600, then starts the child. If the runtime root
is absent, use a freshly created private short directory with verified ownership
and permissions. Never use a predictable shared socket name or TCP listener.
Avoid Linux abstract sockets because filesystem permissions do not protect them.

Stock [Java 17 ProcessBuilder](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/ProcessBuilder.html)
provides stdin/stdout/stderr redirection, not the original proposal's arbitrary
extra descriptor-passing API. Use stdin for a one-shot bounded bootstrap containing
a fresh 256-bit token, session generation and socket path; close stdin afterwards.
The path may appear in non-secret arguments, but tokens/credentials must not.
Keep stdout/stderr as separate or merged private diagnostics, outside IPC framing.
This avoids Qt/FFmpeg diagnostic output corrupting JSON and needs no custom JNI
launcher or per-frame bridge.

Authenticate both peers using current-user peer credentials plus the per-launch
token; reject unexpected peers, extra connections and stale generations. Java 17
supports Unix-domain SocketChannel and
[SO_PEERCRED in jdk.net](https://docs.oracle.com/en/java/javase/17/docs/api/jdk.net/jdk/net/ExtendedSocketOptions.html).
Packaging must verify/include that module; if peer-credential checks are unavailable,
report IPC unavailable and use the explicitly selected protected legacy adapter.
Do not silently weaken authentication or silently relaunch after an ambiguous start.
Native Qt can use QLocalSocket with Linux peer checks on its socket descriptor.

Credentials remain in the existing, service-owned private session profile with
pinned trust. The bootstrap does not contain key material; IPC carries only a
session-scoped credential reference. The child must not accept arbitrary profile
paths from unauthenticated peers. A later secret-transfer improvement can be
versioned separately. Check permissions before writing any secret; clean all
pre-launch failures, crashes and abandoned session directories under an owner-safe
orphan policy. Never delete a live session's files during orphan cleanup.

```mermaid
sequenceDiagram
    participant G as GUI ViewModel
    participant S as Backend service
    participant W as Native worker
    G->>S: start(operationId, appId, resolved options)
    S-->>G: accepted(sessionId, generation)
    S->>W: private stdin bootstrap + profile context
    W->>S: authenticated hello on private socket
    S->>W: start(appId, requested configuration)
    W-->>S: connection and first-submission facts
    S-->>G: snapshot(streaming, effective configuration)
    G->>S: disconnect(operationId)
    S->>W: disconnect
    W-->>S: input released, session stopped
    S->>S: reap child and clean private resources
    S-->>G: ended + completed operation
```

## Framing, messages and bounded work

Use UTF-8 newline-delimited JSON. Limit each record to 65,536 bytes including the
newline; reject malformed UTF-8, trailing JSON, duplicate object keys, depth above
16, non-finite numbers, invalid IDs/ranges and unknown mandatory values. Enforce
byte/depth budgets before constructing unbounded objects. There are at most 32
pending requests and one native session per service. These initial limits are
review proposals, not measured performance guarantees.

Envelopes: `major`, `minor`, `type`, `requestId` for requests/results, `sessionId`,
`generation`, `payload`; events also have `sequence`, `clockDomain` and `monotonicNs`.
Encode 64-bit counters/times as decimal strings. Event times are session-relative
in a declared worker clock domain; Java receive times use a different domain.
Do not subtract Java nanoTime from worker/host timestamps without a calibrated
mapping. Stage durations are computed where both timestamps share one clock.

| Message family | Semantics |
| --- | --- |
| hello / hello.result | Token-authenticated bootstrap, supported major/minor, negotiated features/limits, worker build identity and source provenance. Unsupported major refuses startup. |
| capabilities / capabilities.result | Actual decoder/codec/profile/depth/device/renderer combinations and evidence, display/audio/input descriptors; host features remain a separate service result. |
| start / start.result | Numeric app identity and validated requested options. Accepted means admitted, not ready. Native connection/first decode/first submission arrive as ordered state facts; failures carry stage and redacted code. |
| snapshot / state | Generation-scoped authoritative state plus requested/effective values and reasons. Terminal snapshot retained by service after child exits. |
| statistics | At most 1 Hz, latest-only sample with window, availability/source/units, frame drops/queue depth, stage durations, audio underruns and negotiated encryption status where available. |
| setControl / setControl.result | Typed input/display/audio controls with actual applied values or unsupported/rejected/restartRequired. Host bitrate is an injected pinned-HTTPS operation, not a fictitious native capability. |
| menuRequested / inputMode / inputMode.result | Native hotkey requests GUI action; native releases all pressed controls before acknowledging ownership transfer. Focus and capture restoration are explicit. |
| disconnect / disconnect.result | Idempotent stop; release gameplay input and native session. Service acknowledges completion to GUI only after child reaping and its own cleanup. |
| ping / pong | Transport liveness; never readiness or gameplay performance. |

One result per admitted operation. Deduplicate operation IDs within a generation
and retain a bounded recent-results cache; reuse with a different payload is
INVALID_REQUEST. A lost acknowledgement of a destructive host operation is
UNKNOWN_OUTCOME: refresh host state, never automatically repeat quit. Verify the
expected active app immediately before termination; a host lacking atomic
conditional quit still has a residual race which must be reported.

Use a separate control reader/writer and supervisor; never parse JSON, wait for a
socket, flush logs or dispatch GUI callbacks from native receive/decode/present
threads. Native callbacks update small bounded counters/flags. Writer coalesces
telemetry, reserves capacity for results/state/stop, and treats sustained queue
exhaustion as a transport failure. GUI subscribers receive snapshots plus explicit
sequence-gap/resync indication, not an ever-growing telemetry event list. Native
streaming must not wait for a slow GUI or logger.

Proposed deadlines: bootstrap/hello 5 s, start 30 s, graceful stop 2 s, forced reap
2 s. They must be configurable within service policy and verified against real
startup times. Separate stalled connection from liveness; suspend/resume invalidates
stale timing epochs and must have a declared reconnect policy. After an unconfirmed
reap, quarantine the service's admission slot and report cleanup failure. Preserve
primary and cleanup failures. Hard parent death must yield socket EOF and worker
stop; test watchdog/exit behaviour explicitly instead of assuming daemon threads
or process groups provide it.

## Tests before enabling a native bridge

- R2 regression for unexpected failures in launch/wait/close; no false successful
  terminal result. Lifecycle once-only, cancelled late launch, blocked launch,
  hung child, cleanup failure, repeat cancellation and application shutdown.
- Two simultaneous starts, late old-generation events, recomposition/collector
  cancellation, late subscription, slow readers, sequence gaps and terminal replay.
- UTF-8/framing fragmentation/coalescing, 64 KiB boundary, deep/duplicate JSON,
  version mismatch, unknown commands/values, missing/null capabilities, counters
  above 2^53 and independent clock domains.
- Authentication failure, wrong UID/token, extra peer, stale socket, parent/child
  EOF, startup timeout, stderr flood, full control queue, no leaked private files.
- Fresh authenticated app-ID validation, duplicate titles, remote-state change,
  host-control unsupported/clamping/failure and ambiguous destructive-operation
  outcomes. No implicit global/profile persistence.
- Approved native tests: numeric app-ID wire assertion, effective decode/renderer,
  readiness timeout, native control acknowledgement, menu/capture release,
  normal/error return in both saved window modes, audio/controller reconnect.
- Baseline/experimental hashes and a real matched performance comparison. Preserve
  rollback and corresponding source/licences; do not count headless fixtures as
  hardware acceptance.
