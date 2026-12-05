# DELOS for Linux: controller shortcuts during a stream

The pad's own state reaches the PC through SDL (`linux-desktop/src/native/sdl_controller.cpp`); the shortcuts below are decided on
the client, 1:1 with Android's `ControllerHandler` (issue #102). Code: `PadMenuButtons.kt`, `StreamInput.kt`, `StreamTouchSwipe.kt`.

## Every pad (Android's rules)

| Input | Tap / short press | Hold |
| --- | --- | --- |
| Guide/Home | Opens the stream menu; the PC gets nothing | 500 ms: Guide on the PC until released |
| The device's own Back key (`KEYCODE_BACK`, not a pad's Select) | Opens the stream menu | 500 ms: Guide on the PC |
| Back with "Back opens Game Bar" | A short Guide pulse | 300 ms: Task View (Win+Tab) |
| Start, pressed twice quickly (second press within 200 ms of the first release, held 750 ms) | | Opens the stream menu |
| Start held 750 ms (with "Mouse emulation" on) | | Mouse emulation on or off |
| Start+Select on a pad without a Guide button | | Guide on the PC while both are held |

Select/View and Start always reach the PC as they are. In mouse emulation the PC sees the pad at rest; A and B are the left and
right mouse buttons, the sticks move the mouse or scroll ("Analog stick for scrolling"), the D-pad scrolls a notch, X held moves a
fixed amount and Y doubles it.

## Steam Deck built-in controller (Valve 28de:1205)

The Steam button belongs to Steam, so the four back buttons stand in for the shortcuts above. A press runs the shortcut; the back
buttons never reach the PC. The table is `PadMenuButtons.DECK_BACK_BUTTONS`.

| Back button | SDL | Stands in for |
| --- | --- | --- |
| R4 | PADDLE1 | Stream menu (Guide/Back tap, double Start) |
| L4 | PADDLE2 | Guide on the PC while held (holding Guide, Start+Select) |
| R5 | PADDLE3 | Mouse emulation on or off (holding Start) |
| L5 | PADDLE4 | Task View, Win+Tab ("Back opens Game Bar" hold) |

## Motion

With "Gamepad motion sensors" on, a pad with a gyroscope or accelerometer (DualSense, DualShock 4, Switch Pro, the Deck with Steam
Input off) announces them to the PC, and SDL's readings go to the PC at the rate the PC asks for (at most 200 Hz), the gyroscope
through the shared `GyroSmoother` at the "Gyro smoothing" strength (`PadMotion.kt`).

## PlayStation touchpad

A pad's touchpad is announced to the PC; its click is the pad's touchpad button and each finger a touch contact on it. With
"Touchpad as mouse" the first finger moves the PC's mouse instead (a full swipe across: 1200 pixels) and the click is also the left
mouse button.

## PlayStation stream

A console stream takes the pads itself: `sdl_controller.cpp` hands the forwarded state, arrivals, touchpad contacts and motion to
the shared `PsConnection` (`PsPadSink`) instead of moonlight-common-c, and nothing goes out as a mouse or a battery report. The
button mapping is Android's, from the same code (`ps/PsConnection.kt`): a PlayStation pad keeps its own buttons (Select is Create);
any other pad, the Deck's built-in controller included, has Select as a touchpad click on a tap and Create while held (500 ms),
and Guide as the PS button. On the Deck, R4 opens the stream menu and L4 is Guide (the PS button); R5 (mouse emulation) and L5
(Task View) do nothing, as a console has no mouse and no Windows. The touch screen is the DualSense touchpad when the PlayStation
setting says so, else off.

Limits on DELOS for Linux:
- Senkusha cannot set "don't fragment" on a Java 17 runtime (the option needs Java 19), so the stream keeps the default packet
  size instead of the measured one.
- The stream menu's picture scale applies live in the DELOS window, not in the HDR stream window (it keeps the mode it opened with).
- No session park: a Linux stream does not stop when its window loses the focus, so there is nothing to keep in the background.
- PSN sign-in reads the clipboard; under Steam's Game Mode copying from Steam's browser is untested.

## Touch screen

A one-finger swipe up that starts in the band 18 % of the height above the bottom edge (not in the lowest 24 dp) and goes up by
12 % of the height, more up than sideways, opens the stream menu (Android's `StreamMenuSwipe`, unless turned off in the settings).
