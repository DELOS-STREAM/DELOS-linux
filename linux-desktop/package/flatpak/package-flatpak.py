#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Prepare a local SteamOS test bundle from a verified portable archive; never installs or publishes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tarfile
import zipfile

# Every release keeps the branch: its bundle replaces the installed one of the same ref (delos-installer.sh)
APP_ID = 'io.github.delos_stream.Delos'
BRANCH = 'stable'
RUNTIME = 'org.freedesktop.Platform/x86_64/26.08'
# libc and the graphics/driver ABI come from the Flatpak runtime and its GPU extensions.
RUNTIME_LIBRARY = re.compile(r'^(?:ld-linux|lib(?:c|m|mvec|dl|pthread|rt|util|resolv|anl|BrokenLocale|stdc\+\+|gcc_s|nss_[^.]*)\.so(?:\.|$)|lib(?:EGL|GL|GLX|GLdispatch|GLESv[12]|OpenGL|vulkan|drm[^.]*|va(?:-drm|-x11)?|gbm|wayland[^.]*|X[^.]*|xcb[^.]*)\.so(?:\.|$))')


def sha256(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def verify_archive(archive):
    text = Path(str(archive) + '.sha256').read_text().strip()
    digest, name = text.split(maxsplit=1)
    if name != archive.name or digest != sha256(archive):
        raise ValueError('Portable archive checksum or relative sidecar name does not match')
    match = re.fullmatch(r'delos-linux-(\d+\.\d+\.\d+)-x86_64.tar.gz', archive.name)
    if not match:
        raise ValueError('Expected a uniquely versioned x86_64 portable archive')
    return match[1]


def linked_libraries(text):
    result = {}
    for line in text.splitlines():
        if '=> not found' in line:
            raise ValueError('Unresolved native dependency: ' + line.strip())
        match = re.match(r'\s*(\S+) => (/\S+) ', line)
        if match and not RUNTIME_LIBRARY.match(match[1]):
            name, filename = match.groups()
            path = Path(filename).resolve(strict=True)
            if Path(name).name != name:
                raise ValueError('Invalid dependency soname')
            result[name] = path
    return result


def package_owners(paths):
    env = dict(os.environ, LC_ALL='C')
    output = subprocess.check_output(['pacman', '-Qo', '--', *map(str, paths)], text=True, env=env)
    owners = {}
    for line in output.splitlines():
        match = re.fullmatch(r'(.+) is owned by (\S+) (\S+)', line)
        if not match:
            raise ValueError('Unrecognised package ownership record')
        filename, package, version = match.groups()
        owners[Path(filename)] = (package, version)
    if set(owners) != set(paths):
        raise ValueError('Every bundled native dependency must have package provenance')
    return owners


def package_details(packages):
    output = subprocess.check_output(['pacman', '-Qi', '--', *packages], text=True, env=dict(os.environ, LC_ALL='C'))
    details = {}
    for record in output.split('\n\n'):
        fields = {}
        for line in record.splitlines():
            key, separator, value = line.partition(' : ')
            if separator:
                fields[key.strip()] = value.strip()
        if 'Name' in fields:
            details[fields['Name']] = dict(sourceProject=fields.get('URL', 'unknown'),
                licenses=fields.get('Licenses', 'unknown'),
                buildOrigin='Installed Arch/CachyOS package; corresponding build recipes require publication review')
    if set(details) != set(packages):
        raise ValueError('Native package licensing metadata is incomplete')
    return details


def run(*args, **kwargs):
    subprocess.run(list(map(str, args)), check=True, **kwargs)


def verify_revision(revision, repository=None):
    if not re.fullmatch(r'[0-9a-f]{40}', revision):
        raise ValueError('Record the exact committed source revision')
    repository = repository or Path(__file__).resolve().parents[3]
    result = subprocess.run(['git', '-C', str(repository), 'rev-parse', '--verify', revision + '^{commit}'],
                            capture_output=True, text=True)
    if result.returncode or result.stdout.strip() != revision:
        raise ValueError('Source revision must identify an existing exact Git commit')
    return revision


def copy_verified_notices(source, destination):
    source = source.resolve(strict=True)
    if any(p.is_symlink() for p in source.rglob('*')):
        raise ValueError('Dependency notice symlinks are not permitted')
    manifest = json.loads((source / 'manifest.json').read_text())
    declared = manifest['files']
    if destination.exists():
        raise ValueError('Preserve existing dependency notices')
    for name, digest in declared.items():
        relative = Path(name)
        if relative.is_absolute() or not relative.parts or '..' in relative.parts:
            raise ValueError('Unsafe dependency notice path')
        path = source / relative
        if path.is_symlink() or not path.resolve(strict=True).is_relative_to(source) or sha256(path) != digest:
            raise ValueError('Dependency notice integrity mismatch')
    actual = {str(p.relative_to(source)) for p in source.rglob('*') if p.is_file()}
    if actual != set(declared) | {'manifest.json'}:
        raise ValueError('Dependency notice inventory mismatch')
    shutil.copytree(source, destination, symlinks=False)



# Only these two reviewed source replacements are allowed. Runtime/graphics ABI
# libraries remain supplied by Flatpak and its driver extensions.
SOURCE_REPLACEMENTS = {
    'libzstd.so.1': ('zstd', '2ca30d45c7a61f255e17024373f7fe75b6403b2ade6b21220c1472964d8a466a'),
    'libgomp.so.1': ('libgomp', '5c07f5e672f9cad47015ee1d7dd36368e659dc8fadbc5e01b3fcaebc4f690d9f'),
}


def verified_source_replacements(directory, libraries):
    if directory is None:
        return {}
    directory = directory.resolve(strict=True)
    proof = json.loads((directory / 'manifest.json').read_text())
    rows = proof['components']
    if len(rows) != len(SOURCE_REPLACEMENTS) or {r['soname'] for r in rows} != set(SOURCE_REPLACEMENTS):
        raise ValueError('Source replacements must contain exactly the reviewed libraries')
    result = {}
    for row in rows:
        name = row['soname']
        component, source_digest = SOURCE_REPLACEMENTS[name]
        if row['component'] != component or row['sourceSha256'] != source_digest:
            raise ValueError('Unreviewed replacement source')
        if name not in libraries or sha256(libraries[name]) != row['replacesSha256']:
            raise ValueError('Replacement baseline library changed')
        paths = {}
        for key, digest_key in [('library', 'sha256'), ('sourceArchive', 'sourceSha256'), ('recipe', 'recipeSha256')]:
            relative = Path(row[key])
            if relative.is_absolute() or '..' in relative.parts:
                raise ValueError('Unsafe source replacement path')
            path = directory / relative
            if path.is_symlink() or not path.resolve(strict=True).is_relative_to(directory) or sha256(path) != row[digest_key]:
                raise ValueError('Source replacement integrity mismatch')
            paths[key] = path
        data = paths['library'].read_bytes()
        if not data.startswith(b'\x7fELF') or b'/home/lee/' in data:
            raise ValueError('Replacement ELF/privacy validation failed')
        dynamic = subprocess.check_output(['readelf', '-d', str(paths['library'])], text=True)
        if f'[{name}]' not in dynamic or 'RPATH' in dynamic or 'RUNPATH' in dynamic:
            raise ValueError('Replacement ELF dynamic identity mismatch')
        # Export comparison includes symbol versions; a plain name match is insufficient.
        def exports(path):
            output = subprocess.check_output(['nm', '-D', '--defined-only', '--format=posix', str(path)], text=True)
            return {line.split()[0] for line in output.splitlines() if line.split()}
        if not exports(libraries[name]).issubset(exports(paths['library'])):
            raise ValueError('Replacement ABI exports missing')
        needed = re.findall(r'NEEDED.*\[([^]]+)\]', dynamic)
        if any(n not in libraries and not RUNTIME_LIBRARY.match(n) for n in needed):
            raise ValueError('Replacement introduces an unaccounted dependency')
        result[name] = dict(row, path=paths['library'])
    return result


def prepare(archive, work, revision, dependency_notices=None, source_replacements=None):
    app_version = verify_archive(archive)
    verify_revision(revision)
    work.mkdir(parents=True, exist_ok=False)
    files = work / 'files'
    files.mkdir()
    extracted = work / 'portable'
    with tarfile.open(archive) as source:
        source.extractall(extracted, filter='data')
    image = extracted / archive.name.removesuffix('.tar.gz')
    app = files / 'lib/delos'
    app.parent.mkdir(parents=True)
    image.rename(app)
    # Read dependencies from the shipped native bytes, never a different worktree/build.
    roots = work / 'native-roots'
    roots.mkdir()
    for jar in sorted((app / 'lib/app').glob('*.jar')):
        with zipfile.ZipFile(jar) as source:
            for entry in source.namelist():
                if entry.startswith('native/linux-x86_64/') and entry.endswith('.so'):
                    name = Path(entry).name
                    if (roots / name).exists():
                        raise ValueError('Duplicate packaged native library: ' + name)
                    (roots / name).write_bytes(source.read(entry))
                    (roots / name).chmod(0o755)
    if not (roots / 'libdelos-core-bridge.so').is_file() or not (roots / 'libmoonlight-common-c.so').is_file():
        raise ValueError('Portable archive lacks its in-process native engine')
    env = dict(os.environ, LC_ALL='C', LD_LIBRARY_PATH=str(roots))
    libraries = {}
    for library in sorted(roots.glob('*.so')):
        linked = subprocess.check_output(['ldd', str(library)], text=True, env=env)
        for name, path in linked_libraries(linked).items():
            if path.parent != roots.resolve():
                if name in libraries and libraries[name] != path:
                    raise ValueError('Conflicting native dependency: ' + name)
                libraries[name] = path
    # Package the independent Valve WSI layer; do not expose the host OS library tree.
    wsi = Path('/usr/lib/libVkLayer_FROG_gamescope_wsi_x86_64.so')
    if not wsi.is_file():
        raise ValueError('SteamOS HDR test bundle requires the independently packaged Valve gamescope WSI layer')
    libraries[wsi.name] = wsi.resolve()
    replacements = verified_source_replacements(source_replacements, libraries)
    owners = package_owners(sorted(set(libraries.values())))
    native = files / 'lib/delos-native'
    native.mkdir()
    manifest = []
    packages = sorted(set(package for package, _ in owners.values()))
    details = package_details(packages)
    for name, path in sorted(libraries.items()):
        package, version = owners[path]
        replacement = replacements.get(name)
        shutil.copy2(replacement['path'] if replacement else path, native / name)
        if replacement:
            record = {k: v for k, v in replacement.items() if k not in ('path', 'library')}
            manifest.append(dict(record, buildOrigin='DELOS verified-source rebuild',
                                 supersededDistributionPackage=package,
                                 licenses=details[package]['licenses']))
        else:
            manifest.append(dict(soname=name, sha256=sha256(native / name), package=package, version=version, **details[package]))
    license_root = app / 'licenses/flatpak-native'
    license_root.mkdir(parents=True)
    for package in ['spdx', *packages]:
        source = Path('/usr/share/licenses') / package
        if source.is_dir():
            shutil.copytree(source, license_root / package, symlinks=False)
    metadata = dict(sourceRevision=revision, inputArchive=archive.name, inputSha256=sha256(archive),
                    runtime=RUNTIME, runtimeCommit=subprocess.check_output(['flatpak', 'info', '--show-commit', RUNTIME], text=True).strip(),
                    excluded='libc and graphics/driver ABI supplied by runtime extensions', libraries=manifest)
    (license_root / 'native-dependencies.json').write_text(json.dumps(metadata, indent=2) + '\n')
    if dependency_notices is not None:
        copy_verified_notices(dependency_notices, license_root / 'rust-components')
    (license_root / 'README.txt').write_text('Native dependency identities, license declarations and hashes are recorded in native-dependencies.json.\n'
        'Distribution-built libraries and any reviewed DELOS source replacements are distinguished in that manifest.\n'
        f'Exact source archives, patches, recipes and source-built replacement instructions accompany DELOS {app_version} at:\n'
        f'https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/v{app_version}\n'
        'The native-source and gcc-source assets form one corresponding-source collection; rust-source contains locked static crates.\n'
        'The openjdk17-source asset covers Java; the recursive DELOS source asset contains application/native engine sources and build controls.\n'
        'libpsl incorporates Public Suffix List data under MPL-2.0. Exact data and original license are in native-source/publicsuffix-list.\n'
        'Standard license texts are in spdx; package-specific copyright/exception notices and static Rust notices are retained here.\n'
        'This bundle is distributed with the GitHub release, not through Flathub.\n')
    bin_dir = files / 'bin'
    bin_dir.mkdir()
    launcher = bin_dir / 'delos-linux'
    launcher.write_text('#!/bin/sh\nexport LD_LIBRARY_PATH="/app/lib/delos-native${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"\n'
                        'exec /app/lib/delos/bin/delos-linux "$@"\n')
    launcher.chmod(0o755)
    share = files / 'share'
    desktop = share / 'applications' / f'{APP_ID}.desktop'
    desktop.parent.mkdir(parents=True)
    desktop.write_text('[Desktop Entry]\nType=Application\nName=DELOS\n'
        f'Exec=delos-linux %u\nIcon={APP_ID}\nTerminal=false\nCategories=Game;Network;\nMimeType=x-scheme-handler/art;\n')
    icon_source = app / 'lib/delos-linux.png'
    header = icon_source.read_bytes()[:24]
    if header[:8] != b'\x89PNG\r\n\x1a\n':
        raise ValueError('Portable app image has no valid application icon')
    width, height = struct.unpack('>II', header[16:24])
    icon = share / f'icons/hicolor/{width}x{height}/apps' / f'{APP_ID}.png'
    icon.parent.mkdir(parents=True)
    shutil.copy2(icon_source, icon)
    layer_dir = share / 'vulkan/implicit_layer.d'
    layer_dir.mkdir(parents=True)
    layer = dict(file_format_version='1.0.0', layer=dict(
        name='VK_LAYER_FROG_gamescope_wsi_x86_64', type='GLOBAL', api_version='1.3.221',
        library_path='/app/lib/delos-native/libVkLayer_FROG_gamescope_wsi_x86_64.so', implementation_version='1',
        description='Gamescope WSI (x86_64)',
        functions=dict(vkNegotiateLoaderLayerInterfaceVersion='vkNegotiateLoaderLayerInterfaceVersion'),
        enable_environment=dict(ENABLE_GAMESCOPE_WSI='1'), disable_environment=dict(DISABLE_GAMESCOPE_WSI='1')))
    (layer_dir / 'VkLayer_FROG_gamescope_wsi.x86_64.json').write_text(json.dumps(layer, indent=2) + '\n')
    (work / 'metadata').write_text(f'[Application]\nname={APP_ID}\nruntime={RUNTIME}\nsdk=org.freedesktop.Sdk/x86_64/26.08\ncommand=delos-linux\n')
    run('flatpak', 'build-finish', '--command=delos-linux', '--share=network', '--share=ipc',
        '--socket=x11', '--socket=wayland', '--socket=pulseaudio', '--device=all',
        '--unset-env=LIBVA_DRIVER_NAME', '--unset-env=LIBVA_DRIVERS_PATH',
        '--filesystem=xdg-pictures/DELOS:create', '--filesystem=xdg-download:rw',
        '--filesystem=xdg-run/gamescope-0:ro',
        # Steam's language for "System default" under Steam (SteamLanguage.kt): Steam's registry file alone, read-only
        '--filesystem=~/.steam/registry.vdf:ro',
        '--system-talk-name=org.freedesktop.NetworkManager',
        # The update from inside DELOS (DELOS-STREAM/DELOS-linux#47; owner, 2026-12-18) installs the new bundle with the host's flatpak
        # (flatpak-spawn --host): this lets DELOS run commands outside its sandbox (SECURITY.md)
        '--talk-name=org.freedesktop.Flatpak', work)
    for smoke in ('--process-builder-smoke', '--bundle-smoke'):
        run('flatpak', 'build', '--runtime', '--readonly', work, '/app/bin/delos-linux', smoke)
    probe = files / 'libexec/delos-wsi-probe'
    probe.parent.mkdir()
    try:
        run('cc', '-std=c11', '-O2', '-Wall', '-Wextra', Path(__file__).with_name('wsi_probe.c'), '-ldl', '-o', probe)
        run('flatpak', 'build', '--runtime', '--readonly', work, '/app/libexec/delos-wsi-probe',
            '/app/lib/delos-native/libVkLayer_FROG_gamescope_wsi_x86_64.so')
    finally:
        probe.unlink(missing_ok=True)
        probe.parent.rmdir()
    print(f'Prepared {APP_ID} {app_version}: {len(manifest)} recorded non-graphics libraries', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('portable', type=Path)
    parser.add_argument('--work-dir', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--revision', required=True)
    parser.add_argument('--dependency-notices', type=Path)
    parser.add_argument('--source-replacements', type=Path)
    args = parser.parse_args()
    output = args.output.resolve()
    if output.exists() or Path(str(output) + '.sha256').exists():
        parser.error('Preserve existing bundles: build a new version')
    prepare(args.portable.resolve(), args.work_dir.resolve(), args.revision, args.dependency_notices, args.source_replacements)
    repo = args.work_dir.resolve() / 'repository'
    run('flatpak', 'build-export', repo, args.work_dir.resolve(), BRANCH)
    temporary = output.with_name(output.name + '.partial')
    if temporary.exists():
        parser.error('Existing partial bundle needs inspection; do not overwrite it')
    try:
        run('flatpak', 'build-bundle', '--runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo',
            repo, temporary, APP_ID, BRANCH)
        # Atomic, exclusive publication to the local output path; no existing archive can be replaced.
        os.link(temporary, output)
    finally:
        temporary.unlink(missing_ok=True)
    with Path(str(output) + '.sha256').open('x') as sidecar:
        sidecar.write(f'{sha256(output)}  {output.name}\n')
    print('Created local bundle:', output.name)


if __name__ == '__main__':
    main()
