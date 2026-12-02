#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Run an explicit argv manifest; never shell-evaluate commands or claim display latency."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import resource
import subprocess
import time


def run(manifest, output):
    if manifest.get('schema') != 1 or manifest.get('repeats', 0) < 1:
        raise ValueError('schema=1 and repeats >=1 required')
    conditions = manifest['conditions']
    for key in ('host_label', 'scene', 'resolution', 'fps', 'codec', 'bitrate_kbps', 'display_hz', 'pacing', 'duration_s'):
        if key not in conditions:
            raise ValueError('Missing condition: ' + key)
    output.mkdir(parents=True, exist_ok=False)
    os.chmod(output, 0o700)
    records = []
    engines = manifest['engines']
    if not engines or len({e['name'] for e in engines}) != len(engines):
        raise ValueError('Unique engine names required')
    for repeat in range(manifest['repeats']):
        # Rotate order to reduce systematic temperature/order bias.
        for engine in engines[repeat % len(engines):] + engines[:repeat % len(engines)]:
            argv = engine['argv']
            if not isinstance(argv, list) or not argv or not all(isinstance(x, str) for x in argv):
                raise ValueError('argv must be a nonempty string list')
            executable = Path(argv[0]).resolve(strict=True)
            before = resource.getrusage(resource.RUSAGE_CHILDREN)
            start = time.monotonic()
            # Raw stdout/stderr may contain secrets. Keep owner-private and untracked.
            log = output / ('run-%03d.log' % len(records))
            with log.open('xb') as stream:
                os.chmod(log, 0o600)
                process = subprocess.Popen(argv, stdout=stream, stderr=subprocess.STDOUT, start_new_session=True)
                import signal
                timed_out = False
                try:
                    status = process.wait(timeout=conditions['duration_s'])
                except subprocess.TimeoutExpired:
                    timed_out = True
                    os.killpg(process.pid, signal.SIGTERM)
                    try:
                        status = process.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        os.killpg(process.pid, signal.SIGKILL)
                        status = process.wait()
                except BaseException:
                    os.killpg(process.pid, signal.SIGKILL)
                    process.wait()
                    raise
            usage = resource.getrusage(resource.RUSAGE_CHILDREN)
            elapsed = time.monotonic() - start
            records.append(dict(engine=engine['name'], repeat=repeat, exit_status=status,
                                duration_limit_reached=timed_out, elapsed_s=elapsed,
                                cpu_user_s=usage.ru_utime-before.ru_utime,
                                cpu_system_s=usage.ru_stime-before.ru_stime,
                                executable_sha256=hashlib.sha256(executable.read_bytes()).hexdigest(),
                                artifact_sha256={label: hashlib.sha256(Path(path).read_bytes()).hexdigest()
                                                 for label, path in engine.get("artifacts", {}).items()},
                                # RUSAGE_CHILDREN ru_maxrss is a cumulative maximum, not per-run RSS.
                                presentation_metrics=None, gpu_metrics=None, per_run_peak_rss=None))
            (output / 'results.json').write_text(json.dumps(dict(schema=1, conditions=conditions,
                environment=dict(kernel=platform.release(), machine=platform.machine(),
                                 session=os.environ.get('XDG_SESSION_TYPE'),
                                 sdl_driver=os.environ.get('SDL_VIDEODRIVER')),
                runs=records), indent=2)+'\n')
            os.chmod(output / 'results.json', 0o600)
    return records


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('manifest', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    run(json.loads(args.manifest.read_text()), args.output)
