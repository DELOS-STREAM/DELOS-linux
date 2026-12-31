#!/bin/sh
# Throws broken input at everything of app/src/main/jni/xbox-transport that reads the network, with libFuzzer under the address and undefined-behaviour
# sanitizers: media (packets, pictures, RTCP), input (the server's packets and the sending loop), receiver (RTP and RTCP into the transport itself) and
# sdp (the answer and the candidates). What it learned stays in the work directory for the next run; an input that breaks something is written to crash/.
#
# Usage: sh tools/xbox/fuzz-transport.sh [seconds for each, default 600] [media|input|receiver|sdp]...
#   Needs a clang with libFuzzer (Apple's has none): LLVM_BIN, by default Homebrew's. receiver and sdp need: sh tools/xbox/build-transport-libs.sh host
set -eu
root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
src=$root/app/src/main/jni/xbox-transport
work=${XBOX_BUILD_DIR:-$root/build/xbox-transport}
llvm=${LLVM_BIN:-/opt/homebrew/opt/llvm/bin}
libs=$work/out/host/lib
seconds=${1:-600}
[ "$#" -eq 0 ] || shift
[ "$#" -gt 0 ] || set -- media input receiver sdp
mkdir -p "$work/fuzz/crash"
flags="-g -O2 -Wall -Wextra -fsanitize=fuzzer,address,undefined -fno-sanitize-recover=undefined"
[ "$(uname)" != Darwin ] || flags="$flags -isysroot $(xcrun --show-sdk-path)"

for name in "$@"; do
    out=$work/fuzz/$name
    case $name in
        media) "$llvm/clang" -std=c11 $flags "$src/xs_rtp.c" "$src/xs_h264.c" "$src/xs_rate.c" "$src/tests/fuzz_media.c" -o "$out" ;;
        input) "$llvm/clang" -std=c11 $flags "$src/xs_input.c" "$src/tests/fuzz_input.c" -o "$out" ;;
        receiver | sdp)
            for unit in xs_rtp xs_input xs_h264 xs_rate; do "$llvm/clang" -std=c11 $flags -fsanitize=fuzzer-no-link -fno-sanitize=fuzzer -c "$src/$unit.c" -o "$out.$unit.o"; done
            "$llvm/clang++" -std=c++17 $flags -DRTC_STATIC -DRTC_ENABLE_WEBSOCKET=0 -DRTC_ENABLE_MEDIA=1 "-I$work/libdatachannel/include" "$src/tests/fuzz_$name.cpp" "$out".*.o \
                "$libs/libdatachannel.a" "$libs/libjuice.a" "$libs/libsrtp2.a" "$libs/libusrsctp.a" "$libs/libssl.a" "$libs/libcrypto.a" -lpthread -o "$out" ;;
        *) echo "unknown fuzzer $name" >&2; exit 2 ;;
    esac
    mkdir -p "$out.corpus"
    # The library's own code has no annotations for the containers it shares with ours
    ASAN_OPTIONS=detect_leaks=0:detect_container_overflow=0 "$out" -max_total_time="$seconds" -max_len=6000 -timeout=30 -artifact_prefix="$work/fuzz/crash/$name-" "$out.corpus" 2> "$out.log" ||
        { tail -n 40 "$out.log" >&2; exit 1; }
    echo "$name: $(grep '^Done' "$out.log")"
done
