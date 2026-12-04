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
mkdir -p "$(dirname -- "$install_root")" "$(dirname -- "$application_file")"
# An upgrade installs into a fresh directory and then swaps it in: copying over the old install would leave renamed
# jars behind, and the launcher loads every jar in lib/app.
staging=$(mktemp -d "$install_root.new.XXXXXX")
trap 'rm -rf -- "$staging"' EXIT
cp -a "$application_source/." "$staging/"
if [[ -e "$install_root" ]]; then
    previous="$install_root.old.$$"
    mv -- "$install_root" "$previous"
    mv -- "$staging" "$install_root"
    rm -rf -- "$previous"
else
    mv -- "$staging" "$install_root"
fi
trap - EXIT
chmod 755 "$install_root"
printf '[Desktop Entry]\nType=Application\nName=DELOS Linux Preview\nComment=Native DELOS GameStream client\nExec="%s/bin/delos-linux-preview"\nIcon=%s/lib/delos-linux-preview.png\nTerminal=false\nCategories=Game;Network;\nStartupNotify=true\n' \
    "$install_root" "$install_root" > "$application_file"
chmod 644 "$application_file"
printf 'Installed DELOS Linux Preview under %s\n' "$install_root"
printf 'Launch it from the application menu or run: "%s/bin/delos-linux-preview"\n' "$install_root"
