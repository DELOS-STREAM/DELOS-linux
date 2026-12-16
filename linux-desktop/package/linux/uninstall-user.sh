#!/usr/bin/env bash
set -euo pipefail

install_root="$HOME/.local/opt/delos-linux"
mkdir -p "$(dirname -- "$install_root")"
exec 9>"$install_root.install.lock"
flock -n 9 || { printf 'Another DELOS installation is active; removal was refused\n' >&2; exit 75; }
rm -rf -- "$install_root"
rm -f -- "${XDG_DATA_HOME:-$HOME/.local/share}/applications/delos-linux.desktop"
# The PSN sign-in of internet play goes with the app (as delos-installer.sh --uninstall); settings and paired consoles stay
data="${XDG_DATA_HOME:-$HOME/.local/share}/delos"
rm -f -- "$data/psn_tokens.key" "$data/shared_prefs/ps_psn.json"
printf 'Removed DELOS application files and launcher, and signed DELOS out of PSN.\n'
printf 'The shared DELOS cache, settings and paired consoles were retained.\n'
