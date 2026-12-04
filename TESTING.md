# Linux testing

Use the smallest check that can disprove the assigned change. Release verification
uses the complete Linux suite and both extracted package formats; see
[RELEASE_PROCESS.md](RELEASE_PROCESS.md). Always distinguish compilation,
automated rendering, compositor assertions and physical gameplay.

## Physical environment — verified 2026-12-02

| Item | Evidence |
| --- | --- |
| Computer | DMI: HP ProDesk 400 G4 SFF |
| CPU/RAM | `/proc/cpuinfo`: Intel Core i5-7500 @ 3.40 GHz; `/proc/meminfo`: 8,012,744 KiB usable (8 GB installed context) |
| GPU/driver | `lspci`/sysfs: Intel HD Graphics 630, `8086:5912`, driver `i915`; no NVIDIA display device found |
| OS/kernel | `/etc/os-release`: CachyOS rolling; `uname`: x86_64, `7.3.5-2-cachyos` |
| Desktop/session | KDE Wayland environment; installed Plasma/kwin `6.8.3-1.1` |
| Graphics packages | Mesa `3:26.3.1-5`, libva `2.24.1-1.1`, intel-media-driver `26.3.5-1.1` |
| Build Java | OpenJDK 17 package `17.0.21.1.u2-1`; `/usr/bin/java` resolves to Java 17 |
| Controller/display | Maintainer's Xbox Elite Series 2 and 4K TV. No Xbox input device enumerated during this audit; current connection, panel mode and refresh were not verified. |
| Streaming reference | Installed Moonlight Flatpak `com.moonlight_stream.Moonlight` 6.2.0, system/stable, KDE runtime 6.11. Smooth playback is maintainer-reported; no new comparison run. |

Android DELOS remains the UI appearance/behavior reference. These versions are a
dated observation, not a compatibility guarantee. Refresh with `uname -r`,
`lspci -nnk`, `pacman -Q`, `flatpak info` and session variables when testing;
avoid recording serial numbers, host addresses or pairing material.

## Prepared backend physical procedure

The [Intel HD 630 runbook](docs/backend/HD630_BENCHMARK.md) defines matched standard
Moonlight Qt, protected-worker and standalone-client runs. It is unexecuted; it
does not update physical acceptance. [Benchmark tooling](docs/backend/BENCHMARKS.md)
explains the existing runner and its measurement limits.

## Targeted development checks

Inspect active builds and the checkout lock first. Use only the desktop wrapper;
retain `--offline --console=plain --no-daemon --max-workers=1` when dependencies
are cached. A cache miss needs one deliberate dependency-resolution run, not
repeated downloads. Follow the upstream-review gate before preview compilation.

| Change | Relevant check |
| --- | --- |
| Documentation | `git diff --check`; after staging intended docs, `python3 tools/docs/check_links.py <changed-markdown-paths>` (targets must be tracked). No application build needed. |
| Settings/window draft | `./linux-desktop/gradlew test --tests '*LinuxDesktopSettingsStoreTest' --tests '*FullscreenRegressionTest'` plus common flags above. Includes restart persistence and normal/error handoff. |
| Launcher | `test --tests '*LauncherTest'` via the same wrapper; then real bundled Java through temporary `usr/bin` symlinks in both extracted packages. |
| Focus/library layout | `test --tests '*DesktopFocusTest' --tests '*DesktopPreviewTest'` via the wrapper. Rendering fixtures never count as real discovery/gameplay. |
| Protocol/selection | `test --tests '*LinuxGameStreamTransportTest' --tests '*SelectedApplicationTest' --tests '*MoonlightQtWorkerTest'`; mTLS fixtures establish protocol behavior only. |
| Native change | Rebuild only the changed native target (≤2 jobs), appropriate JNI/SDL tests, then required package smoke. Worker rebuilding still requires explicit approval. |

`test` depends on SDL/native tasks even with a class filter; it may compile tests.
Native-task exclusions are valid only with source/binary equivalence evidence.
Do not add a blanket exclusion or bypass the worker checksum check for speed.

## Evidence and acceptance

Record command, revision/dirty scope, date, exit status, elapsed wall time, test
counts, environment and limits in PORTING.md. Parse JUnit XML totals; do not
infer success from an old report, file existence or a still-running process.
Fresh-load persistence tests must create a new store/model. Fullscreen tests must
include normal and error worker returns; fake peer assertions do not prove KWin.
`linux-desktop/tools/FullscreenSmoke.java` checks compositor state with
a simulated handoff, not real gameplay. Preserve failure output before retrying.

Pending physical acceptance for Previews 29–32:

1. Menu and `/usr/bin` launch on KDE/4K TV; panel/title-bar-free fullscreen.
2. F11 and Settings in both modes; unrelated setting edit, normal exit, fresh
   restart and reboot-cold launch; confirm preference and startup time.
3. Real worker launch/disconnect/error return in both modes; restored shell
   bounds, focus and controller navigation; Alt-Tab and repeated sessions.
4. Xbox D-pad/stick/A/B across discovery updates, paired hosts, library, settings
   and dialogs; retained pairing, Ethernet/Tailscale discovery and audio.
5. GoldenEye/Cemu app-ID versus Windows process attribution; sustained 1080p60
   VA-API/EGL gameplay against the Moonlight Flatpak reference; clean shutdown.

Historical Preview 25/26 physical results are in PORTING.md. No new physical
acceptance is established by this workflow session. Steam Deck, other GPUs,
other compositors, multi-monitor behavior and other distributions remain untested.

## Preview 32 artwork/provider regression

Use `test --tests '*LibraryArtworkTest' --tests '*UiComparisonTest'` with the
common wrapper flags/exclusions only when native/source equivalence is verified.
Local HTTP fixtures exercise SGDB roles/filters, exact unique matching, missing
configuration, credential isolation, per-provider cache freshness, fresh-load
cache reuse and cancellation before metadata/image fallback. Texture/window
limits and original offline representative artwork are covered separately.

Live provider tests require the app launch environment DELOS_STEAMGRIDDB_API_KEY
and/or DELOS_METADATA_URL. Neither is configured in the development environment;
Android local.properties has no metadata service configured either. Do not print
or publish secrets. Physical/live checks remain pending: validate exact title
matching, provider errors/missing-key Sunshine fallback, hero/logo/wide presentation,
cache reuse after restart, rapid navigation and launch preemption on HD 630.
Actual Android-device comparison is not established by fixture screenshots.

## Backend worker process ownership

Use `linux-backend/tools/backend test`, Python unittest discovery in
`linux-backend/tools`, and `linux-backend/tools/backend native-test
linux-backend/build/experimental/bin/delos-stream-worker-ipc1`. Keep the standalone
build lock; do not compile into its classes directory during another suite. Native
coverage deliberately takes at least 65 seconds to verify lifetime past cached
thread retirement; its protocol/service fixtures are not real media acceptance.
Use the unchanged checksum-verified native worker unless native source changed.

Desktop source/artifact equivalence must be established before excluding native
rebuilds; retain SDL smoke and pinned-worker verification. Extract and verify both
package formats and symlink launchers without installation. Actual commands,
setup failures, counts and sustained real KRDP/Moonlight comparison are in the
[newest lifecycle evidence](PORTING.md#backend-process-ownership-fix--2026-12-04).
That connected-RDP diagnostic does not complete the physical HD 630 acceptance
matrix or resolve visibility/pacing. Preserve raw logs privately.
