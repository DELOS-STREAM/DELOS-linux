# Preview 30 Android interface comparison

Android source is authoritative. Reviewed 2026-12-02 against Android 1.6.2,
origin/main b1601e7cc. This is a source/geometry comparison plus Linux Skia
captures, not paired Android-device screenshots or physical acceptance.

| Area | Android reference | Linux Preview 30 / remaining differences |
| --- | --- | --- |
| Start / host selection | DeviceScreens.kt StartScreen, Controls.kt CircleItem, CircleRowFit.kt | Reuses CircleRowLayout sizes/gap/focus scale; circular hosts, online state, horizontal scroll. Linux combines start and discovery; profile chip, welcome greeting and Pair new circle still differ. |
| Library shelf | HomeScreen.kt, HomeStandardInfo.kt, HomeCompactLayout.kt | Standard 16:9 now uses original 988×450 featured and 300×450 portrait covers at y=520; compact stages use original solver. Ring space is inside scroll viewport; corners scale in stage pixels. |
| Artwork | HomeScreen.kt and ARTWORK.md | All returned Sunshine app IDs remain eligible for progressive loading, independent of focus. Existing two-request coordinator and background decode retained; refresh retains decoded covers instead of blanking/reloading. Portrait art supplies selected background. SteamGridDB wide art/logos and IGDB facts remain absent. |
| Grid / navigation | HomeScreen.kt horizontal LazyRow; GUI.md row-first | Android home is a horizontal shelf, not a fabricated desktop grid. Linux retains identity-keyed eager row/controller registry, row memory and modal containment. Large libraries still compose all cards; virtualization needs focus-aware navigation first. |
| Palette / typography / icons | Colors.kt, Symbols.kt, res/font, assets | Existing shared colors, Unbounded/Figtree, Phosphor regular/fill assets retained; no Linux palette added. System wallpaper palette and some Android backgrounds remain unported. |
| Focus | FocusSpacing.kt, CircleRowFit.kt, Motion.kt | Shared durations/easing, cover scale, host scale/gap; settings full-row focus targets and gap raised to 18. Android gliding ring/plate, wrap/bounce and haptics remain differences. |
| Settings | SettingsScreen.kt, MENUS_AND_SETTINGS.md | Android tab order/icons reused; original setting semantics backed by Linux model. Full-row glass focus targets replace value-only pills; Android gliding plate/help panel/search/impact chips remain absent; not complete parity. |
| Dialogs / menus | DeviceScreens.kt, ContextMenu, Controls.kt | Existing DELOS fonts/glass/pills and topmost controller scope retained. Native Compose dialogs and compact exit card differ from Android side layers; context menu catalogue incomplete. |
| Background / glass | Backdrop.kt, BackgroundShaderSources.kt | Shared shader sources and Haze desktop backend retained. Some selected-game overlays still use tint; no claim of universal glass parity. |
| Responsiveness | ArtDecode, cached library path | No UI-thread image decoding. Decoded artwork survives list refresh; two network and up to two decode workers retained. No measured startup latency or performance acceptance claim. |
| Screen shapes | StagePlanner.kt, Compact.kt | Shared stage planner and compact solver; captures at 1920×1080, 1280×800, 3840×2160. Physical Steam Deck/TV testing pending. |

## Capture and review

`UiComparisonTest` renders real Linux host/library/settings/exit adapters with
explicit offline fixtures. It writes PNGs under linux-desktop/build/ui-comparison.
The library captures intentionally use the original fallback art: no paired host,
private artwork or network access is required. Host/library fixture text says
preview. Settings/dialog captures are offline adapter fixtures too. Captures are
release assets, never committed binaries. Pixel dimensions are checked by tests.

Compare the shelf geometry and host circles to the named Android source; do not
label these captures as Android screenshots. No Android SDK/device capture was
performed. Full side-by-side Android-device visual acceptance is still pending.

## Handover boundaries

Shared source allowlist is in linux-desktop/build.gradle.kts. LibraryLayout.kt
selects shared HomeStandard or HomeCompact geometry. DeviceFlowContent.kt owns
Linux host/library/settings adapters; Main.kt coordinates real host/cache/stream
state. UiComparisonTest captures those adapters. HomePreviewContent remains a
separate explicitly labelled preview, not the real library.

Preview 29 LinuxWindowMode, shared settings owner, launcher resolution and pinned
worker are preserved. Do not interpret render/controller unit tests as physical
Xbox input, audio, VA-API decoding, focus restoration or performance validation.
Preview 29 acceptance remains pending; Preview 30 also needs those same checks.
