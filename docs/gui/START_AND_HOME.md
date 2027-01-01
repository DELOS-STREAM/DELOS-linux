# Start, home and launch

## Purpose

This document specifies what the user sees from the Android launcher icon to the first frame of a stream: the launcher
identity, the first launch, the profile avatars, the start screen, the home screen, the launch loader and the streaming
time that the home screen shows for each app.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Android launcher identity and the TV home screen row | Design principles and the index of the GUI documents: [GUI.md](../GUI.md) |
| First launch and profile avatars | SteamGridDB covers, logos and hero backgrounds: [ARTWORK.md](ARTWORK.md) |
| Start screen | Game information and library filters: [GAME_INFO.md](GAME_INFO.md) |
| Home | Menus and settings: [MENUS_AND_SETTINGS.md](MENUS_AND_SETTINGS.md) |
| Launching a game | Launch transition, native paths, bounds and device limits: [LAUNCH_TRANSITION.md](../LAUNCH_TRANSITION.md) |
| Streaming time and the stat block on the home screen | Motion and color roles: [MOTION_AND_COLORS.md](MOTION_AND_COLORS.md) |
| | Stage shapes: [SCREEN_SHAPES.md](SCREEN_SHAPES.md) |
| | Marquee and text that does not fit: [CONTROLS_AND_TEXT.md](CONTROLS_AND_TEXT.md) |

## 1. Android launcher identity

1. The Android launcher uses the same Delos ring and orbiting moon as `LogoMark`, with the default dark Delos background
   and gold/cyan accents.
2. The ring is optically centered at (54, 54) on the 108dp canvas.
3. The complete mark, including the moon halo, fits inside the centered 66dp safe circle.
4. All layers use the same uniformly reduced geometry.
5. The Android 13 monochrome layer preserves the ring and moon.
6. The TV channel uses the same mark (section 1.1).
7. PC shortcut icons remain unchanged.

`python tools/icon/generate_launcher.py` rebuilds the icon:

| Output | Detail |
|---|---|
| Vectors | Rebuilt in place. |
| Legacy PNGs | 48/72/96/144/192px. |
| Previews | Circle, squircle and rounded-square color/monochrome previews, written to the ignored `build/icon-preview`. |

### 1.1 The TV home screen row

On a device with the leanback feature (Android TV and Google TV, Android 8 or later) Delos publishes the games started on
each PC as a preview channel of the system TV provider (`utils/TvChannelHelper.java`, rules in `utils/TvRecentGames.kt`).
Not yet run on a TV ([NOT_VERIFIED.md](../NOT_VERIFIED.md)).

1. One channel per PC, named after the PC; its app link opens that PC's library. The first channel Delos creates is
   its default channel and appears by itself; the user adds the others in the launcher (Android's channel rule).
2. A game started on the PC (PC streams only; a console has no game list) is published as a program with the game's
   name. Its earlier program is deleted and the new one added with a weight of the start time in seconds, so the newest
   start leads by weight and by insertion order. A program the user removed from the row comes back at the next start.
3. A channel keeps the 10 newest games (`MAX_PROGRAMS`); the oldest beyond go with their cards.
4. When the PC confirms a changed game list, programs of games it no longer lists go. Removing a PC deletes its
   channel, its programs and its cards.
5. Selecting a program opens its signed shortcut intent (`ServerHelper.createAppShortcutIntent`, `ShortcutTrampoline`),
   which starts the game through the tunnel like any Delos shortcut.
6. Each program has a 16:9 card (`ASPECT_RATIO_16_9`, `utils/TvProgramArt.kt`, 960 × 540 JPEG), first source that
   decodes wins:

| Source | Card |
|---|---|
| A host utility's built-in wide art (`BundledArtwork`) | The art whole, centered on a blurred, 40 % darkened fill of its own colors |
| The SteamGridDB wide cover | The same, so the 920 × 430 cover and a name at its edge are never cropped |
| The PC's box art | The library's placeholder colors of the game, the box art at the right (48 px inset, 16 px corners, at most 40 % of the card's width), the name at the bottom left (Unbounded SemiBold 52 px, at most three lines) |
| Nothing | The placeholder colors with the name (64 px) |

7. Cards live in `files/tvchannel/<pc>/<app>/card.jpg` and reach the launcher through the exported, read-only
   `PosterContentProvider` (`tvcard/<pc>/<app>?v=<start>`; the version changes with each card so the launcher reloads it).
   A card that cannot be written leaves the program on the PC's box art as a 2:3 poster.
8. All provider work runs in order on one background thread; a vendor provider that refuses a call leaves the row as it
   is.

## 2. First launch

1. **Intro** (`WelcomeIntro`) fills the window without status or hint bars. Dust gathers on black and assembles the
   logo; its burst sends a shockwave across the animated background. The moon and halo appear, followed by "Welcome to",
   the DELOS wordmark, the tagline and the begin prompt. While its soundtrack plays, audio position drives the picture.
   A or a tap begins only after the prompt appears. Reduced motion shows the end state. Paired-PC users also have
   **Skip to home**.
2. The user creates a profile with circular avatar choices.
3. **How do you play?**: two large cards, **Controller** and **Touch**, preselected from the last input (a connected pad is marked). "Skip the tutorial" (Y, or a tap on the hint) goes to the end page. The page stays inside its content area ([Design system](../DESIGN_SYSTEM.md#content-area-and-responsive-layout)): centred 48 px clear of the top edge and of the hint bar; on a short stage the cards and their icons shrink first (text and gaps keep their size), and only when a card's title would come within 24 px of its icon does the whole block scale (`TutorialInputFit`).
4. The **tutorial** (`TutorialScreen`) has chapters, each opened by a title card: **Getting around**, **Playing** and **PlayStation**. One lesson per page: kicker, title, two sentences, a "try" pill with the button glyphs (or a ghost finger showing the gesture), and the app's real element on a lit stage (covers with the focus ring, the context menu, the side menu, the PC / PlayStation tabs, the top bar, the stream menu's dock, its rows). The real input completes a lesson: the element reacts, the pill turns into a green "Nice!" with sparks, and the next page slides in. Y (or a tap on Skip) skips a lesson; B goes back a page, past a chapter card (it would move on again by itself), so Back from a chapter's first lesson lands on the previous chapter's last one. Lessons keep their changes local except the explicitly labeled Windows Back choice, which saves the Controls preference to the current profile.
   - Controller: move, A, B, Down = game info, right menu button = options, left menu button = side menu, R1 / L1 = PC and PlayStation, Select + Start = stream menu (Guide goes to the PC, DELOS-android#320). The remaining lessons cover Disconnect or Quit app and the handheld's Select and Back on a PlayStation stream: tap Select = touchpad, hold Select = Create, Back or Guide = PS, timed as the stream times them (500 ms; a hold counts while still held), each row lighting when tried and all three completing the lesson; a finger on a row presses its button, and a tap of Back still goes back a page. A DualSense or DualShock 4 player does not get this lesson (the pad has those buttons). B's Back (Android's fallback key for an unused B) is always the page's Back, never the device's Back button a lesson teaches. The shell window opts out of Android 13+'s OnBackInvokedCallback, which would take a device Back button before the window and drop its press.
     The stream-menu lesson names Select + Start, which every player has (a button of one's own beside it is not named), and Back only where it opens the menu: a phone's gesture, a TV remote (on the Steam Deck R4, as in a stream: DELOS for Linux hands R4 to the shell outside a stream as `ShellKeys.KEYCODE_DECK_R4` and the lesson opens the stream when it is let go, while L4 is Guide and the Steam button stays Steam's, so the first stream hint and the lesson name R4 in text, no glyph draws a back button) and completes once all of them were held together, in any order, and released (`TutorialChord`, test `TutorialChordTest`). The tutorial keeps one `TutorialChord` from its first page on; the lesson it is on is read at each key, so the chord opens the stream only on the stream lesson (until 1.7.2 the chord's callback kept the first page's lesson and Select + Start never completed the lesson). A handheld's or phone's Back opens it too (not with Back for Game Bar and Task View). If the shortcut was explicitly disabled, its lesson is omitted.
   - Touch: swipe the row, tap a selected game, pull a game up = game info, touch and hold = options, swipe in from the left edge = side menu, the top bar, swipe up from the bottom or the Back gesture = stream menu, Touchscreen mode Trackpad, Disconnect or Quit app, the screen as the DualSense touchpad.
5. The end page draws a check in a ring and offers one button: **Let's start** opens the start screen (after the device benchmark where it is due), whose PC and PlayStation tabs each offer pairing ("Pair your first device"; owner, 2026-12-18: no PC-only pair screen in between). **Settings › About › Replay the welcome** plays the intro and the tutorial again and ends with **Done**, back to Settings.
   **Compact stages** (`TutorialLessonFit.kt`, prototype `build/audit-protos/tutorial`, owner 2026-12-15): a lesson keeps today's stacked page wherever its element gets its own size on the lit stage. Else (C) the try pill goes (the hint bar names the lesson's button and action; "Nice!" shows as a chip on the stage) and the element scales to the stage within its focus reach (24 px): covers down to 0.5 of Home's, the touchpad to half, the game frame to 220 px high (the hold lesson's ring stands alone under that), the PlayStation rows narrow to the stage or stand in two columns (each at least 380). Where that is still too small (the Pocket Micro, the Retroid Mini at 130 %), the text stands left (46–70 % of the width, the narrowest that keeps the kicker on one line and the title's longest word whole) and the stage right (A2). The PlayStation rows on the Pocket Micro at 130 % fit no arrangement and are clipped in the stage. Lessons whose element is the shell's own (side menu, tabs, top bar, menus) keep today's page. The end page is centred in the content area: its check and gaps scale with the stage's height (177 px on Thor at 100 %), the note no wider than the area; where the block is still too tall the check shrinks to 100 px, then (C) a 64 px check stands in the kicker's row.
   Existing users see the intro and tutorial once after updating, tracked device-wide on completion or skip (including Back from the intro); shortcut stream launches, stream results and active portals defer it to the next plain start.
6. Logging in to a PC plays the main **portal** animation. The same kind of animation is used when connecting to a remote device elsewhere in the UI.

## 3. Profile avatars

### 3.1 The avatar set

A profile's avatar is one of **16 illustrated characters** (game-styled mascots with soft shading, no text), not an
icon.

| Index | Name | File | `Avatar.hue` | `HUE_HINTS` hue (degrees) | Procedural fallback |
|---|---|---|---|---|---|
| 0 | Sailor | `sailor.webp` | 205 | 187 | yes |
| 1 | Voyager | `voyager.webp` | 262 | 250 | yes |
| 2 | Player | `player.webp` | 330 | 213 | yes |
| 3 | Fox | `fox.webp` | 24 | 15 | yes |
| 4 | Spark | `spark.webp` | 48 | 43 | yes |
| 5 | Calm | `calm.webp` | 150 | 95 | yes |
| 6 | Knight | `knight.webp` | 232 | 212 | yes |
| 7 | Robot | `robot.webp` | 182 | 183 | yes |
| 8 | Cat | `cat.webp` | 84 | 25 | yes |
| 9 | Wizard | `wizard.webp` | 292 | 250 | yes |
| 10 | Racer | `racer.webp` | 356 | 358 | yes |
| 11 | Ghost | `ghost.webp` | 118 | 210 | yes |
| 12 | Owl | `owl.webp` | 150 | 150 | no |
| 13 | Hacker | `hacker.webp` | 320 | 320 | no |
| 14 | Wolf | `wolf.webp` | 200 | 205 | no |
| 15 | Dragon | `dragon.webp` | 110 | 110 | no |

1. Sailor, Voyager, Player, Fox, Spark and Calm are the original six, in this order. Knight, Robot, Cat, Wizard, Racer
   and Ghost follow. Owl, Hacker, Wolf and Dragon are the four newest, indices 12..15.
2. The profile stores only the avatar's **index**. Existing profiles keep theirs, and the order only ever grows at the
   end.
3. Each avatar's file is its lower-case name (`owl.webp`).
4. The font icon of Owl, Wolf and Dragon is the paw. The font icon of Hacker is the terminal.

### 3.2 Drawing

| Element | Value |
|---|---|
| Illustration | Transparent image, 384 px WebP |
| Character placement | In the central ~70%, because every badge is a circle |
| Background | Radial gradient `radial-gradient(circle at 35% 30%, c0, c1)` |
| Background of an imported avatar | The entry with `c0`/`c1` in `app/src/main/assets/avatars/avatars.json` |
| Background of an avatar without an entry (not imported yet) | Fixed per-avatar hue gradient, `hsl(h 80% 62%)` to `hsl(h+30 70% 38%)`, `h` = `Avatar.hue`, with its font icon |

1. The illustration is drawn over the radial-gradient background.
2. The font icon of the avatar is only the stand-in while the image loads.
3. The font icon stays when the image is missing from the bundle. A missing file never crashes: it is looked for once,
   logged once, and the badge keeps the icon.
4. Every imported avatar has an entry in `avatars.json`, computed by the background rule in
   [3.3](#33-the-background-rule).

### 3.3 The background rule

The background is always a dark, muted radial gradient in the tone of the avatar.

| Color | Formula | Place in the gradient |
|---|---|---|
| `c0` | `c0 = hsl(h, 32%, 22%)` | The lit center |
| `c1` | `c1 = hsl(h, 26%, 10%)` | The edge |

1. The values are the numbers of the approved set sheet.
2. The importer computes both colors from the avatar's hue `h` and writes them to `avatars.json`, keyed by the slug:
   `{"fox": {"c0": "#4a2f26", "c1": "#201613"}}`.
3. `h` comes from the importer's **`HUE_HINTS` table** (degrees; it wins): sailor 187, calm 95, spark 43, cat 25,
   racer 358, fox 15, robot 183, voyager 250, player 213, knight 212, wizard 250, ghost 210, owl 150, hacker 320,
   wolf 205, dragon 110. The table in [3.1](#31-the-avatar-set) lists the same values by index.
4. A slug that is not in the table gets the character's **dominant hue**. It is found the same way the cover colors of
   the game tiles are (`HeroBitmap.dominantHues`): 16-level RGB buckets, CAM16 chroma squared weights, gray and
   near-black/near-white clusters ignored, 15-degree hue groups.
5. A mostly gray character that is not in the table gets the avatar's own hue.
6. The table exists because the detector took the sailor's skin for his color and the calm stones' leaf for theirs.

### 3.4 The picker

The picker on the create/change-avatar screen shows all sixteen at once, with the avatar's name under each.

| Element | Value |
|---|---|
| Layout | **Two rows of eight** circles |
| Circle | 144 px |
| Cell | 184 px |
| Distance between cells | 32 px |
| Width of a row | 1696 px of the 1920 px stage |
| Margin a row keeps on each side | 52 px: 48 px outer margin plus the 4 px a focused edge circle's ring reaches beyond its cell |
| Layout on a compact stage | **4 columns** in 4 rows |
| Where that does not fit the content area | **One row of all sixteen** that scrolls sideways (owner, 2026-12-15): it runs to the stage's edges, its cut edges fade over 52 px, the focused avatar stays 150 px from a cut edge; on a compact stage cells of 176 px, 24 px apart. The name and Change name, then Create / Save, under it; where even that is too tall, all three on one line |

The two rows stay on 16:10 and 4:3; 16:9, 20:9, 1:1 and the Thor's lower screen show the one row (`CreateProfileFit`).

Navigation:

1. D-pad moves spatially. A selects.
2. Left at the start of a row and right at its end continue in the previous/next row and wrap.
3. Up/down move to the avatar in the same column of the other row.
4. In the one row: left and right wrap at its ends, down goes to Change name, up from Change name (and in the one-line form from
   Create / Save) goes back to the avatar the focus came from, right from Change name goes to Create / Save.

Each row is a `ScrollRow`. Its behavior depends on the stage width:

| Stage | Behavior |
|---|---|
| From 1800 px | The rows do not scroll and look exactly as at 1920. |
| Not compact but narrower than 1800 px (1500 to 1800) | The circles never shrink or wrap. The rows scroll sideways. |
| Compact | 4 columns in 4 rows. |

On a stage that scrolls the rows:

1. An edge fade shows where more avatars continue.
2. The focused avatar is scrolled into view with the next one peeking in (`FOCUS_MARGIN`).
3. The ring and glow are never clipped (`bleed`).
4. Both rows share one scroll state, so a column stays a column.
5. A move that continues in the previous/next row scrolls both rows to the target avatar.

### 3.5 Importing the images

The images come from an **image generator** (gpt-image-2).

| Property | Value |
|---|---|
| Format | 1024 x 1024 RGBA PNG |
| File name | `<index>_<slug>.png` (`00_sailor.png` ... `15_dragon.png`) |
| Content | Character on a transparent background, filling about 70-75% of the canvas |

The importer takes whatever is present: any subset, and it is run again when more images arrive.

| Command | What it does |
|---|---|
| `python tools/avatars/import.py INPUT_DIR` | Imports the PNGs of the directory that holds them (steps below). Needs Pillow 11.3.0 with WebP. |
| `python tools/avatars/import.py INPUT_DIR --preview-dir DIR` | Writes contact sheets: 280/96/72/56 px on the dark badge and on the fixed-hue gradient, plus a family sheet of all sixteen in two rows of eight with the colors the app draws. The default directory is `build/avatars-preview/`, ignored by git. |
| `--preview-all` | Also shows the dark badge of the slugs that are not imported. |
| `python3 -m unittest tools/avatars/test_import.py` | Checks the color rule, the hint table and that the importer's slugs and hues match `Profiles.kt`. Run from the repository root, by hand; needs Pillow only. |

`python tools/avatars/import.py INPUT_DIR` does the following:

1. It validates every PNG: RGBA, square, alpha, character centered within 6% and 60-85% of the canvas. Validation only
   warns.
2. It resizes the image to 384 px with Lanczos.
3. It **replaces** `app/src/main/assets/avatars/<slug>.webp`.
4. It writes the dark colors of **every imported slug** to `avatars.json`. The entries of slugs not in the run stay.
   A run with all sixteen PNGs refreshes the whole file.
5. It prints a table of what was imported, kept or has no image yet.

### 3.6 Procedural fallback

1. Slugs without a generated image keep a **procedural fallback illustration** from `tools/avatars/generate.py`.
2. The generator is run as `python tools/avatars/generate.py`, with the options `--preview` and
   `--fast --only fox cat`.
3. The importer overwrites the webp of every slug it imports. The generator is therefore run only for slugs that still
   have no image.
4. The generator draws only the first twelve. **Owl, Hacker, Wolf and Dragon have no procedural drawing and need an
   imported image**. Until then the app shows their hue gradient and icon.

## 4. Start screen

The start screen is shown on every launch.

1. Every time Delos starts, it opens on a **start screen with the remote devices**, in the same circle style as the
   first launch. Under the circles each side has its settings pill: **PC settings** (the profile's Settings, the
   same for every PC) and **PlayStation settings** (#179). Both sides have the same heading, circles and pill in the
   same places; each pill has two quiet lines under it that hang below without moving them (`StartPill`): on the PC side a word about DELOS and a thank-you, on the PlayStation side the Sony notice. The greeting is the smaller start-screen heading (52, compact 42) and both sides stand 96 px (compact 40) above the middle (`StartLift`), so the notice keeps clear of the hint bar. The pill pops in after the circles (fade, growth, a small spring past its size; `popEntrance`) and the notice rises in after it. The side menu has no settings row. The focus starts on the first circle from the left on both sides; coming back to the start screen it returns to the element it was on (`StartFocus`), while that element is still there. Settings and PlayStation settings name no PC in the status bar: a badge in its place says "PC settings" or "PlayStation settings".
   Between the heading and the circles both sides keep the room of one status line (`StartHeading`), so they stay level.
   The PlayStation side shows there whether internet play is on, while a PS5 is paired (owner, 2026-12-12, prototype A;
   `ps/PsInternetIndicator.kt · PsInternetLine`): on, the green status dot with its glow and "Internet play on"; off, the
   dim dot with a shadow and "Internet play off · Optional, turn it on in PlayStation settings". It is a plain line: no
   focus, no action. It follows the switch live; a platform without internet play and the PC side leave the line empty.
   Where this column does not fit (lower stages: a larger interface size, compact stages; owner, 2026-12-15, prototype
   `build/audit-protos/start`, variant B) each circle's name and status stand beside it instead of under it: 176 px
   circles, then 144 px ones with tighter gaps, then the notice beside the pill; only where even that is too tall does
   the column scroll (the smallest stages). Both sides always take the same layout
   (`screens/StartFit.kt`, the catalog row "Start screen layouts" in [DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md)).
   On a tablet (a content area at least 1.25 × the Odin's; owner, 2026-12-18, #306, prototype
   `build/tablet-proto/start.html`, B) the column comes first: the circles grow by the room share (`RoomShare`, at most
   1.25 ×) and between them and the pill a glass card tells about the focused PC: its state, name and address, the games last
   played on it (their covers, from the PC's last cached app list) and the video the profile streams at (resolution, frame
   rate, codec, HDR: stream settings belong to the profile, not to a PC); on "Pair a new PC" how pairing goes. The card has one
   height for every PC and crossfades with the focus; the PlayStation side keeps its room, so both sides stand level. Where the
   column is too tall the gaps and the card's covers get smaller, then the notice stands beside the pill (a 16:10 tablet).
2. The **current / last used profile** sits at the bottom-left, on the hint bar's line (`ProfileChip`,
   `Alignment.BottomStart` in `screens/DeviceScreens.kt`), with profile switching and creation.
3. The settings hold a **"Default device to connect to automatically"** picker and a switch to **skip the start
   screen**. With the switch on, Delos connects straight to the default device.
4. The top-center **PC | PlayStation** tab row (`SideSwitch`, one tab per `PlatformSide.shown`; the third side: [4.1](#41-the-xbox-side)) switches modes by touch or L1/R1 (`shell.onShoulder`), one side at a time. On the status
   bar's line it keeps the navigation's air to the bar's clusters, a desktop window's buttons included
   ([SCREEN_SHAPES.md](SCREEN_SHAPES.md) 6.2).
   Pairing, console screens and mode-specific behavior: [PS_REMOTE_PLAY.md](../PS_REMOTE_PLAY.md).
5. A horizontal touch drag slides the PC page (left) and PlayStation page (right) with the finger. Vertical gestures,
   taps and long presses retain their actions; only horizontal travel past touch slop claims the swipe. Beyond either
   end, travel is reduced to a quarter. One swipe turns one page at most. Pairing screens do not have this gesture.
6. A side's background opacity follows page position during dragging and settling. The palette and selected tab
   switch immediately at halfway, without interpolating colors. Release selects the nearest page (halfway selects
   PlayStation), or the direction of a fling: a finger still fast enough to cover half a page in the half second the
   motion would coast (a speed above one page width per second).
7. A changed page settles with the media viewer's 260 ms EaseOut curve; a return uses its settle spring. Reduced
   motion still follows the finger and settles in 100 ms without overshoot. Mode and TAB feedback commit once at
   settlement, then focus returns to the world's initial circle. Only the active world remains composed at rest.
   Tab taps and L1/R1 retain their instant palette switch and 700 ms background fade.

### 4.1 The XBOX side

Behind `XBOX_SUPPORTED` (`XboxSupport.kt`): releases have it from 1.8.0 on every device the transport library loads on. In Settings → About of a debug build
"XBOX demo data" puts invented consoles, games and a player in its place until the app is closed, and "XBOX" turns off the whole tab. Prototype `build/xbox-row-proto`, variant B (owner, 2026-12-28).
Layouts and components: [DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md), "Start screen layouts, XBOX side", "Account circle", "Segmented switch".

| State | What it shows |
|---|---|
| No account | Two circles: "Add console" and, with the cloud, "Cloud gaming"; both go through the notice (password only at Microsoft, own risk) and the code page. No switch; the note under the greeting says that an account and internet are needed |
| Signed in, consoles' half | The consoles put here (the first is the default) and "Add console"; while the list loads the places of two circles, the focus waiting on the settings pill |
| Signed in, cloud's half | The player: picture, name, plan, Gamerscore, hours left this month; only what the service gave |
| Cloud's half without a Game Pass | "No active Game Pass" and what it takes, only after the service said so |
| Cloud's half, subscription not known (loading, no connection, a failed query) | "Subscription not checked yet"; never that there is none |
| Without the cloud (`XBOX_CLOUD_SUPPORTED`) | The consoles alone, the note under the greeting instead of the switch |
| Microsoft ended the sign-in | The consoles stay with "Sign in again"; no switch until then |

1. **L2 / R2** turn the halves, one step per pull, on release (`shell.onTrigger`). A pad may send its triggers as keys, as axes or as
   both: `TriggerPulls` counts one step per pull. L1 / R1 turn the tabs. A tap on a side of the switch or a swipe along it turns it too;
   any other sideways swipe turns the tabs, except on a row of consoles that scrolls.
2. A TV's remote has no L2 / R2: Up from the row focuses the switch, Left / Right choose, Down goes back.
3. Only the row changes, with the directional fade-through (reduced motion and a TV: the fade alone). A focus in the row goes to the
   account, or back to the console left last; on the settings pill or the switch it stays. The switch has the tab's cue, and the focus
   that goes along is silent; every move of the player's own is announced.
4. Down goes to the settings pill, Up comes back to where it came from.
5. The half and the last console are kept while the app runs (`XboxHalves`); signing out forgets them.
6. Pressing the account opens the [cloud dashboard](#42-the-cloud-dashboard); before the sign-in it leads to the notice first. The half asks for
   the plan and the hours itself when it shows (`XboxLibrary.glance`), without the catalogue.
7. A console's line says what the service warned about (over Wi-Fi, not at home), else its state: on, asleep, off, unreachable.
8. Pressing a console calls `XboxHandOver.play`, which starts the stream; the demo's invented consoles have none and say so. A console that cannot start opens its problem page (`XboxProblem`).
9. **A Game Pass game on the player's console** goes through `XboxHandOver.startOnConsole`: the console's stream starts, which wakes it, and once the connection stands, before
   the first picture, the console gets one command to open the game (`XboxConnection.openGame`). An installed game starts; for another one the console shows its Store page and the
   player decides there, DELOS presses nothing. A start that failed or was cancelled before has sent no command; a refused command is said and the stream goes on. Try again after
   a stream that ran only connects. What is installed (`XboxConsoleGames`, entries of the type Game) is asked for when the start card or Game info opens and kept for a minute in
   memory; without an answer it is not known, which is never shown as "not installed".
10. Options of a console: Rename; a new list; take it off the start screen (with Undo). Rename is the PlayStation side's dialog (`openConsoleRename`): the
   name stays in DELOS on this device, for this account and console (`XboxKept.own`), wherever the console is named; Microsoft's name goes on being followed
   underneath and comes back with an empty name. Undo brings the name back too; signing out, or another account, forgets it.
11. The side menu over this side looks as on the PC and PlayStation sides (owner, 2026-12-30; `SideMenuHeader`): the player's picture and name, the plan or
   "Microsoft account" with the green dot (signed out: "No Microsoft account signed in", no dot), and the card with the cloud's time left this month and the
   Gamerscore, only what the service gave. Then every side's rows (theme, Material You, background, sounds, haptics), and set off by a rule its own: refresh,
   XBOX settings, sign out (with Undo), or signed out XBOX settings and sign in. Material You and the background change the PC side and what follows it, not this
   side, whose colours and background are its own, as the PlayStation's are.

### 4.2 The cloud dashboard

The games of the cloud (`Screen.XboxCloud`), entered from the account circle. Prototype `build/gamepass-proto`, variant C (owner, 2026-12-28).
Behind the same switches as the tab. Components: [DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md), "Cloud cover and wide card", "Dashboard bar".

1. From the top: the **player** (his real name, or the gamertag alone; the gamertag and Gamerscore; the plan with the number of games and
   the best picture it gives from the cloud; the hours left), **Continue playing** with the twelve games played last, the **tabs** (all, new, leaving soon, popular; one without games is not offered) with the tools, and the **grid**. The player and
   those games scroll away, the tabs stay. With so few games that the grid does not need all that room, the head goes only as far as they
   need (`XboxCloudLayout.part`): first the player, then the title, so the games played last stay in sight. They stand on the page without boxes or lines, 52 stage px between their visible edges (44 on a
   compact stage; `XboxCloudLayout.blockGap`), and the library has a background of its own: the start tab's wave with the focused game over it in green
   ([DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md), "Game Pass library's background"), which stays while Game info opens and closes.
   On a short stage the cards get smaller, down to 104 high; where still no covers would show the page opens one block down, and Up from the cards brings the player back. A card is never too narrow for twelve letters of its game's name, so a low one gets wider than 16:9; without games played last their row is not there.
2. Only what the service said shows. It never names the day the hours renew, so the page says how often they do and never a date.
3. **L1 / R1** turn the tabs, **L2 / R2** the covers a row (of 3 to 6 those whose covers fill the row: 4 to 6 on 16:9; a phone offers one number and no hint; kept for each kind of stage; the grid zooms as one sheet round the focused cover), **Y** opens the
   filter, whose title line has the search, **X** the focused game's info. **B** goes from deep in the grid to the top, then out.
   The D-pad and the stick move only between the games played last and the covers: Up from the first row goes to the card nearest to the
   cover, Down back to the cover left last; without games played last Up shows the head of the page and the focus
   stays, and from there Up goes to the status bar's buttons. The tabs and the
   tools are for touch and the mouse. A keyboard follows the controller. On a TV everything takes the focus, whatever is used there: the
   covers, the tabs and tools, the games played last, one press each, and **X** in the row of tools searches.
4. A **filter**'s answers to one question add up, the questions narrow each other. Every choice carries the number of games it would leave.
   The search looks through the whole catalogue, also at games outside the plan.
5. What a check of the library changes never moves the page under the player's hand: the bottom line says what waits, and it settles once he
   is at the top, turns to another list or comes back to the page (`XboxCloudState.take`, `settle`). The focus stays on its game: another
   filter, another number of covers a row or a card that moved in its row scrolls to it.
6. **A** opens the start card: the expected wait, the hours left, or why the game cannot start (outside the plan, no hours, no connection).
   A session that still runs elsewhere is named, the same game on another device too, and ends only when the player says so. Without an
   answer the card offers to try again; only its own question says that there is no connection, never an older check.
7. **Game info** has the parts of the PC library's: ratings and time to beat (only for the opened game), time streamed and last played,
   the text, the facts, pictures and trailers in the same viewer. What is not known leaves its place out.
8. The first opening shows its three steps with real numbers (the list, the names, the covers) and lets the player in once the first covers are
   there; when it fails it says at which step. While a check fails the page asks again by itself. After a stream the hours left and the games
   played last are asked for anew. The rest comes ahead in the background; the settings (XBOX, Account) say how much room the covers take and delete them.

## 5. Home

1. After connecting to a PC, the main layout shows the **apps / games with the correct aspect ratio for SteamGridDB
   covers** (portrait). The artwork is specified in [ARTWORK.md](ARTWORK.md).
2. Games are laid out as **one horizontally scrolling row of portrait covers** with the logo, hero background and info
   above it.
3. The **first game is wide** (landscape SteamGridDB cover).
4. The focused game stays near the left edge and the row fades out at the edges. A focus step glides the row with the
   library filter's momentum (owner, 2026-12-15; `ui/AnchorRow.kt · RowAnchor`): a held D-pad glides on at a steady pace,
   the row slows down softly and the focused cover lands exactly on its place; toward the last games the row aims at its
   end and lands there, on a TV too. Reduced motion jumps. A touch drag and fling, a
   trackpad and the mouse wheel keep their own scrolling and stop the glide. A long press on a cover that is not focused
   opens its menu at once where the cover will come to rest, and the cover glides in under it.
5. A **top center bar** holds icons for **settings, profile and devices** (e.g. renaming a PC on the client side).
6. On the **right**, separately: **battery, Wi-Fi** and other status. Delos draws its own status bar; the system bars
   are hidden.
. On a tablet (a content area at least 1.25 × the Odin's; owner, 2026-12-18, #306, prototype `build/tablet-proto/home.html`,
   A "Grown row") the covers grow by the room share (`RoomShare`, at most 1.25 ×) and the room above them tells more: the title,
   the info row and three lines of the game's description on the left, the critics' and players' rings, the age rating and
   the facts card on the right (`HomeStandard.tablet`). The description and the right column come with the game's details,
   which load once a game has had the focus for a second.

## 6. Launching a game

The specification of the effect is [LAUNCH_TRANSITION.md](../LAUNCH_TRANSITION.md). See
[#62](https://github.com/DELOS-STREAM/DELOS-android/issues/62).

### 6.1 The tunnel

1. On Android 13 and newer a stream starts through one of **six tunnels** (owner, 2026-12-28): the classic one; divided gates of
   light; a honeycomb; a roller coaster; an equalizer; a spiral of ribbons. They are one set (owner, 2026-12-29; prototype `build/tunely-1`):
   the same speed of the walls, the same order of colours, one curve for the light with a soft knee, one vignette, a black far end and one way
   into the stream. In each fly 11 000 particles, most of them about a pixel large: they move, bend and streak with the tunnel, are hidden by
   what stands in front and take the light around them, and each also lives by itself, drifting, swerving and flickering like a spark.
2. The tunnel is **drawn at random for every start**, on every side alike, never the same twice in a row, also not after a restart of the
   app (`LaunchTunnels`). There is no setting. The choice is made once, where the start begins, and handed to the stream's window
   (`LaunchHandoff.tunnel`), with the clock, the travel and the progress: it never changes or jumps on the way.
3. They are drawn with **OpenGL ES 3** (`TunnelRenderer`) on a thread and in a context of their own, which the shell's window and the
   stream's share; each window shows its frames in a TextureView. The scene is drawn at `HyperspaceConfig.RENDER_SCALE` **0.6** of the
   resolution into a picture and a depth, then that picture and the particles over it at the full one.
   - **Why not AGSL**, as before: the particles read the tunnel's picture and depth, and AGSL has neither a second target nor textures in
     the vertex stage. Working their light out on the CPU, as the PlayStation background's dust does, would mean the scenes' maths a
     second time in Kotlin for thousands of points in every frame.
   - **The opening** stays transparent: the frames are premultiplied, and the particles add light without covering anything, so the video
     under the window shows through the aperture as before. Only a glint covers what lies under it, or gold over blue would be green.
   - **A device that does not keep up** draws fewer particles (`TunnelBudget`), measured on the tunnel's own frames and never by a list of
     devices: where frames have to be left out before a fifth of 45 drawn ones, a third of the particles goes, a few in each frame, down
     to a quarter of them at the least. The next start tries one step more again. The walls stay as they are.
   - **A device that cannot hold about 30 frames a second** even so gets the calm scene of reduced motion (owner, 2026-12-29). Two looks of
     about a second in a row must say it, each with frames over 36 ms on average that kept others waiting: a cold shader, one long frame, a
     busy moment, a slow display or a busy interface do not. Over 80 ms the particles are not tried first. The tunnel then fades out within
     half a second, never once the opening has begun. The next start tries its tunnel again, as the device may only have been hot or busy;
     when two starts in a row gave up in a window of the same number of pixels, every later one there is calm at once for three days or until
     the app is updated (`CalmTunnel`). Then one start tries again; if it is slow too or could not be judged, the next three days are calm. A start in power save
     mode or at thermal status SEVERE or worse is not counted. A start that held the pace for two looks clears the count, also for what
     comes later in it, one too short to be judged leaves it. The calm scene has the tunnel's timeline and dark colours,
     but gives way evenly from the opening's start, and the game's sound rises from there too (`launchPictureFrom`), also where it only stands in for a tunnel that failed or is late. The log says how each
     flight ended.
   - **The hand-over**: what the shell's window compiled is ready for the stream's, and that window asks for its first frame before its
     view is on the screen.
   - **Compiling** never happens in a window's frame. The next tunnel is known ahead, so it is made ready two seconds after the shell is
     up or back (`prepareLaunchTunnel`), on the renderer's thread at background priority. A start that comes earlier shows the calm scene
     of reduced motion until its tunnel is ready and then fades it in; it never waits. The same scene stands in where the tunnel cannot be drawn.
   - The context goes 5 s after its last use, so nothing of it stays during a stream.
4. Android versions below 13 retain the previous ring/cover renderer as the visual fallback, with the same information
   block. DELOS for Linux draws the same six in its window's OpenGL (`LinuxTunnelRenderer`). An HDR stream's window has no OpenGL, so while HDR is on in the
   PC or PlayStation settings and the display can show it, every start there has the classic tunnel as one SkSL shader (`HyperspaceTunnel`): the
   same source as Android's (`TunnelScenes.single`), with its light, colours and way into the stream, but without the particles.
5. Reduced motion uses a static dark gradient, the same information block and a **500 ms** fade. The animation clock is
   not started. A TV has its own calm loader and no tunnel.
6. The scenes are the approved prototype's (`TunnelScenes`), but for the place behind the information (9). A change of a scene's speed or bends must be made in the particles'
   `place()` too.
7. The colours are given by role (`TunnelColours`). A PC's come from the player's palette, a console's are its own: PlayStation blues, and for
   XBOX the greens of its wave with the wave's white. A **glint** is a role of its own for the finest dust, a rare flash and one thin line:
   PlayStation's is a pale warm gold, `#F7CF78` (owner, 2026-12-29), elsewhere it is the accent. The calm scene and the renderer below
   Android 13 take the side's colours too; the progress line and the texts stay the theme's.
8. The tunnels are dark in the light theme too, and so are the texts over them (`PlatformSide.passageColors`); a console's loader is dark
   without a tunnel as well.
9. **Behind the information** the tunnel steps back and the text never changes: every line keeps 4.5 : 1 over the brightest pixel behind it,
   particles included (`TunnelText`). The scene is darkened there as a whole after the tone curve (a factor, never a cap: capped bright walls
   were flat muddy patches), so its lines and colours stay; the factor brings white down to what the dimmest line (the second text) needs, less
   .026 of white for the particles, which keep .8 % of their light there. The place shows no shape
   ([DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md#launch-tunnel)): a soft oval round the measured block, as wide as its widest line and at least .2 of
   the screen's height to each side, whole under the lines and eased to exactly nothing, in the exponent of the factor. It is one fall up and
   down times one to the sides (.30 beyond the text's ends, .26 below), so its border rounds off by itself. Upwards it is short over the hole,
   the tunnel's heart (.085 above the block), and grows long towards the text's ends: from there to the picture's border every upright line
   takes at least .18 of the height for the whole change, or bright walls would end in a level line. It begins to ease within the title, whose
   large white needs less, stays below the hole with a title of one line on 16:9 and reaches its lower rim with two. It follows a change of the
   block softly and goes with the text as the exit begins. One function for the scenes, the particles and the one-shader tunnel
   (`TunnelText.shade`). Measured by `TunnelTextInstrumentation` (debug builds) on five shapes, every side and every palette: 4.80 (coaster) to
   5.23 (spiral), and the drawn walls are within .003 of the curve in every tunnel.
10. Debug builds: `--es preview_screen tunnel` holds a tunnel at one moment (`--es preview_text <name>` with the information over it) or flies
   a whole start (`--ei preview_slow <ms>`: as on a GPU that needs so long for a frame), `tunnel_benchmark` measures all of them on every side beside the one-shader tunnel (`TunnelPreview.kt`).

### 6.2 The information block

1. The shell, shortcut splash and stream loader share the scene clock, last drawn progress and inherited connection
   line.
2. The game's existing SteamGridDB **logo** replaces the cover, with Unbounded title fallback.
3. Below it are read-only **effective resolution · codec · FPS**, a real connection-stage line, a thin progress track
   and percentage.
4. Before codec negotiation, automatic selection is labeled **Auto**. The loader then uses the active codec and decoded
   dimensions.

Launch-parameter inspection is strictly read-only:

1. Games without overrides read the global profile.
2. Games with overrides read their effective game view.
3. Both suppress legacy preference-normalization writes.
4. The per-app editor still rejects keys that are not per-app.
5. Loading a label never migrates or modifies user settings.

### 6.3 Connection lines

1. Each real witty connection line receives its **1200 ms** visible dwell, including its remaining time across window
   handoff.
2. Each line queued behind the current one is told in order while the connection runs.
3. When the game opens, the lines still queued are dropped. The game never waits for them.
4. Network and decoder initialization continue independently.

### 6.4 Exit and stream arrival

1. After connection readiness (without waiting for queued lines), the loader waits until the stream **really runs** (`LaunchFlow`; owner,
   2026-12-29), not merely for `connectionStarted` or a first picture. Until then the tunnel flies on at its pace, with its text and the
   progress where the connection left it. Pictures are counted where they are shown, so a decoder that starts again is a gap too:

   | Stream | It runs when |
   |---|---|
   | PC | the third picture, or 100 ms after the first: a desktop where nothing moves sends no more. An HDR stream first waits for the host's HDR mode (at most 500 ms) and for the decoder's restart that its metadata causes; one still pending after 500 ms, as nothing moves, is waited for no longer than 1.5 s after the first picture |
   | PlayStation | three pictures in a row (no gap over 120 ms) |
   | XBOX | pictures without a gap for 250 ms in the size asked for, for 1 s in another one: up to four pictures come, then none for about three seconds, then the stream |
   | input only | at once |

   Pictures that never run without a gap (a bad network) open the tunnel on the first fresh one from 1.5 s after the first picture, 4 s for an
   XBOX. A stream without any picture never opens; it ends with its result after 10 s (`NO_FRAME_MS`), also when
   its surface was lost meanwhile. Lost before the connection stood, the same result comes 10 s after the loss (`NoFrameLimit`).
   Before the exit begins, the arrival's effect has shown a picture too, or is left out after 500 ms. **Nothing waits inside the exit**: once
   begun it runs through in one go, also when the pictures stop, and the progress line fills with it.
2. The exit is the same in all six tunnels: the flight and the zoom only ever get faster, the bends straighten, the black far end comes
   nearer, and the stream opens out of it from the middle while the walls still rush by at the edges. The information block fades at its start.
3. The revealed image is the actual underlying video surface, not a screenshot.
4. The **real stream image** arrives at **118% zoom with blur**, elastic spatial warp/skew and temporary RGB separation,
   then settles to exactly **100%, sharp, without residual effects**.
5. The effect takes the output over before the exit begins; once it has drawn a picture it rests behind the opaque tunnel and draws every
   frame only from partway through the exit (table below).
6. Static/low-FPS sources reuse their latest real GPU frame for animation.
7. Runtime failure is logged and cancels the effect rather than holding the loader indefinitely.
8. Direct MediaCodec returns to its original surface after the temporary GLES pass.
9. Existing DELOS output and PyroWave paths apply arrival in their GPU presentation context.
10. Ten-bit/HDR keeps FP16/P010/PQ metadata without SDR conversion.
11. Normal low-latency presentation and the accepted shell/exit/snapshot handover resume after cleanup.
12. Reduced motion does not activate stream effects.
13. **The game is heard only when its picture is seen** (owner, 2026-12-29). While the loader covers the stream its sound is silent; it rises
    from the point of the exit where the picture begins to open (`HyperspaceConfig.OPENS_AT`; scenes without a tunnel: from the start of their
    fade) to full at the end, evenly to the ear: half way it is half as loud, 10 dB below (`LaunchSound.rise`). A loader without an opening
    lets it in over 50 ms. Only the volume changes, on the samples and so for every output; decoding, buffers and clock run as ever, and the
    player's volume, a mute, DELOS's own sounds and the rumble are untouched. `LaunchSound` alone owns that gain: every end of the loader gives
    the full sound, at the latest 25 s after the connection, and only a stream that ends stays silent. The `Start:` log line has its moment.
14. See [native paths, bounds, verification and device limits](../LAUNCH_TRANSITION.md).

### 6.5 Timings and bounds

| Element | Value | Constant |
|---|---|---|
| Tunnel render scale | **0.6** (1152×648 at 1920×1080) | `HyperspaceConfig.RENDER_SCALE` |
| The next tunnel is made ready | **2 s** after the shell is up or back | `TUNNEL_AHEAD_MS` in `Shell.kt` |
| The renderer goes | **5 s** after its last use | `TunnelRenderer` |
| A start that waits longer than 60 s (the queue of XBOX's cloud) | about **30** pictures a second until it opens | `TunnelPace` |
| Particles | **11 000**, at the least a quarter of them | `TunnelScenes.DUST`, `TunnelBudget` |
| Too slow for a tunnel | two looks of about **1 s** over **36 ms** a frame; the fade to the calm scene **500 ms** | `TunnelBudget`, `CALM_MS` |
| Calm at once | after **2** starts in a row that gave up, until the app is updated | `CalmTunnel` |
| Light of a side's tunnel | PC **×1**, PlayStation **×1.28**, XBOX **×1.12** | `TunnelColours.gain` |
| Speed and zoom of the exit | the flight's speed + **8** × opening², zoom e^(**2.65** × opening²) | `HyperspaceConfig.EXIT_SURGE`, `EXIT_ZOOM` |
| Visible dwell of a connection line | **1200 ms** | `HyperspaceConfig.LINE_MS` |
| When a stream runs, and the bounds | see 6.4 | `LaunchFlow` |
| The progress line is full | At **24%** of the exit | `HyperspaceConfig.LINE_FULL_AT` |
| Exit duration | **1700 ms** | `HyperspaceConfig.OPENING_MS` |
| Fade of the information block | The first **34%** of the exit | `HyperspaceConfig.INFO_FADE_END` |
| Soft central aperture, and the game's sound with it | from **36%** to the end of the exit, its edge 0.16 of the height to each side | `HyperspaceConfig.OPENS_AT`, `OPENS_POWER`, `OPENING_EDGE` |
| Reduced-motion fade | **500 ms** | `HyperspaceConfig.REDUCED_OPENING_MS` |
| Zoom of the arriving stream image | **118%**, settling to exactly **100%** | `HyperspaceConfig.STREAM_INITIAL_ZOOM` |
| The arriving image springs and settles as the aperture opens | from **36%** to the end of the exit | `HyperspaceConfig.STREAM_SETTLE_START` |
| The effect is ready | Before the exit, with a **500 ms** bound once the stream runs | `LaunchArrival.READY_WAIT_MS` |
| The effect draws every frame | From **30%** of the exit | `LaunchArrival.DRAWN_FROM` |
| Completion | **1 s** bound | `LaunchArrival.COMPLETE_WAIT_MS` |

### 6.6 Game-window readiness

1. Game-window readiness behavior and its proposed host protocol are recorded in
   [#13](https://github.com/DELOS-STREAM/DELOS-android/issues/13) and [#14](https://github.com/DELOS-STREAM/DELOS-android/issues/14).
2. A visible game window is not a guarantee that gameplay loading has finished.

### 6.7 Cancelling a launch

The launch can be cancelled at any moment while its scene is shown, by **B** (Back, Escape; a gamepad's B arrives as Back or Button B) and by touch. Only the player's attempt ends: the game on the PC is never quit, whether it was running before or the host started it for this attempt.

| Phase | Window | Cancel |
|---|---|---|
| Starting | The shell's launch overlay (`LaunchOverlay`) | The overlay is removed and the focus returns to the game's tile, or to the screen's element (`ShellState.restoreScreenFocus`) when the tile is no longer in the row; the end of a stream's portal does the same on every side, also in an open Game info (`ScreenFocus`) |
| Hand-over | The stream window is requested, its loader does not exist yet | The shell clears its overlay at once and records the request (`LaunchHandoff.cancelRequested`); the stream window ends at the end of its `onCreate` |
| Connecting | The stream window's loader (`StreamLoader`) | `DelosStreamActivity.cancelLoader()`: the connection is stopped (`stopConnection()`), no result overlay is shown, the shell comes to the front and the stream window finishes |
| Streaming | The loader while the first frame and the opening play | The same as Connecting; the stream is disconnected, not quit |

1. The touch affordance is a small **Cancel pill** at the bottom centre of the scene (`LaunchCancelButton`: the portal's Cancel label and icon, glass surface, 64 high), fading with the information block. It shows from the first frame while a finger, a mouse or a keyboard is the input and gives way while a controller is (B cancels): `InputKindVisibility`, [CONTROLS_AND_TEXT.md](CONTROLS_AND_TEXT.md#input-kind). It is never revealed by a first tap, because the loader lasts seconds on a fast network and a hidden button would need two taps.
2. While the scene is shown, every touch is consumed: nothing underneath (the library, the stream, the stream menu's swipe) reacts.
3. B is taken before the stream sees it (`dispatchKeyEvent`, `onBackPressed`, the external display's key route), on release. Once the loader is gone, B opens the stream menu as before.
4. The pure parts are `LoaderCancel` (phases and the cancel plan, `quitGame` is always false) and `LoaderKeys` (the key policy), unit tested in `LoaderCancelTest`.
5. The second panel's Cancel is unchanged (during the stream window's loader it is the stream menu's Disconnect).

### 6.8 Remote Input

The hosts' Remote Input ([HOST_UTILITIES.md](../HOST_UTILITIES.md)) makes the device a controller of the PC: the player sits at the PC's own
screen and nothing is streamed. `NvApp.isInputOnly` knows both entries, Apollo's and Vibepollo's, by their UUID, never by the name. The
host sends one black picture and never another, so such a stream differs from every other:

1. **Start:** DELOS quits no app on the PC by itself for it (`NvConnection.launchStep`). While another app runs, the library's menu and the
   Companion Screen offer what they offer for a game: Quit and start, or Resume the running one.
2. **Loader:** it ends when the connection runs, without waiting for a picture (`awaitFirstPicture`), and with the calm opening, which
   needs none. It names no stream settings.
3. **No picture work:** `NoPictureRenderer` takes the black picture and drops it. No decoder runs, no key frame is asked for, the frame
   watchdog (`noFrameEndsStream`) does not end the stream, and HDR, the forced codec, the statistics, DELOS Pearl, DELOS Tide, Ambient mode
   and the virtual display are off for this stream (`withoutPicture`). A lost connection shows the normal result.
4. **Message:** `InputOnlyMessage` stands in place of the picture: the name, that the PC's own screen is the one to watch, and how the input
   in hand opens the stream menu (the first stream's hint, which does not show again beside it). It stands between the on-screen controls
   (`InputOnlyFit`, rule L19) and goes while they leave no room or while the stream menu is open. It takes no touch and no focus.
5. **Stream menu and Controls page:** without the picture's tiles, the screenshot, zoom and Ambient mode, and without Quit app. Quit app asks
   the host to end the app that runs on the PC, whoever started it; Disconnect ends this device's input only. The menu's tour waits for
   a stream with all tiles.

## 7. Streaming time

Every app keeps a total of the time its stream was actually connected, summed over all sessions (like playtime in
Steam). Remote Desktop, Remote Input and Remote Monitor count like any app.

### 7.1 What counts

1. The counted time runs from the connection being established until the stream ends: Disconnect, Quit game, the host
   closing it, a lost connection, the stream window going away.
2. Time while connecting, while the connection is down or while the stream is suspended is not counted.
3. Nothing is ever discarded: short sessions are added like long ones.

### 7.2 Storage

1. The total is keyed by profile, PC and app id, so a profile switch never mixes times.
2. The keys and their file are listed under [Settings](#settings).
3. The times are stored next to the per-app settings. Deleting a profile deletes its times.
4. The times are local only: never uploaded, never part of the companion or any backup export.
5. There is no reset.

### 7.3 Recovery

`DelosStreamActivity` calls `PlaytimeTracker` (pure logic, injected monotonic clock):

| Call | Where |
|---|---|
| `begin` | `onCreate` |
| `setConnected(true)` | `connectionStarted` |
| `end` | `stopConnection` and `onDestroy` |

1. Elapsed slices are written to `PlaytimeStore` every 30 s and at every state change, as additions to the total (and
   the timestamp).
2. There is no open-session record.
3. A crash or kill therefore loses at most the last 30 s, and the next start has nothing to close and nothing to double
   count.

### 7.4 Reading and formatting

| Function | Result |
|---|---|
| `PlaytimeStore.playtime(profileId, pcUuid, appId)` | `Playtime(totalMillis, lastStreamedMillis)`. Both zero: never streamed. |
| `PlaytimeStore.changes` | Counts every addition, so a reader reads again when it changes. |
| `PlaytimeFormat.parts(resources, millis, locale, short)` | The amount as number and unit. |
| `LastStreamed.format(resources, lastMillis, ...)` | `Never` or the relative day. |

`PlaytimeFormat.parts` formats the amount as follows:

| Amount | Number | Unit | Examples |
|---|---|---|---|
| No time at all | `0` | The hours unit, in the plural form of 0 in the language | `0 hours`, `0 hodin`, `0 Stunden`, short `0 h` |
| Under one hour | Whole minutes, at least 1 | Minutes | `45` and `minutes` |
| From one hour | One decimal in the locale's separator; a whole number of hours without a decimal | Hours | `20.4` and `hours`, `20,4` and `hodiny` in Czech |

`short` gives the units `h` and `min`.

`LastStreamed.format` computes the relative day in the device's clock and time zone with calendar days:

| Case | Text |
|---|---|
| Nothing is recorded (zero or no timestamp) | `Never` |
| The same day | `Today` |
| The day before | `Yesterday` |
| 2 to 6 days | `N days ago` |
| 7 to 34 days: 1 to 4 weeks | `N weeks ago` |
| Later | The date as the locale writes a medium date (`Sep 3, 2026`, `03.09.2026`) |
| A time in the future (clock set back) | Today |

### 7.5 The stat block on the home screen

The block follows the design of issue #85.

#### Placement

1. There is no `APP INFO` label, and no string for it either, on every stage.
2. The block stands at the **start (left) of the info row**. Its left edge is on the logo's and on the badge-row start.
3. The block is followed by 30 px of air (no divider) and the badges.
4. There is no plate behind the block.
5. The block (`PlaytimeBlock.kt`) is centered vertically, with the badges centered on it as a whole. The row's height is
   the block's.
6. The logo or title is vertically centered between the bottom of the status bar and the top of that row, still
   left-aligned.

| Element | Value |
|---|---|
| Left edge on a standard stage | x = 150 |
| Left edge on a compact stage | 72 |
| Air between the block and the badges | 30 px (`HomeCompact.BLOCK_GAP_X`) |
| Height of the badges | 37 |
| Height of the block and of the row | 44 px |

#### Language

1. Every number, date and upper-casing of the block takes its locale from the resources the strings come from:
   `PlaytimeFormat.localeOf(resources)`, the first locale of their configuration.
2. The locale is not taken from `Locale.getDefault()`: the app switches its language per app, which the resources follow
   and the JVM default does not.
3. Czech therefore reads `20,4 hodiny`, German `03.09.2026`.
4. `PlaytimeStoreTest` and `LastStreamedTest` set the JVM default to US and still get the language of the resources.

#### Look

The font is Figtree, like the rest of the body.

| Element | Text style | Color |
|---|---|---|
| Eyebrow `STREAMING TIME` | Small caps, Figtree Bold 13, letter spacing 0.16 em | Accent color |
| Number of the amount | 30, Bold, tabular figures | Text color |
| Unit of the amount | 20, SemiBold | Text 2 |
| Eyebrow `LAST STREAMED` | As the first eyebrow | Text 3 |
| Relative day | 23, SemiBold | Text 2 |

| Geometry | Value |
|---|---|
| Number and unit | On a common baseline, 8 px apart |
| Divider width | 2 px |
| Divider height | 38 x scale px, exactly centered on the block |
| Divider color | The accent at 70 % in the middle, fading to transparent over the top and bottom 22 % of its height |
| Distance between the columns | 22 px |
| Block height | 44 px |

1. The eyebrow `STREAMING TIME` stands over the amount, then comes the divider, then the eyebrow `LAST STREAMED` over
   the relative day.
2. Eyebrows are upper-cased with the locale (`String.uppercase(locale)`).

#### Readability

1. The block stands on the darker left side of the game background.
2. Its texts carry only a soft dark shadow: black at 60 %, 2 px down, blur 8.
3. There is no plate, tint or gradient behind it.
4. The colors are the B look's: accent eyebrow, text 3 eyebrow, text and text 2 values.

#### Interaction and visibility

1. The block is not interactive: never focusable, no action, nothing for controller navigation.
2. It is not shown in the per-app settings header.
3. It shows always, for the focused app, and it follows the focus.
4. An app never streamed shows `0 hours` and `Never` (string `playtime_never`).
5. A total without a timestamp shows `Never` as its last-streamed value.
6. It reads the same key as the tracker: the current profile id from `ProfileStore.currentId`, the PC's uuid, the app
   id.
7. It is read again whenever time is added, the profile changes and when the shell resumes after a stream (`ON_RESUME`,
   which also redoes the relative day after midnight).

#### The fit rule

The rule is implemented by `InfoBar`, `PlaytimeFit` and `BadgesFit`.

1. The block keeps its fixed place at the start and its **full form**: both columns, the long unit.
2. Then come 30 px of air (`HomeCompact.BLOCK_GAP_X`). There is no divider between the block and the badges.
3. The eyebrows' trailing letter spacing is counted in the column, so the longest text never crowds the badges.
4. The badges are the flexible part. They never wrap and are never under the block.
5. The badges take the width right of that gap up to the right edge of the info area. No gap is needed there.
6. When their natural width is more, they scroll in that room with `MarqueeContent` in its `bounce` mode.
   `MarqueeContent` is the engine of `MarqueeText`, for any single-line content.

The `bounce` mode (`MarqueeMotion.bounceOffset`, tested by `MarqueeMotionTest`):

| Step | Value |
|---|---|
| Wait before the first scroll | 0.7 s |
| Scroll to the end | At the marquee's speed (56 px/s) |
| Pause at the end | 0.9 s |
| Scroll back | Not stated separately |
| Pause at the start, then repeat | 0.9 s |

1. There is no repeated copy of the content.
2. The left fade shows only once content is hidden at the left, the right one until the end is reached. The fade is
   therefore only where something is cut.
3. Reduced motion keeps the row still with the right fade.

Last resorts:

1. On a very narrow stage the block stands **above** the badges (`HomeCompact.blockAbove`). The block and the badges
   each get the full width, and the badges scroll there too. The block shortens in its own order: without LAST
   STREAMED, short unit, scroll.
2. A safety net: if the actual full block would leave the badges less than 160 px (a text longer than the layout allows
   for), the block shortens in the same order, so the badges never vanish.

`HomeCompact.blockAbove` applies when the info area is under `460 + 30 + 160` px wide (`HomeCompact.BESIDE_WIDTH`): the
widest block, its air and 160 px of badges, so on a stage under 794 px wide. No stage is that narrow (the smallest is 960);
the 480-wide stress stage is.

#### 16:9 and the wide and tall shapes

1. The position of the covers' row does not depend on the block. The row keeps its distance from the stage's bottom edge
   on every stage height (`HomeStandard.rowTop`): drawn for 1080 px, it moves down by the extra height of a taller stage
   (a 4:3 tablet's 1920 x 1440) and up on a lower one, and the title box is centered in the room above. Its covers keep
   their 450 px.
2. The info row is 44 px high.
3. The info row ends 44 px above the focused cover's ring (`HomeStandard.INFO_RING_GAP`). At least 24 is required.
4. The title box of 200 (the logo 180 high with 10 px of air) is centered between the status bar and the row.
5. The logo keeps its full 180 px wherever the box holds it.
6. Where the title box is lower than the title needs (the ink of the 84 px title font and 10 px above and below,
   `HomeStandard.TITLE_NEED`: a low wide stage such as a 20:9 phone), the gap under the title gives way first (U2, owner
   2026-12-15, prototype `build/home-info-proto`): the box grows to what the full-size title needs, stays 64 px under the
   status bar, its text centred by the ink, and the gap to the info row shrinks, never under 16 (20:9: 33.3). The info row
   and the covers stay where they are; the title never shrinks.
7. Only where even 16 px is not enough (a lower wide stage) the title and the info row share one band (B+): the title box
   (up to 200) on the left, the info row's two-line form (the streaming time over the badges) 48 px right of it, centred on
   each other between the content area's top and the 44 px above the focused ring. The covers' row and the hint bar do
   not move.
8. When the focus moves to another game the streaming time and the badges fade through (the old ones out in 120 ms, the
   new ones in over 280 ms from 80 ms); the badges glide to their new x and, in B+, the title box's width and the info row
   beside it on the geometry spring (190 / 0.8). Along with the fade the info row slides 32 px in the direction of the move
   (owner, 2026-12-15): to the next cover the old row slides left as it fades out and the new one comes in from the right,
   to the previous cover mirrored; the title enters from the same side, both on the title's curve (cubic-bezier .3, 0, .2, 1,
   800 ms, no overshoot; the old row's slide takes its 120 ms fade). Reduced motion keeps only the fades; a TV keeps the fade
   for the info row and the title's entrance from the right.

| Stage | Title box starts at | Free above and under the title box | Logo to bar and to row |
|---|---|---|---|
| 1920 × 1080 | 156.5 | 52.5 px | 62.5 |

#### Compact stages

1. The block needs no row of its own. It stands beside the badges, which do not wrap, so the row is one line.
2. The row's height is the block's, 44 px. It replaces the two rows of badges plus a block row.
3. The block does not reduce the covers: `TWO_ROWS_HEIGHT` is still counted by the comfortable cover size.
4. The room that the single row saves goes to the title box (up to 160, a logo up to 140 high instead of 100) and the
   gaps.
5. The title box is centered: the gap above it and the one under it are equal and at least 16.
6. The least gaps 16 / 24 / 28 still hold on all six stages.

| Stage | Cover scale | Cover scale (before 2026-12-18, at the old text scale 1.15) |
|---|---|---|
| 1099x957 | 0.655 | 0.655 |
| 1488x893 | 0.767 | 0.690 |
| 1191x893 | 0.716 | 0.690 |
| 1108x831 | 0.636 | 0.560 |
| 1051x1051 | 0.624 | 0.624 |
| 722-high | 0.45 | 0.45 |

## Settings

The streaming time is stored in the profile's own preferences file: `ui_profile_<id>`, or the default preferences before
the first profile exists.

| Key | Type | Value |
|---|---|---|
| `ui_playtime_<uuid of PC uuid>_<appId>` | Long | The total, in milliseconds |
| `ui_playtime_last_<uuid of PC uuid>_<appId>` | Long | The wall-clock time (epoch milliseconds) of the last addition: the end of the last flushed slice, i.e. when the app was last streamed |

The start screen has two settings, described in [4. Start screen](#4-start-screen): the **"Default device to connect to
automatically"** picker and the switch to skip the start screen.

## Code map

| Path or class | Role |
|---|---|
| `xbox/XboxProfile.kt` | The player's name, Gamerscore and picture: asked for when the side shows (also back from a stream or another app) once the kept one is five minutes old, and at once on the player's own Refresh; the picture's file only comes again when its host names another version; kept until the sign-in ends |
| `xbox/XboxLibrary.kt` | What the cloud's dashboard reads of the library: games, shelves, plan and hours, the first opening's steps, pictures and full records. Null or empty is "not known" |
| `xbox/XboxLiveLibrary.kt` | The real one. Checks when the dashboard shows and the last check is ten minutes old (a failed one: one minute), names and covers of all games once a day. Fetches ahead: covers on the screen, of playable games, the rest, then the full records; rests during a stream, on a metered network and without a connection |
| `xbox/XboxCatalog.kt`, `XboxPlayTime.kt`, `XboxLibraryStore.kt` | Microsoft's public catalogue; the hours of the plan; the library's files on the device, per language |
| `xbox/XboxServers.kt`, `XboxRegions.kt` | The way to the cloud's servers, measured while the XBOX settings are open; which one plays ([settings](MENUS_AND_SETTINGS.md)) |
| `xbox/XboxHours.kt` | The hours while a game of the cloud is played: Microsoft's last value less what was played since, never below zero. It asks Microsoft when the player looks, at most every three minutes; an answer that Microsoft counted before the stream is taken less the stream, and one it has not changed since says nothing new. The end of the stream hands what is left to the library, so the start tab and the dashboard show it at once; it stands for half an hour against an answer that does not know the stream yet. Microsoft counts a game about half a minute after its end: while the hours are on the screen they are asked for 30 s after it and once more after 90 s, otherwise when they are next shown |
| `xbox/XboxGameFacts.kt` | Ratings and time to beat of a cloud game, through the PC side's `GameMetadataStore` with records of its own. An entry counts only with the same name and a studio or year that agrees; asked by the English name, for one game at a time |
| `xbox/XboxGameFacts.kt · XboxPlayed` | The time played from the cloud: the PC side's `PlaytimeTracker` and `PlaytimeStore` in the file `xbox_playtime`, per account and product id, from the first picture until the stream ends. It is not part of the profile's streaming time |
| `xbox/XboxAccount.kt` | The sign-in and the account's consoles: asked for when the app starts, on Refresh, and when the side shows (also back from a stream or another app) after a list that did not come or once it is five minutes old |
| `shell/xbox/XboxWorld.kt` | What the XBOX side reads: the account, the consoles, the player (`XboxSource`) |
| `shell/xbox/XboxStart.kt`, `XboxHalves.kt`, `XboxAccountCircle.kt` | The XBOX side, the switch between its halves, the consoles' row and the account |
| `shell/xbox/XboxCloudScreen.kt` | The cloud's page (`Screen.XboxCloud`): the player's strip, the box with the games played last, the tabs and the grid; what B, X, Y, L1 / R1 and L2 / R2 do there, and what the shell's bars say (`XboxCloudBar`) |
| `shell/xbox/XboxCloudState.kt`, `XboxCloudCatalog.kt`, `XboxCloudLayout.kt` | The page's filter, list and focus, kept while the app runs, and what waits until the player is at the top; what a filter and the search leave; where everything stands and where the page rests |
| `shell/xbox/XboxCloudWays.kt` | The ways to play a game, from the cloud or on each of the consoles: which can be pressed, where the focus begins, what each says, the start card's rows. The way used last is kept per game (`CloudWayMemory`), without the console's id |
| `shell/xbox/XboxCloudCovers.kt`, `XboxCloudHead.kt`, `XboxCloudSheets.kt`, `XboxCloudOpening.kt`, `XboxCloudInfo.kt`, `XboxCloudPictures.kt` | Covers and wide cards with "X Game info"; the strip, the box and the tools; the filter and the start card (`Layer.XboxCloud`); the first opening; a game's own page from Game info's parts; the decoded pictures |
| `shell/xbox/XboxStartFocus.kt`, `XboxLines.kt` | Where the focus goes on that side; what a console's line, the list of consoles and the account say |
| `shell/TriggerPulls.kt` | One step per pull of a trigger, sent as a key, an axis or both |
| `shell/xbox/XboxPages.kt`, `XboxHandOver.kt` | Sign-in, consoles, problems; where play and the library begin |
| `LogoMark` | The Delos ring and orbiting moon that the launcher icon repeats |
| `tools/icon/generate_launcher.py` | Rebuilds the launcher vectors, the legacy PNGs and the previews |
| `Profiles.kt` | The avatars' slugs and hues (`Avatar.hue`) that the importer must match |
| `app/src/main/assets/avatars/avatars.json` | `c0`/`c1` background colors of the imported avatars, keyed by the slug |
| `app/src/main/assets/avatars/<slug>.webp` | The avatar illustrations |
| `tools/avatars/import.py` | Importer of the generated avatar images; holds the `HUE_HINTS` table |
| `tools/avatars/generate.py` | Procedural fallback illustrations of the first twelve avatars |
| `tools/avatars/test_import.py` | Unit test of the importer |
| `HeroBitmap.dominantHues` | Dominant-hue detection shared with the cover colors of the game tiles |
| `LogoRow` | A row of the avatar picker, lined up with the status bar |
| `shell/ui/HyperspaceConfig.kt` | Native constants of the hyperspace tunnel |
| `LaunchTunnel.kt` | The six tunnels and which one comes next |
| `TunnelRenderer.android.kt`, `TunnelScenes.android.kt` | The tunnels in OpenGL ES 3 and their shaders |
| `LaunchTunnelScene.android.kt` | A tunnel in a window; the desktop's twin draws through its host's OpenGL (`TunnelHost`, DELOS for Linux: `LinuxTunnelRenderer.kt`) |
| `HyperspaceTunnel.kt` | The classic tunnel as one AGSL/SkSL shader: Linux where a start may be an HDR stream's or OpenGL is missing, and the benchmark's measure on Android |
| `docs/prototype/delos-gui.html` | Holds an older launch-loader drawing that does not show the tunnel |
| `DelosStreamActivity` | Calls `PlaytimeTracker` at the stream's state changes |
| `PlaytimeTracker` | Pure logic of the streaming time, with an injected monotonic clock |
| `PlaytimeStore` | Stores and reads the totals and timestamps; `changes` counts every addition |
| `PlaytimeFormat` | Formats the amount as number and unit; `localeOf(resources)` gives the locale |
| `LastStreamed` | Formats the last-streamed value |
| `ProfileStore.currentId` | The current profile id |
| `InfoBar.kt` | The info row |
| `PlaytimeBlock.kt` | The block and `StatDivider` |
| `HomeStandardInfo.kt` and `HomeCompactLayout.kt` | The numbers of the layout |
| `PlaytimeFit`, `BadgesFit` | The fit rule, with `InfoBar` |
| `MarqueeContent`, `MarqueeMotion.bounceOffset` | Scrolling of the badges in the `bounce` mode |

## Verification

| Test | What it enforces |
|---|---|
| `tools/avatars/test_import.py` | The color rule, the hint table and that the importer's slugs and hues match `Profiles.kt` |
| `PlaytimeStoreTest`, `LastStreamedTest` | With the JVM default set to US, the texts still get the language of the resources |
| `RemoteInputLaunchTest` | Both Remote Input entries are known by their UUID in either case and start without quitting the running app |
| `InputOnlyTest`, `InputOnlyMessageRenderTest` | Remote Input: the loader's end, the dropped picture, what is off, and the message's place, whole on every panel and out of the way of touches |
| `MarqueeMotionTest` | `MarqueeMotion.bounceOffset` |

The avatar test is run by hand from the repository root:

```
python3 -m unittest tools/avatars/test_import.py
```

### Trying the stat block without streaming

1. The keys under [Settings](#settings) can be written with `adb shell run-as <package> ...` into the preferences XML.
2. The file is `shared_prefs/ui_profile_<id>.xml`, or the default preferences file when no profile exists.
3. A total is written as `<long name="ui_playtime_<uuid>_<appId>" value="73440000" />` (20.4 h).
4. The last-streamed value is written in epoch milliseconds.

### Not verified

The checks that apply to every GUI document are in [GUI.md](../GUI.md#not-verified).

## Related

- [GUI.md](../GUI.md): index of the GUI documents.
- [ARTWORK.md](ARTWORK.md): SteamGridDB covers, logos and hero backgrounds.
- [LAUNCH_TRANSITION.md](../LAUNCH_TRANSITION.md): the launch transition.
- [SCREEN_SHAPES.md](SCREEN_SHAPES.md): standard and compact stages.
- [CONTROLS_AND_TEXT.md](CONTROLS_AND_TEXT.md): text that does not fit.
- [#13](https://github.com/DELOS-STREAM/DELOS-android/issues/13) and [#14](https://github.com/DELOS-STREAM/DELOS-android/issues/14):
  game-window readiness and its proposed host protocol.
- [#62](https://github.com/DELOS-STREAM/DELOS-android/issues/62): the hyperspace launch effect.
- Issue #85: the stat block on the home screen.
