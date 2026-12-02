# Current Linux project state

Updated 2026-12-02 for Preview 32. Handover: [HANDOVER.md](HANDOVER.md).
Evidence: [PORTING.md](PORTING.md); parity owner: [UI comparison](docs/LINUX_UI_PARITY.md).

## Preview 32 — artwork, metadata and bounded loading

Maintainer authorized continued UI work. Original Android remains the reference.
LibraryArtwork.kt adapts optional SteamGridDB static cover/wide/hero/logo and DELOS
IGDB service contracts with exact unique matches, XDG cache, bounded image files,
128MiB provider image budget and role-scaled textures. No credentials are stored
or bundled. DELOS_STEAMGRIDDB_API_KEY and DELOS_METADATA_URL are both absent from
this development environment; live external services are unverified.

Selected enrichment is debounced; Sunshine decoding loads nearby games in batches
of two with selected cover first, retaining disk cache and bounded memory. Actual
Sunshine art remains available as fallback. Featured wide/logo/hero presentation,
shared host/game gliding rings and search across supported settings rows added.
The original worker and all Preview 29/30/31 window/return/launcher fixes remain.

Automated/package/publication evidence belongs in PORTING.md. Assets: portable,
Arch, exact recursive DELOS sources, worker sources, twelve comparison PNGs with
original clearly labelled artwork fixtures, relative SHA256 sidecars and notes.
No artifact, screenshot, credential or local configuration committed.

## Pending acceptance and limitations

Physical acceptance of Previews 29–32 remains pending, not passed: real KDE worker
normal/error return and focus, Xbox, audio, sustained HD 630 VA-API/EGL, TV and
Steam Deck. Actual Android-device comparison and HD 630 responsiveness measurements
remain pending. Offline artwork/HTTP fixtures are not live provider/gameplay proof.

Incomplete: manual/animated artwork selection, full IGDB details, ranked/alias
settings search, full impact/help catalogue, eager row virtualization, Android
focus scroll-carry/shadows and launch/exit choreography. Stop after publication.

Preserve unrelated untracked FINAL_REPORT.md, `treaming diagnostics`, and
`eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Official origin/linux remotes unchanged; push only linux-native/new preview tag.
