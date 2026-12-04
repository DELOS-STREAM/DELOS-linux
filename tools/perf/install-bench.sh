#!/bin/sh
# Builds the bench APK (docs/gui/PERFORMANCE.md), signs it with the local debug key and installs it over the debug app.
#   tools/perf/install-bench.sh <adb serial> [abi] [-Pdelos.readableProfile]
# abi: armeabi-v7a (TVs, default) or arm64-v8a.
set -e
serial=${1:?adb serial}
abi=${2:-armeabi-v7a}
shift; [ $# -gt 0 ] && shift
root=$(cd "$(dirname "$0")/../.." && pwd)
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
apksigner=$(ls "$sdk"/build-tools/*/apksigner | sort -V | tail -1)
cd "$root"
./gradlew :app:assembleBench -q "$@"
out=$(mktemp -d)/delos-bench.apk
"$apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android \
    --out "$out" "app/build/outputs/apk/bench/app-$abi-bench-unsigned.apk"
"$sdk/platform-tools/adb" -s "$serial" install -r "$out"
