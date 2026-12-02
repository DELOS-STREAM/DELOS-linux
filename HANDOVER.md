# Linux session handover

## 2026-12-02 — Preview 30 Android UI parity increment

Maintainer explicitly authorized Preview 30. Preview 29 physical acceptance
remains pending and has not been marked passed. Current state: PROJECT_STATE.md;
actual commands/results and publication verification: PORTING.md.

Read [UI comparison and architecture](docs/LINUX_UI_PARITY.md) before further UI
work. It maps Android HomeScreen/DeviceScreens/SettingsScreen and design constants
to Linux adapters and lists all remaining differences. LibraryLayout.kt selects
shared HomeStandard/HomeCompact; CircleRowFit.kt is allowlisted unchanged;
DeviceFlowContent.kt owns host/library/settings; Main.kt retains decoded artwork
across app-list refresh. UiComparisonTest captures offline real adapters at
1920×1080, 1280×800 and 3840×2160. Screenshots are release assets only.

Working streaming/media/native code, worker checksum, Preview 29 window restoration
and shared fullscreen settings are preserved. No Android edits or worker rebuild.
Remaining priorities: Android profile/start composition, SteamGridDB/IGDB and wide
art/logos, full settings help/search/impact chips and gliding plates, context menus,
launch/exit motion and universal glass. The release is an incremental parity pass.

Next: maintainer physical tests in TESTING.md, then a new explicit instruction.
Do not claim Xbox, audio, VA-API/gameplay, TV or Steam Deck acceptance from renders.
Preserve unrelated root untracked files listed in PROJECT_STATE.md. Do not stage
artifacts, local configuration, logs or screenshots. Do not start another preview.
