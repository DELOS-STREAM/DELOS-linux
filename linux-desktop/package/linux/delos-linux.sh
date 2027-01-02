#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

# /usr/bin and user-local launchers are symlinks into the application image.
# Resolve the launcher itself before looking for the adjacent bundled runtime.
launcher=$(realpath -e -- "$0")
app_root=$(cd -- "$(dirname -- "$launcher")/.." && pwd)
app_dir="$app_root/lib/app"
java="$app_root/lib/runtime/bin/java"
if [[ ! -x "$java" || ! -d "$app_dir" ]]; then
    printf 'DELOS bundled runtime is incomplete under %s\n' "$app_root" >&2
    exit 127
fi

# gamescope (the Steam Deck's Game Mode) is no reparenting window manager, and Java's X11 toolkit then places its windows and
# input focus wrongly unless told so; the pad and keys only reach a focused DELOS window.
if [[ -n "${GAMESCOPE_WAYLAND_DISPLAY:-}" || "${XDG_CURRENT_DESKTOP:-}" == gamescope ]]; then
    export _JAVA_AWT_WM_NONREPARENTING=1
fi

# @APP_VERSION@ is DELOS's version, written in when the package is built (linux-desktop/build.gradle.kts)
exec "$java" \
    -Djpackage.app-version=@APP_VERSION@ \
    -Dcompose.application.resources.dir="$app_dir/resources" \
    -Dcompose.application.configure.swing.globals=true \
    -Dskiko.library.path="$app_dir" \
    -Xmx768m \
    -XX:+ExplicitGCInvokesConcurrent \
    --add-exports=java.desktop/sun.awt=ALL-UNNAMED \
    --add-exports=java.desktop/sun.awt.X11=ALL-UNNAMED \
    -cp "$app_dir/*" \
    com.limelight.desktop.MainKt "$@"
