# Linux testing

## Preview 39 reproducible publication rebuild

The Flatpak packager has thirteen Python checks covering source-commit existence,
notice hashes/inventory, directory symlink/traversal rejection, immutable outputs,
crate copyright retention and full-source fallback. Run the existing discovery
command in the SteamOS section. This validates packaging behavior, not a legal
clearance or physical streaming acceptance.


Run `python3 -m unittest discover -s linux-desktop/package/linux -p
'test_reproducible_paths.py'`. The real CMake policy compiles a fixture in two
source roots; relative `__FILE__`, absence of either root and identical executable
bytes are required. This proves the compiler mapping, not reproducibility of the
entire application/JDK/dependency closure. Scan the final native JAR separately.

Use `-PpreviewArtifactDirectory=preview39-rebuild1` for a same-preview remediation.
It accepts one safe directory component and keeps archive names/internal roots
unchanged, so existing Flatpak/Arch consumers still work. Pass
`DELOS_ARCH_OUTPUT_DIR` for the corresponding isolated Arch directory. Existing
archive refusal checks and the pinned worker policy remain in force.

## Preview 39 checks and SteamOS acceptance

New real-codec regression exercises H.264 B-frame output and flush, requiring all
36 packet identities and actual reordering; auto/software H.264/HEVC lifecycle
fixtures also check provenance. Native `videoPlacementSmoke` tests HDR geometry
without a display; JVM mapping and fresh-load preferences cover the same top
alignment, with FIT/FILL/STRETCH controls. Metered-state parsing and persisted
launch bitrate, special-key clear/default/import reload, and seven clipboard
privacy/redaction cases are covered. Existing FPS/draw/p95 thresholds remain.

Run the full Linux suite with `DELOS_TEST_REQUIRE_GPU_FRAMES=1` on this verified
HD 630 desktop. One wrapper/worker, native jobs at most two; no clean or worker
rebuild. The separate packager tests are `python3 -m unittest discover -s
linux-desktop/package/flatpak -p 'test_*.py'`. Container media/graphics checks are
separate evidence from SteamOS hardware. The physical matrix and installation
are in [the Deck tester guide](linux-desktop/package/linux/STEAMOS_TESTING.md).

The final Flatpak is additionally imported into an independent checkout before
its synthetic codec/GPU checks. Explicitly load JNI from the imported JAR, apply
the packaged launcher's library environment, and reject skipped assumptions.
Fixture generators/test classes may be added only to that disposable checkout;
never alter the exported bundle or replace its decoder/graphics dependencies.
The current run passes both VAAPI/software 800p decode and the existing strict
1080p60 GPU regression on Intel. This does not validate SteamOS or AMD/OLED.

## Performance discrepancy regression — 2026-12-11

`NativeStreamLinuxTest.hevc1080p60GpuDeliveryDoesNotSilentlyFallBack` is opt-in via
`DELOS_TEST_REQUIRE_GPU_FRAMES=1`. Use the verified local desktop DISPLAY and
XAUTHORITY without printing credentials. It requires a real render context,
independent 240-frame warmup and measured 240-frame 1920x1080/60 HEVC fixtures,
and asserts GPU delivery rather than silently accepting CPU fallback. Existing
90% draw and p95 below two refresh intervals remain unchanged. This is automated
rendering evidence, not physical streaming or proof of overlay cost.

The saturated-slot regression covers paced/unpaced transitions and the disabled
GPU-path CPU fallback. Statistics tests distinguish actual decoded outputs,
deliveries and positive sequence gaps, including 64-bit queue/work timings.
See [the audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md) for scope and limitations.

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

## Targeted development checks

Inspect active builds and the checkout lock first. Use only the desktop wrapper;
retain `--offline --console=plain --no-daemon --max-workers=1` when dependencies
are cached. A cache miss needs one deliberate dependency-resolution run, not
repeated downloads. Follow the upstream-review gate before preview compilation.

| Change | Relevant check |
| --- | --- |
| Documentation | `git diff --check`; after staging intended docs, `python3 tools/docs/check_links.py <changed-markdown-paths>` (targets must be tracked). No application build needed. |
| Settings/window draft | `./linux-desktop/gradlew test --tests '*LinuxDesktopSettingsStoreTest' --tests '*FullscreenRegressionTest'` plus common flags above. Includes restart persistence and reapplying the mode when the window is shown again. |
| Launcher | `test --tests '*LauncherTest'` via the same wrapper; then real bundled Java through temporary `usr/bin` symlinks in both extracted packages. |
| Focus/library layout | `test --tests '*DesktopFocusTest' --tests '*DesktopPreviewTest'` via the wrapper. Rendering fixtures never count as real discovery/gameplay. |
| Protocol/selection | `test --tests '*LinuxGameStreamTransportTest' --tests '*SelectedApplicationTest' --tests '*StreamTargetTest'`; mTLS fixtures establish protocol behavior only. |
| Native change | Rebuild only the changed native target (≤2 jobs), appropriate JNI/SDL tests, then required package smoke. |

`test` depends on SDL/native tasks even with a class filter; it may compile tests.
Native-task exclusions are valid only with source/binary equivalence evidence.
Do not add a blanket exclusion for speed.

## Evidence and acceptance

Record command, revision/dirty scope, date, exit status, elapsed wall time, test
counts, environment and limits in PORTING.md. Parse JUnit XML totals; do not
infer success from an old report, file existence or a still-running process.
Fresh-load persistence tests must create a new store/model. Fullscreen tests must
include reapplying the saved mode; fake peer assertions do not prove KWin.
`linux-desktop/tools/FullscreenSmoke.java` checks compositor state, not
real gameplay. Preserve failure output before retrying.

Pending physical acceptance for Previews 29–32:

1. Menu and `/usr/bin` launch on KDE/4K TV; panel/title-bar-free fullscreen.
2. F11 and Settings in both modes; unrelated setting edit, normal exit, fresh
   restart and reboot-cold launch; confirm preference and startup time.
3. Real stream launch/disconnect/error return in both modes; shell bounds,
   focus and controller navigation; Alt-Tab and repeated sessions.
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


## Offscreen throughput tests

`NativeStreamLinuxTest.decodedFramesAreDrawnAsTheyArrive` and
`pyroWaveFramesAreDrawnAsTheyArrive` measure a 90 fps decode-to-draw pipeline.
Run them from the existing KDE session with its valid DISPLAY and XAUTHORITY
inherited. The native offscreen GL context uses XOpenDisplay independently of
Java's headless flag. An absent display or failed authorization falls back to
Skia CPU raster; that path cannot establish GPU presentation throughput.
Do not lower the delivered/drawn frame or latency thresholds to accommodate it.
Record `gpu-scene` versus `raster-scene` with every result. Each route first
logs a separate 360-frame WARMUP, then asserts an independent 360-frame measured
run. Warm-up primes JVM, Skia and decoder startup work; it does not change the
measured frame counts, 90 percent draw requirement or two-refresh p95 limit.
First/max draw times are logged for both phases; cold startup remains separate
acceptance evidence. Supplying DISPLAY
without its matching authorization is insufficient. No credentials should be
printed or copied into the repository.

The December 10 Preview 34 validation uses the existing user-manager display
environment read in memory, without desktop changes. Baseline and outcome
evidence: PORTING.md. Physical comparison procedure:
[HD 630 streaming comparison](docs/LINUX_STREAM_ACCEPTANCE.md).
