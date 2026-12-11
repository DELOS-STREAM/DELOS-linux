# Linux session handover

## 2026-12-11 — performance investigation, physical blocker remains

Supersedes the current-action portion of the Preview 35 handover below. Continue
in `DELOS-settings-parity`, `bugfix/10-settings-parity`; baseline c92e63cea was
clean. Preserve the unrelated dirty original checkout and Preview 34/35 rollback
packages. No push, publication, installation or release is authorized.

Recovery is recorded as **No deliberate change / unsure**. Do not infer overlay,
remote desktop or settings changes caused it. Overlay on/off reproduction is
deferred by the maintainer. No live stream was started during this investigation.
The owning evidence, counter definitions, confirmed defects and unresolved limits
are in [the performance audit](docs/LINUX_PERFORMANCE_DISCREPANCY.md).

Linux-only candidate changes distinguish active decoder from requested decoder,
actual decoder outputs from deliveries, and core queue from codec work. Status
callbacks no longer repeat for every hardware frame. Saturated paced GPU slots
drop presentation instead of copying the same frame through CPU planes; dynamic
pacing changes and unsupported-path fallback have regression coverage. The
previous local linear GL import fix (8c1dc3a06) is carried selectively,
with a required-GPU 1080p60 HEVC regression that fails on the baseline import.
No Android-owned source or worker rebuild is involved.

Final full run and portable build: 663 tests / 662 passed / one HDR-window skip,
zero failures/errors, 7m 20s with required-GPU validation enabled. Measured HEVC
240 decoded/delivered/drawn, all GPU, no CPU mappings/transfers. Preview 38 is
the new local candidate; 36/37 remain intermediate preserved builds. Both portable/Arch extracted runtime, JNI/core/SDL, ProcessBuilder and
launcher/symlink checks pass. Final source/checksum evidence belongs in PORTING.md.

Implementation/source revision: `56c3ab28c793a6edef10ecbc610b2befc2781dc4`.
Preview 38 portable, Arch and exact recursive source archives have verified
relative-name SHA256 sidecars. Source verification checked all 3,750 blobs and
modes. Package/source paths are in PORTING.md. The assigned worktree is committed
locally; no push, tag or publication. Prior Preview 35 handover below is historical.

Next physical action, when the maintainer is ready: matched Preview 34/35/new
candidate/Moonlight runs with overlay enabled and disabled, actual active routes,
raw counts, pacing and remote desktop state recorded. Keep the 1.7.0 acceptance
blocker open. HDR physical acceptance is unavailable on the SDR monitor.

## 2026-12-11 — local Preview 35, 1.7 acceptance still pending

Continue `bugfix/10-settings-parity`; implementation commit c3cf641c7.
The starting worktree was clean at a7ca6ee3f;
4567858b8 / 0bad90a4b are present. Fetched linux/main remains 9f26ae980, four
commits behind that starting point. This is the shared shell/in-process engine.
The original linux-native dirty-path inventory is unchanged. Preview 34 and
Preview 33 rollback portable/Arch archives still pass all saved sidecars.

Android-owned app/ and shell-desktop/ are synchronized from fe59c4a18; all 173
changed current source blobs checked against origin. UPSTREAM_SYNC.md owns the
integrations. PC completion age follows its CPU/GPU picture or HDR paced ID into
the existing presentation estimate. Unknown timing remains unavailable; redraws
are not new latency samples. PlayStation completion remains uninstrumented.
The latest Android row, applicability and tunnel SDR/HDR logic are shared.
Preview 34 scale, full-range and controller-battery fixes are retained.

Validation: full suite 657 tests, 656 passed, one HDR-window skip, no failures or
errors. Follow-up native-boundary/statistics checks: 19 passed, none skipped;
portable build completed in the same 3m 13s invocation. Both extracted Preview
35 runtimes pass JNI/core/SDL, ProcessBuilder and launcher/PATH/symlink checks.
Portable and Arch Preview 35 sidecars verify. Actual commands/failed first
attempts and limits belong in PORTING.md. One worker, at most two native jobs,
no worker rebuild, threshold weakening, installation or system changes.

Local packages:
- `linux-desktop/build/distributions/delos-linux-1.6.3-preview-35-x86_64.tar.gz`
- `linux-desktop/build/distributions/arch/delos-linux-preview-1.6.3.preview-35-x86_64.pkg.tar.zst`
- `linux-desktop/build/distributions/delos-linux-1.6.3-preview-35-source.tar.gz`
  (exact c3cf641c7 plus recursive gitlinks; 3,747 blob/mode checks pass).

No branch push, merge, tag or publication. Work stays on the assigned bugfix
branch; the standing remote-write restriction permits only linux-native, while
publication requires fresh explicit approval. Do not move the dirty original
checkout or publish these artifacts automatically.

Live discovery/polling findings are in BUGS.md; the diagnostic LinuxHostDiscovery
is not the live shell path. Remaining functional gaps belong in
[settings parity](docs/LINUX_STREAM_SETTINGS_PARITY.md); current release acceptance
requirements are linked from [physical procedure](docs/LINUX_STREAM_ACCEPTANCE.md).
[Model integration contract](docs/LINUX_AI_UPSCALING.md): no new runtime selected,
training started or inference enabled. Physical HD 630 A/B needs exclusive PC
availability, still unconfirmed; no real host stream was started. JDK 22+ exit
and complete Android/Linux physical parity remain unverified. 1.7.0 is not ready.

Next: coordinate the Android-owned polling correction and remaining #10/#16
work with Michal, confirm the future model contract, and allocate the test PC
before the controlled physical A/B. Preserve Preview 34 for rollback.

## 2026-12-10 — local Preview 34, automated validation complete

Branch: `bugfix/10-settings-parity`; Preview 33 scale fix `5ad9a7952` retained.
Benchmark commit `4567858b8` separates warm-up from a full independent measured
360-frame run, with unchanged frame-count and latency assertions. Settings/native
mappings and local Preview 34 packaging: `0bad90a4b`. Clipboard remains on
its separate branch at `458c5a4a6`; it is not included in these settings packages.
Original linux-native UI edits and all unrelated worktrees were preserved.
No merge, push, tag, publication, installation or system update was performed.

Full colour range now travels from persisted preferences through the request and
JNI to MoonBridge; controller battery reporting now obeys its persisted toggle
before native forwarding starts. Defaults remain limited range and battery on.
Fresh-load/native-boundary tests cover both. Android/shared sources unchanged.
Changed adapters: NativeStream, LinuxStreamRequest, NativeMoonlightConnection,
NativeMoonlightCore, StreamInput, SdlController and their two native bridges.
Coverage: StreamingPreferencesTest, SdlControllerTest, NativeStreamLinuxTest.
Owning audit: [streaming settings parity](docs/LINUX_STREAM_SETTINGS_PARITY.md).

Validation: 30 targeted tests passed, then 650 full Linux tests: 649 passed,
one HDR-window test skipped, zero failures/errors. Both throughput tests pass on
unchanged production baseline and current code with authorized offscreen GL and
explicit warm-up. Raster fallback and startup/order sensitivity explain the
previous benchmark failures; the exact original first-run stall was not profiled.
No rendering performance thresholds or decoder/presenter code were weakened.
Detailed baseline/measurement/package evidence belongs in PORTING.md; test
prerequisites in TESTING.md. Native compilation stayed at two jobs maximum;
Gradle used one worker and existing memory caps. No worker rebuild.

Local packages (each has a verified relative-name SHA256 sidecar):
- `linux-desktop/build/distributions/delos-linux-1.6.3-preview-34-x86_64.tar.gz`
- `linux-desktop/build/distributions/arch/delos-linux-preview-1.6.3.preview-34-x86_64.pkg.tar.zst`
Both extracted packages passed executable runtime-helper, ProcessBuilder,
JNI/core/SDL, native configuration and launcher/PATH/symlink checks. Preview 33
rollback archives still verify. Packages use the branch's Android version 1.6.3.
Only JDK 17 is available: JDK 22+ GUI launcher-exit validation remains unverified.

Stop here for maintainer physical tests using the controlled
[1080p60 HD 630 / Moonlight Qt procedure](docs/LINUX_STREAM_ACCEPTANCE.md).
Actual host scale/range, sustained VA-API zero-copy, fullscreen normal/error
return, audio, controller response/battery events and CPU/GPU utilization remain
unverified. Some offscreen H.264 import checks still fall back to CPU planes;
passing these synthetic tests does not establish real streaming performance.
Top-center alignment, metered bitrate and complete platform-option visibility
remain incomplete; see the parity audit. No partial drawing-only alignment fix.


## 2026-12-10 — Preview 33 reconciliation (superseded by Preview 34)

Continue `bugfix/10-settings-parity`; the existing resolution-scale test was
preserved and completed. Android `DelosStreamActivity.java:743` and
`preferences.xml:120–133` define the host scale: 20–200%, default 100%.
Linux now forwards it, accepts 20–24%, and tests fresh-load persistence and the
actual launch query. Native test setup explicitly loads MoonBridge first.

Reconciled fetched origin/main `8bde8562f` and linux/main `9f26ae980`.
Michal's current main already includes console-specific stream settings and
screen-independent console resolutions. No merge, cherry-pick or reset used.
Recursive submodules in this worktree match their recorded gitlinks. Android's
new Pearl upscaler and core-submodule relocation need separate integration review;
neither is required for the scale correction and neither was merged here.

Clipboard PR #15 remains open/unmerged, mergeable, with no inline review threads.
Its worktree is separate and retains the KDE sensitive hint. Additional clipboard
exception-redaction changes and coverage are being validated there.
The original linux-native checkout's unrelated dirty UI work is untouched.
The settings and clipboard patches touch different source files; both update
LINUX_CONTROLS.md, which needs a documentation merge when combined.

Validation: full Linux suite 648 tests, 643 passed, 2 failed, 3 skipped.
All 15 NativeStreamTest and 12 LinuxGameStreamTransportTest cases passed.
The failing decodedFramesAreDrawnAsTheyArrive and pyroWaveFramesAreDrawnAsTheyArrive
assert throughput in a headless draw pipeline; do not classify them as a fixed
regression or physical acceptance. First run had 14 failures, including native
initialization poisoning; the corrected run removed those failures.
Native SDR/surround/HDR smoke tasks ran; HDR window smoke was skipped.
Python benchmark tooling: 15 passed outside the socket-restricted sandbox.
No operating system, kernel, driver or package installations performed.

Still unresolved from #10: full-range negotiation is hard-coded limited in the
native bridge; display top-center and controller battery preference have no Linux
consumer. Android-only capabilities require further item-by-item visibility audit.
No new platform options exposed. No performance engine or native sources changed.
Physical KDE fullscreen/error return, controller/audio, sustained HD 630 VA-API,
and A/B against Moonlight Qt with a moving source remain unverified. Separate
source frame limits and remote desktop interference in that measurement.

No production merge or publication. Branch-local fixes remain separate.
Final targeted tests: 27 passed, no failures/errors/skips; portable build and
writeLinuxTarChecksum completed successfully with one worker. Local packages:
`linux-desktop/build/distributions/delos-linux-1.6.3-preview-33-x86_64.tar.gz`
and `linux-desktop/build/distributions/arch/delos-linux-preview-1.6.3.preview-33-x86_64.pkg.tar.zst`,
each with a verified relative-name SHA256 sidecar. Both extracted packages pass
ProcessBuilder and bundled JNI/core/SDL checks; the portable launcher also passes
through a temporary symlink. Neither package was installed. Only JDK 17 is
available, so the documented JDK 22+ launcher-exit requirement remains unverified.
The archive uses this branch's current Android version 1.6.3, not the legacy 1.3.3.

Clipboard follow-up committed separately as 458c5a4a6; seven clipboard tests pass.
It is not part of the settings package. Both fixes are local; remote PR #15 still
points to its original head. No branch/tag push, merge or release publication.
The supplied branch restriction permits pushes only to linux-native, while this
assignment continues existing bugfix branches; no unrelated line was advanced.
Next: investigate the two throughput failures with a controlled desktop draw
path and Moonlight Qt A/B, finish the streaming settings audit, then reconcile
publication/branch policy before pushing these branches or publishing a preview.

## 2026-12-02 — Preview 32 artwork and metadata adapters

Maintainer authorized Preview 32. Physical acceptance of Previews 29–32 remains
pending. Do not infer it from tests/screenshots. Current status PROJECT_STATE.md;
actual commands/release verification PORTING.md; parity map docs/LINUX_UI_PARITY.md.

Published [Preview 32](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-32)
at `dcb1bec781bc1d1f2bb8464155527fbbbc0c4515`. Public non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes and five downloaded
checksum sidecars verify the archives. Recursive source verification: 3,473 exact
committed blobs/modes. Full suite: 173 pass, zero failures/errors/skips; both
extracted runtime checks and virtual KWin normal/immediate-error return pass.
Twelve comparison PNGs include clearly labelled original artwork fixtures at all
three requested sizes. All 56 older distribution files retain saved hashes.

- LibraryArtwork.kt: Android SGDB/DELOS IGDB contracts, unique exact matching,
  runtime configuration, manifest/day cache, bounded image writes, role texture
  scaling and provider image budget. Credentials absent in this session; values
  never printed/persisted/bundled. No live external-service acceptance.
- Main.kt: selected metadata debounce and session-preemptible coordinator; nearby
  Sunshine window (+/-8), two-item batches and cover/enrichment memory bounds.
  Image decode runs on ArtworkDecode, network/cache on IO. Sunshine disk preserved.
- DeviceFlowContent.kt: hero/logo/featured wide fallback, shared gliding host and
  game rings, supported settings search across tabs. GlidingFocus.kt adds circle
  shape to the existing draw adapter. Full Android scroll-carry/shadows deferred.
- LibraryArtworkTest exercises local HTTP contracts, credential isolation,
  caching/restart, missing config, invalid image locations and texture/window
  budgets. ArtworkFixtures.kt generates original offline illustrations and logo;
  UiComparisonTest captures the actual adapters at 1080p/4K/1280×800. Fixture data
  explicitly labelled; no real-provider or Android-device screenshot claim.

Runtime optional DELOS_STEAMGRIDDB_API_KEY / DELOS_METADATA_URL. Same metadata
service contract as Android. Keep secrets outside source/release artifacts and
configure the app launch environment; missing values gracefully keep Sunshine.

Remaining: manual/animated artwork picker, full metadata/details screen, ranked
search/aliases/keyboard, full impact catalogue, row virtualization, complete
launch/exit transition choreography. Preserve window restoration.
Next action is maintainer physical/live-service tests, then explicit next task.
Preserve unrelated untracked files listed in PROJECT_STATE.md.
