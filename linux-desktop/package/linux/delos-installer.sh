#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# DELOS installer for Linux (DELOS-STREAM/DELOS-linux#5): finds the system, offers the package that fits it, downloads it from
# the GitHub release, checks its SHA-256, installs it, adds DELOS to Steam with its artwork if wanted, and removes it again.
# On a desktop it opens the DELOS installer window (DELOS-STREAM/DELOS-linux#45): DELOS's own runtime in its installer mode, from an
# installed DELOS that has it, else from the newest standard package, downloaded first under a small system progress bar. The window
# drives this script with --ui machine. Without the window (--classic, or it cannot start): kdialog (KDE, SteamOS), zenity (GNOME
# and others), else prompts in the terminal. It always installs the newest release, whichever release it was downloaded with.
#
#   Double-click DELOS-Installer.desktop, or:  curl -fsSL <release>/delos-installer.sh | bash
#   Without questions:                         bash delos-installer.sh --yes [--steam] [--mode portable|flatpak|pacman]
# Run with --help for every option.
set -euo pipefail

readonly REPOSITORY=DELOS-STREAM/DELOS-linux
readonly FLATPAK_ID=io.github.delos_stream.Delos
readonly ARCH_PACKAGE=delos-linux
readonly STEAM_NAME=DELOS

usage() {
    cat <<'USAGE'
Usage: delos-installer.sh [options]

  --mode MODE      portable (standard: DELOS with its own libraries in your home folder), flatpak, or
                   pacman (Arch and Arch-based systems: the Arch package with the system's libraries)
  --portable, --flatpak, --pacman   the same as --mode MODE
  --steam          add DELOS to Steam with its artwork (Steam closes for a moment and starts again)
  --no-steam       do not add DELOS to Steam
  --kishi          let a wired Razer Kishi V3 Pro / Pro XL vibrate: installs a device rule (asks for your password)
  --no-kishi       do not install that rule
  --release TAG    install this release (default: the newest release)
  --from DIR       use packages already downloaded to DIR (each with its .sha256 file)
  --rollback       restore the retained portable version without a download
  --uninstall      remove DELOS (every installed package), its Steam entry, PSN and XBOX sign-in; settings stay
  --yes            no questions: the standard package, no Steam entry unless --steam, no start at the end
  --launch         start DELOS when done          --no-launch   do not start DELOS
  --ui UI          kdialog, zenity, terminal, or machine (no questions; one line per event on standard output:
                   "progress PERCENT TEXT", "say TEXT", "note TEXT", "error TEXT", "done installed|removed")
  --classic        the system's dialogs instead of the DELOS installer window
  --refresh-art    replace an earlier release's DELOS artwork in Steam by this one's, and end (the update inside DELOS)
  --status         print what is installed and what this system offers, as key=value lines, and end
  -h, --help       this help
USAGE
}

# Options (parse_args)
action=install
mode=ask
steam=ask
kishi=ask
release=
from=
ui=auto
interactive=1
launch=ask
classic=0

usage_error() {
    printf 'delos-installer: %s\n' "$1" >&2
    usage >&2
    exit 2
}

parse_args() {
    local option value
    while (( $# )); do
        option=$1
        value=
        case $option in
            --*=*) value=${option#*=}; option=${option%%=*} ;;
        esac
        case $option in
            --mode|--release|--from|--ui)
                if [[ -z $value ]]; then
                    if (( $# < 2 )) || [[ -z $2 || $2 == --* ]]; then usage_error "$option needs a value"; fi
                    value=$2
                    shift
                fi
                case $option in
                    --mode) mode=$value ;;
                    --release) release=$value ;;
                    --from) from=$value ;;
                    --ui) ui=$value ;;
                esac ;;
            --portable|--flatpak|--pacman) mode=${option#--} ;;
            --steam) steam=yes ;;
            --no-steam) steam=no ;;
            --kishi) kishi=yes ;;
            --no-kishi) kishi=no ;;
            --rollback) action=rollback ;;
            --uninstall) action=uninstall ;;
            --status) action=status ;;
            --refresh-art) action=refresh-art ;;
            --classic) classic=1 ;;
            --yes|-y|--non-interactive) interactive=0 ;;
            --launch) launch=yes ;;
            --no-launch) launch=no ;;
            -h|--help) action=help ;;
            *) usage_error "unknown option: $option" ;;
        esac
        shift
    done
    case $mode in ask|auto|portable|flatpak|pacman) ;; *) usage_error "unknown mode: $mode" ;; esac
    case $ui in auto|kdialog|zenity|terminal|machine) ;; *) usage_error "unknown dialog program: $ui" ;; esac
    if [[ -n $release && ! $release =~ ^[A-Za-z0-9._-]+$ ]]; then usage_error "invalid release tag: $release"; fi
    # The window answers every question itself and reads the events
    [[ $ui == machine ]] && interactive=0
    if (( ! interactive )); then
        [[ $mode == ask ]] && mode=auto
        [[ $steam == ask ]] && steam=no
        [[ $kishi == ask ]] && kishi=no
        [[ $launch == ask ]] && launch=no
    fi
    return 0
}

# os_field FILE KEY: the value of KEY in an os-release file, quotes removed
os_field() {
    local line value
    [[ -r $1 ]] || return 1
    while IFS= read -r line || [[ -n $line ]]; do
        [[ $line == "$2="* ]] || continue
        value=${line#*=}
        value=${value#[\"\']}
        value=${value%[\"\']}
        printf '%s' "$value"
        return 0
    done < "$1"
    return 1
}

# detect_system [OS_RELEASE]: steamos, arch (Arch and every distribution like it: CachyOS, Manjaro, EndeavourOS) or other
detect_system() {
    local file=${1:-/etc/os-release} id like
    id=$(os_field "$file" ID || true)
    like=$(os_field "$file" ID_LIKE || true)
    if [[ $id == steamos ]]; then
        printf 'steamos'
    elif [[ $id == arch || " $like " == *" arch "* ]]; then
        printf 'arch'
    else
        printf 'other'
    fi
}

# --- Dialogs -----------------------------------------------------------------------------------------------------------
backend=terminal
log_file=

choose_ui() {
    local graphical=0
    [[ -n ${DISPLAY:-}${WAYLAND_DISPLAY:-} ]] && graphical=1
    if [[ $ui == machine ]]; then backend=machine; return; fi
    # --status only prints key=value lines for the window; it asks nothing
    if [[ $action == status ]]; then backend=none; return; fi
    if (( ! interactive )); then backend=none; return; fi
    case $ui in
        kdialog|zenity) command -v "$ui" >/dev/null 2>&1 || usage_error "$ui is not installed"; backend=$ui ;;
        terminal) backend=terminal ;;
        auto)
            if (( graphical )) && command -v kdialog >/dev/null 2>&1 &&
                { [[ ${XDG_CURRENT_DESKTOP:-} == *KDE* ]] || ! command -v zenity >/dev/null 2>&1; }; then
                backend=kdialog
            elif (( graphical )) && command -v zenity >/dev/null 2>&1; then
                backend=zenity
            else
                backend=terminal
            fi ;;
    esac
    if [[ $backend == terminal ]] && ! { : </dev/tty; } 2>/dev/null; then
        printf 'delos-installer: no dialog program and no terminal; run it with --yes (see --help)\n' >&2
        exit 2
    fi
}

say() {
    case $backend in
        kdialog) kdialog --title DELOS --msgbox "$1" ;;
        zenity) zenity --info --title=DELOS --width=420 --text="$1" ;;
        machine) printf 'say %s\n' "${1//$'\n'/ }" ;;
        *) printf '%s\n' "$1" ;;
    esac
}

fail() {
    local text=$1
    [[ -n $log_file ]] && text+=$'\n\nDetails: '"$log_file"
    progress_end
    case $backend in
        kdialog) kdialog --title DELOS --error "$text" ;;
        zenity) zenity --error --title=DELOS --width=420 --text="$text" ;;
        machine) printf 'error %s\n' "${1//$'\n'/ }" ;;
        *) printf 'DELOS installer: %s\n' "$text" >&2 ;;
    esac
    exit 1
}

cancelled() { progress_end; printf 'DELOS installer: cancelled\n' >&2; exit 1; }

# ask TEXT: yes (0) or no (1)
ask() {
    local answer
    case $backend in
        kdialog) kdialog --title DELOS --yesno "$1" ;;
        zenity) zenity --question --title=DELOS --width=420 --text="$1" ;;
        terminal)
            read -r -p "$1 [Y/n] " answer </dev/tty || cancelled
            [[ -z $answer || $answer == [yY]* ]] ;;
        *) return 1 ;;
    esac
}

# choose TEXT DEFAULT KEY LABEL [KEY LABEL]...: prints the chosen key
choose() {
    local text=$1 default=$2 index=1 answer arguments=() keys=()
    shift 2
    while (( $# )); do
        keys+=("$1")
        case $backend in
            kdialog) arguments+=("$1" "$2" "$([[ $1 == "$default" ]] && echo on || echo off)") ;;
            zenity) arguments+=("$([[ $1 == "$default" ]] && echo TRUE || echo FALSE)" "$1" "$2") ;;
            *) arguments+=("$2") ;;
        esac
        shift 2
    done
    case $backend in
        kdialog) kdialog --title DELOS --ok-label Next --cancel-label Quit --radiolist "$text" "${arguments[@]}" || cancelled ;;
        zenity) zenity --list --radiolist --title=DELOS --width=640 --height=320 --ok-label=Next --cancel-label=Quit --text="$text" \
            --column= --column=key --column=Package --hide-column=2 --print-column=2 "${arguments[@]}" || cancelled ;;
        terminal)
            printf '%s\n' "$text" >/dev/tty
            for answer in "${arguments[@]}"; do printf '  %d) %s\n' "$index" "$answer" >/dev/tty; index=$((index + 1)); done
            read -r -p "Choose 1-${#keys[@]} [1]: " answer </dev/tty || cancelled
            [[ -z $answer ]] && answer=1
            if ! [[ $answer =~ ^[0-9]+$ ]] || (( answer < 1 || answer > ${#keys[@]} )); then cancelled; fi
            printf '%s\n' "${keys[answer - 1]}" ;;
        *) printf '%s\n' "$default" ;;
    esac
}

# extras TEXT KEY LABEL ON|OFF [KEY LABEL ON|OFF]...: one checklist of optional extras; prints the ticked keys.
# Unticking skips an extra; the dialog's buttons say Install and Quit, so nobody quits the installer to skip one (owner, 2026-12-16).
extras() {
    local text=$1 answer arguments=() key label state
    shift
    case $backend in
        kdialog|zenity)
            while (( $# )); do
                if [[ $backend == kdialog ]]; then arguments+=("$1" "$2" "$(tr '[:upper:]' '[:lower:]' <<<"$3")")
                else arguments+=("$([[ $3 == ON ]] && echo TRUE || echo FALSE)" "$1" "$2"); fi
                shift 3
            done
            if [[ $backend == kdialog ]]; then
                answer=$(kdialog --title DELOS --ok-label Install --cancel-label Quit --checklist "$text" "${arguments[@]}") || cancelled
            else
                answer=$(zenity --list --checklist --title=DELOS --width=640 --height=320 --ok-label=Install --cancel-label=Quit \
                    --text="$text" --column= --column=key --column=Extra --hide-column=2 --print-column=2 --separator=' ' \
                    "${arguments[@]}") || cancelled
            fi
            tr -d '"' <<<"$answer" ;;
        terminal)
            printf '%s\n' "$text" >/dev/tty
            while (( $# )); do
                key=$1 label=$2 state=$3
                shift 3
                read -r -p "  $label? $([[ $state == ON ]] && echo '[Y/n]' || echo '[y/N]') " answer </dev/tty || cancelled
                if [[ $answer == [yY]* || ( -z $answer && $state == ON ) ]]; then printf '%s ' "$key"; fi
            done
            printf '\n' ;;
        *) while (( $# )); do if [[ $3 == ON ]]; then printf '%s ' "$1"; fi; shift 3; done; printf '\n' ;;
    esac
}

progress_ref=()
progress_fd=
progress_begin() {
    local qdbus
    case $backend in
        kdialog)
            for qdbus in qdbus qdbus6 qdbus-qt6 qdbus-qt5; do command -v "$qdbus" >/dev/null 2>&1 && break; qdbus=; done
            if [[ -n $qdbus ]]; then
                read -r -a progress_ref <<<"$(kdialog --title DELOS --progressbar "$1" 100)"
                progress_ref=("$qdbus" "${progress_ref[@]}")
            fi ;;
        zenity)
            exec {progress_fd}> >(zenity --progress --title=DELOS --width=420 --auto-close --no-cancel --percentage=0 2>/dev/null || true) ;;
    esac
}
progress() { # PERCENT TEXT
    case $backend in
        kdialog)
            if (( ${#progress_ref[@]} )); then
                "${progress_ref[@]}" setLabelText "$2" >/dev/null 2>&1 || true
                "${progress_ref[@]}" Set '' value "$1" >/dev/null 2>&1 || true
            else
                kdialog --title DELOS --passivepopup "$2" 3 >/dev/null 2>&1 &
            fi ;;
        zenity) [[ -n $progress_fd ]] && printf '%s\n# %s\n' "$1" "$2" >&"$progress_fd" ;;
        machine) printf 'progress %d %s\n' "$1" "$2" ;;
        *) printf '[%3d%%] %s\n' "$1" "$2" ;;
    esac
    [[ -n $log_file ]] && printf '[%3d%%] %s\n' "$1" "$2" >>"$log_file"
    return 0
}
progress_end() {
    if (( ${#progress_ref[@]} )); then "${progress_ref[@]}" close >/dev/null 2>&1 || true; progress_ref=(); fi
    if [[ -n $progress_fd ]]; then exec {progress_fd}>&-; progress_fd=; fi
    return 0
}

# run COMMAND...: runs it with its output in the log
run() { "$@" >>"$log_file" 2>&1; }

# run_root COMMAND...: as root, through the desktop's password prompt (pkexec) or sudo
# shellcheck disable=SC2024 # the log is the user's own file
run_root() {
    if [[ $(id -u) == 0 ]]; then run "$@"
    elif [[ $backend == kdialog || $backend == zenity || $backend == machine ]] && command -v pkexec >/dev/null 2>&1; then run pkexec "$@"
    else sudo "$@" </dev/tty >>"$log_file" 2>&1
    fi
}

# no_way_back: from here the work finishes even when the window is cancelled or closed (SIGTERM): stopped half-way, a removal left the
# sign-ins behind and Steam stayed closed. What the script started would go on without it anyway. The window offers no Cancel any more.
no_way_back() { trap : TERM; }

# --- Packages ----------------------------------------------------------------------------------------------------------
work=
portable_root="$HOME/.local/opt/delos-linux"

flatpak_available() { command -v flatpak >/dev/null 2>&1; }
pacman_available() { [[ $1 == arch ]] && command -v pacman >/dev/null 2>&1 && ! read_only_root; }
read_only_root() { [[ $(findmnt -no OPTIONS / 2>/dev/null) =~ (^|,)ro(,|$) ]]; }

installed_portable() { [[ -x $portable_root/bin/delos-linux ]]; }
installed_flatpak() { flatpak_available && flatpak info --user "$FLATPAK_ID" >/dev/null 2>&1; }
installed_pacman() { command -v pacman >/dev/null 2>&1 && pacman -Q "$ARCH_PACKAGE" >/dev/null 2>&1; }

fetch() { # URL DESTINATION
    if command -v curl >/dev/null 2>&1; then run curl -fL --retry 3 -o "$2" "$1"
    else run wget -O "$2" "$1"
    fi
}

asset_urls=()
# release_assets: the download URLs of the release's files (the GitHub API's browser_download_url): --release's, else the newest
# published release (GitHub's latest: never a draft or a pre-release), whichever release this script came with
release_assets() {
    local api="https://api.github.com/repos/$REPOSITORY/releases/latest"
    [[ -n $release ]] && api="https://api.github.com/repos/$REPOSITORY/releases/tags/$release"
    fetch "$api" "$work/release.json" || fail "The DELOS release could not be read from GitHub. Check the internet connection."
    mapfile -t asset_urls < <(grep -o '"browser_download_url": *"[^"]*"' "$work/release.json" | sed 's/.*"\(https:[^"]*\)"$/\1/')
    (( ${#asset_urls[@]} )) || fail "The DELOS release has no files."
    release_tag=$(grep -o '"tag_name": *"[^"]*"' "$work/release.json" | head -n1 | sed 's/.*"\([^"]*\)"$/\1/')
}
release_tag=

obtained=
# obtain GLOB: downloads (or takes from --from) the release file matching GLOB with its .sha256 and checks it; its path is then in
# obtained (not printed: in a $(…) a failure's error event for the window would be caught there and lost)
obtain() {
    local pattern=$1 file url name
    if [[ -n $from ]]; then
        for file in "$from"/$pattern; do [[ -f $file ]] && break; file=; done
        [[ -n $file && -f $file.sha256 ]] || fail "No $pattern with its .sha256 file in $from."
        cp -- "$file" "$file.sha256" "$work/"
        name=${file##*/}
    else
        name=
        for url in "${asset_urls[@]}"; do
            # shellcheck disable=SC2053 # the pattern is a glob on purpose
            [[ ${url##*/} == $pattern ]] && { name=${url##*/}; break; }
        done
        [[ -n $name ]] || fail "This DELOS release has no package for this choice ($pattern)."
        fetch "$url" "$work/$name" || fail "Downloading $name failed."
        fetch "$url.sha256" "$work/$name.sha256" || fail "Downloading the checksum of $name failed."
    fi
    (cd "$work" && sha256sum -c "$name.sha256" >>"$log_file" 2>&1) || fail "$name is damaged (its SHA-256 does not match). Try again."
    obtained=$work/$name
}

install_portable() {
    local archive root
    obtain 'delos-linux-*-x86_64.tar.gz'
    archive=$obtained
    no_way_back
    progress 50 "Installing DELOS"
    mkdir "$work/portable"
    run tar -xzf "$archive" -C "$work/portable"
    root=$(find "$work/portable" -mindepth 1 -maxdepth 1 -type d -print -quit)
    run bash "$root/install-user.sh" "$root" </dev/null || fail "Installing DELOS failed."
    launcher=$portable_root/bin/delos-linux
    steam_exe="\"$launcher\""
    steam_start="\"$portable_root/bin/\""
    steam_icon=$portable_root/lib/delos-linux.png
    steam_launch=
    steam_flatpak=
    art=$portable_root/steam-art
}

install_pacman() {
    local package
    obtain 'delos-linux-*.pkg.tar.zst'
    package=$obtained
    no_way_back
    progress 50 "Installing the Arch package (your password may be asked)"
    run_root pacman -U --noconfirm "$package" || fail "pacman could not install the DELOS package."
    launcher=/usr/bin/delos-linux
    steam_exe="\"$launcher\""
    steam_start='"/usr/bin/"'
    steam_icon=/usr/share/icons/hicolor/192x192/apps/delos-linux.png
    steam_launch=
    steam_flatpak=
    art=/opt/delos-linux/steam-art
}

install_flatpak() {
    local bundle location
    obtain 'delos-linux-*-x86_64.flatpak'
    bundle=$obtained
    no_way_back
    progress 50 "Installing the Flatpak (the Freedesktop runtime may be downloaded too)"
    # --reinstall: releases keep the Flatpak branch, and Flatpak refuses a bundle of an installed ref; the data stays
    run flatpak install --user -y --reinstall --bundle "$bundle" || fail "Flatpak could not install DELOS."
    location=$(flatpak info --user --show-location "$FLATPAK_ID")
    launcher=
    steam_exe='"/usr/bin/flatpak"'
    steam_start='"/usr/bin/"'
    steam_icon=$(find "$HOME/.local/share/flatpak/exports/share/icons" -name "$FLATPAK_ID.png" -print -quit 2>/dev/null || true)
    steam_launch="run $FLATPAK_ID"
    steam_flatpak=$FLATPAK_ID
    art=$location/files/lib/delos/steam-art
}

start_delos() {
    case $installed_mode in
        flatpak) setsid -f flatpak run "$FLATPAK_ID" >/dev/null 2>&1 ;;
        *) setsid -f "$launcher" >/dev/null 2>&1 ;;
    esac
}

# --- Razer Kishi ------------------------------------------------------------------------------------------------------
# The udev rule that lets the logged-in user open a Razer Kishi V3 Pro (XL)'s haptics interface, so DELOS can make it vibrate
# (RazerHapticsHidraw). The same text as the package's 70-delos-razer-kishi.rules (test-delos-installer.sh checks it); the Arch
# package installs that file itself.
KISHI_RULE=/etc/udev/rules.d/70-delos-razer-kishi.rules
kishi_rule() {
    cat <<'RULE'
# DELOS: lets the logged-in user open the haptics interface (hidraw) of a Razer Kishi V3 Pro (1532:0724) or V3 Pro XL
# (1532:0728, 1532:0729), so DELOS can make the controller vibrate. Nothing else on the controller is touched.
KERNEL=="hidraw*", SUBSYSTEM=="hidraw", ATTRS{idVendor}=="1532", ATTRS{idProduct}=="0724|0728|0729", TAG+="uaccess"
RULE
}
kishi_rule_installed() { [[ -f $KISHI_RULE || -f /usr/lib/udev/rules.d/70-delos-razer-kishi.rules ]]; }

# install_kishi_rule: writes the rule and applies it to a plugged-in Kishi (one password prompt); a refusal only warns
install_kishi_rule() {
    kishi_rule > "$work/kishi.rules"
    # shellcheck disable=SC2016 # expanded by the root shell
    if ! run_root sh -c 'install -Dm644 "$1" "$2" && udevadm control --reload-rules && udevadm trigger --action=add --subsystem-match=hidraw' \
        sh "$work/kishi.rules" "$KISHI_RULE"; then
        kishi_note="The Razer Kishi rule was not installed, so a Kishi will not vibrate; run the installer again to retry."
    fi
}

# --- Steam -------------------------------------------------------------------------------------------------------------
# steam_users [all]: every local Steam account's config directory of the system's own Steam; with all also Flathub's. That one gets no
# DELOS entry: its sandbox reaches neither DELOS's folder nor the host's flatpak, so the entry could not start. An old one is removed.
steam_users() {
    local root seen=() resolved user flathub
    flathub=$(realpath -m -- "$HOME/.var/app/com.valvesoftware.Steam")
    for root in "$HOME/.local/share/Steam" "$HOME/.steam/steam" "$HOME/.var/app/com.valvesoftware.Steam/.local/share/Steam"; do
        [[ -d $root/userdata ]] || continue
        resolved=$(realpath -- "$root")
        [[ ${1:-} == all || $resolved/ != "$flathub/"* ]] || continue
        [[ " ${seen[*]} " == *" $resolved "* ]] && continue
        seen+=("$resolved")
        for user in "$resolved"/userdata/[1-9]*/config; do [[ -d $user ]] && printf '%s\n' "$user"; done
    done
}

steam_running() { pgrep -x steam >/dev/null 2>&1; }
steam_flatpak_installed() { flatpak_available && flatpak info com.valvesoftware.Steam >/dev/null 2>&1; }

# steam_offered: whether there is a Steam that DELOS can be added to
steam_offered() { [[ -n $(steam_users) ]] || command -v steam >/dev/null 2>&1; }

# Steam rewrites shortcuts.vdf when it exits: it is closed while DELOS edits the file, then started again
steam_stop() {
    local attempt
    steam_running || return 0
    if command -v steam >/dev/null 2>&1; then steam -shutdown >/dev/null 2>&1 &
    else flatpak run com.valvesoftware.Steam -shutdown >/dev/null 2>&1 &
    fi
    for attempt in $(seq 1 40); do steam_running || return 0; sleep 1; done
    printf 'Steam still runs after %s seconds\n' "$attempt" >>"$log_file"
    return 1
}
steam_start() {
    if command -v steam >/dev/null 2>&1; then setsid -f steam >/dev/null 2>&1
    elif steam_flatpak_installed; then setsid -f flatpak run com.valvesoftware.Steam >/dev/null 2>&1
    fi
}

steam_add() {
    local users=() user appid was_running=0 grid
    mapfile -t users < <(steam_users)
    if (( ! ${#users[@]} )); then
        steam_note="Steam has no signed-in account on this computer, so DELOS was not added to it."
        return 0
    fi
    command -v python3 >/dev/null 2>&1 || { steam_note="Python 3 is missing, so DELOS was not added to Steam."; return 0; }
    steam_running && was_running=1
    steam_stop || { steam_note="Steam did not close, so DELOS was not added to it. Run the installer again with Steam closed."; return 0; }
    for user in "${users[@]}"; do
        appid=$(steam_helper add "$user/shortcuts.vdf" "$STEAM_NAME" "$steam_exe" "$steam_start" "$steam_icon" \
            "$steam_launch" "$steam_flatpak" 2>>"$log_file") || { steam_note="DELOS could not be added to Steam."; continue; }
        grid=$user/grid
        mkdir -p "$grid"
        [[ -f $art/cover.png ]] && cp -- "$art/cover.png" "$grid/${appid}p.png"
        [[ -f $art/wide.png ]] && cp -- "$art/wide.png" "$grid/$appid.png"
        [[ -f $art/hero.png ]] && cp -- "$art/hero.png" "$grid/${appid}_hero.png"
        [[ -f $art/logo.png ]] && cp -- "$art/logo.png" "$grid/${appid}_logo.png"
        printf 'Steam shortcut %s in %s\n' "$appid" "$user" >>"$log_file"
    done
    (( was_running )) && steam_start
    return 0
}

# steam_refresh_art ART: in every account, an earlier release's DELOS artwork (ART/replaced.txt: exactly those bytes) gives way to ART's;
# a player's own picture stays. Steam may run. The same rules as SteamArt.kt, which does it at each start, except in the Flatpak: its
# sandbox does not reach Steam's folders.
steam_refresh_art() {
    local source suffix size hash user file name
    [[ -f $1/replaced.txt ]] || return 0
    while read -r source suffix size hash; do
        [[ -n $source && $source != '#'* && -f $1/$source ]] || continue
        while IFS= read -r user; do
            for file in "$user"/grid/[0-9]*"$suffix"; do
                name=${file##*/}
                [[ ${name%"$suffix"} =~ ^[0-9]+$ && -f $file && ! -L $file ]] || continue
                # The size first: of a player's own pictures not one is read
                [[ $(stat -c %s -- "$file") == "$size" && $(sha256sum < "$file") == "$hash "* ]] || continue
                if ! { cp -- "$1/$source" "$file.delos-new" && chmod --reference="$file" -- "$file.delos-new" &&
                    mv -fT -- "$file.delos-new" "$file"; } 2>/dev/null; then rm -f -- "$file.delos-new"; fi
            done
        done < <(steam_users)
    done < "$1/replaced.txt"
}

steam_remove() {
    local users=() user appid found=0 was_running=0
    mapfile -t users < <(steam_users all)
    command -v python3 >/dev/null 2>&1 || return 0
    for user in "${users[@]}"; do
        [[ -n $(steam_helper find "$user/shortcuts.vdf" "$STEAM_NAME" 2>/dev/null) ]] && found=1
    done
    (( found )) || return 0
    steam_running && was_running=1
    steam_stop || { steam_note="Steam did not close, so the DELOS entry stays in Steam."; return 0; }
    for user in "${users[@]}"; do
        while read -r appid; do
            [[ -n $appid ]] || continue
            rm -f -- "$user/grid/${appid}p.png" "$user/grid/$appid.png" "$user/grid/${appid}_hero.png" \
                "$user/grid/${appid}_logo.png" "$user/grid/${appid}_icon.png"
        done < <(steam_helper remove "$user/shortcuts.vdf" "$STEAM_NAME" 2>>"$log_file")
    done
    (( was_running )) && steam_start
    return 0
}

# Steam's binary shortcuts.vdf: add a DELOS shortcut (or find the one there), list or remove DELOS shortcuts. Everything else
# in the file is written back byte for byte.
steam_helper_source() {
    cat <<'PY'
import os, struct, sys, zlib

def parse(data, pos):
    items = []
    while True:
        kind = data[pos]; pos += 1
        if kind == 0x08:
            return items, pos
        end = data.index(b'\0', pos)
        key = data[pos:end]; pos = end + 1
        if kind == 0x00:
            value, pos = parse(data, pos)
        elif kind == 0x01:
            end = data.index(b'\0', pos)
            value = data[pos:end]; pos = end + 1
        elif kind in (0x02, 0x03):
            value = data[pos:pos + 4]; pos += 4
        elif kind in (0x07, 0x0a):
            value = data[pos:pos + 8]; pos += 8
        else:
            raise ValueError('unknown shortcuts.vdf field type %d' % kind)
        items.append([kind, key, value])

def dump(items):
    out = bytearray()
    for kind, key, value in items:
        out += bytes([kind]) + key + b'\0'
        if kind == 0x00:
            out += dump(value) + b'\x08'
        elif kind == 0x01:
            out += value + b'\0'
        else:
            out += value
    return bytes(out)

def load(path):
    if not os.path.exists(path):
        return [[0x00, b'shortcuts', []]]
    with open(path, 'rb') as stream:
        data = stream.read()
    items, pos = parse(data, 0)
    if pos != len(data) or len(items) != 1 or items[0][0] != 0x00 or items[0][1].lower() != b'shortcuts':
        raise ValueError('not a shortcuts.vdf')
    return items

def field(entry, name):
    for kind, key, value in entry:
        if key.lower() == name.lower():
            return value
    return None

def appid_of(entry):
    value = field(entry, b'appid')
    if value is not None:
        return struct.unpack('<I', value)[0]
    return zlib.crc32((field(entry, b'Exe') or b'') + (field(entry, b'AppName') or b'')) | 0x80000000

def is_delos(entry, name):
    if (field(entry, b'AppName') or b'').lower() != name.lower():
        return False
    exe = field(entry, b'Exe') or b''
    launch = (field(entry, b'LaunchOptions') or b'') + (field(entry, b'FlatpakAppID') or b'')
    return b'delos-linux' in exe or b'io.github.delos_stream.' in launch

def save(path, items):
    if os.path.exists(path) and not os.path.exists(path + '.delos-backup'):
        with open(path, 'rb') as source, open(path + '.delos-backup', 'wb') as backup:
            backup.write(source.read())
    temporary = path + '.delos-new'
    with open(temporary, 'wb') as stream:
        stream.write(dump(items) + b'\x08')
    os.replace(temporary, path)

def main(action, path, name, *rest):
    name = name.encode()
    items = load(path)
    shortcuts = items[0][2]
    delos = [entry for kind, key, entry in shortcuts if kind == 0x00 and is_delos(entry, name)]
    if action == 'find':
        for entry in delos:
            print(appid_of(entry))
    elif action == 'add':
        exe, start, icon, launch, flatpak = (value.encode() for value in rest)
        if delos:
            # The shortcut stays (its id, artwork and play time) but starts this installation: a reinstall in another place
            # or mode left it starting the old one (owner, 2026-12-16, after the preview folder was renamed)
            for entry in delos:
                for key, value in ((b'Exe', exe), (b'StartDir', start), (b'icon', icon), (b'ShortcutPath', b''),
                                   (b'LaunchOptions', launch), (b'FlatpakAppID', flatpak)):
                    item = next((item for item in entry if item[1].lower() == key.lower()), None)
                    if item is None: entry.append([0x01, key, value])
                    else: item[0], item[2] = 0x01, value
            save(path, items)
            print(appid_of(delos[0]))
            return
        appid = zlib.crc32(exe + name) | 0x80000000
        integer = lambda number: struct.pack('<I', number)
        entry = [[0x02, b'appid', integer(appid)], [0x01, b'AppName', name], [0x01, b'Exe', exe],
                 [0x01, b'StartDir', start], [0x01, b'icon', icon], [0x01, b'ShortcutPath', b''],
                 [0x01, b'LaunchOptions', launch], [0x02, b'IsHidden', integer(0)],
                 [0x02, b'AllowDesktopConfig', integer(1)], [0x02, b'AllowOverlay', integer(1)],
                 [0x02, b'OpenVR', integer(0)], [0x02, b'Devkit', integer(0)], [0x01, b'DevkitGameID', b''],
                 [0x02, b'DevkitOverrideAppID', integer(0)], [0x02, b'LastPlayTime', integer(0)],
                 [0x01, b'FlatpakAppID', flatpak], [0x00, b'tags', []]]
        shortcuts.append([0x00, str(len(shortcuts)).encode(), entry])
        save(path, items)
        print(appid)
    elif action == 'remove':
        kept = [item for item in shortcuts if not (item[0] == 0x00 and is_delos(item[2], name))]
        if len(kept) == len(shortcuts):
            return
        for index, item in enumerate(kept):
            item[1] = str(index).encode()
        items[0][2] = kept
        save(path, items)
        for entry in delos:
            print(appid_of(entry))
    else:
        raise SystemExit('unknown action')

main(*sys.argv[1:])
PY
}
steam_helper() { python3 -c "$(steam_helper_source)" "$@"; }

# The sign-ins in every data directory DELOS may use: $XDG_DATA_HOME/delos (the standard and Arch packages, LinuxDataDirs)
# and the Flatpak's own. Each has a sealed record and the key that opens it (FileSeal): PSN for internet play
# (shared_prefs/ps_psn.json, psn_tokens.key) and the Microsoft account of XBOX (shared_prefs/xbox.json, xbox_tokens.key). With
# the latter goes what signing out forgets as well: its consoles (in the same record), its cloud library and its picture.
sign_in_files() {
    local dir
    for dir in "${XDG_DATA_HOME:-$HOME/.local/share}/delos" "$HOME/.var/app/$FLATPAK_ID/data/delos"; do
        printf '%s\n' "$dir/psn_tokens.key" "$dir/shared_prefs/ps_psn.json" \
            "$dir/xbox_tokens.key" "$dir/shared_prefs/xbox.json" "$dir/files/xbox-cloud"
    done
    printf '%s\n' "${XDG_CACHE_HOME:-$HOME/.cache}/delos/xbox" "$HOME/.var/app/$FLATPAK_ID/cache/delos/xbox"
}

# Removing DELOS signs it out, as uninstalling does on Android and Apple, while settings and paired consoles stay
# (lead, 2026-12-13): a sign-in must not outlive the app that was trusted with it.
remove_sign_ins() {
    local file
    while IFS= read -r file; do rm -rf -- "$file"; done < <(sign_in_files)
}

# --- Flows -------------------------------------------------------------------------------------------------------------
uninstall_delos() {
    local removed=()
    no_way_back
    progress_begin "Removing DELOS"
    progress 10 "Removing DELOS"
    if installed_portable; then
        (
            exec 9>"$portable_root.install.lock"
            flock -n 9 || exit 75
            rm -rf -- "$portable_root"
            # The retained version, rollback link, recovery helper, an unfinished transaction and the native caches moved aside
            rm -rf -- "$portable_root".version.* "$portable_root.transaction" "${XDG_CACHE_HOME:-$HOME/.cache}/delos"/native.before-install.*
            rm -f -- "$portable_root.rollback" "$portable_root.recovery.sh"
            rm -f -- "${XDG_DATA_HOME:-$HOME/.local/share}/applications/delos-linux.desktop"
            rm -f -- "$portable_root.install.lock"
        ) || fail "Another DELOS installation is active; portable removal was refused."
        removed+=("standard install")
    fi
    if installed_flatpak; then
        run flatpak uninstall --user -y "$FLATPAK_ID" || fail "Flatpak could not remove DELOS."
        removed+=("Flatpak")
    fi
    if installed_pacman; then
        progress 40 "Removing the Arch package (your password may be asked)"
        run_root pacman -R --noconfirm "$ARCH_PACKAGE" || fail "pacman could not remove the DELOS package."
        removed+=("Arch package")
    fi
    # Right after the app and also without one: an earlier removal that ended too soon may have left them
    remove_sign_ins
    if [[ -f $KISHI_RULE ]]; then
        progress 60 "Removing the Razer Kishi rule (your password may be asked)"
        run_root rm -f -- "$KISHI_RULE" || true
    fi
    progress 70 "Removing DELOS from Steam"
    steam_remove
    progress 100 "Done"
    progress_end
    if [[ $backend == machine ]]; then
        [[ -n $steam_note ]] && printf 'note %s\n' "$steam_note"
        printf 'done removed\n'
        return 0
    fi
    if (( ${#removed[@]} )); then
        say "DELOS was removed (${removed[*]}).${steam_note:+ $steam_note} Your DELOS settings and paired PCs stay in your home folder; DELOS is signed out of PSN and XBOX."
    else
        say "DELOS is not installed.${steam_note:+ $steam_note}"
    fi
}

# The helper lives outside the exchanged application; even an older rollback app can be restored again.
rollback_delos() {
    [[ $mode == ask || $mode == auto || $mode == portable ]] || fail "Rollback selects a portable installation. Use a verified older package for other formats."
    [[ -f $portable_root.recovery.sh ]] || fail "No retained portable rollback helper is available."
    run bash "$portable_root.recovery.sh" --rollback --no-steam || fail "Rollback failed; the current installation was retained."
    say "The previous portable installation was restored. Settings were retained."
}

install_delos() {
    local system=$1 pretty=$2 options=() steam_found=0
    if [[ $mode == ask ]]; then
        options=(portable "Standard (recommended): DELOS with its own libraries, in your home folder")
        flatpak_available && options+=(flatpak "Flatpak: DELOS on the Freedesktop runtime, in its own sandbox")
        pacman_available "$system" && options+=(pacman "Arch package (pacman): DELOS with this system's libraries; asks for your password")
        mode=$(choose "Found: $pretty"$'\n\n'"How should DELOS be installed?" portable "${options[@]}") || exit 1
    fi
    [[ $mode == auto ]] && mode=portable
    case $mode in
        flatpak) flatpak_available || fail "Flatpak is not installed on this system." ;;
        pacman) pacman_available "$system" || fail "The Arch package needs an Arch-based system with pacman and a writable system." ;;
    esac
    steam_offered && steam_found=1
    local offered=() chosen
    if [[ $steam == ask ]]; then
        steam=no
        if (( steam_found )); then
            offered+=(steam "Add DELOS to Steam with its artwork: it shows in the library, Big Picture and Game Mode (Steam closes for a moment and starts again)" ON)
        fi
    fi
    if [[ $kishi == ask ]]; then
        kishi=no
        if [[ $mode != pacman ]] && ! kishi_rule_installed; then
            offered+=(kishi "Razer Kishi V3 Pro or Pro XL by cable: let DELOS make it vibrate (adds a small device rule; asks for your password)" OFF)
        fi
    fi
    if (( ${#offered[@]} )); then
        chosen=" $(extras "Optional extras: untick what you do not want, then Install." "${offered[@]}") "
        if [[ $chosen == *" steam "* ]]; then steam=yes; fi
        if [[ $chosen == *" kishi "* ]]; then kishi=yes; fi
    fi

    progress_begin "Installing DELOS"
    progress 5 "Reading the DELOS release"
    [[ -n $from ]] || release_assets
    progress 15 "Downloading DELOS"
    case $mode in
        portable) install_portable ;;
        pacman) install_pacman ;;
        flatpak) install_flatpak ;;
    esac
    installed_mode=$mode
    if [[ $kishi == yes && $mode != pacman ]]; then
        progress 80 "Adding the Razer Kishi rule (your password may be asked)"
        install_kishi_rule
    fi
    if [[ $steam == yes ]]; then
        progress 85 "Adding DELOS to Steam"
        steam_add
    fi
    steam_refresh_art "$art" || true
    progress 100 "Done"
    progress_end
    if [[ $backend == machine ]]; then
        [[ -n $steam_note ]] && printf 'note %s\n' "$steam_note"
        [[ -n $kishi_note ]] && printf 'note %s\n' "$kishi_note"
        printf 'done installed\n'
    fi
    if [[ $launch == ask ]]; then
        if ask "DELOS is installed.${steam_note:+ $steam_note}${kishi_note:+ $kishi_note}"$'\n\n'"Start DELOS now?"; then launch=yes; else launch=no; fi
    else
        printf 'DELOS is installed (%s).%s%s\n' "$mode" "${steam_note:+ $steam_note}" "${kishi_note:+ $kishi_note}"
    fi
    [[ $launch == yes ]] && start_delos
    return 0
}

# installed_version MODE: the version of DELOS installed that way, empty when it cannot be read
installed_version() {
    case $1 in
        portable) sed -n 's/.*-Djpackage\.app-version=\([0-9][0-9.]*\).*/\1/p' "$portable_root/bin/delos-linux" 2>/dev/null | head -n1 ;;
        pacman) pacman -Q "$ARCH_PACKAGE" 2>/dev/null | awk '{ sub(/-[0-9]+$/, "", $2); print $2 }' ;;
        flatpak) flatpak info --user "$FLATPAK_ID" 2>/dev/null | sed -n 's/^ *Version: *\([0-9][0-9.]*\).*/\1/p' | head -n1 ;;
    esac
}

# status_report SYSTEM PRETTY: what the window needs to choose its pages, one key=value per line (values on one line)
status_report() {
    local mode steam_found=0
    printf 'system=%s\npretty=%s\n' "$1" "$2"
    for mode in portable flatpak pacman; do
        if "installed_$mode"; then printf 'installed=%s\nversion.%s=%s\n' "$mode" "$mode" "$(installed_version "$mode")"; fi
    done
    flatpak_available && printf 'offer=flatpak\n'
    pacman_available "$1" && printf 'offer=pacman\n'
    steam_offered && steam_found=1
    printf 'steam=%s\nkishi_rule=%s\n' "$steam_found" "$(kishi_rule_installed && echo 1 || echo 0)"
    # In a subshell: fail() ends it when GitHub cannot be reached, and the newest release is then just not known
    printf 'newest=%s\n' "$(release_assets >/dev/null 2>&1; printf '%s' "$release_tag")"
}

# installer_window: opens the DELOS installer window (DELOS-STREAM/DELOS-linux#45) and does not return when it opens. An installed
# standard or Arch DELOS whose bundle has the window opens it at once; otherwise the newest standard package is downloaded and
# checked under a small system progress bar, and its DELOS opens the window, which installs that same package without downloading
# it again. Returns when the window cannot open, so the dialogs take over.
installer_window() {
    local root archive
    for root in "$portable_root" /opt/delos-linux; do
        if [[ -x $root/bin/delos-linux && -f $root/delos-installer.sh ]] && grep -q '^installer_window()' "$root/delos-installer.sh"; then
            printf 'Opening the installer window of %s\n' "$root" >>"$log_file"
            trap - EXIT
            rm -rf -- "$work"
            exec "$root/bin/delos-linux" --installer --installer-script "$root/delos-installer.sh"
        fi
    done
    progress_begin "Opening the DELOS installer"
    progress 5 "Reading the newest DELOS release"
    release_assets
    progress 15 "Downloading DELOS (it then installs from this download)"
    obtain 'delos-linux-*-x86_64.tar.gz'
    archive=$obtained
    progress 85 "Opening the installer"
    mkdir "$work/window"
    run tar -xzf "$archive" -C "$work/window" || { progress_end; return 0; }
    root=$(find "$work/window" -mindepth 1 -maxdepth 1 -type d -print -quit)
    progress_end
    [[ -x $root/bin/delos-linux && -f $root/delos-installer.sh ]] || return 0
    # The window deletes this folder when it closes
    trap - EXIT
    exec "$root/bin/delos-linux" --installer --installer-script "$root/delos-installer.sh" --installer-from "$work" --installer-work "$work"
}

main() {
    local system pretty state choice
    parse_args "$@"
    if [[ $action == help ]]; then usage; return 0; fi
    # Before the log is begun anew: it keeps the last installation's
    if [[ $action == refresh-art ]]; then steam_refresh_art "$(dirname -- "${BASH_SOURCE[0]}")/steam-art"; return 0; fi
    [[ $(uname -m) == x86_64 ]] || { printf 'DELOS for Linux needs an x86-64 computer; this one is %s.\n' "$(uname -m)" >&2; exit 1; }
    choose_ui
    state=${XDG_STATE_HOME:-$HOME/.local/state}/delos
    mkdir -p "$state"
    log_file=$state/installer.log
    : >"$log_file"
    work=$(mktemp -d "${TMPDIR:-/tmp}/delos-installer.XXXXXX")
    trap 'progress_end; rm -rf -- "$work"' EXIT
    system=$(detect_system /etc/os-release)
    pretty=$(os_field /etc/os-release PRETTY_NAME || printf 'Linux')
    if [[ $action == status ]]; then status_report "$system" "$pretty"; return 0; fi
    printf 'DELOS installer on %s (%s), mode %s\n' "$pretty" "$system" "$mode" >>"$log_file"
    # On a desktop, with nothing chosen on the command line: the DELOS window instead of the dialogs
    if [[ $action == install && ( $backend == kdialog || $backend == zenity ) && $classic == 0 && $mode == ask && -z $from ]]; then
        installer_window
    fi
    steam_note=
    kishi_note=
    if [[ $action == install && $backend != none ]] && { installed_portable || installed_flatpak || installed_pacman; }; then
        choice=$(choose "Found: $pretty"$'\n\n'"DELOS is already installed." update \
            update "Update or reinstall DELOS" uninstall "Remove DELOS") || exit 1
        if [[ $choice == uninstall ]]; then action=uninstall; fi
    elif [[ $action == install && $backend != none ]]; then
        say "Welcome to the DELOS installer."$'\n\n'"Found: $pretty"
    fi
    case $action in
        uninstall) uninstall_delos ;;
        rollback) rollback_delos ;;
        *) install_delos "$system" "$pretty" ;;
    esac
}

# Sourced by the tests with DELOS_INSTALLER_NO_MAIN=1. Standard input is closed for main: under `curl | bash` it is the script.
if [[ ${DELOS_INSTALLER_NO_MAIN:-} != 1 ]]; then
    main "$@" </dev/null
fi
