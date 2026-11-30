#!/usr/bin/env bash
set -euo pipefail

script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
if [[ -x "$script_dir/delos-linux-preview" ]]; then
    app="$script_dir/delos-linux-preview"
elif [[ -x "$script_dir/bin/delos-linux-preview" ]]; then
    app="$script_dir/bin/delos-linux-preview"
elif [[ -x "$script_dir/../bin/delos-linux-preview" ]]; then
    app="$script_dir/../bin/delos-linux-preview"
else
    app="$script_dir/bin/delos-linux-preview"
fi
app=$(realpath -- "$app")
if [[ ! -x "$app" ]]; then
    printf 'DELOS launcher not found or not executable: %s\n' "$app" >&2
    exit 127
fi

state_home=${XDG_STATE_HOME:-"$HOME/.local/state"}
log_dir="$state_home/delos-linux-preview/logs"
mkdir -p -- "$log_dir"
timestamp=$(date -u +%Y%m%dT%H%M%SZ)
log_file="$log_dir/delos-$timestamp.log"
fatal_error_file="$log_dir/hs_err_pid%p-$timestamp.log"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:ErrorFile=$fatal_error_file"

printf '[DELOS diagnostics] launch=%s\n' "$(date --iso-8601=seconds)" | tee -a "$log_file"
printf '[DELOS diagnostics] application=%s\n' "$app" | tee -a "$log_file"
printf '[DELOS diagnostics] Kotlin/native stdout and stderr: %s\n' "$log_file" | tee -a "$log_file"
printf '[DELOS diagnostics] HotSpot fatal-error report pattern: %s\n' "$fatal_error_file" | tee -a "$log_file"

set +e
"$app" "$@" 2>&1 | tee -a "$log_file"
app_status=${PIPESTATUS[0]}
set -e

printf '[DELOS diagnostics] process exit=%s status=%d\n' "$(date --iso-8601=seconds)" "$app_status" | tee -a "$log_file"
exit "$app_status"
