#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Runs COMMAND and runs it again (at most three times) when it failed on a download, e.g. Maven Central's "429 Too Many
# Requests" while Gradle resolves dependencies in the release workflow. Any other failure ends at once.
# Usage: retry-network.sh COMMAND [ARGUMENT]...
set -uo pipefail

log=$(mktemp "${TMPDIR:-/tmp}/retry-network.XXXXXX")
trap 'rm -f -- "$log"' EXIT
for attempt in 1 2 3; do
    "$@" 2>&1 | tee "$log"
    status=${PIPESTATUS[0]}
    (( status == 0 )) && exit 0
    grep -Eq 'status code (429|5[0-9][0-9])|Could not (GET|HEAD) |Connection reset|Read timed out|connect timed out' "$log" || exit "$status"
    (( attempt < 3 )) && { printf 'retry-network: a download failed; trying again in 90 s (attempt %d of 3)\n' "$((attempt + 1))"; sleep 90; }
done
exit "$status"
