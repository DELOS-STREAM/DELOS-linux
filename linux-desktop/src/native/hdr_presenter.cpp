// SPDX-License-Identifier: GPL-3.0-or-later
// The HDR presenter (DELOS-STREAM/DELOS-linux#7): a stream window of its own whose Vulkan swapchain libplacebo draws the decoded
// frames into, in the display's HDR10 colour space where the window's surface offers it, with the stream's interface over them as a
// libplacebo overlay. The device choice, the swapchain, the frame mapping (pl_map_avframe_ex), the HDR metadata, the overlay and
// the pacing are ported from Moonlight Qt's Vulkan renderer (app/streaming/video/ffmpeg-renderers/plvk.cpp, GPL-3.0, Cameron Gutman
// and the Moonlight contributors). The video's effects (the menu's blur, the exit's zoom) follow the DELOS window's own
// (StreamScreen's video layer). Until the window shows, the frames become SDR pictures for the DELOS window, which runs the launch.
#include "hdr_presenter_api.h"
#include "hdr_presenter_smoke.h"

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/frame.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_drm.h>
#include <libavutil/mastering_display_metadata.h>
#include <libavutil/pixdesc.h>
}
// The helpers' code is in hdr_presenter_libav.c; here only their declarations (Moonlight Qt's plvk.cpp / plvk_c.c split)
#define PL_LIBAV_IMPLEMENTATION 0
#include <libplacebo/utils/libav.h>
#include <libplacebo/dispatch.h>
#include <libplacebo/log.h>
#include <libplacebo/renderer.h>
#include <libplacebo/shaders/custom.h>
#include <libplacebo/vulkan.h>

#include <SDL.h>
#include <SDL_vulkan.h>
#include <dlfcn.h>
#include <strings.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <mutex>
#include <set>
#include <string>
#include <thread>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;

uint64_t nowNanos() {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now().time_since_epoch()).count());
}

void logLine(const char* format, ...) {
    char message[768];
    va_list args;
    va_start(args, format);
    std::vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    std::fprintf(stderr, "[DELOS HDR] %s\n", message);
}

/** libplacebo's errors so far (its validation failures among them): the offscreen check expects none. */
std::atomic<int> placeboErrors{0};

void placeboLog(void*, pl_log_level level, const char* message) {
    // libplacebo's own notice that it masks unsupported extensions is noise (plvk.cpp's pl_log_cb drops it too)
    if (level == PL_LOG_WARN && std::strncmp(message, "Masking `", 9) == 0) return;
    if (level <= PL_LOG_ERR) placeboErrors.fetch_add(1, std::memory_order_relaxed);
    if (level <= PL_LOG_WARN) logLine("libplacebo: %s", message);
}

pl_log createLog() {
    pl_log_params params = pl_log_default_params;
    params.log_cb = placeboLog;
    params.log_level = PL_LOG_WARN;
    return pl_log_create(PL_API_VER, &params);
}

/**
 * The window system for the stream window. In gamescope (Steam Deck Game Mode, Steam's Big Picture session) an X11 window: gamescope's
 * Vulkan layer gives X11 surfaces its HDR colour spaces, while its Wayland path has none yet. On a Wayland desktop a native Wayland
 * window: an X11 (XWayland) window is never HDR. DELOS_HDR_VIDEO_DRIVER overrides it.
 */
std::string preferredVideoDriver() {
    if (const char* forced = std::getenv("DELOS_HDR_VIDEO_DRIVER"); forced != nullptr && forced[0] != '\0') return forced;
    const char* desktop = std::getenv("XDG_CURRENT_DESKTOP");
    if (std::getenv("GAMESCOPE_WAYLAND_DISPLAY") != nullptr || (desktop != nullptr && strcasestr(desktop, "gamescope") != nullptr))
        return "x11";
    if (const char* wayland = std::getenv("WAYLAND_DISPLAY"); wayland != nullptr && wayland[0] != '\0') return "wayland";
    return "x11";
}

/**
 * SDL's video for the stream window with [preferredVideoDriver]. SDL reads its driver hint only when video starts, and the rest of
 * DELOS (Lee's EGL window, the graphics probe) keeps its own choice: the hint is put back once video runs. Owner thread.
 */
bool startVideo(std::string& driver, std::string& error) {
    if (SDL_WasInit(SDL_INIT_VIDEO) != 0) {
        if (SDL_InitSubSystem(SDL_INIT_VIDEO) != 0) { error = SDL_GetError(); return false; }
        const char* current = SDL_GetCurrentVideoDriver();
        driver = current != nullptr ? current : "unknown";
        return true;
    }
    const char* previous = SDL_GetHint(SDL_HINT_VIDEODRIVER);
    const std::string saved = previous != nullptr ? previous : "";
    const std::string wanted = preferredVideoDriver();
    SDL_SetHint(SDL_HINT_VIDEODRIVER, wanted.c_str());
    int result = SDL_InitSubSystem(SDL_INIT_VIDEO);
    if (result != 0 && wanted != "x11") {
        logLine("SDL video driver %s failed (%s); trying x11", wanted.c_str(), SDL_GetError());
        SDL_SetHint(SDL_HINT_VIDEODRIVER, "x11");
        result = SDL_InitSubSystem(SDL_INIT_VIDEO);
    }
    if (previous != nullptr) SDL_SetHint(SDL_HINT_VIDEODRIVER, saved.c_str());
    else SDL_ResetHint(SDL_HINT_VIDEODRIVER);
    if (result != 0) { error = SDL_GetError(); return false; }
    const char* current = SDL_GetCurrentVideoDriver();
    driver = current != nullptr ? current : "unknown";
    return true;
}

const char* colourSpaceName(VkColorSpaceKHR space) {
    switch (space) {
        case VK_COLOR_SPACE_SRGB_NONLINEAR_KHR: return "srgb";
        case VK_COLOR_SPACE_HDR10_ST2084_EXT: return "hdr10-pq";
        case VK_COLOR_SPACE_EXTENDED_SRGB_LINEAR_EXT: return "scrgb";
        case VK_COLOR_SPACE_BT2020_LINEAR_EXT: return "bt2020-linear";
        case VK_COLOR_SPACE_HDR10_HLG_EXT: return "hlg";
        case VK_COLOR_SPACE_DISPLAY_P3_NONLINEAR_EXT: return "display-p3";
        case VK_COLOR_SPACE_PASS_THROUGH_EXT: return "pass-through";
        default: return nullptr;
    }
}

const char* transferName(pl_color_transfer transfer) {
    switch (transfer) {
        case PL_COLOR_TRC_PQ: return "pq";
        case PL_COLOR_TRC_HLG: return "hlg";
        case PL_COLOR_TRC_SRGB: return "srgb";
        case PL_COLOR_TRC_BT_1886: return "bt1886";
        case PL_COLOR_TRC_GAMMA22: return "gamma2.2";
        case PL_COLOR_TRC_LINEAR: return "linear";
        default: return "other";
    }
}

/** A Vulkan instance and a window's surface. The instance's extensions and the surface come from SDL: owner thread. */
struct Surface {
    pl_log log = nullptr;
    pl_vk_inst instance = nullptr;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    PFN_vkDestroySurfaceKHR destroySurface = nullptr;
    PFN_vkEnumeratePhysicalDevices enumerateDevices = nullptr;
    PFN_vkGetPhysicalDeviceProperties deviceProperties = nullptr;
    PFN_vkGetPhysicalDeviceQueueFamilyProperties queueFamilies = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceSupportKHR surfaceSupport = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceFormatsKHR surfaceFormats = nullptr;

    bool open(SDL_Window* window, std::string& error) {
        log = createLog();
        unsigned int count = 0;
        if (!SDL_Vulkan_GetInstanceExtensions(window, &count, nullptr)) { error = std::string("instance extensions: ") + SDL_GetError(); return false; }
        std::vector<const char*> extensions(count);
        if (!SDL_Vulkan_GetInstanceExtensions(window, &count, extensions.data())) { error = std::string("instance extensions: ") + SDL_GetError(); return false; }
        pl_vk_inst_params params = pl_vk_inst_default_params;
        params.debug = std::getenv("DELOS_HDR_VULKAN_DEBUG") != nullptr;
        params.get_proc_addr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(SDL_Vulkan_GetVkGetInstanceProcAddr());
        params.extensions = extensions.data();
        params.num_extensions = static_cast<int>(extensions.size());
        instance = pl_vk_inst_create(log, &params);
        if (instance == nullptr) { error = "no Vulkan instance"; return false; }
        const auto load = [this](const char* name) { return instance->get_proc_addr(instance->instance, name); };
        destroySurface = reinterpret_cast<PFN_vkDestroySurfaceKHR>(load("vkDestroySurfaceKHR"));
        enumerateDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(load("vkEnumeratePhysicalDevices"));
        deviceProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(load("vkGetPhysicalDeviceProperties"));
        queueFamilies = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(load("vkGetPhysicalDeviceQueueFamilyProperties"));
        surfaceSupport = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceSupportKHR>(load("vkGetPhysicalDeviceSurfaceSupportKHR"));
        surfaceFormats = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(load("vkGetPhysicalDeviceSurfaceFormatsKHR"));
        if (!destroySurface || !enumerateDevices || !deviceProperties || !queueFamilies || !surfaceSupport || !surfaceFormats) {
            error = "Vulkan functions missing";
            return false;
        }
        if (!SDL_Vulkan_CreateSurface(window, instance->instance, &surface)) { error = std::string("surface: ") + SDL_GetError(); return false; }
        return true;
    }

    /** Vulkan only: any thread, once the device on it is gone. */
    void close() {
        if (surface != VK_NULL_HANDLE && destroySurface != nullptr) destroySurface(instance->instance, surface, nullptr);
        surface = VK_NULL_HANDLE;
        if (instance != nullptr) pl_vk_inst_destroy(&instance);
        if (log != nullptr) pl_log_destroy(&log);
    }
};

/**
 * The device that draws into a [Surface] (libplacebo's). The choice is plvk.cpp's chooseVulkanDevice/tryInitializeDevice: the first
 * device (device-selection layers put the user's choice there), then integrated, discrete and any other GPU, each first with HDR10
 * required and, failing all, without it. Vulkan only: any thread.
 */
struct Device {
    pl_vulkan vulkan = nullptr;
    bool hdr10 = false;
    std::string name;
    std::string colourSpaces;

    bool choose(const Surface& target, std::string& error) {
        if (chooseOne(target, true) || chooseOne(target, false)) return true;
        error = "no Vulkan device presents to this window";
        return false;
    }

    void close() {
        if (vulkan != nullptr) pl_vulkan_destroy(&vulkan);
    }

    /** Whether the device imports dma-bufs as textures: VA-API frames reach it without a copy. */
    bool importsDmaBuf() const { return vulkan != nullptr && (vulkan->gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0; }

private:
    static bool presents(const Surface& target, VkPhysicalDevice device) {
        uint32_t count = 0;
        target.queueFamilies(device, &count, nullptr);
        for (uint32_t family = 0; family < count; ++family) {
            VkBool32 supported = VK_FALSE;
            if (target.surfaceSupport(device, family, target.surface, &supported) == VK_SUCCESS && supported == VK_TRUE) return true;
        }
        return false;
    }

    static std::vector<VkSurfaceFormatKHR> formatsOf(const Surface& target, VkPhysicalDevice device) {
        uint32_t count = 0;
        target.surfaceFormats(device, target.surface, &count, nullptr);
        std::vector<VkSurfaceFormatKHR> formats(count);
        if (count > 0) target.surfaceFormats(device, target.surface, &count, formats.data());
        formats.resize(count);
        return formats;
    }

    bool tryDevice(const Surface& target, VkPhysicalDevice device, const VkPhysicalDeviceProperties& properties, bool hdrRequired) {
        if (properties.apiVersion < PL_VK_MIN_VERSION || !presents(target, device)) return false;
        const auto formats = formatsOf(target, device);
        const bool hasHdr10 = std::any_of(formats.begin(), formats.end(),
            [](const VkSurfaceFormatKHR& format) { return format.colorSpace == VK_COLOR_SPACE_HDR10_ST2084_EXT; });
        if (hdrRequired && !hasHdr10) return false;
        // A software rasterizer cannot keep up with a stream (plvk.cpp: PLVK_ALLOW_SOFTWARE)
        if (properties.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU && std::getenv("DELOS_HDR_ALLOW_SOFTWARE") == nullptr) return false;
        pl_vulkan_params params = pl_vulkan_default_params;
        params.instance = target.instance->instance;
        params.get_proc_addr = target.instance->get_proc_addr;
        params.surface = target.surface;
        params.device = device;
        vulkan = pl_vulkan_create(target.log, &params);
        if (vulkan == nullptr) return false;
        hdr10 = hasHdr10;
        name = properties.deviceName;
        std::set<std::string> names;
        for (const auto& format : formats) {
            const char* known = colourSpaceName(format.colorSpace);
            names.insert(known != nullptr ? known : std::to_string(static_cast<int>(format.colorSpace)));
        }
        colourSpaces.clear();
        for (const auto& entry : names) colourSpaces += (colourSpaces.empty() ? "" : ",") + entry;
        return true;
    }

    bool chooseOne(const Surface& target, bool hdrRequired) {
        uint32_t count = 0;
        target.enumerateDevices(target.instance->instance, &count, nullptr);
        std::vector<VkPhysicalDevice> devices(count);
        if (count > 0) target.enumerateDevices(target.instance->instance, &count, devices.data());
        std::vector<VkPhysicalDeviceProperties> properties(count);
        for (uint32_t i = 0; i < count; ++i) target.deviceProperties(devices[i], &properties[i]);
        std::vector<bool> tried(count, false);
        const auto attempt = [&](uint32_t i) { tried[i] = true; return tryDevice(target, devices[i], properties[i], hdrRequired); };
        if (count > 0 && attempt(0)) return true;
        for (const auto type : {VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU, VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU})
            for (uint32_t i = 0; i < count; ++i) if (!tried[i] && properties[i].deviceType == type && attempt(i)) return true;
        for (uint32_t i = 0; i < count; ++i) if (!tried[i] && attempt(i)) return true;
        return false;
    }
};

/**
 * Where the picture goes in the target (the video scale modes of [ScaleMode] and VideoPointerMapper.area): FIT keeps its shape inside
 * (black bars), FILL keeps its shape and covers the target (the source is cropped), STRETCH fills it.
 */
void place(pl_rect2df& source, pl_rect2df& target, int scaleMode) {
    constexpr int kFill = 1;
    constexpr int kStretch = 2;
    const float sourceWidth = source.x1 - source.x0;
    const float sourceHeight = source.y1 - source.y0;
    const float targetWidth = target.x1 - target.x0;
    const float targetHeight = target.y1 - target.y0;
    if (scaleMode == kStretch || sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return;
    const float sx = targetWidth / sourceWidth;
    const float sy = targetHeight / sourceHeight;
    if (scaleMode == kFill) {
        const float scale = std::max(sx, sy);
        const float visibleWidth = targetWidth / scale;
        const float visibleHeight = targetHeight / scale;
        source.x0 += (sourceWidth - visibleWidth) / 2;
        source.y0 += (sourceHeight - visibleHeight) / 2;
        source.x1 = source.x0 + visibleWidth;
        source.y1 = source.y0 + visibleHeight;
        return;
    }
    const float scale = std::min(sx, sy);
    const float width = sourceWidth * scale;
    const float height = sourceHeight * scale;
    target.x0 += (targetWidth - width) / 2;
    target.y0 += (targetHeight - height) / 2;
    target.x1 = target.x0 + width;
    target.y1 = target.y0 + height;
}

/** Attaches the host's mastering and light-level metadata unless the bitstream brought its own (Moonlight Qt's ffmpeg.cpp). */
void attachMetadata(AVFrame* frame, const DelosHdrMetadata& metadata) {
    if (av_frame_get_side_data(frame, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA) == nullptr) {
        if (AVMasteringDisplayMetadata* mastering = av_mastering_display_metadata_create_side_data(frame)) {
            for (int i = 0; i < 3; ++i) {
                mastering->display_primaries[i][0] = av_make_q(metadata.primaries[i][0], 50000);
                mastering->display_primaries[i][1] = av_make_q(metadata.primaries[i][1], 50000);
            }
            mastering->white_point[0] = av_make_q(metadata.whitePoint[0], 50000);
            mastering->white_point[1] = av_make_q(metadata.whitePoint[1], 50000);
            mastering->min_luminance = av_make_q(metadata.minDisplayLuminance, 10000);
            mastering->max_luminance = av_make_q(metadata.maxDisplayLuminance, 1);
            mastering->has_luminance = metadata.maxDisplayLuminance != 0 ? 1 : 0;
            mastering->has_primaries = metadata.primaries[0][0] != 0 ? 1 : 0;
        }
    }
    if ((metadata.maxContentLightLevel != 0 || metadata.maxFrameAverageLightLevel != 0) &&
        av_frame_get_side_data(frame, AV_FRAME_DATA_CONTENT_LIGHT_LEVEL) == nullptr) {
        if (AVContentLightMetadata* light = av_content_light_metadata_create_side_data(frame)) {
            light->MaxCLL = metadata.maxContentLightLevel;
            light->MaxFALL = metadata.maxFrameAverageLightLevel;
        }
    }
}

/**
 * Maps [frame] for libplacebo (a VA-API frame through its dma-buf, a software frame uploaded into [textures]). libplacebo reads a
 * missing minimum luminance as unknown; the host's values are taken as they are, so a mastering display with 0 is "infinite contrast"
 * (plvk.cpp's mapAvFrameToPlacebo).
 */
bool mapFrame(pl_gpu gpu, const AVFrame* frame, pl_tex textures[4], pl_frame& image) {
    pl_avframe_params params{};
    params.frame = frame;
    params.tex = textures;
    if (!pl_map_avframe_ex(gpu, &image, &params)) return false;
    if (av_frame_get_side_data(frame, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA) != nullptr && image.color.hdr.min_luma == 0)
        image.color.hdr.min_luma = PL_COLOR_HDR_BLACK;
    return true;
}

/** A frame of one RGB(A) texture in [colour], its crop the whole texture. */
pl_frame textureFrame(pl_tex texture, const pl_color_space& colour) {
    pl_frame frame{};
    frame.num_planes = 1;
    frame.planes[0].texture = texture;
    frame.planes[0].components = 4;
    for (int i = 0; i < 4; ++i) frame.planes[0].component_mapping[i] = i;
    frame.repr = pl_color_repr_rgb;
    frame.color = colour;
    frame.crop = {0, 0, static_cast<float>(texture->params.w), static_cast<float>(texture->params.h)};
    return frame;
}

/**
 * A blur below this sigma (window pixels) is drawn as none: the menu's backdrop animation settles a hair above 0, which Skia's blur
 * shows as nothing visible, and which must not keep the picture on the effect path.
 */
constexpr float kMinBlurSigma = 0.75f;

/** The zoom counts as none this close to 1 (an animation's end). */
constexpr float kZoomEpsilon = 1e-4f;

bool zoomed(const DelosHdrEffect& effect) {
    return std::fabs(effect.zoom - 1.0f) > kZoomEpsilon;
}

bool isIdentity(const DelosHdrEffect& effect) {
    return !zoomed(effect) && effect.blurSigma < kMinBlurSigma;
}

constexpr DelosHdrEffect kIdentityEffect = {1.0f, 0.0f};

/**
 * The blur is drawn at a reduced size where its sigma is at most this many pixels (Skia's own large-sigma blur scales down the same
 * way); the smooth Gaussian is then scaled back up with linear filtering, without blocks.
 */
constexpr float kBlurSigmaAtScale = 2.5f;

/**
 * One direction of a separable Gaussian ([sigma] in this texture's pixels, taps out to [radius]) over [src], which has this texture's
 * size ([size]); [texel] is one texel in that direction (texture coordinates).
 */
constexpr const char* kGaussianShader = R"(
    vec2 uv = gl_FragCoord.xy / size;
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (float i = -radius; i <= radius; i += 1.0) {
        float w = exp(-0.5 * i * i / (sigma * sigma));
        sum += w * texture(src, uv + i * texel).rgb;
        total += w;
    }
    color = vec4(sum / total, 1.0);
)";

/**
 * The video in the window as the DELOS window's video layer draws it under the menu and the exit: [src] is the whole window (the
 * picture in its place, black bars, blurred when the menu blurs it), zoomed by [zoom] about the window's middle ([center]); outside
 * the window is black. [size] is the window's size.
 */
constexpr const char* kZoomShader = R"(
    color = vec4(0.0, 0.0, 0.0, 1.0);
    vec2 q = (gl_FragCoord.xy - center) / zoom + center;
    if (q.x >= 0.0 && q.y >= 0.0 && q.x <= size.x && q.y <= size.y)
        color.rgb = min(texture(src, q / size).rgb, vec3(limit));
)";

/**
 * The colour the interface is drawn in, and the SDR picture's: BT.709 with the gamma 2.2 desktops show SDR windows with (KWin blends
 * and shows sRGB content as gamma 2.2; the piecewise sRGB curve lifts the interface's dark greys by about half, a washed-out look),
 * SDR white at PL_COLOR_SDR_WHITE = 203 nits (BT.2408; KWin shows PQ's 203 nits at its own SDR brightness, where it shows SDR
 * windows' white).
 */
pl_color_space sdrColour() {
    pl_color_space colour = pl_color_space_srgb;
    colour.transfer = PL_COLOR_TRC_GAMMA22;
    colour.hdr.max_luma = PL_COLOR_SDR_WHITE;
    return colour;
}

/** The ST.2084 (PQ) code value of [nits]. */
float pqCode(float nits) {
    const float y = std::pow(std::max(nits, 0.0f) / 10000.0f, 0.1593017578125f);
    return std::pow((0.8359375f + 18.8515625f * y) / (1.0f + 18.6875f * y), 78.84375f);
}

/**
 * Ambient mode's shaders: Android's AmbientRenderer.kt BLUR, GLOW and COMPOSITE in libplacebo's custom shaders, with the same maths
 * (the Glow tune of DELOS-android 79b69ede0). Each runs over its whole target; `uv` is the target's pixel, 0–1, rows from the top.
 */
/** One direction of a Gaussian blur (CSS blur(): the radius is the standard deviation), clamped at the texture's edges. */
constexpr const char* kAmbientBlurShader = R"(
    vec2 uv = gl_FragCoord.xy / targetSize;
    vec3 sum = texture(src, uv).rgb;
    float total = 1.0;
    float k = -0.5 / (sigma * sigma);
    for (int i = 1; i <= radius; i += 2) {
        float w0 = exp(float(i * i) * k);
        float w1 = exp(float((i + 1) * (i + 1)) * k);
        float w = w0 + w1;
        vec2 offset = stepUv * (float(i) + w1 / w);
        sum += (texture(src, uv + offset).rgb + texture(src, uv - offset).rgb) * w;
        total += 2.0 * w;
    }
    color = vec4(sum / total, 1.0);
)";

/** AmbientGlow.noise and AmbientGlow.falloff (FALLOFF_STOPS: 0 → 1, 0.25 → 0.75, 0.6 → 0.35, 1 → 0). */
constexpr const char* kAmbientGlowHeader = R"(
float ambientNoise(float x, float t, float seed) {
    return 0.5 * sin(x * 0.9 + t * 0.23 + seed) + 0.3 * sin(x * 2.3 - t * 0.41 + seed * 1.7)
        + 0.2 * sin(x * 4.1 + t * 0.67 + seed * 2.9);
}
float ambientFalloff(float r) {
    if (r <= 0.25) return 1.0 - 0.25 * r / 0.25;
    if (r <= 0.6) return 0.75 - 0.4 * (r - 0.25) / 0.35;
    if (r < 1.0) return 0.35 * (1.0 - (r - 0.6) / 0.4);
    return 0.0;
}
)";

/**
 * Glow, step 6: each slice of each edge that faces a bar draws one soft elliptical lobe anchored at its own place on the edge; only
 * the ±8 slices around the pixel's place along the edge can reach it; each edge lights only its own half of the window; the
 * brightest channel m becomes 1 − e^(−1.6 m). `sliceData`: AmbientGeometry.sliceData.
 */
constexpr const char* kAmbientGlowShader = R"(
    vec2 p = gl_FragCoord.xy / targetSize * screenSize;
    bool tb = topAndBottom > 0.5;
    float slice = (tb ? picture.z : picture.w) / float(sliceCount);
    float start = tb ? picture.x : picture.y;
    float along = tb ? p.x : p.y;
    int centre = int(floor((along - start) / slice));
    vec3 light = vec3(0.0);
    bool firstHalf = (tb ? p.y : p.x) < (tb ? picture.y + 0.5 * picture.w : picture.x + 0.5 * picture.z);
    for (int e = 0; e < 2; e++) {
        float bar = e == 0 ? barSizes.x : barSizes.y;
        if (bar <= 0.0 || (e == 0) != firstHalf) continue;
        float reachBase = bar + lightMargin;
        float seed = e == 0 ? edgeSeeds.x : edgeSeeds.y;
        float edgeLine = tb ? (e == 0 ? picture.y : picture.y + picture.w) : (e == 0 ? picture.x : picture.x + picture.z);
        for (int i = max(0, centre - 8); i <= min(sliceCount - 1, centre + 8); i++) {
            vec4 s = sliceData[e * sliceCount + i];
            float strength = s.a;
            if (strength < 0.01) continue;
            int k = e * sliceCount + i;
            vec4 f = sliceData[2 * sliceCount + k / 4];
            int c = k - 4 * (k / 4);
            float flare = c == 0 ? f.x : c == 1 ? f.y : c == 2 ? f.z : f.w;
            float x = float(i);
            float pulse = 1.0 + 0.05 * sin(glowTime * 2.1 + x * 0.7);
            float reach = reachBase * (0.45 + 1.22 * pow(strength, 0.6))
                * (1.0 + 0.25 * ambientNoise(x * 0.21, glowTime, seed) + 0.35 * flare) * pulse;
            float halfWidth = slice * (1.8 + 1.4 * strength) * (1.0 + 0.25 * ambientNoise(x * 0.3, glowTime * 0.8, seed + 5.0));
            float intensity = min(1.0, 2.6 * (slice / halfWidth) * pow(strength, 0.6) * (1.0 + 0.3 * flare));
            float tilt = 0.25 * ambientNoise(x * 0.25, glowTime * 0.6, seed + 3.0);
            float position = start + (x + 0.5) * slice;
            vec2 anchor = tb ? vec2(position, edgeLine) : vec2(edgeLine, position);
            vec2 d = p - anchor;
            float co = cos(tilt);
            float sn = sin(tilt);
            vec2 local = vec2(co * d.x + sn * d.y, -sn * d.x + co * d.y);
            vec2 axes = tb ? vec2(halfWidth, reach) : vec2(reach, halfWidth);
            light += s.rgb * intensity * ambientFalloff(length(local / axes));
        }
    }
    float m = max(light.r, max(light.g, light.b));
    color = vec4(m > 0.0 ? light * ((1.0 - exp(-1.6 * m)) / m) : light, 1.0);
)";

/** The layer with Blur's colour lift (CSS saturate(), away from the colour's luminance) and the opacity, over black. */
constexpr const char* kAmbientCompositeShader = R"(
    vec3 rgb = texture(src, gl_FragCoord.xy / targetSize).rgb;
    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    rgb = clamp(mix(vec3(luma), rgb, saturation), 0.0, 1.0);
    color = vec4(rgb * opacity, 1.0);
)";

/** Glow's copy, read back for the caller's edge sampling. */
struct AmbientRead {
    bool copied = false;
    std::vector<uint32_t> pixels;
    int width = 0;
    int height = 0;
};

/**
 * Composes a window's picture: the video placed by the scale mode, its effects, Ambient mode's fill in the bars and the interface
 * over it, both as overlays in [sdrColour] (premultiplied). Owned by one thread.
 */
class Compositor {
public:
    Compositor(pl_log log, pl_gpu gpu) : gpu(gpu), renderer(pl_renderer_create(log, gpu)), dispatch(pl_dispatch_create(log, gpu)) {
        // The fast preset with libplacebo's own anti-aliasing downscaler: the fast preset samples a smaller picture without one, the
        // blocks the menu's blur showed (and a 4K stream on a smaller screen would shimmer)
        videoParams.downscaler = pl_render_default_params.downscaler;
        // Scaled and blurred in the picture's own coding (PQ), as Skia scales and blurs the DELOS window's in its gamma: the blur of
        // fine detail is the same grey as there (in linear light the bright parts would outweigh)
        videoParams.disable_linear_scaling = true;
        clippedParams = videoParams;
        clippedMap.tone_mapping_function = &pl_tone_map_clip;
        clippedParams.color_map_params = &clippedMap;
    }

    ~Compositor() {
        // A Glow copy on its way back writes into this object: it lands first
        pl_gpu_finish(gpu);
        for (pl_tex* texture : {&overlay, &mid, &blurred, &posed, &preview, &ambientCopy, &ambientRead, &ambientField, &ambientSpare, &ambientBlurred,
                                &ambientLayer})
            pl_tex_destroy(gpu, texture);
        for (pl_tex& texture : frameTextures) pl_tex_destroy(gpu, &texture);
        if (dispatch != nullptr) pl_dispatch_destroy(&dispatch);
        if (renderer != nullptr) pl_renderer_destroy(&renderer);
    }

    bool ready() const { return renderer != nullptr && dispatch != nullptr; }

    /** The backing textures of software frames (pl_map_avframe_ex), kept between frames. */
    pl_tex frameTextures[4]{};

    /** Uploads the interface's pixels (premultiplied RGBA8 or BGRA8), or takes it away with null. */
    bool setOverlay(const uint8_t* pixels, int width, int height, int rowBytes, bool rgba) {
        if (pixels == nullptr || width <= 0 || height <= 0) {
            pl_tex_destroy(gpu, &overlay);
            return true;
        }
        pl_fmt format = pl_find_named_fmt(gpu, rgba ? "rgba8" : "bgra8");
        if (format == nullptr) return false;
        pl_tex_params params{};
        params.w = width;
        params.h = height;
        params.format = format;
        params.sampleable = true;
        params.host_writable = true;
        if (!pl_tex_recreate(gpu, &overlay, &params)) return false;
        pl_tex_transfer_params transfer{};
        transfer.tex = overlay;
        transfer.row_pitch = static_cast<size_t>(rowBytes);
        transfer.ptr = const_cast<uint8_t*>(pixels);
        return pl_tex_upload(gpu, &transfer);
    }

    /**
     * Draws [image] (null: none yet, black) into [output] with the scale mode, [effect], Ambient mode's fill in the bars ([ambient];
     * a new copy of the picture when [copyNow], Glow's read back into [read]) and the interface over all of it. A [peakLimit] (nits,
     * 0 none) clips the picture's light there, as the SDR picture does at 203 nits: the window's first frames match the DELOS
     * window's last SDR picture and the highlights come in from it (Presenter's handOffPeak). [image]'s crop is changed to the part
     * shown.
     */
    bool compose(pl_frame* image, const pl_frame& output, const DelosHdrEffect& effect, int scaleMode, const DelosHdrAmbient& ambient,
                 bool copyNow, AmbientRead& read, float peakLimit = 0.0f) {
        pl_overlay_part part{};
        pl_overlay_part ambientParts[2]{};
        pl_overlay layers[2]{};
        int layerCount = 0;
        pl_frame target = output;
        const float width = static_cast<float>(output.planes[0].texture->params.w);
        const float height = static_cast<float>(output.planes[0].texture->params.h);
        // The fill follows the picture's place: not while the exit zooms the picture
        const bool placed = !zoomed(effect);
        if (image != nullptr && ambient.enabled > 0.5f && placed && makeAmbient(*image, ambient, copyNow, read)) {
            const float layerWidth = static_cast<float>(ambientLayer->params.w);
            const float layerHeight = static_cast<float>(ambientLayer->params.h);
            int parts = 0;
            for (int i = 0; i < std::min(static_cast<int>(ambient.barCount), 2); ++i) {
                const float* bar = &ambient.bars[4 * i];
                if (bar[2] <= 0 || bar[3] <= 0) continue;
                // The layer's [crop] lies under the whole window (AmbientRenderer.draw's composite)
                ambientParts[parts].src = {(ambient.crop[0] + bar[0] / width * ambient.crop[2]) * layerWidth,
                    (ambient.crop[1] + bar[1] / height * ambient.crop[3]) * layerHeight,
                    (ambient.crop[0] + (bar[0] + bar[2]) / width * ambient.crop[2]) * layerWidth,
                    (ambient.crop[1] + (bar[1] + bar[3]) / height * ambient.crop[3]) * layerHeight};
                ambientParts[parts].dst = {bar[0], bar[1], bar[0] + bar[2], bar[1] + bar[3]};
                ++parts;
            }
            if (parts > 0) layers[layerCount++] = sdrLayer(ambientLayer, ambientParts, parts);
        }
        if (overlay != nullptr) {
            part.src = {0, 0, static_cast<float>(overlay->params.w), static_cast<float>(overlay->params.h)};
            part.dst = {0, 0, width, height};
            layers[layerCount++] = sdrLayer(overlay, &part, 1);
        }
        if (layerCount > 0) {
            target.overlays = layers;
            target.num_overlays = layerCount;
        }
        if (image == nullptr) return pl_render_image(renderer, nullptr, &target, &pl_render_fast_params);
        // The hand-off's light: each channel clipped at the limit's PQ code, as the SDR picture's channels clip at SDR white (libplacebo's
        // clip tone mapping leaves a PQ target's highlights, which PQ can hold, as they are)
        const float limit = peakLimit > 0.0f && image->color.transfer == PL_COLOR_TRC_PQ && target.color.transfer == PL_COLOR_TRC_PQ ?
            pqCode(peakLimit) : 1.0f;
        pl_rect2df area = target.crop;
        place(image->crop, area, scaleMode);
        if (isIdentity(effect) && limit >= 1.0f) {
            target.crop = area;
            return pl_render_image(renderer, image, &target, &videoParams);
        }
        return composeWithEffect(*image, target, area, effect, width, height, limit);
    }

    /** [image] at its own size in BT.2020 PQ code values (RGBA16): the screenshot's source. */
    bool capturePq(const pl_frame& image, std::vector<uint16_t>& pixels, int& width, int& height) {
        width = static_cast<int>(std::lround(image.crop.x1 - image.crop.x0));
        height = static_cast<int>(std::lround(image.crop.y1 - image.crop.y0));
        pl_fmt format = pl_find_named_fmt(gpu, "rgba16");
        if (format == nullptr || width <= 0 || height <= 0) return false;
        pl_tex_params params{};
        params.w = width;
        params.h = height;
        params.format = format;
        params.renderable = true;
        params.host_readable = true;
        params.blit_dst = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
        pl_tex texture = pl_tex_create(gpu, &params);
        if (texture == nullptr) return false;
        pl_frame output = textureFrame(texture, pl_color_space_hdr10);
        pixels.assign(static_cast<size_t>(width) * height * 4, 0);
        bool ok = pl_render_image(renderer, &image, &output, &pl_render_fast_params);
        if (ok) {
            pl_tex_transfer_params transfer{};
            transfer.tex = texture;
            transfer.ptr = pixels.data();
            ok = pl_tex_download(gpu, &transfer);
        }
        pl_tex_destroy(gpu, &texture);
        return ok;
    }

    /**
     * [image] as an SDR picture of [width] × [height] in [sdrColour], read back as packed RGBA8 into [pixels]: what the DELOS window
     * shows of the stream until the stream window takes over. Reference white (203 nits) is SDR white and brighter light is clipped,
     * with the stream window's own scaling ([clippedParams]): the window's first frames, clipped at 203 nits as well, show the same
     * picture, so the switch between the windows is not seen (a tone curve that fits 1000 nits into SDR would darken the picture).
     */
    bool previewSdr(const pl_frame& image, int width, int height, std::vector<uint8_t>& pixels) {
        pl_fmt format = pl_find_named_fmt(gpu, "rgba8");
        if (format == nullptr || !(format->caps & PL_FMT_CAP_RENDERABLE) || width <= 0 || height <= 0) return false;
        pl_tex_params params{};
        params.w = width;
        params.h = height;
        params.format = format;
        params.renderable = true;
        params.host_readable = true;
        params.blit_dst = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
        if (!pl_tex_recreate(gpu, &preview, &params)) return false;
        pl_frame output = textureFrame(preview, sdrColour());
        if (!pl_render_image(renderer, &image, &output, &clippedParams)) return false;
        pixels.resize(static_cast<size_t>(width) * height * 4);
        pl_tex_transfer_params transfer{};
        transfer.tex = preview;
        transfer.ptr = pixels.data();
        return pl_tex_download(gpu, &transfer);
    }

private:
    pl_gpu gpu;
    pl_renderer renderer;
    pl_dispatch dispatch;
    pl_tex overlay = nullptr;
    pl_tex mid = nullptr;
    pl_tex blurred = nullptr;
    pl_tex posed = nullptr;
    // The window's renderer clipping light at the target's peak (the hand-off) as the SDR picture does: fast params, clip tone mapping
    pl_color_map_params clippedMap = pl_color_map_default_params;
    pl_render_params videoParams = pl_render_fast_params;
    pl_render_params clippedParams = pl_render_fast_params;
    pl_tex preview = nullptr;
    // Ambient mode: Blur's copy, Glow's readable copy and light field, and the layer's blur and composite
    pl_tex ambientCopy = nullptr;
    pl_tex ambientRead = nullptr;
    pl_tex ambientField = nullptr;
    pl_tex ambientSpare = nullptr;
    pl_tex ambientBlurred = nullptr;
    pl_tex ambientLayer = nullptr;
    bool ambientCopied = false;
    // Glow's copy on its way back to the CPU (makeAmbient): the bytes, their size, and the transfer's state (the callback's thread)
    std::vector<uint8_t> glowBytes;
    int glowBytesWidth = 0;
    int glowBytesHeight = 0;
    std::atomic<bool> glowReadPending{false};
    std::atomic<bool> glowReadDone{false};
    bool ambientCopiedGlow = false;
    int ambientCopiedWidth = 0;
    int ambientCopiedHeight = 0;

    bool texture(pl_tex& tex, int width, int height) {
        pl_fmt format = pl_find_named_fmt(gpu, "rgba16f");
        if (format == nullptr) return false;
        pl_tex_params params{};
        params.w = std::max(width, 1);
        params.h = std::max(height, 1);
        params.format = format;
        params.renderable = true;
        params.sampleable = true;
        // pl_render_image clears what the picture does not cover (the bars of a fitted picture) with a blit
        params.blit_dst = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
        return pl_tex_recreate(gpu, &tex, &params);
    }

    /** Hands a Glow copy that has come back to [read] (R, G, B, A in memory; the edge sampling reads 0xAARRGGBB). */
    void takeGlowRead(AmbientRead& read) {
        if (!glowReadDone.exchange(false)) return;
        read.pixels.resize(static_cast<size_t>(glowBytesWidth) * glowBytesHeight);
        for (size_t i = 0; i < read.pixels.size(); ++i) {
            read.pixels[i] = 0xFF000000u | static_cast<uint32_t>(glowBytes[4 * i]) << 16 |
                static_cast<uint32_t>(glowBytes[4 * i + 1]) << 8 | glowBytes[4 * i + 2];
        }
        read.width = glowBytesWidth;
        read.height = glowBytesHeight;
        read.copied = true;
        glowReadPending.store(false);
    }

    /** An 8-bit texture to render into and read back (Glow's copy, as Android's PixelCopy bitmap). */
    bool readable(pl_tex& tex, int width, int height) {
        pl_fmt format = pl_find_named_fmt(gpu, "rgba8");
        if (format == nullptr) return false;
        pl_tex_params params{};
        params.w = std::max(width, 1);
        params.h = std::max(height, 1);
        params.format = format;
        params.renderable = true;
        params.host_readable = true;
        params.blit_dst = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
        return pl_tex_recreate(gpu, &tex, &params);
    }

    /** An SDR overlay of [texture] in [sdrColour], premultiplied: the interface and Ambient mode's layer as SDR windows show. */
    static pl_overlay sdrLayer(pl_tex texture, const pl_overlay_part* parts, int count) {
        pl_overlay layer{};
        layer.tex = texture;
        layer.mode = PL_OVERLAY_NORMAL;
        layer.coords = PL_OVERLAY_COORDS_DST_FRAME;
        layer.repr = pl_color_repr_rgb;
        layer.repr.alpha = PL_ALPHA_PREMULTIPLIED;
        layer.color = sdrColour();
        layer.parts = parts;
        layer.num_parts = count;
        return layer;
    }

    /** Runs [body] over the whole of [target], with [source] as `src` (none when null) and [variables]. */
    bool runShader(const char* description, const char* header, const char* body, pl_tex source, pl_tex target,
                   const pl_shader_var* variables, int count) {
        pl_shader_desc descriptor{};
        descriptor.desc.name = "src";
        descriptor.desc.type = PL_DESC_SAMPLED_TEX;
        descriptor.binding.object = source;
        descriptor.binding.sample_mode = PL_TEX_SAMPLE_LINEAR;
        descriptor.binding.address_mode = PL_TEX_ADDRESS_CLAMP;
        pl_custom_shader custom{};
        custom.description = description;
        custom.header = header;
        custom.body = body;
        custom.input = PL_SHADER_SIG_NONE;
        custom.output = PL_SHADER_SIG_COLOR;
        custom.descriptors = source != nullptr ? &descriptor : nullptr;
        custom.num_descriptors = source != nullptr ? 1 : 0;
        custom.variables = variables;
        custom.num_variables = count;
        pl_shader shader = pl_dispatch_begin(dispatch);
        if (!pl_shader_custom(shader, &custom)) {
            pl_dispatch_abort(dispatch, &shader);
            return false;
        }
        pl_dispatch_params params{};
        params.shader = &shader;
        params.target = target;
        return pl_dispatch_finish(dispatch, &params);
    }

    /**
     * Ambient mode's layer from [image] (Android's AmbientRenderer.copy, onCopy and draw): the picture copied as the SDR picture of the
     * hand-off is made ([clippedParams]: reference white at SDR white, brighter light clipped) when [copyNow] (or the copy no longer
     * fits), Glow's read back into [read]; then Blur's copy or Glow's light field blurred, with the colour lift and the opacity, in
     * [ambientLayer]. False when there is nothing to draw yet.
     */
    bool makeAmbient(const pl_frame& image, const DelosHdrAmbient& ambient, bool copyNow, AmbientRead& read) {
        const bool glow = ambient.style > 0.5f;
        const int copyWidth = std::max(1, static_cast<int>(std::lround(ambient.copySize[0])));
        const int copyHeight = std::max(1, static_cast<int>(std::lround(ambient.copySize[1])));
        const bool stale = !ambientCopied || ambientCopiedGlow != glow || ambientCopiedWidth != copyWidth ||
            ambientCopiedHeight != copyHeight;
        takeGlowRead(read);
        // A Glow copy still on its way back waits: its texture is not drawn over before it has been read
        if ((copyNow || stale) && !(glow && glowReadPending.load())) {
            ambientCopied = false;
            pl_tex& into = glow ? ambientRead : ambientCopy;
            if (!(glow ? readable(into, copyWidth, copyHeight) : texture(into, copyWidth, copyHeight))) return false;
            // In the interface's colour, mapped as the SDR picture is: the layer is shown in that colour, so the picture's own light
            // comes back unchanged, and the bars show what the DELOS window's fill showed of the SDR picture before the hand-off
            // (libplacebo's default tone curve made them darker in this window and moved Glow's colours, a jump at the hand-off)
            pl_frame copy = textureFrame(into, sdrColour());
            if (!pl_render_image(renderer, &image, &copy, &clippedParams)) return false;
            if (glow) {
                // Read back asynchronously where the GPU can (Android's PixelCopy is too): a blocking download stalled the frame
                // being drawn for the GPU's whole queue; the copy reaches the UI thread with the next frame instead
                glowBytes.resize(static_cast<size_t>(copyWidth) * copyHeight * 4);
                glowBytesWidth = copyWidth;
                glowBytesHeight = copyHeight;
                pl_tex_transfer_params transfer{};
                transfer.tex = ambientRead;
                transfer.ptr = glowBytes.data();
                if (gpu->limits.callbacks) {
                    transfer.callback = [](void* priv) { static_cast<Compositor*>(priv)->glowReadDone.store(true); };
                    transfer.priv = this;
                    glowReadPending.store(true);
                    if (!pl_tex_download(gpu, &transfer)) {
                        glowReadPending.store(false);
                        return false;
                    }
                } else {
                    if (!pl_tex_download(gpu, &transfer)) return false;
                    glowReadDone.store(true);
                    glowReadPending.store(true);
                    takeGlowRead(read);
                }
            }
            ambientCopied = true;
            ambientCopiedGlow = glow;
            ambientCopiedWidth = copyWidth;
            ambientCopiedHeight = copyHeight;
        }
        pl_tex source = ambientCopy;
        if (glow) {
            const int fieldWidth = std::max(1, static_cast<int>(std::lround(ambient.fieldSize[0])));
            const int fieldHeight = std::max(1, static_cast<int>(std::lround(ambient.fieldSize[1])));
            if (!texture(ambientField, fieldWidth, fieldHeight)) return false;
            const float targetSize[2] = {static_cast<float>(fieldWidth), static_cast<float>(fieldHeight)};
            const int sliceCount = std::clamp(static_cast<int>(ambient.count), 1, 64);
            pl_var sliceData = pl_var_vec4("sliceData");
            sliceData.dim_a = 160;
            const pl_shader_var variables[] = {
                {pl_var_vec2("targetSize"), targetSize, true},
                {pl_var_vec2("screenSize"), ambient.size, true},
                {pl_var_vec4("picture"), ambient.viewport, true},
                {pl_var_float("topAndBottom"), &ambient.topAndBottom, true},
                {pl_var_int("sliceCount"), &sliceCount, true},
                {pl_var_float("glowTime"), &ambient.time, true},
                {pl_var_float("lightMargin"), &ambient.margin, true},
                {pl_var_vec2("barSizes"), ambient.barSizes, true},
                {pl_var_vec2("edgeSeeds"), ambient.seeds, true},
                {sliceData, ambient.slices, true},
            };
            if (!runShader("DELOS Ambient glow", kAmbientGlowHeader, kAmbientGlowShader, nullptr, ambientField, variables,
                           static_cast<int>(std::size(variables)))) return false;
            source = ambientField;
        } else if (!ambientCopied || ambientCopiedGlow) {
            return false;
        }
        const int layerWidth = source->params.w;
        const int layerHeight = source->params.h;
        if (!texture(ambientSpare, layerWidth, layerHeight) || !texture(ambientBlurred, layerWidth, layerHeight) ||
            !texture(ambientLayer, layerWidth, layerHeight)) return false;
        const float layerSize[2] = {static_cast<float>(layerWidth), static_cast<float>(layerHeight)};
        const float sigma = ambient.sigma;
        const int radius = static_cast<int>(ambient.radius);
        // Two directions: across through the spare, then down into the blurred layer
        for (int pass = 0; pass < 2; ++pass) {
            const float step[2] = {pass == 0 ? 1.0f / layerSize[0] : 0.0f, pass == 0 ? 0.0f : 1.0f / layerSize[1]};
            const pl_shader_var variables[] = {
                {pl_var_vec2("targetSize"), layerSize, true},
                {pl_var_vec2("stepUv"), step, true},
                {pl_var_float("sigma"), &sigma, true},
                {pl_var_int("radius"), &radius, true},
            };
            if (!runShader("DELOS Ambient blur", nullptr, kAmbientBlurShader, pass == 0 ? source : ambientSpare,
                           pass == 0 ? ambientSpare : ambientBlurred, variables, static_cast<int>(std::size(variables)))) return false;
        }
        const pl_shader_var variables[] = {
            {pl_var_vec2("targetSize"), layerSize, true},
            {pl_var_float("saturation"), &ambient.saturation, true},
            {pl_var_float("opacity"), &ambient.opacity, true},
        };
        return runShader("DELOS Ambient composite", nullptr, kAmbientCompositeShader, ambientBlurred, ambientLayer, variables,
                         static_cast<int>(std::size(variables)));
    }

    /**
     * The video with effects, as the DELOS window's video layer has them: the whole window (the picture in [area], black bars) drawn
     * at the size where the blur's sigma is at most [kBlurSigmaAtScale] pixels (libplacebo's filtered downscaling), blurred there by a
     * separable Gaussian of the same sigma as Skia's ([DelosHdrEffect.blurSigma]), then scaled back up with linear filtering and
     * zoomed into a window-sized picture by [kZoomShader], with each channel clipped at [limit] (target code; 1: none, the hand-off's
     * light), and drawn with the overlays. All in the target's colour, so HDR stays HDR behind the menu.
     */
    bool composeWithEffect(const pl_frame& image, pl_frame& target, const pl_rect2df& area, const DelosHdrEffect& effect,
                           float width, float height, float limit) {
        const float sigma = effect.blurSigma >= kMinBlurSigma ? effect.blurSigma : 0.0f;
        const float scale = std::max(1.0f, sigma / kBlurSigmaAtScale);
        const int smallWidth = std::max(1, static_cast<int>(std::lround(width / scale)));
        const int smallHeight = std::max(1, static_cast<int>(std::lround(height / scale)));
        if (!texture(mid, smallWidth, smallHeight) || !texture(posed, static_cast<int>(width), static_cast<int>(height))) return false;
        pl_frame small = textureFrame(mid, target.color);
        small.crop = {area.x0 / scale, area.y0 / scale, area.x1 / scale, area.y1 / scale};
        if (!pl_render_image(renderer, &image, &small, &videoParams)) return false;
        if (sigma > 0.0f) {
            if (!texture(blurred, smallWidth, smallHeight)) return false;
            const float size[2] = {static_cast<float>(smallWidth), static_cast<float>(smallHeight)};
            const float smallSigma = sigma / scale;
            const float radius = std::ceil(3.0f * smallSigma);
            const float across[2] = {1.0f / size[0], 0.0f};
            const float down[2] = {0.0f, 1.0f / size[1]};
            for (int pass = 0; pass < 2; ++pass) {
                const pl_shader_var variables[] = {
                    {pl_var_vec2("size"), size, true},
                    {pl_var_vec2("texel"), pass == 0 ? across : down, true},
                    {pl_var_float("sigma"), &smallSigma, true},
                    {pl_var_float("radius"), &radius, true},
                };
                if (!runShader("DELOS menu blur", nullptr, kGaussianShader, pass == 0 ? mid : blurred, pass == 0 ? blurred : mid,
                               variables, static_cast<int>(std::size(variables)))) return false;
            }
        }
        const float size[2] = {width, height};
        const float center[2] = {width / 2, height / 2};
        const float zoom = std::max(effect.zoom, 0.01f);
        const pl_shader_var variables[] = {
            {pl_var_vec2("size"), size, true},
            {pl_var_vec2("center"), center, true},
            {pl_var_float("zoom"), &zoom, true},
            {pl_var_float("limit"), &limit, true},
        };
        if (!runShader("DELOS video zoom", nullptr, kZoomShader, mid, posed, variables, static_cast<int>(std::size(variables)))) return false;
        pl_frame whole = textureFrame(posed, target.color);
        target.crop = {0, 0, width, height};
        return pl_render_image(renderer, &whole, &target, &pl_render_fast_params);
    }
};

/** The stream window's input, from SDL's event watch (owner thread) to [waitInput]'s reader. */
class InputQueue {
public:
    using Event = std::array<int32_t, DELOS_HDR_INPUT_FIELDS>;

    void open() { std::lock_guard<std::mutex> lock(mutex); events.clear(); running = true; }

    void close() {
        { std::lock_guard<std::mutex> lock(mutex); running = false; events.clear(); }
        arrived.notify_all();
    }

    void push(const Event& event) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (!running) return;
            // A stalled reader must not grow the queue without end: the oldest events go (motion is the bulk of them)
            if (events.size() >= kLimit) events.pop_front();
            events.push_back(event);
        }
        arrived.notify_all();
    }

    int wait(int32_t* out, int capacity, int timeoutMs) {
        std::unique_lock<std::mutex> lock(mutex);
        if (!running) return -1;
        arrived.wait_for(lock, std::chrono::milliseconds(std::max(timeoutMs, 0)), [this] { return !events.empty() || !running; });
        if (!running) return -1;
        int written = 0;
        while (!events.empty() && (written + 1) * DELOS_HDR_INPUT_FIELDS <= capacity) {
            std::copy(events.front().begin(), events.front().end(), out + written * DELOS_HDR_INPUT_FIELDS);
            events.pop_front();
            ++written;
        }
        return written;
    }

private:
    static constexpr size_t kLimit = 1024;
    std::mutex mutex;
    std::condition_variable arrived;
    std::deque<Event> events;
    bool running = false;
};

/** The stream window and its surface: made, shown and closed on SDL's owner thread. */
struct Window {
    SDL_Window* window = nullptr;
    Surface surface;
    std::string driver;
    std::atomic<uint32_t> id{0};
    std::atomic<bool> visible{false};
    std::atomic<int> drawableWidth{0};
    std::atomic<int> drawableHeight{0};
    std::atomic<int> pointsWidth{0};
    std::atomic<int> pointsHeight{0};

    /** The window's sizes, read on the owner thread where SDL keeps them. */
    void measure() {
        int w = 0;
        int h = 0;
        SDL_Vulkan_GetDrawableSize(window, &w, &h);
        drawableWidth.store(w, std::memory_order_relaxed);
        drawableHeight.store(h, std::memory_order_relaxed);
        SDL_GetWindowSize(window, &w, &h);
        pointsWidth.store(w, std::memory_order_relaxed);
        pointsHeight.store(h, std::memory_order_relaxed);
    }
};

/**
 * The display the DELOS window is on (its [bounds] in the window system's coordinates): the one with the same bounds, else the one
 * holding the middle of them, else the first. Owner thread.
 */
int displayFor(const int32_t bounds[4]) {
    const int count = SDL_GetNumVideoDisplays();
    if (bounds == nullptr || bounds[2] <= 0 || bounds[3] <= 0) return 0;
    const int middleX = bounds[0] + bounds[2] / 2;
    const int middleY = bounds[1] + bounds[3] / 2;
    int holding = -1;
    for (int display = 0; display < count; ++display) {
        SDL_Rect rect{};
        if (SDL_GetDisplayBounds(display, &rect) != 0) continue;
        if (rect.x == bounds[0] && rect.y == bounds[1] && rect.w == bounds[2] && rect.h == bounds[3]) return display;
        if (holding < 0 && middleX >= rect.x && middleX < rect.x + rect.w && middleY >= rect.y && middleY < rect.y + rect.h) holding = display;
    }
    return std::max(holding, 0);
}

/** How long the stream window's light takes to rise from the SDR picture's to the stream's own ([handOffPeak]). */
constexpr uint64_t kHandOffNanos = 700'000'000ULL;

/**
 * The light the stream window's picture is clipped at [elapsed] nanoseconds after it was shown (0: none): SDR white (203 nits) at
 * first, as the DELOS window's SDR picture showed it, then up to the picture's own peak ([sourcePeak]; unknown: 10000) along a smooth
 * curve over [kHandOffNanos], so the switch between the windows shows no jump and the highlights come in.
 */
float handOffPeak(uint64_t elapsed, float sourcePeak) {
    const float peak = sourcePeak > 0.0f ? sourcePeak : 10000.0f;
    if (elapsed >= kHandOffNanos || peak <= PL_COLOR_SDR_WHITE) return 0.0f;
    const float t = static_cast<float>(elapsed) / static_cast<float>(kHandOffNanos);
    const float eased = t * t * (3.0f - 2.0f * t);
    return PL_COLOR_SDR_WHITE * std::pow(peak / PL_COLOR_SDR_WHITE, eased);
}

/** The one stream window's presenter thread. */
class Presenter {
public:
    Window window;
    InputQueue input;

    bool start(int fps, int scaleMode) {
        std::unique_lock<std::mutex> lock(mutex);
        if (thread.joinable() || window.window == nullptr) return false;
        stopRequested = false;
        redraw = true;
        state = State::STARTING;
        for (auto& counter : counters) counter.store(0);
        acquireNanos.store(0);
        shownAt = 0;
        samples.clear();
        effect = kIdentityEffect;
        previewMaxWidth = 0;
        previewMaxHeight = 0;
        ambient = DelosHdrAmbient{};
        ambientDirty = true;
        glowPixels.clear();
        lastOverlay.clear();
        lastOverlayWidth = 0;
        this->scaleMode = scaleMode;
        this->fps = std::max(fps, 1);
        thread = std::thread(&Presenter::run, this);
        changed.wait_for(lock, std::chrono::seconds(5), [this] { return state != State::STARTING; });
        if (state == State::RUNNING) return true;
        stopRequested = true;
        changed.notify_all();
        lock.unlock();
        thread.join();
        return false;
    }

    void stop() {
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (!thread.joinable()) return;
            stopRequested = true;
        }
        changed.notify_all();
        thread.join();
        std::lock_guard<std::mutex> lock(mutex);
        overlayPixels.clear();
        overlayDirty = false;
        lastOverlay.clear();
        lastOverlayWidth = 0;
        previewMaxWidth = 0;
        previewMaxHeight = 0;
        dropPreview();
    }

    bool running() {
        std::lock_guard<std::mutex> lock(mutex);
        return state == State::RUNNING;
    }

    bool submit(const AVFrame* frame, const DelosHdrMetadata* metadata) {
        if (frame == nullptr) return false;
        AVFrame* copy = av_frame_clone(frame);
        if (copy == nullptr) return false;
        if (metadata != nullptr) attachMetadata(copy, *metadata);
        AVFrame* replaced = nullptr;
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (state != State::RUNNING) { av_frame_free(&copy); return false; }
            replaced = pending;
            pending = copy;
            pendingAt = nowNanos();
        }
        changed.notify_all();
        counters[DELOS_HDR_STAT_RECEIVED].fetch_add(1, std::memory_order_relaxed);
        if (replaced != nullptr) {
            av_frame_free(&replaced);
            // A frame replaced while the window is hidden was never meant to be shown
            if (window.visible.load(std::memory_order_relaxed)) counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
        }
        return true;
    }

    /** The interface's new picture; false (nothing uploaded, nothing drawn again) when it is the same as the last one. */
    bool setOverlay(const void* pixels, int width, int height, int rowBytes, bool rgba) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            const bool given = pixels != nullptr && width > 0 && height > 0 && rowBytes >= width * 4;
            const auto* bytes = static_cast<const uint8_t*>(pixels);
            const size_t length = given ? static_cast<size_t>(rowBytes) * height : 0;
            if (given ? lastOverlay.size() == length && lastOverlayWidth == width && lastOverlayRgba == rgba &&
                    std::memcmp(lastOverlay.data(), bytes, length) == 0
                : lastOverlay.empty() && lastOverlayWidth == 0) return false;
            if (given) {
                lastOverlay.assign(bytes, bytes + length);
                overlayPixels = lastOverlay;
                overlayWidth = width;
                overlayHeight = height;
                overlayRowBytes = rowBytes;
                overlayRgba = rgba;
            } else {
                lastOverlay.clear();
                overlayPixels.clear();
            }
            lastOverlayWidth = given ? width : 0;
            lastOverlayRgba = rgba;
            overlayDirty = true;
            redraw = true;
        }
        changed.notify_all();
        return true;
    }

    void setEffect(const DelosHdrEffect& value) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (std::memcmp(&value, &effect, sizeof(value)) == 0) return;
            effect = value;
            redraw = true;
        }
        changed.notify_all();
    }

    /** While the window is hidden, each new frame also becomes an SDR picture of at most [maxWidth] × [maxHeight]; 0 stops it. */
    void setPreview(int maxWidth, int maxHeight) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            previewMaxWidth = std::max(maxWidth, 0);
            previewMaxHeight = std::max(maxHeight, 0);
        }
        if (maxWidth <= 0 || maxHeight <= 0) dropPreview();
    }

    /**
     * Waits up to [timeoutMs] for an SDR picture newer than [after] and copies it (RGBA8) into [pixels], rows [rowBytes] apart, when it
     * fits [capacityWidth] × [capacityHeight] (null [pixels] only looks); returns its number, 0 when there is none.
     */
    uint64_t waitPreview(uint64_t after, void* pixels, int rowBytes, int capacityWidth, int capacityHeight, int* width, int* height,
                         int timeoutMs) {
        std::unique_lock<std::mutex> lock(previewMutex);
        previewReady.wait_for(lock, std::chrono::milliseconds(std::max(timeoutMs, 0)), [&] { return previewId > after; });
        if (previewId <= after || previewPixels.empty() || previewWidth > capacityWidth || previewHeight > capacityHeight) return 0;
        if (pixels != nullptr) {
            if (rowBytes < previewWidth * 4) return 0;
            auto* out = static_cast<uint8_t*>(pixels);
            const size_t row = static_cast<size_t>(previewWidth) * 4;
            for (int y = 0; y < previewHeight; ++y) std::memcpy(out + static_cast<size_t>(y) * rowBytes, &previewPixels[y * row], row);
        }
        *width = previewWidth;
        *height = previewHeight;
        return previewId;
    }

    void setAmbient(const DelosHdrAmbient* value) {
        const DelosHdrAmbient next = value != nullptr ? *value : DelosHdrAmbient{};
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (std::memcmp(&next, &ambient, sizeof(next)) == 0) return;
            ambient = next;
            ambientDirty = true;
            redraw = true;
        }
        changed.notify_all();
    }

    uint64_t ambientCopy(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        std::lock_guard<std::mutex> lock(mutex);
        if (glowSerial <= after || glowPixels.empty() || static_cast<size_t>(capacity) < glowPixels.size()) return 0;
        std::copy(glowPixels.begin(), glowPixels.end(), pixels);
        *width = glowWidth;
        *height = glowHeight;
        return glowSerial;
    }

    /** The window was shown, exposed or resized: its picture is drawn again. */
    void invalidate() {
        { std::lock_guard<std::mutex> lock(mutex); redraw = true; }
        changed.notify_all();
    }

    void stats(uint64_t* values, int count) const {
        uint64_t all[DELOS_HDR_STAT_COUNT];
        for (int i = 0; i < DELOS_HDR_STAT_COUNT; ++i) all[i] = counters[i].load(std::memory_order_relaxed);
        all[DELOS_HDR_STAT_DRAWABLE_WIDTH] = static_cast<uint64_t>(std::max(window.drawableWidth.load(), 0));
        all[DELOS_HDR_STAT_DRAWABLE_HEIGHT] = static_cast<uint64_t>(std::max(window.drawableHeight.load(), 0));
        for (int i = 0; i < std::min(count, static_cast<int>(DELOS_HDR_STAT_COUNT)); ++i) values[i] = all[i];
    }

    int drainSamples(int64_t* out, int capacity) {
        std::lock_guard<std::mutex> lock(samplesMutex);
        int written = 0;
        while (!samples.empty() && (written + 1) * DELOS_HDR_SAMPLE_FIELDS <= capacity) {
            std::copy(samples.front().begin(), samples.front().end(), out + written * DELOS_HDR_SAMPLE_FIELDS);
            samples.pop_front();
            ++written;
        }
        return written;
    }

    bool capture(uint16_t** pixels, int* width, int* height) {
        std::unique_lock<std::mutex> lock(mutex);
        if (state != State::RUNNING) return false;
        captureResult.clear();
        captureDone = false;
        captureRequested = true;
        changed.notify_all();
        captured.wait_for(lock, std::chrono::seconds(1), [this] { return captureDone || state != State::RUNNING; });
        captureRequested = false;
        if (!captureDone || captureResult.empty()) return false;
        auto* copy = static_cast<uint16_t*>(std::malloc(captureResult.size() * sizeof(uint16_t)));
        if (copy == nullptr) return false;
        std::copy(captureResult.begin(), captureResult.end(), copy);
        *pixels = copy;
        *width = captureWidth;
        *height = captureHeight;
        captureResult.clear();
        return true;
    }

private:
    enum class State { STOPPED, STARTING, RUNNING, FAILED };

    std::mutex mutex;
    std::condition_variable changed;
    std::condition_variable captured;
    std::thread thread;
    State state = State::STOPPED;
    bool stopRequested = false;
    bool redraw = false;
    AVFrame* pending = nullptr;
    uint64_t pendingAt = 0;
    DelosHdrEffect effect = kIdentityEffect;
    DelosHdrAmbient ambient{};
    bool ambientDirty = false;
    // Glow's newest copy of the picture, read back for the caller, and its number
    std::vector<uint32_t> glowPixels;
    int glowWidth = 0;
    int glowHeight = 0;
    uint64_t glowSerial = 0;
    std::vector<uint8_t> overlayPixels;
    // The interface's last picture as it was handed over, to know an unchanged one
    std::vector<uint8_t> lastOverlay;
    int lastOverlayWidth = 0;
    bool lastOverlayRgba = false;
    int overlayWidth = 0;
    int overlayHeight = 0;
    int overlayRowBytes = 0;
    bool overlayRgba = false;
    bool overlayDirty = false;
    bool captureRequested = false;
    bool captureDone = false;
    std::vector<uint16_t> captureResult;
    int captureWidth = 0;
    int captureHeight = 0;
    int scaleMode = 0;
    int fps = 60;
    std::atomic<uint64_t> counters[DELOS_HDR_STAT_COUNT]{};
    /** The part of the render time spent waiting for a swapchain image (pl_swapchain_start_frame), summed. */
    std::atomic<uint64_t> acquireNanos{0};
    /** When the window was shown (nowNanos), for the hand-off's light ([handOffPeak]); 0 before. */
    uint64_t shownAt = 0;
    std::mutex samplesMutex;
    std::deque<std::array<int64_t, DELOS_HDR_SAMPLE_FIELDS>> samples;
    // The SDR picture while the window is hidden: its bounds (mutex), the newest picture (previewMutex)
    int previewMaxWidth = 0;
    int previewMaxHeight = 0;
    std::mutex previewMutex;
    std::condition_variable previewReady;
    std::vector<uint8_t> previewPixels;
    int previewWidth = 0;
    int previewHeight = 0;
    uint64_t previewId = 0;
    bool previewFailed = false;

    /** Forgets the SDR picture; a waiter wakes with none. */
    void dropPreview() {
        {
            std::lock_guard<std::mutex> lock(previewMutex);
            previewPixels.clear();
            previewWidth = 0;
            previewHeight = 0;
        }
        previewReady.notify_all();
    }

    /** [frame] as the SDR picture, at its own shape within [maxWidth] × [maxHeight]; [colour] gets the frame's. Presenter thread. */
    void renderPreview(Compositor& compositor, pl_gpu gpu, const AVFrame* frame, int maxWidth, int maxHeight, pl_color_space& colour) {
        pl_frame image{};
        if (!mapFrame(gpu, frame, compositor.frameTextures, image)) return;
        colour = image.color;
        const float sourceWidth = image.crop.x1 - image.crop.x0;
        const float sourceHeight = image.crop.y1 - image.crop.y0;
        const float scale = std::min({1.0f, maxWidth / sourceWidth, maxHeight / sourceHeight});
        const int width = std::max(1, static_cast<int>(std::lround(sourceWidth * scale)));
        const int height = std::max(1, static_cast<int>(std::lround(sourceHeight * scale)));
        std::vector<uint8_t> pixels;
        const bool drawn = compositor.previewSdr(image, width, height, pixels);
        pl_unmap_avframe(gpu, &image);
        if (!drawn) {
            if (!previewFailed) logLine("the SDR picture could not be drawn");
            previewFailed = true;
            return;
        }
        {
            std::lock_guard<std::mutex> lock(previewMutex);
            previewPixels.swap(pixels);
            previewWidth = width;
            previewHeight = height;
            ++previewId;
        }
        previewReady.notify_all();
    }

    void finish(State result) {
        std::lock_guard<std::mutex> lock(mutex);
        state = result;
        if (pending != nullptr) av_frame_free(&pending);
        changed.notify_all();
        captured.notify_all();
    }

    void run() {
        Device device;
        std::string error;
        if (!device.choose(window.surface, error)) {
            logLine("stream window unavailable: %s", error.c_str());
            finish(State::FAILED);
            return;
        }
        pl_vulkan_swapchain_params swapchainParams{};
        swapchainParams.surface = window.surface.surface;
        // MAILBOX where the surface has it (Wayland compositors, gamescope): the newest frame is drawn as it arrives and the
        // compositor shows the newest at its refresh, as the DELOS window's frames are; FIFO made every frame wait for the display
        // (about 5 ms) and for a free image (about 7 ms) on the Steam Deck. libplacebo falls back to FIFO where MAILBOX is missing;
        // DELOS_HDR_PRESENT_MODE=fifo keeps FIFO (plvk.cpp's V-Sync order) for comparison.
        const char* presentMode = std::getenv("DELOS_HDR_PRESENT_MODE");
        const bool fifo = presentMode != nullptr && std::strcmp(presentMode, "fifo") == 0;
        swapchainParams.present_mode = fifo ? VK_PRESENT_MODE_FIFO_KHR : VK_PRESENT_MODE_MAILBOX_KHR;
        swapchainParams.swapchain_depth = fifo ? 1 : 2;
        // Some drivers do not dither 10-bit SDR output correctly (plvk.cpp)
        swapchainParams.disable_10bit_sdr = true;
        pl_swapchain swapchain = pl_vulkan_create_swapchain(device.vulkan, &swapchainParams);
        auto* compositor = swapchain != nullptr ? new Compositor(window.surface.log, device.vulkan->gpu) : nullptr;
        if (compositor == nullptr || !compositor->ready()) {
            logLine("stream window unavailable: no swapchain or renderer");
            delete compositor;
            if (swapchain != nullptr) pl_swapchain_destroy(&swapchain);
            device.close();
            finish(State::FAILED);
            return;
        }
        logLine("stream window: driver=%s device=%s hdr10=%s dmabuf=%s colourSpaces=%s gamescopeWsi=%s", window.driver.c_str(),
            device.name.c_str(), device.hdr10 ? "yes" : "no", device.importsDmaBuf() ? "yes" : "no", device.colourSpaces.c_str(),
            std::getenv("ENABLE_GAMESCOPE_WSI") != nullptr ? std::getenv("ENABLE_GAMESCOPE_WSI") : "unset");
        { std::lock_guard<std::mutex> lock(mutex); state = State::RUNNING; }
        changed.notify_all();

        present(swapchain, *compositor, device.vulkan->gpu);

        delete compositor;
        pl_swapchain_destroy(&swapchain);
        device.close();
        finish(State::STOPPED);
        logLine("stream window presenter stopped");
    }

    /**
     * The presenter's loop (plvk.cpp's waitToRender and renderFrame): wait for the queued present, then draw the newest frame, or the
     * last one again when the interface, the effect or the window changed. A hidden window is not presented to; while it is hidden,
     * a new frame becomes the SDR picture the DELOS window shows ([setPreview]).
     */
    void present(pl_swapchain swapchain, Compositor& compositor, pl_gpu gpu) {
        AVFrame* current = nullptr;
        uint64_t currentAt = 0;
        pl_color_space lastColour{};
        pl_color_transfer lastSwapchainTransfer = PL_COLOR_TRC_UNKNOWN;
        auto reportAt = Clock::now() + std::chrono::seconds(5);
        uint64_t reportedPresented = 0;
        // Ambient mode: the state the loop draws with, and when the picture was last copied
        DelosHdrAmbient ambientNow{};
        AmbientRead read;
        auto lastAmbientCopy = Clock::now() - std::chrono::seconds(1);
        for (;;) {
            {
                std::lock_guard<std::mutex> lock(mutex);
                if (stopRequested) break;
            }
            if (Clock::now() >= reportAt) {
                report(reportedPresented, lastColour, lastSwapchainTransfer);
                reportAt = Clock::now() + std::chrono::seconds(5);
            }
            const bool visible = window.visible.load(std::memory_order_acquire);
            if (visible && shownAt == 0) shownAt = nowNanos();
            // The hand-off's light still rises: the picture is drawn again at the display's pace, new frame or not
            const bool handingOff = visible && nowNanos() - shownAt < kHandOffNanos;
            if (visible) {
                // Waits until the swapchain takes another frame (FIFO: the queued present; MAILBOX: at once)
                pl_swapchain_swap_buffers(swapchain);
            }
            AVFrame* arrived = nullptr;
            uint64_t arrivedAt = 0;
            bool again = false;
            bool takeOverlay = false;
            bool wantCapture = false;
            DelosHdrEffect now{};
            std::vector<uint8_t> overlay;
            int overlayW = 0;
            int overlayH = 0;
            int overlayStride = 0;
            bool overlayIsRgba = false;
            int previewBoundW = 0;
            int previewBoundH = 0;
            {
                std::unique_lock<std::mutex> lock(mutex);
                changed.wait_for(lock, std::chrono::milliseconds(!visible ? 50 : handingOff ? 8 : 100),
                    [this] { return stopRequested || pending != nullptr || redraw || (captureRequested && !captureDone); });
                if (stopRequested) break;
                arrived = pending;
                arrivedAt = pendingAt;
                pending = nullptr;
                again = redraw || handingOff;
                redraw = false;
                now = effect;
                if (ambientDirty) {
                    ambientNow = ambient;
                    ambientDirty = false;
                }
                takeOverlay = overlayDirty;
                if (takeOverlay) {
                    overlay.swap(overlayPixels);
                    overlayW = overlayWidth;
                    overlayH = overlayHeight;
                    overlayStride = overlayRowBytes;
                    overlayIsRgba = overlayRgba;
                    overlayDirty = false;
                }
                wantCapture = captureRequested && !captureDone;
                previewBoundW = previewMaxWidth;
                previewBoundH = previewMaxHeight;
            }
            if (takeOverlay && !compositor.setOverlay(overlay.empty() ? nullptr : overlay.data(), overlayW, overlayH, overlayStride, overlayIsRgba))
                logLine("the interface could not be uploaded");
            if (arrived != nullptr) {
                if (current != nullptr) av_frame_free(&current);
                current = arrived;
                currentAt = arrivedAt;
                counters[DELOS_HDR_STAT_FRAME_WIDTH].store(static_cast<uint64_t>(current->width), std::memory_order_relaxed);
                counters[DELOS_HDR_STAT_FRAME_HEIGHT].store(static_cast<uint64_t>(current->height), std::memory_order_relaxed);
            }
            if (wantCapture) capture(compositor, gpu, current);
            if (!visible && arrived != nullptr && previewBoundW > 0) {
                pl_color_space colour{};
                renderPreview(compositor, gpu, current, previewBoundW, previewBoundH, colour);
                // The swapchain takes the stream's colour already: the window's first frame is then HDR too
                if (colour.transfer != PL_COLOR_TRC_UNKNOWN) hintColour(swapchain, colour, lastColour, current);
            }
            if (!visible || (arrived == nullptr && !again)) continue;
            const int drawableWidth = window.drawableWidth.load(std::memory_order_relaxed);
            const int drawableHeight = window.drawableHeight.load(std::memory_order_relaxed);
            int width = drawableWidth;
            int height = drawableHeight;
            if (width <= 0 || height <= 0 || !pl_swapchain_resize(swapchain, &width, &height)) {
                // The window is occluded or being set up: the picture is drawn again shortly
                invalidate();
                std::this_thread::sleep_for(std::chrono::milliseconds(10));
                continue;
            }
            const uint64_t started = nowNanos();
            pl_swapchain_frame swapchainFrame{};
            if (!pl_swapchain_start_frame(swapchain, &swapchainFrame)) {
                if (arrived != nullptr) counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                invalidate();
                continue;
            }
            acquireNanos.fetch_add(nowNanos() - started, std::memory_order_relaxed);
            pl_frame output{};
            pl_frame_from_swapchain(&output, &swapchainFrame);
            pl_frame image{};
            const bool mapped = current != nullptr && mapFrame(gpu, current, compositor.frameTextures, image);
            if (current != nullptr && !mapped) logLine("a decoded frame could not be mapped (pl_map_avframe_ex)");
            if (mapped) hintColour(swapchain, image.color, lastColour, current);
            if (swapchainFrame.color_space.transfer != lastSwapchainTransfer) {
                lastSwapchainTransfer = swapchainFrame.color_space.transfer;
                logLine("swapchain colour: transfer=%s", transferName(lastSwapchainTransfer));
            }
            // A new frame is copied for Ambient mode at most every DELOS_HDR_AMBIENT_INTERVAL_MS (Android's pace)
            const bool copyNow = mapped && arrived != nullptr && ambientNow.enabled > 0.5f &&
                Clock::now() - lastAmbientCopy >= std::chrono::milliseconds(DELOS_HDR_AMBIENT_INTERVAL_MS);
            read.copied = false;
            const float peakLimit = mapped && shownAt != 0 ? handOffPeak(nowNanos() - shownAt, image.color.hdr.max_luma) : 0.0f;
            if (!compositor.compose(mapped ? &image : nullptr, output, now, scaleMode, ambientNow, copyNow, read, peakLimit))
                logLine("drawing the window failed");
            if (copyNow) lastAmbientCopy = Clock::now();
            if (read.copied) {
                std::lock_guard<std::mutex> lock(mutex);
                glowPixels.swap(read.pixels);
                glowWidth = read.width;
                glowHeight = read.height;
                ++glowSerial;
            }
            const bool submitted = pl_swapchain_submit_frame(swapchain);
            // pl_unmap_avframe clears the frame: its colour is read first
            const bool pq = mapped && image.color.transfer == PL_COLOR_TRC_PQ;
            if (mapped) pl_unmap_avframe(gpu, &image);
            if (!submitted) logLine("pl_swapchain_submit_frame failed");
            if (arrived == nullptr) continue;
            if (!mapped || !submitted) {
                counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                continue;
            }
            const uint64_t done = nowNanos();
            const uint64_t wait = started > currentAt ? started - currentAt : 0;
            counters[DELOS_HDR_STAT_PRESENTED].fetch_add(1, std::memory_order_relaxed);
            if (pq) counters[DELOS_HDR_STAT_HDR_FRAMES].fetch_add(1, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_WAIT_NANOS].fetch_add(wait, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_RENDER_NANOS].fetch_add(done - started, std::memory_order_relaxed);
            std::lock_guard<std::mutex> lock(samplesMutex);
            if (samples.size() >= kSampleLimit) samples.pop_front();
            samples.push_back({static_cast<int64_t>(done), static_cast<int64_t>(wait), static_cast<int64_t>(done - started)});
        }
        if (current != nullptr) av_frame_free(&current);
        report(reportedPresented, lastColour, lastSwapchainTransfer);
    }

    /** The swapchain follows the stream's [colour]: the host switching HDR on or off mid-stream changes it (plvk.cpp). */
    static void hintColour(pl_swapchain swapchain, const pl_color_space& colour, pl_color_space& lastColour, const AVFrame* frame) {
        if (pl_color_space_equal(&colour, &lastColour)) return;
        lastColour = colour;
        pl_swapchain_colorspace_hint(swapchain, &colour);
        logLine("stream colour: transfer=%s peak=%.0f nits%s", transferName(colour.transfer), colour.hdr.max_luma,
            av_frame_get_side_data(frame, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA) != nullptr ? " (mastering metadata)" : "");
    }

    void capture(Compositor& compositor, pl_gpu gpu, const AVFrame* frame) {
        std::vector<uint16_t> pixels;
        int width = 0;
        int height = 0;
        pl_frame image{};
        if (frame != nullptr && mapFrame(gpu, frame, compositor.frameTextures, image)) {
            if (!compositor.capturePq(image, pixels, width, height)) pixels.clear();
            pl_unmap_avframe(gpu, &image);
        }
        std::lock_guard<std::mutex> lock(mutex);
        captureResult.swap(pixels);
        captureWidth = width;
        captureHeight = height;
        captureDone = true;
        captured.notify_all();
    }

    void report(uint64_t& reportedPresented, const pl_color_space& colour, pl_color_transfer swapchainTransfer) {
        uint64_t values[DELOS_HDR_STAT_COUNT];
        stats(values, DELOS_HDR_STAT_COUNT);
        const uint64_t presented = values[DELOS_HDR_STAT_PRESENTED];
        const double frames = std::max<double>(1, static_cast<double>(presented));
        logLine("counters presented=%llu (+%llu in 5 s) dropped=%llu hdrFrames=%llu frameWaitMs=%.2f renderMs=%.2f acquireMs=%.2f stream=%s "
            "swapchain=%s",
            static_cast<unsigned long long>(presented), static_cast<unsigned long long>(presented - reportedPresented),
            static_cast<unsigned long long>(values[DELOS_HDR_STAT_DROPPED]), static_cast<unsigned long long>(values[DELOS_HDR_STAT_HDR_FRAMES]),
            values[DELOS_HDR_STAT_WAIT_NANOS] / frames / 1e6, values[DELOS_HDR_STAT_RENDER_NANOS] / frames / 1e6,
            acquireNanos.load() / frames / 1e6, transferName(colour.transfer), transferName(swapchainTransfer));
        reportedPresented = presented;
    }

    static constexpr size_t kSampleLimit = 4096;
};

Presenter presenter;

/** The stream window's events, from inside SDL's pump on the owner thread. */
int watchEvents(void*, SDL_Event* event) {
    Window& window = presenter.window;
    const uint32_t ours = window.id.load(std::memory_order_acquire);
    if (ours == 0) return 0;
    InputQueue& input = presenter.input;
    switch (event->type) {
        case SDL_KEYDOWN:
        case SDL_KEYUP:
            if (event->key.windowID != ours) return 0;
            input.push({DELOS_HDR_INPUT_KEY, static_cast<int32_t>(event->key.keysym.scancode), static_cast<int32_t>(event->key.keysym.sym),
                        event->type == SDL_KEYDOWN ? 1 : 0, event->key.repeat != 0 ? 1 : 0, static_cast<int32_t>(event->key.keysym.mod), 0});
            return 0;
        case SDL_MOUSEMOTION:
            if (event->motion.windowID != ours || event->motion.which == SDL_TOUCH_MOUSEID) return 0;
            input.push({DELOS_HDR_INPUT_MOTION, event->motion.x, event->motion.y, event->motion.xrel, event->motion.yrel,
                        window.pointsWidth.load(std::memory_order_relaxed), window.pointsHeight.load(std::memory_order_relaxed)});
            return 0;
        case SDL_MOUSEBUTTONDOWN:
        case SDL_MOUSEBUTTONUP:
            if (event->button.windowID != ours || event->button.which == SDL_TOUCH_MOUSEID) return 0;
            input.push({DELOS_HDR_INPUT_BUTTON, event->button.button, event->type == SDL_MOUSEBUTTONDOWN ? 1 : 0, event->button.x,
                        event->button.y, window.pointsWidth.load(std::memory_order_relaxed), window.pointsHeight.load(std::memory_order_relaxed)});
            return 0;
        case SDL_MOUSEWHEEL: {
            if (event->wheel.windowID != ours || event->wheel.which == SDL_TOUCH_MOUSEID) return 0;
            const float flip = event->wheel.direction == SDL_MOUSEWHEEL_FLIPPED ? -1.0f : 1.0f;
            input.push({DELOS_HDR_INPUT_WHEEL, static_cast<int32_t>(event->wheel.preciseY * flip * 120.0f),
                        static_cast<int32_t>(event->wheel.preciseX * flip * 120.0f), 0, 0, 0, 0});
            return 0;
        }
        case SDL_FINGERDOWN:
        case SDL_FINGERMOTION:
        case SDL_FINGERUP: {
            if (event->tfinger.windowID != ours) return 0;
            const int action = event->type == SDL_FINGERDOWN ? 0 : (event->type == SDL_FINGERMOTION ? 1 : 2);
            input.push({DELOS_HDR_INPUT_TOUCH, action, static_cast<int32_t>(event->tfinger.fingerId & 0x7fffffff),
                        static_cast<int32_t>(std::lround(event->tfinger.x * 1e6)), static_cast<int32_t>(std::lround(event->tfinger.y * 1e6)), 0, 0});
            return 0;
        }
        case SDL_WINDOWEVENT:
            if (event->window.windowID != ours) return 0;
            switch (event->window.event) {
                case SDL_WINDOWEVENT_FOCUS_GAINED:
                case SDL_WINDOWEVENT_FOCUS_LOST:
                    input.push({DELOS_HDR_INPUT_FOCUS, event->window.event == SDL_WINDOWEVENT_FOCUS_GAINED ? 1 : 0, 0, 0, 0, 0, 0});
                    break;
                case SDL_WINDOWEVENT_CLOSE:
                    input.push({DELOS_HDR_INPUT_CLOSE, 0, 0, 0, 0, 0, 0});
                    break;
                case SDL_WINDOWEVENT_SIZE_CHANGED:
                case SDL_WINDOWEVENT_RESIZED:
                case SDL_WINDOWEVENT_SHOWN:
                case SDL_WINDOWEVENT_EXPOSED:
                    if (window.window != nullptr) window.measure();
                    presenter.invalidate();
                    break;
                default:
                    break;
            }
            return 0;
        default:
            return 0;
    }
}

int probe(char* report, int capacity) {
    std::string line;
    int result = DELOS_HDR_PROBE_UNAVAILABLE;
    if (presenter.window.window != nullptr) {
        line = "busy: the stream window is open";
    } else {
        std::string driver;
        std::string error;
        if (!startVideo(driver, error)) {
            line = "sdl-video=" + error;
        } else {
            SDL_Window* window = SDL_CreateWindow("DELOS HDR probe", SDL_WINDOWPOS_UNDEFINED, SDL_WINDOWPOS_UNDEFINED, 64, 64,
                SDL_WINDOW_VULKAN | SDL_WINDOW_HIDDEN);
            Surface surface;
            Device device;
            if (window == nullptr) {
                line = "driver=" + driver + " window=" + SDL_GetError();
            } else if (!surface.open(window, error) || !device.choose(surface, error)) {
                line = "driver=" + driver + " vulkan=" + error;
            } else {
                const bool dmabuf = device.importsDmaBuf();
                result = device.hdr10 && dmabuf ? DELOS_HDR_PROBE_HDR10 : DELOS_HDR_PROBE_SDR;
                line = "driver=" + driver + " device=" + device.name + " hdr10=" + (device.hdr10 ? "yes" : "no") +
                    " dmabuf=" + (dmabuf ? "yes" : "no") + " colourSpaces=" + device.colourSpaces;
            }
            device.close();
            surface.close();
            if (window != nullptr) SDL_DestroyWindow(window);
            SDL_QuitSubSystem(SDL_INIT_VIDEO);
        }
        const char* wsi = std::getenv("ENABLE_GAMESCOPE_WSI");
        line += std::string(" gamescopeWsi=") + (wsi != nullptr ? wsi : "unset");
    }
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}

bool openWindow(int width, int height, const int32_t display[4], char* report, int capacity) {
    Window& state = presenter.window;
    std::string error;
    if (state.window != nullptr || !startVideo(state.driver, error)) {
        if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s",
            state.window != nullptr ? "already open" : ("SDL video: " + error).c_str());
        return false;
    }
    // The controllers keep reaching the stream while another window has the focus
    SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");
    // A full-screen stream window that loses the focus stays as it is (Moonlight Qt sets the same)
    SDL_SetHint(SDL_HINT_VIDEO_MINIMIZE_ON_FOCUS_LOSS, "0");
    // A finger is a finger (the stream's interface takes touches as Android does), not a mouse as well
    SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "0");
    const int index = displayFor(display);
    state.window = SDL_CreateWindow("DELOS", SDL_WINDOWPOS_CENTERED_DISPLAY(index), SDL_WINDOWPOS_CENTERED_DISPLAY(index),
        std::max(width, 64), std::max(height, 64),
        SDL_WINDOW_VULKAN | SDL_WINDOW_HIDDEN | SDL_WINDOW_FULLSCREEN_DESKTOP | SDL_WINDOW_ALLOW_HIGHDPI);
    if (state.window == nullptr || !state.surface.open(state.window, error)) {
        if (state.window == nullptr) error = SDL_GetError();
        state.surface.close();
        if (state.window != nullptr) SDL_DestroyWindow(state.window);
        state.window = nullptr;
        SDL_QuitSubSystem(SDL_INIT_VIDEO);
        if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", error.c_str());
        return false;
    }
    state.measure();
    presenter.input.open();
    state.id.store(SDL_GetWindowID(state.window), std::memory_order_release);
    SDL_AddEventWatch(watchEvents, nullptr);
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "driver=%s display=%d", state.driver.c_str(), index);
    return true;
}

void setVisible(bool visible) {
    Window& state = presenter.window;
    if (state.window == nullptr || state.visible.load() == visible) return;
    if (visible) {
        SDL_ShowWindow(state.window);
        SDL_RaiseWindow(state.window);
    } else {
        SDL_HideWindow(state.window);
    }
    state.measure();
    state.visible.store(visible, std::memory_order_release);
    presenter.invalidate();
    logLine("stream window %s", visible ? "shown" : "hidden");
}

void setPointer(bool relative, bool cursorVisible) {
    if (presenter.window.window == nullptr) return;
    const bool captured = relative && presenter.window.visible.load();
    if (static_cast<bool>(SDL_GetRelativeMouseMode()) != captured) SDL_SetRelativeMouseMode(captured ? SDL_TRUE : SDL_FALSE);
    SDL_ShowCursor(cursorVisible && !captured ? SDL_ENABLE : SDL_DISABLE);
}

void closeWindow() {
    Window& state = presenter.window;
    if (state.window == nullptr) return;
    presenter.stop();
    SDL_DelEventWatch(watchEvents, nullptr);
    state.id.store(0, std::memory_order_release);
    presenter.input.close();
    if (SDL_GetRelativeMouseMode()) SDL_SetRelativeMouseMode(SDL_FALSE);
    state.visible.store(false);
    state.surface.close();
    SDL_DestroyWindow(state.window);
    state.window = nullptr;
    state.drawableWidth.store(0);
    state.drawableHeight.store(0);
    SDL_QuitSubSystem(SDL_INIT_VIDEO);
    logLine("stream window closed");
}

/**
 * Pumps SDL's events (the owner thread): the event watch (watchEvents) takes the window's as they come, so the queue drops them, as the
 * controllers' poll drops its own key and mouse copies; the controllers' events stay for their poll.
 */
void pumpEvents() {
    SDL_PumpEvents();
    SDL_FlushEvents(SDL_QUIT, SDL_SYSWMEVENT);
    SDL_FlushEvents(SDL_KEYDOWN, SDL_MOUSEWHEEL);
    SDL_FlushEvents(SDL_FINGERDOWN, SDL_MULTIGESTURE);
}

const DelosHdrApi api = {
    DELOS_HDR_API_VERSION,
    probe,
    openWindow,
    setVisible,
    setPointer,
    closeWindow,
    pumpEvents,
    [](int fps, int scaleMode) { return presenter.start(fps, scaleMode); },
    [] { presenter.stop(); },
    [](const AVFrame* frame, const DelosHdrMetadata* metadata) { return presenter.submit(frame, metadata); },
    [](const void* pixels, int width, int height, int rowBytes, bool rgba) { return presenter.setOverlay(pixels, width, height, rowBytes, rgba); },
    [](const DelosHdrEffect* effect) { presenter.setEffect(effect != nullptr ? *effect : kIdentityEffect); },
    [](int32_t* events, int capacity, int timeoutMs) { return presenter.input.wait(events, capacity, timeoutMs); },
    [](uint64_t* values, int count) { presenter.stats(values, count); },
    [](int64_t* samples, int capacity) { return presenter.drainSamples(samples, capacity); },
    [](uint16_t** pixels, int* width, int* height) { return presenter.capture(pixels, width, height); },
    [](uint16_t* pixels) { std::free(pixels); },
    [](int maxWidth, int maxHeight) { presenter.setPreview(maxWidth, maxHeight); },
    [](uint64_t after, void* pixels, int rowBytes, int capacityWidth, int capacityHeight, int* width, int* height, int timeoutMs) {
        return presenter.waitPreview(after, pixels, rowBytes, capacityWidth, capacityHeight, width, height, timeoutMs);
    },
    [](const DelosHdrAmbient* ambient) { presenter.setAmbient(ambient); },
    [](uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        return presenter.ambientCopy(after, pixels, capacity, width, height);
    },
};

std::string deviceName(pl_vk_inst instance, VkPhysicalDevice device) {
    auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(instance->get_proc_addr(instance->instance, "vkGetPhysicalDeviceProperties"));
    if (properties == nullptr) return "unknown";
    VkPhysicalDeviceProperties values{};
    properties(device, &values);
    return values.deviceName;
}

/** An RGBA16 texture of [width] × [height] read back after [draw] rendered into it in [colour]. */
template <typename Draw>
bool renderAndRead(pl_gpu gpu, int width, int height, const pl_color_space& colour, std::vector<uint16_t>& pixels, Draw draw) {
    pl_fmt format = pl_find_named_fmt(gpu, "rgba16");
    if (format == nullptr || !(format->caps & PL_FMT_CAP_RENDERABLE)) return false;
    pl_tex_params params{};
    params.w = width;
    params.h = height;
    params.format = format;
    params.renderable = true;
    params.host_readable = true;
    // A target larger than the picture has bars, which the renderer clears as the swapchain's are
    params.blit_dst = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
    pl_tex texture = pl_tex_create(gpu, &params);
    if (texture == nullptr) return false;
    pl_frame output = textureFrame(texture, colour);
    pixels.assign(static_cast<size_t>(width) * height * 4, 0);
    bool ok = draw(output);
    if (ok) {
        pl_tex_transfer_params transfer{};
        transfer.tex = texture;
        transfer.ptr = pixels.data();
        ok = pl_tex_download(gpu, &transfer);
    }
    pl_tex_destroy(gpu, &texture);
    return ok;
}

/** The RGB at ([x], [y]) of RGBA16 [pixels] [width] wide, in 0..1. */
std::array<float, 3> pixelAt(const std::vector<uint16_t>& pixels, int width, int x, int y) {
    const size_t at = (static_cast<size_t>(y) * width + x) * 4;
    return {pixels[at] / 65535.0f, pixels[at + 1] / 65535.0f, pixels[at + 2] / 65535.0f};
}

bool near(const std::array<float, 3>& rgb, float expected, float tolerance = 0.02f) {
    return std::all_of(rgb.begin(), rgb.end(), [&](float value) { return std::fabs(value - expected) < tolerance; });
}

/** A dark interface grey (a scrim or a panel): where the piecewise sRGB curve and gamma 2.2 differ most. */
constexpr uint8_t kDarkGrey = 26;

/** What the menu's blur check found ([checkMenuBlur]). */
struct BlurCheck {
    bool drawn = false;
    /** The blurred stripes, away from the window's edges: an even grey has both near 0.6. */
    float stripesMin = 1.0f;
    float stripesMax = 0.0f;
    /** The largest step between neighbours across the edge between the test picture's patches, and the value a sigma right of it. */
    float maxStep = 1.0f;
    float atSigma = 0.0f;
    float expectedAtSigma = 0.0f;

    bool ok() const {
        return drawn && stripesMin > 0.58f && stripesMax < 0.62f && maxStep < 0.01f && std::fabs(atSigma - expectedAtSigma) < 0.015f;
    }
};

/**
 * The menu's blur at full strength (sigma 16 window pixels) through [compositor]: over 1-pixel stripes of PQ 0.4 and 0.8 (fine detail
 * a blur of a sampled smaller picture turns into blotches), and across the edge between [image]'s patches (left grey, right bright)
 * compared with a Gaussian's.
 */
BlurCheck checkMenuBlur(pl_gpu gpu, Compositor& compositor, pl_frame& image, const pl_rect2df& full, int width, int height) {
    BlurCheck check;
    constexpr float sigma = 16.0f;
    DelosHdrEffect menu = kIdentityEffect;
    menu.blurSigma = sigma;
    const DelosHdrAmbient off{};
    AmbientRead read;
    pl_fmt format = pl_find_named_fmt(gpu, "rgba16");
    if (format == nullptr) return check;
    pl_tex_params params{};
    params.w = width;
    params.h = height;
    params.format = format;
    params.sampleable = true;
    params.host_writable = true;
    pl_tex stripes = pl_tex_create(gpu, &params);
    if (stripes == nullptr) return check;
    std::vector<uint16_t> values(static_cast<size_t>(width) * height * 4);
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const auto code = static_cast<uint16_t>(std::lround((x % 2 == 0 ? 0.4 : 0.8) * 65535.0));
            uint16_t* pixel = &values[(static_cast<size_t>(y) * width + x) * 4];
            pixel[0] = pixel[1] = pixel[2] = code;
            pixel[3] = 65535;
        }
    }
    pl_tex_transfer_params upload{};
    upload.tex = stripes;
    upload.ptr = values.data();
    std::vector<uint16_t> blurredStripes, blurredEdge;
    const bool stripesDrawn = pl_tex_upload(gpu, &upload) &&
        renderAndRead(gpu, width, height, pl_color_space_hdr10, blurredStripes, [&](const pl_frame& output) {
            pl_frame source = textureFrame(stripes, pl_color_space_hdr10);
            return compositor.compose(&source, output, menu, 0, off, false, read);
        });
    const bool edgeDrawn = renderAndRead(gpu, width, height, pl_color_space_hdr10, blurredEdge, [&](const pl_frame& output) {
        image.crop = full;
        return compositor.compose(&image, output, menu, 0, off, false, read);
    });
    pl_tex_destroy(gpu, &stripes);
    check.drawn = stripesDrawn && edgeDrawn;
    if (!check.drawn) return check;
    const int margin = static_cast<int>(3 * sigma);
    for (int y = std::min(margin, height / 2); y < std::max(height - margin, height / 2 + 1); y += 2) {
        for (int x = margin; x < width - margin; ++x) {
            const float value = pixelAt(blurredStripes, width, x, y)[1];
            check.stripesMin = std::min(check.stripesMin, value);
            check.stripesMax = std::max(check.stripesMax, value);
        }
    }
    const int row = height / 2;
    check.maxStep = 0.0f;
    for (int x = 1; x < width; ++x)
        check.maxStep = std::max(check.maxStep, std::fabs(pixelAt(blurredEdge, width, x, row)[1] - pixelAt(blurredEdge, width, x - 1, row)[1]));
    // The patches meet at width / 2; the pixel whose middle is about a sigma right of it
    const int x = width / 2 + static_cast<int>(sigma);
    const float distance = x + 0.5f - width / 2.0f;
    const float share = 0.5f * (1.0f + std::erf(distance / (sigma * std::sqrt(2.0f))));
    const float grey = pixelAt(blurredEdge, width, margin / 4, row)[1];
    const float bright = pixelAt(blurredEdge, width, width - 1 - margin / 4, row)[1];
    check.atSigma = pixelAt(blurredEdge, width, x, row)[1];
    check.expectedAtSigma = grey + (bright - grey) * share;
    return check;
}
} // namespace

extern "C" __attribute__((visibility("default"))) const DelosHdrApi* delos_hdr_api(void) { return &api; }

extern "C" __attribute__((visibility("default"))) int delos_hdr_offscreen_check(const AVFrame* frame, const DelosHdrMetadata* metadata,
                                                                                char* report, int capacity) {
    std::string line;
    int result = 0;
    void* loader = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    auto getProcAddr = loader != nullptr ? reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(loader, "vkGetInstanceProcAddr")) : nullptr;
    pl_log log = createLog();
    pl_vk_inst instance = nullptr;
    pl_vulkan vulkan = nullptr;
    AVFrame* copy = nullptr;
    if (getProcAddr == nullptr) {
        line = "no Vulkan loader";
    } else {
        pl_vk_inst_params instanceParams = pl_vk_inst_default_params;
        instanceParams.get_proc_addr = getProcAddr;
        instance = pl_vk_inst_create(log, &instanceParams);
        if (instance != nullptr) {
            pl_vulkan_params params = pl_vulkan_default_params;
            params.instance = instance->instance;
            params.get_proc_addr = instance->get_proc_addr;
            vulkan = pl_vulkan_create(log, &params);
        }
        if (vulkan == nullptr) line = "no Vulkan device";
    }
    if (vulkan != nullptr) {
        pl_gpu gpu = vulkan->gpu;
        auto* compositor = new Compositor(log, gpu);
        copy = av_frame_clone(frame);
        if (copy != nullptr && metadata != nullptr) attachMetadata(copy, *metadata);
        pl_frame image{};
        if (!compositor->ready() || copy == nullptr || !mapFrame(gpu, copy, compositor->frameTextures, image)) {
            line = std::string("map failed for ") + av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format));
            result = -1;
        } else {
            const int width = static_cast<int>(image.crop.x1 - image.crop.x0);
            const int height = static_cast<int>(image.crop.y1 - image.crop.y0);
            const pl_rect2df full = image.crop;
            const DelosHdrAmbient off{};
            AmbientRead read;
            const auto plain = [&](const pl_color_space& colour, std::vector<uint16_t>& pixels, const DelosHdrEffect& effect) {
                return renderAndRead(gpu, width, height, colour, pixels, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, effect, 0, off, false, read);
                });
            };
            std::vector<uint16_t> hdr, sdr, blurred, interface, shot, ambientPixels;
            // 1. The PQ code values come through an HDR10 target unchanged; an SDR target keeps the bright patch brighter
            const bool hdrDrawn = plain(pl_color_space_hdr10, hdr, kIdentityEffect);
            const bool sdrDrawn = plain(pl_color_space_srgb, sdr, kIdentityEffect);
            // 2. The effect path (the menu's blur): a flat patch keeps its value away from the edge between the patches
            DelosHdrEffect blur = kIdentityEffect;
            blur.blurSigma = 4.0f;
            const bool blurDrawn = plain(pl_color_space_hdr10, blurred, blur);
            // 2a. The menu's full blur over fine detail (1-pixel stripes of PQ 0.4 and 0.8) is a smooth Gaussian: an even 0.6
            //     everywhere, no blocks (a blur drawn by sampling a smaller picture shows blotches of the stripes' extremes); across
            //     the edge between the patches it rises in small steps, a sigma from the edge where a Gaussian puts it
            BlurCheck blurCheck = checkMenuBlur(gpu, *compositor, image, full, width, height);
            // 2b. The menu closes: the picture is exactly the plain one again, also after a blur the backdrop's end leaves a hair above
            //     0 (the blocks that stayed after the menu)
            std::vector<uint16_t> afterMenu, leftover;
            DelosHdrEffect hair = kIdentityEffect;
            hair.blurSigma = 0.575f;
            const bool closedDrawn = plain(pl_color_space_hdr10, afterMenu, kIdentityEffect) && plain(pl_color_space_hdr10, leftover, hair);
            const bool closedExact = closedDrawn && hdrDrawn && afterMenu == hdr && leftover == hdr;
            // 2c. The hand-off: the window's first frame clips the light at SDR white as the SDR picture does (the 1000-nit patch at
            //     PQ 0.58, the reference grey unchanged), and its light rises to the picture's own over the hand-off
            std::vector<uint16_t> handOff;
            const bool handOffDrawn = renderAndRead(gpu, width, height, pl_color_space_hdr10, handOff, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, off, false, read, PL_COLOR_SDR_WHITE);
            });
            const auto handOffGrey = handOffDrawn ? pixelAt(handOff, width, width / 4, height / 2) : std::array<float, 3>{};
            const auto handOffBright = handOffDrawn ? pixelAt(handOff, width, 3 * width / 4, height / 2) : std::array<float, 3>{};
            //     In a window with bars (twice the picture's height) the bars stay black and libplacebo reports nothing (its clear of
            //     the bars needs a texture it can blit into)
            std::vector<uint16_t> handOffBarsPixels;
            const int errorsBefore = placeboErrors.load();
            const bool handOffBarsDrawn = renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, handOffBarsPixels, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, off, false, read, PL_COLOR_SDR_WHITE);
            });
            const auto handOffBar = handOffBarsDrawn ? pixelAt(handOffBarsPixels, width, width / 8, height / 4) : std::array<float, 3>{1, 1, 1};
            const bool handOffBars = handOffBarsDrawn && near(handOffBar, 0.0f, 0.01f) && placeboErrors.load() == errorsBefore;
            const bool handOffCurve = handOffPeak(0, 1015.0f) == PL_COLOR_SDR_WHITE &&
                handOffPeak(kHandOffNanos / 2, 1015.0f) > PL_COLOR_SDR_WHITE &&
                handOffPeak(kHandOffNanos / 2, 1015.0f) < 1015.0f &&
                handOffPeak(kHandOffNanos, 1015.0f) == 0.0f;
            // 3. The interface: an opaque white overlay over the right quarter (the 1000-nit patch) is SDR white, 203 nits,
            //    PQ 0.5806 (BT.2408); over the left eighth an opaque black is black and a dark grey (26) is gamma 2.2 of 203 nits, as
            //    the desktop shows an SDR window (the piecewise sRGB curve would read about 0.19); the transparent rest leaves the
            //    picture as it is
            std::vector<uint8_t> panels(static_cast<size_t>(width) * height * 4, 0);
            for (int y = 0; y < height; ++y) {
                uint8_t* row = &panels[static_cast<size_t>(y) * width * 4];
                for (int x = 0; x < width / 8; ++x) {
                    const uint8_t grey = x < width / 16 ? 0 : kDarkGrey;
                    row[x * 4] = row[x * 4 + 1] = row[x * 4 + 2] = grey;
                    row[x * 4 + 3] = 255;
                }
                std::fill(row + 3 * (width / 4) * 4, row + width * 4, uint8_t{255});
            }
            const bool overlaid = compositor->setOverlay(panels.data(), width, height, width * 4, false) &&
                plain(pl_color_space_hdr10, interface, kIdentityEffect);
            compositor->setOverlay(nullptr, 0, 0, 0, false);
            // 4. The SDR picture the DELOS window shows before the stream window: reference white is SDR white, the 1000-nit patch
            //    no darker
            std::vector<uint8_t> preview;
            image.crop = full;
            const bool previewed = compositor->previewSdr(image, width / 2, height / 2, preview);
            const auto previewAt = [&](int x) { return previewed ? preview[(static_cast<size_t>(height / 4) * (width / 2) + x) * 4 + 1] / 255.0f : 0.0f; };
            const float previewGrey = previewAt(width / 8);
            const float previewBright = previewAt(3 * width / 8);
            // 5. The screenshot's source: the picture in PQ code values at its own size
            int shotWidth = 0;
            int shotHeight = 0;
            image.crop = full;
            const bool shotTaken = compositor->capturePq(image, shot, shotWidth, shotHeight);
            // 6. Ambient mode (Blur at full opacity): a window twice the picture's height has bars above and below it, filled with the
            //    picture as the SDR picture has it (the reference grey and the 1000-nit patch both SDR white) and blurred: SDR white,
            //    as the DELOS window's fill of the SDR picture; the picture between them is untouched
            DelosHdrAmbient ambient{};
            ambient.enabled = 1;
            ambient.copySize[0] = static_cast<float>(std::max(1, width / 12));
            ambient.copySize[1] = static_cast<float>(std::max(1, height / 12));
            ambient.sigma = 1.5f;
            ambient.radius = 5;
            ambient.crop[2] = 1;
            ambient.crop[3] = 1;
            ambient.saturation = 1;
            ambient.opacity = 1;
            ambient.barCount = 2;
            const float bars[8] = {0, 0, static_cast<float>(width), height / 2.0f, 0, 1.5f * height, static_cast<float>(width), height / 2.0f};
            std::copy(std::begin(bars), std::end(bars), ambient.bars);
            const bool ambientDrawn = renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, ambientPixels, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, ambient, true, read);
            });
            // 7. Glow: every slice of the top edge lit green lights the top bar beside the picture; the bottom edge has no light,
            //    so its bar stays black; the copy for the edge sampling comes back at its size
            DelosHdrAmbient glow = ambient;
            glow.style = 1;
            glow.copySize[0] = 256;
            glow.copySize[1] = std::round(256.0f * height / width);
            glow.fieldSize[0] = std::ceil(width / 4.0f);
            glow.fieldSize[1] = std::ceil(2.0f * height / 4.0f);
            glow.sigma = 1.0f;
            glow.radius = 3;
            glow.size[0] = static_cast<float>(width);
            glow.size[1] = 2.0f * height;
            const float viewport[4] = {0, height / 2.0f, static_cast<float>(width), static_cast<float>(height)};
            std::copy(std::begin(viewport), std::end(viewport), glow.viewport);
            glow.topAndBottom = 1;
            glow.count = 64;
            glow.margin = 20;
            glow.barSizes[0] = height / 2.0f;
            glow.barSizes[1] = height / 2.0f;
            glow.seeds[0] = 1.3f;
            glow.seeds[1] = 4.7f;
            for (int i = 0; i < 64; ++i) {
                glow.slices[4 * i + 1] = 1.0f;
                glow.slices[4 * i + 3] = 0.8f;
            }
            std::vector<uint16_t> glowPixels;
            AmbientRead glowRead;
            const bool glowDrawn = renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, glowPixels, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, glow, true, glowRead);
            });
            // The copy comes back asynchronously: once the GPU is done, the next drawing hands it over
            pl_gpu_finish(gpu);
            if (!glowRead.copied) {
                std::vector<uint16_t> again;
                renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, again, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, kIdentityEffect, 0, glow, false, glowRead);
                });
            }
            const int y = height / 2;
            char text[1400];
            const auto hl = hdrDrawn ? pixelAt(hdr, width, width / 4, y) : std::array<float, 3>{};
            const auto hr = hdrDrawn ? pixelAt(hdr, width, 3 * width / 4, y) : std::array<float, 3>{};
            const auto sl = sdrDrawn ? pixelAt(sdr, width, width / 4, y) : std::array<float, 3>{};
            const auto sr = sdrDrawn ? pixelAt(sdr, width, 3 * width / 4, y) : std::array<float, 3>{};
            const auto bl = blurDrawn ? pixelAt(blurred, width, width / 4, y) : std::array<float, 3>{};
            const auto ui = overlaid ? pixelAt(interface, width, 7 * width / 8, y) : std::array<float, 3>{};
            const auto uiBlack = overlaid ? pixelAt(interface, width, width / 32, y) : std::array<float, 3>{1, 1, 1};
            const auto uiDark = overlaid ? pixelAt(interface, width, 3 * width / 32, y) : std::array<float, 3>{};
            const auto under = overlaid ? pixelAt(interface, width, 5 * width / 8, y) : std::array<float, 3>{};
            const float darkPq = pqCode(PL_COLOR_SDR_WHITE * std::pow(kDarkGrey / 255.0f, 2.2f));
            const auto sh = shotTaken ? pixelAt(shot, shotWidth, 3 * shotWidth / 4, shotHeight / 2) : std::array<float, 3>{};
            const auto barTop = ambientDrawn ? pixelAt(ambientPixels, width, width / 8, height / 4) : std::array<float, 3>{};
            const auto barBottom = ambientDrawn ? pixelAt(ambientPixels, width, width / 8, 7 * height / 4) : std::array<float, 3>{};
            const auto between = ambientDrawn ? pixelAt(ambientPixels, width, width / 4, height) : std::array<float, 3>{};
            const auto lit = glowDrawn ? pixelAt(glowPixels, width, width / 2, height / 2 - 3) : std::array<float, 3>{};
            const auto dark = glowDrawn ? pixelAt(glowPixels, width, width / 2, 3 * height / 2 + 3) : std::array<float, 3>{};
            std::snprintf(text, sizeof(text),
                "device=%s format=%s dmabuf=%s stream=%s peak=%.0f hdr10=%.3f|%.3f srgb=%.3f|%.3f blurred=%.3f interfaceWhite=%.4f "
                "interfaceBlack=%.4f interfaceDark=%.4f(%.4f) besideInterface=%.3f sdrPicture=%.3f|%.3f capture=%dx%d:%.3f "
                "ambientBars=%.3f|%.3f ambientPicture=%.3f glowLit=%.3f,%.3f,%.3f glowDark=%.3f glowCopy=%dx%d "
                "menuBlurStripes=%.3f..%.3f menuBlurStep=%.4f menuBlurAtSigma=%.3f(%.3f) menuClosedExact=%s handOff=%.3f|%.3f handOffCurve=%s "
                "handOffBars=%s",
                deviceName(instance, vulkan->phys_device).c_str(), av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format)),
                (gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0 ? "yes" : "no", transferName(image.color.transfer),
                image.color.hdr.max_luma, hl[1], hr[1], sl[1], sr[1], bl[1], ui[1], uiBlack[1], uiDark[1], darkPq, under[1],
                previewGrey, previewBright, shotWidth, shotHeight, sh[1], barTop[1], barBottom[1], between[1], lit[0], lit[1], lit[2],
                dark[1], glowRead.width, glowRead.height, blurCheck.stripesMin, blurCheck.stripesMax, blurCheck.maxStep,
                blurCheck.atSigma, blurCheck.expectedAtSigma, closedExact ? "yes" : "no", handOffGrey[1], handOffBright[1],
                handOffCurve ? "yes" : "no", handOffBars ? "yes" : "no");
            line = text;
            const bool ok = hdrDrawn && sdrDrawn && blurDrawn && overlaid && previewed && shotTaken && ambientDrawn && glowDrawn &&
                near(hl, kSmokeGreyPq) && near(hr, kSmokeBrightPq) && sr[1] > sl[1] && sl[1] > 0.1f &&
                near(bl, kSmokeGreyPq) && near(ui, kSmokeSdrWhitePq, 0.01f) && near(uiBlack, 0.0f, 0.01f) && near(uiDark, darkPq, 0.01f) &&
                near(under, kSmokeBrightPq) && previewGrey > 0.95f && previewBright >= previewGrey &&
                shotWidth == width && shotHeight == height && near(sh, kSmokeBrightPq) &&
                near(barTop, kSmokeSdrWhitePq, 0.01f) && std::fabs(barBottom[1] - barTop[1]) < 0.01f &&
                near(between, kSmokeGreyPq) &&
                lit[1] > 0.2f && lit[1] > lit[0] + 0.1f && lit[1] > lit[2] + 0.1f && dark[1] < 0.05f &&
                glowRead.copied && glowRead.width == 256 && glowRead.height == static_cast<int>(glow.copySize[1]) &&
                glowRead.pixels.size() == static_cast<size_t>(glowRead.width) * glowRead.height &&
                blurCheck.ok() && closedExact && handOffDrawn && near(handOffGrey, kSmokeGreyPq) &&
                near(handOffBright, kSmokeSdrWhitePq, 0.01f) && handOffCurve && handOffBars;
            result = ok ? 1 : -1;
            pl_unmap_avframe(gpu, &image);
        }
        delete compositor;
    }
    if (copy != nullptr) av_frame_free(&copy);
    if (vulkan != nullptr) pl_vulkan_destroy(&vulkan);
    if (instance != nullptr) pl_vk_inst_destroy(&instance);
    pl_log_destroy(&log);
    if (loader != nullptr) dlclose(loader);
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}
