#!/usr/bin/env bash
set -euo pipefail

archive_root=$(cd -- "$(dirname -- "$0")" && pwd)
application_source=${1:-"$archive_root"}
if [[ ! -x "$application_source/bin/delos-linux-preview" ]]; then
    printf 'DELOS app bundle not found: %s\n' "$application_source" >&2
    printf 'Usage: %s [path-to-delos-linux-preview-app-bundle]\n' "$0" >&2
    exit 2
fi

install_root="$HOME/.local/opt/delos-linux-preview"
application_file="$HOME/.local/share/applications/delos-linux-preview.desktop"
mkdir -p "$install_root" "$(dirname -- "$application_file")"
cp -a "$application_source/." "$install_root/"
printf '[Desktop Entry]\nType=Application\nName=DELOS Linux Preview\nComment=Native DELOS GameStream client\nExec="%s/bin/delos-linux-preview"\nIcon=%s/lib/delos-linux-preview.png\nTerminal=false\nCategories=Game;Network;\nStartupNotify=true\n' \
    "$install_root" "$install_root" > "$application_file"
chmod 644 "$application_file"
printf 'Installed DELOS Linux Preview under %s\n' "$install_root"
printf 'Launch it from the application menu or run: "%s/bin/delos-linux-preview"\n' "$install_root"
