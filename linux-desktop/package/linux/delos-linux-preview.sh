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

exec "$java" \
    -Djpackage.app-version=1.3.3 \
    -Dcompose.application.resources.dir="$app_dir/resources" \
    -Dcompose.application.configure.swing.globals=true \
    -Dskiko.library.path="$app_dir" \
    -Xmx768m \
    --add-exports=java.desktop/sun.awt=ALL-UNNAMED \
    --add-exports=java.desktop/sun.awt.X11=ALL-UNNAMED \
    -cp "$app_dir/*" \
    com.limelight.desktop.MainKt "$@"
