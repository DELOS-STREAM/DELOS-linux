# SPDX-License-Identifier: GPL-3.0-or-later
import pathlib
import shutil
import subprocess
import tempfile
import unittest


class ReproducibleNativePathsTest(unittest.TestCase):
    def test_different_source_roots_produce_identical_path_free_binaries(self):
        policy = pathlib.Path(__file__).resolve().parents[2] / 'src/native/reproducible-paths.cmake'
        with tempfile.TemporaryDirectory(prefix='delos-prefix-map-') as directory:
            binaries = []
            for name in ['private-build-a', 'another-owner-build-b']:
                root = pathlib.Path(directory) / name
                root.mkdir()
                shutil.copyfile(policy, root / 'reproducible-paths.cmake')
                (root / 'main.cpp').write_text('#include <cstdio>\nint main() { std::puts(__FILE__); }\n')
                (root / 'CMakeLists.txt').write_text(
                    'cmake_minimum_required(VERSION 3.20)\nproject(prefix_map LANGUAGES C CXX)\n'
                    'set(DELOS_REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}")\n'
                    'include(reproducible-paths.cmake)\nadd_executable(fixture main.cpp)\n')
                subprocess.run(['cmake', '-S', str(root), '-B', str(root / 'build'),
                                '-DCMAKE_BUILD_TYPE=Release'], check=True, capture_output=True)
                subprocess.run(['cmake', '--build', str(root / 'build'), '--parallel', '2'],
                               check=True, capture_output=True)
                binary = root / 'build/fixture'
                self.assertEqual('./main.cpp', subprocess.check_output([str(binary)], text=True).strip())
                data = binary.read_bytes()
                self.assertNotIn(str(root).encode(), data)
                binaries.append(data)
            self.assertEqual(binaries[0], binaries[1])


if __name__ == '__main__':
    unittest.main()
