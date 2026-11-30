#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
desktop_dir=$(cd -- "$script_dir/.." && pwd)
repo_root=$(cd -- "$desktop_dir/.." && pwd)
source_tree=${1:-"$script_dir/moonlight-qt"}
patch_file=${2:-"$script_dir/moonlight-qt-delos-worker.patch"}
build_root=${3:-"$desktop_dir/build/native-build/moonlight-worker"}
output_binary=${4:-"$desktop_dir/build/native/delos-stream-worker"}

case "$build_root" in
    "$desktop_dir"/build/*) ;;
    *) printf 'Refusing to use a Moonlight worker build directory outside linux-desktop/build: %s\n' "$build_root" >&2; exit 2 ;;
esac
case "$output_binary" in
    "$desktop_dir"/build/*) ;;
    *) printf 'Refusing to write the Moonlight worker outside linux-desktop/build: %s\n' "$output_binary" >&2; exit 2 ;;
esac
[[ -f "$source_tree/moonlight-qt.pro" && -f "$patch_file" ]] || {
    printf 'Moonlight Qt source or DELOS worker patch is missing. Initialise the pinned submodule first.\n' >&2
    exit 2
}
command -v qmake6 >/dev/null || { printf 'qmake6 is required to build the bundled streaming worker.\n' >&2; exit 2; }
command -v make >/dev/null || { printf 'make is required to build the bundled streaming worker.\n' >&2; exit 2; }

mkdir -p -- "$build_root" "$(dirname -- "$output_binary")"
scratch=$(mktemp -d "$build_root/work.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
mkdir -p "$scratch/source" "$scratch/build"
tar -C "$source_tree" --exclude=.git -cf - . | tar -C "$scratch/source" -xf -
patch --directory="$scratch/source" --strip=1 --input="$patch_file"

printf 'Configuring Moonlight Qt 6.2.0 DELOS worker from pinned source...\n'
(cd "$scratch/build" && qmake6 CONFIG+=release CONFIG+=disable-prebuilts "$scratch/source/moonlight-qt.pro")
printf 'Building Moonlight Qt worker with at most two jobs...\n'
make -C "$scratch/build" -j2 release

worker=$(find "$scratch/build" -type f -name moonlight -perm /111 -print -quit)
[[ -n "$worker" ]] || { printf 'Moonlight Qt build completed without producing an executable.\n' >&2; exit 1; }
install -m 0755 -- "$worker" "$output_binary"
printf 'Built DELOS streaming worker: %s\n' "$output_binary"
