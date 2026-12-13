"""Tests of gen_buildconfig.py: a desktop debug build (--debug, DELOS for Linux's -PdelosDebug) is Android's debug build type, a
release build stays release. `python3 -m unittest discover -s shell-desktop -p 'test_gen_buildconfig.py'`"""
import pathlib
import subprocess
import sys
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent


class GenBuildConfigTest(unittest.TestCase):
    def generate(self, *extra):
        with tempfile.TemporaryDirectory() as out:
            subprocess.run([sys.executable, str(HERE / 'gen_buildconfig.py'), '--app', str(HERE.parent / 'app'),
                            '--local', str(pathlib.Path(out) / 'none.properties'), '--out', out, *extra], check=True)
            return (pathlib.Path(out) / 'com/limelight/BuildConfig.kt').read_text()

    def test_a_debug_build_is_the_debug_build_type(self):
        text = self.generate('--debug')
        self.assertIn('const val DEBUG = true', text)
        self.assertIn('const val BUILD_TYPE = "debug"', text)

    def test_a_release_build_stays_release(self):
        text = self.generate('--linux-preview', '39')
        self.assertIn('const val DEBUG = false', text)
        self.assertIn('const val BUILD_TYPE = "release"', text)


if __name__ == '__main__':
    unittest.main()
