#!/usr/bin/env bash
set -euo pipefail

rm -rf -- "$HOME/.local/opt/delos-linux-preview"
rm -f -- "$HOME/.local/share/applications/delos-linux-preview.desktop"
# The PSN sign-in of internet play goes with the app (as delos-installer.sh --uninstall); settings and paired consoles stay
data="${XDG_DATA_HOME:-$HOME/.local/share}/delos"
rm -f -- "$data/psn_tokens.key" "$data/shared_prefs/ps_psn.json"
printf 'Removed DELOS application files and launcher, and signed DELOS out of PSN.\n'
printf 'The shared DELOS cache, settings and paired consoles were retained.\n'
