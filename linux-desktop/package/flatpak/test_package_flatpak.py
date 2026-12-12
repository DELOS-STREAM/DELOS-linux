# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib
import contextlib
import io
import importlib.util
from pathlib import Path
import tempfile
import subprocess
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('package_flatpak', Path(__file__).with_name('package-flatpak.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class FlatpakPackageTest(unittest.TestCase):
    def test_source_replacements_reject_extra_libraries_before_reading_payloads(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'manifest.json').write_text(module.json.dumps({'components': [{'soname': 'libc.so.6'}]}))
            with self.assertRaisesRegex(ValueError, 'exactly the reviewed libraries'):
                module.verified_source_replacements(root, {})

    def test_source_replacement_proof_detects_corruption_escape_and_changed_baseline(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            baseline = root / 'baseline'
            baseline.write_bytes(b'original')
            rows = []
            for soname, (component, source_hash) in module.SOURCE_REPLACEMENTS.items():
                library = root / soname
                library.write_bytes(b'\x7fELFfixture')
                rows.append(dict(soname=soname, component=component, sourceSha256=source_hash,
                                 replacesSha256=module.sha256(baseline), library=soname,
                                 sha256=module.sha256(library), sourceArchive='source', recipe='recipe',
                                 recipeSha256='0' * 64))
            manifest = root / 'manifest.json'
            def check(message, libraries=None):
                manifest.write_text(module.json.dumps({'components': rows}))
                with self.assertRaisesRegex(ValueError, message):
                    module.verified_source_replacements(root, libraries or {n: baseline for n in module.SOURCE_REPLACEMENTS})
            original = dict(rows[0])
            rows[0]['library'] = '../outside'
            check('Unsafe source replacement path')
            rows[0] = dict(original)
            (root / rows[0]['library']).write_bytes(b'corrupted')
            check('integrity mismatch')
            rows[0] = dict(original, replacesSha256='0' * 64)
            check('baseline library changed')
            rows[0] = dict(original, sourceSha256='0' * 64)
            check('Unreviewed replacement source')

    def test_dependency_notices_are_copied_only_after_full_integrity_validation(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'notices'
            source.mkdir()
            (source / 'LICENSE').write_text('copyright fixture')
            digest = hashlib.sha256((source / 'LICENSE').read_bytes()).hexdigest()
            (source / 'manifest.json').write_text(module.json.dumps({'files': {'LICENSE': digest}}))
            module.copy_verified_notices(source, root / 'copied')
            self.assertEqual('copyright fixture', (root / 'copied/LICENSE').read_text())
            with self.assertRaisesRegex(ValueError, 'Preserve existing'):
                module.copy_verified_notices(source, root / 'copied')
            (source / 'LICENSE').write_text('corrupted')
            with self.assertRaisesRegex(ValueError, 'integrity mismatch'):
                module.copy_verified_notices(source, root / 'rejected')
            self.assertFalse((root / 'rejected').exists())

    def test_dependency_notice_directory_symlinks_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'notices'
            source.mkdir()
            (source / 'manifest.json').write_text(module.json.dumps({'files': {}}))
            outside = root / 'outside'
            outside.mkdir()
            (outside / 'private-fixture').write_text('must not be copied')
            (source / 'escape').symlink_to(outside, target_is_directory=True)
            with self.assertRaisesRegex(ValueError, 'symlinks'):
                module.copy_verified_notices(source, root / 'rejected')
            self.assertFalse((root / 'rejected').exists())

    def test_dependency_notice_paths_cannot_escape_the_verified_tree(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'notices'
            source.mkdir()
            (source / 'manifest.json').write_text(module.json.dumps({'files': {'../outside': 'a' * 64}}))
            with self.assertRaisesRegex(ValueError, 'Unsafe dependency notice path'):
                module.copy_verified_notices(source, root / 'rejected')
            self.assertFalse((root / 'rejected').exists())

    def test_source_revision_must_be_an_existing_exact_commit(self):
        with tempfile.TemporaryDirectory() as directory:
            subprocess.run(['git', 'init', '--quiet', directory], check=True)
            subprocess.run(['git', '-C', directory, '-c', 'user.name=Fixture',
                            '-c', 'user.email=fixture@users.noreply.github.com',
                            'commit', '--allow-empty', '--no-gpg-sign', '--quiet', '-m', 'fixture'], check=True)
            revision = subprocess.check_output(['git', '-C', directory, 'rev-parse', 'HEAD'], text=True).strip()
            self.assertEqual(revision, module.verify_revision(revision, Path(directory)))
            for invalid in ('a' * 40, revision[:9], 'HEAD'):
                with self.assertRaises(ValueError):
                    module.verify_revision(invalid, Path(directory))

    def test_unknown_source_revision_is_rejected_before_creating_work_directory(self):
        with tempfile.TemporaryDirectory() as directory:
            work = Path(directory) / 'work'
            with patch.object(module, 'verify_archive', return_value=('1.6.3', '39')):
                with self.assertRaisesRegex(ValueError, 'existing exact Git commit'):
                    module.prepare(Path(directory) / 'unused.tar.gz', work, 'a' * 40)
            self.assertFalse(work.exists())

    def test_core_runtime_and_graphics_libraries_are_never_bundled_from_the_host(self):
        for name in ('libc.so.6', 'libm.so.6', 'libmvec.so.1', 'libpthread.so.0', 'libstdc++.so.6', 'libgcc_s.so.1',
                     'libGL.so.1', 'libEGL.so.1', 'libGLX.so.0', 'libGLdispatch.so.0', 'libvulkan.so.1',
                     'libdrm_amdgpu.so.1', 'libva.so.2', 'libva-drm.so.2', 'libgbm.so.1', 'libX11.so.6',
                     'libxcb.so.1', 'libwayland-client.so.0'):
            self.assertIsNotNone(module.RUNTIME_LIBRARY.match(name), name)
        for name in ('libavcodec.so.63', 'libswscale.so.10', 'libplacebo.so.349', 'libopus.so.0', 'libSDL2-2.0.so.0'):
            self.assertIsNone(module.RUNTIME_LIBRARY.match(name), name)

    def test_unresolved_native_dependency_is_a_build_failure(self):
        with self.assertRaisesRegex(ValueError, 'Unresolved native dependency'):
            module.linked_libraries('libavcodec.so.63 => not found')

    def test_ldd_collects_sonames_without_host_paths_in_the_inventory(self):
        with tempfile.TemporaryDirectory() as directory:
            library = Path(directory) / 'actual.so.1'
            library.write_bytes(b'native fixture')
            result = module.linked_libraries(f' libavcodec.so.63 => {library} (0x123)\n libGL.so.1 => {library} (0x345)')
            self.assertEqual({'libavcodec.so.63': library}, result)
            with self.assertRaisesRegex(ValueError, 'Invalid dependency soname'):
                module.linked_libraries(f' ../../other.so => {library} (0x123)')

    def test_existing_bundle_or_sidecar_is_preserved_before_preparation(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for existing in ('bundle.flatpak', 'bundle.flatpak.sha256'):
                target = root / existing
                target.write_bytes(b'preserved rollback')
                argv = ['package-flatpak.py', str(root / 'input.tar.gz'), '--work-dir', str(root / 'work'),
                        '--output', str(root / 'bundle.flatpak'), '--revision', 'a' * 40]
                with patch('sys.argv', argv), patch.object(module, 'prepare') as prepare, contextlib.redirect_stderr(io.StringIO()):
                    with self.assertRaises(SystemExit) as error:
                        module.main()
                    self.assertEqual(2, error.exception.code)
                    prepare.assert_not_called()
                self.assertEqual(b'preserved rollback', target.read_bytes())
                target.unlink()

    def test_input_archive_must_have_an_exact_relative_checksum(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / 'delos-linux-1.6.3-preview-39-x86_64.tar.gz'
            archive.write_bytes(b'archive fixture')
            sidecar = Path(str(archive) + '.sha256')
            digest = hashlib.sha256(archive.read_bytes()).hexdigest()
            sidecar.write_text(f'{digest}  {archive.name}\n')
            self.assertEqual(('1.6.3', '39'), module.verify_archive(archive))
            sidecar.write_text(f'{digest}  ../{archive.name}\n')
            with self.assertRaisesRegex(ValueError, 'relative sidecar'):
                module.verify_archive(archive)
            sidecar.write_text(f'{digest}  {archive.name}\n')
            archive.write_bytes(b'changed')
            with self.assertRaisesRegex(ValueError, 'checksum'):
                module.verify_archive(archive)


if __name__ == '__main__':
    unittest.main()
