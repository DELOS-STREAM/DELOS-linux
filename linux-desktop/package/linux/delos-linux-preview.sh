#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

app_root=$(cd -- "$(dirname -- "$0")/.." && pwd)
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
    -cp "$app_dir/*" \
    com.limelight.desktop.MainKt "$@"
