# DELOS Linux Preview

DELOS Linux is a native Linux desktop port of DELOS Android. Its interface,
host/library workflow and streaming are DELOS-owned: the in-process engine runs
the shared Moonlight common C core in DELOS's own window, with FFmpeg/VA-API
decoding and DELOS's stream interface over the video. It does not launch
Moonlight or require a separate Moonlight installation.

For current development readiness and unfinished preview work, start with
[PROJECT_STATE.md](../PROJECT_STATE.md) and [HANDOVER.md](../HANDOVER.md).

The project is GPL-3.0-or-later. The engine's VA-API export, EGL presentation
and frame pacing follow Moonlight Qt's GPL-3.0 renderer architecture; see
`package/linux/MOONLIGHT_QT_NOTICE.txt` and the license files included in the
distribution. No Moonlight Qt binary or source tree is bundled.

## Build

Before any preview/release build, follow [the release checklist](package/linux/RELEASE_CHECKLIST.md)
and record the Android review in [UPSTREAM_SYNC.md](../UPSTREAM_SYNC.md).
The wrapper rejects concurrent builds.


Build on a supported 64-bit Linux host with JDK 17, Gradle wrapper access,
CMake, a C/C++ toolchain and the SDL 2 / FFmpeg / VA-API / EGL development dependencies
listed in `package/arch/PKGBUILD`. Native builds are capped at two jobs.

The Linux build does not require the Android SDK. Use [TESTING.md](../TESTING.md)
for targeted development checks and [RELEASE_PROCESS.md](../RELEASE_PROCESS.md)
for coordinated final builds and publication. [The build audit](../docs/LINUX_BUILD_PERFORMANCE.md)
records cache compatibility, measurements and recommendations. `PORTING.md`
retains dated toolchain and verification evidence.

## CachyOS / Arch installation

Install the generated local package manually:

```sh
sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-<version>-1-x86_64.pkg.tar.zst
```

The package keeps the preview-era name `delos-linux-preview`, so an installed preview updates in place. Launch from the application menu or run
`/opt/delos-linux-preview/bin/delos-linux-preview`. For diagnostics, use
`/opt/delos-linux-preview/bin/delos-linux-diagnostics`; logs are written below
`${XDG_STATE_HOME:-~/.local/state}/delos-linux-preview/logs` and HotSpot fatal
error reports are written alongside them.

Runtime GPU and audio libraries are system dependencies, not bundled. Intel
VA-API with EGL/GLES has been physically tested on the CachyOS development
machine. AMD, NVIDIA, X11, other Wayland compositors and other distributions
remain unverified. The package is a preview and should not be interpreted as a
general hardware compatibility claim.

## Current limitations

- Preview 28 requires physical GUI parity and controller navigation testing;
  the Steam Deck has not been physically tested.
- SteamGridDB/IGDB metadata and wide/animated game artwork are not integrated
  into the Linux library yet.
- Cross-distribution packages, Flatpak, AppImage and Steam Deck packaging are
  future work.
