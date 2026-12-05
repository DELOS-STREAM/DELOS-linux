// SPDX-License-Identifier: GPL-3.0-or-later
// The HDR stream window's place in the session (DELOS-STREAM/DELOS-linux#7): what the desktop needs so that the player never notices
// a second window. KDE Plasma: the window stays out of the task bar and the window switcher (org_kde_plasma_surface). gamescope: the
// brightness gamescope shows SDR windows at, so the stream's interface has exactly the brightness the DELOS window's has.
#include "hdr_session.h"

#include "plasma-shell-client-protocol.h"
#include "color-management-v1-client-protocol.h"

#include <SDL_syswm.h>
#include <wayland-client.h>

#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <atomic>
#include <cstring>
#include <fstream>
#include <string>

namespace {
void logLine(const char* format, ...) {
    std::va_list args;
    va_start(args, format);
    std::fprintf(stderr, "[DELOS HDR] ");
    std::vfprintf(stderr, format, args);
    std::fprintf(stderr, "\n");
    va_end(args);
}

/** The window's Plasma surface and its preferred image description, on a queue of its own (owner thread). */
struct PlasmaSurface {
    wl_display* display = nullptr;
    wl_event_queue* queue = nullptr;
    wl_display* wrapper = nullptr;
    wl_registry* registry = nullptr;
    org_kde_plasma_shell* shell = nullptr;
    org_kde_plasma_surface* surface = nullptr;
    uint32_t shellName = 0;
    uint32_t shellVersion = 0;
    wp_color_manager_v1* colourManager = nullptr;
    wp_color_management_surface_feedback_v1* feedback = nullptr;
    wp_image_description_v1* preferred = nullptr;
    uint32_t colourName = 0;
    uint32_t colourVersion = 0;
} g_plasma;

// The preferred image description being read (logged for EDR: its headroom above SDR white)
struct Description {
    uint32_t tf = 0;
    float reference = 0.0f;
    float targetMax = 0.0f;
} g_reading;

// The last description read in full, for preferredColour() on the presenter's thread
std::atomic<bool> g_known{false};
std::atomic<bool> g_sdr{false};
std::atomic<float> g_reference{0.0f};
std::atomic<float> g_targetMax{0.0f};

void global(void*, wl_registry*, uint32_t name, const char* interface, uint32_t version) {
    if (std::strcmp(interface, org_kde_plasma_shell_interface.name) == 0) {
        g_plasma.shellName = name;
        g_plasma.shellVersion = version;
    } else if (std::strcmp(interface, wp_color_manager_v1_interface.name) == 0) {
        g_plasma.colourName = name;
        g_plasma.colourVersion = version;
    }
}

void globalRemove(void*, wl_registry*, uint32_t) {}

const wl_registry_listener kRegistry = {global, globalRemove};

const char* transferName(uint32_t tf) {
    switch (tf) {
        case WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_ST2084_PQ: return "pq";
        case WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_HLG: return "hlg";
        case WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_GAMMA22: return "gamma2.2";
        case WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_EXT_LINEAR: return "linear";
        case WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_SRGB: return "srgb";
        default: return "other";
    }
}

// wp_image_description_info_v1: only the transfer function and the luminances matter here
void infoDone(void*, wp_image_description_info_v1* info) {
    wp_image_description_info_v1_destroy(info);
    // EDR: a desktop that shows SDR (gamma 2.2) with room above its SDR white has headroom = target max / reference
    logLine("the compositor's preferred colour for the stream window: transfer=%s reference=%.0f nits targetMax=%.0f nits headroom=%.2f",
        transferName(g_reading.tf), g_reading.reference, g_reading.targetMax,
        g_reading.reference > 0.0f ? g_reading.targetMax / g_reading.reference : 0.0f);
    g_sdr.store(g_reading.tf == WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_GAMMA22 || g_reading.tf == WP_COLOR_MANAGER_V1_TRANSFER_FUNCTION_SRGB);
    g_reference.store(g_reading.reference);
    g_targetMax.store(g_reading.targetMax);
    g_known.store(true);
}
void infoIcc(void*, wp_image_description_info_v1*, int32_t fd, uint32_t) { close(fd); }
void infoPrimaries(void*, wp_image_description_info_v1*, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t, int32_t) {}
void infoPrimariesNamed(void*, wp_image_description_info_v1*, uint32_t) {}
void infoTfPower(void*, wp_image_description_info_v1*, uint32_t) {}
void infoTfNamed(void*, wp_image_description_info_v1*, uint32_t tf) { g_reading.tf = tf; }
void infoLuminances(void*, wp_image_description_info_v1*, uint32_t, uint32_t, uint32_t reference) {
    g_reading.reference = static_cast<float>(reference);
}
void infoTargetLuminance(void*, wp_image_description_info_v1*, uint32_t, uint32_t max) { g_reading.targetMax = static_cast<float>(max); }
void infoMaxCll(void*, wp_image_description_info_v1*, uint32_t) {}
void infoMaxFall(void*, wp_image_description_info_v1*, uint32_t) {}
const wp_image_description_info_v1_listener kInfo = {infoDone, infoIcc, infoPrimaries, infoPrimariesNamed, infoTfPower, infoTfNamed,
    infoLuminances, infoPrimaries, infoTargetLuminance, infoMaxCll, infoMaxFall};

void readDescription(wp_image_description_v1* description) {
    g_reading = Description{};
    wp_image_description_info_v1_add_listener(wp_image_description_v1_get_information(description), &kInfo, nullptr);
}
void descriptionFailed(void*, wp_image_description_v1*, uint32_t, const char* message) {
    logLine("the compositor gave no preferred colour for the stream window: %s", message != nullptr ? message : "");
}
void descriptionReady(void*, wp_image_description_v1* description, uint32_t) { readDescription(description); }
void descriptionReady2(void*, wp_image_description_v1* description, uint32_t, uint32_t) { readDescription(description); }
const wp_image_description_v1_listener kDescription = {descriptionFailed, descriptionReady, descriptionReady2};

/** Asks for the window's preferred image description again (at the start, and whenever the compositor says it changed). */
void askPreferred() {
    if (g_plasma.preferred != nullptr) wp_image_description_v1_destroy(g_plasma.preferred);
    g_plasma.preferred = wp_color_management_surface_feedback_v1_get_preferred(g_plasma.feedback);
    wp_image_description_v1_add_listener(g_plasma.preferred, &kDescription, nullptr);
}
void preferredChanged(void*, wp_color_management_surface_feedback_v1*, uint32_t) { askPreferred(); }
void preferredChanged2(void*, wp_color_management_surface_feedback_v1*, uint32_t, uint32_t) { askPreferred(); }
const wp_color_management_surface_feedback_v1_listener kFeedback = {preferredChanged, preferredChanged2};
} // namespace

namespace DelosHdrSession {
PreferredColour preferredColour() {
    return {g_known.load(), g_sdr.load(), g_reference.load(), g_targetMax.load()};
}

void keepOutOfTaskbar(SDL_Window* window) {
    SDL_SysWMinfo info;
    SDL_VERSION(&info.version);
    if (window == nullptr || !SDL_GetWindowWMInfo(window, &info) || info.subsystem != SDL_SYSWM_WAYLAND) return;
    wl_display* display = info.info.wl.display;
    wl_surface* surface = info.info.wl.surface;
    if (display == nullptr || surface == nullptr) return;
    release();
    g_plasma.display = display;
    g_plasma.queue = wl_display_create_queue(display);
    g_plasma.wrapper = static_cast<wl_display*>(wl_proxy_create_wrapper(display));
    wl_proxy_set_queue(reinterpret_cast<wl_proxy*>(g_plasma.wrapper), g_plasma.queue);
    g_plasma.registry = wl_display_get_registry(g_plasma.wrapper);
    wl_registry_add_listener(g_plasma.registry, &kRegistry, nullptr);
    wl_display_roundtrip_queue(display, g_plasma.queue);
    // The compositor's preferred colour for the window: its SDR white (reference) and how bright it shows (target max)
    if (g_plasma.colourName != 0) {
        g_plasma.colourManager = static_cast<wp_color_manager_v1*>(wl_registry_bind(g_plasma.registry, g_plasma.colourName,
            &wp_color_manager_v1_interface, std::min<uint32_t>(g_plasma.colourVersion, 2)));
        g_plasma.feedback = wp_color_manager_v1_get_surface_feedback(g_plasma.colourManager, surface);
        wp_color_management_surface_feedback_v1_add_listener(g_plasma.feedback, &kFeedback, nullptr);
        askPreferred();
        // The description's ready, then its information
        wl_display_roundtrip_queue(display, g_plasma.queue);
        wl_display_roundtrip_queue(display, g_plasma.queue);
    }
    // set_skip_taskbar came in version 2, set_skip_switcher in 5
    if (g_plasma.shellName == 0 || g_plasma.shellVersion < 2) {
        logLine("the compositor has no Plasma shell: the stream window may show in the task bar");
        return;
    }
    const uint32_t version = std::min<uint32_t>(g_plasma.shellVersion, 8);
    g_plasma.shell = static_cast<org_kde_plasma_shell*>(
        wl_registry_bind(g_plasma.registry, g_plasma.shellName, &org_kde_plasma_shell_interface, version));
    g_plasma.surface = org_kde_plasma_shell_get_surface(g_plasma.shell, surface);
    org_kde_plasma_surface_set_skip_taskbar(g_plasma.surface, 1);
    if (version >= 5) org_kde_plasma_surface_set_skip_switcher(g_plasma.surface, 1);
    wl_display_roundtrip_queue(display, g_plasma.queue);
    logLine("the stream window stays out of the task bar%s (Plasma shell v%u)", version >= 5 ? " and the window switcher" : "", version);
}

void pump() {
    if (g_plasma.queue != nullptr) wl_display_dispatch_queue_pending(g_plasma.display, g_plasma.queue);
}

void release() {
    if (g_plasma.surface != nullptr) org_kde_plasma_surface_destroy(g_plasma.surface);
    if (g_plasma.preferred != nullptr) wp_image_description_v1_destroy(g_plasma.preferred);
    if (g_plasma.feedback != nullptr) wp_color_management_surface_feedback_v1_destroy(g_plasma.feedback);
    if (g_plasma.colourManager != nullptr) wp_color_manager_v1_destroy(g_plasma.colourManager);
    if (g_plasma.shell != nullptr) wl_proxy_destroy(reinterpret_cast<wl_proxy*>(g_plasma.shell));
    if (g_plasma.registry != nullptr) wl_registry_destroy(g_plasma.registry);
    if (g_plasma.wrapper != nullptr) wl_proxy_wrapper_destroy(g_plasma.wrapper);
    if (g_plasma.queue != nullptr) wl_event_queue_destroy(g_plasma.queue);
    g_plasma = PlasmaSurface{};
}

namespace {
/** libX11, opened at run time: only gamescope's root properties are read with it. */
struct X11 {
    void* library = nullptr;
    void* (*openDisplay)(const char*) = nullptr;
    int (*closeDisplay)(void*) = nullptr;
    unsigned long (*internAtom)(void*, const char*, int) = nullptr;
    int (*getWindowProperty)(void*, unsigned long, unsigned long, long, long, int, unsigned long, unsigned long*, int*, unsigned long*,
        unsigned long*, unsigned char**) = nullptr;
    int (*free)(void*) = nullptr;
    unsigned long (*defaultRootWindow)(void*) = nullptr;

    bool open() {
        library = dlopen("libX11.so.6", RTLD_NOW | RTLD_LOCAL);
        if (library == nullptr) return false;
        openDisplay = reinterpret_cast<decltype(openDisplay)>(dlsym(library, "XOpenDisplay"));
        closeDisplay = reinterpret_cast<decltype(closeDisplay)>(dlsym(library, "XCloseDisplay"));
        internAtom = reinterpret_cast<decltype(internAtom)>(dlsym(library, "XInternAtom"));
        getWindowProperty = reinterpret_cast<decltype(getWindowProperty)>(dlsym(library, "XGetWindowProperty"));
        free = reinterpret_cast<decltype(free)>(dlsym(library, "XFree"));
        defaultRootWindow = reinterpret_cast<decltype(defaultRootWindow)>(dlsym(library, "XDefaultRootWindow"));
        return openDisplay && closeDisplay && internAtom && getWindowProperty && free && defaultRootWindow;
    }

    ~X11() {
        if (library != nullptr) dlclose(library);
    }

    /** A 32-bit root window property of [display] ([found] whether it is set). */
    uint32_t rootProperty(void* display, const char* name, bool& found) {
        found = false;
        const unsigned long atom = internAtom(display, name, 1);
        if (atom == 0) return 0;
        unsigned long type = 0;
        int format = 0;
        unsigned long items = 0;
        unsigned long after = 0;
        unsigned char* data = nullptr;
        // AnyPropertyType is 0
        const int status = getWindowProperty(display, defaultRootWindow(display), atom, 0, 1, 0, 0, &type, &format, &items, &after, &data);
        uint32_t value = 0;
        if (status == 0 && data != nullptr && format == 32 && items >= 1) {
            value = static_cast<uint32_t>(*reinterpret_cast<unsigned long*>(data));
            found = true;
        }
        if (data != nullptr) free(data);
        return value;
    }
};

/** The Steam Deck OLED ("Galileo"; the LCD model is "Jupiter"). */
bool steamDeckOled() {
    std::ifstream file("/sys/class/dmi/id/product_name");
    std::string name;
    std::getline(file, name);
    return name.rfind("Galileo", 0) == 0;
}
} // namespace

float gamescopeSdrWhiteNits() {
    // SDL's GetGamescopeSDRWhiteLevel (SDL_x11modes.c, SDL 3.4): an external display gets PQ with SDR content at Steam's "SDR content
    // brightness" (a root property of gamescope's X display :0); the Steam Deck OLED panel is driven so that SDR white is a third of
    // its 1000-nit maximum, whatever the brightness slider says. Elsewhere it is not known.
    X11 x11;
    if (!x11.open()) return 0.0f;
    void* display = x11.openDisplay(":0");
    if (display == nullptr) return 0.0f;
    bool found = false;
    const bool external = x11.rootProperty(display, "GAMESCOPE_DISPLAY_IS_EXTERNAL", found) != 0 && found;
    float nits = 0.0f;
    if (external) {
        const uint32_t bits = x11.rootProperty(display, "GAMESCOPE_SDR_ON_HDR_CONTENT_BRIGHTNESS", found);
        if (found) std::memcpy(&nits, &bits, sizeof(nits));
    } else if (steamDeckOled()) {
        nits = kSteamDeckOledPeakNits / 3.0f;
    }
    x11.closeDisplay(display);
    return nits > 0.0f && nits < 10000.0f ? nits : 0.0f;
}
} // namespace DelosHdrSession
