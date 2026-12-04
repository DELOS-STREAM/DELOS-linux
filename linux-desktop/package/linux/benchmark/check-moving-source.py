#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# The readiness gate of Lee's (@waspsoton) moving-source validation (lee/backend-fixes 4414a78ac, MOVING_60FPS_VALIDATION.md).
"""Whether the Windows host's moving-source player is ready for an A/B run: exit 0 when ready, 1 when not.

Reads the player's telemetry that serve-moving-source.py records (host-player.jsonl in the source directory, run on the same
machine: the receive times are its monotonic clock). Ready means: the last ten samples are fresh, come from one player, show
visible, fullscreen, playing 1920x1080 video, their callback cadence averages 58-62 FPS and the player reported at most three
dropped frames over them. It is a preflight of the source, not a client performance threshold.
"""
import argparse
import json
import time
from pathlib import Path

SAMPLES = 10
FRESH_S = 3.0
MIN_FPS, MAX_FPS = 58.0, 62.0
MAX_DROPS = 3
SIZE = (1920, 1080)


def readiness(records, now):
    """The reasons the source is not ready; an empty list means ready."""
    recent = records[-SAMPLES:]
    if len(recent) < SAMPLES:
        return ['only %d of %d player samples' % (len(recent), SAMPLES)]
    reasons = []
    if now - recent[-1]['received_monotonic_s'] > FRESH_S:
        reasons.append('the newest player sample is %.0f s old' % (now - recent[-1]['received_monotonic_s']))
    samples = [record['data'] for record in recent]
    if len({sample.get('runId') for sample in samples}) != 1:
        reasons.append('more than one player sent samples (reload or a second browser)')
    for flag, wanted, text in (('visible', True, 'hidden'), ('fullscreen', True, 'not fullscreen'), ('paused', False, 'paused')):
        if any(sample.get(flag) is not wanted for sample in samples):
            reasons.append('the player was ' + text)
    if any((sample.get('width'), sample.get('height')) != SIZE for sample in samples):
        reasons.append('the video is not %dx%d' % SIZE)
    rates = [sample.get('frameRate') for sample in samples]
    if any(rate is None for rate in rates):
        reasons.append('the browser reports no frame callbacks (requestVideoFrameCallback unavailable)')
    else:
        cadence = sum(rates) / len(rates)
        if not MIN_FPS <= cadence <= MAX_FPS:
            reasons.append('callback cadence %.1f FPS, outside %.0f-%.0f' % (cadence, MIN_FPS, MAX_FPS))
    drops = [sample.get('droppedDelta') for sample in samples]
    if any(drop is None for drop in drops):
        reasons.append('the browser reports no dropped-frame counts')
    elif sum(drops) > MAX_DROPS:
        reasons.append('the player dropped %d frames over the last %d samples' % (sum(drops), SAMPLES))
    return reasons


def read(root):
    log = root / 'host-player.jsonl'
    if not log.exists():
        return []
    lines = log.read_text().splitlines()[-SAMPLES:]
    return [json.loads(line) for line in lines if line.strip()]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('root', type=Path, help='The source directory serve-moving-source.py serves')
    parser.add_argument('--wait', type=int, default=0, metavar='SECONDS', help='Keep checking once a second for up to SECONDS')
    args = parser.parse_args()
    deadline = time.monotonic() + args.wait
    while True:
        reasons = readiness(read(args.root), time.monotonic())
        if not reasons or time.monotonic() >= deadline:
            break
        time.sleep(1)
    print(json.dumps(dict(ready=not reasons, reasons=reasons)))
    raise SystemExit(0 if not reasons else 1)


if __name__ == '__main__':
    main()
