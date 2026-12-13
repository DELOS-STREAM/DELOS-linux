#!/usr/bin/env bash
set -euo pipefail

# Usage: install-user.sh [--add-to-steam] [path-to-delos-linux-preview-app-bundle]
# --add-to-steam adds DELOS to Steam as a non-Steam game (for Game Mode); asked when run in a terminal.
add_to_steam=ask
if [[ ${1:-} == --add-to-steam ]]; then
    add_to_steam=yes
    shift
fi
archive_root=$(cd -- "$(dirname -- "$0")" && pwd)
application_source=${1:-"$archive_root"}
if [[ ! -x "$application_source/bin/delos-linux-preview" ]]; then
    printf 'DELOS app bundle not found: %s\n' "$application_source" >&2
    printf 'Usage: %s [--add-to-steam] [path-to-delos-linux-preview-app-bundle]\n' "$0" >&2
    exit 2
fi

install_root="$HOME/.local/opt/delos-linux-preview"
applications_dir="$HOME/.local/share/applications"
application_file="$applications_dir/delos-linux-preview.desktop"
mkdir -p "$(dirname -- "$install_root")" "$applications_dir"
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
# %u: an art:// link (the PC's "pair" link, a game's launch link) opens in DELOS; a running DELOS gets it and comes to the front
printf '[Desktop Entry]\nType=Application\nName=DELOS\nComment=Stream games from your PC\nExec="%s/bin/delos-linux-preview" %%u\nIcon=%s/lib/delos-linux-preview.png\nTerminal=false\nCategories=Game;Network;\nMimeType=x-scheme-handler/art;\nStartupNotify=true\n' \
    "$install_root" "$install_root" > "$application_file"
chmod 644 "$application_file"
# DELOS is the handler of art:// links
if command -v xdg-mime >/dev/null 2>&1; then
    xdg-mime default delos-linux-preview.desktop x-scheme-handler/art || true
fi
if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database "$applications_dir" >/dev/null 2>&1 || true
fi
printf 'Installed DELOS under %s\n' "$install_root"
printf 'Launch it from the application menu or run: "%s/bin/delos-linux-preview"\n' "$install_root"
# A package built for another system lacks libraries here (DELOS-STREAM/DELOS-linux#18): say so now, not at the first stream
if [[ -f "$archive_root/check-native-deps.sh" ]] && ! bash "$archive_root/check-native-deps.sh" "$install_root"; then
    printf 'Warning: with this package DELOS cannot stream or read controllers on this system.\n' >&2
fi

# A wired Razer Kishi V3 Pro / Pro XL vibrates once its device rule gives the user its haptics interface (root needed once;
# delos-installer.sh offers it)
kishi_rule="$archive_root/70-delos-razer-kishi.rules"
if [[ -f $kishi_rule && ! -f /etc/udev/rules.d/70-delos-razer-kishi.rules && ! -f /usr/lib/udev/rules.d/70-delos-razer-kishi.rules ]]; then
    printf 'For a Razer Kishi V3 Pro or Pro XL to vibrate in DELOS, install its device rule once:\n'
    printf '  sudo install -Dm644 "%s" /etc/udev/rules.d/70-delos-razer-kishi.rules && sudo udevadm control --reload-rules && sudo udevadm trigger --action=add --subsystem-match=hidraw\n' "$kishi_rule"
fi

# Optional: DELOS in Steam (Game Mode on the Steam Deck lists only Steam's games). Steam's own window adds it.
if command -v steam >/dev/null 2>&1; then
    if [[ $add_to_steam == ask && -t 0 ]]; then
        read -r -p 'Add DELOS to Steam (for Game Mode)? [y/N] ' answer
        [[ $answer == [yY]* ]] && add_to_steam=yes
    fi
    if [[ $add_to_steam == yes ]]; then
        # SteamOS's own tool where it exists, else the same request it makes: Steam adds the desktop entry as a non-Steam game
        if command -v steamos-add-to-steam >/dev/null 2>&1; then
            steamos-add-to-steam "$application_file"
        else
            touch /tmp/addnonsteamgamefile
            steam "steam://addnonsteamgame/$(python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1], safe=""))' "$application_file")" >/dev/null 2>&1 &
        fi
        printf 'DELOS was handed to Steam; it shows in the library as a non-Steam game.\n'
    fi
elif [[ $add_to_steam == yes ]]; then
    printf 'Steam is not installed; DELOS was not added to it.\n' >&2
fi
