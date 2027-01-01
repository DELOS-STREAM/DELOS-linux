#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds the static libraries of the XBOX transport (app/src/main/jni/xbox-transport) for this Linux computer: libdatachannel with its
# bundled libjuice, libsrtp2 and usrsctp. Every build of DELOS for Linux runs it (linux-desktop/build.gradle.kts).
#
# Usage: sh tools/linux/build-xbox-transport-libs.sh
#   Output: $XBOX_BUILD_DIR (default build/xbox-transport)/out/host/lib, where tools/xbox/test-transport.sh looks for them.
#
# The sources and their hashes are those of Android's tools/xbox/build-transport-libs.sh, read from it: one pin for every platform. The
# OpenSSL is the one pkg-config names, as for the stream core: the system's, or the bundled one of the portable package
# (build-bundled-natives.sh). Needs git, CMake, Ninja, pkg-config and OpenSSL's headers.
set -eu
root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
pins=$root/tools/xbox/build-transport-libs.sh
work=${XBOX_BUILD_DIR:-$root/build/xbox-transport}
out=$work/out/host/lib
jobs=${JOBS:-4}
eval "$(sed -n -e '/^RTC_[A-Z0-9]*=[^"]*$/p' -e '/^RTC_DEPS="/,/"$/p' "$pins")"
: "${RTC_URL:?}" "${RTC_TAG:?}" "${RTC_COMMIT:?}" "${RTC_SHA256:?}" "${RTC_DEPS:?}"

ssl=$(pkg-config --variable=libdir libssl)
stamp="$ssl $(pkg-config --modversion libssl) $RTC_COMMIT $RTC_SHA256 $(sha256sum < "$0" | cut -d ' ' -f 1) $(cmake --version | head -n 1) $(cc --version | head -n 1)"
[ -f "$work/linux.stamp" ] && [ "$(cat "$work/linux.stamp")" = "$stamp" ] && [ -f "$out/libdatachannel.a" ] && exit 0

mkdir -p "$work" "$out"
src=$work/libdatachannel
[ -d "$src/.git" ] || git -c advice.detachedHead=false clone -q --depth 1 --branch "$RTC_TAG" "$RTC_URL" "$src"
commit=$(git -C "$src" rev-parse HEAD)
[ "$commit" = "$RTC_COMMIT" ] || { echo "libdatachannel: commit $commit, expected $RTC_COMMIT" >&2; exit 1; }
sum=$(git -C "$src" archive --format=tar HEAD | sha256sum | cut -d ' ' -f 1)
[ "$sum" = "$RTC_SHA256" ] || { echo "libdatachannel: source archive $sum, expected $RTC_SHA256" >&2; exit 1; }
for dep in $RTC_DEPS; do
    path=deps/${dep%%=*}
    git -C "$src" submodule --quiet update --init --depth 1 "$path"
    commit=$(git -C "$src/$path" rev-parse HEAD)
    [ "$commit" = "${dep#*=}" ] || { echo "$path: commit $commit, expected ${dep#*=}" >&2; exit 1; }
done
# What is compiled is what was pinned: a file changed in an earlier run is refused
[ -z "$(git -C "$src" status --porcelain --ignore-submodules=none)" ] || { echo "libdatachannel's sources were changed: $src" >&2; exit 1; }

# GCC 10, the compiler of the portable package's SDK, takes the braces of this line for a list of two iterators and refuses it: the same call
# with parentheses, in a copy, so the sources above stay the pinned ones
seed='return {seed.begin(), seed.end()};'
rm -rf "$work/src-linux"
cp -R "$src" "$work/src-linux"
utils=$work/src-linux/src/impl/utils.cpp
[ "$(grep -cF "$seed" "$utils")" = 1 ] || { echo "libdatachannel: utils.cpp has another random_seed(), look at the change for GCC 10" >&2; exit 1; }
sed 's/return {seed\.begin(), seed\.end()};/return std::seed_seq(seed.begin(), seed.end());/' "$utils" > "$utils.new"
mv "$utils.new" "$utils"

flags="-ffile-prefix-map=$work=. -ffunction-sections -fdata-sections -fvisibility=hidden -g0"
rm -rf "$work/rtc-linux"
cmake -S "$work/src-linux" -B "$work/rtc-linux" -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    "-DCMAKE_C_FLAGS=$flags" "-DCMAKE_CXX_FLAGS=$flags -fvisibility-inlines-hidden" \
    "-DCMAKE_C_FLAGS_RELEASE=-O2 -DNDEBUG" "-DCMAKE_CXX_FLAGS_RELEASE=-O2 -DNDEBUG" \
    "-DOPENSSL_ROOT_DIR=$(pkg-config --variable=prefix libssl)" -DBUILD_SHARED_LIBS=OFF -DNO_WEBSOCKET=ON -DNO_EXAMPLES=ON -DNO_TESTS=ON > "$work/cmake-linux.log" 2>&1 ||
    { tail -n 40 "$work/cmake-linux.log" >&2; exit 1; }
ninja -C "$work/rtc-linux" -j "$jobs" datachannel-static juice-static srtp2 usrsctp > "$work/ninja-linux.log" 2>&1 ||
    { tail -n 60 "$work/ninja-linux.log" >&2; exit 1; }
find "$work/rtc-linux" -name '*.a' -exec cp {} "$out/" \;
[ ! -f "$out/libdatachannel-static.a" ] || mv "$out/libdatachannel-static.a" "$out/libdatachannel.a"
[ ! -f "$out/libjuice-static.a" ] || mv "$out/libjuice-static.a" "$out/libjuice.a"
# tools/xbox/test-transport.sh links libssl.a and libcrypto.a from here: linker scripts that name the same OpenSSL
echo "INPUT($ssl/libssl.so)" > "$out/libssl.a"
echo "INPUT($ssl/libcrypto.so)" > "$out/libcrypto.a"
printf '%s' "$stamp" > "$work/linux.stamp"
