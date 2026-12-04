# Engine A/B with a moving 60 FPS source

Tools for comparing the two DELOS for Linux stream engines (in-process `native` and the Moonlight `worker`,
DELOS-STREAM/DELOS-linux#3) on a picture that really changes 60 times a second. The PC's static Desktop delivers only about
22 FPS, which measures the source, not the engines.

The fixture and its rules are Lee's ([@waspsoton](https://github.com/waspsoton)), from his `lee/backend-fixes` branch
(4414a78ac, 574643501, 62ad1f749). They are developer tools: the release archive leaves this directory out.

| File | What it does |
|---|---|
| `make-moving-source.py` | Makes a silent 60 s 1920x1080 H.264 clip at 60 FPS (3,600 frames) with a visible frame counter, checks that every decoded frame is distinct, and writes `SOURCE.json` with its SHA-256. |
| `serve-moving-source.py` | Serves only that clip and `player.html` over temporary LAN HTTP to the addresses you allow, and records the player's telemetry (`host-player.jsonl`). No directory listing, unknown paths get 404. |
| `player.html` | The page the PC's browser plays: a fullscreen loop of the clip and, once a second, its frame-callback cadence and dropped frames. |
| `check-moving-source.py` | The readiness gate: exit 0 only when the player's last ten samples are fresh, from one player, visible, fullscreen, playing 1920x1080, at 58-62 FPS on average, with at most three dropped frames. |
| `test_moving_source.py` | Their tests: `python3 -m unittest discover -s linux-desktop/package/linux/benchmark -v`. |

## Running the A/B

1. **Make the clip** once, on any machine with `ffmpeg` (the directory must not exist yet):
   `python3 make-moving-source.py ~/delos-ab/moving60`
2. **Serve it** from the Linux client, to the Windows PC only:
   `python3 serve-moving-source.py ~/delos-ab/moving60 --bind <client LAN address> --allow <PC address>`
3. **Play it on the PC**: open `http://<client LAN address>:8765/` in the PC's browser, press
   *Start fullscreen 1080p60 loop* and leave it in front. Close every RDP session to the PC and keep its display awake.
4. **Gate**: `python3 check-moving-source.py ~/delos-ab/moving60 --wait 120` must print `"ready": true`. If it does not,
   fix the source first (its reasons say what); a run on a source that fails the gate is not an engine result.
5. **Run both engines** on the client. Same settings for both: 1920x1080, 60 FPS, H.264, the same bitrate, frame pacing on,
   no upscaling, the display awake (no DPMS), nothing else streaming or capturing. Stream the PC's **Desktop** app (the
   browser shows the clip there) for at least 300 s per engine, and alternate which engine goes first:

   ```sh
   delos --fullscreen --ab-stream 300 --engine native
   delos --fullscreen --ab-stream 300 --engine worker
   ```

6. **Read the result**: `../delos-ab-report.sh` prints the last native and worker summaries side by side. Keep the gate's
   output with the numbers. The frame counter in the clip lets a screen recording of the client show repeated or skipped
   frames, which the counters alone cannot.

Stop `serve-moving-source.py` (Ctrl+C) when done; it keeps nothing running and serves no DELOS data.
