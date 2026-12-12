// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <SDL.h>

#include <string>

/** The HDR stream window's place in the session: what each desktop needs so that the player never notices a second window. */
namespace DelosHdrSession {
/** The Steam Deck OLED panel's maximum brightness gamescope maps PQ to (SDL_x11modes.c). */
constexpr float kSteamDeckOledPeakNits = 1000.0f;

/**
 * KDE Plasma (a Wayland window): the stream window stays out of the task bar and the window switcher, through the Plasma shell's
 * surface (org_kde_plasma_surface); elsewhere nothing. Owner thread, once the window is made; [release] before it is destroyed.
 */
void keepOutOfTaskbar(SDL_Window* window);
void release();

/** Handles the compositor's news for the window (its preferred colour changed: the brightness slider, another output). Owner thread. */
void pump();

/**
 * The compositor's preferred colour for the stream window as last read (wp_color_management): whether one was read, whether it is
 * an SDR output (gamma 2.2 or sRGB: a desktop showing EDR, as KDE on the Steam Deck's panel, SteamOS#2353), its SDR white
 * ([reference]) and the brightest it shows ([targetMax]), in nits. Any thread.
 */
struct PreferredColour {
    bool known;
    bool sdr;
    float reference;
    float targetMax;
};
PreferredColour preferredColour();

/**
 * gamescope: the brightness in nits it shows SDR windows at while it outputs HDR (Steam's SDR content brightness on an external
 * display, a third of the panel's maximum on the Steam Deck OLED), so the stream's interface is drawn as bright as the DELOS
 * window's; 0 when it is not known. Owner thread.
 */
float gamescopeSdrWhiteNits();

/**
 * Whether a display here shows HDR (DELOS-linux: HDR is offered only on an HDR display, as Android's Display.getHdrCapabilities and
 * Apple's potential EDR decide). gamescope: its own HDR output decides (its WSI layer lists HDR10 only then). A desktop: the Steam
 * Deck OLED's panel (by its EDID) always; else the compositor's colour for each output (wp_color_management: an HDR mode, or room
 * above SDR white); without colour management, a connected display whose EDID lists PQ. [window]: the probe's SDL window. [report]
 * says what decided. Owner thread.
 */
struct DisplayHdr {
    bool capable;
    std::string report;
};
DisplayHdr displayHdr(SDL_Window* window, bool gamescope);
}
