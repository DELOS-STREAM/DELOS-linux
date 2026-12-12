# Linux preview and release checklist

1. Work on a branch from `main`; read repository instructions and relevant GUI/settings/
   streaming specifications. Record the last verified milestone and dirty files.
2. **Before implementing fixes or compiling**, verify the official Android remote,
   fetch commits/tags, identify the latest stable release and release SHA, review
   notes/instructions and compare with the last reviewed tip in UPSTREAM_SYNC.md.
   Investigate upstream solutions first. Integrate applicable changes selectively
   before final packaging. Record date/version/SHAs/inclusions/exclusions/deferrals/
   preview even when upstream is unchanged. Never blindly merge/rebase Android.
3. Preserve rollback archives. Check for active Gradle/native builds; monitor any
   existing build. The desktop wrapper's nonblocking lock prevents concurrent
   invocations. Use cached native libraries.
4. Finish source integration/regression tests before final packaging. Run the
   complete Linux suite, serially, with one Gradle worker and existing memory caps.
   Never repeat successful tasks without relevant changes or use a clean build
   without necessity. Native builds, when authorized, have at most two jobs.
5. Coordinate tests/JAR/distribution/checksums/smoke in one invocation where possible:
   `./linux-desktop/gradlew test jar createDistributable writeLinuxTarChecksum packagedRuntimeSmoke --offline --console=plain --no-daemon --max-workers=1 -x buildNativeAdapters`.
   Exclusions require previously verified matching native source/binaries.
6. Build Arch/CachyOS with `linux-desktop/package/arch/package-arch.sh`; preserve
   prior previews. Verify relative-name SHA256 sidecars, extracted `java`, `jexec`,
   `jspawnhelper` and launcher execute permissions; test ProcessBuilder, diagnostics
   at root and installed-bin paths, `/usr/bin` symlink/PATH resolution, JNI/core/SDL
   Fullscreen changes require regression coverage for restart persistence and
   return from gameplay. When a compositor
   is available, run the [window-mode check](WINDOW_MODE.md) and record its limits.
   Package targets ([which package for which system](../../../docs/HANDOFF_LEE.md#which-package-for-which-system)):
   build the SteamOS portable archive's natives in the Deck's `delos-steamos` container and the Arch package on
   current Arch/CachyOS; never ship one system's natives as the other's. Run `check-native-deps.sh` on each target
   system itself (SteamOS outside any container); any "not found" blocks that package. The release notes name the
   package for each system: SteamOS build or Flatpak for the Steam Deck, Arch package for Arch/CachyOS, Flatpak
   for everything else.
7. Check GPL-3.0/attribution/notices (including MOONLIGHT_QT_NOTICE.txt).
   Update BUGS.md, PORTING.md, UPSTREAM_SYNC.md, technical docs and release notes
   with actual results and missing functionality. Record elapsed build time.
8. Commit only reviewable source/docs. Exclude credentials, logs, caches,
   screenshots, artifacts, unrelated files. The maintainer's standing instruction
   requires each completed preview to be published automatically as a pre-release
   on `linux` (`https://github.com/DELOS-STREAM/DELOS-linux.git`). Push only
   `main`, then create a new preview tag on that exact commit. Include
   portable/Arch packages, DELOS source with pinned recursive submodule sources,
   relative-name checksums and release notes. Never
   push to Android `origin`, force-push or overwrite an existing release/asset.
   Verify the published tag SHA, pre-release status and asset checksums. Do not
   install automatically. Mark unperformed physical tests as pending; headless
   rendering is not hardware or Steam Deck validation. Stop after publication
   for maintainer physical testing before the next task.
