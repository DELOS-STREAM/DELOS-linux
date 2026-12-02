# Current Linux project state

Updated 2026-12-02 for Preview 31. Handover: [HANDOVER.md](HANDOVER.md).
Evidence: [PORTING.md](PORTING.md); gaps: [UI comparison](docs/LINUX_UI_PARITY.md).

## Preview 31 published — maintainer acceptance next

Maintainer authorized continuing UI work before Thursday evening, 3 December.
Original Android DeviceScreens, SettingsScreen, RowGlide, SettingsImpact and
artwork/provider code reviewed before adapting each component. No Android source
or streaming-worker change. Existing Preview 29/30 fixes remain preserved.

Preview adds greeting/avatar profile chip and real profile switching, Pair-new
circle/side layer, in-scene modal overlays, settings current-tab search, contextual
help/right panel/compact dock, gliding settings ring and bitrate network bars.
Original avatar assets and device/help XML are bundled; original fonts/icons,
shader/glass/palette and shelf/progressive Sunshine loading remain intact.

Published [Preview 31](https://github.com/DELOS-STREAM/DELOS-linux/releases/tag/preview-31)
at `b84f00b7d116b0050866736d2d20c1c451dd44b6`. Public/non-draft pre-release;
all ten uploaded asset sizes/digests match local bytes, five downloaded sidecars
verify all archives. Recursive sources: 3,470 exact committed blobs/modes. Full
suite: 166 pass; focused capture/controller rerun: 3 pass. Both extracted runtime
checks and virtual KWin normal/immediate-error return pass. Twelve final comparison
PNGs cover 1920×1080, 1280×800 and 3840×2160. Physical acceptance remains pending.

Current automated/package/publication evidence belongs in PORTING.md. Required
assets: portable/Arch, exact recursive DELOS source, pinned worker source, twelve
comparison PNGs and relative SHA256 sidecars. No binaries/screenshots committed.

## Pending acceptance and discrepancies

Previews 29 and 30 physical acceptance remain pending, not passed. Preview 31 also
needs real KDE fullscreen/disconnect/focus, Xbox navigation, audible audio,
sustained HD 630 VA-API/EGL, TV and Steam Deck checks. Actual Android-device
comparison and startup/scroll performance measurement remain pending.

Dedicated SteamGridDB hero/wide/logos, IGDB facts, full global settings search and
help/impact catalogue, gliding host/cover rings and full launch/exit motion remain
unimplemented. See docs/LINUX_UI_PARITY.md for rationale and source map.
Stop development after Preview 31 publication for maintainer acceptance.

Preserve unrelated untracked FINAL_REPORT.md, `treaming diagnostics`, and
`eac0d76f (build(linux): package streaming diagnostics). The working tree is clean.`.
Official origin/linux remotes unchanged; push only linux-native/new tag.
