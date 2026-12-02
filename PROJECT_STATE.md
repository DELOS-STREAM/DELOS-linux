# Current Linux project state

Updated 2026-12-02 for Preview 30. Continuation: [HANDOVER.md](HANDOVER.md).
Evidence: [PORTING.md](PORTING.md); defects: [BUGS.md](BUGS.md).

## Preview 30 — Android UI parity increment

Maintainer explicitly authorized Preview 30 after Preview 29 publication.
[UI comparison](docs/LINUX_UI_PARITY.md) owns the detailed source comparison,
shared components and remaining discrepancies. Android 1.6.2 source remains the
visual authority. Shared HomeStandard/HomeCompact geometry, CircleRowFit host
constants, full-row settings focus and retained progressive artwork improve the
existing Linux adapters; no separate Linux identity or streaming change.

Release verification/publication evidence is recorded in PORTING.md as completed.
Portable/Arch packages, recursive DELOS source, corresponding pinned worker source,
comparison PNG archive and relative SHA256 sidecars are required release assets.
No binary/screenshots are committed. Preserve all earlier rollback packages.

## Physical acceptance remains pending

Preview 29 physical acceptance is NOT passed. Preview 30 also requires the
[physical checklist](TESTING.md#evidence-and-acceptance): KDE fullscreen/F11 and
restart persistence, real worker disconnect/error return and focus, Xbox navigation,
audio and sustained Intel HD 630 VA-API/EGL performance against Moonlight Flatpak.
Steam Deck hardware and 4K TV gameplay are unverified. Offline screenshots and
virtual compositor checks establish neither gameplay nor startup performance.
Stop development after Preview 30 publication for maintainer acceptance.

Preserve unrelated untracked FINAL_REPORT.md, `treaming diagnostics`, and
`eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Official origin/linux remotes remain unchanged; push only linux-native/new tag.
