#!/bin/sh
# Builds the static libraries of the Xbox transport (app/src/main/jni/xbox-transport): libdatachannel with its bundled
# libjuice, libsrtp2 and usrsctp, and OpenSSL's libssl for the libcrypto the app already ships (docs/THIRD_PARTY.md).
#
# Usage: sh tools/xbox/build-transport-libs.sh [arm64-v8a|armeabi-v7a|x86_64|host]...      (default: arm64-v8a)
#   An Android ABI goes to app/src/main/jni/xbox-transport/prebuilt/<abi>/, the shared headers to prebuilt/include/.
#   "host" builds for this computer, with its own libcrypto, for tools/xbox/test-transport.sh; it stays in the work directory.
#
# Needs git, perl, make and the Android SDK (ANDROID_HOME) with the NDK and CMake versions below. Sources are cloned at the
# pinned commits and refused when the commit or the SHA-256 of `git archive` differs. The same inputs give the same bytes.
set -eu

NDK_VERSION=29.0.14206865
CMAKE_VERSION=3.22.1
ANDROID_API=29

OPENSSL_URL=https://github.com/openssl/openssl.git
OPENSSL_TAG=openssl-4.0.4
OPENSSL_COMMIT=17b1bb350226597ba99c8670164dc63576f0d715
OPENSSL_SHA256=ae409a13162f297e5d44d9ad3dc2cfd02a54b44579fd38a361cc8babf7348223
RTC_URL=https://github.com/paullouisageneau/libdatachannel.git
RTC_TAG=v0.25.0
RTC_COMMIT=af4d275e6a61ba3da7ed83dec8d2edb63f51a2bc
RTC_SHA256=20b4ae53281cd3915ebf8d4f6384ebea6f9dc5713eb64b1c6b11a3d40d2a23c0
# The submodule commits are fixed by RTC_COMMIT; listed here so a reader sees them and a change is refused
RTC_DEPS="libjuice=9924b454794e00237192c799b7d07d9c7b00af2e
libsrtp=d33b8ffb1491a0b4b58a206889f09800cf7310ab
plog=94899e0b926ac1b0f4750bfbd495167b4a6ae9ef
usrsctp=6a768c4618ca2442cfda21064075f84ff94c1863"

root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
jni=$root/app/src/main/jni
prebuilt=$jni/xbox-transport/prebuilt
work=${XBOX_BUILD_DIR:-$root/build/xbox-transport}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
ndk=$sdk/ndk/$NDK_VERSION
cmake=$sdk/cmake/$CMAKE_VERSION/bin/cmake
ninja=$sdk/cmake/$CMAKE_VERSION/bin/ninja
jobs=${JOBS:-4}
[ -x "$cmake" ] || { echo "CMake $CMAKE_VERSION is not installed in $sdk" >&2; exit 2; }
grep -q "OPENSSL_VERSION_STR \"${OPENSSL_TAG#openssl-}\"" "$jni/moonlight-core/openssl/include/openssl/opensslv.h" ||
    { echo "$OPENSSL_TAG is not the version of the shipped libcrypto (tools/openssl/build-openssl.sh): libssl must match it" >&2; exit 1; }
mkdir -p "$work"

sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum; else shasum -a 256; fi | cut -d ' ' -f 1; }

# fetch <directory> <url> <tag> <commit> <sha256 of the archive>
fetch() {
    if [ ! -d "$work/$1/.git" ]; then
        git -c advice.detachedHead=false clone -q --depth 1 --branch "$3" "$2" "$work/$1"
    fi
    commit=$(git -C "$work/$1" rev-parse HEAD)
    [ "$commit" = "$4" ] || { echo "$1: commit $commit, expected $4" >&2; exit 1; }
    sum=$(git -C "$work/$1" archive --format=tar HEAD | sha256)
    [ "$sum" = "$5" ] || { echo "$1: source archive $sum, expected $5" >&2; exit 1; }
}

fetch openssl "$OPENSSL_URL" "$OPENSSL_TAG" "$OPENSSL_COMMIT" "$OPENSSL_SHA256"
fetch libdatachannel "$RTC_URL" "$RTC_TAG" "$RTC_COMMIT" "$RTC_SHA256"
for dep in $RTC_DEPS; do
    path=deps/${dep%%=*}
    git -C "$work/libdatachannel" submodule --quiet update --init --depth 1 "$path"
    commit=$(git -C "$work/libdatachannel/$path" rev-parse HEAD)
    [ "$commit" = "${dep#*=}" ] || { echo "$path: commit $commit, expected ${dep#*=}" >&2; exit 1; }
done

# build <abi>
build() {
    abi=$1
    out=$work/out/$abi
    rm -rf "$work/openssl-$abi" "$work/rtc-$abi" "$out"
    mkdir -p "$out/lib" "$work/openssl-$abi"

    # OpenSSL: the options of the shipped libcrypto (tools/openssl/build-openssl.sh), so that libssl fits it
    git -C "$work/openssl" archive --format=tar HEAD | tar -x -C "$work/openssl-$abi"
    case $abi in
        arm64-v8a) target=android-arm64 ;;
        armeabi-v7a) target=android-arm ;;
        x86_64) target=android-x86_64 ;;
        host) target= ;;
        *) echo "unknown ABI $abi" >&2; exit 2 ;;
    esac
    (
        cd "$work/openssl-$abi"
        options="no-shared no-tests no-apps no-legacy no-dso"
        if [ "$abi" = host ]; then
            ./Configure $options >/dev/null
            make -s -j"$jobs" build_generated >/dev/null
            make -s -j"$jobs" libcrypto.a libssl.a >/dev/null
        else
            host_tag=$(ls "$ndk/toolchains/llvm/prebuilt" | head -n 1)
            export ANDROID_NDK_ROOT="$ndk"
            PATH="$ndk/toolchains/llvm/prebuilt/$host_tag/bin:$PATH"
            export PATH
            ./Configure "$target" $options -D__ANDROID_API__=21 "-ffile-prefix-map=$work=." -ffunction-sections -fdata-sections >/dev/null
            make -s -j"$jobs" build_generated >/dev/null
            make -s -j"$jobs" libssl.a >/dev/null
        fi
    )
    cp "$work/openssl-$abi/libssl.a" "$out/lib/"
    if [ "$abi" = host ]; then crypto=$work/openssl-$abi/libcrypto.a; else crypto=$jni/moonlight-core/openssl/$abi/libcrypto.a; fi
    if [ "$abi" = host ]; then cp "$crypto" "$out/lib/"; fi

    # libdatachannel without WebSocket; media and data channels stay on
    flags="-ffile-prefix-map=$work=. -ffunction-sections -fdata-sections -fvisibility=hidden -g0"
    set -- -S "$work/libdatachannel" -B "$work/rtc-$abi" -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" \
        -DCMAKE_BUILD_TYPE=Release "-DCMAKE_C_FLAGS=$flags" "-DCMAKE_CXX_FLAGS=$flags -fvisibility-inlines-hidden" \
        "-DCMAKE_C_FLAGS_RELEASE=-O2 -DNDEBUG" "-DCMAKE_CXX_FLAGS_RELEASE=-O2 -DNDEBUG" \
        -DBUILD_SHARED_LIBS=OFF -DNO_WEBSOCKET=ON -DNO_EXAMPLES=ON -DNO_TESTS=ON \
        "-DOPENSSL_INCLUDE_DIR=$work/openssl-$abi/include" "-DOPENSSL_CRYPTO_LIBRARY=$crypto" "-DOPENSSL_SSL_LIBRARY=$out/lib/libssl.a"
    if [ "$abi" != host ]; then
        set -- "$@" "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" "-DANDROID_ABI=$abi" \
            "-DANDROID_PLATFORM=android-$ANDROID_API" -DANDROID_STL=c++_static
    fi
    "$cmake" "$@" > "$work/cmake-$abi.log" 2>&1 || { tail -n 40 "$work/cmake-$abi.log" >&2; exit 1; }
    "$ninja" -C "$work/rtc-$abi" -j "$jobs" datachannel-static juice-static srtp2 usrsctp > "$work/ninja-$abi.log" 2>&1 ||
        { tail -n 60 "$work/ninja-$abi.log" >&2; exit 1; }
    find "$work/rtc-$abi" -name '*.a' -exec cp {} "$out/lib/" \;
    [ -f "$out/lib/libdatachannel-static.a" ] && mv "$out/lib/libdatachannel-static.a" "$out/lib/libdatachannel.a"
    [ -f "$out/lib/libjuice-static.a" ] && mv "$out/lib/libjuice-static.a" "$out/lib/libjuice.a"

    if [ "$abi" != host ]; then
        rm -rf "${prebuilt:?}/$abi" "$prebuilt/include"
        mkdir -p "$prebuilt/$abi" "$prebuilt/include/rtc"
        cp "$out/lib/"*.a "$prebuilt/$abi/"
        cp "$work/libdatachannel/include/rtc/"* "$prebuilt/include/rtc/"
    fi
    (cd "$out/lib" && for lib in *.a; do echo "$abi/$lib $(sha256 < "$lib") $(wc -c < "$lib" | tr -d ' ')"; done)
}

[ "$#" -gt 0 ] || set -- arm64-v8a
for abi in "$@"; do build "$abi"; done
