#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

archive=${1:?Usage: smoke-packaged-runtime.sh PORTABLE_OR_ARCH_ARCHIVE}
work=$(mktemp -d "${TMPDIR:-/tmp}/delos-runtime-smoke.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
# Inspect the delivered archive, including development helpers copied beside the app.
tar -tf "$archive" > "$work/members"
if grep -Eq '(^|/)__pycache__(/|$)|\.py[co]$' "$work/members"; then
    printf 'Privacy failure: packaged Python caches retain local build paths\n' >&2
    exit 1
fi
printf 'PASS: packaged archive excludes Python build caches\n'
tar -xf "$archive" -C "$work"
if [[ -d "$work/opt/delos-linux-preview" ]]; then
    app_root="$work/opt/delos-linux-preview"
    [[ $(readlink "$work/usr/bin/delos-linux-preview") == /opt/delos-linux-preview/bin/delos-linux-preview ]]
else
    app_root=$(find "$work" -mindepth 1 -maxdepth 1 -type d -print -quit)
fi
[[ -n "$app_root" ]] || { printf 'Archive has no application directory\n' >&2; exit 1; }

runtime="$app_root/lib/runtime"
launcher="$app_root/bin/delos-linux-preview"
for executable in \
    "$launcher" \
    "$runtime/bin/java" \
    "$runtime/lib/jspawnhelper" \
    "$runtime/lib/jexec"; do
    [[ -x "$executable" ]] || {
        printf 'Required packaged executable is not executable: %s (mode %s)\n' \
            "$executable" "$(stat -c '%a' "$executable" 2>/dev/null || printf missing)" >&2
        exit 1
    }
done

printf '[runtime smoke] executable files in bundled Java runtime:\n'
find "$runtime" -type f -perm /111 -printf '%m %P\n' | sort
output=$("$launcher" --process-builder-smoke 2>&1)
printf '%s\n' "$output"
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$output"
if grep -Eq 'pure virtual method called|terminate called without an active exception' <<<"$output"; then
    printf 'Bundled runtime emitted a launcher teardown abort diagnostic\n' >&2
    exit 1
fi
export XDG_STATE_HOME="$work/state"
export XDG_CACHE_HOME="$work/cache"
export XDG_CONFIG_HOME="$work/config"
root_diagnostics="$app_root/delos-linux-diagnostics.sh"
root_output=$("$root_diagnostics" --process-builder-smoke 2>&1)
grep -Fq "application=$launcher" <<<"$root_output"
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$root_output"
cp "$root_diagnostics" "$app_root/bin/delos-linux-diagnostics"
bin_output=$("$app_root/bin/delos-linux-diagnostics" --process-builder-smoke 2>&1)
grep -Fq "application=$launcher" <<<"$bin_output"
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$bin_output"
if grep -Fq '/bin/bin/delos-linux-preview' <<<"$root_output$bin_output"; then
    printf 'Diagnostic launcher resolved an invalid bin/bin path\n' >&2
    exit 1
fi
printf 'PASS: packaged Java executable modes and ProcessBuilder child launch verified\n'
printf 'PASS: app-image-root and installed-bin diagnostic launchers resolved correctly\n'

# The PSN sign-in window (LinuxPsSignIn, DELOS-STREAM/DELOS-linux#37): OpenJFX's natives beside its JARs and the runtime modules
# its web view needs
for library in libjfxwebkit.so libglassgtk3.so libprism_es2.so libjfxmedia.so; do
    [[ -f "$app_root/lib/app/$library" ]] || { printf 'The PSN sign-in window lacks %s beside the JARs\n' "$library" >&2; exit 1; }
done
modules=$("$runtime/bin/java" --list-modules)
for module in java.net.http jdk.jsobject jdk.xml.dom; do
    grep -q "^$module@" <<<"$modules" || { printf 'The bundled runtime lacks %s for the PSN sign-in window\n' "$module" >&2; exit 1; }
done
printf 'PASS: the PSN sign-in window has its OpenJFX natives and runtime modules\n'

# Mirror the Arch /usr/bin link without installing or touching the host's /usr.
mkdir -p "$work/links/usr/bin"
ln -s "$launcher" "$work/links/usr/bin/delos-linux-preview"
linked_output=$("$work/links/usr/bin/delos-linux-preview" --process-builder-smoke 2>&1)
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$linked_output"
ln -s "$app_root/bin/delos-linux-diagnostics" "$work/links/usr/bin/delos-linux-diagnostics"
linked_diagnostics=$("$work/links/usr/bin/delos-linux-diagnostics" --process-builder-smoke 2>&1)
grep -Fq "application=$launcher" <<<"$linked_diagnostics"
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$linked_diagnostics"
printf 'PASS: usr/bin launcher and diagnostics symlinks resolved the bundled runtime\n'
path_output=$(cd / && PATH="$work/links/usr/bin:$PATH" delos-linux-preview --process-builder-smoke 2>&1)
grep -Fq 'PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully' <<<"$path_output"
# Every native library finds its dependencies on this system (DELOS-STREAM/DELOS-linux#18): run on the target (SteamOS for the
# SteamOS build), it fails on any `ldd` "not found"
bash "$(dirname -- "$0")/check-native-deps.sh" "$app_root"
native_output=$(SDL_VIDEODRIVER=dummy "$launcher" --bundle-smoke 2>&1)
printf '%s\n' "$native_output"
grep -Fq 'PASS: packaged JNI bridge loaded its adjacent Moonlight core' <<<"$native_output"
