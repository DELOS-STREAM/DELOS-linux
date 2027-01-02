# Android upstream synchronization

## 2026-12-16 — merge of Android main eef0155f3 (release 1.7.0)

Merged Android `main` through `eef0155f3` (`chore(release): 1.7.0`): the welcome prompt for the device's input
(`2986eb5bb`, WelcomePromptTest), the changelog summary rule (`5db315fb1`), the 1.7.0 third-party check and
not-verified row (`7d0f78fbd`) and the version 1.7.0 in `app/build.gradle`, which DELOS for Linux takes as its own version.
No conflict. Then Android `main` through `5aeb6657a`: the touch swipe between the benchmark's result and device slides (`49b1af80c`) and the release point of 1.7.0.

## 2026-12-15 — limited review, no shared-source integration

Fetched both official remotes (including Android tags/prune). Linux main remains
`c11968fa2fcab611d7b263fd81880adc0d5d086d`; PR #41 merged as
`47de0246e6c6b812e3d401c5d0f433bcf5d89ae2`. Android main is
`2b431ad3411c9fdbd021a67d598128d81f2577dc`: 35 commits beyond the Linux history,
106 changed app/shell-desktop paths. Common ancestor: `01433ab59d98827841aef260936da6b50600cacc`.
A git merge-tree dry run reports a conflict in `third_party/CHECKSUMS.sha256`;
no merge, shared-source copy, conflict resolution or generated-source update occurred.

- Tutorial: existing compact tutorial work is already carried (`c7a2f8cdc`).
  The five-lesson remaster/first-use hints (`2be4fd1f3`, `3b6be084d`), responsive
  card/layout refinements (`5b162acc3`, `33b466cbd`, `ad2824284`) and translations
  remain outstanding. Defer the substantial shared feature as requested.
- Glyphs: AYN set (`a7c05e606`), built-in detection (`1f4204257`, `5785c29ce`)
  and handheld Back tutorial glyph (`2b431ad34`) remain outstanding. Keep Android
  ownership of fonts, strings, ControllerGlyphs and desktop input twins.
- Responsive layout: Linux already carries tablet/library layout and focus spacing
  through the reviewed main. Outstanding changes include constant navigation pill
  (`6ed05c953`), cover placement (`a109add1f`), overview dock/seek and tutorial/hint
  layouts. Reuse the Android shared-source list/twins when authorized; do not
  reimplement these locally.
- GPU benchmark: no diff in GpuBenchmark.java or GpuFit.kt against fetched Android.
  Full-load revision `594fc86e1` is already carried; LinuxGpuBenchmark includes
  3 s warm-up, 1 s passes, heat check and green/yellow/red admission. Linux drains
  every four passes because LinuxGl has no fence sync. Latest Linux adapter commit
  is `e5a36f01cab248301f491fe772d181456125d9b4`. No duplicate port or benchmark change.

This is a scoped source audit, not complete parity or physical benchmark acceptance.
Only Linux GIO diagnostics were changed for #42; no Preview 41 or release.


## 2026-12-13 — merge of Android main 18bc44239 (Neural model, one net)

Merged Android `main` through `18bc44239`: DELOS Pearl's net comparison switch became the Neural model setting with one
model, Nacre 1.2 (DELOS-android #274), with its own glyph, and the PSN sign-in window (`b7cd08074`). Linux follows it:
`LinuxPearlNetSwitch` is gone, `LinuxDelosOutput.setPearlNet` runs the chosen model live, and the net's strength uniform is
gone from `LinuxPearl` as from Android's Pearl. Conflicts: CHANGELOG.md and README.md (the Linux lines kept, Nacre 1.2
and the Neural model line added). `app/` and `shell-desktop/` equal Android `main`.

## 2026-12-13 — merge of Android main be1885137 (tablet library layout, pill glow)

Merged Android `main` through `be1885137`: the tablet library layout (`58915ad9f`, `2787b63f0`, `6a9bc3ad2`; Android #96/#98),
the focused-pill glow fix (`1c907b45b`), the Send keys HDR label (`be1885137`), OpenSSL without SVE code (`ce7965338`) and
Ambient mode's Remove letterboxing (`3e10ddd88`). The letterbox trim itself is not drawn on Linux yet: the shared row shows,
the Linux AmbientPass/HDR window port is DELOS-linux#36. The only conflict was CHANGELOG.md (the Linux lines kept, the
tablet layout line added; Android-only lines left out). `app/` and `shell-desktop/` equal Android `main`.

## 2026-12-13 — merge of Android main 57dbd8a7c (Sensa HD haptics on the Kishi XL)

Merged Android `main` through `57dbd8a7c`: Sensa HD haptics on a Kishi V3 Pro XL (`94eba03f7`, shared SensaAnalyser and
RazerHapticsStream.playWaveform), coverage floors (`9375dc0a4`), the desktop stream menu's `sensaPad` hook (`57dbd8a7c`) and
the voice-coil refactor and docs (`94e44f113`, `1726a09a8`, `30d8c891b`). Linux routes a PS5's haptics units to the XL's hidraw
node (`07915a7a6`); the PC's 0x5601 for the XL joins the DualSense voice-coil branch's native path when that lands. The only
conflict was CHANGELOG.md (the Linux lines kept, one Linux Sensa line added).

## 2026-12-12 — merge of Android main a81d0d3fc (internet play at a glance)

Merged Android `main` `a81d0d3fc` (`git merge android/main`). New: a docs note (`17f060fba`), the PlayStation bitrate
unlock cap (`e16dae573`, already carried here as `c1bcbf926`), and the PlayStation start screen's internet play line with
the status dot / status line component (`a81d0d3fc`). DELOS for Linux has no internet play
(`PsRoutes.internet == null`), so the line never shows here; both start screen sides keep its room under the heading, so
the Linux start screen's heading sits a little higher and the circles a little lower, level on both sides as on Android.
The only conflict was CHANGELOG.md (the Linux lines kept); `app/` and `shell-desktop/` equal Android `main`.

## 2026-12-11 — merge of Android main 71311aa0a after Preview 39

Merged Android `main` `71311aa0a` (`git merge android/main`, as AGENTS.md and the maintainer handoff ask) on top of the
published Preview 39 line. New since `3f6a6b03d`: the PlayStation Keep bitrate high switch, added and reverted (no net
change); Auto surround with the statistics Audio reading (`f1ba78a8f`); the learned Pearl net (`71311aa0a`, Android GPU
output only; Linux keeps DelosOutput disabled). Conflicts came only from the earlier file-copy sync: `app/` and
`shell-desktop/` were taken from Android `main` (`git diff android/main -- app shell-desktop` is empty), README and the
Linux changelog lines kept. The `.gitmodules` URL case change arrives with it (same repository).
The Linux side of Auto surround (the PulseAudio sink decides, the Audio reading) is ported in its own commit.

## 2026-12-11 — final source-compliance fetch

Fetched `f1ba78a8f45ee5425fb66c80ae0dbe2100b0f5e3`. Reviewed its Auto surround,
audio reading, Android renderer/device/spatializer and shared settings changes.
This is a functional audio feature, not a source/privacy remediation. Defer it
to the next functional preview with output-device negotiation and GUI tests;
Preview 39 retains reviewed app/shared `3f6a6b03d`. No blind merge or worker rebuild.


## 2026-12-11 — Preview 39 reproducible rebuild review

Fetched Android main `0f4923fc7e7734ea27fcf916593fbb49f6d54a7f` and Linux refs.
Since the Preview 39 `3f6a6b03d` checkpoint, Android added/reverted a PlayStation
fixed-bitrate switch (`939b77f90`, `0f4923fc7`). Remaining changes concern PS loss
reports and documentation; they do not fix compiler paths or dependency source
provenance. Defer that functional integration to the next functional preview;
this authorized Preview 39 remediation preserves its reviewed app/shared source
checkpoint and changes only native build/packaging and publication materials.
No blind merge, Android source edit, worker rebuild or new model/runtime.

## 2026-12-11 — final Preview 39 review advanced to 3f6a6b03d

The final fetch advanced Android from fe59c4a18 to 3f6a6b03d through 99fd61d72
and 3f6a6b03d (Claude / Meitoncz). Reviewed both commits, shader/filter/output
diffs, resource/help changes and the reference tests. Synchronized all 36 changed
app paths, preserving exact modes, after checking they had no local modifications
or untracked collisions. shell-desktop is unchanged. Added current PEARL.md and
removed the obsolete FSRCNNX license/attribution row in step with Android. Linux
STREAM_QUALITY/STREAM_MENU content is retained with explicit current-source notes.

The new Pearl is an edge-adaptive filter with stream-size sharpening, not a model
training result or an inference-runtime decision. Its Android GPU implementation
and debug instrumentation remain Android-only. Linux still disables DelosOutput;
no upscaler is independently developed or enabled. The DELOS lead's future AI integration
requires the model/format/operator/runtime contract first. Existing native core,
PyroWave and Linux fixes are retained. No blind merge/rebase or remote writes.

The earlier fe59c4a18 review below is superseded for the final Preview 39 source
baseline. app/ and shell-desktop/ now match 3f6a6b03d exactly.

## 2026-12-11 — Preview 39 Linux fixes and SteamOS preparation

Refetched official Android and Linux refs. Android remains fe59c4a18 (app 1.6.3),
unchanged since the last reviewed source/release baseline; linux/main remains
9f26ae980. No new shared source changes to integrate. app/ and shell-desktop/
remain exact; no blind merge/rebase or remote write. Linux-only changes implement
Android's top-center gravity (DelosStreamActivity.java:473–475), metered selection
(:545–547, :746) and carry reviewed clipboard privacy from local PR #15 commit
5119de26a plus follow-up 458c5a4a6 (StreamClipboardSync.java:179–187). Contributor
credit is retained. Decoder provenance and SteamOS packaging have no Android UI
redesign. Remaining shared-menu/applicability/lifecycle gaps are documented in
the settings parity owner; no AI model/runtime is selected or trained.

## 2026-12-11 — performance investigation review

Refetched Android tags/pruned refs before the next local candidate. The previous
review baseline is fe59c4a18; shared app/ and shell-desktop/ remain unchanged by
this Linux-only investigation. No merge or rebase. The new counter/decoder-label,
GPU-slot and memory-import changes belong to Linux adapters/native rendering.
The applicable linear-import correction is carried from existing local commit
8c1dc3a067bc34245bff1303fce29a0d6699074e (Codex, committed by waspsoton),
without its older branch's unrelated files or test-threshold changes. Existing
readback conformance and CPU fallback remain enabled. Physical benefits require
matched testing; no upstream/shared UI feature is excluded by these fixes.

## 2026-12-11 — 1.7 preparation shared-source synchronization

Verified the clean local Preview 34 branch at a7ca6ee3f and its 4567858b8 /
0bad90a4b commits. Fetched official Linux refs: linux/main 9f26ae980, with this
branch four commits ahead and none behind. Android origin was fetched with
tags/prune: previous review 8bde8562f, current fe59c4a18. Reviewed the intervening
27-commit log, relevant source diffs, current v1.6.3 release notes, design-system
changes and latest Linux issue #10 (two comments) / #16 (zero comments).

Synchronized app/ and shell-desktop/ from fetched Android main without merging
branches. This imports the compact swipeable statistics row, applicability,
total-latency contract, SDR/HDR tunnel labels, DelosOutput/Tide/Pearl naming,
controller-emulated mouse release and the latest shared GUI changes/resources.
Android-only launch/TV/media code remains Android-only. Linux adapters, settings
fixes and native core/PyroWave gitlinks are retained. The repository-name case
change in Android .gitmodules is deferred; no submodule pointer is changed.
Keep the Linux SECURITY.md rows when reconciling Android policy documentation.
Carried the matching Pearl font SVG/generator inputs from Android. Updated the
root binary manifest to the exact imported font SHA256 values: Android main had
stale font digests. Ported only the relevant FSRCNNX/asset-location provenance
rows, retaining Linux-specific third-party information.

Linux completion timing is a separate adapter change: enqueue age from the PC
core is correlated with its decoded picture and SDR/HDR presentation estimate.
No model/runtime is enabled. Physical parity and release acceptance remain
unverified. No merge, push, tag or publication is performed by this sync.

Every Linux preview/release records a review here, including reviews with no new
changes. Fetch commits and tags before implementation or compilation; integrate
applicable changes before final packaging. Follow [AGENTS.md](AGENTS.md) and the
[Linux release checklist](linux-desktop/package/linux/RELEASE_CHECKLIST.md).

## 2026-12-10 — local Preview 34 settings review

Fetched origin with tags/prune. Android tip remains 8bde8562f, unchanged from the
Preview 33 handover. Read the current Android changelog and stream builder,
colour-range selection, battery-report scheduling and preference defaults.
Ported existing Android full-range selection (MediaCodecDecoderRenderer.java:
638–644, DelosStreamActivity.java:756) and the battery-report preference gate
(ControllerHandler.java:4009) to Linux-only adapters. No shared sources changed.
The upstream Pearl upscaler/core-submodule relocation remains separate work;
no merge/rebase or submodule-pointer update was performed. Recursive submodules
still match this branch's recorded gitlinks. This is an unpublished local test
preview, with no release tag or remote writes.

## 2026-12-04 — full merge of Android main (issue #2, M0)

The selective-port model ends here. Android `main` (375 commits since the 2026-11-25 merge base, through v1.6.3) is
merged into `linux-native`, and `app/` now equals Android `main` (checked by the Linux workflow). The Linux splits of
shared files (pairing transport, background shader sources, Material You colours) went to Android first; Android's
welcome film replaces the old boot composition, whose look-alike copy now lives in `linux-desktop/`. From now on:
merge Android `main` regularly, never edit `app/` here, and add shared files through `shell-desktop/` in the Android
repository (see [ARCHITECTURE.md](ARCHITECTURE.md#sharing-the-android-shell-since-2026-12-04)).

## 2026-12-02 — Preview 32 review

Fetched official Android origin with tags/prune before implementation. Latest
release remains v1.6.2, release notes reread; tip b1601e7cc6e3672f6554567c352691c634f10bca
unchanged from Preview 31. Reviewed SteamGridDb static cover/wide/hero/logo API,
exact search matching, IgdbMetadataClient/MetadataProxy service contract, HomeScreen
hero/logo/fallback geometry, settings search/impact and existing RowGlide adapter.
No new upstream delta to integrate; no blind merge or Android/worker edits.
Linux adapts HTTP/cache/image APIs; same runtime DELOS_METADATA_URL configuration
name and optional DELOS_STEAMGRIDDB_API_KEY. Neither configured in this session's
environment; Android local.properties has no metadata URL either (presence only checked). Values/secrets were not printed, embedded or committed. Live external
provider acceptance pending; local HTTP fixtures exercise contracts and caching.

## 2026-12-02 — Preview 31 review

Official origin fetched with tags/prune before edits/builds. Latest Android release
and notes reread: v1.6.2, reviewed tip b1601e7cc6e3672f6554567c352691c634f10bca,
unchanged from Preview 30. No new upstream delta to integrate. Inspected actual
DeviceScreens/ProfileChip, HomeScreen artwork/logo paths, SteamGridDb,
IgdbMetadataClient/MetadataProxy, SettingsScreen help dock, SettingsImpact,
ImpactChips and RowGlide before adapting those areas. Original resources and
motion constants reused; no Android edits, blind merge or worker changes.
SteamGridDB requires a user key; IGDB requires configured metadata service, absent
from the default build. Provider integration remains deferred with explicit UI
comparison limits; no substitute credentials or invented artwork/metadata.

## 2026-12-02 — Preview 30 review

Official origin fetched with tags/prune before changes/builds. Android remains
v1.6.2; reviewed tip b1601e7cc, unchanged from previous post-publication review.
Release notes reread. Android RuntimeShader class-loading fix remains Android-only;
no new window/controller/media fix. Reuse existing CircleRowFit.kt as an additional
shared source; no merge/rebase or Android source edits. UI comparison and remaining
parity gaps: docs/LINUX_UI_PARITY.md. Preview 29 physical acceptance stays pending.

## 2026-12-02 — Post-publication continuation review

Fetched official origin with tags/prune. Previous review b44b1e4a38e35f9dc62683c420206a4cfe230c96;
current tip b1601e7cc (v1.6.2). Read release notes and complete intervening diff.
Android 1.6.2 isolates Android 13 RuntimeShader class references to restore
Android 10–12 launch; remaining changes are Discord bot/release metadata and
hardware verification notes. No Linux window/controller/media fix applies.
No integration; Android-specific fix excluded. Preview 29 was already published,
so no rebuild, replacement asset or Preview 30. Next upstream review starts here.

## 2026-12-02 — Preview 29 resumed review

- Official Android fetch (`git fetch origin --tags --prune`) completed before
  compilation. Latest release remains Android 1.6.1, published 2026-12-01
  16:31:04 UTC, release commit `05deaf74c04e58781f19933e7859ed03492482d4`.
  GitHub release notes were read again through the release API.
- Previous reviewed tip: `89cd1aff8b3c6e923e6e3b6d1d0bb48555973aa8`.
  Current reviewed tip: `b44b1e4a38e35f9dc62683c420206a4cfe230c96`.
  Reviewed the complete intervening diff and upstream CONTRIBUTING/engineering
  instructions. The only new commit follows split Discord issues and tests it.
- Integrations: none applicable to Linux window mode, settings or launcher paths.
  Excluded Discord automation because it is not part of the application runtime.
  Preview 28 parity deferrals remain unchanged. No worker or media changes.
- Associated release: Preview 29. Next review starts at the current tip above.

## 2026-12-01 — Linux Preview 29

- Verified `origin` is the official Android repository and completed
  `git fetch origin --tags --prune` before implementation or compilation.
- Latest stable release: [Android 1.6.1](https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v1.6.1),
  published 2026-12-01 16:31:04 UTC. Release commit:
  `05deaf74c04e58781f19933e7859ed03492482d4` (annotated tag object
  `29e0b5d34df8c54650cc731c6183f18a08f4d6be`).
- Previous reviewed SHA: `05deaf74c04e58781f19933e7859ed03492482d4` (Preview 28).
  Reviewed tip: `89cd1aff8b3c6e923e6e3b6d1d0bb48555973aa8`.
- Reviewed release notes, CONTRIBUTING.md, ENGINEERING_RULES.md, the applicable
  GUI/settings/stream-quality specifications and the complete intervening diff.
  Upstream still has no AGENTS.md. The sole new commit changes one design-system
  table row to document Apple TV remote hints; it has no Linux fullscreen,
  settings persistence, gameplay-return or installed-launcher fix.
- Integrations: no new Android code applies to this narrowly scoped preview.
  Preview 28's shared GUI components remain intact. Linux-specific fixes use
  one desktop settings model, KWin/EWMH fullscreen requests, shell restoration
  after worker exit, and canonical launcher paths.
- Exclusions: the new Apple TV remote-hint documentation is platform-specific.
  Existing Android parity deferrals from Preview 28 remain deferred; no GUI
  redesign, transport, decoder, renderer, audio or worker changes are included.
- Associated Linux release: Preview 29. Physical acceptance remains pending.
  The next review starts at `89cd1aff8b3c6e923e6e3b6d1d0bb48555973aa8`.

## 2026-12-01 — Linux Preview 28

- Official Android repository fetched with `git fetch origin --tags --prune`.
- Latest stable Android release: **1.6.1**, tag commit
  `05deaf74c04e58781f19933e7859ed03492482d4` (2026-12-01).
- Previously reviewed upstream tip: `8742cee0efbebc49a1a9a29ceb146f28d89fb941`
  (Preview 27). The `v1.6.1` release is the current reviewed tip; `origin/main`
  points to the same commit.
- Read the v1.6.1 changelog, `CONTRIBUTING.md`, `docs/ENGINEERING_RULES.md`,
  `docs/SETTINGS.md`, `docs/STREAM_QUALITY.md`, and the GUI documents on shell
  architecture, home, controls, settings, motion, screen shapes and artwork.
  Upstream has no `AGENTS.md`. The Android engineering rule now asks for short,
  plain player-facing release notes. The branch was not merged or rebased.

### Relevant changes reviewed

- Aspect ratio is now a Stream setting and filters resolution choices. Deferred
  because Linux does not yet persist or pass that choice through its approved
  worker launch configuration; exposing it now would promise behavior the live
  backend cannot guarantee.
- Choice-specific Settings help now explains what a choice does and when to use
  it. The Linux settings are a smaller desktop adapter and do not share Android's
  resource-backed settings catalog; this remains UI work for a later parity pass.
- Android TV controller hints, remote glyphs, Select+Start stream-menu behavior,
  and TV banner changes depend on Android TV/remote APIs and are not applicable
  to the current SDL desktop target.
- Android adds a Back hint in the game library, tab spacing for TV focus rings,
  and units for typed settings. Linux now shows explicit B/Back in its library;
  remaining spacing and typography details can be refined after a live visual
  comparison. Linux currently has no typed FPS/Mbps settings entry.
- No relevant change to Sunshine host discovery, pairing, or application ID
  mapping appeared in v1.6.1. Preview 27's launch-identity diagnostics and
  authenticated validation remain in place.

### Integrated for Preview 28

- The live library now uses Android's shared `HomeCompact.layout` geometry and
  cover proportions to scale the shelf for Steam Deck 1280×800, 1080p and 4K
  window stages. Selected host artwork is more visible in the hero background;
  portrait game tiles still use real Sunshine artwork.
- Host circles adapt to shorter stages, the game library shows the Android A and
  B action glyphs, and settings tabs use the exact `SettingsTab` ordering and
  Phosphor symbols from Android.
- Added layout geometry and live-library render regression tests. Preview 27's
  logical focus registry, stable keys, authentication, settings and native worker
  are preserved.

### Excluded or deferred

- Android's full SteamGridDB/IGDB metadata, logos, animated covers, genre/playtime
  facts and wide-cover service are still absent from the Linux data providers;
  no fake facts or artwork were added. Current host-provided portrait art stays
  visible.
- Aspect ratio is deferred pending an end-to-end Linux session setting design.
- TV-only visual cuts, remote-key classification, haptics and stream-menu
  shortcuts remain platform-specific and are not copied into desktop behavior.
- No decoder, renderer, audio, streaming transport, Moonlight worker or native
  library changes are part of Preview 28.

Physical interface and controller validation remain pending. Future reviews must
compare to `05deaf74c04e58781f19933e7859ed03492482d4`, even if upstream is unchanged.

## 2026-12-01 — Linux Preview 27

- Official repository: <https://github.com/DELOS-STREAM/DELOS-android>.
- Latest stable Android release: [1.6.0](https://github.com/DELOS-STREAM/DELOS-android/releases/tag/v1.6.0), published 2026-11-30 22:53:55 UTC.
- Release commit: `f3c5b162f2c414416dd8ee13113f5dc0118c30ce`.
- Latest reviewed upstream tip: `8742cee0efbebc49a1a9a29ceb146f28d89fb941`.
- Previously reviewed revision: `970cc272f319d76ac91b76df3f05ba8178b41516`, recorded in PORTING.md's Android parity pass on 2026-11-29. The Linux Android source baseline remains 1.3.3; this is a selective review, not a claim that all Android 1.6 features are implemented.
- `git fetch origin --tags --prune` succeeded before source edits/builds. The GitHub latest-release API independently confirmed the release and publication date.
- Reviewed the intervening commit log/diff, 1.5/1.6 changelog and release notes,
  CONTRIBUTING.md, ENGINEERING_RULES.md, GUI/performance/input/settings changes.
  Upstream has no AGENTS.md. CONTRIBUTING.md and ENGINEERING_RULES.md have no
  intervening changes. Post-release commits concern Discord support automation
  and the new NOT_VERIFIED.md index, not the streaming client.

### Integrated or already applicable

- Android `ArtDecode` (`b0037eb16`): Linux artwork decode now uses a dedicated
  background-priority executor, capped at two threads on this 8 GB target.
  Network requests retain their existing coordinator, priority and cancellation.
- Android row navigation, identity-keyed PC/app items, immediate focus callbacks
  and restoration informed the Linux focus correction. Discovery insertion no
  longer controls traversal order; screens and modal layers own separate focus.
  This fixes a Linux-specific registry defect; it is not a cherry-pick of the
  unrelated Android ring animation fix.
- Android's settings order (resolution, frame rate, bitrate, codec) and lack of
  touch-only settings on a device without touch already match the Linux subset.
- Explicitly reviewed application selection in Android PcRepository/GameLauncher,
  NvHTTP and the pinned Moonlight worker. No intervening upstream app-ID/UUID
  mapping or PC-selection fix resolves the Linux reports. Preview 27 adds
  authenticated identity verification and ambiguity rejection at worker handoff.

### Excluded Android-specific changes

- MediaTek operating-rate and finite MediaCodec retry fixes (`3eca28562`): Linux
  uses the verified VAAPI/FFmpeg worker, not MediaCodec. No worker/native changes.
- Android TV leanback detection, ADPF input boost, battery broadcast handling,
  TV remote classification/colour-key/tutorial mapping: Android platform APIs.
  An Intel KDE computer driving a TV is not an Android TV device.
- Android DualSense USB ownership/replug and Joy-Con/merged Switchroot rumble:
  Linux uses SDL and the existing native streaming worker's controller path.
- Discord bot, Android build/bench variants, APK release metadata and localization
  changes to unported Android-only features: outside the native desktop runtime.
- No changed GameStream authentication/encryption code or new security advisory
  was found in the reviewed interval. Android 1.4.1's malformed PlayStation key
  validation/log scrubbing remains relevant only when PlayStation is ported.

### Deferred features and reasons

- TV cached backdrop, static art/Contour, removed glass/glow, TV loader and
  restricted stream-menu tiles: platform-specific performance policy. Preserve
  the accepted animated KDE interface and measure it before adopting this look.
- Shared live-bounds ring glide (`f7ce35194`), held context-menu look and selective
  cover recomposition: Linux currently draws item-local rings and uses a simpler
  shelf. Port the shared motion infrastructure in a separately validated milestone.
- 144/165/240 FPS, full per-game settings/menu auto-save, haptics, PlayStation
  Remote Play and DELOS Tide remain deferred with their capability/UI/backend
  dependencies. Preserve the tested 1080p60 worker and frame pacing defaults.
- Android application sources were not wholesale replaced. Android SDK tests
  were not run; the independent Linux suite exercises its reused Kotlin sources.

Physical validation of Preview 27 remains required. A future review must compare
against `8742cee0efbebc49a1a9a29ceb146f28d89fb941`, even if no changes are found.
