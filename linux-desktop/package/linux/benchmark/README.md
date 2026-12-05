# Engine measurements with a moving 60 FPS source

Tools for measuring DELOS for Linux's stream engine (DELOS-STREAM/DELOS-linux#3) on a picture that really changes 60
times a second, against the official [Moonlight Flatpak](https://flathub.org/apps/com.moonlight_stream.Moonlight) as the
external reference: stream the same clip with the same settings in Moonlight and compare its statistics overlay (decode,
frame queue delay, rendering time, drawn fps) with DELOS's `[A/B native]` summary. The A/B of 2026-12-04 showed parity
(decode 0.54 vs 0.56 ms, frame wait 0.26 ms vs a 3.4 ms queue, 89.6 of 90 fps drawn, CPU 27 %), and the bundled Moonlight
Qt worker DELOS used to measure against was removed (DELOS-STREAM/DELOS-linux#6). The PC's static Desktop delivers only about
22 FPS, which measures the source, not the engine.

The fixture and its rules are Lee's ([@waspsoton](https://github.com/waspsoton)), from his `lee/backend-fixes` branch
(4414a78ac, 574643501, 62ad1f749), and the runner's manifest from his `tools/benchmark.py`
(d1802cfce). They are developer tools: the release archive leaves this directory out.

| File | What it does |
|---|---|
| `make-moving-source.py` | Makes a silent 60 s 1920x1080 H.264 clip at 60 FPS (3,600 frames) with a visible frame counter, checks that every decoded frame is distinct, and writes `SOURCE.json` with its SHA-256. |
| `serve-moving-source.py` | Serves only that clip and `player.html` over temporary LAN HTTP to the addresses you allow, and records the player's telemetry (`host-player.jsonl`). No directory listing, unknown paths get 404. |
| `player.html` | The page the PC's browser plays: a fullscreen loop of the clip and, once a second, its frame-callback cadence and dropped frames. |
| `check-moving-source.py` | The readiness gate: exit 0 only when the player's last ten samples are fresh, from one player, visible, fullscreen, playing 1920x1080, at 58-62 FPS on average, with at most three dropped frames. |
| `ab-manifest.example` | The runner's manifest: the conditions (Lee's benchmark manifest fields), the number of runs, the run length. |
| `test_moving_source.py`, `test_ab_report.py` | Their tests: `python3 -m unittest discover -s linux-desktop/package/linux/benchmark -v`. |

## Running the measurement

1. **Make the clip** once, on any machine with `ffmpeg` (the directory must not exist yet):
   `python3 make-moving-source.py ~/delos-ab/moving60`
2. **Serve it** from the Linux client, to the Windows PC only:
   `python3 serve-moving-source.py ~/delos-ab/moving60 --bind <client LAN address> --allow <PC address>`
3. **Play it on the PC**: open `http://<client LAN address>:8765/` in the PC's browser, press
   *Start fullscreen 1080p60 loop* and leave it in front. Close every RDP session to the PC and keep its display awake.
4. **Gate**: `python3 check-moving-source.py ~/delos-ab/moving60 --wait 120` must print `"ready": true`. If it does not,
   fix the source first (its reasons say what); a run on a source that fails the gate is not an engine result.
5. **Run the engine** on the client: 1920x1080, 60 FPS, H.264, frame pacing on, no upscaling, the display awake (no DPMS),
   nothing else streaming or capturing. Copy `ab-manifest.example`, fill in the conditions, and let the runner stream the
   PC's **Desktop** app (the browser shows the clip there) for at least 300 s per run, a few runs:

   ```sh
   ../delos-ab-report.sh run my-manifest
   ```

   It writes the manifest (with the kernel, the session and a fingerprint of the DELOS build), every run's settings, exit
   status and A/B summary to a private results directory, and prints each run and the mean over the runs.
   `../delos-ab-report.sh runs RESULTS_DIR` prints them again. A single run by hand is
   `delos --fullscreen --ab-stream 300`; `../delos-ab-report.sh` then shows its summary. With `--ab-menu` the stream menu
   opens and closes every 1.5 s in the run's second half; an HDR stream's `HDR window shown` lines then show the
   interface's pace (`interfaceFps`, `interfaceMs`).
6. **The reference**: stream the same clip with the same settings in the Moonlight Flatpak with its statistics overlay
   on (Ctrl+Alt+Shift+S) and note its numbers next to DELOS's.
7. **Keep the evidence together**: the gate's output, the results directory and the clip's `SOURCE.json`. The frame counter
   in the clip lets a screen recording of the client show repeated or skipped frames, which the counters alone cannot.

Stop `serve-moving-source.py` (Ctrl+C) when done; it keeps nothing running and serves no DELOS data.
