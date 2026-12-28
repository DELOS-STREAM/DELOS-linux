#!/bin/sh
# Builds the libcrypto.a DELOS ships for every ABI, and its headers, into app/src/main/jni/moonlight-core/openssl/ (docs/THIRD_PARTY.md).
#
# Usage: sh tools/openssl/build-openssl.sh [output directory]
#
# Needs curl, perl, make and the Android SDK (ANDROID_HOME) with the NDK below. The source is OpenSSL's release archive, refused when its
# SHA-256 differs. The same inputs give the same bytes: OpenSSL's build date is set to SOURCE_DATE_EPOCH.
#
# To update: take version, SHA-256 and date from https://openssl-library.org/source/, check the archive's signature against the key
# named there (gpg --verify), run this script, then `sh tools/verify-binaries.sh` after updating third_party/CHECKSUMS.sha256.
set -eu

VERSION=4.0.4
SHA256=88224ea8adb1e1802465e2c9095decc7ab8b44b55b9bcf734745bfc2acfa4cd2
SOURCE_DATE_EPOCH=1796083200 # 2026-12-01, the release date
URL=https://github.com/openssl/openssl/releases/download/openssl-$VERSION/openssl-$VERSION.tar.gz
NDK_VERSION=29.0.14206865
# The options of cgutman/moonlight-mobile-deps' openssl-android.sh, which built the libraries up to 4.0.2
OPTIONS="no-shared no-tests no-apps no-legacy no-dso -D__ANDROID_API__=21"

root=$(CDPATH='' cd -- "$(dirname -- "$0")/../.." && pwd)
out=${1:-$root/app/src/main/jni/moonlight-core/openssl}
work=${OPENSSL_BUILD_DIR:-$root/build/openssl}
ANDROID_NDK_ROOT=${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/$NDK_VERSION
[ -d "$ANDROID_NDK_ROOT" ] || { echo "NDK $NDK_VERSION is not installed: $ANDROID_NDK_ROOT" >&2; exit 2; }
PATH=$(echo "$ANDROID_NDK_ROOT"/toolchains/llvm/prebuilt/*/bin):$PATH
export ANDROID_NDK_ROOT PATH SOURCE_DATE_EPOCH

mkdir -p "$work"
archive=$work/openssl-$VERSION.tar.gz
[ -f "$archive" ] || curl -fsSL -o "$archive" "$URL"
if command -v sha256sum >/dev/null 2>&1; then sum=$(sha256sum < "$archive"); else sum=$(shasum -a 256 < "$archive"); fi
[ "${sum%% *}" = "$SHA256" ] || { echo "openssl-$VERSION.tar.gz: SHA-256 ${sum%% *}, expected $SHA256" >&2; exit 1; }

for pair in arm64-v8a:android-arm64 armeabi-v7a:android-arm x86:android-x86 x86_64:android-x86_64; do
    abi=${pair%%:*}
    rm -rf "${work:?}/$abi"
    mkdir -p "$work/$abi" "$out/$abi"
    tar -xzf "$archive" -C "$work/$abi" --strip-components 1
    # shellcheck disable=SC2086
    (cd "$work/$abi" && ./Configure "${pair#*:}" $OPTIONS && make -j"${JOBS:-4}" build_libs) > "$work/$abi.log" 2>&1 ||
        { tail -n 40 "$work/$abi.log" >&2; exit 1; }
    cp "$work/$abi/libcrypto.a" "$out/$abi/libcrypto.a"
done

# One header tree for all ABIs, from the x86_64 build, as before (docs/THIRD_PARTY.md, "Notes")
rm -rf "$out/include/openssl"
mkdir -p "$out/include/openssl"
cp "$work/x86_64/include/openssl/"*.[hH] "$out/include/openssl/"
