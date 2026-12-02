# Backend API 1 and proposed worker IPC 1.0

Status: proposed, pending maintainer and original GUI developer agreement.
Java implementation: `org.delos.backend.Backend` in `linux-backend/src/main/java`.
This document distinguishes implemented local calls from proposed worker messages.

The Phase 1 API and code remain unchanged. [Review findings](INTERFACE_REVIEW.md)
identify blockers to freezing it. [Proposed API 2.0](COMPOSE_INTEGRATION.md) and
the [Phase 2 IPC plan](PHASE2_PLAN.md) supersede the design-only transport sketch
below; neither is implemented or approved.

## Implemented local API

| Area | Contract |
| --- | --- |
| Configuration | Width/height, FPS, bitrate in kbps, codec H264/HEVC, software decoding request, fullscreen intent, pacing and 2/6/8 audio channels. Immutable snapshot. |
| Host/application | Host and port, positive application ID and title, API major=1. App ID is authority; legacy title lookup is checked against a fresh authenticated list in the desktop adapter. |
| Credentials | Kept in adapter-owned identity storage or explicitly supplied private profile; never in DTO events or command-line secrets. |
| Capabilities | Immutable codecs, verified hardware APIs, readiness/statistics booleans, live control names and remote-quit support. Empty hardware list means unknown/unverified, not absence of acceleration. |
| Lifecycle | VALIDATING, CONNECTING, optional STREAMING, STOPPING, ENDED. Session-local strictly increasing sequence and monotonic nanoseconds. `events()` returns a snapshot; consumers may poll. |
| Readiness | CONNECTING means process created. STREAMING is reserved for future confirmed stream readiness; neither legacy adapter emits it. |
| Result | Cancellation flag and optional structured Error(code, stage, message). Completion follows cleanup. One terminal event per admitted session. |
| Statistics | Nullable decoded/presented/dropped counters and decode/presentation/audio milliseconds. Schema exists; legacy adapter supplies no samples. Null never means zero. |
| Disconnect | Session.close() requests cancellation without remote application termination. Await completion before transferring ownership or destroying the adapter. Repeated close is safe. |
| Remote quit | `quitRemoteApp(request)` separate from disconnect, gated by capability; initial adapters reject it. Existing desktop launch-switch policy remains in the Linux coordinator and preserves explicit existing-game action. |
| Live control | `liveControl(name,value)` returns UNSUPPORTED for the pinned worker; it never claims a change was applied. |

Errors: UNSUPPORTED, INVALID_REQUEST, BUSY, START_FAILED, WORKER_FAILED,
CLEANUP_FAILED. Current constructor/admission failures are synchronous Java
IllegalArgumentException (invalid request/version), IllegalStateException
(busy/closed), UnsupportedOperationException (codec/remote quit). Session execution
failures use the structured Error record. Boundary clients should map admission
exceptions to the corresponding wire error. Driver-specific startup exceptions
are available to trusted in-process callers through awaitStarted()/startFailure()
so the desktop preserves its typed host-conflict flow; do not serialize their
messages. Worker failure text is replaced by a generic message, with details only
in private diagnostics. A cleanup error takes precedence over an earlier failure.

The legacy worker's title lookup leaves a host-change race after preflight. Reject
duplicate titles and stale IDs now; resolve by numeric ID inside an approved future
worker patch. No claim of ID-based native launch is made in this phase.

## Proposed IPC 1.0 — design only

The unchanged worker does not implement this protocol. Do not send these messages
to it or infer feature support from the local API version. Phase 1 uses legacy
arguments/configuration and a bounded private log-tail compatibility adapter.

Use inherited anonymous bidirectional pipes, with a dedicated control descriptor;
stdout/stderr remain diagnostic streams. A future Unix socket must be owner-private
and authenticate peer UID. UTF-8 newline-delimited JSON, maximum 64 KiB per record,
maximum 32 outstanding requests; overflow or malformed input closes the channel
with a protocol error and deterministic cleanup. No video, audio or raw key
material on this channel. Use an inherited private descriptor for identity transfer.

Every envelope has `major`, `minor`, `type`, `requestId` for requests/responses,
`sessionId` for session traffic and `payload`. Events add `sequence` and
`monotonicNs` (encoded as decimal strings to avoid JSON number precision loss).
Unknown major is fatal. Minor additions are optional fields; unknown optional
fields are ignored, unknown command types receive UNSUPPORTED. No command is
acknowledged as applied until the native consumer confirms it.

```json
{"major":1,"minor":0,"type":"hello","requestId":"r1","payload":{"client":"delos","supportedMajor":[1]}}
```

| Message | Required response/meaning |
| --- | --- |
| hello | negotiated version, worker build ID/hash, capabilities and limits |
| capabilities | Per codec/profile/bit-depth/resolution, candidate/initialized/verified decoder and renderer state, GPU identity and rejection reasons; display modes, audio/input support |
| start | App ID, host reference, immutable configuration, private identity descriptor reference; accepted or structured failure |
| state | Validating/connecting/streaming/stopping/ended; STREAMING requires native connection success and first successful video presentation submission, with explicit audio/input status. This is not proof of physical panel presentation. |
| statistics | At most 1 Hz: window and sample timestamps; receive/decode/presentation/drop counters, queue depths, stage timing, audio underruns. Each metric declares source and unavailable/null state. |
| disconnect | Stop stream, release input and resources; leave host app running; acknowledge after cleanup |
| quitRemoteApp | Explicit app ID and expected active app identity; refuse mismatch; host-confirmed result |
| setControl | Named control/value; applied value or unsupported/rejected result; no silent clamping |
| error | Code, stage, retriable boolean and redacted message; request/session identity preserved |
| ping/pong | Liveness only; never stream readiness |

Proposed failure behaviour: 5 s hello timeout; separately bounded connection/start
request (initial proposal 30 s); disconnect graceful deadline 2 s followed by
forced process termination. EOF/parent death cancels the session and cleans private
identity data. Terminal event emitted once. Reader must keep draining diagnostics
without blocking media threads. Backpressure coalesces statistics; lifecycle and
terminal messages must not be silently dropped. Limits/timeouts need agreement
before worker implementation.

API minor additions preserve existing field meanings; incompatible state or
command semantics require a new major. Driver capabilities and protocol version
are independently negotiated.
