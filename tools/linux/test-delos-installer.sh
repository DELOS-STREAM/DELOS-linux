#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of linux-desktop/package/linux/delos-installer.sh: the system detection, the options and the Steam shortcut file
# (shortcuts.vdf). No network, no Steam, no installation. Usage: bash tools/linux/test-delos-installer.sh
set -uo pipefail

installer="$(cd -- "$(dirname -- "$0")/../.." && pwd)/linux-desktop/package/linux/delos-installer.sh"
fixtures=$(mktemp -d "${TMPDIR:-/tmp}/delos-installer-test.XXXXXX")
trap 'rm -rf -- "$fixtures"' EXIT
failures=0
checks=0

expect() { # NAME EXPECTED ACTUAL
    checks=$((checks + 1))
    if [[ $2 != "$3" ]]; then
        printf 'FAIL: %s: expected [%s], got [%s]\n' "$1" "$2" "$3"
        failures=$((failures + 1))
    fi
}

# Each case in a fresh shell: parse_args exits on a usage error
installer_shell() { DELOS_INSTALLER_NO_MAIN=1 bash -c 'set -euo pipefail; source "$0"; '"$1" "$installer" 2>/dev/null; }

# --- System detection --------------------------------------------------------------------------------------------------
os_release() { printf '%s\n' "${@:2}" > "$fixtures/$1"; printf '%s' "$fixtures/$1"; }
detect() { installer_shell "detect_system '$1'"; }

expect "SteamOS (ID_LIKE=arch)" steamos "$(detect "$(os_release steamos 'NAME="SteamOS"' 'ID=steamos' 'ID_LIKE=arch' 'VARIANT_ID=steamdeck')")"
expect "Arch" arch "$(detect "$(os_release arch 'NAME="Arch Linux"' 'ID=arch')")"
expect "CachyOS" arch "$(detect "$(os_release cachyos 'NAME="CachyOS Linux"' 'ID=cachyos' 'ID_LIKE=arch')")"
expect "EndeavourOS (quoted ID_LIKE)" arch "$(detect "$(os_release endeavouros 'ID=endeavouros' 'ID_LIKE="arch"')")"
expect "Manjaro" arch "$(detect "$(os_release manjaro 'ID=manjaro' "ID_LIKE='arch'")")"
expect "Ubuntu" other "$(detect "$(os_release ubuntu 'ID=ubuntu' 'ID_LIKE=debian')")"
expect "Fedora" other "$(detect "$(os_release fedora 'ID=fedora')")"
expect "Bazzite" other "$(detect "$(os_release bazzite 'ID=bazzite' 'ID_LIKE="fedora"')")"
expect "arch only as part of a word" other "$(detect "$(os_release archlike 'ID=foo' 'ID_LIKE="archer debian"')")"
expect "no os-release" other "$(detect "$fixtures/missing")"
expect "PRETTY_NAME" "SteamOS 3.9" "$(installer_shell "os_field '$(os_release pretty 'ID=steamos' 'PRETTY_NAME="SteamOS 3.9"')' PRETTY_NAME")"

# --- Options -----------------------------------------------------------------------------------------------------------
state() { installer_shell "parse_args $1; printf '%s ' \"\$action\" \"\$mode\" \"\$steam\" \"\$release\" \"\$from\" \"\$ui\" \"\$interactive\" \"\$launch\""; }
status() { installer_shell "parse_args $1" >/dev/null; printf '%s' "$?"; }

expect "defaults ask everything" "install ask ask   auto 1 ask " "$(state '')"
expect "--yes answers everything" "install auto no   auto 0 no " "$(state '--yes')"
expect "--yes keeps explicit choices" "install flatpak yes   auto 0 yes " "$(state '--yes --flatpak --steam --launch')"
expect "--mode VALUE" "install pacman ask   auto 1 ask " "$(state '--mode pacman')"
expect "--mode=VALUE" "install portable ask   auto 1 ask " "$(state '--mode=portable')"
expect "--release and --from" "install ask no preview-40 /tmp/x auto 1 ask " "$(state '--release preview-40 --from /tmp/x --no-steam')"
expect "--uninstall" "uninstall ask ask   auto 1 ask " "$(state '--uninstall')"
expect "--ui terminal" "install ask ask   terminal 1 ask " "$(state '--ui terminal')"
expect "--help" "help ask ask   auto 1 ask " "$(state '--help')"
expect "unknown option" 2 "$(status '--frobnicate')"
expect "unknown mode" 2 "$(status '--mode snap')"
expect "unknown dialog program" 2 "$(status '--ui qt')"
expect "--release needs a value" 2 "$(status '--release')"
expect "--release takes no option as its value" 2 "$(status '--release --yes')"
expect "unsafe release tag" 2 "$(status "--release '../x'")"

# --- The window's interface: --ui machine answers nothing itself and writes one event per line ----------------------
expect "--ui machine asks nothing" "install auto no   machine 0 no " "$(state '--ui machine')"
expect "--status" "status ask ask   auto 1 ask " "$(state '--status')"
expect "--classic" 1 "$(installer_shell "parse_args --classic; printf '%s' \"\$classic\"")"
expect "machine progress line" "progress 15 Downloading DELOS" "$(installer_shell "backend=machine; progress 15 'Downloading DELOS'")"
expect "machine error line, one line, exit 1" $'error Two lines\n 1' \
    "$(installer_shell "backend=machine; log_file=; fail \$'Two\nlines'"; printf ' %s' "$?")"

# A download that fails inside an install step tells the window why
mkdir -p "$fixtures/damaged" "$fixtures/damaged-work"
printf 'half a package' > "$fixtures/damaged/delos-linux-1.0.0-x86_64.tar.gz"
printf '%064d  delos-linux-1.0.0-x86_64.tar.gz\n' 0 > "$fixtures/damaged/delos-linux-1.0.0-x86_64.tar.gz.sha256"
expect "machine error line of a damaged package" \
    "error delos-linux-1.0.0-x86_64.tar.gz is damaged (its SHA-256 does not match). Try again." \
    "$(installer_shell "backend=machine; log_file=/dev/null; from='$fixtures/damaged'; work='$fixtures/damaged-work'; install_portable")"

# --- Always the newest release: GitHub's latest, unless --release names one ------------------------------------------
release_api() { installer_shell "fetch() { printf '%s' \"\$1\"; exit 0; }; work=/tmp; $1 release_assets"; }
expect "the newest published release" "https://api.github.com/repos/DELOS-STREAM/DELOS-linux/releases/latest" "$(release_api '')"
expect "--release names one" "https://api.github.com/repos/DELOS-STREAM/DELOS-linux/releases/tags/v1.7.0" "$(release_api "release=v1.7.0;")"

# --- Razer Kishi rule ----------------------------------------------------------------------------------------------------
kishi() { installer_shell "parse_args $1; printf '%s' \"\$kishi\""; }
expect "Kishi rule asked by default" ask "$(kishi '')"
expect "--yes installs no Kishi rule" no "$(kishi '--yes')"
expect "--kishi" yes "$(kishi '--yes --kishi')"
expect "--no-kishi" no "$(kishi '--no-kishi')"
expect "installer's Kishi rule is the package's file" \
    "$(cat "$(dirname -- "$installer")/70-delos-razer-kishi.rules")" "$(installer_shell kishi_rule)"

# --- Optional extras: one checklist; without dialogs the ticked-by-default ones are taken ---------------------------
expect "extras without dialogs take the ticked ones" "steam " \
    "$(installer_shell "backend=none; extras 'x' steam 'Add to Steam' ON kishi 'Kishi rule' OFF")"

# --- Uninstall: the sign-ins to PSN and XBOX go, settings and paired consoles stay -----------------------------------
home="$fixtures/home"
for dir in "$home/.local/share/delos" "$home/.var/app/io.github.delos_stream.Delos/data/delos" "$fixtures/xdg/delos"; do
    mkdir -p "$dir/shared_prefs"
    printf 'key' > "$dir/psn_tokens.key"
    printf '{}' > "$dir/shared_prefs/ps_psn.json"
    printf '{}' > "$dir/shared_prefs/ps_consoles.json"
    printf 'key' > "$dir/xbox_tokens.key"
    printf '{}' > "$dir/shared_prefs/xbox.json"
    printf '{}' > "$dir/shared_prefs/xbox_settings.json"
    mkdir -p "$dir/files/xbox-cloud/facts"
    printf '{}' > "$dir/files/xbox-cloud/facts/library.json"
done
for dir in "$home/.cache/delos" "$home/.var/app/io.github.delos_stream.Delos/cache/delos" "$fixtures/xdg/cache/delos"; do
    mkdir -p "$dir/xbox" "$dir/native"
    printf 'picture' > "$dir/xbox/player"
    printf 'library' > "$dir/native/library.so"
done
left() { find "$home" "$fixtures/xdg" -type f | sed "s|^$fixtures/||" | sort | tr '\n' ' '; }
kept() { left | tr ' ' '\n' | grep "$1" | tr '\n' ' '; }
xdg_before=$(kept '^xdg/')
HOME="$home" XDG_DATA_HOME='' XDG_CACHE_HOME='' installer_shell remove_sign_ins
expect "uninstall signs out in the standard and Flatpak data, keeps the consoles and settings" \
    "home/.cache/delos/native/library.so home/.local/share/delos/shared_prefs/ps_consoles.json home/.local/share/delos/shared_prefs/xbox_settings.json home/.var/app/io.github.delos_stream.Delos/cache/delos/native/library.so home/.var/app/io.github.delos_stream.Delos/data/delos/shared_prefs/ps_consoles.json home/.var/app/io.github.delos_stream.Delos/data/delos/shared_prefs/xbox_settings.json " \
    "$(kept '^home/')"
expect "uninstall leaves another data directory alone" "$xdg_before" "$(kept '^xdg/')"
HOME="$home" XDG_DATA_HOME="$fixtures/xdg" XDG_CACHE_HOME="$fixtures/xdg/cache" installer_shell remove_sign_ins
expect "uninstall follows XDG_DATA_HOME and XDG_CACHE_HOME" \
    "xdg/cache/delos/native/library.so xdg/delos/shared_prefs/ps_consoles.json xdg/delos/shared_prefs/xbox_settings.json " "$(kept '^xdg/')"
HOME="$home" XDG_DATA_HOME='' XDG_CACHE_HOME='' installer_shell remove_sign_ins
expect "nothing to sign out is no error" 0 "$?"

# --- Flatpak update: a release's bundle replaces the installed one of the same branch ---------------------------------
# Releases keep the Flatpak branch (stable): Flatpak refuses a bundle of an installed ref unless it
# reinstalls, as this stand-in does
stand_in="$fixtures/bin"
mkdir -p "$stand_in" "$fixtures/from" "$fixtures/work"
cat > "$stand_in/flatpak" <<'FLATPAK'
#!/usr/bin/env bash
case $1 in
    install) [[ " $* " == *" --reinstall "* ]] || { printf 'error: io.github.delos_stream.Delos already installed\n' >&2; exit 1; }
        printf 'installed %s\n' "${@: -1}" >>"$FLATPAK_CALLS" ;;
    info) printf '/var/lib/flatpak/app/io.github.delos_stream.Delos/current/active\n' ;;
esac
FLATPAK
chmod +x "$stand_in/flatpak"
bundle=delos-linux-1.7.0-x86_64.flatpak
printf 'bundle' > "$fixtures/from/$bundle"
(cd "$fixtures/from" && sha256sum "$bundle" > "$bundle.sha256")
FLATPAK_CALLS="$fixtures/flatpak-calls" PATH="$stand_in:$PATH" HOME="$home" \
    installer_shell "from='$fixtures/from'; work='$fixtures/work'; log_file='$fixtures/installer.log'; install_flatpak" >/dev/null
expect "an update installs the release's Flatpak over the installed one" "installed $fixtures/work/$bundle" \
    "$(cat "$fixtures/flatpak-calls" 2>/dev/null)"

# --- Steam artwork: an earlier release's gives way to the new one, the player's own stays -----------------------------
art="$fixtures/steam-art"
grids="$fixtures/player/.local/share/Steam/userdata"
mkdir -p "$art" "$grids/101/config/grid" "$grids/202/config/grid" "$grids/303/config" "$fixtures/player/.steam"
ln -s "$fixtures/player/.local/share/Steam" "$fixtures/player/.steam/steam"
printf '# earlier\n' > "$art/replaced.txt"
for kind in 'cover.png p.png' 'wide.png .png' 'hero.png _hero.png' 'logo.png _logo.png'; do
    read -r name suffix <<<"$kind"
    printf 'new %s' "$name" > "$art/$name"
    printf 'old %s' "$name" > "$grids/101/config/grid/2643893307$suffix"
    cp "$grids/101/config/grid/2643893307$suffix" "$grids/202/config/grid/3123456789$suffix"
    printf '%s %s %s %s\n' "$name" "$suffix" "$(printf 'old %s' "$name" | wc -c | tr -d ' ')" \
        "$(printf 'old %s' "$name" | sha256sum | cut -d' ' -f1)" >> "$art/replaced.txt"
done
chmod 640 "$grids/101/config/grid/2643893307p.png"
# A picture of the player's as long as the old cover, and the old cover where he put it himself
printf 'my, cover.png' > "$grids/101/config/grid/7p.png"
printf 'old cover.png' > "$grids/101/config/grid/7_hero.png"
pictures() { (cd "$grids" && for file in */config/grid/*; do printf '%s=%s\n' "${file/config\/grid\//}" "$(cat "$file")"; done); }
renewed='101/2643893307.png=new wide.png
101/2643893307_hero.png=new hero.png
101/2643893307_logo.png=new logo.png
101/2643893307p.png=new cover.png
101/7_hero.png=old cover.png
101/7p.png=my, cover.png
202/3123456789.png=new wide.png
202/3123456789_hero.png=new hero.png
202/3123456789_logo.png=new logo.png
202/3123456789p.png=new cover.png'
cp "$installer" "$fixtures/delos-installer.sh"
HOME="$fixtures/player" XDG_STATE_HOME="$fixtures/state" bash "$fixtures/delos-installer.sh" --refresh-art
expect "--refresh-art is no error" 0 "$?"
expect "every account has the new artwork, the player's own stays" "$renewed" "$(pictures | LC_ALL=C sort)"
expect "the artwork keeps its permissions" 640 "$(stat -c %a "$grids/101/config/grid/2643893307p.png")"
expect "--refresh-art leaves the last installation's log" "" "$(ls "$fixtures/state" 2>/dev/null)"
before=$(stat -c '%n %i' "$grids"/*/config/grid/*)
HOME="$fixtures/player" installer_shell "steam_refresh_art '$art'"
expect "a second time replaces nothing" "$before" "$(stat -c '%n %i' "$grids"/*/config/grid/*)"
HOME="$fixtures/nobody" installer_shell "steam_refresh_art '$art'"
expect "no Steam is no error" 0 "$?"

# --- Steam shortcuts.vdf -----------------------------------------------------------------------------------------------
if command -v python3 >/dev/null 2>&1; then
    helper="$fixtures/steam_helper.py"
    installer_shell steam_helper_source > "$helper"
    vdf="$fixtures/shortcuts.vdf"
    # Another game Steam added, with a tag and a 64-bit field, as Steam writes them
    python3 - "$vdf" <<'PY'
import struct, sys
def s(k, v): return b'\x01' + k + b'\0' + v + b'\0'
def i(k, v): return b'\x02' + k + b'\0' + struct.pack('<I', v)
entry = (i(b'appid', 3123456789) + s(b'AppName', b'Other Game') + s(b'Exe', b'"/usr/bin/other"') +
         b'\x07LastPlayTime64\0' + struct.pack('<Q', 7) + b'\x00tags\0' + s(b'0', b'Favorite') + b'\x08')
open(sys.argv[1], 'wb').write(b'\x00shortcuts\0' + b'\x000\0' + entry + b'\x08' + b'\x08\x08')
PY
    original=$(od -An -tx1 "$vdf" | tr -d ' \n')
    exe='"/home/player/.local/opt/delos-linux/bin/delos-linux"'
    expected_appid=$(python3 -c 'import sys, zlib; print(zlib.crc32((sys.argv[1] + "DELOS").encode()) | 0x80000000)' "$exe")

    appid=$(python3 "$helper" add "$vdf" DELOS "$exe" '"/home/player/.local/opt/delos-linux/bin/"' /icon.png '' '')
    expect "add: Steam's id for exe + name" "$expected_appid" "$appid"
    expect "add: the entry is found" "$expected_appid" "$(python3 "$helper" find "$vdf" DELOS)"
    expect "add again: the same entry" "$expected_appid" \
        "$(python3 "$helper" add "$vdf" DELOS "$exe" '"/home/player/.local/opt/delos-linux/bin/"' /icon.png '' '')"
    expect "add again: no duplicate" 1 "$(python3 "$helper" find "$vdf" DELOS | wc -l | tr -d ' ')"
    expect "a backup of the user's file" "$original" "$(od -An -tx1 "$vdf.delos-backup" | tr -d ' \n')"

    removed=$(python3 "$helper" remove "$vdf" DELOS)
    expect "remove: the removed id" "$expected_appid" "$removed"
    expect "remove: the other game stays byte for byte" "$original" "$(od -An -tx1 "$vdf" | tr -d ' \n')"

    # A DELOS shortcut Steam added itself (its own appid) is reused, never doubled
    steam_added="$fixtures/steam-added.vdf"
    python3 - "$steam_added" <<'PY'
import struct, sys
def s(k, v): return b'\x01' + k + b'\0' + v + b'\0'
entry = (b'\x02appid\0' + struct.pack('<I', 2643893307) + s(b'AppName', b'DELOS') +
         s(b'Exe', b'"/home/player/.local/opt/delos-linux/bin/delos-linux"') + s(b'LaunchOptions', b'%u'))
open(sys.argv[1], 'wb').write(b'\x00shortcuts\0\x000\0' + entry + b'\x08\x08\x08')
PY
    expect "Steam's own DELOS shortcut is reused" 2643893307 "$(python3 "$helper" add "$steam_added" DELOS "$exe" '' '' '' '')"

    # A shortcut that starts an older installation keeps its id but starts this one
    moved="$fixtures/moved.vdf"
    python3 - "$moved" <<'PY'
import struct, sys
def s(k, v): return b'\x01' + k + b'\0' + v + b'\0'
entry = (b'\x02appid\0' + struct.pack('<I', 2643893308) + s(b'AppName', b'DELOS') +
         s(b'Exe', b'"/home/player/.local/opt/delos-linux-preview/bin/delos-linux-preview"') +
         s(b'StartDir', b'"/home/player/.local/opt/delos-linux-preview/bin/"'))
open(sys.argv[1], 'wb').write(b'\x00shortcuts\0\x000\0' + entry + b'\x08\x08\x08')
PY
    expect "a moved installation keeps the shortcut's id" 2643893308 \
        "$(python3 "$helper" add "$moved" DELOS "$exe" '"/home/player/.local/opt/delos-linux/bin/"' /icon.png '' '')"
    expect "the shortcut starts the new installation" "0" \
        "$(grep -c 'delos-linux-preview' "$moved" | tr -d ' ')"
    expect "the moved shortcut is still one" 1 "$(python3 "$helper" find "$moved" DELOS | wc -l | tr -d ' ')"
    expect "Flatpak shortcut is DELOS too" 1 "$(python3 "$helper" add "$fixtures/flatpak.vdf" DELOS '"/usr/bin/flatpak"' '' '' \
        'run io.github.delos_stream.Delos' io.github.delos_stream.Delos >/dev/null &&
        python3 "$helper" find "$fixtures/flatpak.vdf" DELOS | wc -l | tr -d ' ')"
    expect "a file that is no shortcuts.vdf is refused" 1 "$(printf 'garbage' > "$fixtures/bad.vdf";
        python3 "$helper" add "$fixtures/bad.vdf" DELOS "$exe" '' '' '' '' >/dev/null 2>&1; printf '%s' "$?")"
else
    printf 'SKIP: shortcuts.vdf tests need python3\n'
fi

printf '%d checks, %d failed\n' "$checks" "$failures"
(( failures == 0 ))
