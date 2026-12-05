// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <SDL.h>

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
 * gamescope: the brightness in nits it shows SDR windows at while it outputs HDR (Steam's SDR content brightness on an external
 * display, a third of the panel's maximum on the Steam Deck OLED), so the stream's interface is drawn as bright as the DELOS
 * window's; 0 when it is not known. Owner thread.
 */
float gamescopeSdrWhiteNits();
}
