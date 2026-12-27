# DELOS Geranos, the touch controls

## Purpose

DELOS Geranos is the on-screen gamepad made for playing 3D games on a phone or a tablet. It is a **Beta** beside the free on-screen layout
(`binding/input/virtual_controller/`) until players confirm it covers their games; then it replaces it. The name is always shown with the plain
description "Touch controls".

## Scope

| Covered here | Specified elsewhere |
|---|---|
| Layouts, touch rules, what is sent to the PC, settings | The free on-screen layout and its editor: [CONTROLS_AND_TEXT.md](CONTROLS_AND_TEXT.md) |
| The Android overlay | The look of a control (`OscStyle`): [../DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md) |

## Design

### Layouts (`GeranosLayout`)

Sizes are physical, in millimetres along the thumb's arc from the lower right corner (`panelMmPerDp`, else 160 dpi). A screen without room for
the chosen size gets smaller controls (`GeranosLayout.scale`), never overlapping ones. Display cutouts are left free.

**The layout has priority** (owner, 2026-12-27; rule L19 of [../DESIGN_SYSTEM.md](../DESIGN_SYSTEM.md)): it rests on research, so statistics, hints and buttons adapt to it and
never the other way round.

The statistics (`StatsPlace.kt · statsPlace`) keep 24 stage px to every control that shows, the sticks at rest and the open drawer included. Where their
own place is not free:

| Statistics | What they do, in this order |
|---|---|
| Compact | The topmost free row in the upper half that holds three or four pinned readings, at the top edge still as the notch, lower down as a plate that is round on every side. The sign and the running row stay where they fit; then the gaps shrink, the labels get short and readings leave (at least one stays) |
| Full | The nearest free place in its corner's half of the screen, else the compact form with the running row as its second line, on that side where the row has room |

The text and the player's size stay. The change is a fade-through (`StatsPlacing`), so the statistics cross no control. A finger on them belongs to DELOS
Geranos: the running row cannot be swiped meanwhile. Under the open stream menu, which covers the controls, the statistics have their own place. The
free layout changes nothing.

| Layout | On the screen | Camera |
|---|---|---|
| Clean (default) | Floating stick, A B X Y, RT, LT and the drawer's button; the drawer shows the rest at fixed places and closes 4 s after the last use | Free space on the right |
| All buttons | Every button around the camera's area | Free space on the right |
| Like a gamepad | Two fixed sticks, the D-pad and the buttons in a pad's places; a finger slides between the face buttons | The right stick |

The face buttons keep a pad's order (Y up, A down, X left, B right) bent along the arc. One button is large and next to the thumb: A, X or RT. A
hidden button's place belongs to the camera. A pinned button and one that is down stay out of the drawer. A PlayStation stream has the DualSense's
glyphs and a button for the touchpad's click.

### Touch rules (`GeranosTouch`)

1. One owner of every finger; a finger keeps its job until it lifts.
2. **A swipe never presses.** A finger that lands on a button waits up to 110 ms (180 ms within 450 ms of a camera swipe). It presses when it lifts
   within 3.5 mm, or when it is still within 2 mm after the wait. Otherwise it only turns the camera. Price: a held button goes down 110 ms late, a
   tapped one when the finger lifts. RT as the large button is the exception and presses at once.
3. A button that is held and then dragged stays down while its finger turns the camera.
4. LT, LB and L3 latch: a tap keeps them down until the next tap, a hold works as usual. Two thumbs cannot hold them and play.
5. A press lasts at least 60 ms, so no game misses it between two frames.
6. The stick appears under the thumb, follows it lazily past 10 mm and has a dead zone of 1 mm.

### Camera (`OwedTurn`)

A swipe's **distance** becomes owed turn, paid down through the right stick, so the same swipe turns the same angle whether it is fast or slow (60 mm are
one second of full stick; vertical is half). A reversal forgets what is still owed; after the finger lifts at most 0.1 s of turn follows. The stick starts at
the game's dead zone (25 %, a setting). With **Mouse** the swipe is sent as mouse movement (12 counts a mm) instead; a PlayStation stream always uses the
stick.

### Sending (`GeranosControls`)

The state goes out with the touch that changes it and once per display frame while something moves, through `ControllerHandler.reportOscState`. After the last
change it is repeated three times, 25 ms apart, so a lost packet leaves nothing held. The stream menu, a lost window, Picture-in-Picture and a hidden overlay let
everything go. The stream menu's edge swipe is taken before the overlay sees it.

`GeranosControls.watch` tells where the visible controls stand, only when that changes (another layout or size, the drawer, a held extra button, shown or
hidden), never for a touch alone.

### In the stream menu (`MenuPage.TOUCH`)

The **Touch** tile (touchscreens only) opens the same rows as Settings (`GeranosPrefs.rows` and `SettingsCatalog`), applied to the running controls at once and
kept for the game, or in the PlayStation settings on a console. The stream stays sharp behind the page, so the player sees the change. With Geranos on, More
hides the free layout's rows.

### Settings (`GeranosPrefs`, Settings → Controls → Touch controls, the first section)

The switch **DELOS Geranos** hides every row of the free layout and shows its own: layout, always visible buttons (Clean), large button, camera, sensitivity,
vertical inversion, the game's dead zone (right stick only), size, opacity (also in the stream menu), tap to hold and vibration on touch. All of them can differ per
game. The controls are hidden while a gamepad is connected; the stream menu shows and hides them for the running stream.

## Verification

| What | How |
|---|---|
| Touch rules, camera, latches, drawer, layouts on six shapes and three sizes | `GeranosTouchTest` |
| Which rows show | `GeranosPrefsTest` |
| The statistics beside the controls: every layout, size and corner on seven screens | `StatsPlaceTest`; `GeranosControlsTest` for what the controls tell |
| The same on an emulator, with the real overlay | `StatsBenchActivity` with `--es overlay full\|compact --es geranos clean\|action\|gamepad` (its comment lists the rest) |
| The look | Previews `osc_preview` and `settings` with `--es preview_geranos clean\|action\|gamepad` |

### Not verified

- How the camera feels in games with their own acceleration or a large dead zone.
- The numbers above are starting values from one owner's trial and a simulated game, to be tuned from players' feedback.
- Swapped face buttons (the setting for physical gamepads) do not apply to these controls.

## Related

- DELOS for Apple has it on iPhone and iPad: `docs/ARCHITECTURE.md` of DELOS-apple, section "DELOS Geranos, the touch controls".
- DELOS for Linux has not ported it.
