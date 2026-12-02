#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
[[ ${1:-} == --approved-experimental-worker-build ]] || { echo 'Explicit experimental-worker rebuild approval required.' >&2; exit 2; }
root=$(cd -- "$(dirname -- "$0")/.." && pwd)
repo=$(cd -- "$root/.." && pwd)
upstream=${2:-"$repo/../DELOS-android/linux-desktop/native/moonlight-qt"}
build="$root/build/experimental"
mkdir -p "$build"
exec 9>"$build/build.lock"
flock -n 9 || { echo 'Experimental build already active.' >&2; exit 75; }
[[ $(git -C "$upstream" rev-parse HEAD) == de2467e433821664cdd2224aad8c89a625be1ad9 ]] || { echo 'Unexpected Moonlight source revision.' >&2; exit 2; }
[[ -z $(git -C "$upstream" status --porcelain) ]] || { echo 'Upstream source has local changes; refusing to copy.' >&2; exit 2; }
if [[ ! -f "$build/source/moonlight-qt.pro" ]]; then
 mkdir -p "$build/source"
 tar -C "$upstream" --exclude=.git -cf - . | tar -C "$build/source" -xf -
 patch --directory="$build/source" --strip=1 --input="$repo/linux-desktop/native/moonlight-qt-delos-worker.patch"
 patch --directory="$build/source" --strip=1 --input="$root/native/experimental-worker.patch"
else
 patch --directory="$build/source" --strip=1 --reverse --dry-run --input="$root/native/experimental-worker.patch" > "$build/patch-verification.log"
fi
for file in delosipc.cpp delosipc.h; do
 if ! cmp -s "$root/native/$file" "$build/source/app/$file"; then cp "$root/native/$file" "$build/source/app/$file"; fi
done
mkdir -p "$build/obj" "$build/bin" "$build/logs"
if [[ ! -f "$build/obj/Makefile" ]]; then (cd "$build/obj" && qmake6 CONFIG+=release CONFIG+=disable-prebuilts "$build/source/moonlight-qt.pro"); fi
make -C "$build/obj" -j1 release > "$build/logs/build-script.log" 2>&1
install -m 0755 "$build/obj/app/moonlight" "$build/bin/delos-stream-worker-ipc1"
(cd "$build/bin" && sha256sum delos-stream-worker-ipc1 > delos-stream-worker-ipc1.sha256)
cat "$build/bin/delos-stream-worker-ipc1.sha256"
