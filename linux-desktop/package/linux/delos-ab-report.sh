#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# The engine A/B (DELOS-STREAM/DELOS-linux#3).
#
#   delos-ab-report.sh [DIAGNOSTICS_DIR]
#       Prints the last "[A/B native] summary" and the last "[A/B worker] summary" line of DELOS's diagnostic log side by side,
#       metric by metric (average and worst sample of each), with the worker's own Moonlight Qt numbers.
#   delos-ab-report.sh run MANIFEST [DIAGNOSTICS_DIR]
#       Runs the measured streams a manifest describes: `repeats` rounds of both engines, the order rotated every round (native
#       first, then worker first, ...) so warm-up and temperature do not favour one engine. Each run is
#       `delos --fullscreen --ab-stream duration_s --engine E --app APP`. The manifest, the runs and their summaries go to a private
#       results directory, and the runs are reported at the end.
#   delos-ab-report.sh runs RESULTS_DIR
#       Reports a results directory again.
#
# DIAGNOSTICS_DIR defaults to $XDG_DATA_HOME/delos/files/diagnostics, else ~/.local/share/delos/files/diagnostics.
# The manifest is a key=value file (# comments). Required: the conditions host_label, scene, resolution, fps, codec, bitrate_kbps,
# display_hz, pacing, duration_s, and repeats. Optional: app (Desktop), delos (the launcher, `delos`), pause_s (30, between runs),
# out (~/delos-ab/<time>). The conditions are what the run is meant to measure; each run's own "Starting ..." line shows the
# settings DELOS really used. The manifest fields and the rotation follow Lee's (@waspsoton) tools/benchmark.py (lee/backend-fixes).
set -euo pipefail

default_dir="${XDG_DATA_HOME:-$HOME/.local/share}/delos/files/diagnostics"

# The diagnostic log, oldest part first
log_text() {
    local dir=$1 name found=0
    for name in diag-1.log diag-0.log; do
        if [[ -f "$dir/$name" ]]; then cat "$dir/$name"; found=1; fi
    done
    [[ $found -eq 1 ]]
}

# The last line of the log that matches the regular expression $2 (empty when none)
last_line() {
    { log_text "$1" 2>/dev/null || true; } | grep -E -- "$2" | tail -n 1 || true
}

side_by_side() {
    awk '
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
        m = split("receivedFps decodedFps drawnFps onePercentLowFps decodeMs handOffMs frameWaitMs frameWaitP95Ms renderMs lossPct jitterDropPct rttMs rttVarMs hostMs cpuPct", names, " ")
        for (i = 1; i <= m; i++) {
            k = names[i]
            printf "%-18s %14s %14s %14s %14s\n", k, show("native", k ".avg"), show("native", k ".worst"), show("worker", k ".avg"), show("worker", k ".worst")
        }
        print "\nfps: higher is better (worst = lowest sample); the rest: lower is better (worst = highest sample)."
        print "native frameWait = decoded frame until DELOS began drawing it; worker frameWait = Moonlight Qt frame queue delay,"
        print "renderMs = draw until the swap returned (native: DELOS window frame; worker: Moonlight Qt rendering time incl."
        print "V-sync). cpuPct = % of one core (native: the DELOS"
        print "process; worker: the Moonlight Qt process)."
    }
    '
}

# The value of manifest key $2 in file $1 (empty when missing)
manifest_value() {
    awk -F= -v key="$2" '
        /^[[:space:]]*#/ { next }
        { k = $1; gsub(/^[[:space:]]+|[[:space:]]+$/, "", k) }
        k == key { v = substr($0, index($0, "=") + 1); gsub(/^[[:space:]]+|[[:space:]]+$/, "", v); value = v }
        END { print value }
    ' "$1"
}

CONDITIONS="host_label scene resolution fps codec bitrate_kbps display_hz pacing duration_s"

# A fingerprint of the DELOS build that ran: its application jars beside the launcher, else the launcher itself
build_sha256() {
    local launcher app_dir
    launcher=$(command -v -- "$1" 2>/dev/null) || { echo "-"; return; }
    launcher=$(realpath -- "$launcher")
    app_dir="$(dirname -- "$(dirname -- "$launcher")")/lib/app"
    if compgen -G "$app_dir/*.jar" >/dev/null; then
        (cd "$app_dir" && sha256sum -- *.jar) | sha256sum | cut -d' ' -f1
    else
        sha256sum -- "$launcher" | cut -d' ' -f1
    fi
}

run_manifest() {
    local manifest=$1 dir=$2 key value repeats duration app delos pause out run=0 round engine order status started summary before
    [[ -f "$manifest" ]] || { echo "No manifest $manifest" >&2; exit 2; }
    for key in $CONDITIONS repeats; do
        [[ -n "$(manifest_value "$manifest" "$key")" ]] || { echo "The manifest has no $key" >&2; exit 2; }
    done
    repeats=$(manifest_value "$manifest" repeats)
    duration=$(manifest_value "$manifest" duration_s)
    [[ "$repeats" =~ ^[1-9][0-9]*$ ]] || { echo "repeats must be a whole number of at least 1" >&2; exit 2; }
    [[ "$duration" =~ ^[0-9]+$ ]] || { echo "duration_s must be a whole number of seconds" >&2; exit 2; }
    app=$(manifest_value "$manifest" app); app=${app:-Desktop}
    delos=$(manifest_value "$manifest" delos); delos=${delos:-delos}
    pause=$(manifest_value "$manifest" pause_s); pause=${pause:-30}
    [[ "$pause" =~ ^[0-9]+$ ]] || { echo "pause_s must be a whole number of seconds" >&2; exit 2; }
    out=$(manifest_value "$manifest" out); out=${out:-$HOME/delos-ab/$(date -u +%Y%m%dT%H%M%SZ)}
    out=${out/#\~/$HOME}
    # The results stay the owner's: logs can name the PC and its address
    mkdir -m 700 -p -- "$(dirname -- "$out")"
    mkdir -m 700 -- "$out" || { echo "The results directory $out already exists; choose another" >&2; exit 2; }
    umask 077
    {
        grep -v -E '^[[:space:]]*(#|$)' "$manifest"
        echo "started=$(date -u +%FT%TZ)"
        echo "kernel=$(uname -r)"
        echo "session=${XDG_SESSION_TYPE:-}"
        echo "delos_sha256=$(build_sha256 "$delos")"
    } > "$out/manifest.txt"
    printf 'run\tround\tengine\texit\tstarted\tsettings\tsummary\n' > "$out/runs.tsv"
    for ((round = 0; round < repeats; round++)); do
        # The order turns every round, as in Lee's benchmark.py
        if ((round % 2 == 0)); then order="native worker"; else order="worker native"; fi
        for engine in $order; do
            ((run > 0 && pause > 0)) && sleep "$pause"
            before=$(last_line "$dir" "\[A/B $engine\] summary ")
            started=$(date -u +%FT%TZ)
            echo "Run $run (round $round): $engine for $duration s" >&2
            status=0
            "$delos" --fullscreen --ab-stream "$duration" --engine "$engine" --app "$app" > "$(printf '%s/run-%03d-%s.log' "$out" "$run" "$engine")" 2>&1 || status=$?
            summary=$(last_line "$dir" "\[A/B $engine\] summary ")
            # No new summary line: the run measured nothing
            [[ "$summary" == "$before" ]] && summary=""
            summary=${summary#*] summary }
            settings=$(last_line "$dir" "Starting .* engine: $engine")
            settings=${settings#*Starting }
            printf '%d\t%d\t%s\t%d\t%s\t%s\t%s\n' "$run" "$round" "$engine" "$status" "$started" "$settings" "$summary" >> "$out/runs.tsv"
            run=$((run + 1))
        done
    done
    echo "Results: $out" >&2
    report_runs "$out"
}

# Each run's main numbers, then each engine's mean over its runs with a summary; fails when a run has no summary
report_runs() {
    local out=$1
    [[ -f "$out/runs.tsv" ]] || { echo "No runs.tsv in $out" >&2; exit 2; }
    echo "Conditions:"
    sed 's/^/  /' "$out/manifest.txt"
    echo
    awk -F'\t' '
    BEGIN { split("drawnFps.avg onePercentLowFps.avg decodeMs.avg frameWaitMs.avg cpuPct.avg stalls", shown, " ") }
    NR == 1 { next }
    {
        delete v
        n = split($7, parts, " ")
        for (i = 1; i <= n; i++) { split(parts[i], kv, "="); v[kv[1]] = kv[2] }
        if (!header) {
            printf "%-4s %-6s %-7s %-5s", "run", "round", "engine", "exit"
            for (i = 1; i <= 6; i++) printf " %20s", shown[i]
            printf "\n"; header = 1
        }
        printf "%-4s %-6s %-7s %-5s", $1, $2, $3, $4
        for (i = 1; i <= 6; i++) {
            k = shown[i]
            if (k in v) { printf " %20s", v[k]; sum[$3, k] += v[k]; count[$3, k]++ } else printf " %20s", "-"
        }
        if ($7 == "") { printf "  (no summary)"; missing = 1 }
        printf "\n"
        engines[$3] = 1
    }
    END {
        if (!header) { print "No runs yet"; exit 1 }
        printf "\n%-24s", "mean over runs"
        for (i = 1; i <= 6; i++) printf " %20s", shown[i]
        printf "\n"
        for (e in engines) {
            printf "%-24s", e
            for (i = 1; i <= 6; i++) {
                k = shown[i]
                if (count[e, k] > 0) printf " %20.2f", sum[e, k] / count[e, k]; else printf " %20s", "-"
            }
            printf "\n"
        }
        print "\nEvery run'"'"'s full summary and the settings DELOS used are in runs.tsv."
        # A run that measured nothing makes the whole set incomplete
        if (missing) exit 1
    }
    ' "$out/runs.tsv"
}

case "${1:-}" in
    run)
        [[ $# -ge 2 ]] || { echo "Usage: delos-ab-report.sh run MANIFEST [DIAGNOSTICS_DIR]" >&2; exit 2; }
        run_manifest "$2" "${3:-$default_dir}"
        ;;
    runs)
        [[ $# -ge 2 ]] || { echo "Usage: delos-ab-report.sh runs RESULTS_DIR" >&2; exit 2; }
        report_runs "$2"
        ;;
    *)
        dir="${1:-$default_dir}"
        if ! log_text "$dir" > /dev/null; then
            echo "No diagnostic log in $dir" >&2
            exit 1
        fi
        log_text "$dir" | side_by_side
        ;;
esac
