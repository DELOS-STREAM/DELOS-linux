#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Prints the engine A/B (DELOS-STREAM/DELOS-linux#3) side by side: the last "[A/B native] summary" and the last
# "[A/B worker] summary" line of DELOS's diagnostic log, metric by metric (average and worst sample of each), with the
# worker's own Moonlight Qt numbers. Usage: delos-ab-report.sh [DIAGNOSTICS_DIR]
# (default: $XDG_DATA_HOME/delos/files/diagnostics, else ~/.local/share/delos/files/diagnostics).
set -euo pipefail

dir="${1:-${XDG_DATA_HOME:-$HOME/.local/share}/delos/files/diagnostics}"
logs=()
for name in diag-1.log diag-0.log; do
    [[ -f "$dir/$name" ]] && logs+=("$dir/$name")
done
if [[ ${#logs[@]} -eq 0 ]]; then
    echo "No diagnostic log in $dir" >&2
    exit 1
fi

cat "${logs[@]}" | awk '
    function keep(engine, line,    rest, n, parts, i, kv) {
        rest = substr(line, index(line, "] summary ") + 10)
        n = split(rest, parts, " ")
        for (i = 1; i <= n; i++) {
            split(parts[i], kv, "=")
            if (kv[1] != "") value[engine, kv[1]] = kv[2]
        }
        found[engine] = 1
    }
    /\[A\/B native\] summary / { delete_engine("native"); keep("native", $0) }
    /\[A\/B worker\] summary / { delete_engine("worker"); keep("worker", $0) }
    /\[A\/B [a-z]+\] run: .* on .* for / { runs = runs "\n  " substr($0, index($0, "[A/B")) }
    function delete_engine(engine,    k, parts) {
        for (k in value) { split(k, parts, SUBSEP); if (parts[1] == engine) delete value[k] }
    }
    function show(engine, key) { return ((engine, key) in value) ? value[engine, key] : "-" }
    END {
        if (!found["native"] && !found["worker"]) { print "No [A/B] summary in the log yet"; exit 1 }
        if (runs != "") print "Runs:" runs "\n"
        printf "%-18s %14s %14s %14s %14s\n", "metric", "native avg", "native worst", "worker avg", "worker worst"
        n = split("duration samples drops stalls", head, " ")
        for (i = 1; i <= n; i++) printf "%-18s %14s %14s %14s %14s\n", head[i], show("native", head[i]), "", show("worker", head[i]), ""
        m = split("receivedFps decodedFps drawnFps onePercentLowFps decodeMs frameWaitMs frameWaitP95Ms renderMs lossPct jitterDropPct rttMs rttVarMs hostMs cpuPct", names, " ")
        for (i = 1; i <= m; i++) {
            k = names[i]
            printf "%-18s %14s %14s %14s %14s\n", k, show("native", k ".avg"), show("native", k ".worst"), show("worker", k ".avg"), show("worker", k ".worst")
        }
        print "\nfps: higher is better (worst = lowest sample); the rest: lower is better (worst = highest sample)."
        print "native frameWait = decoded frame until DELOS drew it; worker frameWait = Moonlight Qt frame queue delay,"
        print "worker renderMs = Moonlight Qt rendering time incl. V-sync. cpuPct = % of one core (native: the DELOS"
        print "process; worker: the Moonlight Qt process)."
    }
'
