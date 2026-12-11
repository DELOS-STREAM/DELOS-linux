# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('rust_notices', Path(__file__).with_name('generate-rust-notices.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class RustNoticesTest(unittest.TestCase):
    def fixture(self, directory, unsafe=False):
        root = Path(directory)
        crates = root / 'crates'
        crates.mkdir()
        entries = []
        for name in ('with-notice', 'source-header-only'):
            prefix = name + '-1.0.0'
            archive = crates / (prefix + '.crate')
            files = {'Cargo.toml': '[package]\nname="fixture"\nversion="1.0.0"\nlicense="MIT"\n',
                     'src/lib.rs': '// Copyright fixture\n'}
            if name == 'with-notice':
                files['LICENSE-MIT'] = 'Retain this copyright fixture unchanged.\n'
            if unsafe:
                files['../escape/LICENSE'] = 'must reject'
            with tarfile.open(archive, 'w:gz') as target:
                for filename, text in files.items():
                    data = text.encode()
                    member = tarfile.TarInfo(prefix + '/' + filename)
                    member.size = len(data)
                    target.addfile(member, io.BytesIO(data))
            entries.append(dict(name=name, version='1.0.0', filename=archive.name,
                                status='lockfile checksum verified', sourceUrl='https://example.invalid/source',
                                sha256=hashlib.sha256(archive.read_bytes()).hexdigest(), components=['fixture']))
        audit = root / 'audit.json'
        audit.write_text(json.dumps(dict(lockfiles=[], crates=entries)))
        return audit, crates, root / 'output'

    def test_retains_notices_and_full_source_when_notice_is_in_code(self):
        with tempfile.TemporaryDirectory() as directory:
            audit, crates, output = self.fixture(directory)
            self.assertEqual(2, module.generate(audit, crates, output))
            self.assertEqual('Retain this copyright fixture unchanged.\n',
                             (output / 'with-notice-1.0.0/LICENSE-MIT').read_text())
            fallback = 'source-header-only-1.0.0.crate'
            self.assertEqual((crates / fallback).read_bytes(),
                             (output / 'source-header-only-1.0.0' / fallback).read_bytes())
            with self.assertRaisesRegex(ValueError, 'Preserve existing'):
                module.generate(audit, crates, output)

    def test_corrupt_source_is_rejected_before_output_creation(self):
        with tempfile.TemporaryDirectory() as directory:
            audit, crates, output = self.fixture(directory)
            next(crates.iterdir()).write_bytes(b'corrupt source')
            with self.assertRaisesRegex(ValueError, 'checksum mismatch'):
                module.generate(audit, crates, output)
            self.assertFalse(output.exists())

    def test_source_member_traversal_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            audit, crates, output = self.fixture(directory, unsafe=True)
            with self.assertRaisesRegex(ValueError, 'Unsafe crate source member'):
                module.generate(audit, crates, output)
            self.assertFalse((Path(directory) / 'escape').exists())


if __name__ == '__main__':
    unittest.main()
