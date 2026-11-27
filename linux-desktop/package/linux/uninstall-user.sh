#!/usr/bin/env bash
set -euo pipefail

rm -rf -- "$HOME/.local/opt/delos-linux-preview"
rm -f -- "$HOME/.local/share/applications/delos-linux-preview.desktop"
printf 'Removed DELOS Linux Preview application files and launcher.\n'
printf 'The shared DELOS cache and XDG configuration were retained.\n'
