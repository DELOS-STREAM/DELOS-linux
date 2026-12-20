# Linux desktop interface parity

The Android interface is the visual and behavioral reference.

**Since December 2026 the interface is shared, not adapted:** DELOS for Linux compiles Android's shell sources directly (the
files listed in `shell-desktop/shared-sources.txt` of DELOS-android, merged with Android `main`), so every screen, setting,
metadata view, filter, search and help is Android's own code. What Linux still lacks is only what its platform layer does not
provide; it is listed in `shell-desktop/.../settings/SettingsDevice.kt` (`platformUnported*`) and in the PyroWave notes below.
The milestone notes after this paragraph describe the earlier adaptation (Android `970cc272`, 2026-11-29) and are kept as history.
The matching screen and design references are `HomeScreen.kt`,
`DeviceScreens.kt`, `ui/Controls.kt`, `docs/GUI.md`,
`docs/gui/SHELL_ARCHITECTURE.md`, `docs/gui/START_AND_HOME.md`,
`docs/gui/SCREEN_SHAPES.md`, `docs/gui/MOTION_AND_COLORS.md`,
`docs/gui/CONTROLS_AND_TEXT.md`, and `docs/SETTINGS.md`.

## Reuse and adaptation

`linux-desktop/build.gradle.kts` compiles selected original Kotlin design
sources and layout models from `app/src/main/java`; generated copies remain
under `build/`. The desktop shell uses the original palette, motion, stage,
home-cover geometry, typefaces, Phosphor icon fonts and shader sources. The
Android screens themselves depend on Android resources, shell state and
services, so the live desktop screens remain thin platform adapters using the
same Compose foundation/UI patterns and shared geometry instead of maintaining
an Android SDK dependency in the desktop build.

## Parity implemented in this UI milestone

- Host selection uses Android's centered circle-device visual language,
  focus ring and online status marker; live discovery, paired/offline state,
  manual address validation, refresh, settings and exit actions remain wired.
- The live host library follows the Android home hierarchy: DELOS/host header,
  centered settings/profile/devices actions, selected-game title and truthful
  host metadata, a selected-artwork background that crossfades and blurs, and a
  horizontal cover shelf using the shared 300×450 and first-wide cover geometry.
- Focused covers animate with the DELOS palette's primary accent ring and lift;
  RUNNING status, Xbox A launch prompt and keyboard navigation remain visible.
  Raw GameStream IDs and redundant HDR/technical metadata have been removed from
  library cards. Selected artwork is more visible and the title-to-shelf gap is
  reduced. Selecting a profile from the home header applies its saved theme.
- Settings use Android's Stream, Display, Audio, Controls, Appearance, Covers,
  Devices and About categories. Only Linux capabilities that currently exist
  are exposed as controls; provider and device features still missing on Linux
  are described as unavailable rather than represented by fake settings.
- The touch screen over a stream follows Android's touchscreen modes with
  Android's own touch contexts (`streaming/StreamTouch.kt`): multi-touch sends
  real touches to the PC (the mouse where the PC takes none), the mouse modes
  make a long press a right click and a second finger scroll, the trackpad
  modes move the mouse, and 3, 4 and 5 fingers tapped together open the
  keyboard, the Full keyboard and the stream menu. The stream menu offers the
  mode where a touch screen is registered, and Settings find the touch screen
  by the same rule as the input (the Steam Deck's FTS3528 included).
- The on-screen controls are Android's VirtualController ported to the stream
  window's Compose overlay (`com.limelight.binding.input.virtual_controller`,
  `streaming/VirtualControllerOverlay.kt`): the same elements, labels and
  PlayStation glyphs, Android's `OscDefaultLayout`/`OscPlacement` compiled as
  they are, the profile's saved layout (`OSC`, `layout.global`), the layout
  editor behind the gear and player 1's input fused natively with the pad
  that is player 1 (`sdl_controller.cpp`, ControllerHandler.reportOscState).
  They take touches only, and appear on a computer with a touch screen.
  Their rows and the stream menu's tile stay hidden until the shared
  `SettingsDevice`/`StreamMenu` offer them (`NativeStream`'s
  `toggleVirtualController`, `isVirtualControllerShown` and
  `setVirtualControllerOpacity` are there for that). The touchpad's trackpad
  settings, the touch sensitivity of direct touches and the zoom memory are
  hidden through `SettingsCapabilities.hidden` (`platformUnportedKeys`).

## Remaining parity work

The Linux flow is not yet pixel- or behavior-equivalent to Android. In
particular, SteamGridDB/IGDB metadata, artwork kinds (separate cover/logo/hero),
game overview and filters, original animated artwork formats, full profile
avatar management, Android context menus and settings catalog/help/search are
not yet ported. The background currently uses the available host box-art image
as a blurred hero fallback. Focus colors follow the selected official DELOS
palette. Real graphical comparison at 1080p, television distances, ultrawide
windows and Steam Deck sizes remains necessary.

PyroWave decodes on the computer's own Vulkan device (`linux-desktop/src/native/pyrowave_video.cpp`, Android's
feature probe, decoder set-up, framing and `planar_csc` shader) and hands RGBA8 images to the window's GL without a copy
(OPAQUE_FD memory, `GL_EXT_memory_object_fd`, the same import check as VA-API frames), or 4:2:0 planes to the CPU path
where the GL cannot read them. An HDR stream (HDR on, an HDR10 display: the HDR stream window) offers PyroWave HDR10 in
4:2:0 as Android's `PyroWaveFormats` does; its frames go to the HDR presenter as 4:2:0 planes (`yuv420p16` from the decoder's
R16 planes for a 10-bit stream), tagged BT.2020 PQ while the PC is in HDR mode as Android's renderer passes them through, and
the presenter uploads them to its own Vulkan device (the planes pass through the CPU: PyroWave's device does not share its
images with libplacebo's). Not ported yet:

- PyroWave's own upscaler passes (SGSR 1/2, Sharpen only) where the presenter has no DELOS output; DELOS Pearl and Tide ship on
  Linux since 1.7.0 and their rows show wherever the presenter reports the DELOS output (`SettingsDevice.kt`).
- Android's launch-arrival transition inside the PyroWave renderer.

## Validation

The desktop test suite covers host selection, library activation, input focus,
screens and rendering under headless Compose. Passing headless tests does not
establish screenshot parity or physical display/controller usability; those
still need visual testing in the CachyOS Wayland session.
