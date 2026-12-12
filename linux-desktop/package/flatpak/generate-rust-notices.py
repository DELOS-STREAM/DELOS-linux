#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Retain notices from integrity-verified crate sources; this does not grant license clearance."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tarfile


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def generate(audit_path, crate_directory, output):
    audit = json.loads(audit_path.read_text())
    if output.exists():
        raise ValueError('Preserve existing notice collections')
    for crate in audit['crates']:
        filename = crate['filename']
        identity = crate['name'] + '-' + crate['version']
        if Path(identity).name != identity:
            raise ValueError('Unsafe crate component identity')
        if Path(filename).name != filename or crate['status'] != 'lockfile checksum verified':
            raise ValueError('Crate source provenance is incomplete')
        if digest(crate_directory / filename) != crate['sha256']:
            raise ValueError('Crate source checksum mismatch')
    output.mkdir(parents=True)
    retained = []
    for crate in audit['crates']:
        archive = crate_directory / crate['filename']
        prefix = crate['name'] + '-' + crate['version']
        destination = output / prefix
        destination.mkdir()
        notices = 0
        with tarfile.open(archive) as source:
            for member in source:
                relative = Path(member.name)
                if relative.is_absolute() or '..' in relative.parts or not relative.parts or relative.parts[0] != prefix:
                    raise ValueError('Unsafe crate source member path')
                if not member.isfile():
                    continue
                name = relative.name.upper()
                legal = name.startswith(('LICENSE', 'LICENCE', 'COPYING', 'NOTICE', 'COPYRIGHT', 'AUTHORS'))
                if legal or relative.parts == (prefix, 'Cargo.toml'):
                    path = output / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(source.extractfile(member).read())
                    notices += int(legal)
        if not notices:
            # Preserve the entire verified source when no separate notice file exists.
            shutil.copyfile(archive, destination / archive.name)
        retained.append(dict(name=crate['name'], version=crate['version'], license=crate.get('license'),
                             sourceSha256=crate['sha256'], sourceUrl=crate['sourceUrl'],
                             legalFiles=notices, fullSourceRetained=not notices,
                             components=crate['components']))
    (output / 'components.json').write_text(json.dumps(retained, indent=2) + '\n')
    (output / 'README.txt').write_text(
        'Notices retained from checksum-pinned Rust crate sources in the recorded lockfiles.\n'
        'This is a conservative superset of target/build/test dependencies, not a claim that every crate is linked.\n'
        'Upstream license expressions and texts remain unchanged. A full verified source archive is retained when no separate notice file exists.\n'
        'Source correspondence and redistribution review for the complete native dependency closure remain independent publication gates.\n')
    files = {str(p.relative_to(output)): digest(p) for p in sorted(output.rglob('*')) if p.is_file()}
    (output / 'manifest.json').write_text(json.dumps(dict(format=1, lockfiles=audit['lockfiles'], files=files), indent=2) + '\n')
    return len(retained)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--audit', required=True, type=Path)
    parser.add_argument('--crates', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    print('Retained crate notice collections:', generate(args.audit, args.crates, args.output))
