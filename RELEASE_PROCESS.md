# Linux build and release process

The operational sequence is the existing
[release checklist](linux-desktop/package/linux/RELEASE_CHECKLIST.md).
This guide defines entry points and publication verification. Build settings and
performance findings are in [the build audit](docs/LINUX_BUILD_PERFORMANCE.md);
test selection and hardware acceptance are in [TESTING.md](TESTING.md).

## Scope and build gate

A documentation-only commit does not create a development preview. Do not bump
versions, package the unfinished Preview 29, or begin Preview 30 during the
workflow audit. For an assigned preview, finish its agreed changes, regression
checks and release documentation, then publish it even if physical tests await
the maintainer. Stop development after publication.

Before implementation/compilation, verify `origin`, run
`git fetch origin --tags --prune`, review the latest Android release/notes,
instructions and all changes since the newest UPSTREAM_SYNC.md entry, and
selectively integrate applicable changes. Record date, Android version, release
SHA, previous/current reviewed SHAs, integrations, exclusions, reasoned deferrals
and associated Linux preview. Never blindly merge/rebase Android main.

Before every build inspect existing processes/lock, dirty files and rollback
artifacts. Keep one wrapper invocation, one release Gradle worker, existing
memory caps and at most two native jobs.

For final verification use the coordinated invocation in the checklist. Its
native exclusions require evidence that source and binaries match; otherwise
build the affected authorized adapters. Do not use
`clean`, `--rerun-tasks` or `--refresh-dependencies` routinely. Never rerun a
successful package task to overwrite an existing archive; use a new approved
artifact/version name. Version fields currently occur in `build.gradle.kts`,
`package/arch/PKGBUILD` and `package/arch/package-arch.sh`.

One version for every platform (owner, 2026-12-12): DELOS for Linux, Android and
Apple release under the same number, and DELOS-android `docs/VERSIONING.md` sets
it. DELOS for Linux uses Android's version (from 1.7.0; the earlier `preview-<N>`
builds were internal).

## Required release contents and checks

- Uniquely versioned portable, Arch and Flatpak packages and the installer files from the
  [release workflow](#release-workflow-and-packages); corresponding DELOS source
  with exact recursive gitlink sources.
  GitHub's automatic source archive alone omits submodule contents.
- Relative-filename SHA256 sidecars for every archive. Verify with
  `sha256sum -c` from each archive directory. Preserve older packages.
- The version's Linux section in the shared [CHANGELOG.md](https://github.com/DELOS-STREAM/.github/blob/main/CHANGELOG.md) (DELOS-STREAM/.github) is complete, and the
  release text shows it whole.
- Release notes with scope, known issues, exact automated results and clearly
  pending physical acceptance. Replace stale current-release claims before
  packaging; historical notes are evidence, not instructions to run `clean`.
- Both extracted formats: executable `java`, `jexec`, `jspawnhelper`, launcher
  and diagnostics; real ProcessBuilder child launch; root/bin/PATH and temporary
  `/usr/bin` symlink resolution; JNI/core/SDL loading.
  Include GPL-3.0, attribution and dependency notices. Never auto-install.

The Preview 29 draft includes `package/linux/package-source.py`, an untracked
helper for committed recursive sources. Review and validate it before use; it
is not yet an established release tool. Package source from the exact committed
preview revision and ensure shipped binaries correspond to that source.

## Release workflow and packages

[`.github/workflows/linux-release.yml`](.github/workflows/linux-release.yml) builds every Linux release package. It runs for
a pushed `v*` tag, or by hand (Actions → Linux release → Run workflow, with the tag to build; default `vX.Y.Z` from
`app/build.gradle`). It never runs on an ordinary push; start it only
when the maintainer asks for CI. It uploads artifacts and publishes nothing.

| Job | Container | Result |
|---|---|---|
| `portable` | Steam Runtime 3 "sniper" SDK (pinned build and digest) | Standard portable archive: `tools/linux/build-bundled-natives.sh` builds OpenSSL, FFmpeg, dav1d and libplacebo from pinned, checksummed sources; the natives link them and carry them in the JAR (`-PlinuxNativeBundle`, unpacked beside the natives, RUNPATH `$ORIGIN`). Runs the Linux tests, checks every native's RUNPATH and runs the packaged-runtime smoke without the build tree's libraries. |
| `portable-check` | Steam Runtime 3 "sniper" platform | The archive's own `check-native-deps.sh`; any `not found` fails the release. Only `libGLESv2.so.2` may come from the host, as the runtime takes the graphics stack from it. |
| `arch` | `archlinux:base-devel` | Natives built against Arch's libraries, the Linux tests, the Arch package (`package-arch.sh`) and the Flatpak (`package-flatpak.py`, Freedesktop runtime 26.08) from that build. |
| `release-files` | GitHub's Ubuntu runner | shellcheck and `tools/linux/test-delos-installer.sh`; the installer files; `SHA256SUMS`; artifact `delos-linux-release`. |

Which package for which system:

| Package | For |
|---|---|
| Standard portable archive `delos-linux-<version>-x86_64.tar.gz` | SteamOS and every x86-64 distribution with glibc 2.31 (sniper's) or newer. Carries its own newest OpenSSL, FFmpeg and libplacebo; takes SDL2, PulseAudio, Opus, VA-API, Vulkan, X11/Wayland and GL from the system. |
| Arch package `delos-linux-<version>-1-x86_64.pkg.tar.zst` | Arch and Arch-based systems with pacman (CachyOS, Manjaro, EndeavourOS). Uses the system's libraries; pacman installs its dependencies. |
| Flatpak `delos-linux-<version>-x86_64.flatpak` | Any distribution with Flatpak. Its own libraries on the Freedesktop runtime. |
| `DELOS-Installer.desktop`, `delos-installer.sh` | The entry for players: detects SteamOS (`ID=steamos`), Arch (`ID`/`ID_LIKE` `arch`) or another system, offers the fitting packages (standard by default, the Arch package on Arch, the Flatpak where Flatpak exists), checks the SHA-256 sidecar, installs, adds DELOS to Steam with its artwork when ticked, and uninstalls (`--uninstall`). The same files for every release: they always download the newest one (`releases/latest`; `--release <tag>` picks another). Started from a desktop, the script opens DELOS's installer window (`delos-linux --installer`, from an installed bundle at once, otherwise from the downloaded portable archive, which it then installs) and does the work for it (`--ui machine`); `--classic` keeps the kdialog/zenity dialogs; `--help` lists the non-interactive options. |

Bundled libraries and notices:

- Versions, URLs and SHA-256 are pinned in `tools/linux/build-bundled-natives.sh` (the newest stable releases when it
  last changed). Before each release, check OpenSSL and FFmpeg for security releases and update the pinned lines.
- FFmpeg is LGPL-3.0-or-later (`--enable-version3`, no GPL or non-free parts) with only what DELOS uses: H.264, HEVC
  and AV1 (VA-API and dav1d) for the stream, and the trailer formats. libplacebo is Vulkan-only with glslang.
- The app carries the licence texts and a README with versions, sources, checksums and the FFmpeg configuration under
  `licenses/bundled-native`. Attach `delos-linux-bundled-native-sources-<tag>.tar` (the exact source archives) to
  the release with the packages: it is the corresponding source of the bundled LGPL libraries.

Publishing (manual, after the workflow passed): download the `delos-linux-release` artifact, run `sha256sum -c SHA256SUMS`
and every sidecar's `sha256sum -c`, then publish the release with all its files under the tag the workflow built, mark
it the latest release (the installer downloads from `releases/latest`), and verify as below.

Upload **every** file of the artifact, including each `*.sha256` sidecar, not only the packages and `SHA256SUMS`: the
installer downloads `<package>.sha256` next to each package and stops with "Downloading the checksum of <package>
failed" when it is missing (v1.7.0 shipped without them and every install failed until they were added). After
publishing, run the installer's download check against the public release:
`curl -fsSLO <release>/<package> && curl -fsSLO <release>/<package>.sha256 && sha256sum -c <package>.sha256`
for the portable tar, the Flatpak and the Arch package.

## Commit, push and verify

1. Review the diff; stage only intended paths. Update BUGS, PORTING,
   PROJECT_STATE, HANDOVER and relevant specs, linking instead of duplicating.
2. Verify `linux` fetch/push URLs equal
   `https://github.com/DELOS-STREAM/DELOS-linux.git`; fetch that remote and compare
   its `main` tip. Preserve concurrent work; reconcile deliberately if
   it advanced. Commit locally and push `main` only, without force.
3. For a completed preview, create a **new** tag on that exact committed SHA and
   publish a GitHub **pre-release** to the official Linux repository. The tag is
   the only additional release ref; never push other branches or Android origin.
   Never move a tag, overwrite assets or silently promote to stable.
4. Verify the remote branch and dereferenced tag SHA, `draft=false`,
   `prerelease` as intended, exact asset names/sizes (every package has its
   `.sha256` sidecar) and every asset's uploaded state.
   Compare GitHub SHA256 digests with local bytes; download and check published
   sidecars/archives when needed to establish integrity. Record what was checked.
   Use the releases list including pre-releases, not only `/releases/latest`.
5. Record publication evidence and pending physical tests; stop for the
   maintainer's next instruction. Physical acceptance is not a publication gate.

Other remote writes and system installs/configuration changes still need
separate authorization. The workflow session explicitly authorizes
its intended documentation commit and push; it does not complete a preview.
