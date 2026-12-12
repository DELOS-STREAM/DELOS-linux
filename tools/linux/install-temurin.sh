#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Unpacks a pinned Eclipse Temurin JDK for the Linux release workflow (.github/workflows/linux-release.yml), after checking its
# SHA-256. Temurin is built for glibc 2.17, so it runs in Steam Runtime's sniper SDK and on Arch alike.
# Usage: install-temurin.sh 17|25 DESTINATION
set -euo pipefail

case ${1:-} in
    17) url=https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz
        sha256=0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4 ;;
    25) url=https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
        sha256=760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0 ;;
    *) printf 'Usage: %s 17|25 DESTINATION\n' "$0" >&2; exit 2 ;;
esac
destination=${2:?Usage: install-temurin.sh 17|25 DESTINATION}
archive=$(mktemp "${TMPDIR:-/tmp}/temurin.XXXXXX")
trap 'rm -f -- "$archive"' EXIT
curl -fsSL --retry 3 -o "$archive" "$url"
printf '%s  %s\n' "$sha256" "$archive" | sha256sum -c --quiet -
mkdir -p "$destination"
tar -xzf "$archive" -C "$destination" --strip-components=1
"$destination/bin/java" -version
