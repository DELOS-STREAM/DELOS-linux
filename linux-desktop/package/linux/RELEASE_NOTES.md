# DELOS Linux 1.3.3 Preview

This is an early native Linux development build of DELOS Android 1.3.3, built
for x86-64 with Compose Desktop, the original Moonlight common C engine, FFmpeg,
Opus, SDL2 and Skia. It is not a finished game-streaming release.

## Included

- Preview 4 fixes GameStream PIN pairing to generate and display a client PIN,
  wait for the host's certificate response with cancellation and timeout, and
  continue to the host's game list after successful pairing. The real host-side
  PIN exchange has not yet been physically verified.
- Preview 3 fixes Sunshine discovery for valid server versions such as
  `7.1.431.-1`, retains validated hosts that are not paired yet, and logs the
  selected mDNS interfaces and serverinfo validation outcome. Verified against
  a real Sunshine host on Ethernet; this verifies discovery only, not streaming.

- DELOS boot, home/library preview, host discovery, PIN pairing and host app
  enumeration.
- Native GameStream connection setup, H.264/HEVC FFmpeg decode, VA-API
  preference with software fallback, Opus output through PulseAudio-compatible
  servers, and native stream input callbacks.
- SDL2 controller navigation/forwarding, rumble callbacks, keyboard and mouse
  forwarding (including high-resolution vertical scrolling and focus-loss key
  release), persistent stream settings, profile-scoped appearance settings,
  saved manual GameStream hosts, and a bundled Java runtime.
- Selecting a different app now follows DELOS Android's `/cancel` then `/launch`
  path and checks authenticated host state before continuing.
- Per-user install/uninstall scripts and native library extraction to XDG cache.

## Known limits

- Sunshine mDNS discovery and `/serverinfo` validation were verified against a
  live host. Pairing, game launch, playback, controller forwarding, and Intel
  HD 630 acceleration still need live-session verification.
- Host-backed DELOS game artwork/library, per-game settings, stream overlays and
  on-screen keyboard are incomplete.
- H.264/HEVC decode, audio output and input paths need live-session testing.
- This build has not been validated under KDE Wayland or X11. The JDK 17
  jpackage launcher emits a shutdown diagnostic in this environment.

## Install

Check the adjacent SHA-256 file before extracting. Run `./install-user.sh` from
the extracted archive to install under `~/.local`; run `./uninstall-user.sh` to
remove the application and launcher. For Arch/CachyOS, use the repository's
`linux-desktop/package/arch/package-arch.sh` helper to make a checksummed local
pacman package from the tarball.
