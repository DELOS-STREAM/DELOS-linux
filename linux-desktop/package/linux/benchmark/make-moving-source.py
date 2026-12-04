#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# By Lee (@waspsoton), lee/backend-fixes 4414a78ac; carried into the engine A/B (README.md).
"""Make an original silent 1080p60 stimulus; never install/start a host player."""
import argparse, hashlib, json, subprocess
from pathlib import Path


def run(argv, timeout):
    return subprocess.run(argv, check=True, capture_output=True, text=True, timeout=timeout)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="New artifact directory; existing files are preserved")
    args = parser.parse_args()
    root = args.output.resolve()
    root.mkdir(parents=True, exist_ok=False)
    video = root / "delos-moving-1080p60.mp4"
    overlay = "drawtext=text=FRAME %{n} - DELOS 1920x1080 60 FPS:fontsize=48:fontcolor=white:box=1:boxcolor=black@0.8:x=40:y=40"
    result = run(["ffmpeg", "-hide_banner", "-nostdin", "-loglevel", "warning", "-n",
        "-f", "lavfi", "-i", "testsrc2=size=1920x1080:rate=60", "-vf", overlay,
        "-frames:v", "3600", "-an", "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
        "-pix_fmt", "yuv420p", "-g", "60", "-keyint_min", "60", "-sc_threshold", "0",
        "-threads", "2", "-filter_threads", "1", "-movflags", "+faststart", str(video)], 240)
    (root / "generation.log").write_text(result.stderr)
    probe = json.loads(run(["ffprobe", "-v", "error", "-select_streams", "v:0",
        "-show_entries", "stream=codec_name,width,height,avg_frame_rate,r_frame_rate,nb_frames,duration,pix_fmt",
        "-of", "json", str(video)], 15).stdout)["streams"][0]
    assert (probe["width"], probe["height"], probe["avg_frame_rate"], int(probe["nb_frames"])) == (1920, 1080, "60/1", 3600)
    checksums = root / "decoded-frames.framemd5"
    run(["ffmpeg", "-hide_banner", "-nostdin", "-loglevel", "error", "-n", "-threads", "2",
        "-i", str(video), "-map", "0:v:0", "-an", "-threads", "2", "-fps_mode", "passthrough",
        "-f", "framemd5", str(checksums)], 120)
    hashes = [line.rsplit(",", 1)[1].strip() for line in checksums.read_text().splitlines() if line and not line.startswith("#")]
    assert len(hashes) == 3600 and len(set(hashes)) == 3600, "Duplicate or missing decoded source frames"
    digest = hashlib.sha256(video.read_bytes()).hexdigest()
    (root / (video.name + ".sha256")).write_text(digest + "  " + video.name + "\n")
    manifest = dict(kind="original-controlled-motion-stimulus", duration_s=60, silent=True,
        encoded=probe, decoded_frames=len(hashes), distinct_decoded_frames=len(set(hashes)), sha256=digest,
        playback_requirement="Loop fullscreen on the Windows Sunshine source at 60Hz; verify player/capture delivery independently",
        limitation="A 60 FPS encoded file does not prove host player/capture renders 60 unique frames per second")
    (root / "SOURCE.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
