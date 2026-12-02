# SPDX-License-Identifier: GPL-3.0-or-later
import json
from pathlib import Path
import tempfile
import unittest
from benchmark import run

class BenchmarkTest(unittest.TestCase):
    def manifest(self):
        return dict(schema=1, repeats=2, conditions=dict(host_label='offline-fixture', scene='none', resolution='1920x1080', fps=60, codec='H264', bitrate_kbps=20000, display_hz=60, pacing=True, duration_s=2), engines=[dict(name='fixture',argv=['/usr/bin/true'])])
    def test_results_and_permissions(self):
        with tempfile.TemporaryDirectory() as root:
            output=Path(root)/'result'; results=run(self.manifest(),output)
            self.assertEqual(len(results),2)
            self.assertTrue(all(r['exit_status']==0 and r['presentation_metrics'] is None for r in results))
            self.assertEqual(output.stat().st_mode & 0o777,0o700)
            self.assertEqual((output/'results.json').stat().st_mode & 0o777,0o600)
    def test_nonzero_status(self):
        with tempfile.TemporaryDirectory() as root:
            m=self.manifest(); m['engines'][0]['argv']=['/usr/bin/false']
            self.assertEqual(run(m,Path(root)/'result')[0]['exit_status'],1)
    def test_timeout_cleanup(self):
        with tempfile.TemporaryDirectory() as root:
            m=self.manifest(); m['repeats']=1; m['conditions']['duration_s']=0.05; m['engines'][0]['argv']=['/usr/bin/sleep','10']
            self.assertTrue(run(m,Path(root)/'result')[0]['duration_limit_reached'])
    def test_missing_conditions_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            m=self.manifest(); del m['conditions']['codec']
            with self.assertRaises(ValueError): run(m,Path(root)/'result')
if __name__=='__main__': unittest.main()
