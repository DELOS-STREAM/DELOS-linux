#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Checks that this system's dynamic linker finds every library the DELOS native libraries need (DELOS-STREAM/DELOS-linux#18).
# DELOS carries its natives in the application JAR and unpacks them at start; a library this system lacks (a newer OpenSSL or
# FFmpeg than the system has) stops streaming and the controllers. Run it on the target system itself: on a Steam Deck in
# Desktop Mode's terminal, never inside a distrobox container (the container's libraries are not the system's).
#
# Usage: check-native-deps.sh [--host-library SONAME]... [APP_DIRECTORY | PORTABLE_ARCHIVE]
#   Default: the installed app beside this script (bin/../), else ~/.local/opt/delos-linux-preview.
#   --host-library: a library the target system brings although this one lacks it (the release check in Steam Runtime's
#   platform image, which takes the graphics driver stack from the host): reported, not a failure.
# Exit status: 0 every dependency was found, 1 a dependency is missing (listed), 2 usage or unreadable package.
set -euo pipefail

usage() { printf 'Usage: %s [--host-library SONAME]... [APP_DIRECTORY | PORTABLE_ARCHIVE]\n' "$0" >&2; exit 2; }
host_libraries=()
while [[ ${1:-} == --host-library ]]; do
    [[ -n ${2:-} ]] || usage
    host_libraries+=("$2")
    shift 2
done
source=${1:-}
if [[ -z $source ]]; then
    here=$(cd -- "$(dirname -- "$0")" && pwd)
    for candidate in "$here/.." "$here" "$HOME/.local/opt/delos-linux-preview"; do
        if compgen -G "$candidate/lib/app/*.jar" >/dev/null; then source=$candidate; break; fi
    done
fi
[[ -n $source && -e $source ]] || usage

work=$(mktemp -d "${TMPDIR:-/tmp}/delos-native-deps.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
app=$source
if [[ -f $source ]]; then
    mkdir "$work/archive"
    tar -xf "$source" -C "$work/archive"
    app=$(find "$work/archive" -path '*/lib/app' -type d -print -quit)
    app=${app%/lib/app}
fi
compgen -G "$app/lib/app/*.jar" >/dev/null || { printf 'No DELOS application JARs under %s/lib/app\n' "$app" >&2; exit 2; }

# The natives as DELOS unpacks them: every library of native/linux-x86_64/ (its own and a portable release's bundled
# OpenSSL and FFmpeg) in one directory, so their $ORIGIN run path resolves
natives="$work/native"
mkdir "$natives"
python3 - "$natives" "$app"/lib/app/*.jar <<'PY'
import os, re, sys, zipfile
target = sys.argv[1]
for jar in sys.argv[2:]:
    with zipfile.ZipFile(jar) as archive:
        for member in archive.namelist():
            if member.startswith('native/linux-x86_64/') and re.search(r'\.so(\.[0-9]+)*$', member):
                with archive.open(member) as source, open(os.path.join(target, os.path.basename(member)), 'wb') as out:
                    out.write(source.read())
PY
shopt -s nullglob
libraries=("$natives"/*.so "$natives"/*.so.*)
(( ${#libraries[@]} > 0 )) || { printf 'The application JARs carry no native libraries\n' >&2; exit 2; }

missing=0
for library in "${libraries[@]}"; do
    name=$(basename -- "$library")
    if ! report=$(env -u LD_LIBRARY_PATH -u LD_PRELOAD ldd "$library" 2>&1); then
        printf 'FAIL: %s: ldd could not read it: %s\n' "$name" "$report"
        missing=1
        continue
    fi
    absent=$(awk '/=> not found/ { print $1 }' <<<"$report" | sort -u | paste -sd ' ' -)
    host=()
    lacking=()
    for dependency in $absent; do
        if [[ " ${host_libraries[*]} " == *" $dependency "* ]]; then host+=("$dependency"); else lacking+=("$dependency"); fi
    done
    if (( ${#lacking[@]} > 0 )); then
        printf 'FAIL: %s needs %s, which this system does not have\n' "$name" "${lacking[*]}"
        missing=1
    elif (( ${#host[@]} > 0 )); then
        printf 'ok: %s (%s from the host)\n' "$name" "${host[*]}"
    else
        printf 'ok: %s\n' "$name"
    fi
done
if (( missing )); then
    printf 'This DELOS package does not fit this system: install DELOS with the DELOS installer, which picks the package for it, or use the Flatpak.\n'
    exit 1
fi
printf 'PASS: every DELOS native library finds its dependencies on this system\n'
