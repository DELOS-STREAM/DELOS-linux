#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

archive=${1:?Usage: smoke-packaged-runtime.sh PREVIEW_TARBALL}
work=$(mktemp -d "${TMPDIR:-/tmp}/delos-runtime-smoke.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
tar -xzf "$archive" -C "$work"
app_root=$(find "$work" -mindepth 1 -maxdepth 1 -type d -print -quit)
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
