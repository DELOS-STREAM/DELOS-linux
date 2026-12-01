# Native Linux distribution roadmap

Every preview/release must pass [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md),
including Android upstream synchronization before any implementation/build.

Preview 18 ships a CachyOS/Arch package and a tar archive containing the
jpackage app-image, Java runtime, DELOS native bridge libraries, launcher,
diagnostics and graphics compatibility document. System multimedia libraries
remain distro-provided dependencies; the application does not bundle GPU
drivers. The current native build target is x86-64.

| Format | Direction | Outstanding work |
|---|---|---|
| Arch/CachyOS | Existing PKGBUILD and pacman artifact | Test on clean Arch, CachyOS and SteamOS installs; dependency versions and optional VA-API driver handling |
| Flatpak | Preferred cross-distro candidate for desktop distribution | Define permissions for host discovery/stream networking, controller devices, audio, fullscreen and host artwork; test portal and graphics-driver extension behavior |
| AppImage | Optional portable download | AppImage tooling not available in the current build environment; audit glibc baseline and plugin/codec loading across distributions |
| Debian/Ubuntu/Mint | Native `.deb` candidate | Installed JDK 17 jpackage cannot create this package type here; validate on supported packaging toolchain and minimum runtime library versions |
| Fedora/openSUSE | Native RPM candidate | Build and test package metadata/dependencies on each target release |
| SteamOS/Bazzite | Flatpak or user-local app-image candidate | Verify read-only system behavior, game mode controller focus, audio and compositor behavior |
| ARM64 | Future architecture | Port/build Moonlight core, SDL/FFmpeg bridges and test available GPU decode APIs |

## Runtime and GPU dependency policy

Keep FFmpeg, SDL, Opus, OpenSSL and PulseAudio-compatible client libraries as
explicit runtime requirements unless the selected package format provides a
maintained compatible runtime. VA-API driver packages remain optional and
vendor-provided. Never ship or install kernel modules or change global graphics
configuration. Runtime decoder detection must continue to fall back to FFmpeg
software decoding. Flatpak should use its matching graphics extension instead
of bundling host GPU drivers.

## Release gate: source and redistribution audit

Before public binary distribution, generate an SBOM from the resolved Gradle
and native build dependencies and inspect every shipped component and codec
configuration. Preserve the repository GPL-3.0 license/attribution, include
required third-party notices and source-offer/source-reproducibility materials
for GPL/LGPL components as applicable, and verify each native library's
redistribution terms. The current preview packaging is a local test artifact;
this roadmap is not a completed legal approval. Do not publish from this repo
without the explicit project release process.
# Preview 20 graphics runtime policy

Keep FFmpeg and SDL as host/runtime dependencies so the installed distribution
supplies graphics-driver integration. Do not bundle kernel drivers or make
NVIDIA libraries mandatory. Flatpak packaging will need tested render-node
permissions and driver extensions; AppImage must use the host's VA-API/NVIDIA
stack rather than bundling incompatible driver binaries. The existing Arch
package documents detected capabilities and optional paths, but physical GPU
validation remains limited to the CachyOS Intel HD 630 system.
