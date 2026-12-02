# Reproducible backend baseline and benchmark procedure

The protected baseline is the existing worker at
`620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27`.
It was verified byte-for-byte in Phase 1. No new physical performance measurement
or Moonlight Qt parity claim exists. Installed-version observations in
[TESTING.md](../../TESTING.md) are dated reference data, not refreshed here.

For the specific operator sequence, sampling windows and acceptance criteria, use
the [physical HD 630 runbook](HD630_BENCHMARK.md). It is prepared, not executed.

## Standalone build and client

Requires Java/Javac 17 and flock; no Gradle, Android SDK, Compose or downloads.
From the repository root:

```sh
linux-backend/tools/backend test
linux-backend/tools/backend capabilities
linux-backend/tools/backend verify-worker /absolute/path/to/delos-stream-worker
linux-backend/tools/backend stream --worker /absolute/path/to/delos-stream-worker --profile /private/Moonlight.conf --logs /private/logs --host HOST --app-id ID --title TITLE
```

The stream command starts real streaming, so run it only against a controlled,
paired host. Profile must have mode 0600 or stricter, one cached app, matching
manual host/port/app ID/title, client certificate/key and pinned server certificate
using the existing Moonlight QSettings format. It is not bundled in the repository.
Prepare the private profile from an authorized test identity; never commit it.
The standalone adapter lacks fresh host app-list verification and pairing; the
desktop adapter retains those checks. A profile copied from a multi-host/multi-app
Moonlight installation is rejected. The original adapter's temporary profile
format is documented by its existing createQSettingsProfile implementation.
Use Ctrl-C to disconnect; client shutdown waits for worker cleanup. No remote
application termination is sent. Events are JSON lines; STREAMING is unavailable.

## Matched physical runs

1. Fix host version/GPU, game, repeatable moving scene, network, codec/profile,
   resolution, bitrate, stream/display refresh, fullscreen, VSync/pacing, audio,
   renderer/decoder and post-processing. Record actual choices from native logs.
2. Compare standard Moonlight Qt 6.2.0 with the pinned 6.2.0-derived worker first.
   Compare the installed Flatpak separately: package/runtime differences are a
   variable. Record exact executable and loaded-library versions/driver stack.
3. Warm up each path identically before measured runs. Use at least three 10-minute
   runs per path and rotate order. Start with HD 630 1080p60 H264 SDR, then HEVC;
   increase resolution/refresh only where the hardware supports it.
4. Prepare private foreground runner scripts for standard Moonlight Qt, direct
   worker and backend client. Each must exec or wait for its child and preserve
   its exit status. Configure identical stream options; runner startup/compilation
   overhead is included in wall time, so precompile the Java client when measuring
   steady-state and invoke its class directly. Do not leave background workers.
5. Copy `linux-backend/tools/benchmark.example.json` to an untracked private path,
   replace placeholders and fill runner argv arrays. Each engine may include an
   `artifacts` mapping of labels to actual worker/binary/library paths to hash.
   The runner itself is hashed automatically. Do not put credentials in argv.

```sh
python3 linux-backend/tools/benchmark.py /private/manifest.json /private/new-results
python3 -m unittest discover -s linux-backend/tools -p test_benchmark.py -v
```

The benchmark executes explicit argv lists without a shell, limits run duration,
terminates the process group, and records conditions, executable/artifact hashes,
wall/child CPU time and exit status. Duration-limit termination is recorded, not
classified as successful gameplay. Output directory is 0700, logs/results 0600.
Raw worker logs may contain sensitive information: retain locally and redact
before sharing. Results intentionally omit argv, host addresses and identities.
Only self-contained Linux runners are supported; externally hosted Flatpak/service
process resource accounting needs a separately recorded measurement method.

## Metrics and acceptance

Collect native windowed statistics plus external monitoring where available:
median/p95/p99 frame interval, decoded/presented/dropped frames, decoder and render
stage times, CPU, per-process RSS, GPU utilisation/power and audio underruns/drift.
Panel presentation and input-to-photon require compositor/hardware measurements;
record those separately. The Phase 1 runner does not supply frame timing, GPU load,
per-run peak RSS or camera measurements; JSON fields are null. It does not parse
unstable human-readable statistics into invented comparable numbers.

Require reproducible matched measurements before setting numerical regression
budgets. Compile/tests, synthetic fixtures and a child process surviving for ten
minutes do not establish smooth playback. Long-term target: match or exceed
standard Moonlight Qt under identical conditions, with no audio/input regression.
