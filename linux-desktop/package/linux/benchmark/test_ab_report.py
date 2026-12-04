# SPDX-License-Identifier: GPL-3.0-or-later
# The A/B runner of ../delos-ab-report.sh: rotated engine order, the manifest, each run's summary.
# Run: python3 -m unittest discover -s linux-desktop/package/linux/benchmark -v
import os, stat, subprocess, tempfile, unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / 'delos-ab-report.sh'

# A stand-in for DELOS: writes the lines an --ab-stream run writes to the diagnostic log (no summary for the app "Broken")
LAUNCHER = r'''#!/usr/bin/env bash
set -eu
engine= app=
while [[ $# -gt 0 ]]; do
    case $1 in --engine) engine=$2; shift ;; --app) app=$2; shift ;; esac
    shift
done
echo "$engine" >> "$ORDER_FILE"
log="$DIAG_DIR/diag-0.log"
echo "I Stream: Starting $app on Pc, engine: $engine (window): 1920x1080 60 FPS 20000 kbps" >> "$log"
[[ $app == Broken ]] && exit 3
n=$(wc -l < "$ORDER_FILE")
echo "I Stream: [A/B $engine] summary duration=5.00s samples=1 drops=0 stalls=$n drawnFps.avg=$((50 + n)).0 drawnFps.worst=40.0" >> "$log"
'''


class AbRunnerTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.diag = root / 'diag'; self.diag.mkdir()
        self.order = root / 'order'
        self.launcher = root / 'delos'
        self.launcher.write_text(LAUNCHER); self.launcher.chmod(0o755)
        self.results = root / 'results'
        self.env = dict(os.environ, DIAG_DIR=str(self.diag), ORDER_FILE=str(self.order))

    def tearDown(self):
        self.temp.cleanup()

    def manifest(self, app='Desktop', drop=None):
        values = dict(host_label='lab', scene='moving60', resolution='1920x1080', fps='60', codec='H264', bitrate_kbps='20000',
                      display_hz='60', pacing='on', duration_s='5', repeats='2', pause_s='0', app=app,
                      delos=str(self.launcher), out=str(self.results))
        values.pop(drop, None)
        path = Path(self.temp.name) / 'manifest'
        path.write_text('# test\n' + ''.join('%s=%s\n' % item for item in values.items()))
        return path

    def run_script(self, *args):
        return subprocess.run(['bash', str(SCRIPT), *args], env=self.env, capture_output=True, text=True, timeout=30)

    def test_the_engine_order_turns_every_round_and_each_run_keeps_its_summary(self):
        result = self.run_script('run', str(self.manifest()), str(self.diag))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.order.read_text().split(), ['native', 'worker', 'worker', 'native'])
        rows = [line.split('\t') for line in (self.results / 'runs.tsv').read_text().splitlines()[1:]]
        self.assertEqual([row[2] for row in rows], ['native', 'worker', 'worker', 'native'])
        self.assertEqual([row[6].split()[-2] for row in rows],
                         ['drawnFps.avg=51.0', 'drawnFps.avg=52.0', 'drawnFps.avg=53.0', 'drawnFps.avg=54.0'])
        self.assertTrue(all('1920x1080 60 FPS' in row[5] for row in rows))
        manifest = (self.results / 'manifest.txt').read_text()
        for line in ('host_label=lab', 'scene=moving60', 'duration_s=5', 'delos_sha256='):
            self.assertIn(line, manifest)
        self.assertEqual(stat.S_IMODE(self.results.stat().st_mode), 0o700)
        # The mean over runs: native (51 + 54) / 2, worker (52 + 53) / 2
        self.assertRegex(result.stdout, r'native\s+52\.50')
        self.assertRegex(result.stdout, r'worker\s+52\.50')

    def test_a_run_without_a_summary_is_reported_as_such(self):
        result = self.run_script('run', str(self.manifest(app='Broken')), str(self.diag))
        self.assertEqual(result.returncode, 1, result.stdout)
        rows = [line.split('\t') for line in (self.results / 'runs.tsv').read_text().splitlines()[1:]]
        self.assertEqual([(row[3], row[6]) for row in rows], [('3', '')] * 4)
        self.assertIn('(no summary)', result.stdout)

    def test_a_manifest_without_a_condition_runs_nothing(self):
        result = self.run_script('run', str(self.manifest(drop='scene')), str(self.diag))
        self.assertEqual(result.returncode, 2)
        self.assertIn('scene', result.stderr)
        self.assertFalse(self.order.exists())

    def test_an_existing_results_directory_is_kept(self):
        self.results.mkdir()
        (self.results / 'keep').write_text('x')
        result = self.run_script('run', str(self.manifest()), str(self.diag))
        self.assertEqual(result.returncode, 2)
        self.assertFalse(self.order.exists())


if __name__ == '__main__':
    unittest.main()
