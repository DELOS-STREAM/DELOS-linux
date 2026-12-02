# Experimental worker IPC 1.0

Implemented in `Wire`, `IpcWorkerDriver` and native `delosipc.cpp`. Independent of
Java API major 2; no media bytes cross this protocol. This provisional transport
is private to one service/worker pair, not a public network endpoint.

## Transport and authentication

Service creates a short owner-private runtime directory (0700), AF_UNIX stream
socket (0600), private profile copy and lease. Child receives one JSON bootstrap
line on stdin: `socket`, 256-bit random `token`, `sessionId`, decimal-string
`generation`. Token is absent from argv/logging; stdin closes after bootstrap.
Both peers validate same-UID credentials; worker hello echoes token. Parent-death
signal and expected parent PID check protect against orphaning. No reconnect or
session adoption. Unexpected EOF/identity/framing failure stops the worker.

UTF-8 JSON object per LF, at most 65,536 bytes including LF, depth at most 16,
duplicate keys/invalid UTF-8 rejected. Major must equal 1; minor currently 0.
Unknown mandatory worker message is fatal; unsupported command gets UNSUPPORTED.
Minor negotiation/extensions are not yet implemented; use exact 1.0 peers.

Every post-bootstrap frame has numeric `major`, `minor`, string `type`,
`sessionId`, decimal-string `generation`, object `payload`. Commands additionally
have string `requestId`; responses echo it. Worker frames additionally carry
strictly increasing decimal-string `sequence`, decimal-string `monotonicNs`,
`clockDomain: "worker-session"`. Integers that can exceed JSON exact numeric range
are strings. Sequence/timestamps are worker-local, not cross-process wall clocks.

```json
{"major":1,"minor":0,"type":"start","requestId":"op-1","sessionId":"s-1","generation":"1","payload":{"appId":42,"uuid":"","startupOptions":{}}}
```

startupOptions is an audit copy; proven upstream CLI applies startup options.
Numeric appId is separately applied by native code and resolved from a fresh
pinned authenticated host app list. No cached-title or destructive-quit fallback.

## Messages and outcomes

| Direction/type | Payload / semantics |
| --- | --- |
| worker hello | token and capabilities; authentication only, not readiness |
| service start | positive integer appId, uuid (empty in current adapter), startupOptions; once only; APPLIED admits startup, not streaming |
| service capabilities / ping / hello.result | APPLIED plus capability payload / empty / capabilities |
| service disconnect | ACCEPTED means queued stop; completion still requires process exit/reap/cleanup |
| service inputMode | mode GUI/GAMEPLAY; APPLIED only after SDL ownership transition, NOT_READY without active stream, focus/capture failure rejected |
| worker result | requestId and payload.status: APPLIED/ACCEPTED/UNSUPPORTED/INVALID_REQUEST/BUSY/NOT_READY or failure; optional applied/requested/reason fields |
| worker state | STREAMING with connectionReady/firstDecodedFrame/firstPresentationSubmission/presentationEvidence, or ENDED; end is drained before Java terminal result |
| worker statistics | at most 1 Hz; cumulative decodedFrames/submittedFrames/renderCallUs, null droppedFrames/audioLatencyMs/gpuMs; negotiated video/audio fields, decoder/renderer/hardwareDecode, windowId/displayBackend/focus/capture/inputMode |
| worker menuRequested | GUI input transfer/menu intent; Java increments menuRequestSerial for snapshot recovery |
| worker error | code/stage and optional bounded details, including expected/current app IDs for HOST_CONFLICT |

`probeExit` and `probeFailure` exist only in explicit offline probe mode. They
must not be advertised or accepted by an ordinary stream. Probe counters/readiness
are never physical streaming evidence.

## Budgets and failure handling

Java startup accept/hello deadlines are five seconds each, control response 1.5 s;
service start deadline 30 s, stop/reap/cleanup defaults two seconds each. Native
socket writes time out after one second, bounded commands/pending 32, recent
request cache 64. Identical request retry replays the result; conflicting ID is
INVALID_REQUEST. No automatic destructive retry or infinite retry on IPC loss.
Native stats writes run on the IPC thread; media hooks only update counters or
small metadata, never wait for socket writes. Java selectors wait for traffic.

Cleanup failures retain primary errors and quarantine admission until confirmed
recovery. Private diagnostics can contain host data; share only after review.
STREAMING is render-call submission evidence, not proof of panel presentation;
audioReady is initialization only. GPU/panel timing and zero-copy are unmeasured.
