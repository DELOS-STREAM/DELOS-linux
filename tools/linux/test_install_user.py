# SPDX-License-Identifier: GPL-3.0-or-later
"""Installer transactions exercised in child-only temporary homes; no host installation."""
import os
import hashlib
import tarfile
import fcntl
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest

ROOT = Path(__file__).resolve().parents[2]
INSTALLER = ROOT / 'linux-desktop/package/linux/install-user.sh'


class InstallerFixture(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix='delos-install-test-')
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.fixture_home = self.root / 'user'
        self.fixture_home.mkdir()
        self.commands = self.root / 'commands'
        self.commands.mkdir()
        for name in ('xdg-mime', 'update-desktop-database'):
            self.command(name, '#!/bin/sh\nexit 0\n')
        self.command('flatpak', '#!/bin/sh\nexit 1\n')
        self.command('pacman', '#!/bin/sh\nexit 1\n')
        self.environment = dict(os.environ, HOME=str(self.fixture_home),
                                XDG_DATA_HOME=str(self.fixture_home / '.local/share'),
                                XDG_CACHE_HOME=str(self.fixture_home / '.cache'),
                                XDG_CONFIG_HOME=str(self.fixture_home / '.config'),
                                XDG_STATE_HOME=str(self.fixture_home / '.local/state'),
                                PATH=str(self.commands) + ':' + os.environ['PATH'])
        self.install = self.fixture_home / '.local/opt/delos-linux'
        self.desktop = self.fixture_home / '.local/share/applications/delos-linux.desktop'
        self.config = self.fixture_home / '.config/delos/settings.json'
        self.config.parent.mkdir(parents=True)
        self.config.write_text('{"preserve": "configuration"}\n')
        self.pairing = self.fixture_home / '.local/share/delos/pairing-fixture'
        self.pairing.parent.mkdir(parents=True)
        self.pairing.write_text('synthetic pairing fixture\n')
        self.old = self.bundle('previous-stable')
        self.new = self.bundle('candidate')

    def command(self, name, text):
        path = self.commands / name
        path.write_text(text)
        path.chmod(0o755)

    def bundle(self, name):
        path = self.root / name
        for executable in ('bin/delos-linux', 'lib/runtime/bin/java',
                           'lib/runtime/lib/jexec', 'lib/runtime/lib/jspawnhelper'):
            p = path / executable
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text('#!/bin/sh\nexit 0\n')
            p.chmod(0o755)
        (path / 'VERSION').write_text(name)
        jar = path / ('lib/app/' + name + '.jar')
        jar.parent.mkdir(parents=True)
        jar.write_text(name)
        return path

    def run_installer(self, *args, success=True):
        result = subprocess.run(['bash', str(INSTALLER), '--no-steam', *map(str, args)],
                                env=self.environment, text=True, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, timeout=25)
        if success:
            self.assertEqual(0, result.returncode, result.stdout)
        else:
            self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertEqual('{"preserve": "configuration"}\n', self.config.read_text())
        self.assertEqual('synthetic pairing fixture\n', self.pairing.read_text())
        return result

    def installed(self, version):
        self.assertEqual(version, (self.install / 'VERSION').read_text())
        self.assertTrue((self.install / 'bin/delos-linux').is_file())



class PortableTransactionTest(InstallerFixture):
    def test_clean_install_upgrade_removes_stale_jars_and_rollback_is_repeatable(self):
        self.run_installer(self.old)
        self.run_installer(self.new)
        self.installed('candidate')
        self.assertFalse((self.install / 'lib/app/previous-stable.jar').exists())
        self.assertIn(str(self.install), self.desktop.read_text())
        self.run_installer('--rollback')
        self.installed('previous-stable')
        self.assertFalse((self.install / 'lib/app/candidate.jar').exists())
        self.run_installer('--rollback')
        self.installed('candidate')

    def test_invalid_runtime_and_native_dependencies_keep_working_install(self):
        self.run_installer(self.old)
        (self.new / 'lib/runtime/lib/jspawnhelper').unlink()
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')
        shutil.copyfile(self.old / 'lib/runtime/lib/jspawnhelper', self.new / 'lib/runtime/lib/jspawnhelper')
        (self.new / 'lib/runtime/lib/jspawnhelper').chmod(0o755)
        (self.new / 'check-native-deps.sh').write_text('#!/bin/sh\nexit 1\n')
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')

    def test_failed_copy_and_interrupted_copy_keep_working_install(self):
        self.run_installer(self.old)
        self.command('cp', '#!/bin/sh\nexit 42\n')
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')
        self.command('cp', '#!/bin/sh\nkill -TERM "$PPID"\nexit 42\n')
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')

    def fail_desktop_move(self, signal=None):
        real_mv = shutil.which('mv')
        action = ('kill -' + signal + ' "$PPID"; exit 42') if signal else 'exit 42'
        self.command('mv', '#!/bin/bash\nlast=${!#}\nif [[ $last == */applications/delos-linux.desktop ]]; then '
                     + action + '; fi\nexec ' + real_mv + ' "$@"\n')

    def test_failed_desktop_commit_restores_app_and_existing_desktop(self):
        self.run_installer(self.old)
        self.desktop.write_text('original desktop metadata\n')
        self.fail_desktop_move()
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')
        self.assertEqual('original desktop metadata\n', self.desktop.read_text())

    def test_terminated_upgrade_restores_old_app_immediately(self):
        self.run_installer(self.old)
        self.fail_desktop_move('TERM')
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')

    def test_killed_upgrade_keeps_complete_app_and_recovers_on_next_invocation(self):
        self.run_installer(self.old)
        self.fail_desktop_move('KILL')
        self.run_installer(self.new, success=False)
        # Atomic exchange leaves a complete validated version even under SIGKILL.
        self.installed('candidate')
        (self.commands / 'mv').unlink()
        self.run_installer(self.root / 'missing', success=False)
        self.installed('previous-stable')
        self.assertFalse(Path(str(self.install) + '.transaction').exists())

    def test_upgrade_and_rollback_quarantine_stale_native_cache(self):
        self.run_installer(self.old)
        cache = self.fixture_home / '.cache/delos/native/linux-x86_64'
        cache.mkdir(parents=True)
        (cache / 'libmoonlight-common-c.so').write_bytes(b'old-native-cache')
        self.run_installer(self.new)
        self.assertFalse(cache.exists())
        self.assertEqual(1, len(list(cache.parent.parent.glob('native.before-install.*/linux-x86_64/libmoonlight-common-c.so'))))
        self.run_installer('--rollback')
        self.installed('previous-stable')

    def native_cache(self, text):
        cache = self.fixture_home / '.cache/delos/native/linux-x86_64'
        cache.mkdir(parents=True, exist_ok=True)
        (cache / 'libmoonlight-common-c.so').write_bytes(text)

    def retained(self):
        versions = sorted(self.install.parent.glob('delos-linux.version.*'))
        caches = sorted((self.fixture_home / '.cache/delos').glob('native.before-install.*'))
        return versions, caches

    def test_upgrades_and_rollbacks_keep_one_previous_version_and_one_native_cache(self):
        third = self.bundle('third')
        self.run_installer(self.old)
        for bundle, text in ((self.new, b'cache-1'), (third, b'cache-2')):
            self.native_cache(text)
            self.run_installer(bundle)
        self.installed('third')
        versions, caches = self.retained()
        self.assertEqual(1, len(versions), versions)
        self.assertEqual(versions[0], Path(str(self.install) + '.rollback').resolve())
        self.assertEqual('candidate', (versions[0] / 'VERSION').read_text())
        self.assertEqual(1, len(caches), caches)
        self.assertEqual(b'cache-2', (caches[0] / 'linux-x86_64/libmoonlight-common-c.so').read_bytes())
        self.run_installer('--rollback')
        self.installed('candidate')
        versions, _ = self.retained()
        self.assertEqual(['third'], [(v / 'VERSION').read_text() for v in versions])

    def test_both_removal_paths_remove_everything_the_installer_kept(self):
        for remove in ([ROOT / 'linux-desktop/package/linux/uninstall-user.sh'],
                       [ROOT / 'linux-desktop/package/linux/delos-installer.sh', '--yes', '--no-kishi', '--uninstall']):
            self.run_installer(self.old)
            self.native_cache(b'cache')
            self.run_installer(self.new)
            data = self.fixture_home / '.local/share/delos'
            sign_ins = [data / 'psn_tokens.key', data / 'shared_prefs/ps_psn.json', data / 'xbox_tokens.key',
                        data / 'shared_prefs/xbox.json', data / 'files/xbox-cloud/library.json', self.fixture_home / '.cache/delos/xbox/player']
            settings = data / 'shared_prefs/xbox_settings.json'
            for file in [*sign_ins, settings]:
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text('fixture')
            result = subprocess.run(['bash', *map(str, remove)], env=self.environment,
                                    capture_output=True, text=True, timeout=25)
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertEqual([], [str(file) for file in sign_ins if file.exists()])
            self.assertTrue(settings.exists())
            self.assertEqual([], sorted(p.name for p in self.install.parent.glob('delos-linux*')))
            self.assertEqual(([], []), self.retained())
            self.assertFalse(self.desktop.exists())
            self.assertEqual('{"preserve": "configuration"}\n', self.config.read_text())
            self.assertEqual('synthetic pairing fixture\n', self.pairing.read_text())

    def running_delos(self, *command):
        """A DELOS of the installed bundle, its runtime a real program (the test's Python), that runs [command] as a child and ends with it."""
        # A copy of the interpreter itself: /proc's exe names the file that runs, which a script's would not be
        java = self.install / 'lib/runtime/bin/java'
        java.unlink()
        shutil.copy2(os.path.realpath(sys.executable), java)
        return subprocess.Popen([str(java), '-c', 'import subprocess, sys; sys.stdin.read(1) if len(sys.argv) < 2 else None; '
                                 'sys.exit(subprocess.run(sys.argv[1:]).returncode if len(sys.argv) > 1 else 0)', *map(str, command)],
                                env=dict(self.environment, PYTHONHOME=sys.base_prefix), text=True,
                                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

    @unittest.skipUnless(Path('/proc/self/exe').exists(), 'needs /proc')
    def test_a_running_delos_updates_itself_and_another_running_one_refuses(self):
        self.run_installer(self.old)
        # The way of the in-app update (LinuxInstall.Standard): a shell of the running DELOS becomes the new package's installer
        update = self.running_delos('bash', '-c', 'exec bash "$1" --no-steam "$2" </dev/null', 'install', INSTALLER, self.new)
        output, _ = update.communicate(timeout=25)
        self.assertEqual(0, update.returncode, output)
        self.installed('candidate')
        # Another DELOS, which did not start the install, still refuses it
        other = self.running_delos()
        try:
            result = self.run_installer(self.old, success=False)
            self.assertIn('Close DELOS before installing', result.stdout)
            self.installed('candidate')
        finally:
            other.communicate('x', timeout=25)

    def test_app_image_without_bin_java_installs_and_one_without_a_runtime_does_not(self):
        # jpackage's app image (createDistributable): its launcher loads libjli.so, the runtime has no bin/java
        image = self.bundle('app-image')
        (image / 'lib/runtime/bin/java').unlink()
        (image / 'lib/runtime/lib/libjli.so').write_bytes(b'')
        self.run_installer(image)
        self.installed('app-image')
        (self.new / 'lib/runtime/bin/java').unlink()
        self.run_installer(self.new, success=False)
        self.installed('app-image')

    def test_missing_or_invalid_rollback_keeps_current_app(self):
        self.run_installer(self.old)
        self.run_installer('--rollback', success=False)
        self.run_installer(self.new)
        backup = Path(str(self.install) + '.rollback').resolve()
        (backup / 'lib/runtime/bin/java').unlink()
        self.run_installer('--rollback', success=False)
        self.installed('candidate')

    def test_receipt_symlink_is_rejected_without_touching_target(self):
        self.run_installer(self.old)
        target = self.root / 'private-fixture'
        target.mkdir()
        (target / 'keep').write_text('keep')
        Path(str(self.install) + '.transaction').symlink_to(target, target_is_directory=True)
        self.run_installer(self.new, success=False)
        self.installed('previous-stable')
        self.assertEqual('keep', (target / 'keep').read_text())



class StableMigrationTest(InstallerFixture):
    def test_failed_process_builder_retains_current_desktop_and_rollback(self):
        self.run_installer(self.old)
        self.run_installer(self.new)
        before = self.desktop.read_bytes()
        previous = os.readlink(str(self.install) + '.rollback')
        invalid = self.bundle('invalid-runtime')
        (invalid / 'bin/delos-linux').write_text('#!/bin/sh\nexit 17\n')
        self.run_installer(invalid, success=False)
        self.installed('candidate')
        self.assertEqual(before, self.desktop.read_bytes())
        self.assertEqual(previous, os.readlink(str(self.install) + '.rollback'))

    def test_preview_install_and_native_and_flatpak_data_are_preserved(self):
        preview = self.fixture_home / '.local/opt/delos-linux-preview'
        preview.mkdir(parents=True)
        (preview / 'keep').write_bytes(b'preview rollback fixture')
        old_desktop = self.desktop.with_name('delos-linux-preview.desktop')
        old_desktop.parent.mkdir(parents=True)
        old_desktop.write_bytes(b'preview desktop fixture')
        data = []
        for identity in ('io.github.delos_stream.DelosPreview', 'io.github.delos_stream.Delos'):
            path = self.fixture_home / '.var/app' / identity / 'data/delos/pairing-fixture'
            path.parent.mkdir(parents=True)
            path.write_bytes(identity.encode())
            data.append(path)
        self.run_installer(self.old)
        self.run_installer(self.new)
        self.run_installer('--rollback')
        self.assertEqual(b'preview rollback fixture', (preview / 'keep').read_bytes())
        self.assertEqual(b'preview desktop fixture', old_desktop.read_bytes())
        for path in data:
            self.assertEqual(path.parents[2].name.encode(), path.read_bytes())
        self.assertIn('bin/delos-linux" %u', self.desktop.read_text())
        self.assertNotIn('delos-linux-preview', self.desktop.read_text())

    def test_custom_xdg_launcher_and_data_survive_rollback(self):
        alternate = self.root / 'xdg-data'
        self.environment['XDG_DATA_HOME'] = str(alternate)
        self.desktop = alternate / 'applications/delos-linux.desktop'
        self.run_installer(self.old)
        self.run_installer(self.new)
        self.run_installer('--rollback')
        self.assertTrue(self.desktop.exists())
        self.installed('previous-stable')

    def test_install_lock_blocks_both_removal_paths_and_another_install(self):
        self.run_installer(self.old)
        with Path(str(self.install) + '.install.lock').open('w') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            self.run_installer(self.new, success=False)
            for args in ([ROOT / 'linux-desktop/package/linux/uninstall-user.sh'],
                         [ROOT / 'linux-desktop/package/linux/delos-installer.sh', '--yes', '--no-kishi', '--uninstall']):
                result = subprocess.run(['bash', *map(str, args)], env=self.environment,
                                        capture_output=True, text=True, timeout=25)
                self.assertNotEqual(0, result.returncode, result.stdout + result.stderr)
                self.installed('previous-stable')

    def test_termination_after_commit_does_not_delete_retained_version(self):
        self.run_installer(self.old)
        real_rm = shutil.which('rm')
        self.command('rm', '#!/bin/bash\nlast=${!#}\n' + real_rm + ' "$@" || exit $?\n'
                     'if [[ $last == *.transaction ]]; then kill -TERM "$PPID"; fi\n')
        self.run_installer(self.new, success=False)
        self.installed('candidate')
        self.assertEqual('previous-stable', (Path(str(self.install) + '.rollback') / 'VERSION').read_text())
        (self.commands / 'rm').unlink()
        self.run_installer('--rollback')
        self.installed('previous-stable')


class PackageRecoveryTest(InstallerFixture):
    def wrapper(self, *args, success=True):
        result = subprocess.run(['bash', str(ROOT / 'linux-desktop/package/linux/delos-installer.sh'),
                                 '--yes', '--no-steam', '--no-kishi', '--no-launch', *map(str, args)],
                                env=self.environment, capture_output=True, text=True, timeout=25)
        if success:
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        else:
            self.assertNotEqual(0, result.returncode)
        self.assertEqual('synthetic pairing fixture\n', self.pairing.read_text())
        return result

    def steam(self, root='.local/share/Steam', closes_after=0):
        """A signed-in Steam in the fixture's home that runs while its marker is there; the account's shortcuts.vdf."""
        running = self.root / 'steam-runs'
        self.command('pgrep', f'#!/bin/sh\ntest -e "{running}"\n')
        self.command('steam', f'#!/bin/sh\nif [ "$1" = -shutdown ]; then sleep {closes_after}; rm -f "{running}"; else touch "{running}"; fi\n')
        account = self.fixture_home / root / 'userdata/123/config'
        account.mkdir(parents=True)
        running.touch()
        return running, account / 'shortcuts.vdf'

    def sign_ins(self):
        data = self.fixture_home / '.local/share/delos'
        files = [data / 'psn_tokens.key', data / 'shared_prefs/ps_psn.json', data / 'xbox_tokens.key', data / 'shared_prefs/xbox.json']
        for file in files:
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text('fixture')
        return files

    def cancelled_at(self, step, *args):
        """The installer as the window runs it, told to stop (InstallerRunner.cancel: SIGTERM) as it reports [step]."""
        process = subprocess.Popen(['bash', str(ROOT / 'linux-desktop/package/linux/delos-installer.sh'), '--ui', 'machine', *map(str, args)],
                                   env=self.environment, text=True, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        lines = []
        for line in process.stdout:
            lines.append(line.strip())
            if step in line:
                time.sleep(.5)
                process.send_signal(signal.SIGTERM)
        process.wait(timeout=25)
        return process.returncode, lines

    def wait_for(self, condition):
        end = time.monotonic() + 10
        while not condition() and time.monotonic() < end:
            time.sleep(.05)
        self.assertTrue(condition())

    def test_work_stopped_while_steam_closes_ends_with_steam_back_and_signed_out(self):
        running, shortcuts = self.steam(closes_after=2)
        archive = self.package()
        code, lines = self.cancelled_at('Adding DELOS to Steam', '--yes', '--mode', 'portable', '--steam', '--from', archive.parent)
        self.assertEqual(0, code, lines)
        self.assertIn('done installed', lines)
        self.wait_for(running.exists)
        self.assertIn(b'delos-linux', shortcuts.read_bytes())
        sign_ins = self.sign_ins()
        code, lines = self.cancelled_at('Removing DELOS from Steam', '--uninstall')
        self.assertEqual(0, code, lines)
        self.assertIn('done removed', lines)
        self.wait_for(running.exists)
        self.assertNotIn(b'delos-linux', shortcuts.read_bytes())
        self.assertFalse(self.install.exists())
        self.assertEqual([], [file.name for file in sign_ins if file.exists()])

    def test_removal_signs_out_also_where_an_earlier_one_removed_the_app_only(self):
        sign_ins = self.sign_ins()
        self.wrapper('--uninstall')
        self.assertEqual([], [file.name for file in sign_ins if file.exists()])

    def test_flathubs_steam_gets_no_entry_and_loses_an_old_one(self):
        flathub = '.var/app/com.valvesoftware.Steam/.local/share/Steam'
        running, shortcuts = self.steam(flathub)
        (self.commands / 'steam').unlink()
        self.command('flatpak', '#!/bin/sh\ncase "$*" in "info com.valvesoftware.Steam") exit 0;; '
                     f'"run com.valvesoftware.Steam -shutdown") rm -f "{running}";; "run com.valvesoftware.Steam") touch "{running}";; *) exit 1;; esac\n')
        self.command('curl', '#!/bin/sh\nexit 91\n')
        archive = self.package()
        status = subprocess.run(['bash', str(ROOT / 'linux-desktop/package/linux/delos-installer.sh'), '--status', '--ui', 'machine'],
                                env=self.environment, capture_output=True, text=True, timeout=25).stdout
        self.assertIn('steam=0\n', status)
        self.wrapper('--steam', '--mode', 'portable', '--from', archive.parent)
        self.installed('candidate')
        self.assertFalse(shortcuts.exists())
        # The entry an earlier installer made
        exe = str(self.install / 'bin/delos-linux').encode()
        shortcuts.write_bytes(b'\x00shortcuts\0\x000\0\x01AppName\0DELOS\0\x01Exe\0"' + exe + b'"\0\x08\x08\x08')
        self.wrapper('--uninstall')
        self.wait_for(running.exists)
        self.assertNotIn(b'delos-linux', shortcuts.read_bytes())

    def package(self):
        shutil.copyfile(INSTALLER, self.new / 'install-user.sh')
        output = self.root / 'downloads'
        output.mkdir()
        archive = output / 'delos-linux-1.7.0-x86_64.tar.gz'
        with tarfile.open(archive, 'w:gz') as tar:
            tar.add(self.new, arcname=archive.name.removesuffix('.tar.gz'))
        Path(str(archive) + '.sha256').write_text(hashlib.sha256(archive.read_bytes()).hexdigest()
                                                + '  ' + archive.name + '\n')
        return archive

    def test_current_named_package_installs_and_retained_helper_rolls_both_ways(self):
        self.run_installer(self.old)
        archive = self.package()
        self.wrapper('--mode', 'portable', '--from', archive.parent)
        self.installed('candidate')
        self.wrapper('--rollback')
        self.installed('previous-stable')
        self.assertFalse((self.install / 'install-user.sh').exists())
        self.wrapper('--rollback')
        self.installed('candidate')

    def test_invalid_package_runtime_preserves_working_installation(self):
        self.run_installer(self.old)
        (self.new / 'lib/runtime/lib/jspawnhelper').unlink()
        archive = self.package()
        self.wrapper('--mode', 'portable', '--from', archive.parent, success=False)
        self.installed('previous-stable')

    def test_rollback_of_other_formats_is_refused_without_download(self):
        self.run_installer(self.old)
        self.run_installer(self.new)
        self.command('curl', '#!/bin/sh\nexit 91\n')
        self.wrapper('--mode', 'flatpak', '--rollback', success=False)
        self.installed('candidate')


if __name__ == '__main__':
    unittest.main()
