# DELOS Geranos, the touch controls

## Purpose

DELOS Geranos is the touch gamepad of DELOS: a stick and buttons on the screen, made for playing 3D games on a phone or a tablet. It is the only one
(owner, 2026-12-29; it took the place of the free on-screen layout with movable buttons) and a **Beta**, tuned from players' feedback. The name is always
shown with the plain description "Touch controls".

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Layouts, touch rules, what is sent to the PC, settings, what came over from the old on-screen gamepad | The Full keyboard: [FULL_KEYBOARD.md](FULL_KEYBOARD.md) |
| The Android overlay | The look of a control (`OscStyle`): [../DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md) |

## Design

### Layouts (`GeranosLayout`)

Sizes are physical, in millimetres along the thumb's arc from the lower right corner (`panelMmPerDp`, else 160 dpi). A screen without room for
the chosen size gets smaller controls (`GeranosLayout.scale`), never overlapping ones. Display cutouts are left free.

**100 % is what suits the window** (owner, 2026-12-30; rule L20 of [../DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md)): the same size on every phone and handheld (short side up to
100 mm), 1.6 times that on a 13 inch iPad (199 mm), in between by the short side without a jump (`GeranosLayout.base`): 1.11 at 8.8 inch, 1.29 at 10, 1.36 at 11. It follows the window, so
a split screen and the second display of a foldable have their own.

**L3 and R3** (Clean and All buttons) stand as a short row, R3 left of L3, right above the topmost button of the fan's outer half circle, with the air of the half circles
(3.4 mm at 100 %). They are part of the right hand's group: the statistics never move them alone. Where the height has no room for that, under the top row
and one line of the Compact statistics (6 mm), the row stands beside that button on the free side, and only where neither fits at the top edge.

**The drawer's button** of Clean, the three dots, stands in the same row (owner, 2026-12-30), in its middle straight over the fan's topmost button and in one place whether the drawer is open
or closed; R3 appears to its left and L3 to its right. A swipe that starts on it turns the camera, so it opens the drawer when the finger lifts or rests, as every button of the fan. Where the
row of three has no room above the fan (under 63 mm of height at 100 %: a 5 inch phone; larger sizes on taller ones) all three stand at the top edge, the dots in the corner.

**The layout has priority** (owner, 2026-12-27; rule L19 of [../DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md)): it rests on research, so statistics, hints and buttons adapt to it and
not the other way round.

The one exception (owner, 2026-12-29) is the **Compact statistics**: they always lie at the very top over the full width, exactly as without touch controls,
and the controls make room (`GeranosLayout.withRoom`). Each step goes only as far as needed, and the next one follows only where it does not do:

| Step | What changes | What stays |
|---|---|---|
| 1 | The controls at the top edge go straight down, 24 stage px under the statistics: Back, Guide, Start and the touchpad (L3, R3 and the drawer's button only where they stand there); like a gamepad LT/LB and RT/RB with them | Every place from left to right, the thumb's arc, the D-pad, both sticks, the camera |
| 2 | RT and RB (LT and LB) close up, so RB is as far from RT as from Y. No control that made room is under 1.3 mm from another, unless a small screen has them closer anyway | The same |
| 3 | The air under the statistics shrinks from 24 to 12 stage px | The same |
| 4 | The whole layout gets smaller | The controls' order |

Like a gamepad at 100 % on a 20:9 phone step 1 does down to a screen 66.6 mm high (6.4 inch), step 2 to 64.8, step 3 to 64.0; a 6.1 inch phone gets 3 % smaller
controls. In the other layouts step 4 needs large controls (130 %) on a phone, 3 to 7 %, or large statistics (120 %) on a 5 inch one, up to 12 %.

The controls move when the statistics come, change their size or go (they return once the statistics have gone), gliding over `Motion.FADE`, at once with reduced
motion. A finger finds them at the new place from the first frame, and a held control stays held. The room comes from the statistics alone (`compactStatsRoom`),
never from where the controls are. The running row can be swiped, as without touch controls.

The **Full statistics** move no control. They keep 24 stage px to every control that shows, the sticks at rest and the open drawer included
(`StatsPlace.kt · statsPlace`). Where their corner is not free they take the nearest free place in its half of the screen, else the compact form with the running row as its
second line, on that side in the topmost free row that holds three or four pinned readings; there the sign and the running row stay where they fit, then the gaps shrink, the
labels get short and readings leave (at least one stays). The change is a fade-through (`StatsPlacing`), so they cross no control, and a finger on them belongs to DELOS Geranos.

The text and the player's size stay. Under the open stream menu, which covers the controls, the statistics have their own place.

| Layout | On the screen | Camera |
|---|---|---|
| Clean (default) | Floating stick, A B X Y, RT, LT and the drawer's button; the drawer shows the rest at fixed places (L3 and R3 beside the drawer's button) and closes 4 s after the last use | Free space on the right |
| All buttons | Every button around the camera's area | Free space on the right |
| Like a gamepad | Two fixed sticks, the D-pad and the buttons in a pad's places; a finger slides between the face buttons | The right stick |

The face buttons keep a pad's order (Y up, A down, X left, B right) bent along the arc. One button is large and next to the thumb: A, X or RT. A
hidden button's place belongs to the camera. A pinned button and one that is down stay out of the drawer. A PlayStation stream has the DualSense's
glyphs and a button that is the touchpad.

### Touch rules (`GeranosTouch`)

1. One owner of every finger; a finger keeps its job until it lifts.
2. **A swipe never presses.** A finger that lands on a button waits up to 110 ms (180 ms within 450 ms of a camera swipe). It presses when it lifts
   within 3.5 mm, or when it is still within 2 mm after the wait. Otherwise it only turns the camera. Price: a held button goes down 110 ms late, a
   tapped one when the finger lifts. RT as the large button is the exception and presses at once.
3. A button that is held and then dragged stays down while its finger turns the camera.
4. LT, LB and L3 latch: a tap keeps them down until the next tap, a hold works as usual. Two thumbs cannot hold them and play.
5. A press lasts at least 60 ms, so no game misses it between two frames.
6. The touchpad's button (PlayStation) is the console's whole touchpad, as wide as the button. The finger reaches the console with the touch and moves there with it. A
   tap (under 250 ms) clicks as it lifts, a finger that rests holds the click, one that has moved more than 2 mm never clicks. The finger leaves the pad after its click.
   A layout that moves meanwhile does not move the finger over the pad. One finger at a time.
7. Every finger on the stream belongs to DELOS Geranos while it is shown, so **Touchscreen as touchpad** of the PlayStation settings does nothing then.
8. When the layout moves for the statistics, a resting finger keeps its button, whatever lies under it now; it slides to another only after its own 2 mm.
9. The stick appears under the thumb, follows it lazily past 10 mm and has a dead zone of 1 mm.
10. **The stream menu's swipe up** begins only in the free middle of the bottom edge (owner, 2026-12-30): in a strip 12 mm high (at least 6 mm above what the system keeps), right of the
    stick with its reach (its edge and 8 mm), left of the right hand's leftmost visible button; like a gamepad between the D-pad and the right stick. A touch on a visible button
    (1.5 mm around it too) is always the button's. A first finger that lands in the middle is no finger of DELOS Geranos; every other one is, and never opens the menu.
    **Every screen and layout has such a place**, since a player with nothing but touch has no other sure way. Where it would be under 10 mm wide it goes on around the
    D-pad up to the fan's lowest button (All buttons on a 5 inch phone, a 4:3 or square screen, half a 13 inch tablet), and like a gamepad up to 6 mm above L3 and R3 (on
    everything but tablets). On a square cover it is down to 5 mm wide.

### Camera (`OwedTurn`)

A swipe's **distance** becomes owed turn, paid down through the right stick, so the same swipe turns the same angle whether it is fast or slow (60 mm are
one second of full stick; vertical is half). A reversal forgets what is still owed; after the finger lifts at most 0.1 s of turn follows. The stick starts at
the game's dead zone (25 %, a setting). With **Mouse** the swipe is sent as mouse movement (12 counts a mm) instead; a PlayStation stream always uses the
stick.

### Sending (`GeranosControls`)

The state goes out with the touch that changes it and once per display frame while something moves, through `ControllerHandler.reportOscState`. After the last
change it is repeated three times, 25 ms apart, so a lost packet leaves nothing held. The stream menu, a lost window, Picture-in-Picture and a hidden overlay let
everything go. The stream menu asks for each first finger whether it is its own (`GeranosControls.beginsMenuSwipe`) before the overlay sees it.

The frames go on while a finger is down, for its deadlines; the picture is drawn again only when it changed (`redraw`): a control pressed, released or latched,
a stick moved, or the controls on their way. A resting finger and a turn of the camera draw nothing. Test: `GeranosRedrawTest`.

`GeranosControls.watch` tells where the visible controls stand, only when that changes (another layout or size, the drawer, a held extra button, shown or
hidden, `makeRoom` for the statistics), never for a touch alone.

### Colours (`OscStyle`)

Whatever is pressed or held wears the main colour of the stream's platform: the profile's palette for a PC, PlayStation's blue, XBOX's green (a console and the
cloud).

### In the stream menu (`MenuPage.TOUCH`)

The **Touch** tile (touchscreens only) opens the same rows as Settings (`GeranosPrefs.rows` and `SettingsCatalog`; Rumble feel opens the presets' page, `MenuPage.TOUCH_RUMBLE`), applied to the running controls at once and
kept for the game, or in the PlayStation settings on a console. The stream stays sharp behind the page, so the player sees the change. Its switch
shows and hides the controls of the running stream, see the next section. More has no row of its own for them.

### With and without a gamepad (`GeranosPresence`, `GeranosOnStream`)

**Only without a gamepad** (owner, 2026-12-30; `checkbox_geranos_only_without_controller`, on unless changed) stands right under the switch. On, the controls are over the stream
while no gamepad is there, on every platform and all the time, not only at the start; off, they are there whenever DELOS Geranos is on.

| What happens | What the controls do |
|---|---|
| A gamepad comes | They let everything go, then shrink away at once |
| The last gamepad goes | They grow in after 2 s (`GeranosPresence.SETTLE_MS`). One that is back by then changes nothing: the DELOS USB driver takes a gamepad over from Android, Bluetooth drops for a moment |
| The stream starts with a USB gamepad only the DELOS driver can run | They wait the same 2 s for it |
| The stream menu's switch, with a gamepad there | It shows them at once, until the next time a gamepad comes or goes. Hiding them again leaves the stored switch on, so they still come without the gamepad |
| The rule itself is changed in the stream menu | It counts at once |
| Picture-in-Picture | They stay away and follow the rule afterwards |

A gamepad is an input device with a joystick's X and Y axes or one the DELOS USB driver runs (`ControllerHandler.getControllers`); a keyboard, a remote, a mouse, a touchpad and a
sensor that only claims a gamepad's buttons are none.

**Player 1.** The controls are player 1. A gamepad that comes while they are takes him over, and until its first input the PC is still told that player 1 is there. When it goes and
the controls follow, he stays as well, so the PC neither loses nor doubles him. The price: a PC keeps the pad it made for the controls, so a DualSense that takes over
has no gyroscope, touchpad or PlayStation buttons there until the next stream; a new pad would show the game a disconnected controller. Where another gamepad plays on, the place is free as without DELOS Geranos.

The entrance is the drawer's: every control grows from 70 % of its size as it fades in, about 200 ms, and the exit is the way back. On the way out they take no finger and no
room, so the statistics are free at once. With reduced motion both happen at once.

### Settings (`GeranosPrefs`, Settings → Controls → DELOS Geranos)

The switch **DELOS Geranos** turns the touch gamepad on and shows its rows: only without a gamepad, layout, always visible buttons (Clean), large button, camera, sensitivity,
vertical inversion, the game's dead zone (right stick only), size, opacity (also in the stream menu), tap to hold and vibration. All of them can differ per
game.

**Vibration** (owner, 2026-12-29), the last rows, the same in Settings and in the stream menu: **Vibrate on touch** is the tick of a button alone, **Game
vibration** the game's rumble on this device while no gamepad is there. While it is on, **Rumble feel** and **Device rumble strength** follow it: the settings of
the vibration section themselves, one stored value in two places (`GeranosPrefs.PLACES`, `SettingSpec.row`). A device without a motor has none of the three, one
without amplitude control no strength; with Gamepad rumble off they rest. `ControllerHandler.rumbleDevice` plays it through the feel (docs/RUMBLE.md) and the
strength; a change of the switch or the strength reaches a rumble the game holds at once, a new feel the game's next value. The tick is left out while the motor plays
the game's rumble: it would end it.

A console takes no mouse: its settings and
its stream menu have no camera row, the camera is always the right stick, and a `mouse` stored for a console is deleted when its settings are opened.

### What came over from the old on-screen gamepad (`GeranosMigration`)

At every start (`DelosApplication`) the default preferences, every profile and the linked stream profiles (`files/profiles`, the one place Android's backup
brings back) are looked through for the old keys; a console's settings when they are opened. Only the old keys say that something is left to do, so a
second run changes nothing.

| Stored for the old gamepad | Becomes |
|---|---|
| On or off, in a profile or for one game | DELOS Geranos on or off, unless that is stored already |
| Opacity and vibration the player had changed (a game's own always count) | DELOS Geranos' opacity, and vibration on touch and of the game, unless stored already or DELOS Geranos was on |
| Hide with a gamepad, turned off by the player (a game's own value always counts) | Only without a gamepad off, as for opacity and vibration |
| Only L3 and R3, Guide button, floating sticks and their background, moved buttons | Deleted |

The same run carries the size over (`seekbar_geranos_size`, percent of one size for every screen, to `seekbar_geranos_scale`, percent of what suits the screen): a size the player had set
stays as large in the hand on this device's screen, to the slider's nearest step and within its 80 to 130 %; 100 stays 100, so an unchanged size grows on a tablet.

## Verification

| What | How |
|---|---|
| Touch rules, camera, latches, drawer, the touchpad's finger, layouts on six shapes and three sizes | `GeranosTouchTest` |
| The size on thirteen real windows, L3 and R3 beside the fan, every other control where it stood, the group under the statistics, where the menu's swipe begins | `GeranosReachTest` |
| Which rows show | `GeranosPrefsTest` |
| A gamepad that comes, goes, is back in time or stays beside them; the menu's switch, Picture-in-Picture | `GeranosPresenceTest`, `GeranosOnStreamTest`; the entrance, the exit and what is let go: `GeranosControlsTest` |
| What counts as a gamepad, the USB driver's takeover, who player 1 is | `TouchControlsPlayerTest` |
| What came over from the old on-screen gamepad: on, off, never set, already set, per game, a second run, a backup of an older version, consoles | `GeranosMigrationTest` |
| The statistics beside the controls: every layout, size and corner on ten screens, the room for the compact ones and its steps | `StatsPlaceTest`; `GeranosControlsTest` for what the controls tell and that a held one stays held |
| The same on an emulator, with the real overlay | `StatsBenchActivity` with `--es overlay full\|compact --es geranos clean\|action\|gamepad` (its comment lists the rest) |
| A pressed control wears the stream's platform: PC with its palette, PlayStation, XBOX, one after another | `OscStyleTest` |
| The look | Previews `osc_preview` and `settings` with `--es preview_geranos clean\|action\|gamepad` |

### Not verified

- Real gamepads that come and go in a stream: how long a USB takeover and a Bluetooth drop last, and whether a game notices anything of player 1.
- Reach and the menu's swipe in a hand on a real tablet; the sizes between a phone and a 13 inch iPad are a straight line between two that were tried.
- A foldable carries a set size over for the display it was started on.
- How the camera feels in games with their own acceleration or a large dead zone.
- The numbers above are starting values from one owner's trial and a simulated game, to be tuned from players' feedback.
- Swapped face buttons (the setting for physical gamepads) do not apply to these controls.
- The takeover from the old on-screen gamepad on a player's device with settings grown over many versions.

## Related

- DELOS for Apple has it on iPhone and iPad: `docs/ARCHITECTURE.md` of DELOS-apple, section "DELOS Geranos, the touch controls".
- DELOS for Linux: the same touch rules, layouts, settings and takeover (shared files); the view is a Compose layer around the stream's picture
  (`shell-desktop`, `GeranosControls.kt` and `OscStyle.kt`): every finger is its, the mouse goes past it to the picture. It needs a touch screen
  and follows the rule above by itself (`TouchControlsOnStream`): on a Steam Deck, whose own controls are a gamepad, only the stream menu's Touch tile
  or the rule turned off brings it. A computer has no vibration motor, so the rows about it are left out. `GeranosLayerTest`, `TouchControlsOnStreamTest`, `GeranosMigrationDesktopTest`.
