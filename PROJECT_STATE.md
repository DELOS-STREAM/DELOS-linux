# Current Linux project state

## 2026-12-11 — physical performance blocker takes priority

Preview 35 launches, connects, plays 1080p and accepts Xbox Elite Series 2 input
according to the maintainer, but its large reported HEVC discrepancy against
Moonlight blocks 1.7.0 acceptance. Recovery is **No deliberate change / unsure**.
The monitor does not support physical HDR testing. Current evidence, telemetry
defects, GPU-slot pressure reproduction and remaining checks belong in
[performance audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md).

Diagnostic fixes and local Preview 38 full regression passed: 662 passed, one
HDR-window skip, zero failures/errors. Required-GPU HEVC: 240/240 GPU deliveries
and draws. Preserve Preview 34/35 and retain thresholds. Matched live and overlay-on/off reproduction is
for later; no agent live stream has been started. Publication needs approval.
The Preview 35 preparation summary below is historical development evidence.

2026-12-11: local Preview 35 is built and validated on `bugfix/10-settings-parity`,
continuing the verified Preview 34 baseline. Current changes, package names,
checks, limits and next action: [HANDOVER.md](HANDOVER.md). Dated evidence:
[PORTING.md](PORTING.md). No push, merge, tag, installation or publication.
Preview 34 and Preview 33 rollback packages retain verified sidecars; the
original linux-native dirty worktree is preserved.

Android app/ and shell-desktop/ are synchronized from fe59c4a18. PC total latency
uses correlated frame completion and estimated SDR/HDR presentation. Missing
values remain unavailable. The Preview 34 settings fixes are retained.
Full regression: 656 passed, one HDR-window skip, no failures/errors; follow-up
native/statistics checks: 19 passed. Both new extracted packages pass runtime,
JNI and launcher checks. These results are not physical streaming acceptance.

1.7.0 readiness is not established. [Settings parity](docs/LINUX_STREAM_SETTINGS_PARITY.md)
owns the functional gaps, [stream acceptance](docs/LINUX_STREAM_ACCEPTANCE.md)
the physical/release requirements, and [BUGS.md](BUGS.md) the polling findings.
[Model integration](docs/LINUX_AI_UPSCALING.md) requires coordination before any
new runtime or training. Physical streaming needs exclusive test-PC availability.
Publication remains gated on explicit approval.
