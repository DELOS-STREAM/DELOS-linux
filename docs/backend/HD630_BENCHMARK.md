# Physical Intel HD 630 benchmark runbook

Prepared 2026-12-02; not executed. Scope: the recorded i5-7500 / Intel HD 630 / 8 GB
CachyOS KDE Wayland machine. Refresh environment facts from
[TESTING.md](../../TESTING.md); do not assume old driver/package versions persist.
General runner/client instructions: [BENCHMARKS.md](BENCHMARKS.md).

## Native target and remote administration

Performance target: native CachyOS, the physical KDE Wayland session, Intel HD 630
hardware decoding and physical display output. KRDP is an optional administration
method; it is not a DELOS dependency or optimization target. Installed Moonlight
is a comparison client only. Do not alter media/pacing behavior to accommodate RDP.

Keep connected-RDP diagnostics, unattended native output with RDP/capture absent,
and physically observed gameplay acceptance separate. Log actual connector, mode,
DPMS on/off and lock state; an enabled output does not prove an awake display.
For unattended trials an existing command-scoped KDE inhibitor may keep the
physical output awake, releasing on exit without saved power-policy changes.
Record that condition identically for both clients. Do not stop/reconfigure KRDP
or disconnect an active administrator to obtain a clean sample. A gated job may
wait for a natural disconnect and invalidate its result if the client returns.

Latest controls, invalid trials, unattended gate/status and limits:
[physical-output evidence](../../PORTING.md#native-physical-output-benchmark-scope--2026-12-04).
The source scene must still be controlled for performance attribution; compositor
mapping and decoder counters do not replace physical gameplay/input acceptance.

## Keep the comparison controlled

| Path | Purpose | Required identity |
| --- | --- | --- |
| A: standard Moonlight Qt 6.2.0 | Performance reference, ideally native package with the same host libraries | Exact version/package and executable hash; installed Flatpak is a separately labelled reference if that is all available |
| B: direct protected DELOS worker | Isolate the existing worker/media stack | SHA256 `620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27` |
| C: standalone backend / legacy driver | Measure control-plane overhead around the identical B worker | Java class revision, Java version/heap and same worker hash/profile/options |
| D: API 2 / experimental IPC worker | Measure the new backend plus native instrumentation | Backend commit, worker SHA, identical resolved options; installation instructions in EXPERIMENTAL_INSTALL.md |

Do not build another worker or install a package to manufacture A. If a matching
standard binary is unavailable, use the installed Flatpak and label runtime/driver
extension differences as confounders. Do not attribute A/B differences solely to
DELOS changes. B/C is the cleaner overhead comparison. The separately authorized IPC worker is now D; do not replace B's artifact.
Run at least three D trials alongside A/B/C, with the same warm-up/window and
randomized order. B/D differences include native instrumentation and cannot be
attributed solely to Java. Capture D JSON telemetry separately from private logs;
null timing fields remain unavailable. Record both JVM and worker RSS/CPU and
actual renderer/hardware decode. Offline probe results are excluded.

## Operator preflight

1. Preserve the working app/rollback packages. Work on the backend branch at
   `/home/lee/projects/delos-linux/DELOS-linux-backend`; leave the original dirty
   checkout and pairing stores alone. No builds or other stream clients active
   during physical measurements. No system tuning, governor/kernel changes or
   automatic package installation.
2. Record date, kernel, CPU/RAM, GPU ID/driver, monitor connector/resolution/actual
   refresh, KDE/KWin version, Wayland vs XWayland path for the native worker and
   Qt/SDL/FFmpeg/libva/Mesa/Intel-driver versions. `uname -r`, `lspci -nnk`,
   selected `pacman -Q` results and `flatpak info` are useful read-only evidence.
   Verify real session/display state at the machine; environment variables alone
   cannot prove the worker's actual display backend.
3. If already available and permitted, collect `vainfo` for the correct Intel
   device/display. Its advertised profile support is a preflight fact; require
   worker logs and sustained actual frame output for decode acceptance. Do not
   infer zero-copy from VA-API selection or EGL initialization.
4. Fix one Sunshine/Vibepollo version, host GPU/driver and a controlled app with
   a unique title and known app ID. Record a repeatable camera pan/replay/scene,
   host frame-rate limit/encoder/pacing and stream encryption policy. Use the
   same wired network and host load; record link properties, Wi-Fi/VPN if used.
   Keep addresses and keys in private configuration, not shared results.
5. Prepare A's paired identity and owner-private one-app profiles for B/C using
   an authorized test identity. Keep trusted host certificates pinned. B/C start
   from equivalent config snapshots; C checks simple unescaped title/host/port/ID.
   Its standalone driver does not perform live app-list preflight: confirm the
   actual ID/title on the host before every block. Do not export secrets into argv.
6. Configure quit-on-disconnect false everywhere. Host is idle or already running
   the selected app, never a different person's application. Switching/terminating
   host apps is a separate explicit operator action, not benchmark cleanup.

Initial stream: **1920x1080, 60 FPS, H264 8-bit SDR, 20,000 kbps, automatic hardware
decode, fullscreen, VSync on, frame pacing on, stereo**. Disable post-processing
in all paths. Keep the actual display refresh fixed and equal; if it is 59.94 Hz,
record that value and use it consistently. Fix scaling, host audio playback,
controller mappings, monitor game mode and audio route. Do not enable HDR/AV1,
PyroWave or SGSR in this baseline. Record actual decode/renderer and software
fallback after launch; fallbacks form a separate result, not a hardware-decode pass.

## Reproducible launch and sampling

Use private foreground scripts with explicit argv; exec the final application or
wait for it and propagate its status. See existing CLI construction in
[worker adapter](../../linux-desktop/src/main/kotlin/com/limelight/desktop/streaming/MoonlightQtWorker.kt)
for the common standard/worker flags. A uses the standard stream command without
`--delos-worker`; B includes it and supplies private XDG config/cache/data roots.
Do not point B at the normal Moonlight preference store. Profiles must carry the
same options, including `quitAppAfter=false`. Validate flags against each exact
binary's own help before the physical run; do not assume future CLI compatibility.

Precompile C once with `linux-backend/tools/backend capabilities`, outside the
measurement. Its measured runner should exec Java directly, avoiding javac/Gradle:

```sh
exec java -Xmx256m -cp "$backend_root/linux-backend/build/classes" org.delos.backend.Client stream --worker "$worker" --profile "$private_profile" --logs "$private_logs" --host "$test_host" --port 47989 --app-id "$test_app_id" --title "$test_title" --width 1920 --height 1080 --fps 60 --bitrate 20000 --codec H264
```

Variables above are operator-supplied private paths/test identity; no values are
stored in this repository. The command is a procedure, not a completed launch.
Do not use API CONNECTING as video readiness: the unchanged worker cannot report
first presentation through IPC. Mark first visibly moving video manually.

1. Per run, warm up for **120 s after first moving video**, then measure **600 s**
   in the same repeatable scene. Record first-motion, sample-start/end and explicit
   disconnect times. Maintain the same thermal/rest conditions between runs.
2. Perform three rounds: **A-B-C**, **B-C-A**, **C-A-B**. One run at a time; retain
   individual results instead of averaging away a bad run. This is nine runs per
   codec. Follow with the same nine HEVC SDR runs at unchanged resolution/FPS/bitrate;
   only if the actual host/client codec/profile path supports it. Other rates,
   software decode and 4K are separately labelled experiments after acceptance.
3. Use the existing runner with a private schema-1 manifest, three engines and
   repeats=3. Set duration_s=900 as a safety ceiling, not a measured steady-state
   interval. Finish runs explicitly after the 600 s window. The runner rotates
   order but does not detect video readiness or exclude warm-up in CPU totals.
4. Collect the steady-state metrics independently over the marked 600 s interval.
   Runner wall/CPU totals are whole-run metadata and must not be relabelled as
   steady-state CPU. A timeout/SIGTERM result records a ceiling termination, not
   a successful disconnect or proof of 900 seconds of visible gameplay.
5. Hash actual A/B/C artifacts before and after runs and reject a changed artifact.
   The current runner hashes after a run, so add the pre-run record manually.
   Save manifest, redacted version/configuration record, observation sheet and
   private raw logs. Record failures and invalid/mismatched runs; do not discard
   them silently. Repeat only with an explicit reason and keep the original.

## What to measure and how to report it

| Measure | Method and limits |
| --- | --- |
| Visible playback, corruption, stutter | Operator observes moving scene throughout; timestamp incidents and distinguish host/network/client cause if known |
| Decoder/renderer and stream format | Native log/overlay evidence for actual device/API/profile/format; display/codec offers are insufficient |
| FPS/dropped frames/queue depth | Existing native statistics with exact source/window/counter definition; missing observations remain unavailable |
| Median/p95/p99 frame interval | Only from real per-frame timestamps with a named stage/instrument. Never derive percentiles from 1 Hz overlay averages or interpret swap-call spacing as physical presentation |
| CPU | Identical 1 Hz process sampling for A and B/C; for B/C report worker alone and supervisor+worker separately. Normalize one fully busy core to 100%; avoid double-counting child cumulative CPU |
| Memory | Separate worker/supervisor RSS, preferably PSS if readable; summed RSS double-counts shared pages and must be labelled. Current runner does not supply per-run peak RSS |
| GPU decode/render load and power | Existing permitted Intel monitoring utility, if available; same sampling cost/config across paths. Do not install/enable privileged monitoring or infer GPU load from decode FPS |
| Audio | Same HDMI/USB/other route; note audible glitches, underruns, initial sync and drift at start/end. Stereo first; surround/device switching separately |
| Input | Xbox Elite buttons/sticks/triggers and supported rumble, hotplug, loss/recovery, host game actions; distinguish shell navigation from gameplay |
| Input-to-photon | Optional external high-speed capture with a visible input marker and repeatable game response, >=30 trials, identical scene/display. State camera rate/uncertainty; no result without physical capture |

Collect only tools already available with current access. If per-frame timestamps,
GPU metrics, power or capture equipment are unavailable, state that limitation;
do not fill null fields with zero or claim latency parity. Avoid starting new
instrumentation/profilers mid-run. Capture/overlay overhead is another variable
and must be the same for all measured paths.

## Reliability runs and decision gate

After the throughput series, exercise three consecutive normal sessions, disconnect
while connecting, host refusal/unreachable host, remote termination and recovery.
In saved windowed and fullscreen modes, verify worker exit/reaping, shell focus,
saved-mode restoration and no stuck controller keys. Do not persist compositor
observations as preference. Repeat a restart to verify saved intent. Observe audio,
controller and actual moving video separately from API results.

Compare each candidate against all three reference runs with matching conditions.
Report median/range and instrument resolution; establish the measurement noise
before agreeing numerical regression budgets. A/B/C must have no new crash,
corruption, audible glitch or stuck-input regression. A claimed latency/CPU/pacing
improvement requires repeatable values beyond reference variation with matching
actual decode/render paths. If the reference is unstable, diagnose/repeat the
reference before assigning a regression to DELOS. The goal remains match or exceed
standard Moonlight Qt; no pass is asserted by this document.

Suggested shared result fields: revision/hash, environment, path A/B/C, codec,
actual decode/renderer, repeat/order, first-motion time, 120 s warm-up, exact 600 s
window, each metric with units/source/availability, incident timestamps, normal
exit vs safety termination, audio/input result, physical observer/date and limits.
Raw logs/profiles stay private; share a redacted summary only. AMD/NVIDIA and
Steam Deck Desktop/Gamescope require their own physical matrices later.
