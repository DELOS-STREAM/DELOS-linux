# Delos UI specification

## Purpose

The specification of the Delos interface: every screen of the shell, the stream menu and the on-screen keyboard,
with their layout, motion, colors, controller navigation and the code that draws them. Layout ideas may borrow
from PS5, SteamOS and Switch, **the visual design must be original**. This document is the index: it states the
design principles that hold on every screen and names the document that specifies each area.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| The shell: first launch, start screen, home, artwork, game facts and filters, menus, settings rows, toasts | The settings catalog and profiles: [SETTINGS.md](SETTINGS.md), [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md) |
| Controls, text input, text that does not fit, motion, color roles | The arrival of the stream picture: [LAUNCH_TRANSITION.md](LAUNCH_TRANSITION.md) |
| Streaming time, the stream menu, the full keyboard | The second panel of a dual-screen device: [DUAL_SCREEN.md](DUAL_SCREEN.md) |
| Layouts for other screen shapes | Icons: [ICONS.md](ICONS.md); texts and languages: [LOCALIZATION.md](LOCALIZATION.md) |
| PlayStation mode and stream controls | Console pairing, settings and protocol: [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md) |
| Frame generation and bundled utility artwork | [FRAME_GENERATION.md](FRAME_GENERATION.md), [HOST_UTILITIES.md](HOST_UTILITIES.md) |

This is a specification, not a task tracker: unfinished intentions and decisions live in
[GitHub Issues](https://github.com/DELOS-STREAM/DELOS-android/issues). The [HTML prototype](prototype/delos-gui.html) is a
historical reference of the first design (2026-10); where it differs from this document or from the app,
the app is right.

## Documents

Each document is a complete living specification of one area.

| Document | Area |
|---|---|
| [gui/START_AND_HOME.md](gui/START_AND_HOME.md) | The launcher icon, first launch, profile avatars, the start screen, home, the launch of a game, streaming time |
| [gui/ARTWORK.md](gui/ARTWORK.md) | SteamGridDB artwork: covers, hero, logo, the artwork screen |
| [gui/GAME_INFO.md](gui/GAME_INFO.md) | Game information, the library filters and the game overview |
| [gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md) | The context menu, the settings rows and tabs, impact chips, the top menu pill |
| [gui/CONTROLS_AND_TEXT.md](gui/CONTROLS_AND_TEXT.md) | Controller mapping, text input, text that does not fit |
| [gui/MOTION_AND_COLORS.md](gui/MOTION_AND_COLORS.md) | The motion language, toasts, the problem report card, color roles |
| [gui/STREAM_MENU.md](gui/STREAM_MENU.md) | The stream screen, the stream menu, the context menu and stream menu previews |
| [gui/FULL_KEYBOARD.md](gui/FULL_KEYBOARD.md) | The Full keyboard over the stream and its preview |
| [gui/TEXT_KEYBOARD.md](gui/TEXT_KEYBOARD.md) | The DELOS keyboard for the interface's text fields |
| [gui/GERANOS.md](gui/GERANOS.md) | DELOS Geranos, the touch controls over a stream |
| [gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md) | Layouts for other screen shapes, the screen previews, the shape simulator, the layout tools |
| [gui/SHELL_ARCHITECTURE.md](gui/SHELL_ARCHITECTURE.md) | The code map of the shell, design constraints, stream exits, actions without confirmation |
| [gui/PERFORMANCE.md](gui/PERFORMANCE.md) | Steady 60 fps on TVs and TV boxes: the TV optimisations, the bench build, how to measure |

## Design principles

The principles hold on every screen. The documents above specify how each screen applies them.

1. The UI is one continuous **experience from the very first launch**, not a set of separate screens.
2. The layout is **console-like**, modern and minimalist, with **lots of animations and effects** and
   **polished focus animations** everywhere (menus and anywhere else).
3. There are **several types of dynamic backgrounds**.
4. There is a **light / dark mode**, which can follow the system (Auto; not on a TV), plus an extra **Material You** switch (Android only: neither a TV nor a desktop has it) that takes the overall color palette
   from the system. With Material You on, **all dynamic backgrounds use only the system palette** (no other colors
   mixed in); the "System" wallpaper color is the default.
5. Overlays such as the **portal and the game loader blur the content behind them**, and **every semi-transparent
   surface is glass**: it blurs what lies behind it for real ([Glass](#glass)).
6. The design is slightly **rounded**, with generous paddings and margins.
7. The interface is the **same physical size on every handheld** (from the panel's real size, as large as on the
   reference Odin); an **interface size** setting (Automatic, 80–120 %) makes the whole interface smaller or larger, the
   screens reflowing ([Stage planner](gui/SCREEN_SHAPES.md#2-stage-planner)).
8. Icons are **Phosphor icons**, bundled offline under the MIT license: Regular at rest and Fill on focus, with a
   smooth crossfade. An icon is chosen by the meaning of its action or setting; identical actions stay consistent
   across screens. The color-palette selector uses **Palette** for every palette choice. The approved
   implementation and the generation workflow are in [ICONS.md](ICONS.md).

## Glass

Every semi-transparent surface is glass over what lies behind it for real (Haze), except over a backdrop that is blurred
already (the game overview). A surface is a panel, pill, chip, card, overlay on a picture, dialog, menu, hint bar pill,
top bar pill, info box, dock, sheet or popover with a translucent fill.

The glass comes from the surface's size alone (docs/DESIGN_SYSTEM.md, "Glass by size", G1; the same classes as DELOS for
Apple): `glass(role, tint, shape, source)` in `ui/Layers.kt`. A small element (`GlassRole.CONTROL` when pressable,
`GlassRole.BADGE` when read only: circles, pills, chips, tabs, badges, key caps, digit boxes) is Haze's clear glass
(`GlassStyle.clear`), which refracts what lies behind and keeps it visible; a pressable one lights up under a finger. A
large surface (`GlassRole.PANEL`: cards, panels, help docks, dialogs, sheets, menus, the side menu, the top navigation,
hint bubbles) is Haze's regular glass (`GlassStyle.regular`), which blurs it; its light or dark response follows the DELOS
theme. The surface's tint lies on every glass at one light share of its alpha, 50 % (`GLASS_TINT_SHARE`; deliberately coloured glass keeps its own colour): the glass gives
the readability, never a covering tint (owner, 2026-12-19; raised for all, never per element, as on Apple). Matched to the
iPad's Liquid Glass, which lifts what it shows and Haze's glass does not: in a dark theme the palette tint over Haze glass is
its own hue and at least lightness 0.43 on small glass (half its saturation), 0.22 on large (its full colour;
`paletteOverTint`; the measurements are in DESIGN_SYSTEM.md, G1). Large glass blurs lightly (2 dp), so the background's
shapes stay recognisable behind it. DELOS draws its own 1 px line round the glass, so Haze's outline is off; inside it a thin
rim light and a soft bezel glow, brightest at the top and bottom, travel round the glass as the device tilts (`GlassLight`, one gravity
listener while glass is shown; at rest on a TV, with reduced motion and on Linux). The shape is the surface's own corner shape
(Haze's glass takes corner shapes only).

| Where the surface lies | Its source |
|---|---|
| On a page, over the animated background | The shell's background haze (`LocalBackdropHaze`, recorded once for the whole screen), the default `source` |
| Inside the game overview | None: the tint alone (`glass` and `overviewGlass` find no source there). The page's backdrop is the hero blurred already, and one glass per pill, chip and card rendered the playing hero again for each of them every frame (#113; owner, 2026-11-21). The top bar over the page keeps its glass |
| Over the whole screen (side menu, context menu, dialogs, filters, row popups, the button capture, the problem and update cards) | The shell's screen haze, which records the screen only while one of them is up (and 600 ms after) |
| On a picture (a cover's badges and Game info chip, an artwork tile's caption and Animated badge, the launch scene's Cancel pill) | The picture itself: the picture is a `hazeSource` of its own |
| A card with a caret (the context menu, row popups, the first-use hint) | `CaretCardGlass`: ONE regular glass with its caret (owner, 2026-12-19: a caret of another material read as a piece stuck onto the card). Haze's glass cannot take the caret's outline, so it fills the card's box and a clip cuts it to the outline; Haze's own edge is off (it would follow the box), the edge is the bezel glow and the card's rim along the outline |
| Over the stream's video (a `SurfaceView`): the statistics, the classic notification and performance overlays | Nothing can blur it in the window: a darker tint, black at 70 % (the compact statistics' own window blurs the stream behind it) |
| The stream menu's window | The window blurs the stream behind it (`FLAG_BLUR_BEHIND`, Android 12 with cross-window blur), and the hint's glass blurs a live copy of the picture (`blurUnder`); its tiles and cards are drawn over that blur, not Haze glass |
| Settings row focus plate | `RowGlideHost` draws large glass through `LocalBackdropHaze`; overlays without that source keep the tint alone. The glow and ring are separate draw layers |

Not surfaces, and so flat: full-screen dims and veils (scrims), dividers, tracks, bar segments, text shadows,
gradient masks and fades, focus rings and glows, the stream's video. A fill inside a glass surface stays flat too: a
blur is never nested in a blur. The companion panel's surfaces stay flat: its background is a flat opaque colour, so a
blur would draw the same colour.

Performance rules:

- A screen blurs through one shared source (the background haze, or the screen haze for the layers). A picture is
  the only other source, its own, and a home cover records itself only while it carries glass (a badge, a corner pill,
  the spinner, the focused cover's Game info chip): no extra layer per cover.
- A grid of many small surfaces is not glass one by one: the settings search's letter keys stay a flat tint, since
  one blur per key (30 to 45 of them) cost janky frames on the emulator (0.6 % to 9.8 %).
- No blur radius is animated per frame; a glass surface fades with its alpha.
- Below Android 12, in Battery Saver and with Skiko's software renderer (`liveBlurAllowed`), glass is the tint alone, made
  35 points more opaque; a TV draws `tvPlate`.

`TranslucentSurfaceTest` fails on a translucent `.background(…)` (a palette surface or scrim, an alpha below `FF`, a
`.copy(alpha = …)`) on a line without glass. Its allowlist names every exception and why; an entry that matches no
line any more fails too.
## Focus spacing

A focused element's ring, glow and lift never touch or overlap the next focusable element. The rule holds for every
focusable: covers, carousels, buttons, pills, chips, list rows, settings rows, menu items, the top navigation, filter
chips, keyboard keys and the stream menu tiles.

- The **reach** of a focus look is how far it extends past the element's edge at rest, toward a neighbour:
  the scale growth at that edge plus the ring outset plus the ring band.
  - A ring drawn inside the element's scaled layer grows with it:
    reach = (scale − 1) · size / 2 + scale · (outset + band).
  - A ring drawn around the scaled bounds does not grow with it: the overview's shared ring, the gliding rings and
    plates. For these, reach = (scale − 1) · size / 2 + outset + band.
  - The size is the longest element of the group along the axis toward the neighbour.
- Two focusable siblings are at least **2 · reach + 8** stage pixels apart. The 8 px stay clear even while the ring
  glides to the neighbour. The glow is a soft shadow and counts only through this clear space.
- **Focus air** (owner, 2026-12-15; docs/DESIGN_SYSTEM.md L11): the focused element's outer focus edge also keeps at least
  **24** stage pixels from a neighbour at rest and from its own label, in every frame of the focus motion. Where a
  label sits closer, it slides away with the focus (same timing as the grow, no overshoot). Lists whose rows share one
  gliding plate and grids of keys are exempt and keep only the 8 px.
- **The liquid border's drops** (owner, 2026-12-30; docs/DESIGN_SYSTEM.md, "Mercury"): the focus air is measured to the border
  itself. Its drops run into the air and always leave at least **12** stage pixels to a neighbour, a label or a clip
  (`FocusLook.tip`). In lists that share a plate and in grids of keys they are lower and touch nothing. No gap grows for them:
  where the room is short, the drops' share is (`FocusLook.drops`).
- **Breathing rows** (owner, 2026-12-15; docs/DESIGN_SYSTEM.md, "Breathing row"): rows and stacks of controls do not
  widen their resting gap for the focus air. They rest at their own gap, never under 24, and the gaps beside the
  focused element open while it has the focus: by `ceil(peak reach + 24 − rest)`, the reach taken at the focus
  spring's top. The row splits at the opened gaps and keeps its centre (a column its top, an end-aligned row its end).
  A gap opens in 140 ms on the ease-out, with the ring's fade-in and ahead of the grow, and closes in 420 ms on the
  ease-in-out, behind the shrink; neither overshoots. Moving the focus to the neighbour keeps the shared gap open.
- Gaps grow. Elements never shrink to make room. A layout that runs out of room scrolls, peeks less or shows one
  column fewer.
- **Dense grids** use the inner-ring variant: the letter picker of the settings search and the Full keyboard. Their
  keys do not lift and draw the ring inside the key. The reach is then zero or negative, and the existing gaps
  already hold the 8 px of clear space.
- **Rows of labelled pills** (buttons, chips) are as wide as their label, so their focus reach differs from pill to
  pill. A breathing row (`FocusRow`) opens each gap by the focused pill's own reach; its resting gap never depends on
  the label.
- **Wrapped rows** use their group's named horizontal gap vertically too, including overview tags, badges and links.
  Filter rows count their heading and focus padding as part of the physical vertical clearance; the artwork sheet
  splits one shared chip gap around each divider. Larger gaps reduce the scroll viewport, never the controls.
- In code, `ui/FocusSpacing.kt` holds the looks (`FocusLook`) and the fixed groups (`FocusGap`); `ui/Breathing.kt`
  holds the breathing rows and columns (`FocusRow`, `FocusColumn`) and the pairs of a screen that places its parts
  itself (`BreathingPair`, `FocusBreath`). A fixed group takes its gap from a named `FocusGap` or computes it with
  `FocusLook.minGap`. `FocusSpacingTest` checks every group against its look; `BreathingTest` checks the focus air of
  the breathing groups millisecond by millisecond with the app's own curves.

Examples, in stage pixels:

| Group | Element | Look | Reach | Gap |
|---|---|---|---|---|
| Home covers | 300 wide | 1.055, ring 5 out, band 5 | 18.8 | 46 |
| Overview screenshots and videos | 520 wide | 1.06, ring 6 out, band 4 | 25.6 | 60 |
| Overview similar games | 260 wide | 1.06, ring 6 out, band 4 | 17.8 | 44 |
| Stream menu tiles | 150 wide | 1.12, ring band inside the 186 box | 18 | 44 (label 24 under the tile, sliding 18 down with the focus) |
| Top navigation | 64 / 56 buttons | 1.12, no ring | 3.8 / 3.4 | 24, fixed: the pill never changes size (exempt from the focus air, owner 2026-12-16) |
| Dialog buttons → alternative, card rows | 76 / 64 high pills | 1.08, ring 4 out, band 4 | 11.7 / 11.2 | 30 / 32 at rest, opening 7 / 4 beside a focused pill |
| Dialog buttons, stream result buttons | 183 wide (Save) | 1.08, ring 4 out, band 4 | 16.0 | 24 at rest, opening 17 beside the focused pill |
| Settings rows | up to 120 high | 1.02, plate ring band 3 | 4.2 | 18 |
| Full keyboard keys | any | no lift, band 4 at 1 px inside | −1 | 6 |

## Focus row navigation

Moving one row up or down, with a controller or a keyboard, puts the focus on the first item of the new row: the
leftmost focusable whose vertical centre lies in that row's band. It never lands on the horizontally nearest item.

- Returning to the row the focus came from restores the item it left. For example, Down from the top navigation
  returns to the cover that had the focus.
- A row that scrolls sideways starts at its leftmost item on screen, not at its first item.
- The media viewer's dock: Down from the video timeline goes to Play.
- 2-D grids keep their column: the artwork picker grid, the avatar grid, the settings-search letter picker and the
  Full keyboard.
- The owner approved these four exceptions. Any other exception needs the owner's approval.
- The row is found from the item the move would reach without the rule: every item in that direction whose vertical
  centre lies within that item's height. A screen's own focus override or key handling comes first. A move never
  leaves the open dialog, menu or side layer.
- In code, `ui/RowFirst.kt` holds the rule, `ui/RowNavigation.kt` applies it to the shell, and
  `OverviewNavigator` applies it to the game overview. `RowFirstTest` and `OverviewRowFirstTest` check it.

## Section finder

Code comments cite this specification as `docs/GUI.md, "<section>"`. The table names the document that holds each
cited section.

| Cited section | Document |
|---|---|
| "Focus spacing", "Focus row navigation" | This document |
| "Android launcher identity", "First launch", "Profile avatars", "Start screen", "Home" | [gui/START_AND_HOME.md](gui/START_AND_HOME.md) |
| "Launching a game", "Streaming time" | [gui/START_AND_HOME.md](gui/START_AND_HOME.md) |
| "SteamGridDB" | [gui/ARTWORK.md](gui/ARTWORK.md) |
| "Game information and library filters" | [gui/GAME_INFO.md](gui/GAME_INFO.md) |
| "Game overview" | [gui/GAME_INFO.md](gui/GAME_INFO.md) |
| "Menus and settings", "Context menu", "Settings tabs", "Impact chips" | [gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md) |
| "Controls", "Text input", "Text that does not fit", "Keyboard and pointer", "TV remote control" | [gui/CONTROLS_AND_TEXT.md](gui/CONTROLS_AND_TEXT.md) |
| "Motion", "Toasts", "Problem report card", "Color roles" | [gui/MOTION_AND_COLORS.md](gui/MOTION_AND_COLORS.md) |
| "Stream", "Stream menu", "Stream menu preview", "Context menu preview" | [gui/STREAM_MENU.md](gui/STREAM_MENU.md) |
| "Full keyboard", "Full keyboard preview" | [gui/FULL_KEYBOARD.md](gui/FULL_KEYBOARD.md) |
| "Screen shapes", "Screen previews" | [gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md) |
| "Code map and design constraints", "Stream exits" | [gui/SHELL_ARCHITECTURE.md](gui/SHELL_ARCHITECTURE.md) |

## Verification

- The unit tests named in the documents above enforce the geometry and the logic they describe (for example
  `StreamMenuLayoutTest`, `ImeShiftTest`, `MarqueeMotionTest`, `DockGeometryTest`, `HomeCompactLayoutTest`).
- Debug builds draw every screen with fixed data and without a PC: `--es preview_screen <name>` on `ShellActivity`
  ([gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md) lists the names). The shape simulator draws them in the shape of
  another display.
- `tools/layout/sheets.sh`, `tools/layout/crashcheck.sh` and `tools/layout/sweep.sh` drive those previews through
  the screen shapes of `tools/layout/shapes.txt` on an emulator.
- Device checks that are recorded are written into the document they belong to, with the device named.

### Not verified

- A stream on any screen shape other than 16:9, and the on-screen controls touched for real on such a panel: the
  emulator cannot run a stream ([gui/SCREEN_SHAPES.md](gui/SCREEN_SHAPES.md)).
- Everything on a real dual-screen handheld ([DUAL_SCREEN.md](DUAL_SCREEN.md)).
- The GUI documents have no dated evidence sections for device checks: where a document says that something was
  measured or accepted on the Odin without a date, the date was not recorded.

## Related

- [SETTINGS.md](SETTINGS.md), [PER_APP_SETTINGS.md](PER_APP_SETTINGS.md), [STREAM_QUALITY.md](STREAM_QUALITY.md),
  [DUAL_SCREEN.md](DUAL_SCREEN.md), [EXTERNAL_DISPLAY.md](EXTERNAL_DISPLAY.md), [LAUNCH_TRANSITION.md](LAUNCH_TRANSITION.md),
  [ICONS.md](ICONS.md), [LOCALIZATION.md](LOCALIZATION.md), [HANDHELD_DEVICES.md](HANDHELD_DEVICES.md).
- Issues [#9](https://github.com/DELOS-STREAM/DELOS-android/issues/9) (screen shapes), [#20](https://github.com/DELOS-STREAM/DELOS-android/issues/20) (UI, controller and touch validation), [#85](https://github.com/DELOS-STREAM/DELOS-android/issues/85) (streaming time).
