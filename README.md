<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/logo-dark.png">
  <img src="docs/readme/logo-light.png" alt="DELOS" width="420">
</picture>

**Game streaming for Linux handhelds and desktops**, with a console-like interface you can drive entirely with a gamepad.

[![Latest release](https://img.shields.io/github/v/release/DELOS-STREAM/DELOS-linux?display_name=tag&sort=semver&color=4fd2ee&labelColor=151b2b&label=release)](https://github.com/DELOS-STREAM/DELOS-linux/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/DELOS-STREAM/DELOS-linux/total?color=4fd2ee&labelColor=151b2b&label=downloads)](https://github.com/DELOS-STREAM/DELOS-linux/releases)
[![License: GPL v3](https://img.shields.io/github/license/DELOS-STREAM/DELOS-linux?color=fbbd44&labelColor=151b2b)](LICENSE)
[![Steam Deck](https://img.shields.io/badge/Steam%20Deck-SteamOS-4fd2ee?logo=steam&logoColor=white&labelColor=151b2b)](docs/HANDOFF_LEE.md#4-build-and-test)
[![Stars](https://img.shields.io/github/stars/DELOS-STREAM/DELOS-linux?style=flat&color=fbbd44&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-linux/stargazers)
[![Open issues](https://img.shields.io/github/issues/DELOS-STREAM/DELOS-linux?color=e8639a&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-linux/issues)
[![Last commit](https://img.shields.io/github/last-commit/DELOS-STREAM/DELOS-linux/main?color=4fd2ee&labelColor=151b2b)](https://github.com/DELOS-STREAM/DELOS-linux/commits/main)

[![Discord](https://img.shields.io/badge/Discord-join-5865f2?logo=discord&logoColor=white&labelColor=151b2b)](https://discord.gg/XabhKyw4w6)
[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-support-ff5e5b?logo=kofi&logoColor=white&labelColor=151b2b)](https://ko-fi.com/meiton)
[![Website](https://img.shields.io/badge/website-delos--stream.com-fbbd44?logo=googlechrome&logoColor=white&labelColor=151b2b)](https://delos-stream.com)

<img src="docs/readme/dashboard.webp" alt="The DELOS library" width="820">

</div>

DELOS for Linux is the Linux version of [DELOS for Android](https://github.com/DELOS-STREAM/DELOS-android): the same
interface and the same stream core, running natively on Linux. It streams from a PC, built and tested with
[Vibepollo](https://github.com/Nonary/Vibepollo) ([Apollo](https://github.com/ClassicOldSong/Apollo) and
[Sunshine](https://github.com/LizardByte/Sunshine) use the same protocol and are expected to work), from a
PlayStation 5 through Remote Play, at home or over the internet through PSN, and from an XBOX console or the Game Pass
cloud.

> DELOS for Linux is released since 1.7.0 and tested on one Steam Deck OLED. Packages are published
> on the Releases page (it follows the Android version); you can also build it from source
> (below). What is not tested yet: [docs/NOT_VERIFIED.md](docs/NOT_VERIFIED.md). Reports from other devices are welcome.

> **Maintainers, contributors and agents:** start with [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md), then
> [AGENTS.md](AGENTS.md).

## ✨ What is DELOS for Linux?

Not a separate Linux app: the Android interface itself, compiled for the desktop with Compose for Desktop, and Android's
own stream engine (delos-common-c, from Moonlight) running in process. Every screen, setting and animation is the
Android one, so the platforms stay alike. Linux adds its own video, HDR, audio, input and window plumbing.

## 🔌 Works with

| | Area | Details |
|---|---|---|
| 🖥️ | **Hosts** | Vibepollo on Windows (tested). Apollo and Sunshine are expected to work. |
| 🎮 | **PlayStation** | A PlayStation 5 through Remote Play on the home network. Play over the internet through PSN is not verified on a console yet. |
| 🎮 | **XBOX** | An XBOX console of your Microsoft account, and games from the cloud with a Game Pass subscription. New in 1.8.0 and not yet verified on Linux hardware. |
| 🐧 | **Systems** | SteamOS on the Steam Deck (Desktop Mode and Game Mode), Arch and CachyOS. Wayland (KDE Plasma, GNOME) and gamescope; x86-64. |
| 🎨 | **GPUs** | VA-API hardware decoding (AMD, Intel); software decoding as the fallback. |

## 🎮 Highlights

| | Area | What you get |
|---|---|---|
| ⚡ | **Zero-copy video** | VA-API frames go straight to the screen (dma-buf → EGL) without a CPU copy; decode about 0.5 ms on the Steam Deck. |
| 🌈 | **HDR** | One HDR window for the whole stream (Vulkan + libplacebo), with the menu, blur, toasts and statistics drawn in it. Full HDR in Game Mode and on HDR displays; on the Steam Deck desktop KDE offers EDR only, and the menu still matches SDR exactly. |
| ⏱️ | **Frame pacing** | Lowest latency (default), Balanced, Smoothest, Fast V-Sync and Phase lock (PC streams), one implementation for SDR and HDR. |
| 🌊 | **PyroWave** | Vibepollo's low-latency codec, decoded on the GPU (SDR). |
| 🔊 | **Surround** | Stereo, 5.1 and 7.1, or Auto (what your sound output plays), with a stereo downmix; PulseAudio or PipeWire. |
| 🕹️ | **Steam Deck** | Back buttons: R4 stream menu, L4 Guide, R5 mouse, L5 Task View; trackpads as mouse and scroll wheel; gyro on other pads as an option. |
| 🔍 | **DELOS Pearl and DELOS Tide** | The upscaler, guided by Nacre 1.2, a small neural network trained by the DELOS team, Sharpen only, and frame generation (2×, 3× or 4×), in SDR and HDR streams. |
| 📳 | **Haptics** | Short taps in the menus on controllers that can vibrate. A wired DualSense plays a PC game's haptics on its own haptic motors (Vibepollo). A wired Razer Kishi V3 Pro or Pro XL rumbles (the installer adds the device rule it needs), and the Pro XL plays PS5 and PC DualSense haptics as detailed vibration. These controller features are new and not yet verified on Linux hardware. |
| 📊 | **Statistics** | The full panel and the compact pill with all readings, as on Android. |
| 🎮 | **PlayStation Remote Play** | Your PS5 next to your PCs, in the same stream screen; the session waits five minutes in the background. |
| 🎮 | **XBOX and Game Pass** | Sign in with a code on Microsoft's page, then play from your console or, with a Game Pass subscription, straight from the cloud. The library shows the games you can play, what you played last and the hours your plan has left. XBOX sends H.264 video without HDR and stereo sound. |
| 👆 | **DELOS Geranos (beta)** | Touch controls over the stream: the stick appears under your left thumb and a swipe on the right turns the camera. Not yet tried on a Steam Deck. |
| 🖼️ | **Everything else** | The library, artwork, per-app settings, a dark or light theme (Auto follows the desktop), Ambient mode, the volume dial, screenshots (saved to Pictures/DELOS), ten languages: the Android features. |

Android-only: Camera cutout and the Android TV home screen row. The full list of gaps:
[#10](https://github.com/DELOS-STREAM/DELOS-linux/issues/10).

## ❓ Quick answers

- **What host do I need?** Vibepollo on Windows (tested); Apollo and Sunshine use the same protocol and are expected to work.
- **Which controllers work?** The Steam Deck's own controls, with its back buttons and trackpads, and other gamepads, with gyro as an option. The haptics of a wired DualSense and a wired Razer Kishi V3 Pro or Pro XL are new and not yet verified on Linux hardware.
- **Does it do HDR?** Yes: one HDR window for the whole stream (Vulkan + libplacebo); full HDR in Game Mode and on HDR displays; on the Steam Deck desktop KDE offers EDR only.
- **PlayStation?** A PlayStation 5 through Remote Play at home or over the internet through PSN; the session waits five minutes in the background.
- **XBOX?** Your console or the Game Pass cloud, after one sign-in to your Microsoft account; nothing is installed on the console.
- **What about my data?** It stays on your device. The [privacy page](https://delos-stream.com/privacy.html) lists what the app keeps and which services it contacts.
- **Where is the changelog?** [CHANGELOG.md](CHANGELOG.md) points to the shared DELOS changelog; the Linux changes are under **Linux**.

## 📥 Get DELOS

DELOS for Linux is installed with the installer below, or built from source.

### Install

Download **`DELOS-Installer.desktop`** from the [release](https://github.com/DELOS-STREAM/DELOS-linux/releases) and
double-click it (on the Steam Deck in Desktop Mode; allow it to run when asked). It opens a DELOS window (the first time
after a short download with a progress bar) that names your system, offers the package that fits it, always installs the
newest release, checks its SHA-256 and, if you leave it on, adds DELOS to Steam with its artwork for Game Mode and Big
Picture. Run it again to update, repair or remove DELOS; DELOS itself also updates from Settings → About → Updates. In a
terminal, the same installer (`--classic` keeps the old dialogs, `--status` only reports what is installed):

```sh
curl -fsSL https://github.com/DELOS-STREAM/DELOS-linux/releases/latest/download/delos-installer.sh | bash
# without questions:            ... | bash -s -- --yes --steam
# remove DELOS:                 ... | bash -s -- --uninstall
```

Removing DELOS keeps your settings and paired PCs and PlayStation consoles in your home folder, but signs DELOS out of PSN
and XBOX: Play over the internet and the XBOX side ask for a new sign-in after a reinstall. Remove it with the installer (or
`uninstall-user.sh`); `pacman -R` or `flatpak uninstall` alone leave the sign-ins, so use Sign out of PSN in the PlayStation
settings and Sign out in the XBOX settings first.

| Package | For | What it is |
|---|---|---|
| Standard (`delos-linux-…-x86_64.tar.gz`) | SteamOS and every x86-64 distribution with glibc 2.31 or newer | DELOS with its own Java runtime and its own newest OpenSSL, FFmpeg and libplacebo, in your home folder; nothing system-wide |
| Arch package (`delos-linux-…pkg.tar.zst`) | Arch, CachyOS, Manjaro, EndeavourOS | Uses the system's libraries and updates with them (pacman, asks for your password) |
| Flatpak (`delos-linux-…-x86_64.flatpak`) | Any distribution with Flatpak | DELOS on the Freedesktop runtime, in its own sandbox |

Details for maintainers: [RELEASE_PROCESS.md](RELEASE_PROCESS.md#release-workflow-and-packages).

### Build from source

Requirements: JDK 17, CMake, a C/C++ toolchain, pkg-config, SDL2, FFmpeg development libraries (`libavcodec`,
`libavutil`, `libswscale`, `libavformat`, `libswresample`), Opus, PulseAudio client libraries, OpenSSL, VA-API drivers,
and for HDR libplacebo with the Vulkan headers and loader.

```sh
git clone https://github.com/DELOS-STREAM/DELOS-linux.git
cd DELOS-linux/linux-desktop
./gradlew test createDistributable --console=plain --no-daemon --max-workers=2
bash package/linux/install-user.sh build/compose/binaries/main/app/delos-linux
```

It installs under `~/.local/opt/delos-linux` with a launcher in `~/.local/share/applications`, and writes no
system paths. On the Steam Deck, build inside a distrobox container (SteamOS has a read-only root); the steps are in
[docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md#on-the-steam-deck). For Game Mode, add the installed launcher to Steam as a
non-Steam game (automatic setup with artwork: [#11](https://github.com/DELOS-STREAM/DELOS-linux/issues/11)).

On Arch or CachyOS, `linux-desktop/package/arch/package-arch.sh` builds a local pacman package.

A build from source uses the system's own OpenSSL, FFmpeg and libplacebo, so it runs only on systems with the same library
versions ([which package for which system](docs/HANDOFF_LEE.md#which-package-for-which-system)). `check-native-deps.sh` in
the package, run on the system itself, lists any library it lacks; `install-user.sh` runs it too.

## 🛠️ Technical notes

| Topic | Where |
|---|---|
| Architecture, HDR, EDR, pacing, the HDR presenter | [GRAPHICS_ARCHITECTURE.md](linux-desktop/package/linux/GRAPHICS_ARCHITECTURE.md) |
| Decoder and renderer matrix, A/B commands | [GRAPHICS_COMPATIBILITY.md](linux-desktop/package/linux/GRAPHICS_COMPATIBILITY.md) |
| Window and fullscreen behaviour | [WINDOW_MODE.md](linux-desktop/package/linux/WINDOW_MODE.md) |
| Controllers and launch diagnostics | [CONTROLLER_AND_LAUNCH_DIAGNOSTICS.md](linux-desktop/package/linux/CONTROLLER_AND_LAUNCH_DIAGNOSTICS.md) |
| Packaging plans | [DISTRIBUTION_ROADMAP.md](linux-desktop/package/linux/DISTRIBUTION_ROADMAP.md) |
| Release notes | [RELEASE_NOTES.md](linux-desktop/package/linux/RELEASE_NOTES.md) |

Useful switches: `DELOS_HDR=off|force`, `--ab-stream <seconds>` with `--ab-menu` and `--ab-pacing 0..5` for measured
runs. The diagnostic log is `~/.local/share/delos/files/diagnostics/diag-0.log` (uploaded, cleaned, only when you report a problem);
`delos-linux-diagnostics.sh` collects a report.

## 🤝 Community and contributing

The goal is to maintain DELOS for the long term, build a community around it and keep improving it from your feedback. Join the [Discord server](https://discord.gg/XabhKyw4w6) for help, ideas and release news. Found a problem or have an idea? Open an [issue](https://github.com/DELOS-STREAM/DELOS-linux/issues/new) or post in the Discord help forums. Code contributions are welcome too: see [CONTRIBUTING.md](CONTRIBUTING.md); building from source is described in [docs/BUILDING.md](docs/BUILDING.md) and the rest of the documentation starts at [docs/README.md](docs/README.md). Security problems are reported privately: [SECURITY.md](SECURITY.md). DELOS keeps a small diagnostic log on your device and uploads it, cleaned, only when you report a problem; details in [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).

## 📜 License and credits

DELOS for Linux is made by the DELOS team: [@waspsoton](https://github.com/waspsoton) maintains it, with [@Meitoncz](https://github.com/Meitoncz) as lead developer. DELOS is licensed under the [GNU General Public License v3.0](LICENSE), like Moonlight and Artemis. It stands on the work of many people, above all the Moonlight authors, ClassicOldSong (Artemis and Apollo) and Nonary (Vibepollo); the full list is in [docs/CREDITS.md](docs/CREDITS.md).

## ™️ PlayStation notice

The PlayStation Remote Play support in DELOS is an unofficial, community-made feature. DELOS is not affiliated with, endorsed, sponsored or approved by Sony Interactive Entertainment Inc. or any of its affiliates.

"PlayStation", "PS5", "PS4", "DualSense", "DUALSHOCK" and "Remote Play" are registered trademarks or trademarks of Sony Interactive Entertainment Inc. DELOS uses these names only to say what it works with.

The feature is an independent implementation written from a protocol description. It contains no Sony source code and no Sony SDK. Details are in [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md).

## ™️ XBOX notice

XBOX support in DELOS is an unofficial, community-made feature. DELOS is not affiliated with or endorsed by Microsoft. "XBOX" and "Game Pass" are trademarks of the Microsoft group of companies; DELOS uses these names only to say what it works with.
