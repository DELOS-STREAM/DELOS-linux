# Shell performance on TVs

How the shell reaches a steady 60 fps on Android TV and Google TV devices (TVs and TV boxes), and how it is measured. Owner
decision (2026-11-30, issue [#145](https://github.com/DELOS-STREAM/DELOS-android/issues/145)): one APK; optimisations that remove
or shorten a visual apply only where `isTvDevice` is true (the leanback feature); optimisations without a visual change apply
everywhere.

| Topic | Where |
|---|---|
| TV remote keys, the look of a new TV profile | [CONTROLS_AND_TEXT.md](CONTROLS_AND_TEXT.md), "TV remote control" |
| The backdrop, its layers and the hero | [SHELL_ARCHITECTURE.md](SHELL_ARCHITECTURE.md) |

## Target hardware

Most TVs and TV boxes have four Cortex-A53/A55 cores, a Mali GPU (G31 MP2 to G57) or a PowerVR GE9215, 2–4 GB of RAM and a
32-bit userspace (`armeabi-v7a`). The test TV is a TCL Smart TV Pro (MediaTek MT9689, Mali-G52, 2.4 GB, Android 14); the floor
of the class is Amlogic S905X4 / Mali-G31 MP2. A TV's own display runs at 60 Hz for apps: higher refresh rates and VRR exist
only for its HDMI inputs. A TV box may still send 120 Hz, when its owner chose it in the box's settings (an NVIDIA Shield, #153).

## The light look

A TV box draws the interface with a small part of a phone's GPU, often on a 4K screen, and sometimes at 120 Hz, which halves the time
for a frame. So the interface has two looks (owner, 2026-12-24): the **full look**, and the **light look** of weak TV devices. They share
texts, input and behaviour; only the drawing differs. A TV's layout is the tablet's on a stage of its own
([Screen shapes](SCREEN_SHAPES.md#22-a-tvs-frame-and-smallest-text)).

| | Light look | Switch |
|---|---|---|
| Android | every Android TV and Google TV device | `TvLook.on`, `isTvDevice` |
| Apple | an Apple TV with an A12 or older (Apple TV 4K 2nd generation, Apple TV 4K, Apple TV HD) | `LightLook.on` |

Every other device, newer Apple TVs included, draws the full look. Code asks these switches and never a model name of its own.

**A new or changed effect is not finished until its light look is decided.** What a light device gets, in this order:

1. nothing, where the effect only decorates (glow, shimmer, breathing, parallax, tilt, animated background);
2. the same information without the cost: a solid plate instead of glass or blur, a fade instead of a blur or a scale, one still picture
   instead of a loop, a pre-drawn bitmap instead of a gradient drawn in every frame;
3. the full effect only when it is small on the screen, drawn once and kept, or a short one-off. "It looks fine on the Odin" is no reason.

**The check** `python3 tools/effects/check_effects.py` finds every call that costs time on each frame (blur, glass, shadow, a text's blurred
shadow, shader, offscreen layer, endless animation) and compares it with the ledger `tools/effects/effects.txt`, where each has its decision (`off`, `light`, `bounded`,
`absent`) and the reason. An effect that is new or undecided fails it, and that blocks the merge. It cannot see everything: large
gradients, clips, big pictures and work done on every focus move are for the review.

**Looking at it.** A debug build shows the light look on any device or emulator: `--ez preview_tv true` on `ShellActivity`, together with the
[screen previews](../BUILDING.md) (Apple: `-DelosLook light`). For a TV's sizes too, give the emulator a TV's window (960 × 540 dp:
`adb -s <emulator> shell wm density 320` at 1920 × 1080). An emulator with Android 10 or 11 also shows what is missing below Android 12.

**Measuring.** A change to what every screen draws (background, rows, covers, glass, menus) is measured on a real TV before a release
([Measuring](#measuring)), against 16.7 ms at the 95th percentile. A player's log shows the same for their box (`Interface frames`).

## Rules

| # | Rule | Applies |
|---|---|---|
| 1 | A static screen draws no frames. Nothing loops while nothing happens: `StillBackground` draws once, a circle runs its pulse only while it shows one. | everywhere |
| 2 | Decorative loops (the focus border's drops, bobbing chevrons, the stream menu's breathing ring, the PC dot) follow `LocalAmbientMotion`: off with the Animations setting and on a TV. A TV also has no focus sweep over the focused cover. The glow in the Ambient mode preview, the tutorial's stage and glyphs and the sad face of a failed stream stand still there too. Transitions are not affected; the Play pill's sweep stays, moved 30 times a second instead of in every frame of the display. | TV |
| 3 | No blur at all: `backdropBlur` and `glass` draw `tvPlate` (the tint laid over the theme's background color, 60–92 %), the context menu and row popups a 94 % tint (`DelosColors.menuCardTint`). No `hazeSource` records anything (the artwork grid, the picture viewer and the tutorial did for a while), covers have no blur under their badges, a trailer's still stays sharp, and the stream menu is not drawn a second time under its hint. Scroll edges keep the plain fade without the edge dissolve (`ui/EdgeDissolve.kt`). | TV |
| 4 | No full-screen offscreen layer redrawn during motion and no blurred shadow: the library row has no edge fade (`anchorRowFade`); `TvLook.on` turns off every `setShadowLayer` glow and box shadow (`drawBoxShadow`, focus glows, row plates); game info fades only the two strips at its page's edges (`pageEdgeFade`, the look of the mask without a copy of the screen), and has no `dropShadow`, no glow blur (`BlurredRoundRect`, `FlightRing`), no deep blur layer, neither drawn nor rendered, and no scroll depth in its backdrop. Texts on artwork have a sharp shadow close under them (`textShadow`), no blurred one. | TV |
| 5 | Every full-screen pass counts. Full-screen gradients are drawn once and reused: the still base and game info's shades from a quarter-size bitmap (`smallBaked`), and the fade and the vignette over a game background from small bitmaps too; the pattern is a kept texture (rule 6). The shell's backdrop records into an offscreen texture (`backdropMirrorSource`), redrawn only when it changes, and game info does not draw its copy a second time. | TV |
| 6 | The look is the user's, as on an Apple TV (owner, 2026-12-24): theme, DELOS background, app background with its blur and opacity, animations. Settings leaves out only Material You, the edge blur and the Auto theme (a TV has no system mode to follow; [SETTINGS.md](../SETTINGS.md)). Whatever is chosen is one still picture, no frame loop. Its pattern is drawn once in code colours into a texture (`TvPatternBackground`; what has edges as sharp as the screen, soft clouds alone smaller: at half size Silk looked pixelated on 55 inches; owner, 2026-12-24) and a colour matrix gives it the game's or the palette's colours: redrawn for each game, Bokeh took the TCL's GPU 672 ms and Nebula 408, now 27. Tide and Silk are such patterns too (Silk two, for its two shades); in the light theme they, and Aurora always, are drawn for each game (Aurora smaller), 420 ms after the focus came to rest on it (`TvCanvasBackground`). The game background does not tilt and switches without a cross-fade 140 ms after the focus, only once its blurred picture is ready; that blur runs during the 140 ms, and the neighbours' pictures are decoded and blurred ahead. A modifier that bakes a bitmap (`smallBaked`) is kept with `remember`: made anew it bakes again, on the CPU, at every move. | TV |
| 7 | Artwork is decoded, blurred and analysed on `ArtDecode.dispatcher` (half the cores, background priority); the focused game's background on `ArtDecode.hero` (one thread, normal priority), so it does not queue behind the covers. While the new picture decodes, the previous background stays. | everywhere |
| 8 | A focus move recomposes only the two covers whose focus changed (each reads the focused index through `derivedStateOf`); the library's info block follows one frame later, in a composable of its own (`FocusedGameInfo`). The hint's lift (`HintLifts.has`) is read through `derivedStateOf`: read directly, every move recomposed the whole library again. | everywhere |
| 9 | No battery indicator where the battery broadcast says there is no battery (`EXTRA_PRESENT` false). | everywhere |
| 10 | One loader (`TvLoader`, prototype A): a PC's library loading, a wake and a game's launch show a solid darker shade of the palette's background, a 220 px circle with the PC, console or game glyph and one accent arc orbiting inside it, and the title, status and stream parameters. The intro is its end state faded in from black. | TV |
| 11 | The upscaler (DELOS Pearl) and frame generation are hidden in Settings, per-game settings and the stream menu. | TV |
| 12 | Every key press reports a late frame to an ADPF hint session for the main and render threads (`InputBoost`), and each frame reports its CPU time; it asks for higher clocks before a move's first frame. | everywhere (Android 12+) |
| 13 | Artwork is still: SteamGridDB is asked for static covers, wide covers and backgrounds only (the artwork screen has no Animated filter), and an animated image chosen before shows its first frame (`ArtFilterRules.hasType`, `ArtworkStore.animatedFile`). | TV |
| 14 | Nothing animates inside the backdrop's cached texture: the game background shows and hides at once, the contour colours change at once, screens switch without a cross-fade and nothing enters staggered (`EntranceStagger`); each re-rendered the texture or two full-screen layers in every frame. Menus and the side menu keep their fades: a fading layer is cached and only re-composited. | TV |
| 15 | Plates and tags are drawn in their shape without a clip (game info's panels and tags, the context menu card; panels, dialogs and the side menu's box through `glassPanel`; the settings rows): a rounded or path clip made the Mali GPU mask every element drawn inside. The window's own background is dropped after the first frame. | TV (window background: everywhere) |
| 16 | A focus change reports the element's look from the focus callback (`focusEffects`), so a cover recomposes once, in the frame of the move. | everywhere |
| 17 | The stream menu draws its gradient once into a quarter-size bitmap, its tiles have a 78 % undercoat and no shadow or glow pictures (empty on a TV, yet blended in every frame: dock moves took GPU 14 ms and 19 of 120 frames late, without them 6.7 ms and 9), a new caption slides in without a blur, its texts have a sharp shadow and no blurred one, and the popover card is filled in its shape (94 %, outline kept) with its rows unclipped and no inset glow: the clip to the caret path made the More page run 56 of 78 frames late, 11 of 120 without it. The PlayStation background is still (gradient, glows and its two lines, no dust) and replaces the PC one at once: its 700 ms fade inside the backdrop texture made a tab switch run 73 of 79 frames late, 4 of 45 without it; moving lines drawn in a layer of their own still cost 13 ms of GPU per step and were left out (owner, 2026-11-30). The menu stays its own window: with it open the TV composes the stream's two UI layers on the GPU (`CLIENT` in `dumpsys SurfaceFlinger`). | TV |
| 18 | A MediaTek decoder is asked for the stream's own frame rate as its operating rate, not the maximum: at the maximum a TV's 4K decoder refused every low-latency format. The configuration tries end after the last option set. | everywhere (MediaTek) |
| 19 | No GPU benchmark on a TV, neither at start nor when Settings, a game's settings or the PlayStation settings open (`rememberGpuFit`): a TV offers neither DELOS Pearl nor DELOS Tide, and the benchmark's 4K pictures took over 400 MB of GPU memory within seconds, which stalled Settings and restarted a TV with 2.4 GB of memory. | TV |
| 20 | Home's title and info row change in place: the same nodes show the next game and fade in over 280 ms (`Motion.titleEntrance`), without the old content beside them on its way out, the badges' glide and the title's 800 ms slide, which kept every frame of a focus move busy. A run of steps under 200 ms apart (a held key) shows the last game only, 120 ms after it stops (`Motion.infoHold`). The settings' help follows the focus one frame later, and nothing is published for a companion screen a TV does not have. The description and the right column of the tablet layout wait until the row has glided (`rememberSettledDetails`, 260 ms), take the game in the same nodes, a frame each, and fade in; the description's place keeps its height. | TV |
| 21 | An animated value is read where it is drawn, never in the composition: an icon's colour and fill (`Symbol` with a `ColorProducer`), a marquee's edge fades (`MarqueeContent`). Read in the composition, each recomposed its row, tab or menu item in every frame of a focus change, and a scrolling text its content for as long as it scrolled. | everywhere |
| 22 | Nothing is composed only to be measured and thrown away: the streaming time's shorter forms exist only once the longer one does not fit (`PlaytimeFit.pick`). | everywhere |
| 23 | A list's edge fade draws its mask over the two faded ends alone (`maskParts`), not over the whole list. | everywhere |
| 24 | A text or row that is too long scrolls once and rests at its start (`MarqueeContent`); it scrolls again for another game or when it is focused again. An endless scroll of Home's badges drew the whole screen 40 frames a second at rest, under an open menu too (Android 10 emulator, 2026-12-24). | TV |
| 25 | A held direction steps every 150 ms (`HoldPace.STEP_MS`; owner, 2026-12-24), not at the system's 50 ms: twenty covers a second are more than anybody reads and more than a TV lays out. Single presses are never dropped; a held Left or Right on a slider keeps the system's pace, as does the cursor of a text field. | everywhere |
| 26 | While a direction is held (`HoldPace.holding`), nothing is looked up, decoded, blurred or laid out for the games passed: Home shows quiet bars (`heldBlocks`) in place of the logo, the info row, the description and the ratings, and the released game enters. What waits for a rested focus asks `holding`, never a time: a wait shorter than the pace runs out at every step. | everywhere |
| 27 | A settings list lays out its rows over several frames (`stagedRows`): the first row in the first frame, one more in each, as they enter one after the other anyway. All at once, a tab held the Thor for 80 to 90 ms. A list opened further down (from the search) starts with that row and the screen under it; a TV starts with the rows down to the focused one and lays out what lies under its first screen after it has come in. A settings screen starts with the device facts it read last (`SettingsCapabilities.last`), not twice. Each row reads for itself whether it is there (`StagedRow`): read by the list, every new row composed all before it again. The selected tab is read by the header, the turn and the focus alone (`rememberTabTurn`, `HeaderScope`), so a press does not compose the old content once more on its way out. | everywhere |
| 28 | What is soft, slow and as large as the screen shares one clock of about 30 frames a second while the interface rests (`EffectPace.slow`, `slowAtRest`): the PlayStation's dust, XBOX's wave, the change of the game over the wave, and on those two sides the charging battery. Each alone at 60 had the whole page and every glass on it drawn twice as often. The PC's side stays at 60: its own background draws at that. While the interface moves they take their own steps again: with shared ones the GPU's clock fell between them and a fast scroll lost frames. | everywhere |
| 28a | The animated background under a game background changes about 30 times a second. On DELOS for Linux, where every frame asked for draws the whole window, it asks for those frames alone on a 60 Hz display (`EffectScene.slower`, `EffectSceneCountTest`): 30 of 60 in place of 60 where nothing else moves. With the game background's tilt on, which moves in every one of the 60, the window is drawn 60 times all the same. | everywhere |
| 29 | A page with much on it composes its parts in a frame each at its first opening (`CloudDashboard`, `PARTS`), in the order in which they enter. | everywhere |
| 30 | The liquid focus border (`ui/FocusWave.kt`; owner, 2026-12-30) is one mesh of up to about 10,000 vertices without a blur, a shader or an offscreen layer, its buffers shared by all borders. It has one clock in the effects' shared frames, which runs only while a border is drawn and stops a few frames after the last. A border draws in a layer of its own, so a frame of it draws neither its element nor a glow again. It stands still under another level, over a running stream, with reduced motion and in Battery Saver. | off on a TV |
| 31 | One blur per open window: the scrim under it only dims (`WindowDim`), the window's own glass blurs. Until 2026-12-30 the scrim blurred the whole screen a second time, in every frame the background moved. | everywhere with live glass |
| 32 | Compose builds and compares its whole semantics tree for accessibility only while a service follows what stands on the screen (`QuietAccessibility`): touch exploration is on, or a service that may read windows asks for an event of a view or its content. A launcher or game assistant that only watches which app is in front asks for none. A service that connects or changes what it asks for while DELOS is in front is heard at once (Android 13 and later; before, when its setting changes). On the Thor such a service took a quarter of the main thread while the library moved. Both displays' windows do this. | everywhere |

Two rules apply everywhere: a blurred shadow is blurred once per shape, size and shadow and only tinted while drawing (`GlowMasks` in
`ui/Focus.kt`; DELOS for Linux's shadow painter blurred the focused cover's glow again, in software, on every draw, a sixth of its UI
thread while scrolling the library), and a bitmap that no longer changes is marked finished (`ImageBitmap.finished()`), so Linux draws
it from one texture instead of copying and uploading it at every draw. A screen that builds its rows from every setting reads the focused
row only in the parts that show it (`FocusedRow` in Settings): a focus move recomposed the whole Settings screen, every row of the tab and
the list of every setting (7 ms a move on the Odin).

## Pictures and two displays on phones and handhelds

- **A picture that is only drawn is a hardware bitmap** (`decodeImageFile(upload = true)`, `forDrawing`): it lives in graphics memory once. A
  bitmap in the heap is copied there for drawing and counts to the renderer's texture budget. Two game backgrounds fading into each other
  filled it, so the covers on the screen were copied again on every frame after each single step (#329). Code that reads pixels copies the
  bitmap back first (`HeroDraw`, `scaledPixels`).
- **A picture drawn at less than half its size is halved first** ([Small picture](../DESIGN_SYSTEM.md#small-picture)). A
  library tile's two pictures (the whole cover for the menu, the overview and the launch, and the one the row draws) come from one decode and
  show together, so the row waits no longer and draws fewer pixels.
- **An animation on the second display costs the first one's frames.** One main thread and one render thread draw both windows. A game that
  follows a game therefore does not turn the companion's page: its texts arrive in the page that stands, at the effects' pace
  (`CompanionArrive`). A delay is no answer: it moves the same frames to the background's fade, and the lower display feels slow.
- **Effects draw at about 60, movement at the display's rate** (owner, 2026-12-25, on every device). What the player moves (rows, focus,
  menus, screens, drags) and every transition that belongs to it runs at the display's own rate. What loops for decoration (the game
  background's tilt, the animated background, pulses, bobbing glyphs) goes through `EffectPace`: at most about 60 a second, always whole
  steps of the display's frames (60 of 120 Hz, 72 of 144, 55 of 165, 45 of 90). At rest all effects share their frames, so every second
  frame is free. For a second after an input each keeps its own steps: with everything in every second frame the Thor lost 4 frames a step
  instead of 1. A new looping effect uses `rememberEffectLoop`, or runs its loop in `inEffectFrames`.
  Compose for Desktop draws the whole window in every frame anything asked for, so on Linux the effects also sleep between their steps
  (`EffectScene`): with only effects moving, 30 of 60 frames at 120 Hz are drawn instead of all 60, and all of them while the interface moves.
- **Nebula and Bokeh are drawn at half the size** (`SMALL_CANVAS`), on every device but a TV, which has its own drawing. GPU work at rest on
  the Odin's PC choice, busy share times clock (MHz): Nebula 187 and Bokeh 212 at full size, 70 and 77 at half; the other eight 51 to 73.
  On Linux a Compose layer is replayed at the screen's pixels, so its size saves nothing there; the desktop's `BackgroundShaders` runs these
  two shaders at half the size itself (Skia on the CPU, 1920 × 1080: Nebula 1522 to 407 ms, Bokeh 1966 to 516; at most 7 of 255 levels apart).
- **Judge smoothness on the `bench` build** (`tools/perf/install-bench.sh`), by the frames the display showed. The debug build is not compiled
  ahead: on the Odin one step lost 4.6 frames there and 0.3 to 0.7 at release speed.

| One D-pad step in the library, 120 Hz, frames missing in the first 400 ms, per step (SurfaceFlinger's present times, 2026-12-25) | debug build | release speed |
|---|---|---|
| AYN Odin 2 Portal Max, before / after | 4.6 / not measured | not measured / 0.7 |
| AYN Thor, before | 22 | not measured |
| AYN Thor, the companion's page turns | not measured | 3.2 to 3.5 |
| AYN Thor, the next game's texts arrive (as it is now) | not measured | 0.5 to 0.8 |
| AYN Thor, 2027-01-02, Android's game mode capping DELOS at 60 / without the cap | not measured | 21 to 23 / 0.2 to 1.3 |

## Measuring

- **Build**: `tools/perf/install-bench.sh <serial> [abi]` builds the `bench` build (release speed: R8, not debuggable;
  profileable), signs it with the local debug key and installs it over the debug app, which keeps its pairings and settings.
  The debug build is interpreted and several times slower; never judge frame times on it. `-Pdelos.readableProfile` as the third
  argument keeps names and turns R8 optimisation off, for attributing a simpleperf profile (slower than release).
- **Frames**: `adb shell dumpsys gfxinfo <package> framestats` after a scripted scenario. Report the frame interval
  (`IntendedVsync` to the next frame's; 16.7 ms is 60 fps) and the phases: composition (`AnimationStart` to
  `PerformTraversalsStart`), recording (`DrawStart` to `SyncQueued`), command issue and GPU completion (`SwapBuffers` to
  `GpuCompleted`).
- **Profile**: simpleperf `app_profiler.py -p <package> -r "-e cpu-clock -f 2000 -g --duration 8"`, then
  `report_sample.py` and an inclusive count per method for the main thread and the background threads.
- **A player's TV**: the diagnostic log has a line `Interface frames: …` each time the interface stops (`ShellFrames`, TVs only): the
  display's rate, the median and 95 % frame time and the share of frames over one refresh. A box set to 120 Hz has 8.3 ms per frame.
- **Compiled state**: a sideloaded APK runs `run-from-apk` or `verify` (interpreted and JIT) until background dexopt compiles it
  from the profile the app gathered while it ran (`speed-profile`, during the TV's idle maintenance, typically the first night).
  Measure that state: use the app once (library, game info, menus), then `adb shell cmd package compile -m speed-profile -f
  <package>`. Uncompiled, a move's first frame composed for 25–28 ms; compiled, for 8–12 ms. A packaged baseline profile was tried
  and not kept: ProfileInstaller only writes it, the compilation waits for the same maintenance, and the profile did not match the
  shrunk code.
- **`adb install` hides the compiled state**: it installs incrementally, onto a file system that keeps no compiled code. `cmd package compile` then
  says "Success" and the app still runs uncompiled (`dumpsys package <package> | grep status=` says `run-from-apk`). Install with
  `adb install --no-incremental`; the status is `verify` as after an update, and `speed-profile` once compiled from a used app's profile.
- **Composition on screen**: `dumpsys SurfaceFlinger` shows the shell's layer composed by the display hardware (`DEVICE`), which
  scales 1920×1080 to the 4K panel; the GPU time in the frame stats is the app's own.
- **A handheld with its lid closed** sends its panels to sleep again. `scrcpy --new-display=1080x1920/<its dpi> --no-power-on --no-control
  --capture-orientation=@90 --record=<file>` gives it a display of its own on the real GPU while the panels stay dark; start the shell with `am start --display <id> … --ez
  com.limelight.shell.PLACED true` and send every `input` with `-d <id>`. That display takes 60 frames a second and the GPU stays at its lowest clocks, so it
  compares two builds and says nothing of lost frames at 120 Hz. DELOS lowers the profile's frame rate to what that display shows: save the
  app's data before, and put the value back.
- **Check Android's game mode first.** `dumpsys display | grep mFrameRateOverrides` names a user ID with 60 when the system caps the app, and
  `device_config get game_overlay <package>` shows an entry for it. A capped app draws every second frame at 120 Hz however fast it is.
  DELOS opts out of the cap (`game_mode_config.xml`); an entry on the device applied all the same.
- **`gfxinfo` adds up both windows of a dual-display handheld**, so its share of janky frames does not compare with a device with one display. Use
  SurfaceFlinger's present times of the main window (`dumpsys SurfaceFlinger --latency <layer>`).
- **Input**: drive scenarios with key events only. A tap switches the shell to pointer input, after which D-pad keys move nothing
  (game info did not scroll). Close the TV's own screensaver with Back before a run.

## Measured

TCL Smart TV Pro, library with SteamGridDB artwork, eight focus moves to the right 0.45 s apart, bench build, frame interval p50:

| State | Interval | GPU after swap |
|---|---|---|
| 1.5.0 release (gfxinfo) | about 350 ms | - |
| glass blur under every pill | 50 ms | 70 ms |
| no glass blur, no edge fade, no cover glass | 50 ms | 70 ms |
| no game background | 16.7 ms | 34 ms |
| game background changes only on a rested focus | **16.7 ms** | 20 ms |

The cost left at 50 ms was the game background's 900 ms cross-fade: with moves 0.45 s apart it never ended, and two full-screen
pictures were blended on every frame. The game background now switches without one.

Every screen after rules 3–16, the same scenario, compiled (`speed-profile`): interval p50 / p90, frames slower than 16.7 ms, GPU p50:

| Screen | Before | After |
|---|---|---|
| a PC's library loading | 50 / 67 ms, GPU 74 | **16.7 / 16.7** ms, 9 of 120, GPU 15 |
| library moves | 50 / 67 ms, GPU 70 | **16.7 / 16.7** ms, 0 of 120, GPU 18 |
| library → settings | – | **16.7** / 33 ms, 4 of 38, GPU 15 |
| opening game info | 100 ms, GPU 177 | **16.7 / 16.7** ms, 3 of 103, GPU 18 |
| scrolling game info | 67 / 83 ms, GPU 113 | **16.7** / 33 ms, 12 of 120, GPU 17 |
| context menu, opening | 50 / 83 ms, GPU 83 | **16.7** / 33 ms, 7 of 46, GPU 22 |
| side menu, opening | 50 / 83 ms, GPU 83 | **16.7** / 33 ms, 5 of 33, GPU 23 |

The baked gradients took the library's GPU time from 70 ms to 32 ms, the backdrop texture from 21 ms to 9 ms; game info without
its second copy of the backdrop from 20.5 ms to 16.3 ms; no animation inside the backdrop texture took the library's slow frames
from 7 to 0–1 and opening settings from 18 to 4. A palette change costs one hitch of about 0.2 s (the whole interface recomposes and
the contour shader renders once at 1920×1080). Tried and not kept: hardware-bitmap covers (more slow frames), menus without fades
(more slow frames), a constant ADPF "keep warm" (no effect).

1.7.3 on the same TV (bench build, compiled, 64 games; frames later than one refresh):

| Scenario | Before | After |
|---|---|---|
| library, a direction held | 16–19 % | **2–3 %** |
| library, moves 0.45 s apart (Contour) | 6 % | 4–5 % |
| the same with Bokeh / Nebula / Silk | 11 / 10 / 14 % | 3 / 4 / 7 % |
| opening Settings, longest frame | 260–430 ms | 165–210 ms |
| the row's momentum against a 200 ms step | 6 % (step) | 6 % (momentum) |
| the full layout every TV has now, moves / held | 10 % / 6 % | 4 % / **1 %** |
| the released build's frame and Apple TV's margins: held / moves / fast presses | not measured | **1.3 %** / 4.4 % / 7.7 % |

A key is held for real with `uinput` (a virtual remote): `input keyevent` never repeats.

The cloud library on an AYN Odin (120 Hz, bench build, not compiled, the charging display held still; frame time by `gfxinfo`, 12 steps 0.12 s
apart; edge dissolve on in "after" alone, one run each):

| Scenario | Before | After |
|---|---|---|
| at rest, 10 s: frames, GPU work | 630, 135 MHz | **314, 81 MHz** |
| at rest after the walk: GPU work | 78 MHz | **52 MHz** |
| down fast, second pass: p95, over 17 / 33 ms | 21 ms, 45 / 0 | 20 ms, 39 / 0 |
| up fast: p95, over 17 / 33 ms | 22 ms, 45 / 3 | **18 ms, 29 / 0** |
| right in a row: p95, over 17 ms | 18 ms, 40 | 16 ms, 20 |
| memory after the walk (PSS) | 468 MB | **306 MB** |

Both ran uncompiled, below what a player has. The later page (head without boxes, covers a row as one zooming sheet) installed as an update
installs it, used once and compiled (`speed-profile`), two runs each, p95 / frames over 33 ms:

| Scenario | Edge dissolve on | off |
|---|---|---|
| down fast, first pass | 18, 18 ms / 2, 0 | 17, 16 ms / 0, 0 |
| down fast, second pass | 17, 17 ms / 0, 0 | 15, 16 ms / 0, 0 |
| up fast, four passes | 17 ms / 0 | 17 to 18 ms / 0 |
| L2 / R2, 6 to 4 a row and back, at the top / deep | 16 / 17 ms, 0 | 15 / 15 ms, 0 |
| opening | 19, 19 ms / 4, 5 | 24, 22 ms / 2, 3 |
| game info, opening | 18, 17 ms / 5, 5 | 21, 18 ms / 3, 4 |

With the library's own background (the start tab's wave and one small bitmap over it; dissolve on, compiled, two runs): down fast 17 ms / 0 in
all four passes, up fast 16 ms / 0, L2 / R2 at the top 18 ms / 0 and deep 17, 18 ms / 3, 3, opening 29, 27 ms / 3, 2 (15 and 18 frames over 17 ms
instead of 39 and 42), game info 17 ms / 1, 0. At rest it costs the GPU 43 MHz of work.

With the background before that the page cost the GPU 49 MHz at rest, the start side 40. In the opening and in game info the late frames wait for the GPU, which draws two
whole pages over each other while they fade; composing takes 13 ms at most.

In the first table, the glass is most of what is left: without it the same scroll had p95 15 ms and no frame over 33 ms. Tried and not kept: the edge fade as two
strips (slower than the mask), glass at half the resolution (a little faster, another look).

AYN Thor, the owner's look (Edge blur Strong, app background with blur 5, Contour, the game's colours), release speed (`speed`), on a display of its own
(see [Measuring](#measuring)), old and new by turns in one build, 2027-01-02. The main thread's work per frame is without its wait for the render thread; one trace
each. The GPU's is its busy share times its clock, the median of three runs:

| Scenario | Work per frame, p95 / longest, before | after | Main thread, ms a second | GPU, MHz |
|---|---|---|---|---|
| library, flings | 6.0 / 11.3 ms | 4.3 / 12.1 ms | 323 → **230** | 96 → 90 |
| library, a slow finger | 6.7 / 7.3 ms | 4.6 / 7.9 ms | 322 → **235** | 96 → 90 |
| library, D-pad 0.45 s apart | 7.7 / 19.1 ms | 8.4 / 16.9 ms | 529 → **335** | 123 → 112 |
| Settings, flings | 6.3 / 8.0 ms | 3.2 / 6.1 ms | 216 → **141** | 122 → 116 |
| Settings, D-pad | 7.4 / 10.8 ms | 6.8 / 10.5 ms | 518 → **287** | 139 → 129 |
| Settings, L1 / R1 | 10.1 / **103** ms | 16.2 / **42** ms | 524 → 490 | 114 → 115 |
| Settings, opening and closing | 8.5 / **90** ms | 11.8 / **48** ms | 362 → 319 | 133 → 119 |
| start screen, L1 / R1 | 9.6 / 37.8 ms | 10.0 / 38.2 ms | 370 → 307 | 87 → 87 |

Rows laid out one a frame make more frames of 8 to 16 ms in place of the long one. The edge blur was measured with 16 taps a side; since
`EdgeDissolve.TAPS` 24, each over two pixels, every pixel counts again (at most 49 samples a pixel and pass, 97 before, 33 measured); its cost on the Odin is in the next table. What is left of a tab's first frame is mostly taking the old rows down (14 ms).

AYN Odin 2 Portal Max, 120 Hz, the owner's look, bench build compiled with `speed`, the library with 64 games, Edge blur Strong against Off with the 24 taps
(`gfxinfo`, lowest to highest of three runs, 2027-01-02). Settings were not measured:

| Scenario | Janky frames, Strong | Off | GPU p95, Strong | Off |
|---|---|---|---|---|
| D-pad, 0.4 s apart | 1.2 to 1.7 % | 0.8 to 1.3 % | 10 ms | 9 ms |
| D-pad, without a pause | 2.2 to 4.9 % | 1.8 to 2.8 % | 11 ms | 9 ms |
| flings | 1.8 to 2.0 % | 0.4 to 0.9 % | 11 to 12 ms | 8 to 10 ms |

DELOS for Linux on a Steam Deck (1280 × 800, 90 Hz, Game Mode), Settings, L1 / R1, 4 to the right and 4 back 0.44 s apart, 2027-01-02: refreshes without a
frame of the interface's own clock from the first press to the last, old and new by turns, two starts each (the code is compiled while it runs, so the first passes are slower):

| Pass after the start | Missed, before | after | Longest frame, before | after |
|---|---|---|---|---|
| first | 37, 36 % | **18, 22 %** | 60, 67 ms | 35, 43 ms |
| second | 20, 20 % | **4, 6 %** | 46, 49 ms | 28, 30 ms |
| third | 11, 12 % | **3, 2 %** | 36, 37 ms | 25, 25 ms |
| fourth to sixth | 5 to 11 % | **1 to 3 %** | 76, 70 ms | 28, 25 ms |
| presses 1.2 s apart, after those | 2, 2 % | **0.3, 0.2 %** | 28, 40 ms | 18, 17 ms |

Part of the longest frames was no tab at all: Skiko asks for a full garbage collection every 30 s while it draws, which held everything for 46 to 68 ms. It runs beside the
interface now (`-XX:+ExplicitGCInvokesConcurrent` in both launchers): 10 and 12 ms in the two longest.

DELOS for Linux on a Steam Deck (1280 × 800, 90 Hz, Game Mode), Settings, L1 / R1, 4 to the right and 4 back 0.44 s apart, 2027-01-02: refreshes without a
frame of the interface's own clock from the first press to the last, old and new by turns, two starts each (the code is compiled while it runs, so the first passes are slower):

| Pass after the start | Missed, before | after | Longest frame, before | after |
|---|---|---|---|---|
| first | 37, 36 % | **18, 22 %** | 60, 67 ms | 35, 43 ms |
| second | 20, 20 % | **4, 6 %** | 46, 49 ms | 28, 30 ms |
| third | 11, 12 % | **3, 2 %** | 36, 37 ms | 25, 25 ms |
| fourth to sixth | 5 to 11 % | **1 to 3 %** | 76, 70 ms | 28, 25 ms |
| presses 1.2 s apart, after those | 2, 2 % | **0.3, 0.2 %** | 28, 40 ms | 18, 17 ms |

Part of the longest frames was no tab at all: Skiko asks for a full garbage collection every 30 s while it draws, which held everything for 46 to 68 ms. It runs beside the
interface now (`-XX:+ExplicitGCInvokesConcurrent` in both launchers): 10 and 12 ms in the two longest.

## Unverified

- The floor of the class (Mali-G31 MP2, PowerVR GE9215): not measured.
- A game's launch: not measured on a TV. The intro (its fade from black) ran at 16.7 ms p50 with 7 of 60 frames late.
