# DELOS Linux Preview

DELOS Linux is a native Linux desktop port of DELOS Android. Its interface and
host/library workflow are DELOS-owned; gameplay is handled by the bundled
Moonlight Qt 6.2.0 worker so its SDL, FFmpeg, VA-API, EGL/GLES, audio and
controller lifecycle remain isolated from Compose/Skiko. It does not launch the
Moonlight GUI or require a separate Moonlight installation.

For current development readiness and unfinished preview work, start with
[PROJECT_STATE.md](../PROJECT_STATE.md) and [HANDOVER.md](../HANDOVER.md).

The project is GPL-3.0-or-later. The worker is GPL-3.0 and is distributed with
its upstream license, pinned source archive, provenance and local patch.
Packaging retains those corresponding-source materials. See
`native/MOONLIGHT_WORKER_SOURCE.md` and the license files included in the
distribution.

## Build

Before any preview/release build, follow [the release checklist](package/linux/RELEASE_CHECKLIST.md)
and record the Android review in [UPSTREAM_SYNC.md](../UPSTREAM_SYNC.md).
The wrapper rejects concurrent builds; reuse the verified worker without rebuilding it.


Build on a supported 64-bit Linux host with JDK 17, Gradle wrapper access,
CMake, a C/C++ toolchain and the Qt 6 / SDL 2 / FFmpeg development dependencies
listed in `package/arch/PKGBUILD`. Native builds are capped at two jobs.

The Linux build does not require the Android SDK. Use [TESTING.md](../TESTING.md)
for targeted development checks and [RELEASE_PROCESS.md](../RELEASE_PROCESS.md)
for coordinated final builds and publication. [The build audit](../docs/LINUX_BUILD_PERFORMANCE.md)
records cache compatibility, measurements and recommendations. `PORTING.md`
retains dated toolchain and verification evidence.

## CachyOS / Arch installation

Install the generated local package manually:

```sh
sudo pacman -U linux-desktop/build/distributions/arch/delos-linux-preview-1.3.3.preview-28-x86_64.pkg.tar.zst
```

Preview 28 is a development pre-release. Launch from the application menu or run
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
