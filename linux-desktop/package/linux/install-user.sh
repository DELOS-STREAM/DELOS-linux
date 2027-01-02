#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

# Usage: install-user.sh [--add-to-steam|--no-steam] [--rollback] [APP_BUNDLE]
# Upgrades exchange complete directories atomically. Version directories remain as
# rollback material; settings/pairing data are never copied, changed or removed.
add_to_steam=ask
action=install
while (( $# )); do
    case $1 in
        --add-to-steam) add_to_steam=yes; shift ;;
        --no-steam) add_to_steam=no; shift ;;
        --rollback) action=rollback; shift ;;
        --help) printf 'Usage: install-user.sh [--add-to-steam|--no-steam] [--rollback] [APP_BUNDLE]\n'; exit 0 ;;
        --*) printf 'Unknown option: %s\n' "$1" >&2; exit 2 ;;
        *) break ;;
    esac
done
(( $# <= 1 )) || { printf 'Expected one application bundle\n' >&2; exit 2; }
archive_root=$(cd -- "$(dirname -- "$0")" && pwd)
application_source=${1:-"$archive_root"}
install_root="$HOME/.local/opt/delos-linux"
applications_dir="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
application_file="$applications_dir/delos-linux.desktop"
rollback_link="$install_root.rollback"
journal="$install_root.transaction"
mkdir -p "$(dirname -- "$install_root")" "$applications_dir"
command -v python3 >/dev/null || { printf 'Python 3 is required for safe installation and rollback\n' >&2; exit 2; }
command -v flock >/dev/null || { printf 'flock is required for safe installation and rollback\n' >&2; exit 2; }
exec 9>"$install_root.install.lock"
flock -n 9 || { printf 'Another DELOS installation is active\n' >&2; exit 75; }
[[ ! -L $install_root && ! -L $journal ]] || { printf 'Refusing an installation or journal symlink\n' >&2; exit 2; }
[[ ! -e $rollback_link || -L $rollback_link ]] || { printf 'The rollback pointer is not an installer symlink\n' >&2; exit 2; }
# The DELOS that started this install: its own update (Settings, the offer card) or the installer window, which run from the installed
# bundle themselves. It keeps its open files over the exchange and starts again after it. Any other running DELOS refuses the install.
ancestors=' '
ancestor=$$
while [[ $ancestor =~ ^[0-9]+$ ]] && (( ancestor > 1 )); do
    ancestors+="$ancestor "
    ancestor=$(sed -n 's/^PPid:[[:space:]]*//p' "/proc/$ancestor/status" 2>/dev/null || true)
done
# Inspect executable identities only; do not stop DELOS or inspect other apps' arguments.
for process in /proc/[0-9]*/exe; do
    pid=${process#/proc/}
    [[ $ancestors != *" ${pid%/exe} "* ]] || continue
    executable=$(readlink "$process" 2>/dev/null || true)
    if [[ $executable == "$install_root/"* ]]; then
        printf 'Close DELOS before installing or rolling back\n' >&2; exit 1
    fi
done

exchange() {
    python3 - "$1" "$2" <<'ATOMIC'
import ctypes, os, sys
libc = ctypes.CDLL(None, use_errno=True)
try:
    rename = libc.renameat2
except AttributeError:
    raise SystemExit('Atomic upgrade is unavailable; existing installation was retained')
rename.argtypes = [ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint]
rename.restype = ctypes.c_int
if rename(-100, os.fsencode(sys.argv[1]), -100, os.fsencode(sys.argv[2]), 2):
    error = ctypes.get_errno()
    raise SystemExit('Atomic upgrade failed; installation retained: ' + os.strerror(error))
ATOMIC
}

validate_bundle() {
    local root=$1 executable
    [[ -d $root && ! -L $root ]] || return 1
    for executable in bin/delos-linux lib/runtime/lib/jexec lib/runtime/lib/jspawnhelper; do
        [[ -x $root/$executable ]] || { printf 'Invalid bundle: missing executable %s\n' "$executable" >&2; return 1; }
    done
    # The release package's launcher (delos-linux.sh) starts lib/runtime/bin/java; jpackage's app image (createDistributable)
    # has no bin/java, its native launcher loads lib/runtime/lib/libjli.so
    if [[ -e $root/lib/runtime/bin/java || ! -f $root/lib/runtime/lib/libjli.so ]]; then
        [[ -x $root/lib/runtime/bin/java ]] || { printf 'Invalid bundle: missing executable %s\n' lib/runtime/bin/java >&2; return 1; }
    fi
    if [[ -f $root/check-native-deps.sh ]]; then
        bash "$root/check-native-deps.sh" "$root" || return 1
    fi
    "$root/bin/delos-linux" --process-builder-smoke
}

# A receipt is written before the exchange. On an interrupted transaction the
# next invocation restores the previous app and desktop entry before proceeding.
recover_transaction() {
    [[ -d $journal ]] || return 0
    if [[ ! -f $journal/meta ]]; then rm -rf -- "$journal"; return 0; fi
    local fields=() candidate token existed copied old_link
    mapfile -t fields < "$journal/meta"
    (( ${#fields[@]} == 4 )) || { printf 'Invalid installation recovery receipt\n' >&2; return 1; }
    candidate=${fields[0]}; token=${fields[1]}; existed=${fields[2]}; copied=${fields[3]}
    [[ $candidate == "$install_root.version."* && $candidate != *$'\n'* && $token =~ ^[A-Za-z0-9._-]+$ ]] || return 1
    if [[ -f $install_root/.delos-install-id && $(cat "$install_root/.delos-install-id") == "$token" ]]; then
        if [[ $existed == 1 ]]; then
            [[ -d $candidate ]] || { printf 'Recovery copy is missing; current installation retained\n' >&2; return 1; }
            exchange "$install_root" "$candidate" || return 1
        else
            rm -rf -- "$install_root"
        fi
    fi
    if [[ -f $journal/desktop ]]; then
        cp -p -- "$journal/desktop" "$application_file" || return 1
    elif [[ -f $journal/no-desktop ]]; then
        rm -f -- "$application_file"
    fi
    if [[ -f $journal/rollback-link ]]; then
        old_link=$(cat "$journal/rollback-link")
        [[ $old_link == "$install_root.version."* ]] || return 1
        ln -s -- "$old_link" "$journal/restore-link" || return 1
        mv -Tf -- "$journal/restore-link" "$rollback_link" || return 1
    else
        rm -f -- "$rollback_link"
    fi
    [[ $copied != 1 ]] || rm -rf -- "$candidate"
    rm -rf -- "$journal"
    printf 'Recovered the previous DELOS installation\n'
}

# One previous version and one set of quarantined native bytes stay after a committed transaction: the rollback target
# and the newest cache moved aside. Every upgrade left a full app copy and a cache before, so a Deck kept several.
prune_retained() {
    local keep= dir newest= cache_root="${XDG_CACHE_HOME:-$HOME/.cache}/delos"
    [[ ! -L $rollback_link ]] || keep=$(readlink -f -- "$rollback_link")
    for dir in "$install_root".version.*; do
        [[ -d $dir && ! -L $dir && $dir != "$keep" ]] || continue
        rm -rf -- "$dir"
    done
    newest=$(ls -1dt -- "$cache_root"/native.before-install.* 2>/dev/null | head -n1 || true)
    for dir in "$cache_root"/native.before-install.*; do
        [[ -d $dir && ! -L $dir && $dir != "$newest" ]] || continue
        rm -rf -- "$dir"
    done
}

candidate=
copied=0
desktop_temporary=
finish_transaction() {
    local result=$1
    trap - EXIT INT TERM
    if [[ -d $journal ]]; then
        if ! recover_transaction; then
            printf 'Installation recovery is pending; retain the transaction and version directories\n' >&2
            result=1
        fi
    elif [[ $copied == 1 && -n $candidate ]]; then
        rm -rf -- "$candidate"
    fi
    [[ -z $desktop_temporary ]] || rm -f -- "$desktop_temporary"
    exit "$result"
}
trap 'finish_transaction $?' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
recover_transaction
if [[ $action == rollback ]]; then
    [[ -L $rollback_link && -d $install_root ]] || { printf 'No previous DELOS installation is available\n' >&2; exit 1; }
    candidate=$(readlink -f -- "$rollback_link")
    [[ $candidate == "$install_root.version."* && ! -L $candidate ]] || { printf 'Invalid rollback target\n' >&2; exit 1; }
else
    [[ -x $application_source/bin/delos-linux ]] || { printf 'DELOS application bundle not found\n' >&2; exit 2; }
    candidate=$(mktemp -d "$install_root.version.XXXXXXXX")
    copied=1
    cp -a -- "$application_source/." "$candidate/"
    chmod 755 "$candidate"
fi
validate_bundle "$candidate" || { printf 'Package validation failed; current installation retained\n' >&2; exit 1; }
# Keep this same helper outside the exchanged app so an older rollback version
# does not remove access to the current transaction/recovery implementation.
recovery_temporary="$install_root.recovery.sh.new.$$"
cp -- "${BASH_SOURCE[0]}" "$recovery_temporary"
chmod 755 "$recovery_temporary"
mv -f -- "$recovery_temporary" "$install_root.recovery.sh"
token=${candidate##*/}.$$
printf '%s\n' "$token" > "$candidate/.delos-install-id"
desktop_temporary=$(mktemp "$applications_dir/.delos-launcher.XXXXXXXX")
printf '[Desktop Entry]\nType=Application\nName=DELOS\nComment=Stream games from your PC\nExec="%s/bin/delos-linux" %%u\nIcon=%s/lib/delos-linux.png\nTerminal=false\nCategories=Game;Network;\nMimeType=x-scheme-handler/art;\nStartupNotify=true\n' \
    "$install_root" "$install_root" > "$desktop_temporary"
chmod 644 "$desktop_temporary"
mkdir -m 700 "$journal"
if [[ -f $application_file ]]; then cp -p -- "$application_file" "$journal/desktop"; else touch "$journal/no-desktop"; fi
[[ ! -L $rollback_link ]] || readlink "$rollback_link" > "$journal/rollback-link"
existed=0
[[ ! -d $install_root ]] || existed=1
printf '%s\n%s\n%s\n%s\n' "$candidate" "$token" "$existed" "$copied" > "$journal/meta"
if [[ $existed == 1 ]]; then exchange "$install_root" "$candidate"; else mv -- "$candidate" "$install_root"; fi
mv -f -- "$desktop_temporary" "$application_file"
desktop_temporary=
# Old versions can trust a stale core in this cache. Retain it separately so a
# rollback also extracts its own native bytes; pairing/settings are elsewhere.
cache_root="${XDG_CACHE_HOME:-$HOME/.cache}/delos"
if [[ -d $cache_root/native && ! -L $cache_root/native ]]; then
    mv -- "$cache_root/native" "$cache_root/native.before-install.$token"
fi
if [[ $existed == 1 ]]; then
    ln -s -- "$candidate" "$journal/new-link"
    mv -Tf -- "$journal/new-link" "$rollback_link"
fi
# Once the receipt is removed the transaction is committed. Do not let an exit
# between that removal and cleanup delete the retained previous version.
copied=0
rm -rf -- "$journal"
trap - EXIT INT TERM
prune_retained
if command -v xdg-mime >/dev/null 2>&1; then xdg-mime default delos-linux.desktop x-scheme-handler/art || true; fi
if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database "$applications_dir" >/dev/null 2>&1 || true; fi
printf 'Installed DELOS under %s\n' "$install_root"
if [[ -L $rollback_link ]]; then printf 'Rollback: run install-user.sh --rollback\n'; fi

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
