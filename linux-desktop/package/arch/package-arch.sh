#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
repo_root=$(cd -- "$script_dir/../../.." && pwd)
# DELOS's one version: Android's versionName (app/build.gradle) and the preview number (linux-desktop/build.gradle.kts)
version_part() { sed -n "s/^ *def $1 = \([0-9]*\).*/\1/p" "$repo_root/app/build.gradle" | head -n1; }
export DELOS_APP_VERSION="$(version_part versionMajor).$(version_part versionMinor).$(version_part versionPatch)"
export DELOS_PREVIEW=$(sed -n 's/^val previewVersion = "\([0-9]*\)"/\1/p' "$repo_root/linux-desktop/build.gradle.kts")
archive=${1:-"$repo_root/linux-desktop/build/distributions/delos-linux-$DELOS_APP_VERSION-preview-$DELOS_PREVIEW-x86_64.tar.gz"}
archive=$(realpath -- "$archive")
checksum_file="$archive.sha256"
if [[ ! -f "$archive" || ! -f "$checksum_file" ]]; then
    printf 'Expected the preview tarball with its .sha256 sidecar. Build it with writeLinuxTarChecksum.\n' >&2
    exit 2
fi
(cd -- "$(dirname -- "$archive")" && sha256sum -c "$(basename -- "$checksum_file")")
archive_sha256=$(sha256sum "$archive" | cut -d ' ' -f1)
build_dir=$(mktemp -d "${TMPDIR:-/tmp}/delos-arch-package.XXXXXX")
trap 'rm -rf -- "$build_dir"' EXIT
cp "$script_dir/PKGBUILD" "$build_dir/PKGBUILD"
package_destination="${DELOS_ARCH_OUTPUT_DIR:-$repo_root/linux-desktop/build/distributions/arch}"
mkdir -p "$package_destination"
DELOS_REPO_ROOT="$repo_root" DELOS_ARCHIVE_PATH="$archive" DELOS_ARCHIVE_SHA256="$archive_sha256" \
    PKGDEST="$package_destination" makepkg --nodeps --noconfirm --dir "$build_dir"
package_file=$(DELOS_REPO_ROOT="$repo_root" DELOS_ARCHIVE_PATH="$archive" DELOS_ARCHIVE_SHA256="$archive_sha256" \
    PKGDEST="$package_destination" makepkg --packagelist --dir "$build_dir")
if [[ -z "$package_file" ]]; then
    printf 'makepkg did not produce the expected Arch package.\n' >&2
    exit 1
fi
(cd -- "$(dirname -- "$package_file")" && sha256sum "$(basename -- "$package_file")" > "$(basename -- "$package_file").sha256")
printf 'Arch package written to %s\n' "$package_destination"
