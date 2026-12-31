# Stream and stream menu

Current Linux reconciliation (2026-12-11): the live menu is the shared Android
shell, synchronized at 3f6a6b03d. Android's current Pearl pipeline is documented
in [PEARL.md](../PEARL.md); Linux still hides unavailable output stages. Historical
SGSR/port descriptions below are not current capability acceptance. Linux
handheld controls and remaining parity boundaries are in
[settings parity](../LINUX_STREAM_SETTINGS_PARITY.md).


## Purpose

The stream menu is the in-stream menu of Delos: nine glass tiles for PC streams and eight for console streams, one more on a touchscreen,
over the lower part of the stream with pages in a popover. This document specifies the Upscaler and Bitrate pages and
the statistics panel, the layout, navigation and motion of the stream menu, and the two debug previews that draw the
context menu and the stream menu without a stream.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Upscaler page rows, Bitrate recommendation row, Link block and DELOS output rows of the statistics panel, automatic saving of the menu's changes | Codec-specific behavior and measured results: [STREAM_QUALITY.md](../STREAM_QUALITY.md), [SGSR2_VIDEO.md](../SGSR2_VIDEO.md) |
| Stream menu: dock, tiles, head, caption, gradient, popover, row focus, navigation, touch, motion | Shared durations and easings (`Motion`): [MOTION_AND_COLORS.md](MOTION_AND_COLORS.md) |
| Stream-menu entry points, delayed handlers, stream window flags, `ActiveKeyboardInput` | Delos Full keyboard: [FULL_KEYBOARD.md](FULL_KEYBOARD.md) |
| Context menu preview (debug builds) | The context menu itself and Settings: [MENUS_AND_SETTINGS.md](MENUS_AND_SETTINGS.md) |
| Stream menu preview (debug builds) | Stream exits and the `DelosStreamActivity` structure: [SHELL_ARCHITECTURE.md](SHELL_ARCHITECTURE.md) |
| | Index of the GUI documents and design principles: [GUI.md](../GUI.md) |

PlayStation streams offer **Video scale mode** on **More**, immediately before **Zoom** in **Display**:
one standard choice row (`list_video_scale_mode`), ordered **Fit**, **Fill**, **Stretch**.
Left/right steps wrap around like the other choice rows; touch uses the existing choice picker. Each change rescales the
running picture immediately and saves the same value in the PlayStation settings for the next stream.
PC streams do not show this row. The existing setting labels and per-choice help are reused.

## 1. Stream

### 1.1 Upscaling

- DELOS Pearl upscaling (with its own sharpening) and Sharpen only are implemented.
- Codec-specific behavior and measured results are documented in [STREAM_QUALITY.md](../STREAM_QUALITY.md) and
  [SGSR2_VIDEO.md](../SGSR2_VIDEO.md).
- Current quality/performance acceptance is tracked only in [#19](https://github.com/DELOS-STREAM/DELOS-android/issues/19).

### 1.2 Upscaler page

The Upscaler page of the stream menu changes a row with one press.

| Row | Content | Shown |
|---|---|---|
| **Enabled** | The on/off toggle for the upscaler and Sharpen only alike. | Always |
| **Mode** | **Pearl**, **Sharpen only**. | Always |
| **Supersampling quality** | The supersampling quality. | In the Pearl inset, while the stream matches the display |
| **Neural model** | DELOS Pearl's neural network (`PearlNet`): today only **Nacre 1.2**; future models join the list. | In the Pearl inset |
| **Sharpness** | The sharpness slider: more detail on top of DELOS Pearl's own look, or Sharpen only's strength above its 50 %. | Always |

- DELOS Pearl's own rows sit in an inset group under Mode (owner's variant D, 2026-12-14): a faint sub-card that opens
  when Mode switches to Pearl and closes in Sharpen only, on the geometry spring. Its rows rise 12 px and fade in from
  110 ms, 46 ms apart; closing, they fade out (140 ms) and the inset closes 90 ms later. The card's height follows the
  inset between the two heights `popoverCardHeight`
  gives, so its top edge carries the header, Enabled and Mode as one block with the focus plate on them, Sharpness slides
  under the bottom edge (whose fade grows with what is under it) and the help stays put. Reduced motion snaps the inset
  and only fades its rows. The focus order is Enabled, Mode, Supersampling quality, Neural model, Sharpness; a row
  fading out of the inset is no longer in it.

- The supersampling quality, mode and sharpness rows show the value just requested, not the one the renderer applied
  on its last frame. A fallback from 2× to 1× corrects the row afterwards.
- Mode, Sharpness and Neural model change live; a new neural model takes over at Pearl's next picture.
- Switching Mode to or from Sharpen only rebuilds the output stage the way the Enabled toggle does (the picture may
  flicker once), because Sharpen only draws at the stream's size.

In **Sharpen only**:

- The Supersampling quality row is hidden: nothing is scaled, so it has no meaning.
- The page is titled Upscaler.
- The Sharpness slider is the whole effect.
- The tile's status reads "On: Sharpen only" in the help.

### 1.3 Bitrate page, recommendation row

| Property | Value |
|---|---|
| Shown | PyroWave always; an ordinary codec once a link test exists |
| Position | A row above Apply |
| Text | `Recommended: 135 Mbps · drops frames at 225 Mbps` |
| Icon | Thumbs up, the glyph of every "recommended" row |
| Value | **Fill**, a scrolling label like every row |
| Refresh | Once a second, from the stream's own counters and the last link test |

- A fills the slider with the recommendation; only Apply sends it.
- The row's help says what the number rests on and, for an untested link, that testing is done in Settings before
  connecting. The host refuses probes during a stream, so there is no Test link here.
- An ordinary codec without a test shows only the slider and Apply.

### 1.4 Statistics overlay

The Overlay tile opens the **Statistics** page (owner, 2026-12-19), 860 wide: **Enabled**, **Mode** (Full / Compact) and **Size**
(a slider 80–120 % in steps of 5, like the menu's other percentage rows). Enabled and Mode switch through the same one-press cycle
every host has (`setOverlay`, `overlayPresses`), so no host needs its own switch; Mode and Size are greyed out while the statistics
are off, and Enabled turns them back on in the mode the page last showed. Size is the setting `seekbar_stats_size` (Settings → Display
→ Statistics, per game over the profile; on a console in the PlayStation settings), applied live and kept like the upscaler
(`MenuAutoSave`). The overlay is drawn on its own stage zoomed by the size (`StatsSize.scale`, `StageMetrics.zoomed`), so Full and
Compact grow as a whole, keep their place from the window's edges and cutouts, and the menu's boxes for them (`statsMenuBox`, which
decides whether they stay over the open menu and where the Screenshot button keeps clear) grow with them: at 120 % Full no longer fits
above the tallest card on the 16:9 dock and hides under the menu, like on a compact stage.

The statistics overlay cycles **Full → Compact → Off**. Over an HDR stream Compact (and the volume dial) has its plain plate without the blur: a window that blurs the video makes Android draw the video itself, and the HDR picture changes its brightness. Full keeps its configured corner, uses a translucent plate (72 %, `OVER_VIDEO_PLATE`) with no backdrop blur, and shows the total latency beside the drawn FPS in its header and the latest 42 validated presentation intervals when available (with DELOS Tide the game's own pictures, against the game's interval, held inside the chart). The total latency (#191) is measured Moonlight's way and means the same on every platform and codec: half the network round trip, the PC's processing when it reports it, and the client time, averaged per frame over the window. The client time runs from the frame complete (its last packet in: delos-common-c's `enqueueTimeUs`, or a PlayStation frame's completion) until DELOS hands the finished picture to the display, the present or swap call returning: MediaCodec's `releaseOutputBuffer` on the window (`AbFrames`), PyroWave's `vkQueuePresentKHR` or P010 transaction (`PyroWave_SubmitDecodeUnit`), and with the output stage (DELOS Pearl, Sharpen only, DELOS Tide) the stage's swap or HDR present of that picture (`DelosOutput.recordClientTime`; the stage finds the frame's complete time by its SurfaceTexture timestamp, `ReleasedFrames` or `PyroWaveRenderer.frameCompleteNs`). With interpolation the picture's own step ends it; generated frames are no samples. No display, vsync or compositor wait is added, as in Moonlight's rendering time, so it is not the delay between a button press and the changed picture. Readings a stream cannot have are left out of both views instead of showing a dash: the PC's processing time when it does not report it, the output stage, DELOS Tide, PyroWave, colour and sharpening passes when they do not run, the PlayStation's repairs and key-frame waits on a PC, and encryption when it is unknown; a Compact group left empty is dropped. Readings that are only not measured yet keep their dash. Compact is a notch that hangs from the top edge whatever the configured corner (square top corners, round bottom ones), keeps four readings pinned (drawn FPS, which reads the game's and the shown rate, "FPS 60 / 120", with DELOS Tide; ping; the total latency; frame loss), and runs every other reading in one endless row to the left at 55 stage pixels a second (moved at most 30 times a second, `STATS_ROW_FRAME_NS`: the notch lies over the running stream, which every move makes the system draw again), faded over 64 px at both ends, with its group tags (Cadence, Timing, Link, Recovery, Video, Output). A swipe moves the row either way; five seconds after it the row runs on. With reduced motion it stays still and only a swipe moves it; when everything fits, it does not run. The stream's and the stream menu's copies share the row's place (`StatsTicker`). Each Compact reading keeps the widest width it has had since Compact was turned on, its value right-aligned in it, so a value that changes length from one update to the next never moves the readings after it; when a reading does grow before the part of the row in view (or a pinned one grows), the row moves on by as much, so nothing in view jumps (`StatsTicker.slot`). Both keep 46 stage pixels plus the effective safe inset from the screen edges next to them: Full from its corner's two edges, the Compact notch from both sides only (it touches the safe top). The Full panel is 660 stage pixels wide (16 px side padding, 12 px between its columns, 8 px between a label and its reading slot) and grows with the interface scale and its Size together with its text; every label of every language fits without being cut. The Compact notch has one fixed size (64 stage pixels high, times its Size) with a 10 px backdrop blur (`STATS_COMPACT_BLUR`). Full uses fixed right-aligned JetBrains Mono value slots; Compact's readings take their own width, 8 px after the label and 32 px before the next reading; an unavailable reading is a dash, not a measured zero. While the stream menu is open, Full in the top-left corner stays in front of the menu's blur, rolled up to its header row (title and drawn FPS) so the player sees it is on: when the menu opens, the readings sink away band by band from the bottom and then the box springs up to the header; when it closes, the box springs down and the readings rise back in band by band (the menu's spring and stagger, `Motion.ROLL_STEP`, `ROLL_BOUNCE`; at once with reduced motion). The Compact notch stays too, on the same page, as its plain plate over the already blurred backdrop, wherever it touches no part of the menu (`compactStatsClearOfMenu`): it ends 110 stage pixels below the safe top, above the tallest popover card (120 from the top) and the dock's name and hints. On a compact stage, where the tallest card reaches 48 from the top, under a cutout deeper than 9 px, and at the bottom edge, where the dock is, Compact hides. The Screenshot button above the tile row keeps clear of both (see Screenshot capture). The panel never blinks while the menu's window comes and goes: the menu's window draws its own copy of it and the stream's window lets go only once that copy is on the screen. Full in any other corner hides so nothing touches the menu. Turning the overlay on mid-stream starts every measurement. The Output group's **Audio** reading shows the sound the device plays: `2.0`, `5.1` or `7.1`, followed by the localized word *spatial* while Android's spatializer renders it (`AudioReading`, updated when spatial audio is switched on or off); it is hidden while no sound plays.

On narrow stages (where the Compact strip's running row would keep less than 200 px: 1:1, Thor, Pocket Micro, Retroid Mini) the notch takes two lines, 114 px high with 40 px bottom corners: the sign and the four pins on the first, the running row across the full width on the second. The pins take short labels (FPS, Ping, Latency, Loss) only where the long ones do not fit their line: in Czech and German on every narrow handheld, in English on 1:1. The interface size never changes this: the notch is at fixed stage px; its Size does, since a larger notch has less of the stage for its row (`CompactStatsFit.kt · compactStatsFit`; prototype `build/audit-protos/stats-notch`, variant B, owner 2026-12-15).

The overlay appears only once the stream has arrived: when the launch arrival has handed over to the stream's picture (the loader is gone), never in the tunnel. It appears and goes with an animation on one clock for every view that draws it (`StatsPresence`): the Compact notch slides down out of the top edge on the popover spring (`POP_IN`, `EaseSpring`, held at its place instead of overshooting), with no outline along the top, and its readings slide in after it, fading, `ROLL_STEP` later; going, its readings go first and the notch slides back up `ROLL_STEP` later. In its own blurred window that window slides with the notch, so the blur never lies outside it. Full fades in and out on the same clock. This plays on the stream's arrival, when the Overlay tile turns it on or off or turns Full into Compact, and where it hides or comes back with the stream menu; at once with reduced motion.

While DELOS Geranos shows, the overlay keeps clear of its controls: [GERANOS.md](GERANOS.md#layouts-geranoslayout).

Network RTT warns at 60 ms and shows an error at 100 ms; frame loss warns at 1.5% and shows an error at 5%. Drawn FPS warns below 85% of the target and shows an error below 60%; the 1% low warns below 60%. Rate comparisons require a positive target. Only the readings change color.

### 1.5 Statistics panel, DELOS output rows

The DELOS output rows are shown in the full panel, for MediaCodec streams whose output goes through the upscaler or
Sharpen only. They use the same label/value style as the other rows.

| Row | Position | Example | Meaning |
|---|---|---|---|
| **Upscaling** | | | The GPU time per frame read from the frame fences (the CPU submit time until the first fence is read). |
| **Frame queue** | After Upscaling | `1.0 avg / 1 max waiting · age 0.6 / 1.9 ms · 0.0 skipped /s` | See the list below. |
| **Render latency** | Before Total latency | `6.1 / 7.9 / 9.3 ms avg/p95/max` | The time from the frame reaching the output stage to the display presenting it, over the last second. |

**Frame queue** states three values:

1. How many decoder frames were waiting when a draw started (1 = the output kept up).
2. How long the newest one had waited.
3. How many older frames per second were skipped because a newer one was ready (non-zero = the output thread cannot
   keep up with the decoder).

When the GPU already had two frames of work in flight, the Frame queue row ends with `· 30.0 GPU busy /s`: frames per
second that waited for it and were replaced by a newer one without being drawn (the GPU work per frame is longer than
the frame interval). After two seconds of that, one toast per stream and upscaler mode says "Upscaler is too heavy for
this frame rate: lower the supersampling or the frame rate". No setting changes by itself.

**Render latency**:

- It is shown only while the statistics overlay is on and the platform reports the display's present time.
- It does not include the controller, network, host or decoding, so it is not the delay between a press and the
  changed picture (see [Latency](../STREAM_QUALITY.md#latency-75)).

### 1.6 Automatic saving

- There is no save button. Every change on the Upscaler page applies live and is kept automatically as this game's own
  value (`MenuAutoSave`, `MenuSaveRule`, [PER_APP_SETTINGS.md](../PER_APP_SETTINGS.md#the-stream-menu-saves-to-the-running-app)).
- The save happens about 500 ms after the last change, or when the menu closes or the stream ends.
- A PlayStation stream has no per-game settings: the same changes, and the frame generation switch and multiplier, are
  written to the PlayStation settings (`PsPrefs`), so the next console stream starts with them. On a PC stream frame
  generation follows the same rule as the upscaler.
- Nothing is written while the menu merely opens.
- There is no toast.
- A stream without its launch identity writes the profile.

### 1.7 Volume dial

The hardware volume keys use one display-only dial in the shell and stream, including the stream menu and exit window.
It has no focus, touch or controller target. It replaces Android's volume panel and the old stream-volume toast.

| Property | Approved value |
|---|---|
| Stage placement | Centre (960, 864) on 1920 × 1080; bottom clearance 92 stage pixels |
| Dial | 248 stage pixels; 8 px compositor background blur, translucent dark gradient, circular outline |
| Ring | Radius 91, stroke 8, round ends; gold `#f6b73c`, track `#eef3fb` at 12.5% |
| Fill motion | 420 ms `EaseSpring`, retargeted from the currently drawn level; clamped arc at both endpoints |
| Centre | 42 px output glyph, 43 px Unbounded Medium percentage, 22 px Figtree Medium percent sign; no route caption |
| Output glyph | Speaker; headphones for cable/USB; headphones with a Bluetooth badge; speaker-slash when muted |
| Appearance | 280 ms fade and 620 ms 16 px rise; 240 ms exit; hides 1500 ms after the last key-down |
| Reduced motion | Immediate level changes and appearance, no spring or slide |

The shared `VolumeController` exposes 0–15 steps (0–100%, rounded). Without a USB DualSense it changes Android's media
index with flag 0, so no system panel appears. With a USB DualSense it changes only the gain of audio played by Delos,
whether the sound is kept on the device or allowed onto the controller; the haptics track and its system index are untouched.
For device audio, the reference is the last real media index recorded for that physical output before controller takeover.
For controller audio, it is the active controller media index. Gain is the amplitude ratio derived from Android's decibel curve;
attenuation uses track volume and amplification uses saturated samples. The requested index is capped at the platform maximum.

If no device reference has ever been recorded, the initial gain is neutral and the dial starts at 9/15 (60%); this is not
persisted as a measured reference. A muted reference stays silent until Volume Up, then uses index 1 as its decibel reference.
Android can still enforce hardware mute on an off-route output: software cannot guarantee matching every hardware level.
Stream PCM, interface cues and the original 48 kHz stereo 24-bit intro all use this gain. The intro follows
`AudioTrack.getTimestamp`; the existing `SOUND_SYNC_MS = -350` visual offset is unchanged.

The HUD is a small non-focusable, non-touchable window. Android 12+ background blur can sample the real SurfaceView
through the compositor; Compose does not pretend to sample that video. Blur availability depends on the OS/compositor.
Placement on shorter stages clears the hint and cutout areas without shrinking the dial.

**DELOS for Linux** (`shell-desktop` `VolumeHud.kt`, `binding/audio/VolumeController.kt`) shows the same dial for the volume
keys its window receives (X11 `XF86AudioRaiseVolume`, `XF86AudioLowerVolume`, `XF86AudioMute`, and the same keys in the HDR
stream window). It draws the dial above the shell, or as the stream's top overlay. The keys change the system output: the default
sink of PulseAudio or PipeWire, on the same 0–15 scale in percent of full. Step 0 mutes the sink and keeps its volume; any higher
step unmutes it. Volume Up at step 15 leaves a boost above 100% alone. The dial follows volume, mute and output changes made
elsewhere: Bluetooth bus, a headphone, headset or USB port. As on Android, only the keys show it. Linux has no DualSense
gain and no blur behind the glass.

Where the keys arrive on Linux:
- **KDE Plasma** (also the Steam Deck's Desktop Mode): KWin's global shortcuts take the volume keys, so in the shell KDE changes
  the volume and shows its own display. During a stream that holds the keyboard (full screen or mouse captured), DELOS's X11
  keyboard grab makes Xwayland ask KWin for its keyboard grab (KWin 5.27 or newer), which suspends the global shortcuts, so the keys
  reach DELOS and show its dial. This is read from the KWin and Xwayland sources and is not yet verified on a Deck. The HDR stream
  window does not grab the keyboard, so KDE keeps the keys there.
- **Steam's Game Mode:** gamescope always sends the volume keys to Steam, never to a game (`wlserver.cpp`), so Steam changes the
  volume and shows its own display; the DELOS dial does not appear.
- Without a PulseAudio-compatible sound server the keys stay the desktop's (in a stream, the PC's), as before.

**Known limitation:** overview trailers (Steam trailers in ExoPlayer) are outside the shared PCM gain and device-output routing.
Their audio is not automatically level-matched when a DualSense is connected. Real-device blur, routing, loudness and
intro synchronization require hardware verification; a browser prototype does not prove those behaviors.

## 2. Stream menu

### Screenshot capture

The dock has a camera pill outside the tile order: 96 px high, the tiles' glass, the camera and the label "Screenshot". It sits just
above the tile row, 52 px above the tiles (`CAMERA_GAP`), with its round right end on the last tile's right edge (a scrolling row's at
its end) and 6 px past it, so the semicircle reads as flush with the tile's straight side (`CAMERA_OPTICAL_OVERHANG`), and sinks with the dock (owner, 2026-12-05; `screenshotButtonBox`). It fades and shrinks away (the
anchored pop) while it would come within its focus ring's 10 px of anything else: an open card and its caret, the name and hints, the
focused tile's ring, or the statistics over the menu (`screenshotButtonShows`), and while a picker is open. It enters and leaves with the dock's head, takes the
app's focus ring, glow, 1.04 lift and press and fills its icon while focused. It has no hint under it (owner, 2026-11-27: A, Cross or a
tap is obvious). Up from a dock tile focuses the camera; Down returns to that tile.
A or touch captures without closing the menu (prototype `screenshot-fx` A, owner 2026-11-27):

- The pill pulses: 0.93, then 1.07, then 1 in 520 ms.
- A lens wave (the intro's Shockwave profile) runs from the camera to every corner in 1.3 s: 22 px strength fading to 0, band
  60 to 160 px wide, a 7 % light on the front. It bends the copied frame, drawn only inside the band and only where the video is,
  under the menu's gradient, blurred as much as the menu's window blurs the stream behind it, so the band never shows a sharp picture;
  it fades in when the copy arrives. Android 13 and newer.
- A bright core flashes at the camera with a 16 % veil over the screen, in over 3 % of the run, out on a cubic.
- 26 motes ride the front out (left and down), fading with the wave.
- When the PNG is written, the camera turns into a check drawn in the accent colour and the label into "Saved"; the old word rises
  out blurred while the new one rises in, for about 2 s, then both return the same way. The pill keeps its width. A failure shows
  the usual error toast instead. Reduced motion: no pulse, wave, flash or motes; the check and the word switch at once.
- The picture holds only the video, never the menu, the overlay or the toasts: a copy of the stream window's video surface, or, when
  an HDR (ten-bit) stream runs through the sharpen or upscaler stage, whose picture is a SurfaceControl layer of its own above a
  black window, that stage's newest frame read back on its GL thread at the stream's size before sharpening (`captureStage`; a PS5
  stream's screenshot failed before, owner 2026-12-05). Both are tone-mapped the same way.

PixelCopy reads only the video surface at its buffer size into an extended-range bitmap, so an HDR picture is converted
instead of written as washed-out code values; highlights above SDR white roll off softly into an 8-bit sRGB PNG in
`Pictures/DELOS`, published only after a successful save. Android's normal screenshot gesture is unchanged and captures
everything.

**Without the menu** (owner, 2026-12-30): on every stream, consoles too, a controller's **Share** (`MISC_FLAG`, `KEYCODE_MEDIA_RECORD`: an XBOX Series pad's, a Kishi's
viewfinder, a Switch pad's Capture) takes the same screenshot, once per press, and does not reach the PC or the console, whose Create or View is the pad's Select (`GameGestures.takeStreamScreenshot`, test
`ShareIsScreenshotTest`). The same effect runs over the whole stream with the camera's sound (`StreamShotOverlay`, test `StreamShotOverlayTest`): from the middle of the picture,
sharp, the motes to every side; a second press starts it again. It is a view of the stream's own window under the toasts, there only while it runs, without
a window, a surface or a blur of its own, and takes no input. A toast says "Screenshot saved" (`stream_screenshot_saved`, the Companion Screen's too). Reduced motion: only the sound and the toast; a TV: no lens, as in the menu.
The Companion Screen's Screenshot tile shows it too while the menu is closed. Nothing happens with the menu or the Full keyboard open, while the input is
blocked, before the first picture and in an input-only stream. Share stays what it was when it is recorded for the stream menu, on
DELOS Geranos (its Create) and on a PlayStation pad, which has none: its Create is Select, and over USB the bit is the mute button. Where a controller or Android keeps the button, DELOS never sees it.

### 2.1 Design

The design is "Console tiles" (prototype B, approved):

1. **Nine glass tiles on PC, eight on PlayStation**, in one row (`StreamMenuRoot`); a touchscreen adds Touch.
2. The game's name and the A / B hints above the row's left end; in a game of XBOX's cloud the hours the plan has left over the name.
3. The **complete help text** of the focused tile under the row.
4. The pages behind the tiles in a **popover above the tile that opened it**, a caret on its bottom edge pointing at
   that tile.

- While the menu is open the player looks at the menu, not at the game, so it is generous: big tiles, the whole help
  text in large type, an unhurried entrance.
- The stream is never dimmed as a whole: only a soft gradient sits behind the dock (no card behind the tiles), and a soft oval shade
  in its colour under the game's name and the hints, which stand where the gradient has only begun (`drawHeadShade`). On a lower stage the gradient starts higher (`gradientRise`),
  so the tiles' labels stand on the same dark part of it on every shape.
- The menu is drawn in the dark variant of the player's palette in both themes (`overVideoColors`), like everything over the video.
- Sizes are stage pixels (1920 × 1080, the dock bottom-aligned on it).
- The numbers of `StreamMenuLayout` are taken one for one from the CSS variables of the design prototype, which is not
  part of this repository. The prototype's `#quickmenu` / `#qmpop` show the same design.
- This section together with `StreamMenuLayout` is the specification.
- The classes that hold each part are listed in [Code map](#code-map).

### 2.2 Ownership and entry points

- `StreamMenu` owns every stream-menu entry point, including controller, touch and Back.
- The controller's **Guide/Home** button never opens the stream menu unless the player recorded it. On a **PC stream** (owner, 2026-12-30; from 1.7.2 it was
  Guide from the press, which opens no Task View where the PC emulates a DualSense or Steam takes the button): a tap is one short Guide press on release
  (Steam overlay, Game Bar; [#320](https://github.com/DELOS-STREAM/DELOS-android/issues/320)), a hold of 300 ms Windows' **Task View** without any Guide. Another button,
  a trigger or a stick used while Home is down and undecided makes it Guide from then until its release, for Steam's Guide chords: Guide goes out first, in a
  packet of its own. Only a new press, pull or push past the middle on the same controller counts, not what was held before nor a release. A Home that is recorded
  for the stream menu is Guide from the press. On a console it is the console's own button from the press. Controllers driven over USB are the same.
  `GuideTapHold`, `ControllerHandler.freshInput`, test `HomeOnAPcTest`.
- **Select + Start** pressed together always open the stream menu, on every stream and every controller (owner, 2026-12-28): press
  both in any order and let go of both; the same closes the menu. The player's own button or combination (Settings → Controls →
  **Extra stream menu button**, `ui_stream_menu_buttons`) works beside it; absent, empty (Not set) or Select + Start itself mean none
  (`StreamMenuSettings.additionalButtons`). `ButtonShortcuts` counts a press that completes both once and keeps the completing button from
  the host; the ones pressed before it get their release (test `ButtonShortcutTest`). A controller DELOS drives over USB reaches it through
  `ControllerHandler.menuShortcut`, also over the Full keyboard. `ControllerHandler.button` reads a Select or Start that arrives as another key.
- **Back is the stream's own button** (owner, 2026-12-28; before that a tap opened the menu, issue
  [#102](https://github.com/DELOS-STREAM/DELOS-android/issues/102)). It concerns the Back **key** of a handheld or a controller:
  - PC: a tap is a short Guide pulse, a hold Task View, always (owner, 2026-12-30: no setting; an earlier `checkbox_back_game_bar` in a profile is not read).
    `GuideTapHold` decides, `ControllerHandler` keeps one per button and the hold timer.
  - PlayStation and XBOX (off in releases): the PS or XBOX button itself, down with the press and up with the release.
  - A handheld whose Back is an input device of its own counts too (`ControllerHandler.isHandheldBack`); a TV's internal Back does not.
  - The Back that Android delivers as a system key (`onBackPressed`: a phone's gesture or navigation bar, a TV remote) opens the menu on every
    stream: a remote or a phone without a controller has no Select + Start.
  - While the menu, a hint or the Full keyboard is open Back closes it and sends nothing; before the first picture it cancels the launch.
  - Opening the menu, the Full keyboard and losing the focus let go of Guide, of a Back that is not decided yet and of everything else a controller holds
    (`ControllerHandler.releaseHeld`; tests `BackIsGuideTest`, `PadSequencesTest`).
- The keyboard's **Ctrl+Shift+M** opens the menu, or closes it when open, on every platform (owner, 2026-12-16;
  `settings/StreamMenuKeyboard.kt · StreamMenuKeyboard.Combo`, test `StreamMenuKeyboardTest`): the M's press, repeats and
  release never reach the PC; Ctrl and Shift, pressed before it, are released to the PC as usual. Not Ctrl+Alt: on Czech
  and other European layouts AltGr is Ctrl+Alt. Ctrl+Alt+Shift+M, the desktop's earlier shortcut, still works and is not
  named anywhere. Every text that names the shortcut takes it from `StreamMenuKeyboard.label` and its caps from
  `StreamMenuKeyboard.caps`, both from the one key-name table `ui/KeyNames.kt · KeyNames` (a Mac: Control ⌃, Option ⌥,
  Shift ⇧, Command ⌘, the label "Control-Shift-M (⌃⇧M)"; Android, Windows, Linux: Ctrl, Alt, Shift, Win, "Ctrl+Shift+M").
- There is no classic dialog fallback.
- `GameMenu` remains only as the helper that sends the key combinations of Send keys (`SpecialKeys`); it does not create a
  menu window. A `sticky` flag in an imported shortcut file has no effect: the combination is pressed once like any other.
- TV poster cache/provider paths are independent of the classic grid asset adapters, which are removed.

Three delayed actions use explicit main-Looper handlers:

| Action | Delay |
|---|---|
| Delayed shortcut releases | 25 ms |
| Pointer recapture after focus | 500 ms |
| USB attachment handling | 1000 ms |

- The stream window keeps its immersive/multi-window system-UI flags and display selection. These are compatibility
  behavior on Android 10+, not interchangeable with app-window bounds or the shell's separate modern insets
  controller.
- The custom and full on-screen keyboards resolve `ActiveKeyboardInput` for each event, not a static Activity or a
  cached session.
- The narrow target of `ActiveKeyboardInput` is weakly held, available only while connected, and owner-cleared when
  the stream Activity is destroyed. An old owner cannot clear a replacement stream.
- Accessibility focus/key forwarding and external controller window ownership keep their own paths.

### 2.3 Tiles

`StreamMenuRoot` builds these tiles in order. `BarItem` retains legacy slot names, not the visible labels.

| Position | PC | PlayStation, XBOX |
|---|---|---|
| 1 | Resume | Resume |
| 2 | Keyboard | Overlay |
| 3 | Overlay | Brightness |
| 4 | Bitrate | Upscaler (Supersampling) |
| 5 | Upscaler (Supersampling) | Frame generation |
| 6 | Frame generation | More |
| 7 | More | Disconnect |
| 8 | Disconnect | Rest mode, on an XBOX Sleep mode |
| 9 | Quit app | — |

On a device with a touchscreen (`touchControlsAvailable`) the **Touch** tile stands before More on both kinds of stream. It has an On / Off pill and opens
the page of the touch controls, [GERANOS.md](GERANOS.md).

In a stream from XBOX's cloud (`StreamMenuHost.leavingQuits`) no console goes on, so the row ends with one tile, **Quit game** with the PC's power symbol,
instead of Disconnect and Sleep mode. It ends the session at the service without a question; its help says to save first.

A [Remote Input](START_AND_HOME.md#68-remote-input) stream has Resume, Keyboard, Touch, More and Disconnect only. An open card covers its name and hints on every stage, so they fade out while it is open.

Keyboard closes the menu and toggles the [Full keyboard](FULL_KEYBOARD.md). Overlay shows its On/Off/Compact state and
opens the Statistics page (1.4). Brightness, Bitrate, Upscaler, Frame generation and More open pages. Upscaler shows its status; Frame generation shows
Off or the multiplier. Resume closes the menu. Console exits: [PS_REMOTE_PLAY.md](../PS_REMOTE_PLAY.md).

The last tile ends a console's stream without a question (`ConsoleConnection.rest`). A PlayStation gets the command as the stream ends. An XBOX
(off in releases) gets it over the internet first (`XboxCommands`): the stream is left once the service accepted it, and goes on with a toast when it did
not. "Turn off" means sleep there only while the console's power mode is Sleep; the tile's help says so.
A title from XBOX's cloud (debug builds) has no such tile: there is no console (`ConsoleConnection.restAvailable`).

| Element | Value |
|---|---|
| Tile | 150 px glass, corner 42 |
| Gap | 40 |
| Row width | PC: 9 × 150 + 8 × 40 = 1670; PlayStation: 8 × 150 + 7 × 40 = 1480 (`StreamMenuRoot`, `DockGeometry`). Ten tiles (PC with Touch) keep the width of nine: tiles, gaps and the labels' pitch are scaled by `DockGeometry.tileScale` |
| Top edge of the tiles | y 628 |
| Icon | 64, Phosphor, filled on focus |
| Label | 24 SemiBold, 24 below the tile, centred on it. One line where it keeps 28 px from its neighbours' labels; else the widest label that can wrap (between words, after a hyphen, between CJK characters) goes on two lines, until every pair keeps 28 (owner, 2026-12-15). A single word that still does not fit is set as wide as its neighbours leave it and hyphenated. The caption (and a compact dock) leaves room for the second line whenever either name of the DELOS Pearl tile needs it (`DockLabels`, `DockGeometry.labelLines`) |
| On / Off pill | 18 bold, 34 high, at the tile's top right corner (right −12, top −14) |
| Focused tile scale | 1.12 (spring, 420 ms) |
| Focused label | Gold, 8 px lower |
| Gold ring | Box 186, corner 56, 4 px, outer glow and a soft glow inside that breathes over 2.6 s |
| Other tiles while a popover is open | Dimmed to 46 % (labels 40 %) |

- The **Keyboard** tile has the plain keyboard icon (`Symbols.KEYBOARD`, the one of the Settings > Controls
  virtual-keys row). Android's system keyboard in the More page has its own text-cursor icon.
- The Keyboard tile turns accent while the keyboard is up but has **no On / Off pill**.
- Android's system keyboard is the More row Open Android keyboard.
- The other toggles (Overlay, Upscaler) have an **On / Off pill** and turn accent: accent glass and icon, accent pill.
- **Focus** scales the tile, lights its glass, adds a glow and turns the label gold.
- One **gold ring** glides under the focused tile.
- While a popover is open the ring rests on the tile that opened it.
- The focus on the dock **wraps**: Right on the last tile goes to the first, Left on the first to the last. The ring
  glides across the bar like any move. The popover's rows do not wrap.

### 2.4 Head

| Element | Value |
|---|---|
| Game's name | Unbounded 36, one line |
| **A Select** / **B Back** hints | Stacked under the name; 44 px glyphs, label 24 |
| Position | Bottom edge 46 above the tiles, at the tile row's left edge |

### 2.5 Caption

- The focused tile's name is not repeated. Its **complete help** is centered under the labels.
- The caption never grows, scrolls or runs as a marquee.
- `StreamMenuLayoutTest` checks every text the caption can show (all tiles, every upscaler status) at scales 1.0, 1.15
  and 1.3 against the characters of a line. A text that does not fit fails the test and is shortened in
  `StreamMenuHelp`.
- A different text slides up 18 px out of a 6 px blur (420 ms).
- The caption is gone while a popover is open.

| Element | Value |
|---|---|
| Type | 28 with line height 1.4 |
| Width | At most 1100 |
| Line breaks | Balanced |
| Box | Exactly three lines |

### 2.6 Gradient, scrim and glass

| Position | Black |
|---|---|
| Down to 34 % of the height | Transparent |
| 48 % | 22 % |
| 66 % | 55 % |
| 84 % | 80 % |
| Bottom edge | 90 % |

- An open popover adds a 22 % scrim.
- The stream is a separate window (a `SurfaceView`), so Compose cannot blur it. The menu's window blurs the stream
  behind it (`FLAG_BLUR_BEHIND`, `StreamMenu`), 50 stage px, on Android 12 and newer with cross-window blur enabled.
- The tiles, the Screenshot pill, the popover card and the row pickers are Liquid Glass as on the iPad
  ([DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md) G1, "Glass over the stream's video"): small clear glass for the tiles and the pill,
  large glass for the card, all in the scrim's tint, with the light edge, bezel and dark hairline; the tiles and the pill keep the
  stream tile shadow (`0 18 40 −14` .28 at rest, `0 26 56 −14` .30 focused), the card has none. The glass samples a copy of the
  picture (`StreamPictureCopy`: `PixelCopy` at 1/8 size, about 30 a second, on its own thread, only while the menu shows; nothing
  once it closes) blurred as the window blurs the stream, recorded as a glass source but never drawn (`StreamGlass.kt`), then the
  menu's gradient. The stream's own path (decoder, upscaler, presentation) is untouched.
- Where live glass cannot run (a TV, Android before 12, Battery Saver) the tiles are the prototype's tints and white gradients
  over a dark undercoat: 28 % under the tiles (`TILE_BACKING_ALPHA`), 30 % under the card (`CARD_BACKING_ALPHA`), with the
  card's shadow.

### 2.7 Popover

The popover is a glass card **above its own tile**, centered on the tile.

| Element | Value |
|---|---|
| Card glass | Large glass (`CaretCardGlass`), the scrim at the one share of surface3, an accent2 .14 sheen from the top, a 1 px white .11 rim; without live glass: tint rgba 34/44/84 at 50 %, white gradients |
| Card corner | 44 |
| Card shadow | None (G1); without live glass 0 40 90 −20 |
| Distance from the stage's left and right edges | 120 |
| Box end | 322 above the stage's bottom edge |
| **Caret** | The shared caret (60 × 24, [MENUS_AND_SETTINGS.md 3.1.1](MENUS_AND_SETTINGS.md#311-the-caret)), ONE path with the card so the glass is continuous; at the tile's center, at least 72 from the card's corners |
| Padding | 40 × 30 (24 below) |
| Header | 64: the back circle (focusable, B does the same) and the title in Unbounded 30 |
| Rows | 72 tall with 8 between them, corner 28 |
| Row icon | 32 in a 56 column |
| Row label | 24 SemiBold |
| Row values | 24 |
| Switch | 78 × 44 |
| Slider | 240 × 12 with a 32 knob |
| Choices | Between two chevrons |

| Page | Width |
|---|---|
| Brightness | 780 |
| Bitrate | 860 |
| Upscaler | 980 |
| Frame generation | 860 (`popoverWidth`) |
| More and the pages opened from it | 920 |

Margin and height:

- **One margin M = 120** (`POPOVER_MARGIN`) is the card's gap to the left, right and top edges of the stage. It is the
  gap More (the rightmost popover, 920 wide centered on its tile, its right edge at 1800) has to the right edge.
- Every page keeps its content's height up to **one shared maximum**, the space from the card's bottom (734) up to M:
  614 (`popoverMaxHeight`). Small pages stay small.
- Beyond the maximum, the rows scroll inside the card with faded edges (D-pad focus scrolls the focused row into
  view). The header and the help stay fixed.
- More and long lists of keys scroll when content exceeds the available height.
- The Upscaler page with Supersampling (601.6 tall) scrolls only where the stage is too low for it.
- The card stays clear of the Compact statistics pill at the top (bottom edge 64, `compactStatsBottom`) by 56; on a compact stage the
  pill hides instead (`compactStatsClearOfMenu`).
- The focused row's help uses `AutoScrollingHelp` in a fixed-height box. Overflow scrolls automatically and a finger
  can scroll at any time. After release it pauses and resumes; reduced motion permits touch scrolling only.
- A card pushed against the right edge keeps M there too (the top gap and the side gap are equal) and the caret still
  points at its tile: the card is clamped, the caret stays inside its corners.
- The pages opened from More (Send keys, Commands, Mouse mode) are anchored over the More tile.

Rows of the More page (approved variant B): a short list of category rows, each opening its own popover page.
Categories reuse the existing action-row chevron, controller navigation and page transition, without read-only headers.

| Stream | Section | Rows, in order |
|---|---|---|
| PC | Display | Zoom; Screen brightness |
| PC | Visuals | Ambient mode; Ambient style; Ambient opacity; Ambient blur; Remove letterboxing (where the stream can draw the fill) |
| PC | Controller | Rumble feel; Controller rumble intensity; Gyro smoothing (when available) |
| PC | Input | Mouse mode (when allowed); Touch sensitivity; Open Android keyboard; Send keys |
| PC | PC | Send clipboard; Get clipboard; Commands; Task manager |
| PlayStation | Console | Create; Microphone (when input is available) |
| PlayStation | Display | Video scale mode; Zoom |
| PlayStation | Visuals | Ambient mode; Ambient style; Ambient opacity; Ambient blur; Remove letterboxing |
| PlayStation | Controller | Rumble feel; Controller rumble intensity; Gyro aiming (when available); Gyro aiming left and right; Gyro aiming up and down (both sensitivities only while aiming is available); Gyro smoothing (when available) |
| PlayStation | Input | Touch sensitivity |
| XBOX | Console | XBOX button; Microphone (once the service took it; "Unavailable" when it did not) |

An XBOX stream has the PlayStation's other rows.

Category and row order follow Settings: Display precedes Controls, and controller/rumble/motion controls precede
mouse/touch, keyboard and clipboard controls. Console-specific actions remain first on PlayStation.

Existing row availability and one-press actions are unchanged. A category with no visible rows is hidden.
A device without a touchscreen (`FEATURE_TOUCHSCREEN`, a TV) has no Zoom or Touch sensitivity
row and no Touch tile, and a TV no Screen brightness row (its panel ignores a window's brightness); on a PC stream there the
Display category is hidden.
`moreMenuSections` supplies the category list and each sub-page's ordered rows. Focus starts on the first category
(Display on PC, Console on PlayStation), then on the category's first visible control when opened.
Back returns from a category to More with focus on that category; nested Send keys, Mouse mode, Commands and
Rumble feel pages return to their originating control within its category. Outside dismissal still closes the
whole popover and restores the More dock tile. The popover title and focused-row help remain fixed.
Open Android keyboard still closes the menu and toggles Android's keyboard.
Visuals (sparkle icon, #174) holds Ambient mode: its switch, then style (Blur / Glow), opacity (5–100 %), blur (20–100 px) and
Remove letterboxing (#289, [Stream quality](../STREAM_QUALITY.md#remove-letterboxing-289)), greyed while the switch is off. Each change applies to the running stream at once and is kept like the upscaler
(`MenuSavedSetting.AMBIENT`: the profile on a PC, the PlayStation settings on a console). While Visuals is open the stream
behind the menu shows sharp, as on the Upscaler page (`MenuPage.showsStreamSharp`). DELOS for Linux draws the fill in its own
stream window; a host whose stream cannot draw it leaves the category out (`StreamMenuHost.ambientAvailable`, on the desktop
`DesktopDecoders.ambientFill`).

Frame generation opens from its dock tile, not from More. `MoreRow.FRAME_GEN` is defined in
`StreamMenuLayout.kt`, but `StreamMenuRoot.PageRows` does not render it as a More row.

The dock leaves out the tiles the device cannot use (`DockGeometry.items`): the Upscaler tile (the Bitrate slot) where
`upscalerAvailable` is false and the Frame generation tile (the Upscaler slot) where `frameGenAvailable` is false, both on a TV.
The remaining tiles stay centred in order. On a TV the tiles' undercoat is 78 % instead of 28 % (`TILE_BACKING_ALPHA_TV`: no blur
behind them), the tiles and the ring have no shadow or glow, the gradient under the dock is drawn once into a quarter-size bitmap and scaled, a new caption slides in
without its blur, texts have a sharp 2 px shadow instead of a blurred one, and the popover card is filled in its caret shape at 94 %
(`TV_CARD_ALPHA`) with a 1 px rim, its rows not clipped and the focused row without its inset glow. Without a touchscreen the More
tile's help names only what More holds there (`stream_help_more_no_touch`).

**Gyro smoothing**:

- A 0 to 100 % slider in steps of 5, reading "0 % (off)" at 0.
- It is shown only where the Settings row is shown.
- It is dimmed with its reason in the help line while neither the external nor the built-in gyroscope is on.
- It applies at once to the running sensors.
- It is kept for this game automatically like the upscaler's settings: about 500 ms after the last change, or when the
  menu closes or the stream ends. It is saved as this game's `seekbar_gyro_smoothing` override, never the profile,
  which is changed in Settings.
- See [STREAM_QUALITY.md](../STREAM_QUALITY.md#gyro-smoothing-77).

The touch controls have their own tile and page: [GERANOS.md](GERANOS.md#in-the-stream-menu-menupagetouch).

**Rotate** is not offered: a rotation re-lays out the overlays.

### 2.8 Popover row focus

- One local `RowGlideHost` inside the rows viewport carries the focus plate between rows in 520 ms.
- A remembered painter reuses its paths, paint and stroke. No row-local focus tint/ring/shadow fades behind it.
- Keys and Commands use a capsule plate while retaining their one-row (scrolling when it does not fit) layout and
  static white 10% pill base. The base composites above the traveling tint.
- Back stays fixed outside the plate and is the first ordered target on linear pages. Held Up stops there and Down
  stops at the last row.
- The row glide leaves More entry-row restoration, B/back and immediate Left/Right choice/slider adjustment as they
  are.

| Focus plate element | Value |
|---|---|
| Fill | Accent 17% |
| Ring | 3 px inset |
| Corner | 28 |
| Shadow | Inner shadow |
| Travel between rows | 520 ms |

### 2.9 Navigation

| Input | Where | Result |
|---|---|---|
| Left/Right | Dock | Move along the tiles. |
| A | Toggle or action tile | Acts at once. |
| A | Brightness, Bitrate, Upscaler, Frame generation or More | Opens its popover and puts the focus on its first row. |
| B | Popover | Closes it and returns the focus to its tile. |
| B | Send keys, Commands, Mouse mode | Goes back to that row of More first: these pages are opened from More. |
| B | Dock | Resumes the stream. |

- The focus cannot leave the popover with the D-pad.
- The open and close buttons (Select + Start, the player's own buttons, the swipe up from the band above the edge) and the external display's input
  routing are unchanged by the menu.

**Touch**:

| Tap | Result |
|---|---|
| On a tile | A. |
| On another tile with a page while a popover is open | Morphs the popover to that page. |
| On the same tile while its popover is open | Closes it. |
| On a tile without a page while a popover is open | Nothing. |
| Outside the card and the tiles while a popover is open | Closes the popover; the menu stays open. |
| Anywhere that is not a tile or the card, with no popover open (above the dock, beside it, on its text) | Closes the menu, like Resume. Never quits or disconnects, and the tap never reaches the game. |

**Swipe up** (turned off in Settings → Controls → Stream menu): the gesture does not start at the screen's edge, where Android's gesture bar takes it. It starts in a band above the edge: the bottom 18 % of the window's height, without the strip the system keeps for its gestures (the larger of the system gesture inset and 24 dp). While DELOS Geranos shows, it starts only in the free middle of the bottom edge, and a finger of the controls never opens the menu ([GERANOS.md](GERANOS.md#touch-rules-geranostouch), rule 10); the hint and the tutorial therefore name the middle of the edge, and the hint names the Back gesture where the swipe is off (`TutorialDevice.menuSwipe`). It opens the menu once the finger has gone up by 12 % of the height and farther up than sideways. Until recognition, touches reach their normal targets, including the game and on-screen controls. Taps, holds and other drags in the band follow the selected touchscreen mode when controls are off; they do not belong to an invisible trackpad. Recognition sends `ACTION_CANCEL` to the current touch targets and consumes the remaining gesture before opening the menu. Adding a second finger before recognition leaves the whole gesture to the game or controls. While the loader is shown the swipe does nothing. `StreamMenuSwipe` defines the geometry; `StreamMenuSwipeGesture` defines the routing decision (unit tested). Real-device touch routing is not verified.

### 2.10 Motion

Every number is a `--d-*` / `--ease-*` variable of `b.html`, copied to the shared `Motion`
([MOTION_AND_COLORS.md](MOTION_AND_COLORS.md)) and `StreamMenuMotion`.

The **entrance** runs on one clock (about 1.14 s):

| Element | Motion |
|---|---|
| Tile | Rises 90 px from a 0.8 scale with the overshooting spring (620 ms), 42 ms after the one before, starting 100 ms in |
| Labels | Fade in 140 ms after their tile |
| Head | Rises 24 px from 60 ms |
| Ring | Uses the focused tile's same delay, 620 ms spring, fade, 90 px rise and 0.8 entrance scale; no separate ring entrance |
| Caption | Rises 20 px from 520 ms |

The **exit**:

| Element | Motion |
|---|---|
| Tiles | Drop 46 px to a 0.92 scale (240 ms, ease-in) |
| Everything | Fades, the last tile first (8 ms apart) |
| Window | Closes 320 ms after the exit starts |

Focus:

| Element | Motion |
|---|---|
| Tile and icon | Springs |
| Ring | Glide 560 ms with a slight overshoot (`--ease-glide`) |
| Label | Gold |

**Popover**:

| Element | Motion |
|---|---|
| Dock | Sinks 160 px over 640 ms |
| Card, opening | Grows from 0.86 around the caret's tip with the spring (560 ms) while its glass fades in over 336 ms |
| Rows, opening | Rise 18 px and fade in 46 ms apart |
| Card, closing | Shrinks back to the caret in 240 ms |

Another tile's page **morphs** the card:

| Element | Motion |
|---|---|
| x, width, caret and height | Follow their targets with a spring (stiffness 190, damping ratio .8) |
| Old rows | Rise out in 140 ms |
| New rows, the title and the help | Enter after 150 ms |

Controls:

| Element | Motion |
|---|---|
| Switch knob | Springs across |
| Choice | Its chevron nudges 7 px and its new value slides in 22 px |
| Slider knob | Grows to 1.18 when focused |
| Pill that changes | Pops in from 0.6 |

With reduced motion every transform is dropped: only fades (and colors) remain, the ring and the dock jump, the
geometry snaps.

### 2.11 Tour

The owner designed it on 2026-12-22 (prototype `build/stream-tour-proto`). It replaces the first stream menu's single
hint over the Upscaler tile.

- **What it shows:** until it is done, every opening of the menu on its main page walks the dock's tiles from left to
  right, one first-use hint at a time. The hint stands over the tile it explains, which holds the focus and is lifted
  above the scrim.
- **What a hint says:** a plain sentence about the tile, under its own label, so Supersampling and the PlayStation
  labels name themselves. Its kicker reads "TIP 3 / 9". The Upscaler step adds DELOS Pearl's verdict from the device
  benchmark.
- **Chips:** Next (Done on the last step), Back (not on the first step) and End tips. Touch and the pointer press them.
- **Keys:**
  - Right and Left move the tour and the focus.
  - B, Esc or Back ends the tour for good and does nothing else.
  - A on a tile that opens a page tries it: the hint goes, the page opens, and the next step shows when the page
    closes.
  - A on any other tile does that tile's action (Resume, Keyboard, Disconnect, Quit) and counts as read.
- **Pausing:** a menu closed during the tour pauses it at its step (`FirstUseHintStore.pause`). The next opening goes
  on there; a tour has no showings limit. A menu closed while a tried page is open counts that tile as tried.
- **Afterwards:** once the tour is done, the next return to the game shows the Guide hint once. It tells how the input
  in hand sends Guide to the PC (`guideHint`; the Deck's L4, a handheld's Back). It is never shown on a
  PlayStation or XBOX stream, whose own hint names the PS or XBOX button, and never when the stream is ending. Guide or a handheld's
  Back ends it.
- **Code:** `StreamMenuTour` (steps, keys and `TourRun`), `tourHint` / `guideHint` (`FirstUseHintTexts`),
  `StreamMenuRoot` (state, keys, `FirstUseHintLayer` with `onChip`) and `StreamHints.menuClosed` on Android and the
  desktop.
- **Tests:** `StreamMenuTourTest`, `TvGuideHintTest`.
- **Preview:** `--es preview_screen stream_menu --es preview_hint stream_menu` runs the tour from its first step,
  whatever the store says. `--es preview_screen hint --es preview_hint guide` shows the Guide hint over the game
  scene.

## 3. Context menu preview

The preview exists in debug builds. It draws the real context menu over a drawn dashboard (hero, game tiles, a PC
card), without the shell. `ContextMenuPreview` in `src/debug` implements it; `ShellActivity` hands the intent to it,
and `src/release` replaces it by a stub.

```
adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es preview_screen context_menu \
  [--es preview_state <idle|running|other|options|long|pc>]
```

The menu opens 700 ms after the start with its entrance and stays. A tap outside closes it.

| `preview_state` | What is drawn |
|---|---|
| `idle` | The game menu of a game (nothing runs). |
| `running` | The game runs (Resume, Quit app in red). |
| `other` | Another game runs. |
| `options` | The Options submenu is open (the mechanism no real menu uses yet). |
| `long` | The 12 matches of a pick list that scroll inside the card. |
| `pc` | The PC menu below its card with the caret on top. |

## 4. Stream menu preview

The preview exists in debug builds. It draws the real menu without a stream, over a sunset "game scene", with made-up
values. `FakeStreamMenuHost` in `src/debug` supplies the values; `ShellActivity` hands the intent to
`StreamMenuPreview`, which `src/release` replaces by a stub.

```
adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.ShellActivity --es preview_screen stream_menu \
  --es preview_page <main|overlay|upscaler|bitrate|brightness|more|keys|commands|mouse|rumble|frame_gen> --ei preview_focus <tile 0..8> \
  [--ei preview_upscaler_mode <0..4; 4 = Sharpen only, whose page has no Supersampling quality row>] \
  [--es preview_overlay <full|compact|off>] [--ei preview_stats_size <80..120>] \
  [--ei preview_row <row of the page to focus>] [--ez preview_ps true] [--ez preview_animate true]
```

| Extra | Type | Values | Required |
|---|---|---|---|
| `preview_screen` | `--es` | `stream_menu` | Yes |
| `preview_page` | `--es` | `main`, `overlay`, `upscaler`, `bitrate`, `brightness`, `more`, `keys`, `commands`, `mouse`, `rumble`, `frame_gen` | No; defaults to `main` |
| `preview_overlay` | `--es` | `full`, `compact`, `off`: the statistics' state on the Statistics page | No; defaults to `full` |
| `preview_stats_size` | `--ei` | `80..120`: the Statistics page's Size | No; defaults to `100` |
| `preview_focus` | `--ei` | Tile `0..8` | Yes |
| `preview_upscaler_mode` | `--ei` | `0..4`; `4` = Sharpen only, whose page has no Supersampling quality row | No |
| `preview_row` | `--ei` | Row of the page to focus | No |
| `preview_animate` | `--ez` | `true` | No |
| `preview_ps` | `--ez` | `true`: PlayStation dock and rows | No |
| `preview_xbox` | `--ez` | `true`: XBOX dock and rows | No |

- The menu starts already open at that page without its entrance.
- `--ez preview_animate true` plays the entrance, so a screenshot after about 1.4 s shows the settled result.
- No profile is needed.
- Resume or B close the menu; a tap on the scene opens it again.

## Code map

| Path or class | Role |
|---|---|
| `StreamMenuLayout` | The numbers and the pure geometry of the stream menu. |
| `Motion` | The shared durations and easings. |
| `StreamMenuMotion` | The dock's own delays. |
| `StreamMenuBar` | The dock. |
| `StreamMenuPopover` | The popover and its rows. |
| `StreamMenuRoot` | The whole menu in one composable, so a window of its own can host it. |
| `StreamMenuHost` | The stream behind the menu. |
| `StreamMenu` | Implements `StreamMenuHost` with the live `DelosStreamActivity`; owns every stream-menu entry point. |
| `StreamMenuHelp` | The help texts of the caption. |
| `RowGlideHost` | Carries the focus plate between the popover's rows. |
| `MenuAutoSave` | Keeps the menu's debounced changes; `MenuSaveRule` decides game or profile. |
| `GameMenu` | Sends the key combinations of Send keys. |
| `ActiveKeyboardInput` | The input target the Full keyboard resolves for each event. |
| `FakeStreamMenuHost` (`src/debug`) | Implements `StreamMenuHost` for the debug preview with fake state. |
| `StreamMenuPreview` | The stream menu preview; a stub in `src/release`. |
| `ContextMenuPreview` (`src/debug`) | The context menu preview; a stub in `src/release`. |
| `ShellActivity` | Hands the preview intent to `ContextMenuPreview` and `StreamMenuPreview`. |

## Verification

| Test | What it enforces |
|---|---|
| `StreamMenuLayoutTest` | Every text the caption can show (all tiles, every upscaler status) fits the characters of a line at scales 1.0, 1.15 and 1.3. |

Debug previews:

| Preview | Draws |
|---|---|
| [Context menu preview](#3-context-menu-preview) | The real context menu over a drawn dashboard. |
| [Stream menu preview](#4-stream-menu-preview) | The real stream menu over a sunset "game scene". |

### Not verified

The checks that apply to every GUI document are in [GUI.md](../GUI.md#not-verified).

## Related

- [GUI.md](../GUI.md)
- [FULL_KEYBOARD.md](FULL_KEYBOARD.md)
- [MOTION_AND_COLORS.md](MOTION_AND_COLORS.md)
- [MENUS_AND_SETTINGS.md](MENUS_AND_SETTINGS.md)
- [SHELL_ARCHITECTURE.md](SHELL_ARCHITECTURE.md)
- [STREAM_QUALITY.md](../STREAM_QUALITY.md)
- [SGSR2_VIDEO.md](../SGSR2_VIDEO.md)
- [#19](https://github.com/DELOS-STREAM/DELOS-android/issues/19)
