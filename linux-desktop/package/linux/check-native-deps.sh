#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Checks that this system's dynamic linker finds every library the DELOS native libraries need (DELOS-STREAM/DELOS-linux#18).
# DELOS carries its natives in the application JAR and unpacks them at start; a library this system lacks (a newer OpenSSL or
# FFmpeg than the system has) stops streaming and the controllers. Run it on the target system itself: on a Steam Deck in
# Desktop Mode's terminal, never inside a distrobox container (the container's libraries are not the system's).
#
# Usage: check-native-deps.sh [APP_DIRECTORY | PORTABLE_ARCHIVE]
#   Default: the installed app beside this script (bin/../), else ~/.local/opt/delos-linux-preview.
# Exit status: 0 every dependency was found, 1 a dependency is missing (listed), 2 usage or unreadable package.
set -euo pipefail

source=${1:-}
if [[ -z $source ]]; then
    here=$(cd -- "$(dirname -- "$0")" && pwd)
    for candidate in "$here/.." "$here" "$HOME/.local/opt/delos-linux-preview"; do
        if compgen -G "$candidate/lib/app/*.jar" >/dev/null; then source=$candidate; break; fi
    done
fi
[[ -n $source && -e $source ]] || { printf 'Usage: %s [APP_DIRECTORY | PORTABLE_ARCHIVE]\n' "$0" >&2; exit 2; }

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

# The natives as DELOS unpacks them: every file of native/linux-x86_64/ in one directory, so their $ORIGIN run path resolves
natives="$work/native"
mkdir "$natives"
python3 - "$natives" "$app"/lib/app/*.jar <<'PY'
import os, sys, zipfile
target = sys.argv[1]
for jar in sys.argv[2:]:
    with zipfile.ZipFile(jar) as archive:
        for member in archive.namelist():
            if member.startswith('native/linux-x86_64/') and member.endswith('.so'):
                with archive.open(member) as source, open(os.path.join(target, os.path.basename(member)), 'wb') as out:
                    out.write(source.read())
PY
shopt -s nullglob
libraries=("$natives"/*.so)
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
    if [[ -n $absent ]]; then
        printf 'FAIL: %s needs %s, which this system does not have\n' "$name" "$absent"
        missing=1
    else
        printf 'ok: %s\n' "$name"
    fi
done
if (( missing )); then
    printf 'This DELOS package was built for a different system: on SteamOS use the SteamOS build or the Flatpak, on Arch or CachyOS the Arch package, elsewhere the Flatpak.\n'
    exit 1
fi
printf 'PASS: every DELOS native library finds its dependencies on this system\n'
