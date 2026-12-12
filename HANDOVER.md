# Linux session handover

> **Branch rule (owner, 2026-12-12):** all work happens on branches from `main` and is merged into `main`; `linux-native` is frozen, never push to it. [AGENTS.md](AGENTS.md) and [docs/HANDOFF_LEE.md](docs/HANDOFF_LEE.md) are the rules; older notes here that say otherwise are obsolete.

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
