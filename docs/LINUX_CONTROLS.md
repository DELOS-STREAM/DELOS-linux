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

## Touch screen

A one-finger swipe up that starts in the band 18 % of the height above the bottom edge (not in the lowest 24 dp) and goes up by
12 % of the height, more up than sideways, opens the stream menu (Android's `StreamMenuSwipe`, unless turned off in the settings).
