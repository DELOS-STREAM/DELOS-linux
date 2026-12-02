#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Package a locally committed experimental backend; never installs or publishes."""
import gzip
import hashlib
import io
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import tarfile

ROOT=Path(__file__).resolve().parents[1]
REPO=ROOT.parent
GSON_SOURCE_SHA='29eaca60adf107a057ed292e92eb0b01f2d569e858ecfb0306659841181c298f'
GSON_SHA='57928d6e5a6edeb2abd3770a8f95ba44dce45f3b23b7a9dc2b309c581552a78b'

def run(*argv,**kwargs):
    return subprocess.run(argv,check=True,**kwargs)

def digest(file):
    with file.open('rb') as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()

def archive(destination,source,epoch,prefix):
    if destination.exists():
        raise RuntimeError('Preserve existing artifact: '+str(destination))
    with destination.open('xb') as output:
        with gzip.GzipFile(filename='',mode='wb',fileobj=output,mtime=0) as zipped:
            with tarfile.open(fileobj=zipped,mode='w') as tar:
                for path in [source]+sorted(source.rglob('*')):
                    if '.git' in path.relative_to(source).parts:
                        continue
                    name=prefix if path==source else prefix+'/'+str(path.relative_to(source))
                    info=tar.gettarinfo(str(path),arcname=name)
                    info.uid=info.gid=0;info.uname=info.gname='';info.mtime=epoch
                    if path.is_file():
                        with path.open('rb') as stream: tar.addfile(info,stream)
                    else: tar.addfile(info)
    destination.with_name(destination.name+'.sha256').write_text(digest(destination)+'  '+destination.name+'\n')

def main():
    changes=subprocess.check_output(['git','status','--porcelain','--','linux-backend/src','linux-backend/native','linux-backend/tools'],cwd=REPO,text=True)
    if changes:
        raise RuntimeError('Commit intended backend sources before packaging')
    revision=subprocess.check_output(['git','rev-parse','HEAD'],cwd=REPO,text=True).strip()
    epoch=int(subprocess.check_output(['git','log','-1','--format=%ct'],cwd=REPO,text=True))
    name='delos-backend-experimental-api2-'+revision[:9]+'-x86_64'
    output=ROOT/'build/distributions';output.mkdir(parents=True,exist_ok=True)
    stage=ROOT/'build/packages'/name
    if stage.exists(): raise RuntimeError('Preserve existing package staging: '+str(stage))
    for directory in ('bin','lib','licenses','docs'): (stage/directory).mkdir(parents=True,exist_ok=True)
    gson=ROOT/'build/deps/gson-2.11.0.jar'
    if digest(ROOT/'build/deps/gson-parent-2.11.0.tar.gz')!=GSON_SOURCE_SHA: raise RuntimeError('Unexpected Gson source archive')
    if digest(gson)!=GSON_SHA: raise RuntimeError('Unexpected Gson jar')
    classes=ROOT/'build/package-classes'/revision[:9];classes.mkdir(parents=True,exist_ok=True)
    sources=sorted((ROOT/'src/main/java').rglob('*.java'))
    run('javac','-J-Xmx256m','--release','17','--add-modules','jdk.net','-cp',str(gson),'-d',str(classes),*[str(p) for p in sources])
    run('jar','--create','--file',str(stage/'lib/delos-backend.jar'),'--main-class','org.delos.backend.v2.Client','-C',str(classes),'.')
    shutil.copy2(gson,stage/'lib/gson-2.11.0.jar')
    binary=ROOT/'build/experimental/bin/delos-stream-worker-ipc1'
    shutil.copy2(binary,stage/'bin/delos-stream-worker-ipc1')
    run('strip','--strip-unneeded',str(stage/'bin/delos-stream-worker-ipc1'))
    (stage/'bin/delos-stream-worker-ipc1.sha256').write_text(digest(stage/'bin/delos-stream-worker-ipc1')+'  delos-stream-worker-ipc1\n')
    launcher=stage/'bin/delos-backend'
    launcher.write_text('''#!/usr/bin/env bash
set -euo pipefail
executable=$(readlink -f -- "${BASH_SOURCE[0]}")
app_root=$(cd -- "$(dirname -- "$executable")/.." && pwd)
exec java -Xmx256m --add-modules jdk.net -Ddelos.experimental.worker="$app_root/bin/delos-stream-worker-ipc1" -cp "$app_root/lib/delos-backend.jar:$app_root/lib/gson-2.11.0.jar" org.delos.backend.v2.Client "$@"
''');launcher.chmod(0o755)
    shutil.copy2(REPO/'LICENSE',stage/'licenses/DELOS-GPL-3.0.txt')
    shutil.copy2(ROOT/'build/experimental/source/LICENSE',stage/'licenses/Moonlight-GPL-3.0.txt')
    shutil.copy2(REPO/'app/src/main/assets/licenses/Gson-Apache-2.0.txt',stage/'licenses/Gson-Apache-2.0.txt')
    # Keep all upstream licence/notice files, preserving relative paths without copying binaries.
    upstream=ROOT/'build/experimental/source'
    for path in upstream.rglob('*'):
        if path.is_file() and any(token in path.name.lower() for token in ('license','copying','notice')) and '.git' not in path.relative_to(upstream).parts:
            target=stage/'licenses/upstream'/path.relative_to(upstream);target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(path,target)
    documents=('COMPOSE_INTEGRATION.md','EXPERIMENTAL_INSTALL.md','HD630_BENCHMARK.md','PHASE2_IMPLEMENTATION.md','IPC_V1.md')
    for document in documents:
        body=(REPO/'docs/backend'/document).read_text()
        # Runtime docs retain only links present in the bundle; source-only references stay explicit.
        def link(match):
            label,target=match.groups()
            if '://' in target or target.split('#')[0] in documents or target.startswith('#'): return match.group(0)
            return label+' (source repository: '+target+')'
        body=re.sub(r'\[([^\]]+)\]\(([^)]+)\)',link,body)
        (stage/'docs'/document).write_text(body)
    flags=ROOT/'build/experimental/obj/app/Makefile.Release'
    (stage/'BUILD_FLAGS.txt').write_text(next(line for line in flags.read_text().splitlines() if line.startswith('DEFINES'))+'\n')
    metadata={'api':2,'ipc':1,'revision':revision,'workerBase':'de2467e433821664cdd2224aad8c89a625be1ad9','experimentalWorkerSha256':digest(stage/'bin/delos-stream-worker-ipc1'),'protectedWorkerSha256':'620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27','gsonSha256':GSON_SHA,'physicalAcceptance':False}
    (stage/'BUILD.json').write_text(json.dumps(metadata,indent=2)+'\n')
    with (stage/'DEPENDENCIES.txt').open('w') as stream: run('ldd',str(stage/'bin/delos-stream-worker-ipc1'),stdout=stream)
    source=ROOT/'build/package-sources'/name;source.mkdir(parents=True,exist_ok=False)
    shutil.copytree(ROOT/'src',source/'src');shutil.copytree(ROOT/'native',source/'native',ignore=shutil.ignore_patterns('__pycache__'));shutil.copytree(ROOT/'tools',source/'tools',ignore=shutil.ignore_patterns('__pycache__'))
    shutil.copy2(REPO/'LICENSE',source/'LICENSE');shutil.copytree(stage/'docs',source/'docs')
    shutil.copy2(ROOT/'build/deps/gson-parent-2.11.0.tar.gz',source/'gson-parent-2.11.0.tar.gz')
    (source/'BUILD.json').write_text(json.dumps(metadata,indent=2)+'\n')
    archive(output/(name+'.tar.gz'),stage,epoch,name)
    archive(output/(name+'-backend-source.tar.gz'),source,epoch,name+'-backend-source')
    (upstream/'DELOS_EXPERIMENTAL_SOURCE.json').write_text(json.dumps(metadata,indent=2)+'\n')
    archive(output/(name+'-worker-source.tar.gz'),upstream,epoch,name+'-worker-source')
    arch=ROOT/'build/arch'/name;arch.mkdir(parents=True,exist_ok=False)
    portable=output/(name+'.tar.gz');shutil.copy2(portable,arch/portable.name)
    version='0.2.r'+str(epoch)+'.'+revision[:9]
    pkgbuild=f"""# SPDX-License-Identifier: GPL-3.0-or-later
pkgname=delos-backend-experimental
pkgver={version}
pkgrel=1
pkgdesc='DELOS provisional API 2 experimental native backend; no GUI replacement'
arch=('x86_64')
license=('GPL-3.0-only' 'GPL-3.0-or-later' 'Apache-2.0')
depends=('java-runtime-headless>=17' 'qt6-base' 'qt6-declarative' 'qt6-svg' 'qt6-wayland' 'qt6-shadertools' 'sdl2' 'sdl2_ttf' 'ffmpeg' 'opus' 'alsa-lib' 'libpulse' 'openssl' 'libva' 'libvdpau' 'libplacebo' 'libegl' 'libgles' 'libdrm' 'libx11' 'libxkbcommon' 'wayland' 'libglvnd')
options=('!strip')
source=('{portable.name}')
sha256sums=('{digest(portable)}')
package() {{
 install -dm755 "$pkgdir/opt/delos-backend-experimental" "$pkgdir/usr/bin"
 cp -a --no-preserve=ownership "$srcdir/{name}" "$pkgdir/opt/delos-backend-experimental/"
 ln -s '/opt/delos-backend-experimental/{name}/bin/delos-backend' "$pkgdir/usr/bin/delos-backend-experimental"
 install -Dm644 "$srcdir/{name}/licenses/DELOS-GPL-3.0.txt" "$pkgdir/usr/share/licenses/delos-backend-experimental/LICENSE"
}}
"""
    (arch/'PKGBUILD').write_text(pkgbuild)
    env=os.environ.copy();env['PKGDEST']=str(output);env['SOURCE_DATE_EPOCH']=str(epoch);env['PACKAGER']='DELOS backend experimental'
    with (arch/'makepkg.log').open('w') as log:
        run('makepkg','--nodeps','--noconfirm','--nosign',cwd=arch,env=env,stdout=log,stderr=subprocess.STDOUT)
    packages=list(output.glob('delos-backend-experimental-'+version+'-1-x86_64.pkg.tar.*'))
    if len(packages)!=1:raise RuntimeError('Expected one newly built Arch package')
    packages[0].with_name(packages[0].name+'.sha256').write_text(digest(packages[0])+'  '+packages[0].name+'\n')
    (upstream/'DELOS_EXPERIMENTAL_SOURCE.json').write_text(json.dumps(metadata,indent=2)+'\n')
    print(portable);print(packages[0])

if __name__=='__main__': main()
