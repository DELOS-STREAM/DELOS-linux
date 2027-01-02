# Third-party code and binaries

Every binary and every vendored or generated component in this repository has a row here: where it comes
from, which version it is, how it was made, and under which license it ships. A reader should be able to
check each claim; where a claim cannot be checked, this document says so.

Rules (see also `docs/ENGINEERING_RULES.md`):

- No tracked binary without a row here and a line in `third_party/CHECKSUMS.sha256`.
- A binary changes only together with its checksum line and its row, in the same commit.
- `sh tools/verify-binaries.sh` verifies the checksum file and fails on a tracked binary that is not
  listed. `sh third_party/verify-binaries-test.sh` tests that script.
- Gradle dependencies are pinned to exact versions and verified against `gradle/verification-metadata.xml`.
- License texts of everything shipped in the app are in `app/src/main/assets/licenses/` (`INDEX.txt` lists them).

Last full review: 2026-11-15.

Targeted review: 2026-11-28, PlayStation Opus decode/encode usage, Bouncy Castle ECDH usage and native-artifact
retention evidence. This does not replace the last full dependency and binary review.

## 1. Prebuilt native libraries: OpenSSL and opus

Eight static libraries under `app/src/main/jni/moonlight-core/`, 48.4 MB together, plus their headers
(`openssl/include/openssl/`, `opus/include/`). The other prebuilt machine code is the XBOX transport (section 1a).

| File | Bytes | SHA-256 |
|---|---:|---|
| `openssl/arm64-v8a/libcrypto.a` | 11,380,832 | `916885511cb044e065611ca82b0bd2dc6c0f45c0031c64736c9f3b7f11b417f1` |
| `openssl/armeabi-v7a/libcrypto.a` | 7,453,618 | `d7f0bdceed773d3ac416a00b10bfa601f1608d3b5e10b3ae40c4028fa3a52c56` |
| `openssl/x86/libcrypto.a` | 7,869,462 | `10fb53b24d278ba39d985bccb6692e3e27408185cffd3c241a405d2b78444b03` |
| `openssl/x86_64/libcrypto.a` | 11,366,552 | `469c5fd92c2324852a78fb5d14be0579b776763b4236f01be4cef26eed83cdec` |
| `opus/arm64-v8a/libopus.a` | 2,933,886 | `d6c39b9135017ab76a42e364569f18622e6e3df691ac2d1d9d36ee4a02eb2e13` |
| `opus/armeabi-v7a/libopus.a` | 2,130,614 | `3925fecb62e4a75095d658bcc1c4e309712a330699825b7790880cf21497719e` |
| `opus/x86/libopus.a` | 2,170,094 | `ed39b86eee0868d911516c4034e8395af31aaa7bfb8ac7e4415846b59ee28d1f` |
| `opus/x86_64/libopus.a` | 3,142,594 | `7d8214860fdab5a8bf0d15125a2ae7baf80169dc4e6ee1ffa2633bb2e7de7a8b` |

| | OpenSSL (libcrypto only) | opus |
|---|---|---|
| Version | 4.0.4 (2026-12-01), tag `openssl-4.0.4` = `17b1bb350226597ba99c8670164dc63576f0d715` | 1.6.1, tag `v1.6.1` = `22244de5a79bd1d6d623c32e72bf1954b56235be` |
| License | Apache-2.0 (`OpenSSL-Apache-2.0.txt`) | BSD-3-Clause (`opus-BSD-3-Clause.txt`) |
| Used for | AES-128-GCM, AES-128-CBC and `RAND_bytes` in `moonlight-common-c/src/PlatformCrypto.c` | Multistream decoder in `moonlight-core/callbacks.c`; PlayStation audio decoder and microphone encoder in `moonlight-core/ps_opus.c` |

### OpenSSL: built in this repository

- **Recipe:** `sh tools/openssl/build-openssl.sh`. It builds every ABI with NDK `29.0.14206865` (clang 21) from OpenSSL's release archive and
  copies `libcrypto.a` (not `libssl.a`) and the header tree. The options are those of the previous, upstream-built libraries:
  `no-shared no-tests no-apps no-legacy no-dso -D__ANDROID_API__=21`, target `android-arm64`, `android-arm`, `android-x86`, `android-x86_64`;
  the libraries carry `-O3`. Until 4.0.2 the compiler was clang 18.
- **Source:** `openssl-4.0.4.tar.gz` of the [4.0.4 release](https://github.com/openssl/openssl/releases/tag/openssl-4.0.4), 55,309,766 bytes,
  SHA-256 `88224ea8adb1e1802465e2c9095decc7ab8b44b55b9bcf734745bfc2acfa4cd2`; the script refuses any other.
- **Verified on 2026-12-27:** the SHA-256 equals the published one, and the archive's PGP signature is good, made by a subkey of
  `B146647E45A7B33947AB226B2A2C87D161692D40`, a key that <https://openssl-library.org/source/> names.
- **Reproducible:** two builds on the same Mac were byte-identical for all four ABIs (`SOURCE_DATE_EPOCH` fixes OpenSSL's build date).
  A build on another system was not compared.

### opus: built by upstream

- Delos inherited it from Moonlight Android: upstream commit `31b700304a9eb2827516f52c33d9da0845fc1ece`
  ("Update to libopus 1.6.1 and openssl 4.0.2", Cameron Gutman, 2026-09-02). Its message names the source.
- Source repository: [cgutman/moonlight-mobile-deps](https://github.com/cgutman/moonlight-mobile-deps) at
  commit `419349aa689e8749a9fb91a22dc45531ddd3df45`, which pins `opus` as a submodule at the tag above.
- Built by GitHub Actions: [run 33597171234](https://github.com/cgutman/moonlight-mobile-deps/actions/runs/33597171234)
  (push, success, 2026-09-02T06:02:57Z), job "Build Android Dependencies" on `ubuntu-24.04`, NDK `29.0.14206865`. It uploaded
  artifact `9833932661`, `moonlight-android-deps.zip`, 15,962,604 bytes,
  SHA-256 `354ad373cd160cb18a863e04222a16d13cfa49647c6c1fe3f3d5665ba03efbd8`.
- Recipe, `opus-android.sh` of that commit: `./autogen.sh`, then
  `./configure --disable-shared --enable-static --with-pic --disable-extra-programs --disable-doc` with the
  NDK clang for API 21, `make`, `make install`, per ABI.
- **Proven:** the four `libopus.a` and the opus headers are byte-identical to upstream's CI artifact (downloaded on 2026-11-15, its SHA-256
  equals the digest GitHub reports) and to `moonlight-stream/moonlight-android` `master` (`b48494cb`). The run's `head_sha` is the commit named above.
- **Not proven:** nobody rebuilt opus from source here. The artifact carries no build attestation; trust rests on GitHub Actions and on the
  upstream maintainer's account. `libopus.a` reports its version as `libopus unknown`: that it is 1.6.1 follows from the recipe.
- **The upstream artifact expired on 2026-12-01.** The owner retains copies outside the repository; the 16 MB zip is deliberately not
  committed. See [Evidence (2026-11-28)](#evidence-2026-11-28).

### Notes

- The `x86` and `x86_64` libraries are tracked but not built: `app/build.gradle` builds `armeabi-v7a` and
  `arm64-v8a` only.
- `openssl/include/openssl/configuration.h` is one generated header (the x86_64 variant) used for all
  ABIs, as upstream ships it. Delos calls only the EVP and RAND functions listed above, which do not
  depend on the affected `BN_ULONG` width.
- OpenSSL's arm64 CPU feature setup runs as a constructor of `libmoonlight-core.so`. Up to 4.0.2 it trusted the kernel's
  `HWCAP2_SVE2` alone: it then executed the SVE instruction `cntb`. A kernel that reports SVE2 without SVE
  (the Android emulator on Apple-silicon Macs) gets SIGILL while the library loads.
  `moonlight-core/openssl_armcap.c` runs first and, only for that inconsistent report, hands OpenSSL its
  `OPENSSL_armcap` override with the same capability mask minus SVE and SVE2
  ([#290](https://github.com/DELOS-STREAM/DELOS-android/issues/290)). OpenSSL 4.0.4 checks both bits itself; the guard stays until
  the app has started on that emulator without it.

## 1a. Prebuilt native libraries: the XBOX transport

Five static libraries for each ABI the app has, under `app/src/main/jni/xbox-transport/prebuilt/` (`arm64-v8a` 10.4 MB, `armeabi-v7a` 9.0 MB), and libdatachannel's headers in
`prebuilt/include/rtc/`. `xbox-transport/Android.mk` links them with the shipped `libcrypto.a` of section 1 into `libxbox-transport.so`,
a library of its own beside `libmoonlight-core.so`. Every build type contains it (from 1.8.0) and only
`NativeXboxTransport` loads it. On a device it does not load on there is no XBOX side.

| File | Bytes | SHA-256 |
|---|---:|---|
| `arm64-v8a/libdatachannel.a` | 6,330,794 | `fa72e2e771fed07001b63620856e191f2f5add1d2a039e72e5b8959f0d251eb2` |
| `arm64-v8a/libjuice.a` | 403,580 | `ef66cf4580a24e700ddebbef2b22094b9fd23144017074e1a7c2d258e02ad158` |
| `arm64-v8a/libsrtp2.a` | 179,384 | `1de943bea2275e9c2319abc4279c4ca5bee232ddbce9454af292de0fa39eb3f3` |
| `arm64-v8a/libssl.a` | 2,661,750 | `740852f5e340276665ade4ef273576ba4464381568571c41cc1aee00ccaae74c` |
| `arm64-v8a/libusrsctp.a` | 862,594 | `9318d9e47d359cb99ba1c1cbd0bc9c613c8ae8604590b32ccc3b29e630b7bbc3` |
| `armeabi-v7a/libdatachannel.a` | 5,758,306 | `93901d8974819a21a77b62fbb9f5ff5b1c40f188e2fd6ba6cd5169a507e2ff3c` |
| `armeabi-v7a/libjuice.a` | 311,740 | `6b08e15feea553964d7a245552f9743301e2f6c55121f7b1dcc1a157dff797d1` |
| `armeabi-v7a/libsrtp2.a` | 142,212 | `6c0b1fcebdd71fc8516c554f909fef0f2ee87b64e48100de66ab77854fc69a75` |
| `armeabi-v7a/libssl.a` | 2,140,134 | `f892a00e5ce646454d85eb0c7d06224e89219dc7e810ec7a9d8056ed5bcce3bf` |
| `armeabi-v7a/libusrsctp.a` | 691,310 | `0a979c867cc6d1627c553ead8e50dc3046cc72277d29262bfcad43a718644611` |

| Component | Source and commit | Licence | Used for |
|---|---|---|---|
| libdatachannel 0.25.0 | [paullouisageneau/libdatachannel](https://github.com/paullouisageneau/libdatachannel) tag `v0.25.0` = `af4d275e6a61ba3da7ed83dec8d2edb63f51a2bc` | MPL-2.0 | WebRTC connection, RTP pass-through, data channels |
| libjuice | [paullouisageneau/libjuice](https://github.com/paullouisageneau/libjuice) `9924b454794e00237192c799b7d07d9c7b00af2e` | MPL-2.0 | ICE |
| libSRTP | [cisco/libsrtp](https://github.com/cisco/libsrtp) `d33b8ffb1491a0b4b58a206889f09800cf7310ab` | BSD-3-Clause | SRTP |
| usrsctp | [paullouisageneau/usrsctp](https://github.com/paullouisageneau/usrsctp) `6a768c4618ca2442cfda21064075f84ff94c1863` | BSD-3-Clause | SCTP |
| plog (headers) | [SergiusTheBest/plog](https://github.com/SergiusTheBest/plog) `94899e0b926ac1b0f4750bfbd495167b4a6ae9ef` | MIT | libdatachannel's logger, never switched on |
| OpenSSL (libssl) 4.0.4 | [openssl/openssl](https://github.com/openssl/openssl) tag `openssl-4.0.4` = `17b1bb350226597ba99c8670164dc63576f0d715` | Apache-2.0 | DTLS |

- **Recipe:** `sh tools/xbox/build-transport-libs.sh` (NDK `29.0.14206865`, CMake 3.22.1). It clones the pinned commits and refuses
  sources whose commit or `git archive` SHA-256 differs from the values in the script. libssl has the configuration options of the
  shipped libcrypto. libdatachannel is built without WebSocket.
- **Reproducibility:** two builds of the four libraries other than `libssl.a` on the same Mac were byte-identical (2026-12-27);
  `libssl.a` 4.0.4 was built once (4.0.2 twice, identical).
- **OpenSSL version:** libssl and the shipped libcrypto must have the same version; the script refuses anything else. 4.0.4 contains the
  fixes for the DTLS advisories CVE-2026-84782 (High) and CVE-2026-75806 and the X.509 advisory CVE-2026-84783, which concern this library.
- **ABIs:** the script takes `arm64-v8a`, `armeabi-v7a` (built once, 2026-12-29) and `x86_64`; `Android.mk` builds the library for every ABI that has a `prebuilt/<abi>/`.
- **Licence texts:** `app/src/main/assets/licenses/` and its `INDEX.txt`. MPL-2.0 files may be combined with GPL-3.0 code (MPL-2.0, 3.3); neither library
  carries the "Incompatible With Secondary Licenses" notice. No source of the MPL libraries is changed.
- **Tests:** `sh tools/xbox/build-transport-libs.sh host`, then `sh tools/xbox/test-transport.sh`; `sh tools/xbox/fuzz-transport.sh` throws broken input at it.
  Its `rtp`, `input`, `media` and `loop` tests, built for `armeabi-v7a` against these libraries, passed on an AYN Odin (2026-12-29); no stream has run on a 32-bit device yet.

## 2. Native source code

| Component | Version | Form | Origin | Licence | Licence file |
|---|---|---|---|---|---|
| delos-common-c (fork of moonlight-common-c) | `8c208139e841c9f5fffe6e4f1606bfdf922c9707` (updated with the changes of moonlight-common-c `94c65fd3`) | git submodule `app/src/main/jni/moonlight-core/moonlight-common-c` | [DELOS-STREAM/Delos-common-c](https://github.com/DELOS-STREAM/Delos-common-c): a fork of [ClassicOldSong/moonlight-common-c](https://github.com/ClassicOldSong/moonlight-common-c), which is a fork of [moonlight-stream/moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c); carries the PyroWave protocol commits of Nonary | GPL-3.0 | `LICENSE.txt` in the submodule |
| ENet | `98dbb897ac4a7208038e0782cddedf89dcf0723a` | nested submodule `moonlight-common-c/enet` | [cgutman/enet](https://github.com/cgutman/enet), pinned by moonlight-common-c | MIT | `ENet-MIT.txt` |
| nanors (Reed-Solomon, with `deps/obl`) | `a9b1636f9c98dbfdd0daeaf6982ccd24d1c30f29` | nested submodule `moonlight-common-c/nanors` | [sleepybishop/nanors](https://github.com/sleepybishop/nanors), pinned by moonlight-common-c | MIT | `nanors-MIT.txt` |
| PyroWave | `186f0393b77f7755953b5ecde994bb1cec2e4155` plus Nonary's patches | vendored source in `app/src/main/jni/pyrowave/` | [Nonary/moonlight-qt](https://github.com/Nonary/moonlight-qt) `e4693208c9c1abefdd8c1cd44600e613b3fc14fb`, directory `pyrowave/`; original: [Themaister/pyrowave](https://github.com/Themaister/pyrowave) | MIT | `PyroWave-MIT.txt` |
| Granite (subset) | `b6cffd5ce81f540f0855e6778428483e14763d9b` | vendored with PyroWave | same; original: [Themaister/Granite](https://github.com/Themaister/Granite) | MIT | `Granite-MIT.txt` |
| volk | `47cddf7ed97b94118a08aacb548a411188e016cc` | vendored with PyroWave | same; original: [zeux/volk](https://github.com/zeux/volk) | MIT | `volk-MIT.txt` |
| Vulkan-Headers | `6802bb4733b63ed5efd3adb308a6c885ef180ea1` | vendored with PyroWave | same; original: [KhronosGroup/Vulkan-Headers](https://github.com/KhronosGroup/Vulkan-Headers) | Apache-2.0 OR MIT | `Vulkan-Headers.txt` |
| HowLongToBeat search flow | howlongtobeatpy 1.0.24, `4275a452b9ccd230b7c2a82b8d1a5d851285eb14` | adapted code | [ScrappyCocco/HowLongToBeat-PythonAPI](https://github.com/ScrappyCocco/HowLongToBeat-PythonAPI) | MIT | `howlongtobeatpy.txt` |
| Razer Kishi haptics frames | rumblebridge, `ee612c47cc88427c7e1931466b4f458371142d84` | adapted code (frame layout, bit packer, device rules in `binding/input/razer/`) | [Mokomis/rumblebridge](https://github.com/Mokomis/rumblebridge) | MIT | `rumblebridge-MIT.txt` |

All of it is compiled from source by `ndk-build` (NDK `29.0.14206865`, pinned in `app/build.gradle`).

### PyroWave vendoring

- `tools/pyrowave/vendor.ps1` (PowerShell) makes a sparse clone of `Nonary/moonlight-qt` at the commit
  above, copies `pyrowave/` without tests, benchmarks and desktop tools, and applies the patches in
  `tools/pyrowave/patches/`. Delos has one patch: `0001-granite-query-pool-without-wait.patch`.
- `app/src/main/jni/pyrowave/VENDOR.txt` records the moonlight-qt commit; `VENDOR-moonlight-qt.txt` is
  Nonary's own record of the PyroWave, Granite, volk and Vulkan-Headers commits and of his patches.
- Checked on 2026-11-15: the tracked tree differs from `Nonary/moonlight-qt@e4693208` `pyrowave/` only in
  `Granite/vulkan/query_pool.cpp` (exactly the Delos patch), in the files the script leaves out, and in
  Delos' own `Android.mk` and `VENDOR.txt`.
- Do not edit the vendored tree by hand: add a patch and rerun the script. Nothing enforces this yet.

### Generated SPIR-V that cannot be rebuilt here: `slangmosh.hpp`

`app/src/main/jni/pyrowave/pyrowave/shaders/slangmosh.hpp`, `slangmosh_scaler.hpp` and `slangmosh_test.hpp`
hold precompiled SPIR-V of the PyroWave codec as C++ arrays. They run on the device GPU.

- They are generated upstream by Granite's `slangmosh` tool (`pyrowave/slangmosh.sh`) from the `.comp`,
  `.frag` and `.vert` files next to them. **The generator is not in this repository, so Delos cannot
  regenerate them.**
- They are taken unmodified from `Nonary/moonlight-qt@e4693208` (byte-identical, checked 2026-11-15). They
  differ from the original author's files at `Themaister/pyrowave@186f0393`, because Nonary's patches
  changed two shaders and regenerated the bank.
- Not verified: that the arrays match the GLSL sources beside them.

### Generated SPIR-V that can be rebuilt: `shaders_spv.h`

`app/src/main/jni/pyrowave-renderer/shaders_spv.h` holds the 6 SPIR-V modules of Delos' own renderer.

- Sources: `app/src/main/jni/pyrowave-renderer/shaders/`. Regenerate with
  `GLSLC=$ANDROID_HOME/ndk/29.0.14206865/shader-tools/<host>/glslc ./build.sh` in that directory
  (`glslc -O --target-env=vulkan1.1`). The script needs GNU `od` (`-w16`), so it does not run with the
  stock macOS `od`.
- The review of 2026-11-15 rebuilt all 13 modules with the NDK r29 `glslc` and found them identical to
  the tracked header. No automated check repeats this yet: a shader change must regenerate the header in
  the same commit.

## 3. Fonts, icons and sounds

| File | Source | Version | Licence | Licence file |
|---|---|---|---|---|
| `app/src/main/res/font/unbounded.ttf` | [google/fonts](https://github.com/google/fonts) `ofl/unbounded` | commit `e7db6ca603fd4862010383ff17ffd6cc4ffac1c0` | OFL-1.1 | `Unbounded-OFL.txt` |
| `app/src/main/res/font/figtree.ttf` | google/fonts `ofl/figtree` | same commit | OFL-1.1 | `Figtree-OFL.txt` |
| `app/src/main/res/font/jetbrains_mono.ttf` | [google/fonts](https://github.com/google/fonts/tree/main/ofl/jetbrainsmono) `ofl/jetbrainsmono`, unmodified variable font | SHA-256 in `third_party/CHECKSUMS.sha256` | OFL-1.1 | `JetBrainsMono-OFL.txt` |
| `app/src/main/assets/phone-key/unbounded.woff2`, `figtree.woff2` | the two fonts above, subset with fontTools (Latin, Latin Extended, Cyrillic; Unbounded instanced at weight 600) for the phone key page | same commit | OFL-1.1 | `Unbounded-OFL.txt`, `Figtree-OFL.txt` |
| `app/src/main/res/font/phosphor_regular.ttf`, `phosphor_fill.ttf` | [phosphor-icons/web](https://github.com/phosphor-icons/web) plus approved input artwork below | `v2.1.2` plus local SVGs | MIT base; OFL-1.1 lettering; CC0-1.0 brand paths | `Phosphor-LICENSE.txt`, `Figtree-OFL.txt`, `Simple-Icons-CC0.txt` |
| `app/src/main/res/raw/ui_<cue>.wav`, `ui_<cue>_v2..v4.wav` (20 cues, 4 takes each) | synthesized for Delos by `tools/sounds/make_ui_sounds.py` and `csound_family.py` (Csound 7 physical models; no recordings or third-party audio), chosen by the owner | 2026-11-27 | original to Delos, project licence | n/a |
| `app/src/main/res/raw/intro_fx.wav` | made for Delos by the owner (Meitoncz) | 2026-11-24 | original to Delos, project licence | n/a |

All `ui_*.wav` files come out of the generator loudness-matched: the loudest 400 ms (a short-term loudness window, silence after the end counted) at −30 dBFS RMS with peaks at or below −3 dBFS; a few short percussive cues are peak-limited below that. Running `python3 tools/sounds/make_ui_sounds.py` (needs `csound`) reproduces them and the comparison gallery in `build/sound-gallery/`.

The volume dial adds the upstream `headphones` and `bluetooth` glyphs as `VOLUME_HEADPHONES` and `VOLUME_BLUETOOTH`.
They use the same pinned Phosphor sources and MIT notice; both generated font digests are in `third_party/CHECKSUMS.sha256`.

- Fonts: `tools/fonts/subset_fonts.py` downloads the eight source files, checks each against a SHA-256
  digest in the script, and writes the four subset TTFs, the licence files, `Symbols.kt` and
  `docs/prototype/phosphor-icons.css`. See `docs/ICONS.md`. The fontTools version is not pinned, so the
  inputs are verified but the byte identity of a fresh subset is not.
- Sounds: the files are used as delivered (WAV, 48 kHz, 24-bit, stereo); their bytes are recorded in
  `third_party/CHECKSUMS.sha256`.
- Avatars (`app/src/main/assets/avatars/`) and the demo artwork (`app/src/main/assets/artwork/`) are
  images made for Delos; see `docs/GUI.md` and `docs/CREDITS.md`.

### Controller and Mac input artwork in the icon fonts

`tools/fonts/controller/` contains 308 approved original hardware-informed SVGs (Xbox,
DualSense, DualShock 4 and Joy-Con); `tools/fonts/mac/` contains 366 original keyboard,
mouse and trackpad SVGs. Both styles retain their native 256-unit artwork without rescaling.
The geometry is original to Delos except for the following components; no SF Symbols or
commercial controller icon pack is included.

| Component | Source | Licence | Notice |
|---|---|---|---|
| Figtree Medium lettering converted to contours | [google/fonts, pinned Figtree source](https://github.com/google/fonts/tree/e7db6ca603fd4862010383ff17ffd6cc4ffac1c0/ofl/figtree) | OFL-1.1, retained for the derived lettering | `Figtree-OFL.txt`, also beside both SVG sets |
| Xbox and PlayStation Guide marks; the PlayStation logo of the start screen's PlayStation tab (`tools/fonts/console/playstation-mark*.svg`, the same path scaled into the 256 grid); the XBOX logo of the XBOX tab (`xbox-mark*.svg`, likewise) | [Simple Icons 11.0.0](https://github.com/simple-icons/simple-icons/tree/11.0.0) | CC0-1.0; trademark rights are not waived | `Simple-Icons-CC0.txt`, also beside controller sources |

Figtree's pinned variable source SHA-256 is
`26ad3db9b31ff7dde67a91ff515d022d2f495cd506590699cf264f0bfe6fb714`;
its unchanged OFL notice SHA-256 is
`140d37233e7f3ce7313798befa9600893bcceaf41a55fa0fa5ad52f7f657a268`.
The Figtree component is not relicensed as MIT.

`tools/fonts/controller/brand-marks.json` preserves the original Simple Icons path data and
these original-file identities:

| Mark | Versioned source URL | SHA-256 |
|---|---|---|
| Xbox | https://raw.githubusercontent.com/simple-icons/simple-icons/11.0.0/icons/xbox.svg | `c5ec61839e921542b3581d9aab7d72b822200975c4b508ea4f9bc02ce4c6f025` |
| PlayStation | https://raw.githubusercontent.com/simple-icons/simple-icons/11.0.0/icons/playstation.svg | `b68b4d7b63443759b9c4d77a5501c5758eeae06a6d594d278d5eb6cb4d3dbbe4` |

The marks identify controller controls, not sponsorship or endorsement. Canonical SVGs,
their notices and brand metadata have individual SHA-256 entries in
`third_party/CHECKSUMS.sha256`. `custom.json` and `icons.txt` connect all 337 pairs to
stable, collision-checked U+F001–U+F151 mappings, preserving Logo at U+F000.
Generation uses the existing pipeline described in `docs/ICONS.md`.

## 4. Build tools

### Gradle wrapper

| Item | Value |
|---|---|
| Gradle version | 9.9.1 (`gradle/wrapper/gradle-wrapper.properties`) |
| Distribution | `https://services.gradle.org/distributions/gradle-9.9.1-bin.zip` |
| `distributionSha256Sum` | `d8a18a7a841dd5df825d35a685fad6f2d7f12ac0c280e57b67c27b4a520ba228` (equals `gradle-9.9.1-bin.zip.sha256` on services.gradle.org) |
| `gradle/wrapper/gradle-wrapper.jar` SHA-256 | `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8` (equals `gradle-9.9.1-wrapper.jar.sha256` on services.gradle.org) |
| Licence | Apache-2.0 (build tool, not shipped) |

The wrapper downloads the distribution and refuses it when the checksum differs. To move to another
Gradle version, take the checksum from `https://services.gradle.org/distributions/gradle-<version>-bin.zip.sha256`
and run this command twice (the first run updates the properties, the second the jar and the scripts):

```sh
./gradlew wrapper --gradle-version <version> --distribution-type bin --gradle-distribution-sha256-sum <checksum>
```

Then compare `shasum -a 256 gradle/wrapper/gradle-wrapper.jar` with
`https://services.gradle.org/distributions/gradle-<version>-wrapper.jar.sha256`, and update the jar's line
in `third_party/CHECKSUMS.sha256` and the table above.

### Repositories

Maven Central and Google's Maven repository serve everything, with one exception:
[JitPack](https://jitpack.io) serves exactly `com.github.cgutman:ShieldControllerExtensions`, which is
published nowhere else. The root `build.gradle` declares JitPack with `exclusiveContent`, so no other
module is ever looked up there and that module is never looked up elsewhere. JitPack builds artefacts on
demand; the checksum in `gradle/verification-metadata.xml` pins the one Delos uses
(`ShieldControllerExtensions-1.0.1.aar`, SHA-256 `f53ddeedfa584db60d66e11ba675d322813b60706f9b213976bf95994fcb7384`).

### Dependency verification

`gradle/verification-metadata.xml` lists the SHA-256 of every artefact Gradle resolves: plugins, the
Android Gradle plugin's tools, libraries, their POM and module files. Gradle checks each download and each
cached file against it and fails the build on a mismatch or an unlisted artefact.

- The checksums were recorded from the artefacts as downloaded on 2026-11-15 (trust on first use). They
  are not compared with signatures (`verify-signatures` is off).
- `aapt2` is a per-host binary: the macOS checksum was recorded by Gradle, the Linux and Windows ones were
  added by downloading the two jars from Google's Maven repository.
- `*-sources.jar` and `*-javadoc.jar` are trusted without a checksum: only an IDE fetches them and they
  never reach a build classpath.
- Robolectric downloads its `android-all` runtime jars itself during unit tests. They do not pass through
  Gradle's resolution and are **not** covered.
- The file also lists JaCoCo 0.8.13 (`org.jacoco`, `org.ow2.asm` 9.8) for the unit-test coverage report.
- Verified on 2026-11-15 with an empty Gradle user home: the full build (unit tests, debug and release
  APK, lint) and the coverage report pass with verification on.

When a dependency or plugin is added or its version changes, regenerate the entries in the same commit.
Use an empty Gradle user home, because a warm cache hides files that a fresh machine downloads:

```sh
export GRADLE_USER_HOME=$(mktemp -d)
./gradlew --write-verification-metadata sha256 :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
./gradlew --write-verification-metadata sha256 :app:jacocoDebugUnitTestReport
rm -rf "$GRADLE_USER_HOME"; export GRADLE_USER_HOME=$(mktemp -d)
./gradlew --no-daemon clean :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
```

- Gradle adds the new entries and keeps the old ones. Review the diff: it must contain only the artefacts
  you meant to change. Remove entries of versions that are no longer used.
- The last command is the proof. Gradle's generator misses a few BOM and parent-POM files that only a
  cold build fetches (four on 2026-11-15: `guava-parent-33.4.0-jre.pom`, two `junit-bom` module files,
  `kotlinx-coroutines-bom-1.8.0.pom`). When the cold build reports "Dependency verification failed" for
  such a file, compare its SHA-256 with the `.sha256` file next to it in the repository and add the entry
  by hand, with an `origin` that says so.
- Re-add the Linux and Windows `aapt2` lines when the Android Gradle plugin version changes.
- If a build fails with "Dependency verification failed" for a version nobody changed, do not regenerate:
  a changed checksum for an unchanged version is the event this file exists to catch.

### Build plugins

| Plugin | Version | Licence |
|---|---|---|
| Android Gradle plugin (`com.android.tools.build:gradle`) | 9.4.0 | Apache-2.0 |
| Kotlin Gradle plugin, Compose compiler plugin | 2.4.21 | Apache-2.0 |
| Android NDK | 29.0.14206865 | Android SDK licence (downloaded by the Android Gradle plugin, not through Maven) |

## 5. Java and Kotlin libraries

All versions are exact; there are no dynamic versions. Direct dependencies in `app/build.gradle`:

| Library | Version | Repository | Licence | Licence file |
|---|---|---|---|---|
| `org.bouncycastle:bcprov-jdk18on` | 1.87 | Maven Central | MIT | `BouncyCastle-MIT.txt` |
| `org.bouncycastle:bcpkix-jdk18on` (brings `bcutil-jdk18on` 1.87) | 1.87 | Maven Central | MIT | `BouncyCastle-MIT.txt` |
| `org.jcodec:jcodec` | 0.2.5 | Maven Central | BSD-2-Clause | `JCodec-BSD-2-Clause.txt` |
| `com.squareup.okhttp3:okhttp` (brings Okio 3.18.1) | 5.5.1 | Maven Central | Apache-2.0 | `OkHttp-Apache-2.0.txt`, `Okio-Apache-2.0.txt` |
| `org.jmdns:jmdns` (brings SLF4J API 2.0.7, MIT) | 3.6.5 | Maven Central | Apache-2.0 | `JmDNS-Apache-2.0.txt`, `SLF4J-MIT.txt` |
| `com.github.cgutman:ShieldControllerExtensions` | 1.0.1 | JitPack | MIT | `ShieldControllerExtensions-MIT.txt` |
| `com.google.code.gson:gson` (brings Error Prone annotations 2.50.0) | 2.15.0 | Maven Central | Apache-2.0 | `Gson-Apache-2.0.txt`, `ErrorProne-Annotations-Apache-2.0.txt` |
| `com.google.zxing:core` | 3.5.4 | Maven Central | Apache-2.0 | `ZXing-Apache-2.0.txt` |
| `androidx.annotation:annotation` | 1.11.0 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `androidx.appcompat:appcompat` | 1.8.0 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `androidx.preference:preference` | 1.2.1 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `com.google.android.material:material` | 1.14.0 | Google | Apache-2.0 | `Material-Components-Apache-2.0.txt` |
| `androidx.compose:compose-bom` (foundation, ui, animation 1.12.1) | 2026.09.00 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `androidx.activity:activity-compose` | 1.13.0 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-viewmodel-compose` | 2.11.0 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt` |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.11.0 | Maven Central | Apache-2.0 | `kotlinx-coroutines-Apache-2.0.txt` |
| `dev.chrisbanes.haze:haze-blur`, `haze-glass` (bring JetBrains Compose Multiplatform 1.13.0 on Linux) | 2.2.0 | Maven Central | Apache-2.0 | `Haze-Apache-2.0.txt`, `JetBrains-Compose-Apache-2.0.txt` |
| `androidx.media3:media3-exoplayer`, `media3-exoplayer-hls` (bring the other Media3 modules 1.11.1, Guava 33.3.1-android and Guava failureaccess 1.0.2) | 1.11.1 | Google | Apache-2.0 | `AndroidX-Apache-2.0.txt`, `Guava-ListenableFuture-Apache-2.0.txt` |
| `com.android.tools:desugar_jdk_libs` (core library desugaring) | 2.1.5 | Google | GPL-2.0 with Classpath exception | `desugar_jdk_libs-GPL-2.0-with-Classpath-exception.txt` |

Bouncy Castle also implements PlayStation secp256k1 ECDH through its lightweight API in `ps/PsSession.kt`;
Android's built-in providers do not supply that curve.

Transitive runtime libraries with their own licence file: Kotlin standard library 2.4.21, kotlinx.serialization
1.7.3, JetBrains annotations 23.0.0, JSpecify 1.0.0, Guava ListenableFuture 1.0, Guava 33.3.1-android and failureaccess 1.0.2 (all Apache-2.0; Guava's licence file covers them). The
complete resolved set, with checksums, is in `gradle/verification-metadata.xml`;
`./gradlew :app:dependencies --configuration releaseRuntimeClasspath` prints the tree.

Test-only, not shipped: JUnit 4.13.2 (EPL-1.0), `androidx.test:core` 1.7.0 (Apache-2.0), Robolectric 4.17
(MIT), Mockito 5.19.0 (MIT), JaCoCo 0.8.13 (EPL-2.0).

### Licence texts in the app

`app/src/main/assets/licenses/` holds one file per project and `INDEX.txt`, which maps component and
version to its file. Each file added in the 2026-11-15 review starts with one line naming the component,
its version and the URL the text was read from, followed by the text exactly as the project publishes it.
`Delos-GPL-3.0.txt` is the license of the app itself, a byte-identical copy of `LICENSE`. `LicenseAssetsTest`
checks that copy and that `INDEX.txt` and the folder name the same files.
The files are packaged into the APK. The app does not show them on a screen yet.

## 6. Known gaps

Stated plainly, so nobody has to find them:

1. **OpenSSL 4.0.4 is the newest 4.0 release** (checked 2026-12-27); 4.1.1 is the newest of all. The 30 advisories fixed in 4.0.3 and 4.0.4
   (highest: CVE-2026-84782, High, DTLS) are in TLS, DTLS, QUIC, ECH and DANE (`libssl`, which only the XBOX transport contains, at 4.0.4: section 1a), X.509, CRL, PEM, CMS and CMP,
   EC and SM2 arithmetic, and the AES-SIV and AES-GCM-SIV ciphers. DELOS calls only `EVP_aes_128_gcm`, `EVP_aes_128_cbc`, the
   `EVP_Encrypt*`/`EVP_Decrypt*`/`EVP_CIPHER_CTX_*` functions and `RAND_bytes`, so **none of them affects code DELOS uses**. That comes from a
   search of the source for OpenSSL calls, not from a linker map of the shipped library.
2. **opus is not rebuilt from source by this project.** The upstream artifact expired on 2026-12-01; the owner retains external copies checked
   again on 2026-11-28 (see the evidence below).
3. **The delos-common-c update was tested on one device and one host only.** On 2026-11-15 delos-common-c
   (pin `8c208139`) was updated with the changes of `moonlight-stream/moonlight-common-c` `master` (`94c65fd3`,
   65 commits: fixes to the RTSP parser, STUN validation, replay detection, video frame reassembly bounds and a
   use-after-free of queued controller packets); the 12 Delos and Artemis commits of the fork are kept.
   Evidence (2026-11-15), AYN Odin 2 Portal Max with Vibepollo on Windows: H.264, HEVC, AV1, PyroWave 4:4:4 and
   PyroWave HDR start and end; audio, controller and keyboard input, rumble, reconnect after a Wi-Fi drop and
   the link test work. Vibepollo crashed once at the end of an HEVC HDR stream; two repeats of the same case
   did not crash, and the cause is not known. Not tested: Apollo, Sunshine, a Linux host, an HDR switch during
   a stream, STUN.
   On 2026-12-16 (1.7.0) upstream `master` (`10f876bf`) was 38 commits ahead of `94c65fd3` (2026-12-10 to
   12-15: data-race and termination fixes, packet-size, FEC-shard and RTSP/SDP validation, new key APIs). They
   are not merged into 1.7.0: a protocol-library update needs its own device test, which a release-day change
   cannot have.
4. **`slangmosh.hpp` cannot be regenerated here** (section 2).
5. **No automated check** yet compares the vendored PyroWave tree with its pinned commit, or
   `shaders_spv.h` with its sources.
6. **Robolectric's runtime jars and the NDK** are downloaded outside Gradle's dependency verification.
7. **Vulnerability databases were not queried** for opus, the Maven dependencies or the npm dependencies
   of `tools/metadata-worker` and `tools/report-worker` (which are separate services with their own
   `package-lock.json`, not part of the app).
8. **History:** the git history still contains about 350 MB of `.tflite` depth-model files that an
   upstream fork added in 2025 and Delos removed. They are not in the current tree and are not shipped.

## 7. PlayStation Remote Play: trademarks and origin

**No affiliation.** The PlayStation Remote Play support is an unofficial, community-made feature. Delos and its authors are
not affiliated with, endorsed, sponsored or approved by Sony Interactive Entertainment Inc. or any of its affiliates. Sony
does not support this feature and may change its consoles or services so that it stops working.

**Trademarks.** "PlayStation", the "PS" family logo, "PS5", "PS4", "DualSense", "DUALSHOCK" and "Remote Play" are registered
trademarks or trademarks of Sony Interactive Entertainment Inc. Delos uses these names only to describe compatibility
(nominative use). The origin of the controller and console symbols in the icon fonts is described in section 3.

**Origin of the implementation.**

| Item | State |
|---|---|
| Protocol code (`app/src/main/java/com/limelight/ps/`) | Written for Delos from the description in `docs/research/ps-remote-play-protocol.md`. It contains no Sony source code and no source code of another Remote Play client |
| Sony SDKs, libraries or binaries | None used, none shipped |
| Protocol constants (`PsConstants.kt`, generated by `tools/ps/gen_constants.py`) | Shipped. These are key tables and client identifiers that the protocol requires for interoperability. They originate from Sony's Remote Play client and were published by third parties; `docs/research/ps-remote-play-constants.md` lists each one |
| PlayStation Network sign-in | Done on Sony's own web page inside the app. Delos keeps the account ID that links a console; it never sees the password |
| Use | Needs the user's own console and PlayStation Network account. Whether this use fits Sony's terms of service is for the user to judge; this document is not legal advice |

## 8. XBOX console play: trademarks and origin

**No affiliation.** The XBOX support is an unofficial, community-made feature. DELOS and its authors are not affiliated with,
endorsed, sponsored or approved by Microsoft Corporation or any of its affiliates. Microsoft does not support this feature and may
change its consoles or services so that it stops working.

**Trademarks.** "XBOX", the XBOX logo, "XBOX Series X", "XBOX Series S" and "XBOX One" are trademarks of the Microsoft group of
companies. DELOS uses these names and the logo only to describe compatibility (nominative use). The origin of the logo's drawing is
described in section 3.

**Origin of the implementation.**

| Item | State |
|---|---|
| Protocol code (`app/src/main/java/com/limelight/xbox/`) | Written for DELOS from a behaviour description of its own. It contains no Microsoft source code and no source code of another client |
| Microsoft SDKs, libraries or binaries | None used, none shipped |
| Background (`shell/xbox/XboxWave.kt`) | An original drawing from formulas, inspired by the console's dynamic backgrounds; no image, video or code of Microsoft's |
| Microsoft account sign-in | Done on Microsoft's own web page on any device, with a code. DELOS never sees the password |
| Use | Needs the user's own console and Microsoft account. Whether this use fits Microsoft's terms of service is for the user to judge; this document is not legal advice |

## Evidence (2026-11-28)

Upstream artifact `9833932661` (`moonlight-android-deps.zip`) is downloaded again on 2026-11-28, before its
2026-12-01 expiry. Its SHA-256 matches
`354ad373cd160cb18a863e04222a16d13cfa49647c6c1fe3f3d5665ba03efbd8`.
Comparison with `cmp` finds all eight `.a` files byte-identical to the libraries tracked then (OpenSSL 4.0.2 and opus 1.6.1). The owner keeps copies
outside the repository. This preserves the upstream artifact comparison, not a source rebuild or build attestation.

## The XBOX transport on Linux

Every build of DELOS for Linux makes `libdelos-xbox-transport.so` from `app/src/main/jni/xbox-transport` and
libdatachannel with its bundled libjuice, libsrtp2 and usrsctp. `tools/linux/build-xbox-transport-libs.sh` takes the tag, the commits and
the archive's SHA-256 from Android's `tools/xbox/build-transport-libs.sh` and refuses anything else; OpenSSL is the package's: the system's,
or the bundled one of the portable package. No binary of it is tracked. One line of
libdatachannel is compiled changed, for GCC 10: `random_seed()` in `src/impl/utils.cpp` calls its constructor with parentheses (the script makes the
change and says why). The licences lie in the package under `licenses/upstream` (`app/src/main/assets/licenses`).

## Local Linux SteamOS test bundle dependencies

The Flatpak packager records generated native dependencies by SONAME, installed
Arch/CachyOS package/version, source-project URL, license declaration and SHA256
in `licenses/flatpak-native/native-dependencies.json`, with package/common license
texts. These generated binaries are not tracked. libc/C++/graphics loaders and
GPU drivers come from Freedesktop Platform 26.08 and its graphics extensions.
The standalone Valve gamescope WSI layer comes from gamescope 3.17.0-1, source
[ValveSoftware/gamescope](https://github.com/ValveSoftware/gamescope), package
licenses BSD-2-Clause/BSD-3-Clause/LicenseRef-Reshade; its LICENSE is included.
No Moonlight Qt binary is bundled or used at runtime. Corresponding distro build
recipes/source review is a public-distribution gate; this is a local test bundle,
not a reproducible SDK/Flathub release. Exact archive/source verification and
physical limits are recorded in PORTING.md and [SteamOS notes](LINUX_STEAMOS.md).

## Linux release: bundled native libraries

The standard portable Linux package carries OpenSSL 4.1.1 (Apache-2.0), FFmpeg 9.1 (LGPL-3.0-or-later, configured with
`--enable-version3`, no GPL or non-free parts), dav1d 1.5.5 (BSD-2-Clause) and libplacebo 7.387.0 (LGPL-2.1-or-later;
compiled with fast_float and the Steam Runtime SDK's glslang and SPIRV-Tools). They are not tracked: the
[Linux release workflow](../.github/workflows/linux-release.yml) builds them from source in Steam Runtime 3's sniper SDK
with `tools/linux/build-bundled-natives.sh`, which pins each version, URL and SHA-256 (libplacebo: tag and commit, with
its submodules). The app carries their licence texts and a README with versions, sources, checksums and the FFmpeg
configuration in `licenses/bundled-native`; the release carries their exact sources
(`delos-linux-bundled-native-sources-<tag>.tar`). Build tools only, not shipped: NASM 3.02, Meson 1.11.1,
patchelf 0.19.3 and the Eclipse Temurin JDKs (`tools/linux/install-temurin.sh`).

## Linux Steam artwork

`linux-desktop/package/linux/steam-art/` holds the DELOS team's own Steam library artwork that the DELOS installer puts in
Steam's grid folder: `cover.png` (600×900), `wide.png` (920×430), `hero.png` (3840×1240) and `logo.png` (1280×295),
rendered from the landscape of the DELOS launch film, approved by the owner (2027-01-02). SHA-256: cover
`fe1d9ab762158844d69c7f47b9e9ac1ef85f2479c5a0914992b4a5360d608ee2`, wide
`fd1e8ec084a2cd89664c14cce2766facbe5ebd6924cea50840020f41f8815359`, hero
`71aad5eaf3fd75946df98c568b42b09145fbc2357313583d875133483961ad1a`, logo
`ff9b97ca1ea0a38441e6d4d98dfe6822142606c3ffaccc2c7dea9f678f48b1cb`. Licence: the repository's GPL-3.0. Artwork of an earlier
release that DELOS finds in a player's Steam (exactly the files `steam-art/replaced.txt` names by size and SHA-256) is replaced by these
([UPDATES.md](UPDATES.md#delos-for-linux)); a new set adds the one it replaces to that list.
