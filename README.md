<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/logo-dark.png">
  <img src="docs/readme/logo-light.png" alt="Delos" width="420">
</picture>

**Game streaming for Android handhelds**, with a console-like interface you can drive entirely with a gamepad.

[![Latest release](https://img.shields.io/github/v/release/DELOS-STREAM/DELOS-android?display_name=tag&sort=semver&color=4fd2ee&labelColor=151b2b&label=release)](https://github.com/DELOS-STREAM/DELOS-android/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/DELOS-STREAM/DELOS-android/total?color=4fd2ee&labelColor=151b2b&label=downloads)](https://github.com/DELOS-STREAM/DELOS-android/releases)
[![License: GPL v3](https://img.shields.io/github/license/DELOS-STREAM/DELOS-android?color=fbbd44&labelColor=151b2b)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-4fd2ee?logo=android&logoColor=white&labelColor=151b2b)](docs/BUILDING.md)
[![Stars](https://img.shields.io/github/stars/DELOS-STREAM/DELOS-android?style=flat&color=fbbd44&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-android/stargazers)
[![Open issues](https://img.shields.io/github/issues/DELOS-STREAM/DELOS-android?color=e8639a&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-android/issues)
[![Last commit](https://img.shields.io/github/last-commit/DELOS-STREAM/DELOS-android?color=4fd2ee&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-android/commits/main)

[![Discord](https://img.shields.io/badge/Discord-join-5865f2?logo=discord&logoColor=white&labelColor=151b2b)](https://discord.gg/XabhKyw4w6)
[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-support-ff5e5b?logo=kofi&logoColor=white&labelColor=151b2b)](https://ko-fi.com/meiton)
[![Website](https://img.shields.io/badge/website-delos--stream.com-fbbd44?logo=googlechrome&logoColor=white&labelColor=151b2b)](https://delos-stream.com)
[![Add to Obtainium](https://img.shields.io/badge/Obtainium-add-6438b5?labelColor=151b2b)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/DELOS-STREAM/DELOS-android)

<img src="docs/readme/dashboard.webp" alt="The Delos library on a handheld" width="820">

</div>

An Android game streaming client built for gaming handhelds. It streams from a PC, built and tested with [Vibepollo](https://github.com/Nonary/Vibepollo) ([Apollo](https://github.com/ClassicOldSong/Apollo) and [Sunshine](https://github.com/LizardByte/Sunshine) use the same protocol and are expected to work; they are not tested yet), and from a PlayStation 5 through Remote Play on the home network.

> Delos is developed and tested by one person on one handheld. Reports from other devices are welcome.

## ✨ What is Delos?

Delos streams games from your PC or your PlayStation 5 to an Android handheld. It is built for the handheld first: a console-like interface native to Android that works with the D-pad, sticks and A/B/X/Y, instead of a phone app stretched onto a bigger screen. It started as a fork of [Artemis](https://github.com/ClassicOldSong/moonlight-android), which is a fork of [Moonlight](https://github.com/moonlight-stream/moonlight-android), and has since gone its own way.

## 🔌 Works with

| | Area&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp; | Details |
|---|---|---|
| 🖥️ | **Hosts** | [Vibepollo](https://github.com/Nonary/Vibepollo) (recommended, and the host Delos is tested with, on Windows). [Apollo](https://github.com/ClassicOldSong/Apollo), [Sunshine](https://github.com/LizardByte/Sunshine) and hosts on Linux use the same protocol and are expected to work, but are not tested yet: reports are welcome. |
| 🎮 | **PlayStation** | A PlayStation 5 through Remote Play on the home network, tested with one PS5. A PS4 and play over the internet are not tested. |
| 📱 | **Devices** | Android 10 or newer, made for gaming handhelds (landscape). Developed and tested on one 1080p handheld (AYN Odin 2 Portal Max, Android 13) with a Windows host. |

## 🎮 Highlights

| | Area&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp; | What you get |
|---|---|---|
| 🎮 | **PlayStation Remote Play** | Your PS5 next to your PCs: pair once with the console's PIN, then play in the same stream screen with HEVC up to 1080p at 60 fps, the upscaler and the stream menu. HDR is not verified; see [the verification limits](docs/PS_REMOTE_PLAY.md#not-verified). Settings of its own, rest mode wake-up, and a return straight into the stream within five minutes after a switch to another app. |
| 📚 | **Library** | A console-like shelf for games, Desktop and programs; every screen works with the controller, touch works too. |
| 🖼️ | **Artwork and facts** | Covers, wide covers, backgrounds, logos and animated heroes from SteamGridDB with your own key; genres, themes, HowLongToBeat time and native-HDR badges; filter by genre, theme, HDR and length. Genres, themes and HDR facts come through a small Delos metadata service; a build without it does not show them. |
| 🔍 | **Upscaling** | SGSR 1 and SGSR2-DV (Delos Video, an experimental adaptation of Qualcomm's SGSR 2 for streamed video), each in Normal or Quality, or sharpen only. |
| 🎞️ | **DELOS Tide (beta)** | Frame generation: 2×, 3× or 4× generated frames between the game's pictures, in PC and PlayStation streams. Needs a Snapdragon graphics driver with frame extrapolation; fast camera turns can warp. |
| 🌊 | **PyroWave** | Native decoder for the open, low-latency PyroWave codec when your host (Vibepollo) encodes it. |
| 📶 | **Link test** | Measures the real link to the PC and recommends a bitrate for your codec (Vibepollo). |
| 🎚️ | **Per-app settings** | Every app can override stream, display and controller settings; small chips show the estimated GPU, latency and network cost of each value. |
| 🕹️ | **Handheld feel** | Rumble feel presets for small motors (chosen by feel on one handheld), gyro with smoothing, motion sensors for the PC. A wired DualSense plays haptics and adaptive triggers in PC and PlayStation streams. |
| 🔄 | **Variable refresh rate** | Auto, on or off for displays that report adaptive refresh (Android 16). Not yet tested on real VRR hardware. |
| 🖥️ | **Dual screen** | A companion for dual-screen handhelds. Not yet tested on a real one. |
| 🎨 | **Look** | Eight palettes, sixteen avatars and profiles, animated backgrounds, interface sounds. |
| 🌍 | **Languages** | Ten languages. The translations were not audited by a native speaker of each language yet; corrections are welcome. |

<div align="center">
<sub>More on the <a href="https://delos-stream.com">website</a>.</sub>
</div>

## ❓ Quick answers

- **Is it free?** Yes, open source under GPL-3.0, with no Delos account. PlayStation pairing requires a PlayStation Network account.
- **Does it replace Moonlight?** It is a separate app with its own application ID, so it installs next to Artemis and Moonlight.
- **Where is the PC part?** Delos is only the client. Install Vibepollo, Apollo or Sunshine on the PC. A PlayStation 5 needs nothing installed: enable Remote Play on the console and sign in to PlayStation Network once while pairing.

## 📥 Get Delos

Download the APK for your device from the [releases page](https://github.com/DELOS-STREAM/DELOS-android/releases): `arm64-v8a` for almost every handheld and phone, `armeabi-v7a` only for old 32-bit devices. `SHA256SUMS.txt` on the same page lists the checksums. To get updates, add the repository to [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/DELOS-STREAM/DELOS-android). Delos can also check for a new release itself once a day (it contacts only api.github.com, can be switched off in Settings → About) and, when you agree, download, verify and install it; [docs/UPDATES.md](docs/UPDATES.md) records a real signed update and the remaining verification limits.

## 🐧 Native Linux port

> **Maintainers and contributors:** the current state of DELOS for Linux (the shared Android shell with the in-process
> engine on `linux/real-shell`), build and test commands and the port workflow are in
> [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md); agent rules in [AGENTS.md](AGENTS.md).

A native Linux desktop port is under active development on the `linux-native`
branch. It reuses DELOS Compose UI and GameStream code and links the original
Moonlight common C engine; it is not Moonlight Qt, Android emulation, or a
release-ready client. Discovery lists only `_nvstream._tcp.local.` candidates
that pass GameStream `/serverinfo` validation; paired hosts remain visible with
online/offline status and manual host entry accepts explicit ports. The current
preview supports pairing, app enumeration, a native session-start path,
runtime-discovered VA-API/software video decode, Opus playback, and SDL
controller plus keyboard/mouse forwarding. Sunshine authentication, a GoldenEye
007 launch, and Xbox Elite Series 2 remote gameplay have been physically
verified. Sustained visible video playback on Intel HD 630 has not been verified;
BUG-010 remains open. See
[PORTING.md](PORTING.md) for exact current status and hardware test instructions.
Preview 22 adds an experimental VA-API NV12-to-EGL/GLES DMA-BUF presentation
path alongside the Compose fallback; it must be validated on the physical
Wayland display before it can be treated as a supported streaming path.

On CachyOS/Arch, development builds need JDK 17, CMake, a C/C++ toolchain,
pkg-config, SDL2, FFmpeg development libraries (`libavcodec`, `libavutil`,
`libswscale`, and `libavformat` and `libswresample` for game trailers), Opus, PulseAudio client libraries, OpenSSL and VA-API drivers.
From the repository root, build and run the Linux client with:

```sh
./linux-desktop/gradlew test jar --console=plain --no-daemon --max-workers=2 --offline
./linux-desktop/gradlew run --console=plain
```

The desktop Gradle project is independent of the Android SDK and builds the
original Moonlight C core and JNI adapters with at most two native jobs. For a
portable app-image directory bundled with a Java runtime, project native
libraries, CachyOS user launcher installer and SHA-256 sidecar:

```sh
./linux-desktop/gradlew createDistributable writeLinuxTarChecksum --console=plain --no-daemon --max-workers=2 --offline
cd linux-desktop/build/distributions
sha256sum -c delos-linux-1.3.3-preview-22-x86_64.tar.gz.sha256
tar -xzf delos-linux-1.3.3-preview-22-x86_64.tar.gz
cd delos-linux-1.3.3-preview-x86_64
./install-user.sh
```

This development preview installs under `~/.local/opt/delos-linux-preview` and
adds a launcher under `~/.local/share/applications`; it does not write system
paths. Use `./uninstall-user.sh` from the extracted archive to remove those
application files. Configuration, paired certificates and the native cache
remain under XDG directories.

On Arch Linux or CachyOS, build a local pacman package from that verified
tarball (the script builds a package but does not install it):

```sh
./linux-desktop/package/arch/package-arch.sh
pacman -Qip linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-22-x86_64.pkg.tar.zst
(cd linux-desktop/build/distributions/arch && sha256sum -c delos-linux-preview-1.3.3.preview-22-x86_64.pkg.tar.zst.sha256)
```

Install it with `sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-22-x86_64.pkg.tar.zst`; remove it with `sudo pacman -R delos-linux-preview`. The package declares SDL2, FFmpeg,
Opus, libpulse, OpenSSL, VA-API, EGL, GLES and libdrm runtime dependencies.

To capture Kotlin, native decoder and JVM fatal-error diagnostics after
installation, run `/opt/delos-linux-preview/delos-linux-diagnostics.sh`. For
the 1080p60 graphics inventory and renderer benchmark, run
`/opt/delos-linux-preview/delos-linux-diagnostics.sh --graphics-diagnostics --size 1920x1080 --fps 60`.
Logs are stored in `${XDG_STATE_HOME:-~/.local/state}/delos-linux-preview/logs`.

At runtime, the host needs SDL2, FFmpeg (`libavcodec`, `libavutil`,
`libswscale`; Steam trailers in a game's overview also need `libavformat` and
`libswresample` and keep their thumbnails without them), Opus, the PulseAudio client library and OpenSSL. A compatible
VA-API driver is optional; software decoding is the fallback. PipeWire-Pulse is supported through its Pulse-compatible
server. The JRE and DELOS native libraries are in the archive; distro multimedia
libraries are system dependencies. This is still a development preview, not a
release-ready streaming client. JDK 17 jpackage cannot create the configured
Debian package in this environment, and AppImage tooling is not installed.

For graphics inventory run `./bin/delos-linux-preview --graphics-diagnostics`
from the app-image, or use the installed command:

```sh
/usr/bin/delos-linux-preview --graphics-diagnostics
```

Decoder/render A/B commands and the compatibility matrix are in
`linux-desktop/package/linux/GRAPHICS_COMPATIBILITY.md`.

## 🤝 Community and contributing

The goal is to maintain Delos for the long term, build a community around it and keep improving it from your feedback. Join the [Discord server](https://discord.gg/XabhKyw4w6) for help, ideas and release news. Found a problem or have an idea? Open an [issue](https://github.com/DELOS-STREAM/DELOS-android/issues/new/choose) or post in the Discord help forums. Code contributions are welcome too: see [CONTRIBUTING.md](CONTRIBUTING.md); building from source is described in [docs/BUILDING.md](docs/BUILDING.md) and the rest of the documentation starts at [docs/README.md](docs/README.md). Security problems are reported privately: [SECURITY.md](SECURITY.md). Delos keeps a small diagnostic log on your device (never uploaded); details in [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).

## 📜 License and credits

Delos is licensed under the [GNU General Public License v3.0](LICENSE), like Moonlight and Artemis. It stands on the work of many people, above all the Moonlight authors and ClassicOldSong; the full list is in [docs/CREDITS.md](docs/CREDITS.md).

## ™️ PlayStation notice

The PlayStation Remote Play support in Delos is an unofficial, community-made feature. Delos is not affiliated with, endorsed, sponsored or approved by Sony Interactive Entertainment Inc. or any of its affiliates.

"PlayStation", "PS5", "PS4", "DualSense", "DUALSHOCK" and "Remote Play" are registered trademarks or trademarks of Sony Interactive Entertainment Inc. Delos uses these names only to say what it works with.

The feature is an independent implementation written from a protocol description. It contains no Sony source code and no Sony SDK. Details are in [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md).
