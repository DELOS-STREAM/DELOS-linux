# Preview 31 Android interface comparison

Android source is authoritative. Reviewed 2026-12-02 against Android 1.6.2,
origin/main b1601e7cc. This is a source/geometry comparison plus Linux Skia
captures, not paired Android-device screenshots or physical acceptance.

## Preview 31 changes and current limits

Preview 30's published comparison remains preserved at its preview-30 Git tag and
in the Preview 30 screenshot asset. This update supersedes its current gap list
where the following changes apply; the table below retains the prior baseline.

- DeviceScreens.StartScreen greeting and ProfileChip adapted: original English
  device strings, original bundled avatar WebPs, 68px pill and 56px avatar. Chip
  opens real profile selection; profile appearance persists through existing store.
- Pair a new PC is a focusable circle in the host row with original wording. The
  manual host form moved to a shell side layer. Discovery remains real; Android's
  separate start/pair/discovery flow is still combined on Linux.
- Profile/address/session-conflict/exit dialogs are in-scene shell overlays rather
  than decorated native windows. Modal scope traps controller navigation and
  restores prior focus; Escape and controller B dismiss the top layer.
- Settings uses a 520px right help panel or a compact bottom dock; original
  Android resolution/FPS/bitrate/audio help is read from bundled XML. Linux-only
  explanations cover worker/window choices. Search filters current-tab row labels
  and values (not Android's global ranked settings search).
- One settings ring glides between row bounds using shared Motion.ROW_FOCUS and
  Motion.Glide. First focus and reduced motion snap. Desktop draw adapter is not
  the full Android scroll-carry/shadow implementation; host/library rings remain
  per-control. Original per-row glass remains.
- Bitrate's network indicator uses Android's <50/<150 Mbps qualitative buckets.
  Full GPU/latency/network chip catalogue is incomplete; no HD 630 cost measured.
- Existing shelf geometry, Sunshine caches/progressive loading, backgrounds,
  Haze, fonts/icons and Preview 29/30 window/launcher fixes remain unchanged.

Not implemented: SteamGridDB wide/hero/logo fetching, IGDB facts, Android full
launch/exit transitions, global settings search, full gliding circle/cover focus,
Android's full settings help/impact catalogue. Reviewed SteamGridDb.kt: Android
Context/Bitmap/LruCache and user API key. IGDB needs DELOS_METADATA_URL service
configuration (empty in default build). No credentials/config were read or shipped.
No fabricated game logos or metadata. Selected Sunshine art still supplies the
background and featured card; dedicated wide/hero/logo art is pending.

Physical acceptance for Previews 29, 30 and 31 and actual Android-device screenshot
comparison remain pending. Startup/scroll performance on HD 630 is unmeasured.

| Area | Android reference | Preview 30 baseline (superseded above) |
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
