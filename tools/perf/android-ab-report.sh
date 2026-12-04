#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# The Android A/B measurement (DELOS-android #173; docs/STREAM_QUALITY.md, "A/B measurement"): prints the last measured streams'
# "[A/B android] summary" lines metric by metric, side by side, each under its "run:" line (what it measured).
#
#   tools/perf/android-ab-report.sh [-s ADB_SERIAL] [-n RUNS] [LOG_FILE]
#
# Reads LOG_FILE (a saved `adb logcat -s DelosAB` or the diagnostic log), else the device's logcat. RUNS defaults to 2.
set -eu
serial=""
runs=2
while [ $# -gt 0 ]; do
    case "$1" in
        -s) serial=$2; shift 2 ;;
        -n) runs=$2; shift 2 ;;
        *) break ;;
    esac
done
if [ $# -gt 0 ]; then
    text=$(cat "$1")
else
    adb=${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb
    command -v "$adb" >/dev/null 2>&1 || adb=adb
    if [ -n "$serial" ]; then text=$("$adb" -s "$serial" logcat -d -s DelosAB); else text=$("$adb" logcat -d -s DelosAB); fi
fi
printf '%s\n' "$text" | awk -v want="$runs" '
    /\[A\/B android\] run: / { run = substr($0, index($0, "run: ") + 5) }
    /\[A\/B android\] summary / {
        n++
        title[n] = run
        rest = substr($0, index($0, "] summary ") + 10)
        k = split(rest, parts, " ")
        for (i = 1; i <= k; i++) { split(parts[i], kv, "="); if (kv[1] != "") value[n, kv[1]] = kv[2] }
        run = ""
    }
    function show(r, key) { return ((r, key) in value) ? value[r, key] : "-" }
    END {
        if (n == 0) { print "No [A/B android] summary in the log yet"; exit 1 }
        first = n - want + 1; if (first < 1) first = 1
        for (r = first; r <= n; r++) printf "run %d: %s\n", r - first + 1, (title[r] != "" ? title[r] : "(no run line)")
        printf "\n%-20s", "metric"
        for (r = first; r <= n; r++) printf " %10s %10s", "run" (r - first + 1) " avg", "worst"
        printf "\n"
        m = split("duration samples drops stalls", head, " ")
        for (i = 1; i <= m; i++) {
            printf "%-20s", head[i]
            for (r = first; r <= n; r++) printf " %10s %10s", show(r, head[i]), ""
            printf "\n"
        }
        m = split("receivedFps decodedFps drawnFps onePercentLowFps decodeMs handOffMs frameWaitMs frameWaitP95Ms presentMs toPresentMs toPresentP95Ms lossPct rttMs rttVarMs hostMs cpuPct", names, " ")
        for (i = 1; i <= m; i++) {
            printf "%-20s", names[i]
            for (r = first; r <= n; r++) printf " %10s %10s", show(r, names[i] ".avg"), show(r, names[i] ".worst")
            printf "\n"
        }
        print "\nfps: higher is better (worst = lowest sample); the rest: lower is better (worst = highest sample); - = not measured."
        print "frameWait = left the codec until handed to the display (its release or later render timestamp);"
        print "toPresent = left the codec until the display presented it (direct output only)."
    }
'
