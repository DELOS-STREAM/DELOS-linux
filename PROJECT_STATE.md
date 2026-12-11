# Current Linux project state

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
