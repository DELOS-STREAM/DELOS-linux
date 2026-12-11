#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build Preview 39's two source replacements, in a new directory, without installing.

Inputs: zstd-1.6.0.tar.zst and gcc.source.tar from the matching source assets.
Requires C/C++/Fortran GCC 16, CMake, make, bsdtar and development headers for
zlib, liblzma and LZ4. Never installs tools or modifies system configuration.
An extracted GCC Fortran package may be supplied with --fortran-prefix.
"""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess

INPUTS = {
    'zstd-1.6.0.tar.zst': '2ca30d45c7a61f255e17024373f7fe75b6403b2ade6b21220c1472964d8a466a',
    'gcc.source.tar': '5c07f5e672f9cad47015ee1d7dd36368e659dc8fadbc5e01b3fcaebc4f690d9f',
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('sources', type=Path)
    parser.add_argument('work', type=Path)
    parser.add_argument('--fortran-prefix', type=Path)
    args = parser.parse_args()
    sources = args.sources.resolve(strict=True)
    work = args.work.resolve()
    for name, expected in INPUTS.items():
        with (sources / name).open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != expected:
                raise ValueError('Source checksum mismatch: ' + name)
    work.mkdir(exist_ok=False, parents=True)
    flags = ('-O3 -march=x86-64-v3 -mtune=generic -fstack-protector-strong '
             '-fstack-clash-protection -fcf-protection=full -D_FORTIFY_SOURCE=3 '
             '-fno-semantic-interposition -ffile-prefix-map=' + str(work) + '=./delos-native-sources')
    env = dict(os.environ, SOURCE_DATE_EPOCH='1796631066', LC_ALL='C', TZ='UTC',
               OMP_NUM_THREADS='2', CFLAGS=flags, CXXFLAGS=flags, FCFLAGS=flags,
               LDFLAGS='-Wl,-O1,--as-needed,-z,relro,-z,now')
    fortran = os.environ.get('GFORTRAN', 'gfortran')
    if args.fortran_prefix:
        prefix = args.fortran_prefix.resolve(strict=True)
        # Private f951 and the existing host linker plugin are both required.
        fortran = (str(prefix / 'bin/gfortran') + ' -B' + str(prefix / 'lib/gcc/x86_64-pc-linux-gnu/16')
                   + '/ -B/usr/lib/gcc/x86_64-pc-linux-gnu/16/ -L' + str(prefix / 'lib'))
        env['LD_LIBRARY_PATH'] = str(prefix / 'lib')
    env.update(FC=fortran, GFORTRAN=fortran)
    for component, archive in [('zstd', 'zstd-1.6.0.tar.zst'), ('libgomp', 'gcc.source.tar')]:
        directory = work / component
        source = directory / 'source'
        source.mkdir(parents=True)
        build = directory / 'build'
        stage = directory / 'stage'
        def run(*argv, cwd=directory, extra=None):
            subprocess.run(list(map(str, argv)), cwd=cwd, env=dict(env, **(extra or {})), check=True)
        run('bsdtar', '-xf', sources / archive, '-C', source)
        if component == 'zstd':
            run('cmake', '-S', source / 'zstd-1.6.0/build/cmake', '-B', build,
                '-DCMAKE_BUILD_TYPE=Release', '-DCMAKE_INSTALL_PREFIX=/usr', '-DCMAKE_INSTALL_LIBDIR=lib',
                '-DZSTD_BUILD_SHARED=ON', '-DZSTD_BUILD_STATIC=ON', '-DZSTD_BUILD_PROGRAMS=ON',
                '-DZSTD_BUILD_TESTS=ON', '-DZSTD_ZLIB_SUPPORT=ON', '-DZSTD_LZMA_SUPPORT=ON', '-DZSTD_LZ4_SUPPORT=ON')
            run('cmake', '--build', build, '--parallel', '2')
            run('ctest', '--test-dir', build, '--output-on-failure', '--parallel', '1')
            run('cmake', '--install', build, extra={'DESTDIR': str(stage)})
        else:
            build.mkdir()
            run(source / 'libgomp/configure', '--prefix=/usr', '--libdir=/usr/lib', '--disable-multilib',
                '--enable-shared', '--disable-static', '--disable-maintainer-mode', cwd=build)
            run('make', '-j2', cwd=build)
            run('make', 'DESTDIR=' + str(stage), 'install', cwd=build)


if __name__ == '__main__':
    main()
