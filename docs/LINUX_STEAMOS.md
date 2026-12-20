# SteamOS packaging and acceptance

## Preview 39 source-compliance remediation

Same-preview rebuilds preserve the original sealed packages. Native compiler
prefix mapping removes the maintainer checkout paths; source provenance is
validated before Flatpak preparation. The optional `--dependency-notices` input
copies a fully inventoried, checksum-verified notice tree and rejects corruption,
path traversal, symlinks and pre-existing outputs.

`package/flatpak/generate-rust-notices.py` retains upstream notices/Cargo metadata
from checksum-pinned crate archives. It includes the entire verified archive
when separate notice files are absent, and preserves a conservative lockfile
superset rather than asserting that every target/test crate is linked. This
closes the discovered attribution omission without declaring the overall native
source/license audit complete. Current blockers and immutable candidate paths
are owned by [the publication audit](LINUX_PREVIEW_39_PUBLICATION_AUDIT.md).

## Purpose

Provide a local x86_64 Steam Deck test package without changing SteamOS's
read-only root, requiring distrobox on the tester, or changing the CachyOS
portable/Arch route. The current candidate is Preview 39; older previews are
preserved. No push, release, distribution to testers or publication is automatic.

## Packaging boundary

The CachyOS tarball contains DELOS/Java/native adapters but links host FFmpeg
sonames. It is not by itself a verified SteamOS runtime. The Flatpak packager
reads the native bytes from the checksum-verified tarball, resolves their media
dependencies on the build host, and records package/version, project URL, license
and individual SHA256 in `licenses/flatpak-native/native-dependencies.json`.
It includes installed package license texts and common licenses. Native libraries
are generated build outputs, never committed to the repository.

Freedesktop Platform 26.08 supplies libc, the C++ runtime, graphics loaders and
matching GPU/VAAPI extensions; those libraries are not copied from CachyOS.
The runtime is a separate first-install download, not inside the single-file
app bundle. The verified installed runtime came from Flathub, commit
`df26daaf9d07610b4a72cc4585566194051275ac68396597b06474396f66427c`.
The package requires x86_64 and is not an ARM package or an AppImage.

The independent Valve gamescope WSI layer is bundled from package 3.17.0-1
(BSD-2-Clause/BSD-3-Clause/LicenseRef-Reshade package declarations; shipped LICENSE
retained). It is enabled only by the existing gamescope environment condition.
The sandbox grants the single gamescope graphics socket, not the host OS library
tree. Automatic approval review rejected the earlier broad host-OS proposal;
the narrower bundled-library/socket alternative was accepted. See the Linux
section of [security policy](../SECURITY.md). There is no Moonlight Qt binary or
runtime dependency; its packaging manifest was reference material only.

`linux-desktop/package/flatpak/package-flatpak.py` refuses existing work/output
paths, requires the input sidecar and committed source ID, checks every native
dependency, runs ProcessBuilder and bundled JNI/core/SDL smokes in the runtime,
and exports a uniquely branched local bundle with a relative SHA256 sidecar.
It never installs, changes system configuration or publishes. Downloads/Pictures
permissions serve exports; app settings/pairing have an isolated Flatpak identity.

The generated dependency inventory is a local test-build provenance record.
Public redistribution still requires review of the distro dependency build
recipes and corresponding sources, plus normal release approval. Do not treat
an unsigned local bundle as a Flathub submission or a reproducible SDK build.

## Verification

Early isolated Preview 38 preparation loaded the native engine/SDL and launched
a ProcessBuilder child successfully in Freedesktop 26.08. The first preparation
attempt exposed an incorrect icon lookup; the corrected packager uses jpackage's
existing PNG under `lib/` and preserves its actual size. Five Python regressions
cover dependency exclusions, missing dependencies, soname handling and strict
input checksums, plus preservation of existing bundles/sidecars. Preview 39 preflight also passes the bundled independent WSI loader ABI and
records 132 native dependencies. Final bundle/container results belong in PORTING.md.
These are CachyOS-hosted container checks, not a Steam Deck hardware pass.

Final Preview 39 export was independently imported into a separate local
repository/checkout. The OSTree commit matches exactly, the metadata has the
internal WSI path and narrow socket permission without host-OS access, and all
132 dependency hashes/provenance rows match. The build-only ABI probe is absent
from the exported app. The imported artifact decodes/delivers 120 synthetic
1280×800 HEVC frames with VAAPI and software controls, with identical content
checksums, no drops and no decoder errors.

A separate one-method JUnit harness explicitly loads JNI from the imported JAR
and runs the existing required-GPU 1080p60 regression, with unchanged delivery,
draw and p95 limits. It passes: 240 measured GPU deliveries/draws and no CPU
mappings/transfers. The host's existing FFmpeg encoder and test classes were
added only to this disposable verification checkout for fixture generation; they
are not app dependencies or exported contents. The initial harness omitted the
packaged launcher's library environment; the corrected harness uses that exact
setup and rejects skipped assumptions. This is Intel/container evidence, not
SteamOS, AMD, gamescope presentation or OLED HDR physical acceptance.

Application/packaging source is 922bcf590; exact artifact/commit and source
verification are recorded in PORTING.md. All four archive sidecars pass.

### Not verified

SteamOS installation, Desktop/Gaming Mode focus, built-in controller/Steam Input,
AMD VAAPI and GPU import, OLED HDR/WSI compatibility, suspend/resume and live
reconnection all require the testers' hardware. Desktop EDR and Gaming Mode HDR
must be distinguished. The current Intel monitor cannot provide HDR acceptance.
A host gamescope version different from the bundled WSI needs compatibility
verification. A runtime that cannot negotiate HDR must remain SDR; do not force it.

Known functional gaps specific to handheld acceptance: menu brightness, zoom and
direct-touch sensitivity remain hidden by the Android-owned desktop menu API. This package does not silently enable them. VRR remains
unavailable; Warp/Warp2 run in the stream but their rows stay hidden until the shared settings capability offers them. Separate
those limitations from new SteamOS defects.

The two prospective testers, including OLED, must coordinate host availability;
only one connection at a time. Install/run/result instructions and the complete
800p60/800p90, controller, AMD, HDR, suspend and statistics matrix are in
[the tester guide](../linux-desktop/package/linux/STEAMOS_TESTING.md).

Sources: [Flatpak bundles](https://docs.flatpak.org/en/latest/single-file-bundles.html),
[Valve runtime guidance](https://github.com/ValveSoftware/steam-runtime),
[Valve gamescope](https://github.com/ValveSoftware/gamescope),
[WSI packaging reference](https://github.com/flathub/com.moonlight_stream.Moonlight/blob/master/com.moonlight_stream.Moonlight.json).
