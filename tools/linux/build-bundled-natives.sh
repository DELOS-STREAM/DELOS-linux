#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds the third-party native libraries the portable DELOS for Linux package carries beside its own natives
# (DELOS-STREAM/DELOS-linux#18): OpenSSL, FFmpeg (with VA-API and dav1d) and libplacebo, from pinned and checksummed
# sources. Run it in Valve's Steam Runtime 3 "sniper" SDK (registry.gitlab.steamos.cloud/steamrt/sniper/sdk), so the
# libraries need nothing newer than sniper's glibc, and link the DELOS natives against OUTPUT/prefix (the release workflow
# .github/workflows/linux-release.yml does both).
#
# Usage: build-bundled-natives.sh OUTPUT_DIRECTORY
# Output:
#   OUTPUT/prefix           headers and pkg-config files the DELOS native build links against
#   OUTPUT/bundle/lib       the libraries to ship, each named by its SONAME with RUNPATH $ORIGIN, and bundled-libraries.txt
#   OUTPUT/bundle/licenses  their licence texts and README.txt (versions, sources, checksums, configuration)
#   OUTPUT/sources          the exact source archives (the corresponding source of the shipped libraries)
# Environment: DELOS_DEPS_JOBS (parallel jobs, default: the CPU count).
set -euo pipefail

output=${1:?Usage: build-bundled-natives.sh OUTPUT_DIRECTORY}
jobs=${DELOS_DEPS_JOBS:-$(nproc)}

# name|version|url|sha256: the newest stable releases on 2026-12-12. A version change updates the line and its checksum.
sources=(
    "nasm|3.02|https://www.nasm.us/pub/nasm/releasebuilds/3.02/nasm-3.02.tar.xz|87336eba53b4acfe917424ab5d500d2b0054d9f5148d35c2273ccf2cfb712f0d"
    "meson|1.11.1|https://github.com/mesonbuild/meson/releases/download/1.11.1/meson-1.11.1.tar.gz|6788ae299979643f8d841bcaf64352558436cae45a0355148a3aeeccf7913866"
    "patchelf|0.19.3|https://github.com/NixOS/patchelf/releases/download/0.19.3/patchelf-0.19.3-x86_64.tar.gz|38861b171079e440b25ac86483284f690d0ee7921dba98b0c8fe04a9b0a11667"
    "openssl|4.1.1|https://github.com/openssl/openssl/releases/download/openssl-4.1.1/openssl-4.1.1.tar.gz|cb6a1080edd2f71fd0cf785d57df479fe67998aa166151f407cb50e50db8fc62"
    "dav1d|1.5.5|https://downloads.videolan.org/pub/videolan/dav1d/1.5.5/dav1d-1.5.5.tar.xz|ca96b1d0ba3f01f55de7231d775892b64994ba061aaeeaaa4f662a390b3abf9e"
    "ffmpeg|9.1|https://ffmpeg.org/releases/ffmpeg-9.1.tar.xz|1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433"
)
# libplacebo needs its git submodules (Vulkan headers and registry, Jinja for the generated code), which its release
# archives lack: a clone of the tag, checked against the tag's commit.
libplacebo_version=7.387.0
libplacebo_repository=https://code.videolan.org/videolan/libplacebo.git
libplacebo_commit=275f7dea27924cdd34ab2e6c20e448b6bc4fab65

# Libraries the host provides: glibc, the C++ runtime, the graphics, video and audio stacks and the rest of Steam Runtime 3
# "sniper"'s platform that every desktop distribution has. Any other dependency of a shipped library is shipped too.
host_library='^(ld-linux-x86-64\.so\.2|lib(c|m|dl|pthread|rt|util|resolv|mvec)\.so\.[0-9]+|libstdc\+\+\.so\.6|libgcc_s\.so\.1|libz\.so\.1|libva(-drm|-x11|-wayland)?\.so\.2|libdrm\.so\.2|libvulkan\.so\.1|lib(EGL|GL|GLX|GLESv2|OpenGL|GLdispatch)\.so\.[0-9]+|libX11(-xcb)?\.so\.6|libxcb[a-z0-9-]*\.so\.[0-9]+|libwayland-(client|cursor|egl)\.so\.[0-9]+|libSDL2-2\.0\.so\.0|libpulse(-simple)?\.so\.0|libopus\.so\.0)$'
shipped=(libcrypto libssl libavcodec libavformat libavutil libswscale libswresample libdav1d libplacebo)

mkdir -p "$output"
output=$(cd -- "$output" && pwd)
prefix="$output/prefix"
tools="$output/tools"
work="$output/work"
downloads="$output/sources"
bundle="$output/bundle"
if [[ -e $bundle ]]; then
    printf 'build-bundled-natives: %s exists; use a new output directory\n' "$bundle" >&2
    exit 2
fi
mkdir -p "$prefix" "$tools/bin" "$work" "$downloads" "$bundle/lib" "$bundle/licenses"
export PATH="$tools/bin:$PATH"
export PKG_CONFIG_PATH="$prefix/lib/pkgconfig"
export LD_LIBRARY_PATH="$prefix/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
export SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH:-$(git -C "$(dirname -- "$0")" log -1 --format=%ct 2>/dev/null || date +%s)}
# Build paths stay out of the shipped binaries
export CFLAGS="-O2 -fstack-protector-strong -ffile-prefix-map=$output=."
export CXXFLAGS="$CFLAGS"

field() { local IFS='|'; read -r -a parts <<<"$1"; printf '%s' "${parts[$2]}"; }
entry() { local line; for line in "${sources[@]}"; do [[ $(field "$line" 0) == "$1" ]] && { printf '%s' "$line"; return; }; done; return 1; }

# fetch NAME: downloads its archive into OUTPUT/sources, checks the SHA-256 and unpacks it into OUTPUT/work; prints the
# unpacked directory.
fetch() {
    local line url sha archive
    line=$(entry "$1")
    url=$(field "$line" 2)
    sha=$(field "$line" 3)
    archive="$downloads/${url##*/}"
    [[ -f $archive ]] || curl -fsSL --retry 3 -o "$archive" "$url"
    printf '%s  %s\n' "$sha" "$archive" | sha256sum -c --quiet - >&2
    tar -xf "$archive" -C "$work"
    printf '%s' "$archive"
}

phase() { printf '\n== %s\n' "$*"; }

phase "nasm $(field "$(entry nasm)" 1) (build tool)"
fetch nasm >/dev/null
(cd "$work/nasm-$(field "$(entry nasm)" 1)" && ./configure --prefix="$tools" >/dev/null && make -j"$jobs" >/dev/null && make install >/dev/null)

phase "meson $(field "$(entry meson)" 1) (build tool; libplacebo needs a newer one than the SDK's)"
fetch meson >/dev/null
meson_dir="$work/meson-$(field "$(entry meson)" 1)"
printf '#!/bin/sh\nexec python3 %q "$@"\n' "$meson_dir/meson.py" > "$tools/bin/meson"
chmod 755 "$tools/bin/meson"

phase "patchelf $(field "$(entry patchelf)" 1) (build tool)"
patchelf_archive=$(fetch patchelf)
tar -xf "$patchelf_archive" -C "$tools" ./bin/patchelf

phase "OpenSSL $(field "$(entry openssl)" 1)"
fetch openssl >/dev/null
# The certificate store and configuration of the host (/etc/ssl on Debian, Ubuntu, Arch and SteamOS; Fedora links it)
(cd "$work/openssl-$(field "$(entry openssl)" 1)" &&
    ./Configure linux-x86_64 --prefix="$prefix" --libdir=lib --openssldir=/etc/ssl shared no-tests no-docs >/dev/null &&
    make -j"$jobs" build_sw >/dev/null && make install_sw >/dev/null)

phase "dav1d $(field "$(entry dav1d)" 1)"
fetch dav1d >/dev/null
(cd "$work/dav1d-$(field "$(entry dav1d)" 1)" &&
    meson setup build --prefix="$prefix" --libdir=lib --buildtype=release -Ddefault_library=shared \
        -Denable_tools=false -Denable_tests=false >/dev/null &&
    ninja -C build -j "$jobs" install >/dev/null)

phase "FFmpeg $(field "$(entry ffmpeg)" 1)"
fetch ffmpeg >/dev/null
# What DELOS uses: the stream's H.264, HEVC and AV1 (VA-API, dav1d in software) and the Steam trailers (HLS, MP4 and WebM
# over HTTPS: H.264, HEVC, AV1, VP8, VP9 video; AAC, Opus, Vorbis, MP3, AC-3, FLAC sound). OpenSSL 3 or newer is
# Apache-2.0, so FFmpeg is configured as LGPL version 3.
# shellcheck disable=SC2054 # the component lists are comma-separated by FFmpeg's configure
ffmpeg_options=(
    --prefix="$prefix" --libdir="$prefix/lib" --enable-shared --disable-static --enable-pic
    --disable-programs --disable-doc --disable-debug --disable-avdevice --disable-avfilter
    --enable-version3 --disable-autodetect --enable-pthreads
    --enable-vaapi --enable-libdrm --enable-openssl --enable-libdav1d --enable-zlib
    --disable-everything
    --enable-decoder=h264,hevc,av1,libdav1d,vp8,vp9,aac,aac_latm,opus,vorbis,mp3,mp3float,ac3,eac3,flac
    --enable-hwaccel=h264_vaapi,hevc_vaapi,av1_vaapi,vp9_vaapi
    --enable-parser=h264,hevc,av1,vp8,vp9,aac,aac_latm,opus,vorbis,mpegaudio,ac3,flac
    --enable-demuxer=hls,mov,mpegts,matroska,aac,mp3,ogg,flac,h264,hevc
    --enable-protocol=file,http,https,tls,tcp,crypto
    --enable-bsfs
    --extra-cflags="-I$prefix/include" --extra-ldflags="-L$prefix/lib"
)
(cd "$work/ffmpeg-$(field "$(entry ffmpeg)" 1)" && ./configure "${ffmpeg_options[@]}" >/dev/null)
# configure drops a requested library it cannot find without failing: DELOS needs each of these
for feature in CONFIG_VAAPI HAVE_VAAPI_DRM CONFIG_LIBDRM CONFIG_OPENSSL CONFIG_LIBDAV1D_DECODER CONFIG_H264_VAAPI_HWACCEL \
    CONFIG_HEVC_VAAPI_HWACCEL CONFIG_AV1_VAAPI_HWACCEL CONFIG_HTTPS_PROTOCOL CONFIG_HLS_DEMUXER; do
    grep -Eqx "#define $feature 1" "$work/ffmpeg-$(field "$(entry ffmpeg)" 1)"/config{,_components}.h ||
        { printf 'FFmpeg was configured without %s\n' "$feature" >&2; exit 1; }
done
(cd "$work/ffmpeg-$(field "$(entry ffmpeg)" 1)" && make -j"$jobs" >/dev/null && make install >/dev/null)

phase "libplacebo $libplacebo_version"
libplacebo_dir="$work/libplacebo-$libplacebo_version"
git -c advice.detachedHead=false clone --quiet --depth 1 --branch "v$libplacebo_version" --recurse-submodules \
    --shallow-submodules "$libplacebo_repository" "$libplacebo_dir"
actual=$(git -C "$libplacebo_dir" rev-parse HEAD)
[[ $actual == "$libplacebo_commit" ]] || { printf 'libplacebo v%s is %s, expected %s\n' "$libplacebo_version" "$actual" "$libplacebo_commit" >&2; exit 1; }
# Vulkan only (the HDR presenter, hdr_presenter.cpp); shaders compiled with the SDK's glslang; no OpenGL, no ICC profiles
(cd "$libplacebo_dir" &&
    meson setup build --prefix="$prefix" --libdir=lib --buildtype=release -Ddefault_library=shared \
        -Dvulkan=enabled -Dvk-proc-addr=enabled -Dglslang=enabled -Dshaderc=disabled -Dopengl=disabled \
        -Dgl-proc-addr=disabled -Dd3d11=disabled -Dlcms=disabled -Dlibdovi=disabled -Dunwind=disabled \
        -Dxxhash=disabled -Ddemos=false -Dtests=false -Dbench=false -Dfuzz=false >/dev/null &&
    ninja -C build -j "$jobs" install >/dev/null)
# The corresponding source with its submodules, as built
libplacebo_archive="$downloads/libplacebo-$libplacebo_version-with-submodules.tar.gz"
tar --exclude=.git --exclude=build --sort=name --mtime="@$SOURCE_DATE_EPOCH" --owner=0 --group=0 --numeric-owner \
    -C "$work" -czf "$libplacebo_archive" "libplacebo-$libplacebo_version"

phase "Bundle"
soname() { patchelf --print-soname "$1"; }
needed() { readelf -d "$1" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'; }
add_library() { # PATH: copies it in under its SONAME, RUNPATH $ORIGIN, without debug sections
    local name
    name=$(soname "$1")
    [[ -n $name ]] || { printf 'No SONAME: %s\n' "$1" >&2; exit 1; }
    install -m 755 "$(readlink -f -- "$1")" "$bundle/lib/$name"
    strip --strip-debug "$bundle/lib/$name"
    # shellcheck disable=SC2016 # $ORIGIN is for the dynamic linker
    patchelf --set-rpath '$ORIGIN' "$bundle/lib/$name"
    printf '%s\n' "$name"
}
extra_packages=()
for base in "${shipped[@]}"; do
    add_library "$prefix/lib/$base.so" >/dev/null
done
# Every library a shipped one needs comes from the bundle or the host: other dependencies (e.g. a shared glslang) join it
changed=1
while (( changed )); do
    changed=0
    for library in "$bundle"/lib/*.so.*; do
        while IFS= read -r dependency; do
            [[ -e $bundle/lib/$dependency || $dependency =~ $host_library ]] && continue
            path=$(ldd "$library" | awk -v name="$dependency" '$1 == name && $3 ~ /^\// { print $3 }')
            [[ -n $path ]] || { printf '%s needs %s, which this SDK does not have\n' "${library##*/}" "$dependency" >&2; exit 1; }
            add_library "$path" >/dev/null
            extra_packages+=("$(dpkg -S "$(readlink -f -- "$path")" 2>/dev/null | awk -F: 'NR == 1 { print $1 }' || true)")
            changed=1
        done < <(needed "$library")
    done
done
(cd "$bundle/lib" && printf '%s\n' *.so.* | LC_ALL=C sort > bundled-libraries.txt)
for library in "$bundle"/lib/*.so.*; do
    # shellcheck disable=SC2016 # $ORIGIN is literal
    [[ $(patchelf --print-rpath "$library") == '$ORIGIN' ]] || { printf 'RUNPATH of %s is not $ORIGIN\n' "$library" >&2; exit 1; }
done

phase "Licences"
licenses="$bundle/licenses"
copy_licence() { mkdir -p "$licenses/$1"; cp -- "${@:2}" "$licenses/$1/"; }
copy_licence openssl "$work/openssl-$(field "$(entry openssl)" 1)/LICENSE.txt"
copy_licence dav1d "$work/dav1d-$(field "$(entry dav1d)" 1)/COPYING"
ffmpeg_dir="$work/ffmpeg-$(field "$(entry ffmpeg)" 1)"
copy_licence ffmpeg "$ffmpeg_dir/LICENSE.md" "$ffmpeg_dir/COPYING.LGPLv2.1" "$ffmpeg_dir/COPYING.LGPLv3"
copy_licence libplacebo "$libplacebo_dir/LICENSE"
# Linked into libplacebo: fast_float (header-only) and, when the SDK ships it static, glslang and SPIRV-Tools
mkdir -p "$licenses/libplacebo/fast_float"
cp -- "$libplacebo_dir"/3rdparty/fast_float/LICENSE* "$licenses/libplacebo/fast_float/"
for package in glslang-dev spirv-tools "${extra_packages[@]}"; do
    if [[ -n $package && -f /usr/share/doc/$package/copyright ]]; then
        copy_licence "$package" "/usr/share/doc/$package/copyright"
    fi
done
{
    printf 'Third-party native libraries carried by the portable DELOS for Linux package\n\n'
    printf 'Built in the Steam Runtime 3 "sniper" SDK (%s) by tools/linux/build-bundled-natives.sh.\n' \
        "$(sed -n 's/^BUILD_ID=//p' /etc/os-release 2>/dev/null | tr -d '"' || true)"
    # shellcheck disable=SC2016 # $ORIGIN is literal
    printf 'Each library has RUNPATH $ORIGIN and is unpacked beside the DELOS natives; the release assets include the exact sources.\n\n'
    for line in "${sources[@]}"; do
        case $(field "$line" 0) in nasm|meson|patchelf) continue ;; esac
        printf '%s %s\n  source: %s\n  sha256: %s\n' "$(field "$line" 0)" "$(field "$line" 1)" "$(field "$line" 2)" "$(field "$line" 3)"
    done
    printf 'libplacebo %s\n  source: %s (tag v%s, commit %s, with submodules)\n' \
        "$libplacebo_version" "$libplacebo_repository" "$libplacebo_version" "$libplacebo_commit"
    printf '\nLicences: OpenSSL Apache-2.0; FFmpeg LGPL-3.0-or-later (--enable-version3, no GPL or non-free parts);\n'
    printf 'dav1d BSD-2-Clause; libplacebo LGPL-2.1-or-later (with fast_float, and glslang/SPIRV-Tools from the SDK when linked).\n'
    printf '\nFFmpeg configuration: %s\n' "${ffmpeg_options[*]//$prefix/PREFIX}"
    printf '\nShipped files:\n'
    (cd "$bundle/lib" && sha256sum -- *.so.*)
} > "$licenses/README.txt"
printf 'Bundle ready: %s (%s libraries)\n' "$bundle" "$(wc -l < "$bundle/lib/bundled-libraries.txt")"
