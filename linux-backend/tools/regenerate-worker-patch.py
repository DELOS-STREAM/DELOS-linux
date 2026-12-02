#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Regenerate focused hooks against pinned upstream plus the protected DELOS patch."""
from pathlib import Path
import difflib
import shutil
import subprocess
import tempfile
import sys
root=Path(__file__).resolve().parents[1]
repo=root.parent
source=root/'build/experimental/source'
original=Path(sys.argv[1]) if len(sys.argv)>1 else repo.parent/'DELOS-android/linux-desktop/native/moonlight-qt'
basepatch=repo/'linux-desktop/native/moonlight-qt-delos-worker.patch'
patch=root/'native/experimental-worker.patch'
names=[line[6:] for line in patch.read_text().splitlines() if line.startswith('--- a/')]
extra=[line[6:] for line in basepatch.read_text().splitlines() if line.startswith('--- a/')]
with tempfile.TemporaryDirectory() as directory:
    base=Path(directory)
    for name in set(names+extra):
        destination=base/name;destination.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(original/name,destination)
    subprocess.run(['patch','--directory='+str(base),'--strip=1','--input='+str(basepatch)],check=True,capture_output=True)
    patch.write_text(''.join(''.join(difflib.unified_diff((base/name).read_text().splitlines(True),(source/name).read_text().splitlines(True),fromfile='a/'+name,tofile='b/'+name)) for name in names))
