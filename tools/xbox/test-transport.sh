#!/bin/sh
# Runs the tests of app/src/main/jni/xbox-transport on this computer, under the address and undefined-behaviour sanitizers:
# rtp_test (packets, picture sizes, frames, RTCP), input_test (controller packets and their timing), and against a second peer over 127.0.0.1
# loop_test (the transport as a whole) and close_test (its end at every moment). Broken input: tools/xbox/fuzz-transport.sh
#
# Usage: sh tools/xbox/test-transport.sh          (the last two need: sh tools/xbox/build-transport-libs.sh host)
set -eu
root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
src=$root/app/src/main/jni/xbox-transport
work=${XBOX_BUILD_DIR:-$root/build/xbox-transport}
libs=$work/out/host/lib
mkdir -p "$work/tests"
flags="-g -O1 -Wall -Wextra -fsanitize=address,undefined -fno-sanitize-recover=undefined"

cc -std=c11 $flags "$src/xs_rtp.c" "$src/tests/rtp_test.c" -o "$work/tests/rtp_test"
"$work/tests/rtp_test"
cc -std=c11 $flags "$src/xs_input.c" "$src/tests/input_test.c" -o "$work/tests/input_test"
"$work/tests/input_test"
cc -std=c11 $flags "$src/xs_rtp.c" "$src/xs_h264.c" "$src/xs_rate.c" "$src/tests/media_test.c" -o "$work/tests/media_test"
"$work/tests/media_test"

if [ ! -f "$libs/libdatachannel.a" ]; then
    echo "loop_test and close_test need the host libraries: sh tools/xbox/build-transport-libs.sh host" >&2
    exit 1
fi
for unit in xs_rtp xs_input xs_h264 xs_rate; do cc -std=c11 $flags -c "$src/$unit.c" -o "$work/tests/$unit.o"; done
for test in close_test loop_test; do
    c++ -std=c++17 $flags -DRTC_STATIC -DRTC_ENABLE_WEBSOCKET=0 -DRTC_ENABLE_MEDIA=1 "-I$work/libdatachannel/include" \
        "$src/xs_transport_ldc.cpp" "$src/tests/$test.cpp" "$work/tests/xs_rtp.o" "$work/tests/xs_input.o" "$work/tests/xs_h264.o" "$work/tests/xs_rate.o" \
        "$libs/libdatachannel.a" "$libs/libjuice.a" "$libs/libsrtp2.a" "$libs/libusrsctp.a" "$libs/libssl.a" "$libs/libcrypto.a" \
        -lpthread -o "$work/tests/$test"
    "$work/tests/$test"
done
