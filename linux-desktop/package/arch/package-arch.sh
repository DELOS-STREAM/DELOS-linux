#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
repo_root=$(cd -- "$script_dir/../../.." && pwd)
archive=${1:-"$repo_root/linux-desktop/build/distributions/delos-linux-1.3.3-preview-26-x86_64.tar.gz"}
archive=$(realpath -- "$archive")
checksum_file="$archive.sha256"
source_archive="$repo_root/linux-desktop/build/distributions/moonlight-qt-v6.2.0-delos-worker-source-preview-26.tar.gz"
source_checksum_file="$source_archive.sha256"
if [[ ! -f "$archive" || ! -f "$checksum_file" || ! -f "$source_archive" || ! -f "$source_checksum_file" ]]; then
    printf 'Expected the preview tarball and worker source archive with .sha256 sidecars. Build them with writeLinuxTarChecksum.\n' >&2
    exit 2
fi
(cd -- "$(dirname -- "$archive")" && sha256sum -c "$(basename -- "$checksum_file")")
(cd -- "$(dirname -- "$source_archive")" && sha256sum -c "$(basename -- "$source_checksum_file")")
archive_sha256=$(sha256sum "$archive" | cut -d ' ' -f1)
source_archive_sha256=$(sha256sum "$source_archive" | cut -d ' ' -f1)
build_dir=$(mktemp -d "${TMPDIR:-/tmp}/delos-arch-package.XXXXXX")
trap 'rm -rf -- "$build_dir"' EXIT
cp "$script_dir/PKGBUILD" "$build_dir/PKGBUILD"
package_destination="$repo_root/linux-desktop/build/distributions/arch"
mkdir -p "$package_destination"
DELOS_REPO_ROOT="$repo_root" DELOS_ARCHIVE_PATH="$archive" DELOS_ARCHIVE_SHA256="$archive_sha256" \
    DELOS_MOONLIGHT_SOURCE_ARCHIVE_PATH="$source_archive" DELOS_MOONLIGHT_SOURCE_ARCHIVE_SHA256="$source_archive_sha256" PKGDEST="$package_destination" \
    makepkg --force --nodeps --noconfirm --dir "$build_dir"
package_file=$(DELOS_REPO_ROOT="$repo_root" DELOS_ARCHIVE_PATH="$archive" DELOS_ARCHIVE_SHA256="$archive_sha256" \
    DELOS_MOONLIGHT_SOURCE_ARCHIVE_PATH="$source_archive" DELOS_MOONLIGHT_SOURCE_ARCHIVE_SHA256="$source_archive_sha256" PKGDEST="$package_destination" \
    makepkg --packagelist --dir "$build_dir")
if [[ -z "$package_file" ]]; then
    printf 'makepkg did not produce the expected Arch package.\n' >&2
    exit 1
fi
(cd -- "$(dirname -- "$package_file")" && sha256sum "$(basename -- "$package_file")" > "$(basename -- "$package_file").sha256")
printf 'Arch package written to %s\n' "$package_destination"
