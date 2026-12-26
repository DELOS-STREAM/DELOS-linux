// SPDX-License-Identifier: GPL-3.0-or-later
// The HDR presenter (DELOS-STREAM/DELOS-linux#7): a stream window of its own whose Vulkan swapchain libplacebo draws the decoded
// frames into, in the display's HDR10 colour space where the window's surface offers it, with the stream's interface over them as a
// libplacebo overlay. The device choice, the swapchain, the frame mapping (pl_map_avframe_ex), the HDR metadata, the overlay and
// the pacing are ported from Moonlight Qt's Vulkan renderer (app/streaming/video/ffmpeg-renderers/plvk.cpp, GPL-3.0, Cameron Gutman
// and the Moonlight contributors). The video's effects (the menu's blur, the exit's zoom, the launch's arrival) follow the DELOS
// window's own (StreamScreen's video layer, LaunchArrivalPass). The interface is drawn on the GPU by Skia's Vulkan backend on this
// presenter's device, on the presenter's own thread (the interface's renderer replays the UI thread's recorded pictures), so only
// that thread ever uses the device.
#include "hdr_presenter_api.h"
#include "video_placement.h"
#include "hdr_session.h"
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
#include <libplacebo/cache.h>
#include <libplacebo/dispatch.h>
#include <libplacebo/log.h>
#include <libplacebo/renderer.h>
#include <libplacebo/shaders/custom.h>
#include <libplacebo/vulkan.h>

#include <SDL.h>
#include <SDL_vulkan.h>
#include <cerrno>
#include <dlfcn.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <strings.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <functional>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>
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

/** gamescope runs this session (Steam Deck Game Mode, Steam's Big Picture session). */
bool inGamescope() {
    const char* desktop = std::getenv("XDG_CURRENT_DESKTOP");
    return std::getenv("GAMESCOPE_WAYLAND_DISPLAY") != nullptr || (desktop != nullptr && strcasestr(desktop, "gamescope") != nullptr);
}

/**
 * The window system for the stream window. In gamescope an X11 window: gamescope's Vulkan layer gives X11 surfaces its HDR colour
 * spaces, while its Wayland path has none yet. On a Wayland desktop a native Wayland window: an X11 (XWayland) window is never HDR.
 * DELOS_HDR_VIDEO_DRIVER overrides it.
 */
std::string preferredVideoDriver() {
    if (const char* forced = std::getenv("DELOS_HDR_VIDEO_DRIVER"); forced != nullptr && forced[0] != '\0') return forced;
    if (inGamescope()) return "x11";
    if (const char* wayland = std::getenv("WAYLAND_DISPLAY"); wayland != nullptr && wayland[0] != '\0') return "wayland";
    return "x11";
}

/**
 * gamescope gives a Vulkan surface its HDR colour spaces through its WSI layer (VK_LAYER_FROG_gamescope_wsi), an implicit layer that is
 * on only with ENABLE_GAMESCOPE_WSI=1: Steam sets it for what it starts, but a launcher or a non-Steam shortcut may not pass it on. Set
 * before the stream window's Vulkan instance, the first one the presenter makes. Owner thread.
 */
void enableGamescopeWsi() {
    if (inGamescope() && std::getenv("ENABLE_GAMESCOPE_WSI") == nullptr) setenv("ENABLE_GAMESCOPE_WSI", "1", 0);
}

/**
 * SDL's video for the stream window with [preferredVideoDriver]. SDL reads its driver hint only when video starts, and the rest of
 * DELOS (Lee's EGL window, the graphics probe) keeps its own choice: the hint is put back once video runs. Owner thread.
 */
bool startVideo(std::string& driver, std::string& error) {
    enableGamescopeWsi();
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
void place(pl_rect2df& source, pl_rect2df& target, int placement) {
    DelosVideoPlacement::place(source, target, placement);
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

constexpr DelosHdrEffect kIdentityEffect = {1.0f, 0.0f, 0.0f, {1.0f, 1.0f}, 0.0f, 0.0f, 0.0f, 0.0f, {0.0f, 0.0f, 0.0f, 0.0f}, {0.0f, 0.0f},
                                            0.0f, 0.0f, 0};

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
 * A cubic B-spline sample of [tex] ([texSize] texels) at [uv], in four bilinear reads: the blurred video is drawn small and scaled
 * back up several times over, where bilinear filtering's creases showed as lines and segments in the menu's blur; the B-spline is
 * smooth across texels.
 */
constexpr const char* kSmoothSample = R"(
vec3 smoothSample(sampler2D tex, vec2 uv, vec2 texSize) {
    vec2 p = uv * texSize - 0.5;
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 f2 = f * f;
    vec2 f3 = f2 * f;
    vec2 w0 = (1.0 - 3.0 * f + 3.0 * f2 - f3) / 6.0;
    vec2 w1 = (4.0 - 6.0 * f2 + 3.0 * f3) / 6.0;
    vec2 w2 = (1.0 + 3.0 * f + 3.0 * f2 - 3.0 * f3) / 6.0;
    vec2 w3 = f3 / 6.0;
    vec2 g0 = w0 + w1;
    vec2 g1 = w2 + w3;
    vec2 c0 = (i - 0.5 + w1 / g0) / texSize;
    vec2 c1 = (i + 1.5 + w3 / g1) / texSize;
    return g0.y * (g0.x * texture(tex, vec2(c0.x, c0.y)).rgb + g1.x * texture(tex, vec2(c1.x, c0.y)).rgb) +
           g1.y * (g0.x * texture(tex, vec2(c0.x, c1.y)).rgb + g1.x * texture(tex, vec2(c1.x, c1.y)).rgb);
}
)";

/**
 * The video in the window as the DELOS window's video layer draws it under the menu and the exit: [src] is the whole window (the
 * picture in its place, black bars, blurred when the menu blurs it; [srcSize] texels, smaller when blurred, then sampled with the
 * B-spline when [smoothUp] is 1), zoomed by [zoom] about the window's middle ([center]); outside the window is black. [size] is the
 * window's size.
 */
constexpr const char* kZoomShader = R"(
    color = vec4(0.0, 0.0, 0.0, 1.0);
    vec2 q = (gl_FragCoord.xy - center) / zoom + center;
    if (q.x >= 0.0 && q.y >= 0.0 && q.x <= size.x && q.y <= size.y)
        color.rgb = smoothUp > 0.5 ? smoothSample(src, q / size, srcSize) : texture(src, q / size).rgb;
)";

/**
 * The launch's arrival (the DELOS window's LaunchArrivalPass, Android's arrival.frag): [src] is the picture at its own size
 * ([sourceSize]), already blurred; it is drawn posed (scale, skew, wave, RGB split) into [area] (x, y, width, height, window pixels
 * from the top left), the window black around it.
 */
constexpr const char* kArrivalShader = R"(
    color = vec4(0.0, 0.0, 0.0, 1.0);
    vec2 position = gl_FragCoord.xy;
    if (position.x >= area.x && position.y >= area.y && position.x <= area.x + area.z && position.y <= area.y + area.w) {
        vec2 p = (position - area.xy) / area.zw - 0.5;
        p.y -= p.x * pose.z;
        p /= pose.xy;
        p += vec2(sin(p.y * 8.0) * cos(p.x * 3.0), sin(p.x * 7.0) * cos(p.y * 3.0)) * pose.w * 0.45 / sourceSize;
        p += 0.5;
        vec2 lowest = 0.5 / sourceSize;
        vec2 highest = 1.0 - lowest;
        if (chromatic < 0.05) {
            color.rgb = texture(src, clamp(p, lowest, highest)).rgb;
        } else {
            vec2 split = vec2(1.0, 0.2) * chromatic / sourceSize;
            color.r = texture(src, clamp(p - split, lowest, highest)).r;
            color.g = texture(src, clamp(p, lowest, highest)).g;
            color.b = texture(src, clamp(p + split, lowest, highest)).b;
        }
    }
)";

/**
 * The Compact capsule's backdrop ([DelosHdrEffect.pill]): [src] is the window's video blurred, at any size ([size] is the window's);
 * this target covers the window pixels from [origin] on. Inside the rounded rectangle [rect] (x, y, width, height, corner radii
 * [radii], window pixels) the blurred video at [alpha], premultiplied, edge anti-aliased over a pixel; outside it nothing.
 */
constexpr const char* kPillShader = R"(
    vec2 p = gl_FragCoord.xy + origin;
    vec3 c = smoothSample(src, p / size, srcSize);
    vec2 halfSize = rect.zw * 0.5;
    vec2 r = max(radii, vec2(0.001));
    vec2 q = abs(p - (rect.xy + halfSize)) - (halfSize - r);
    float outside = length(max(q, vec2(0.0)) / r);
    float m = clamp(0.5 - (outside - 1.0) * min(r.x, r.y), 0.0, 1.0) * alpha;
    color = vec4(c * m, m);
)";

/** Whether [effect] has the Compact capsule's backdrop to draw. */
bool hasPill(const DelosHdrEffect& effect) {
    return effect.pillAlpha > 0.0f && effect.pill[2] >= 1.0f && effect.pill[3] >= 1.0f;
}

/** Whether [effect] poses the picture for the launch's arrival. */
bool arriving(const DelosHdrEffect& effect) {
    return effect.arrival > 0.5f;
}

/**
 * The brightness the compositor shows SDR windows' white at, in the PQ the window presents: PL_COLOR_SDR_WHITE = 203 nits on a
 * desktop (BT.2408; KWin maps a PQ window's reference white, 203 nits, to its SDR brightness, where it shows SDR windows' white, so
 * the interface matches them whatever that setting is); in gamescope, which shows PQ as it is, the brightness it gives SDR windows
 * (DelosHdrSession::gamescopeSdrWhiteNits). Set when the window opens; on a desktop showing EDR, [refreshInterfaceWhite].
 */
std::atomic<float> g_sdrWhiteNits{PL_COLOR_SDR_WHITE};

/**
 * Measured on the Steam Deck OLED's KDE desktop (KWin 6.7, which shows its panel as EDR only, SteamOS#2353): KWin maps a PQ window's
 * peak (its HDR metadata) to the brightest the screen shows and compresses everything below, so the interface's white at BT.2408's
 * 203 nits showed at 184/255 against SDR windows' 243. White at this share of the stream's peak, scaled by the screen's SDR white
 * over its brightest, shows at 243 (a 1000-nit stream: 400 nits → 213, 700 → 237, 1000 → 251). The video itself keeps KWin's
 * own mapping, which looked richer than any other.
 */
constexpr float kEdrInterfaceWhiteShare = 0.83f;

/** Whether the interface's white follows a desktop's EDR ([refreshInterfaceWhite]): not in gamescope, which shows PQ as it is. */
std::atomic<bool> g_edrInterfaceWhite{false};

/**
 * On a desktop whose preferred colour for the window is SDR (EDR), the interface's white for a stream of [streamPeak] nits, so the
 * menu, the toasts and the statistics are exactly as bright as SDR windows; elsewhere nothing changes. Presenter thread, per frame:
 * the brightness slider changes the preferred colour mid-stream.
 */
void refreshInterfaceWhite(float streamPeak) {
    if (!g_edrInterfaceWhite.load(std::memory_order_relaxed) || streamPeak <= 0.0f) return;
    const DelosHdrSession::PreferredColour preferred = DelosHdrSession::preferredColour();
    if (!preferred.known || !preferred.sdr || preferred.reference <= 0.0f || preferred.targetMax <= 0.0f) return;
    const float white = std::max(PL_COLOR_SDR_WHITE, kEdrInterfaceWhiteShare * streamPeak * preferred.reference / preferred.targetMax);
    if (std::fabs(g_sdrWhiteNits.exchange(white, std::memory_order_relaxed) - white) > 0.5f)
        logLine("the interface's white on this EDR desktop: %.0f nits (stream peak %.0f, SDR white %.0f, brightest %.0f)", white,
            streamPeak, preferred.reference, preferred.targetMax);
}

/**
 * The colour the interface is drawn in: BT.709 with the gamma 2.2 desktops show SDR windows with (KWin blends and shows sRGB content
 * as gamma 2.2; the piecewise sRGB curve lifts the interface's dark greys by about half, a washed-out look), white at the
 * compositor's SDR white ([g_sdrWhiteNits]), so the interface looks exactly as it does in the DELOS window.
 */
pl_color_space sdrColour() {
    pl_color_space colour = pl_color_space_srgb;
    colour.transfer = PL_COLOR_TRC_GAMMA22;
    colour.hdr.max_luma = g_sdrWhiteNits.load(std::memory_order_relaxed);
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

/** A copy of the picture read back for the caller (0xAARRGGBB, rows from the top). */
struct ReadCopy {
    bool copied = false;
    std::vector<uint32_t> pixels;
    int width = 0;
    int height = 0;
};

/** Glow's copy, read back for the caller's edge sampling, and Remove letterboxing's, for its letterbox detection. */
struct AmbientRead : ReadCopy {
    ReadCopy profile;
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
        for (pl_tex* texture : {&mid, &blurred, &posed, &arrivalSource, &arrivalSpare, &ambientCopy, &ambientRead, &profileRead, &ambientField,
                                &ambientSpare, &ambientBlurred, &ambientLayer, &pillMid, &pillSpare, &pillTex})
            pl_tex_destroy(gpu, texture);
        for (pl_tex& texture : frameTextures) pl_tex_destroy(gpu, &texture);
        if (dispatch != nullptr) pl_dispatch_destroy(&dispatch);
        if (renderer != nullptr) pl_renderer_destroy(&renderer);
    }

    bool ready() const { return renderer != nullptr && dispatch != nullptr; }

    /** The backing textures of software frames (pl_map_avframe_ex), kept between frames. */
    pl_tex frameTextures[4]{};

    /**
     * Draws [image] (null: none yet, black) into [output] with the scale mode, [effect], Ambient mode's fill in the bars ([ambient];
     * a new copy of the picture when [copyNow], Glow's read back into [read]), the Compact capsule's blurred backdrop ([makePill])
     * and the interface ([interface], premultiplied, null: none) over all of it. [image]'s crop is changed to the part shown. [staged]:
     * [image] is the DELOS output's result, which is resampled bilinearly into its place (Android's `supersample_present.frag`).
     */
    bool compose(pl_frame* image, const pl_frame& output, const DelosHdrEffect& effect, int scaleMode, const DelosHdrAmbient& ambient,
                 bool copyNow, AmbientRead& read, pl_tex interface, bool staged = false) {
        pl_overlay_part part{};
        pl_overlay_part ambientParts[4]{};
        pl_overlay_part pillPart{};
        pl_overlay layers[3]{};
        int layerCount = 0;
        pl_frame target = output;
        const float width = static_cast<float>(output.planes[0].texture->params.w);
        const float height = static_cast<float>(output.planes[0].texture->params.h);
        // The fill follows the picture's place: not while the exit zooms the picture
        const bool placed = !zoomed(effect);
        if (image != nullptr && placed && ambient.profileSize[0] > 0.5f && ambient.profileSize[1] > 0.5f &&
            !copyProfile(*image, ambient, copyNow, read.profile))
            logLine("Remove letterboxing's copy failed");
        if (image != nullptr && ambient.enabled > 0.5f && placed && makeAmbient(*image, ambient, copyNow, read)) {
            const float layerWidth = static_cast<float>(ambientLayer->params.w);
            const float layerHeight = static_cast<float>(ambientLayer->params.h);
            int parts = 0;
            for (int i = 0; i < std::min(static_cast<int>(ambient.barCount), 4); ++i) {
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
        // The capsule's backdrop lies over the video and the fill, under the interface (the capsule's plate is in the interface)
        if (image != nullptr && hasPill(effect) && !arriving(effect) && placed &&
            makePill(*image, target, effect, scaleMode, width, height, pillPart))
            layers[layerCount++] = videoLayer(pillTex, &pillPart, 1, target.color);
        if (interface != nullptr) {
            part.src = {0, 0, static_cast<float>(interface->params.w), static_cast<float>(interface->params.h)};
            part.dst = {0, 0, width, height};
            layers[layerCount++] = sdrLayer(interface, &part, 1);
        }
        if (layerCount > 0) {
            target.overlays = layers;
            target.num_overlays = layerCount;
        }
        if (image == nullptr) return pl_render_image(renderer, nullptr, &target, &pl_render_fast_params);
        pl_rect2df area = target.crop;
        place(image->crop, area, scaleMode);
        if (arriving(effect)) return composeArrival(*image, target, area, effect, width, height);
        if (isIdentity(effect)) {
            target.crop = area;
            return pl_render_image(renderer, image, &target, staged ? &stagedParams : &videoParams);
        }
        return composeWithEffect(*image, target, area, effect, width, height);
    }

    /** Nothing in [output] yet: fully transparent where its swapchain has alpha (the window manager's opening runs on nothing). */
    bool clear(const pl_frame& output) {
        pl_render_params params = pl_render_fast_params;
        params.background_transparency = 1.0f;
        pl_frame target = output;
        return pl_render_image(renderer, nullptr, &target, &params);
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
     * [image] at its own size into [into] in its own colour (the DELOS output's stream copy): the same colour space on both sides,
     * so libplacebo only turns the planes into RGB (BT.2020 PQ code values stay PQ code values: no tone or gamut mapping).
     */
    bool copyPlain(const pl_frame& image, pl_tex into) {
        pl_frame source = image;
        pl_frame target = textureFrame(into, image.color);
        return pl_render_image(renderer, &source, &target, &pl_render_fast_params);
    }

private:
    pl_gpu gpu;
    pl_renderer renderer;
    pl_dispatch dispatch;
    pl_tex mid = nullptr;
    pl_tex blurred = nullptr;
    pl_tex posed = nullptr;
    // The DELOS output's result: bilinear both ways, in its own coding, as the DELOS window and Android draw it
    pl_render_params stagedParams = [] {
        pl_render_params params = pl_render_fast_params;
        params.upscaler = &pl_filter_bilinear;
        params.downscaler = &pl_filter_bilinear;
        params.disable_linear_scaling = true;
        return params;
    }();
    // The Compact capsule's backdrop: the window's video small, the blur's other direction, and the rounded layer
    pl_tex pillMid = nullptr;
    pl_tex pillSpare = nullptr;
    pl_tex pillTex = nullptr;
    // The launch's arrival: the picture at its own size and the blur's other direction
    pl_tex arrivalSource = nullptr;
    pl_tex arrivalSpare = nullptr;
    // Ambient mode's copy of the picture, clipped at SDR white: fast params with clip tone mapping
    pl_color_map_params clippedMap = pl_color_map_default_params;
    pl_render_params videoParams = pl_render_fast_params;
    pl_render_params clippedParams = pl_render_fast_params;
    // Ambient mode: Blur's copy, Glow's readable copy and light field, and the layer's blur and composite
    pl_tex ambientCopy = nullptr;
    pl_tex ambientRead = nullptr;
    // Remove letterboxing's readable copy of the whole picture (copyProfile)
    pl_tex profileRead = nullptr;
    pl_tex ambientField = nullptr;
    pl_tex ambientSpare = nullptr;
    pl_tex ambientBlurred = nullptr;
    pl_tex ambientLayer = nullptr;
    bool ambientCopied = false;
    /** A copy on its way back to the CPU: the bytes, their size, and the transfer's state (the callback's thread). */
    struct Readback {
        std::vector<uint8_t> bytes;
        int width = 0;
        int height = 0;
        std::atomic<bool> pending{false};
        std::atomic<bool> done{false};
    };
    Readback glowBack;
    Readback profileBack;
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

    /** Hands a copy that has come back to [read] (R, G, B, A in memory; the caller reads 0xAARRGGBB). */
    static void take(Readback& back, ReadCopy& read) {
        if (!back.done.exchange(false)) return;
        read.pixels.resize(static_cast<size_t>(back.width) * back.height);
        for (size_t i = 0; i < read.pixels.size(); ++i) {
            read.pixels[i] = 0xFF000000u | static_cast<uint32_t>(back.bytes[4 * i]) << 16 |
                static_cast<uint32_t>(back.bytes[4 * i + 1]) << 8 | back.bytes[4 * i + 2];
        }
        read.width = back.width;
        read.height = back.height;
        read.copied = true;
        back.pending.store(false);
    }

    /**
     * Reads [tex] back into [back]: asynchronously where the GPU can (Android's PixelCopy is too), as a blocking download stalled the
     * frame being drawn for the GPU's whole queue, so the copy reaches the UI thread with the next frame; else at once into [read].
     */
    bool download(pl_tex tex, Readback& back, ReadCopy& read) {
        back.width = tex->params.w;
        back.height = tex->params.h;
        back.bytes.resize(static_cast<size_t>(back.width) * back.height * 4);
        pl_tex_transfer_params transfer{};
        transfer.tex = tex;
        transfer.ptr = back.bytes.data();
        if (gpu->limits.callbacks) {
            transfer.callback = [](void* priv) { static_cast<Readback*>(priv)->done.store(true); };
            transfer.priv = &back;
            back.pending.store(true);
            if (!pl_tex_download(gpu, &transfer)) {
                back.pending.store(false);
                return false;
            }
        } else {
            if (!pl_tex_download(gpu, &transfer)) return false;
            back.done.store(true);
            back.pending.store(true);
            take(back, read);
        }
        return true;
    }

    /**
     * Remove letterboxing's copy (Android's AmbientRenderer.sampleLetterbox, the DELOS window's AmbientPass.profile): [image] whole
     * at [DelosHdrAmbient::profileSize] in the interface's colour as Glow's copy is, read back into [read] for the caller's letterbox
     * detection, when [copyNow] (or never yet) and no copy is still on its way back.
     */
    bool copyProfile(const pl_frame& image, const DelosHdrAmbient& ambient, bool copyNow, ReadCopy& read) {
        take(profileBack, read);
        if (!(copyNow || profileRead == nullptr) || profileBack.pending.load()) return true;
        const int w = std::max(1, static_cast<int>(std::lround(ambient.profileSize[0])));
        const int h = std::max(1, static_cast<int>(std::lround(ambient.profileSize[1])));
        if (!readable(profileRead, w, h)) return false;
        pl_frame copy = textureFrame(profileRead, sdrColour());
        if (!pl_render_image(renderer, &image, &copy, &clippedParams)) return false;
        return download(profileRead, profileBack, read);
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

    /** An overlay of [texture] already in the target's colour [colour], premultiplied: the capsule's blurred video. */
    static pl_overlay videoLayer(pl_tex texture, const pl_overlay_part* parts, int count, const pl_color_space& colour) {
        pl_overlay layer = sdrLayer(texture, parts, count);
        layer.color = colour;
        return layer;
    }

    /**
     * The Compact capsule's backdrop in [pillTex] and its place in [part]: the window's video ([image] placed by [scaleMode], black
     * bars) drawn small, blurred by the capsule's Gaussian ([DelosHdrEffect.pillSigma]; over the menu's blur when it is open, the
     * two as one Gaussian: their variances add) as the menu's blur is, then cut to the capsule's rounded rectangle at its opacity
     * ([kPillShader]). In the target's colour, so the backdrop stays HDR. False when there is nothing to draw.
     */
    bool makePill(const pl_frame& image, const pl_frame& target, const DelosHdrEffect& effect, int scaleMode, float width, float height,
                  pl_overlay_part& part) {
        const float menu = effect.blurSigma >= kMinBlurSigma ? effect.blurSigma : 0.0f;
        const float sigma = std::sqrt(effect.pillSigma * effect.pillSigma + menu * menu);
        if (sigma < kMinBlurSigma) return false;
        const float scale = std::max(1.0f, sigma / kBlurSigmaAtScale);
        const int smallWidth = std::max(1, static_cast<int>(std::lround(width / scale)));
        const int smallHeight = std::max(1, static_cast<int>(std::lround(height / scale)));
        const int x0 = std::max(0, static_cast<int>(std::floor(effect.pill[0])));
        const int y0 = std::max(0, static_cast<int>(std::floor(effect.pill[1])));
        const int x1 = std::min(static_cast<int>(width), static_cast<int>(std::ceil(effect.pill[0] + effect.pill[2])));
        const int y1 = std::min(static_cast<int>(height), static_cast<int>(std::ceil(effect.pill[1] + effect.pill[3])));
        if (x1 <= x0 || y1 <= y0) return false;
        if (!texture(pillMid, smallWidth, smallHeight) || !texture(pillTex, x1 - x0, y1 - y0)) return false;
        pl_frame video = image;
        pl_rect2df area = target.crop;
        place(video.crop, area, scaleMode);
        pl_frame small = textureFrame(pillMid, target.color);
        small.crop = {area.x0 / scale, area.y0 / scale, area.x1 / scale, area.y1 / scale};
        if (!pl_render_image(renderer, &video, &small, &videoParams)) return false;
        if (!blur(pillMid, pillSpare, smallWidth, smallHeight, sigma / scale, "DELOS capsule blur")) return false;
        const float size[2] = {width, height};
        const float srcSize[2] = {static_cast<float>(smallWidth), static_cast<float>(smallHeight)};
        const float origin[2] = {static_cast<float>(x0), static_cast<float>(y0)};
        const float rect[4] = {effect.pill[0], effect.pill[1], effect.pill[2], effect.pill[3]};
        const float radii[2] = {effect.pillRadius[0], effect.pillRadius[1]};
        const pl_shader_var variables[] = {
            {pl_var_vec2("size"), size, true},
            {pl_var_vec2("srcSize"), srcSize, true},
            {pl_var_vec2("origin"), origin, true},
            {pl_var_vec4("rect"), rect, true},
            {pl_var_vec2("radii"), radii, true},
            {pl_var_float("alpha"), &effect.pillAlpha, true},
        };
        if (!runShader("DELOS capsule", kSmoothSample, kPillShader, pillMid, pillTex, variables, static_cast<int>(std::size(variables))))
            return false;
        part.src = {0, 0, static_cast<float>(x1 - x0), static_cast<float>(y1 - y0)};
        part.dst = {static_cast<float>(x0), static_cast<float>(y0), static_cast<float>(x1), static_cast<float>(y1)};
        return true;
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
     * Ambient mode's layer from [image] (Android's AmbientRenderer.copy, onCopy and draw): the picture copied in the interface's
     * colour ([clippedParams]: reference white at SDR white, brighter light clipped) when [copyNow] (or the copy no longer
     * fits), Glow's read back into [read]; then Blur's copy or Glow's light field blurred, with the colour lift and the opacity, in
     * [ambientLayer]. False when there is nothing to draw yet.
     */
    bool makeAmbient(const pl_frame& image, const DelosHdrAmbient& ambient, bool copyNow, AmbientRead& read) {
        const bool glow = ambient.style > 0.5f;
        const int copyWidth = std::max(1, static_cast<int>(std::lround(ambient.copySize[0])));
        const int copyHeight = std::max(1, static_cast<int>(std::lround(ambient.copySize[1])));
        const bool stale = !ambientCopied || ambientCopiedGlow != glow || ambientCopiedWidth != copyWidth ||
            ambientCopiedHeight != copyHeight;
        take(glowBack, read);
        // A Glow copy still on its way back waits: its texture is not drawn over before it has been read
        if ((copyNow || stale) && !(glow && glowBack.pending.load())) {
            ambientCopied = false;
            pl_tex& into = glow ? ambientRead : ambientCopy;
            if (!(glow ? readable(into, copyWidth, copyHeight) : texture(into, copyWidth, copyHeight))) return false;
            // In the interface's colour, reference white at SDR white: the layer is shown in that colour, so the picture's own light
            // comes back unchanged and the bars sit at SDR white's brightness next to the HDR picture (libplacebo's default tone curve
            // made them darker and moved Glow's colours)
            pl_frame copy = textureFrame(into, sdrColour());
            if (!pl_render_image(renderer, &image, &copy, &clippedParams)) return false;
            if (glow && !download(ambientRead, glowBack, read)) return false;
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
     * zoomed into a window-sized picture by [kZoomShader], and drawn with the overlays. All in the target's colour, so HDR stays HDR
     * behind the menu.
     */
    bool composeWithEffect(const pl_frame& image, pl_frame& target, const pl_rect2df& area, const DelosHdrEffect& effect,
                           float width, float height) {
        const float sigma = effect.blurSigma >= kMinBlurSigma ? effect.blurSigma : 0.0f;
        const float scale = std::max(1.0f, sigma / kBlurSigmaAtScale);
        const int smallWidth = std::max(1, static_cast<int>(std::lround(width / scale)));
        const int smallHeight = std::max(1, static_cast<int>(std::lround(height / scale)));
        if (!texture(mid, smallWidth, smallHeight) || !texture(posed, static_cast<int>(width), static_cast<int>(height))) return false;
        pl_frame small = textureFrame(mid, target.color);
        small.crop = {area.x0 / scale, area.y0 / scale, area.x1 / scale, area.y1 / scale};
        if (!pl_render_image(renderer, &image, &small, &videoParams)) return false;
        if (sigma > 0.0f && !blur(mid, blurred, smallWidth, smallHeight, sigma / scale, "DELOS menu blur")) return false;
        const float size[2] = {width, height};
        const float srcSize[2] = {static_cast<float>(smallWidth), static_cast<float>(smallHeight)};
        const float smoothUp = scale > 1.0f ? 1.0f : 0.0f;
        const float center[2] = {width / 2, height / 2};
        const float zoom = std::max(effect.zoom, 0.01f);
        const pl_shader_var variables[] = {
            {pl_var_vec2("size"), size, true},
            {pl_var_vec2("srcSize"), srcSize, true},
            {pl_var_float("smoothUp"), &smoothUp, true},
            {pl_var_vec2("center"), center, true},
            {pl_var_float("zoom"), &zoom, true},
        };
        if (!runShader("DELOS video zoom", kSmoothSample, kZoomShader, mid, posed, variables, static_cast<int>(std::size(variables))))
            return false;
        pl_frame whole = textureFrame(posed, target.color);
        target.crop = {0, 0, width, height};
        return pl_render_image(renderer, &whole, &target, &pl_render_fast_params);
    }

    /**
     * The launch's arrival over the picture (the DELOS window's LaunchArrivalPass): the picture at its own size, blurred by the pose's
     * Gaussian ([DelosHdrEffect.arrivalBlurSigma], picture pixels), drawn posed into its place [area] by [kArrivalShader], the window
     * black around it, then with the overlays. In the target's colour: the arrival is HDR from its first frame.
     */
    bool composeArrival(const pl_frame& image, pl_frame& target, const pl_rect2df& area, const DelosHdrEffect& effect, float width,
                        float height) {
        const int sourceWidth = std::max(1, static_cast<int>(std::lround(image.crop.x1 - image.crop.x0)));
        const int sourceHeight = std::max(1, static_cast<int>(std::lround(image.crop.y1 - image.crop.y0)));
        if (!texture(arrivalSource, sourceWidth, sourceHeight) || !texture(posed, static_cast<int>(width), static_cast<int>(height)))
            return false;
        pl_frame source = textureFrame(arrivalSource, target.color);
        if (!pl_render_image(renderer, &image, &source, &videoParams)) return false;
        if (effect.arrivalBlurSigma >= kMinBlurSigma &&
            !blur(arrivalSource, arrivalSpare, sourceWidth, sourceHeight, effect.arrivalBlurSigma, "DELOS arrival blur")) return false;
        const float sourceSize[2] = {static_cast<float>(sourceWidth), static_cast<float>(sourceHeight)};
        const float where[4] = {area.x0, area.y0, area.x1 - area.x0, area.y1 - area.y0};
        const float pose[4] = {std::max(effect.arrivalScale[0], 0.01f), std::max(effect.arrivalScale[1], 0.01f), effect.arrivalSkew,
                               effect.arrivalWarp};
        const pl_shader_var variables[] = {
            {pl_var_vec2("sourceSize"), sourceSize, true},
            {pl_var_vec4("area"), where, true},
            {pl_var_vec4("pose"), pose, true},
            {pl_var_float("chromatic"), &effect.arrivalChromatic, true},
        };
        if (!runShader("DELOS arrival", nullptr, kArrivalShader, arrivalSource, posed, variables, static_cast<int>(std::size(variables))))
            return false;
        pl_frame whole = textureFrame(posed, target.color);
        target.crop = {0, 0, width, height};
        return pl_render_image(renderer, &whole, &target, &pl_render_fast_params);
    }

    /** A separable Gaussian of [sigma] texels over [source] ([width] × [height]), through [spare], back into [source]. */
    bool blur(pl_tex source, pl_tex& spare, int width, int height, float sigma, const char* description) {
        if (!texture(spare, width, height)) return false;
        const float size[2] = {static_cast<float>(width), static_cast<float>(height)};
        const float radius = std::ceil(3.0f * sigma);
        const float across[2] = {1.0f / size[0], 0.0f};
        const float down[2] = {0.0f, 1.0f / size[1]};
        for (int pass = 0; pass < 2; ++pass) {
            const pl_shader_var variables[] = {
                {pl_var_vec2("size"), size, true},
                {pl_var_vec2("texel"), pass == 0 ? across : down, true},
                {pl_var_float("sigma"), &sigma, true},
                {pl_var_float("radius"), &radius, true},
            };
            if (!runShader(description, nullptr, kGaussianShader, pass == 0 ? source : spare, pass == 0 ? spare : source, variables,
                           static_cast<int>(std::size(variables)))) return false;
        }
        return true;
    }
};

/**
 * libplacebo's compiled shaders, kept on disk ($XDG_CACHE_HOME/delos/hdr-shaders.cache): a pass libplacebo compiled once (about 200 ms
 * for the stream's first picture on the Steam Deck) is loaded from it in every later stream. Lives while its device does.
 */
class ShaderCache {
public:
    ShaderCache(pl_log log, pl_gpu gpu) : gpu(gpu), path(location()) {
        pl_cache_params params = pl_cache_default_params;
        params.log = log;
        params.max_total_size = kMaxBytes;
        cache = pl_cache_create(&params);
        if (!path.empty()) {
            if (FILE* file = std::fopen(path.c_str(), "rb")) {
                const int loaded = pl_cache_load_file(cache, file);
                std::fclose(file);
                // A damaged file is replaced by the next save
                if (loaded < 0) pl_cache_reset(cache);
            }
        }
        loadedSignature = pl_cache_signature(cache);
        pl_gpu_set_cache(gpu, cache);
    }

    ~ShaderCache() {
        pl_gpu_set_cache(gpu, nullptr);
        if (!path.empty() && pl_cache_signature(cache) != loadedSignature) {
            // Written beside it and renamed over it: a stream that ends mid-write leaves the old file whole
            const std::string partial = path + ".partial";
            if (FILE* file = std::fopen(partial.c_str(), "wb")) {
                pl_cache_save_file(cache, file);
                const bool written = std::fclose(file) == 0;
                if (!written || std::rename(partial.c_str(), path.c_str()) != 0) std::remove(partial.c_str());
            }
        }
        pl_cache_destroy(&cache);
    }

private:
    static constexpr size_t kMaxBytes = 64u << 20;

    /** LinuxDataDirs.cache's folder: $XDG_CACHE_HOME (absolute) or ~/.cache, then delos; empty where neither exists. */
    static std::string location() {
        const char* xdg = std::getenv("XDG_CACHE_HOME");
        const char* home = std::getenv("HOME");
        std::string root = xdg != nullptr && xdg[0] == '/' ? xdg : (home != nullptr && home[0] != '\0' ? std::string(home) + "/.cache" : "");
        if (root.empty()) return {};
        const std::string folder = root + "/delos";
        mkdir(root.c_str(), 0700);
        mkdir(folder.c_str(), 0700);
        return folder + "/hdr-shaders.cache";
    }

    pl_gpu gpu;
    std::string path;
    pl_cache cache = nullptr;
    uint64_t loadedSignature = 0;
};

/** What the window's swapchain frames are drawn into (their texture's parameters and the frame around it): the warm-up draws the same. */
struct TargetShape {
    pl_tex_params params{};
    /** The swapchain's frame (pl_frame_from_swapchain): its colour, coding and plane layout; its texture is not kept. */
    pl_frame frame{};
    bool known = false;

    void remember(const pl_swapchain_frame& swapchainFrame, const pl_frame& output) {
        params = swapchainFrame.fbo->params;
        params.import_handle = static_cast<pl_handle_type>(0);
        params.export_handle = static_cast<pl_handle_type>(0);
        params.shared_mem = {};
        params.initial_data = nullptr;
        params.user_data = nullptr;
        params.debug_tag = "DELOS warm-up target";
        frame = output;
        frame.planes[0].texture = nullptr;
        known = true;
    }
};

/**
 * Draws, on a thread of its own and off the screen, what the stream window is about to draw for the first time, so libplacebo compiles
 * its passes there and not on the presenter's thread (a pass compiles once, then the presenter finds it in the [ShaderCache]): the
 * window with the interface but no picture yet before the window shows its content; with the stream's first frame, the picture plain
 * and in the launch's arrival, then the exit's zoom, the menu's blur at every strength it animates through and Ambient mode. The
 * presenter waits for [emptyReady] before the reveal and for [videoReady] before it shows a frame, so neither ever stalls the screen.
 */
class Warmer {
public:
    // libplacebo's command pool (this version) asserts when two threads submit at once: the warm-up's GPU work takes [gpuLock], which
    // the presenter holds while it draws (only the compiling runs beside the presenter's drawing)
    Warmer(pl_log log, pl_gpu gpu, std::mutex& gpuLock, std::function<void()> ready) : gpu(gpu), gpuMutex(gpuLock), compositor(log, gpu),
        onReady(std::move(ready)),
        thread(&Warmer::run, this) {}

    ~Warmer() {
        {
            std::lock_guard<std::mutex> lock(mutex);
            stopping = true;
        }
        changed.notify_all();
        thread.join();
        for (Job& job : jobs) if (job.frame != nullptr) av_frame_free(&job.frame);
        pl_tex_destroy(gpu, &target);
        pl_tex_destroy(gpu, &overlay);
    }

    /** Warms the window without a picture ([frame] null) or with [frame] (a clone this takes over), drawn into [shape]. */
    void request(const TargetShape& shape, AVFrame* frame, int scaleMode, const DelosHdrAmbient& ambient) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            jobs.push_back({shape, frame, scaleMode, ambient});
        }
        changed.notify_all();
    }

    std::atomic<bool> emptyReady{false};
    std::atomic<bool> videoReady{false};

private:
    struct Job {
        TargetShape shape;
        AVFrame* frame;
        int scaleMode;
        DelosHdrAmbient ambient;
    };

    void run() {
        for (;;) {
            Job job{};
            {
                std::unique_lock<std::mutex> lock(mutex);
                changed.wait(lock, [this] { return stopping || !jobs.empty(); });
                if (stopping) return;
                job = jobs.front();
                jobs.pop_front();
            }
            const uint64_t started = nowNanos();
            const bool video = job.frame != nullptr;
            bool ok = false;
            {
                std::lock_guard<std::mutex> lock(gpuMutex);
                ok = prepare(job.shape);
            }
            ok = ok && (video ? warmVideo(job) : warmEmpty(job));
            if (job.frame != nullptr) av_frame_free(&job.frame);
            (video ? videoReady : emptyReady).store(true, std::memory_order_release);
            logLine("warm-up %s %s in %.0f ms", video ? "with the stream's picture" : "without a picture", ok ? "done" : "failed",
                (nowNanos() - started) / 1e6);
            onReady();
        }
    }

    bool prepare(const TargetShape& shape) {
        if (!shape.known) return false;
        if (target == nullptr || target->params.w != shape.params.w || target->params.h != shape.params.h ||
            target->params.format != shape.params.format) {
            pl_tex_destroy(gpu, &target);
            target = pl_tex_create(gpu, &shape.params);
        }
        if (overlay == nullptr || overlay->params.w != shape.params.w || overlay->params.h != shape.params.h) {
            pl_tex_destroy(gpu, &overlay);
            // As the interface's pictures (drawInterface)
            pl_fmt format = pl_find_named_fmt(gpu, "rgba8");
            if (format == nullptr) return false;
            pl_tex_params params{};
            params.w = shape.params.w;
            params.h = shape.params.h;
            params.format = format;
            params.renderable = true;
            params.sampleable = true;
            params.blit_src = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
            params.blit_dst = params.blit_src;
            overlay = pl_tex_create(gpu, &params);
        }
        return target != nullptr && overlay != nullptr;
    }

    pl_frame output(const TargetShape& shape) const {
        pl_frame frame = shape.frame;
        frame.planes[0].texture = target;
        frame.overlays = nullptr;
        frame.num_overlays = 0;
        return frame;
    }

    bool warmEmpty(const Job& job) {
        AmbientRead read;
        std::lock_guard<std::mutex> lock(gpuMutex);
        return compositor.compose(nullptr, output(job.shape), kIdentityEffect, job.scaleMode, DelosHdrAmbient{}, false, read, overlay);
    }

    bool warmVideo(const Job& job) {
        pl_frame image{};
        {
            std::lock_guard<std::mutex> lock(gpuMutex);
            if (!mapFrame(gpu, job.frame, compositor.frameTextures, image)) return false;
        }
        pl_frame into = output(job.shape);
        // The swapchain follows the stream's colour (hintColour): its HDR metadata reaches the target
        if (image.color.transfer == into.color.transfer) into.color.hdr = image.color.hdr;
        // The interface's white as the stream will draw it, so its passes are the ones compiled here
        if (image.color.transfer == PL_COLOR_TRC_PQ) refreshInterfaceWhite(image.color.hdr.max_luma);
        const pl_rect2df crop = image.crop;
        AmbientRead read;
        const auto draw = [&](const DelosHdrEffect& effect, const DelosHdrAmbient& ambient) {
            image.crop = crop;
            std::lock_guard<std::mutex> lock(gpuMutex);
            return compositor.compose(&image, into, effect, job.scaleMode, ambient, ambient.enabled > 0.5f, read, overlay);
        };
        bool ok = draw(kIdentityEffect, DelosHdrAmbient{});
        DelosHdrEffect arrival = kIdentityEffect;
        arrival.arrival = 1.0f;
        arrival.arrivalScale[0] = arrival.arrivalScale[1] = 0.9f;
        arrival.arrivalSkew = 0.05f;
        arrival.arrivalWarp = 0.1f;
        arrival.arrivalBlurSigma = 4.0f;
        arrival.arrivalChromatic = 0.01f;
        ok = draw(arrival, DelosHdrAmbient{}) && ok;
        // The stream's first picture can be shown: the rest is drawn later, if at all
        videoReady.store(true, std::memory_order_release);
        onReady();
        DelosHdrEffect effect = kIdentityEffect;
        effect.zoom = 1.1f;
        ok = draw(effect, DelosHdrAmbient{}) && ok;
        // The menu's blur animates its sigma: each reduced size it is drawn at has passes of its own
        effect.zoom = 1.0f;
        for (float sigma = kMinBlurSigma; sigma <= kWarmBlurSigmaMax && !stopRequested(); sigma += kWarmBlurSigmaStep) {
            effect.blurSigma = sigma;
            ok = draw(effect, DelosHdrAmbient{}) && ok;
        }
        // The Compact capsule's backdrop, alone and over the menu's blur
        DelosHdrEffect pill = kIdentityEffect;
        pill.pill[0] = 46.0f;
        pill.pill[1] = 46.0f;
        pill.pill[2] = 600.0f;
        pill.pill[3] = 64.0f;
        pill.pillRadius[0] = pill.pillRadius[1] = 32.0f;
        pill.pillSigma = 12.0f;
        pill.pillAlpha = 1.0f;
        if (!stopRequested()) ok = draw(pill, DelosHdrAmbient{}) && ok;
        pill.blurSigma = 16.0f;
        if (!stopRequested()) ok = draw(pill, DelosHdrAmbient{}) && ok;
        if (job.ambient.enabled > 0.5f && !stopRequested()) ok = draw(kIdentityEffect, job.ambient) && ok;
        {
            std::lock_guard<std::mutex> lock(gpuMutex);
            pl_unmap_avframe(gpu, &image);
        }
        return ok;
    }

    bool stopRequested() {
        std::lock_guard<std::mutex> lock(mutex);
        return stopping;
    }

    /** The menu's blur at full strength is sigma 16 window pixels (Compose's backdrop radius); a margin above it. */
    static constexpr float kWarmBlurSigmaMax = 24.0f;
    static constexpr float kWarmBlurSigmaStep = 0.5f;

    pl_gpu gpu;
    std::mutex& gpuMutex;
    Compositor compositor;
    std::function<void()> onReady;
    pl_tex target = nullptr;
    pl_tex overlay = nullptr;
    std::mutex mutex;
    std::condition_variable changed;
    std::deque<Job> jobs;
    bool stopping = false;
    std::thread thread;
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
    /** The display's refresh rate in millihertz (0 unknown), from its mode when the window opened. */
    std::atomic<int> refreshMilliHz{0};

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

/**
 * The DELOS output in an HDR stream (DELOS-STREAM/DELOS-linux#29, #30): DELOS Pearl or Sharpen only and DELOS Tide, the DELOS
 * window's own GL passes (LinuxDelosOutput), run by the caller's [DelosHdrStage] in a GL context of its own on this thread. The
 * decoded frame is first copied at its own size into an RGBA16F texture in its own coding (BT.2020 PQ code values stay PQ code
 * values: Android's stream copy, DelosOutput.java's RGBA16F for ten-bit video); the stage works on those code values and its result,
 * another RGBA16F texture, is drawn in the frame's place with the frame's colour and HDR metadata, so the window's HDR10 output and
 * its metadata are those of the plain path. Both textures are lent to GL as dedicated OPAQUE_FD memory (GL_EXT_memory_object_fd,
 * the PyroWave images' way into the DELOS window): held in the general layout for the external queue family, the GPU's work on them
 * waited for, and taken back after the GL side finished. Presenter thread only, with the GPU lock held.
 */
class StageLink {
public:
    StageLink(pl_vulkan vulkan, PFN_vkWaitSemaphores waitSemaphores) : vulkan(vulkan), gpu(vulkan->gpu), waitSemaphores(waitSemaphores) {
        auto properties2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            vulkan->get_proc_addr(vulkan->instance, "vkGetPhysicalDeviceProperties2"));
        if (properties2 != nullptr) {
            VkPhysicalDeviceIDProperties ids{};
            ids.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES;
            VkPhysicalDeviceProperties2 properties{};
            properties.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
            properties.pNext = &ids;
            properties2(vulkan->phys_device, &properties);
            std::memcpy(deviceUuid, ids.deviceUUID, sizeof(deviceUuid));
        }
        pl_vulkan_sem_params params{};
        params.type = VK_SEMAPHORE_TYPE_TIMELINE;
        held = {pl_vulkan_sem_create(gpu, &params), 0};
        format = pl_find_named_fmt(gpu, "rgba16f");
    }

    StageLink(const StageLink&) = delete;
    StageLink& operator=(const StageLink&) = delete;

    /** Frees the textures; the stage frees its GL side first (DELOS_HDR_STAGE_RELEASE) when one ran. */
    ~StageLink() {
        if (called != nullptr) {
            DelosHdrStageCall call{};
            call.op = DELOS_HDR_STAGE_RELEASE;
            called(calledUser, &call);
        }
        pl_gpu_finish(gpu);
        pl_tex_destroy(gpu, &copy);
        pl_tex_destroy(gpu, &result);
        if (held.sem != VK_NULL_HANDLE) pl_vulkan_sem_destroy(gpu, &held.sem);
    }

    /**
     * The size the whole picture of [crop] has where [scaleMode] puts it in a [width] × [height] target (FILL's picture reaches past
     * the target, STRETCH's is the target): the DELOS output's presentation size (the DELOS window's destination rectangle).
     */
    static void presentation(const pl_rect2df& crop, int scaleMode, int width, int height, int& outWidth, int& outHeight) {
        pl_rect2df source = crop;
        pl_rect2df area = {0, 0, static_cast<float>(width), static_cast<float>(height)};
        place(source, area, scaleMode);
        const float shownWidth = std::max(source.x1 - source.x0, 1.0f);
        const float shownHeight = std::max(source.y1 - source.y0, 1.0f);
        outWidth = static_cast<int>(std::lround((crop.x1 - crop.x0) * (area.x1 - area.x0) / shownWidth));
        outHeight = static_cast<int>(std::lround((crop.y1 - crop.y0) * (area.y1 - area.y0) / shownHeight));
    }

    /**
     * [image] (decoded frame [picture], time [timestampNs]) through [stage] for a presentation of [presentationWidth] ×
     * [presentationHeight]; [result] is then the stage's picture in [image]'s colour. False: the stage does not run (or failed: the
     * reason went to the log once), draw [image] directly.
     */
    bool run(DelosHdrStage stage, void* user, Compositor& compositor, const pl_frame& image, int64_t picture, int64_t timestampNs,
             int presentationWidth, int presentationHeight, pl_frame& out) {
        if (stage == nullptr) return false;
        if (!usable()) return false;
        // Nothing runs: no copy and no wait for the GPU. The turn after one that rendered still runs, so the stage can let go of
        // what it held (its frame generation) in its own GL context.
        if (!rendering && idle(stage, user)) return false;
        const int width = static_cast<int>(std::lround(image.crop.x1 - image.crop.x0));
        const int height = static_cast<int>(std::lround(image.crop.y1 - image.crop.y0));
        if (width <= 0 || height <= 0 || presentationWidth <= 0 || presentationHeight <= 0) return false;
        called = stage;
        calledUser = user;
        const uint64_t started = nowNanos();
        const bool newCopy = texture(copy, width, height, copySerial);
        if (copy == nullptr) return failed("the stream copy's texture could not be made");
        if (newCopy || picture != copiedPicture) {
            if (!compositor.copyPlain(image, copy)) return failed("the stream copy could not be drawn");
            copiedPicture = picture;
        }
        DelosHdrStageCall call{};
        call.op = DELOS_HDR_STAGE_RENDER;
        call.texture = describe(copy, copySerial);
        std::memcpy(call.deviceUuid, deviceUuid, sizeof(deviceUuid));
        call.hdr = image.color.transfer == PL_COLOR_TRC_PQ || image.color.transfer == PL_COLOR_TRC_HLG ? 1 : 0;
        call.presentationWidth = presentationWidth;
        call.presentationHeight = presentationHeight;
        call.picture = picture;
        call.timestampNs = timestampNs;
        bool rendered = false;
        uint64_t glStarted = 0;
        if (!lend(copy, [&] { glStarted = nowNanos(); rendered = stage(user, &call); })) return failed("the stream copy could not be lent to GL");
        const uint64_t glEnded = nowNanos();
        ++timing.runs;
        timing.copyNanos += glStarted - started;
        timing.glNanos += glEnded - glStarted;
        stageNanos += glEnded - started;
        rendering = rendered;
        if (!rendered) return false;
        if (call.outputWidth <= 0 || call.outputHeight <= 0) return failed("the stage answered no size");
        const bool newResult = texture(result, call.outputWidth, call.outputHeight, resultSerial);
        if (result == nullptr) return failed("the result's texture could not be made");
        if (newResult || call.outputVersion != deliveredVersion) {
            DelosHdrStageCall deliver = call;
            deliver.op = DELOS_HDR_STAGE_DELIVER;
            deliver.texture = describe(result, resultSerial);
            bool delivered = false;
            if (!lend(result, [&] { delivered = stage(user, &deliver); })) return failed("the result could not be lent to GL");
            if (!delivered) return failed("the stage's result could not be copied");
            deliveredVersion = call.outputVersion;
            ++timing.deliveries;
            timing.deliverNanos += nowNanos() - glEnded;
            stageNanos += nowNanos() - glEnded;
        }
        out = textureFrame(result, image.color);
        return true;
    }

    /**
     * Where the stage's turns went since the last report (presenter thread): the stream copy and the wait for the GPU before GL may
     * read it, the GL passes with their glFinish, and the result's copy back with its waits. Every one of them waits for the GPU on
     * this thread, so together they add to the frame's render time (renderMs).
     */
    struct Timing {
        uint64_t runs = 0;
        uint64_t deliveries = 0;
        uint64_t copyNanos = 0;
        uint64_t glNanos = 0;
        uint64_t deliverNanos = 0;
    };

    Timing timing;
    /** Every turn's stage time since the link was made, never reset unlike [timing]: the part of a frame's render time that is not the window's own. */
    uint64_t stageNanos = 0;

private:
    pl_vulkan vulkan;
    pl_gpu gpu;
    PFN_vkWaitSemaphores waitSemaphores;
    pl_fmt format = nullptr;
    uint8_t deviceUuid[16]{};
    pl_vulkan_sem held{};
    pl_tex copy = nullptr;
    pl_tex result = nullptr;
    uint64_t copySerial = 0;
    uint64_t resultSerial = 0;
    int64_t copiedPicture = -1;
    uint64_t deliveredVersion = 0;
    // Whether the last turn rendered (the next one then runs even when the stage is idle)
    bool rendering = false;
    bool refusalLogged = false;
    // The stage last called, told when the device goes
    DelosHdrStage called = nullptr;
    void* calledUser = nullptr;

    /** Whether this device can lend RGBA16F textures to GL at all (logged once when it cannot). */
    bool usable() {
        if (held.sem != VK_NULL_HANDLE && waitSemaphores != nullptr && format != nullptr &&
            (format->caps & PL_FMT_CAP_RENDERABLE) != 0 && (gpu->export_caps.tex & PL_HANDLE_FD) != 0)
            return true;
        if (!refusalLogged) logLine("DELOS output unavailable in the stream window: the device cannot share RGBA16F textures with GL");
        refusalLogged = true;
        return false;
    }

    static bool idle(DelosHdrStage stage, void* user) {
        DelosHdrStageCall call{};
        call.op = DELOS_HDR_STAGE_IDLE;
        return stage(user, &call);
    }

    bool failed(const char* reason) {
        logLine("DELOS output: %s; the picture is drawn directly", reason);
        return false;
    }

    /** [tex] at [width] × [height], exportable; true when it was made anew (its [serial] then changed). */
    bool texture(pl_tex& tex, int width, int height, uint64_t& serial) {
        if (tex != nullptr && tex->params.w == width && tex->params.h == height) return false;
        pl_tex_destroy(gpu, &tex);
        pl_tex_params params{};
        params.w = width;
        params.h = height;
        params.format = format;
        params.renderable = true;
        params.sampleable = true;
        params.export_handle = PL_HANDLE_FD;
        params.debug_tag = "DELOS output";
        tex = pl_tex_create(gpu, &params);
        static uint64_t serials = 0;
        serial = ++serials;
        return true;
    }

    static DelosHdrStageTexture describe(pl_tex tex, uint64_t serial) {
        DelosHdrStageTexture texture{};
        texture.fd = tex->shared_mem.handle.fd;
        texture.size = tex->shared_mem.size;
        texture.offset = tex->shared_mem.offset;
        texture.serial = serial;
        texture.width = tex->params.w;
        texture.height = tex->params.h;
        return texture;
    }

    /** Lends [tex] to GL for [use]: held for the external queue family once the GPU's work on it is done, then taken back. */
    template <typename Use>
    bool lend(pl_tex tex, Use use) {
        pl_vulkan_hold_params hold{};
        hold.tex = tex;
        hold.layout = VK_IMAGE_LAYOUT_GENERAL;
        hold.qf = VK_QUEUE_FAMILY_EXTERNAL;
        hold.semaphore = {held.sem, held.value + 1};
        if (!pl_vulkan_hold_ex(gpu, &hold)) return false;
        ++held.value;
        pl_gpu_flush(gpu);
        VkSemaphoreWaitInfo wait{};
        wait.sType = VK_STRUCTURE_TYPE_SEMAPHORE_WAIT_INFO;
        wait.semaphoreCount = 1;
        wait.pSemaphores = &held.sem;
        wait.pValues = &held.value;
        const bool ready = waitSemaphores(vulkan->device, &wait, 1'000'000'000ULL) == VK_SUCCESS;
        if (ready) use();
        pl_vulkan_release_params release{};
        release.tex = tex;
        release.layout = VK_IMAGE_LAYOUT_GENERAL;
        release.qf = VK_QUEUE_FAMILY_EXTERNAL;
        pl_vulkan_release_ex(gpu, &release);
        return ready;
    }
};

/** Two interface pictures take turns: the one the window shows and the one drawn next. */
constexpr int kInterfaceSlots = 2;

/**
 * One of the interface's pictures: a libplacebo texture the interface's renderer draws into (Skia's Vulkan backend on the presenter's
 * device) and the window draws over the video, both on the presenter's thread. While the window shows it, it is libplacebo's
 * (released with pl_vulkan_release_ex after the drawing's submission, which signals the drawn semaphore); otherwise it is held
 * ([heldByUs]: pl_vulkan_hold_ex, in the colour attachment layout), and its [held] semaphore says when the window's last use is over.
 */
struct InterfaceSlot {
    pl_tex tex = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_UNDEFINED;
    VkImageUsageFlags usage = 0;
    bool heldByUs = false;
    pl_vulkan_sem held{};
};

/** The one stream window's presenter thread. */
class Presenter {
public:
    Window window;
    InputQueue input;

    bool start(int fps, int scaleMode, int revealMs) {
        std::unique_lock<std::mutex> lock(mutex);
        if (thread.joinable() || window.window == nullptr) return false;
        stopRequested = false;
        redraw = true;
        holding.store(false, std::memory_order_release);
        vanishWanted = false;
        vanished = false;
        state = State::STARTING;
        for (auto& counter : counters) counter.store(0);
        acquireNanos.store(0);
        samples.clear();
        effect = kIdentityEffect;
        ambient = DelosHdrAmbient{};
        ambientDirty = true;
        glowCopy = Latest{};
        profileCopy = Latest{};
        this->scaleMode = scaleMode;
        this->fps = std::max(fps, 1);
        revealNanos = static_cast<uint64_t>(std::max(revealMs, 0)) * 1'000'000ULL;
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
    }

    bool running() {
        std::lock_guard<std::mutex> lock(mutex);
        return state == State::RUNNING;
    }

    bool submit(const AVFrame* frame, const DelosHdrMetadata* metadata, int slot) {
        if (frame == nullptr || slot < 0 || slot >= DELOS_HDR_FRAME_SLOTS) return false;
        AVFrame* copy = av_frame_clone(frame);
        if (copy == nullptr) return false;
        if (metadata != nullptr) attachMetadata(copy, *metadata);
        AVFrame* replaced = nullptr;
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (state != State::RUNNING) { av_frame_free(&copy); return false; }
            // The pacing chose a slot it shows no more: its old frame goes
            replaced = frames[slot];
            frames[slot] = copy;
            frameAt[slot] = nowNanos();
        }
        counters[DELOS_HDR_STAT_RECEIVED].fetch_add(1, std::memory_order_relaxed);
        counters[DELOS_HDR_STAT_FRAME_WIDTH].store(static_cast<uint64_t>(frame->width), std::memory_order_relaxed);
        counters[DELOS_HDR_STAT_FRAME_HEIGHT].store(static_cast<uint64_t>(frame->height), std::memory_order_relaxed);
        if (replaced != nullptr) av_frame_free(&replaced);
        return true;
    }

    void framePublished() {
        { std::lock_guard<std::mutex> lock(mutex); published = true; }
        changed.notify_all();
    }

    void setStage(DelosHdrStage next, void* user) {
        std::lock_guard<std::mutex> lock(stageMutex);
        stage = next;
        stageUser = user;
    }

    void setPacing(DelosHdrPacing next, void* user) {
        std::lock_guard<std::mutex> lock(pacingMutex);
        pacing = next;
        pacingUser = user;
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

    /** A copy of the picture read back for the caller (Glow's, Remove letterboxing's), and its number. */
    struct Latest {
        std::vector<uint32_t> pixels;
        int width = 0;
        int height = 0;
        uint64_t serial = 0;
    };

    uint64_t ambientCopy(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        return handOver(glowCopy, after, pixels, capacity, width, height);
    }

    uint64_t letterboxCopy(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        return handOver(profileCopy, after, pixels, capacity, width, height);
    }

    /** [latest] when it is newer than copy [after] (ambientCopy, letterboxCopy). */
    uint64_t handOver(const Latest& latest, uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        std::lock_guard<std::mutex> lock(mutex);
        if (latest.serial <= after || latest.pixels.empty() || static_cast<size_t>(capacity) < latest.pixels.size()) return 0;
        std::copy(latest.pixels.begin(), latest.pixels.end(), pixels);
        *width = latest.width;
        *height = latest.height;
        return latest.serial;
    }

    /** A copy that came back from the compositor ([read]) becomes [latest], numbered on. Presenter thread. */
    void keep(ReadCopy& read, Latest& latest) {
        if (!read.copied) return;
        std::lock_guard<std::mutex> lock(mutex);
        latest.pixels.swap(read.pixels);
        latest.width = read.width;
        latest.height = read.height;
        ++latest.serial;
    }

    /**
     * The stream ended ([DelosHdrApi::hold]): the window keeps the picture it shows now and draws nothing new, so the DELOS window
     * under it can show what follows the stream first.
     */
    void hold() {
        holding.store(true, std::memory_order_release);
        invalidate();
    }

    /**
     * The held window's last picture: fully clear (where the swapchain has alpha, and not in gamescope, which shows only one window),
     * presented before the window hides, so the window manager's closing animation runs on nothing visible and the DELOS window's
     * picture under it simply remains. Waits up to [kVanishWaitNanos]. Owner thread, before SDL hides the window.
     */
    void vanish() {
        std::unique_lock<std::mutex> lock(mutex);
        if (state != State::RUNNING || !holding.load(std::memory_order_acquire)) return;
        vanishWanted = true;
        vanished = false;
        changed.notify_all();
        changed.wait_for(lock, std::chrono::nanoseconds(kVanishWaitNanos), [this] { return vanished || state != State::RUNNING; });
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
        all[DELOS_HDR_STAT_REFRESH_MILLIHZ] = static_cast<uint64_t>(std::max(window.refreshMilliHz.load(), 0));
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

    // The interface (DelosHdrApi's interface calls): any thread says a new picture waits; only the presenter's thread uses the device,
    // so no other thread ever locks its queue or waits for the GPU (the interface's thread and the presenter used to share both, and
    // two lock orders froze them)

    bool vulkanDevice(DelosHdrVulkan* out) {
        std::lock_guard<std::mutex> lock(deviceMutex);
        if (vulkan == nullptr || out == nullptr) return false;
        out->instance = reinterpret_cast<uint64_t>(vulkan->instance);
        out->physicalDevice = reinterpret_cast<uint64_t>(vulkan->phys_device);
        out->device = reinterpret_cast<uint64_t>(vulkan->device);
        out->queue = reinterpret_cast<uint64_t>(queue);
        out->queueFamily = vulkan->queue_graphics.index;
        out->apiVersion = std::min<uint32_t>(vulkan->api_version, VK_API_VERSION_1_3);
        out->getInstanceProcAddr = reinterpret_cast<uint64_t>(vulkan->get_proc_addr);
        out->getDeviceProcAddr = reinterpret_cast<uint64_t>(getDeviceProcAddr);
        return true;
    }

    void setInterfaceRenderer(DelosHdrInterfaceRenderer next, void* user) {
        std::lock_guard<std::mutex> lock(rendererMutex);
        renderer = next;
        rendererUser = user;
    }

    void interfaceChanged() {
        interfaceWaiting.store(true, std::memory_order_release);
        invalidate();
    }

    void overlayClear() {
        interfaceClearWanted.store(true, std::memory_order_release);
        invalidate();
    }

    /**
     * Smoke checks only (delos_hdr_smoke_interface): the interface as CPU pixels (premultiplied RGBA8), uploaded by the presenter's
     * thread in place of the renderer's drawing.
     */
    bool smokeInterface(const uint8_t* pixels, int width, int height) {
        if (pixels == nullptr || width <= 0 || height <= 0) return false;
        {
            std::lock_guard<std::mutex> lock(smokeMutex);
            smokePixels.assign(pixels, pixels + static_cast<size_t>(width) * height * 4);
            smokeWidth = width;
            smokeHeight = height;
        }
        interfaceChanged();
        return true;
    }

private:
    enum class State { STOPPED, STARTING, RUNNING, FAILED };

    /** The present thread's nice value: moonlight-common-c's for the picture's threads. */
    static constexpr int PRESENT_NICE = -8;
    /** The longest the interface waits for a picture the GPU still uses. */
    static constexpr uint64_t kInterfaceWaitNanos = 1'000'000'000ULL;
    /** The longest a hiding window waits for its clear last picture, and how long that picture is given to reach the screen. */
    static constexpr uint64_t kVanishWaitNanos = 200'000'000ULL;
    static constexpr int kVanishSettleMs = 25;
    /** The longest the window waits for a warm-up (Warmer) before it draws anyway: a compile there then shows as a stall, once. */
    static constexpr uint64_t kWarmWaitNanos = 1'000'000'000ULL;

    std::mutex mutex;
    std::condition_variable changed;
    std::condition_variable captured;
    std::thread thread;
    State state = State::STOPPED;
    bool stopRequested = false;
    bool redraw = false;
    // The frames in their slots (the stream's pacing chose each slot), when each came, and whether the pacing has a new one
    AVFrame* frames[DELOS_HDR_FRAME_SLOTS]{};
    uint64_t frameAt[DELOS_HDR_FRAME_SLOTS]{};
    bool published = false;
    // The stream ended: the window keeps its last picture (holding); it is to go clear (vanishWanted) and went clear (vanished)
    std::atomic<bool> holding{false};
    bool vanishWanted = false;
    bool vanished = false;
    // The stream's pacing (pacingMutex: set by the caller, called by the presenter's thread)
    std::mutex pacingMutex;
    DelosHdrPacing pacing = nullptr;
    void* pacingUser = nullptr;
    // The DELOS output (stageMutex: set by the caller, called by the presenter's thread)
    std::mutex stageMutex;
    DelosHdrStage stage = nullptr;
    void* stageUser = nullptr;
    DelosHdrEffect effect = kIdentityEffect;
    DelosHdrAmbient ambient{};
    bool ambientDirty = false;
    // The newest copies of the picture read back for the caller (Glow's, Remove letterboxing's), and their numbers
    Latest glowCopy;
    Latest profileCopy;
    bool captureRequested = false;
    bool captureDone = false;
    std::vector<uint16_t> captureResult;
    int captureWidth = 0;
    int captureHeight = 0;
    int scaleMode = 0;
    int fps = 60;
    /** How long a shown window stays clear (the window manager's opening animation). */
    uint64_t revealNanos = 0;
    std::atomic<uint64_t> counters[DELOS_HDR_STAT_COUNT]{};
    /** The part of the render time spent waiting for a swapchain image (pl_swapchain_start_frame), summed. */
    std::atomic<uint64_t> acquireNanos{0};
    std::mutex samplesMutex;
    /** The presenter's and the warm-up's GPU work, one at a time (Warmer). */
    std::mutex gpuMutex;
    std::deque<std::array<int64_t, DELOS_HDR_SAMPLE_FIELDS>> samples;
    // The interface's device (deviceMutex: for vulkanDevice only; the presenter's thread is its only other user)
    std::mutex deviceMutex;
    pl_vulkan vulkan = nullptr;
    VkQueue queue = VK_NULL_HANDLE;
    PFN_vkGetDeviceProcAddr getDeviceProcAddr = nullptr;
    PFN_vkWaitSemaphores waitSemaphores = nullptr;
    PFN_vkQueueSubmit queueSubmit = nullptr;
    // The interface's renderer (rendererMutex: set by the caller, called by the presenter's thread)
    std::mutex rendererMutex;
    DelosHdrInterfaceRenderer renderer = nullptr;
    void* rendererUser = nullptr;
    // A new picture waits for the renderer; the interface is to go
    std::atomic<bool> interfaceWaiting{false};
    std::atomic<bool> interfaceClearWanted{false};
    // The smoke's interface pixels (smokeMutex)
    std::mutex smokeMutex;
    std::vector<uint8_t> smokePixels;
    int smokeWidth = 0;
    int smokeHeight = 0;
    // The presenter thread's alone: the pictures, the one shown, the drawn semaphore and whether a picture was drawn since the start
    InterfaceSlot slots[kInterfaceSlots];
    int shown = -1;
    bool interfaceDrawn = false;
    pl_vulkan_sem drawn{};
    uint64_t drawnCounter = 0;

    /** Takes [slot] back from libplacebo, in the colour attachment layout; its [held] value signals once the window's use of it is over. */
    static bool hold(pl_gpu gpu, InterfaceSlot& slot) {
        pl_vulkan_hold_params params{};
        params.tex = slot.tex;
        params.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        params.qf = VK_QUEUE_FAMILY_IGNORED;
        params.semaphore = {slot.held.sem, slot.held.value + 1};
        if (!pl_vulkan_hold_ex(gpu, &params)) return false;
        ++slot.held.value;
        slot.heldByUs = true;
        pl_gpu_flush(gpu);
        return true;
    }

    /** Hands [slot] to libplacebo, for the window to draw once [semaphore] (if any) has signalled. */
    static void release(pl_gpu gpu, InterfaceSlot& slot, pl_vulkan_sem semaphore) {
        pl_vulkan_release_params params{};
        params.tex = slot.tex;
        params.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        params.qf = VK_QUEUE_FAMILY_IGNORED;
        params.semaphore = semaphore;
        pl_vulkan_release_ex(gpu, &params);
        slot.heldByUs = false;
    }

    /** The interface's pictures for [device]: its queue, functions and semaphores. False when it has none of them. */
    bool openInterface(pl_vulkan device) {
        pl_gpu gpu = device->gpu;
        getDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(device->get_proc_addr(device->instance, "vkGetDeviceProcAddr"));
        if (getDeviceProcAddr == nullptr) return false;
        auto getQueue = reinterpret_cast<PFN_vkGetDeviceQueue>(getDeviceProcAddr(device->device, "vkGetDeviceQueue"));
        waitSemaphores = reinterpret_cast<PFN_vkWaitSemaphores>(getDeviceProcAddr(device->device, "vkWaitSemaphores"));
        if (waitSemaphores == nullptr)
            waitSemaphores = reinterpret_cast<PFN_vkWaitSemaphores>(getDeviceProcAddr(device->device, "vkWaitSemaphoresKHR"));
        queueSubmit = reinterpret_cast<PFN_vkQueueSubmit>(getDeviceProcAddr(device->device, "vkQueueSubmit"));
        if (getQueue == nullptr || waitSemaphores == nullptr || queueSubmit == nullptr) return false;
        VkQueue graphics = VK_NULL_HANDLE;
        getQueue(device->device, device->queue_graphics.index, 0, &graphics);
        pl_vulkan_sem_params params{};
        params.type = VK_SEMAPHORE_TYPE_TIMELINE;
        drawn = {pl_vulkan_sem_create(gpu, &params), 0};
        drawnCounter = 0;
        bool ok = drawn.sem != VK_NULL_HANDLE && graphics != VK_NULL_HANDLE;
        for (InterfaceSlot& slot : slots) {
            slot = InterfaceSlot{};
            slot.held = {pl_vulkan_sem_create(gpu, &params), 0};
            ok = ok && slot.held.sem != VK_NULL_HANDLE;
        }
        shown = -1;
        interfaceDrawn = false;
        interfaceClearWanted.store(false);
        std::lock_guard<std::mutex> lock(deviceMutex);
        queue = graphics;
        if (ok) vulkan = device;
        return ok;
    }

    /**
     * The device goes: the renderer frees what it made on it (on this thread, the queue locked), then the pictures and semaphores are
     * freed. Presenter thread.
     */
    void closeInterface(pl_vulkan device) {
        {
            std::lock_guard<std::mutex> lock(deviceMutex);
            vulkan = nullptr;
        }
        device->lock_queue(device, device->queue_graphics.index, 0);
        {
            std::lock_guard<std::mutex> lock(rendererMutex);
            if (renderer != nullptr) renderer(rendererUser, nullptr);
        }
        device->unlock_queue(device, device->queue_graphics.index, 0);
        pl_gpu gpu = device->gpu;
        pl_gpu_finish(gpu);
        for (InterfaceSlot& slot : slots) {
            pl_tex_destroy(gpu, &slot.tex);
            if (slot.held.sem != VK_NULL_HANDLE) pl_vulkan_sem_destroy(gpu, &slot.held.sem);
            slot = InterfaceSlot{};
        }
        if (drawn.sem != VK_NULL_HANDLE) pl_vulkan_sem_destroy(gpu, &drawn.sem);
        drawn = {};
        shown = -1;
        std::lock_guard<std::mutex> lock(deviceMutex);
        queue = VK_NULL_HANDLE;
    }

    /**
     * Presenter thread: the interface's newest picture, when one waits, drawn by the renderer into the picture the window does not
     * show, which the window shows from now on (the one shown before is taken back); an interface to go is taken away first.
     */
    void drawInterface(pl_vulkan device) {
        pl_gpu gpu = device->gpu;
        if (interfaceClearWanted.exchange(false, std::memory_order_acq_rel) && shown >= 0) {
            if (!hold(gpu, slots[shown])) logLine("an interface picture could not be taken back");
            shown = -1;
        }
        if (!interfaceWaiting.load(std::memory_order_acquire)) return;
        const int width = window.drawableWidth.load(std::memory_order_relaxed);
        const int height = window.drawableHeight.load(std::memory_order_relaxed);
        // Drawn once the window has a size
        if (width <= 0 || height <= 0) return;
        interfaceWaiting.store(false, std::memory_order_release);
        const uint64_t started = nowNanos();
        const int index = shown == 0 ? 1 : 0;
        InterfaceSlot& slot = slots[index];
        if (slot.tex == nullptr || slot.tex->params.w != width || slot.tex->params.h != height) {
            pl_tex_destroy(gpu, &slot.tex);
            slot.heldByUs = false;
            pl_fmt format = pl_find_named_fmt(gpu, "rgba8");
            if (format == nullptr) return;
            pl_tex_params params{};
            params.w = width;
            params.h = height;
            params.format = format;
            params.renderable = true;
            params.sampleable = true;
            params.blit_src = (format->caps & PL_FMT_CAP_BLITTABLE) != 0;
            params.blit_dst = params.blit_src;
            // The smoke's interface is uploaded (delos_hdr_smoke_interface); libplacebo writes through a staging buffer
            params.host_writable = true;
            slot.tex = pl_tex_create(gpu, &params);
            if (slot.tex == nullptr) {
                logLine("no %dx%d interface picture", width, height);
                return;
            }
            slot.image = pl_vulkan_unwrap(gpu, slot.tex, &slot.format, &slot.usage);
        }
        std::vector<uint8_t> upload;
        int uploadWidth = 0;
        int uploadHeight = 0;
        {
            std::lock_guard<std::mutex> lock(smokeMutex);
            upload.swap(smokePixels);
            uploadWidth = smokeWidth;
            uploadHeight = smokeHeight;
        }
        bool drew = false;
        if (!upload.empty()) {
            if (slot.heldByUs) release(gpu, slot, {});
            pl_tex_transfer_params transfer{};
            transfer.tex = slot.tex;
            transfer.ptr = upload.data();
            drew = uploadWidth == width && uploadHeight == height && pl_tex_upload(gpu, &transfer);
        } else {
            if (!slot.heldByUs && !hold(gpu, slot)) {
                logLine("an interface picture could not be taken for drawing");
                return;
            }
            // The window's last use of this picture was a frame or more ago: its hold has signalled, or does so very soon
            VkSemaphoreWaitInfo wait{};
            wait.sType = VK_STRUCTURE_TYPE_SEMAPHORE_WAIT_INFO;
            wait.semaphoreCount = 1;
            wait.pSemaphores = &slot.held.sem;
            wait.pValues = &slot.held.value;
            if (waitSemaphores(device->device, &wait, kInterfaceWaitNanos) != VK_SUCCESS) {
                logLine("an interface picture was not free in time");
                interfaceWaiting.store(true, std::memory_order_release);
                return;
            }
            const DelosHdrOverlayTarget target{reinterpret_cast<uint64_t>(slot.image), static_cast<int32_t>(slot.format),
                static_cast<int32_t>(slot.usage), VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, width, height};
            uint64_t value = 0;
            VkResult submitted = VK_SUCCESS;
            device->lock_queue(device, device->queue_graphics.index, 0);
            {
                std::lock_guard<std::mutex> lock(rendererMutex);
                drew = renderer != nullptr && renderer(rendererUser, &target);
            }
            if (drew) {
                // Signals once all of the drawing is done; the window waits for it before it samples the picture
                value = ++drawnCounter;
                VkTimelineSemaphoreSubmitInfo timeline{};
                timeline.sType = VK_STRUCTURE_TYPE_TIMELINE_SEMAPHORE_SUBMIT_INFO;
                timeline.signalSemaphoreValueCount = 1;
                timeline.pSignalSemaphoreValues = &value;
                VkSubmitInfo submission{};
                submission.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
                submission.pNext = &timeline;
                submission.signalSemaphoreCount = 1;
                submission.pSignalSemaphores = &drawn.sem;
                submitted = queueSubmit(queue, 1, &submission, VK_NULL_HANDLE);
            }
            device->unlock_queue(device, device->queue_graphics.index, 0);
            if (drew && submitted != VK_SUCCESS) {
                logLine("the interface's picture could not be submitted (%d)", static_cast<int>(submitted));
                drew = false;
            }
            if (drew) release(gpu, slot, {drawn.sem, value});
        }
        if (!drew) return;
        if (shown >= 0 && !hold(gpu, slots[shown])) logLine("an interface picture could not be taken back");
        shown = index;
        interfaceDrawn = true;
        counters[DELOS_HDR_STAT_INTERFACE_PICTURES].fetch_add(1, std::memory_order_relaxed);
        counters[DELOS_HDR_STAT_INTERFACE_NANOS].fetch_add(nowNanos() - started, std::memory_order_relaxed);
    }

    /** Tells the stream's pacing [op] (DelosHdrPace) and returns its answer; -1 without a pacing. Presenter thread. */
    int64_t pace(int op) {
        std::lock_guard<std::mutex> lock(pacingMutex);
        return pacing != nullptr ? pacing(pacingUser, op) : -1;
    }

    void finish(State result) {
        std::lock_guard<std::mutex> lock(mutex);
        state = result;
        for (auto*& frame : frames) if (frame != nullptr) av_frame_free(&frame);
        published = false;
        changed.notify_all();
        captured.notify_all();
    }

    void run() {
        // Before the application's other work, as moonlight-common-c raises its receive and decode threads (Platform.c). PRIO_PROCESS with 0
        // is this thread alone. Best effort: a desktop refuses it without a permission, and the log says which it was
        const bool raised = setpriority(PRIO_PROCESS, 0, PRESENT_NICE) == 0;
        logLine("the present thread's priority: %s", raised ? "raised" : std::strerror(errno));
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
        auto shaderCache = std::make_unique<ShaderCache>(window.surface.log, device.vulkan->gpu);
        auto* compositor = swapchain != nullptr ? new Compositor(window.surface.log, device.vulkan->gpu) : nullptr;
        if (compositor == nullptr || !compositor->ready() || !openInterface(device.vulkan)) {
            logLine("stream window unavailable: no swapchain, renderer or interface pictures");
            delete compositor;
            closeInterface(device.vulkan);
            if (swapchain != nullptr) pl_swapchain_destroy(&swapchain);
            shaderCache.reset();
            device.close();
            finish(State::FAILED);
            return;
        }
        logLine("stream window: driver=%s device=%s hdr10=%s dmabuf=%s colourSpaces=%s gamescopeWsi=%s revealMs=%llu", window.driver.c_str(),
            device.name.c_str(), device.hdr10 ? "yes" : "no", device.importsDmaBuf() ? "yes" : "no", device.colourSpaces.c_str(),
            std::getenv("ENABLE_GAMESCOPE_WSI") != nullptr ? std::getenv("ENABLE_GAMESCOPE_WSI") : "unset",
            static_cast<unsigned long long>(revealNanos / 1'000'000ULL));
        { std::lock_guard<std::mutex> lock(mutex); state = State::RUNNING; }
        changed.notify_all();

        present(swapchain, *compositor, device.vulkan);

        closeInterface(device.vulkan);
        delete compositor;
        pl_swapchain_destroy(&swapchain);
        shaderCache.reset();
        device.close();
        finish(State::STOPPED);
        logLine("stream window presenter stopped");
    }

    /**
     * The presenter's loop (plvk.cpp's waitToRender and renderFrame): wait for the queued present, then draw the frame the stream's
     * pacing picks (the DELOS window's own pacing, StreamPacing: the Frame pacing setting decides as in an SDR stream), or the last
     * one again when the interface, the effect or the window changed. A shown window first gets one clear frame and keeps it until
     * the reveal ([revealNanos] after it was shown, with an interface picture in it and the window warmed up); a hidden window is
     * not presented to. The stream's frames are shown once the [Warmer] has drawn the first of them off the screen.
     */
    void present(pl_swapchain swapchain, Compositor& compositor, pl_vulkan device) {
        pl_gpu gpu = device->gpu;
        // The DELOS output (DELOS Pearl, Sharpen only, DELOS Tide) where the stream runs it; freed after the warm-up's thread ended
        StageLink link(device, waitSemaphores);
        Warmer warmer(window.surface.log, gpu, gpuMutex, [this] { invalidate(); });
        TargetShape shape;
        bool emptyWarmAsked = false;
        bool videoWarmAsked = false;
        uint64_t videoWarmAskedAt = 0;
        // The current frame was taken from the pacing while the warm-up ran: it is shown once that is done
        bool held = false;
        AVFrame* current = nullptr;
        uint64_t currentAt = 0;
        // An HDR stream's window: the swapchain is HDR10 from its first picture, the launch's interface included
        pl_color_space lastColour = pl_color_space_hdr10;
        pl_swapchain_colorspace_hint(swapchain, &lastColour);
        pl_color_transfer lastSwapchainTransfer = PL_COLOR_TRC_UNKNOWN;
        auto reportAt = Clock::now() + std::chrono::seconds(5);
        uint64_t reportedPresented = 0;
        // The window's draws since the last report: libplacebo's composition of the frame (with Ambient mode's copy) and its count
        uint64_t composeNanos = 0;
        uint64_t composes = 0;
        // Ambient mode: the state the loop draws with, and when the picture was last copied
        DelosHdrAmbient ambientNow{};
        AmbientRead read;
        auto lastAmbientCopy = Clock::now() - std::chrono::seconds(1);
        // The window's opening: when it was shown, whether its clear frame is in and whether its content shows
        uint64_t shownAt = 0;
        bool cleared = false;
        bool revealed = false;
        bool pacingStarted = false;
        uint64_t revealedAt = 0;
        // The pacing's draw in progress, whether it showed a new frame, the frame shown last and when the pacing wants the next draw
        bool begun = false;
        bool presentedNew = false;
        int64_t currentId = 0;
        uint64_t drawAt = 0;
        for (;;) {
            if (begun) {
                const int64_t next = pace(presentedNew ? DELOS_HDR_PACE_DRAWN : DELOS_HDR_PACE_UNDRAWN);
                drawAt = next > 0 ? static_cast<uint64_t>(next) : 0;
                begun = false;
                presentedNew = false;
            }
            {
                std::lock_guard<std::mutex> lock(mutex);
                if (stopRequested) break;
            }
            if (Clock::now() >= reportAt) {
                report(reportedPresented, lastColour, lastSwapchainTransfer);
                reportPasses(link.timing, composeNanos, composes);
                reportAt = Clock::now() + std::chrono::seconds(5);
            }
            const bool visible = window.visible.load(std::memory_order_acquire);
            if (!visible) {
                shownAt = 0;
                cleared = false;
            } else if (shownAt == 0) {
                shownAt = nowNanos();
            }
            // The stream ended: the window keeps its last picture, draws nothing new, and goes clear when it is to vanish (vanish)
            if (holding.load(std::memory_order_acquire)) {
                std::unique_lock<std::mutex> lock(mutex);
                if (vanishWanted && !vanished) {
                    lock.unlock();
                    bool ignored = true;
                    std::unique_lock<std::mutex> gpuLock(gpuMutex);
                    if (visible && revealed && !inGamescope() && presentClear(swapchain, compositor, ignored, shape)) {
                        // The compositor takes the clear picture at its next refresh, before the window goes
                        std::this_thread::sleep_for(std::chrono::milliseconds(kVanishSettleMs));
                    }
                    lock.lock();
                    vanished = true;
                    changed.notify_all();
                }
                changed.wait_for(lock, std::chrono::milliseconds(20), [this] { return stopRequested || (vanishWanted && !vanished); });
                continue;
            }
            bool revealing = false;
            // The warm-up of the window without a picture is waited for (at most kWarmWaitNanos): the first picture then comes at once
            const bool emptyWarm = warmer.emptyReady.load(std::memory_order_acquire) || !shape.known ||
                nowNanos() - shownAt >= revealNanos + kWarmWaitNanos;
            if (visible && !revealed && cleared && nowNanos() - shownAt >= revealNanos && interfaceDrawn && emptyWarm) {
                revealed = true;
                revealing = true;
                revealedAt = nowNanos();
                logLine("stream window shows its content %.0f ms after it was shown", (nowNanos() - shownAt) / 1e6);
            }
            if (revealed && !pacingStarted) {
                // Frames queued while the window was clear were never meant to be shown: the pacing starts from the next one
                pace(DELOS_HDR_PACE_REVEALED);
                pacingStarted = true;
                revealing = true;
            }
            if (visible && revealed) {
                // Waits until the swapchain takes another frame (FIFO: the queued present; MAILBOX: at once)
                std::lock_guard<std::mutex> gpuLock(gpuMutex);
                pl_swapchain_swap_buffers(swapchain);
            }
            bool fresh = false;
            bool again = false;
            bool wantCapture = false;
            DelosHdrEffect now{};
            {
                std::unique_lock<std::mutex> lock(mutex);
                if (!revealing) {
                    auto until = Clock::now() + std::chrono::milliseconds(!visible ? 50 : !revealed ? 4 : 100);
                    // A queued frame's refresh (the pacing's next draw) comes first
                    if (visible && revealed && drawAt != 0)
                        until = std::min(until, Clock::time_point(std::chrono::nanoseconds(std::max<uint64_t>(drawAt, nowNanos() + 1'000'000ULL))));
                    changed.wait_until(lock, until,
                        [this] { return stopRequested || published || redraw || (captureRequested && !captureDone); });
                }
                if (stopRequested) break;
                fresh = published;
                published = false;
                again = redraw || revealing;
                redraw = false;
                now = effect;
                if (ambientDirty) {
                    ambientNow = ambient;
                    ambientDirty = false;
                }
                wantCapture = captureRequested && !captureDone;
            }
            // The rest of the turn is GPU work: the warm-up's waits (Warmer)
            std::unique_lock<std::mutex> gpuLock(gpuMutex);
            if (wantCapture) capture(compositor, gpu, current);
            // The interface's newest picture, drawn here whether or not the window shows anything yet (its reveal waits for one)
            drawInterface(device);
            if (!visible) continue;
            if (!revealed) {
                // gamescope opens a window without an animation (no reveal delay): no clear frame either, the content comes at once
                if (!cleared) cleared = revealNanos == 0 && inGamescope() ? true : presentClear(swapchain, compositor, revealed, shape);
                // While the window is clear: its first pictures are drawn off the screen, with a frame where one came already
                if (cleared && shape.known && !emptyWarmAsked) {
                    warmer.request(shape, nullptr, scaleMode, ambientNow);
                    emptyWarmAsked = true;
                }
                if (cleared && shape.known && !videoWarmAsked) {
                    if (AVFrame* newest = newestFrame()) {
                        warmer.request(shape, newest, scaleMode, ambientNow);
                        videoWarmAsked = true;
                        videoWarmAskedAt = nowNanos();
                    }
                }
                continue;
            }
            const bool due = drawAt != 0 && nowNanos() + 500'000ULL >= drawAt;
            if (!fresh && !again && !due) continue;
            // The stream's pacing picks the frame this draw shows (a new one, or none: the last one again)
            AVFrame* arrived = nullptr;
            uint64_t arrivedAt = 0;
            const int64_t picked = pace(DELOS_HDR_PACE_BEGIN);
            begun = true;
            // A generated step of DELOS Tide is due: the last picture goes through the DELOS output again (it shows the step)
            const bool stepDue = picked == -2 && current != nullptr;
            if (picked >= 0 && (picked >> 8) != currentId) {
                const int64_t id = picked >> 8;
                const int slot = static_cast<int>(picked & 0xff);
                {
                    std::lock_guard<std::mutex> lock(mutex);
                    if (slot < DELOS_HDR_FRAME_SLOTS && frames[slot] != nullptr) {
                        arrived = av_frame_clone(frames[slot]);
                        arrivedAt = frameAt[slot];
                    }
                }
                if (arrived != nullptr) {
                    // Frames the pacing passed over (the newest won) were never shown
                    if (currentId > 0 && id > currentId + 1)
                        counters[DELOS_HDR_STAT_DROPPED].fetch_add(static_cast<uint64_t>(id - currentId - 1), std::memory_order_relaxed);
                    currentId = id;
                    if (current != nullptr) av_frame_free(&current);
                    current = arrived;
                    currentAt = arrivedAt;
                }
            }
            if (arrived != nullptr && !videoWarmAsked && shape.known) {
                warmer.request(shape, av_frame_clone(arrived), scaleMode, ambientNow);
                videoWarmAsked = true;
                videoWarmAskedAt = nowNanos();
            }
            // A frame is shown once the warm-up drew one (at most kWarmWaitNanos after it was asked for): until then the window draws
            // the interface over black, as before the first frame, and the warm-up's end draws the frame taken meanwhile
            const bool videoWarm = warmer.videoReady.load(std::memory_order_acquire) || !videoWarmAsked ||
                nowNanos() - videoWarmAskedAt >= kWarmWaitNanos;
            if (arrived != nullptr && !videoWarm) held = true;
            const bool showsNew = videoWarm && (arrived != nullptr || held);
            if (showsNew && held) {
                // The wait for the warm-up is not the frame's wait for the pacing
                currentAt = nowNanos();
                held = false;
            }
            if (!showsNew && !again && !stepDue) continue;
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
            // The frame's render time runs from its mapping, as before the mapping moved ahead of the swapchain's frame
            const uint64_t started = nowNanos();
            const uint64_t stageBefore = link.stageNanos;
            // Mapped before the swapchain's frame: a new colour (the host switching HDR) reaches the swapchain for this very frame
            pl_frame image{};
            const bool mapped = videoWarm && current != nullptr && mapFrame(gpu, current, compositor.frameTextures, image);
            if (videoWarm && current != nullptr && !mapped) logLine("a decoded frame could not be mapped (pl_map_avframe_ex)");
            if (mapped) {
                hintColour(swapchain, image.color, lastColour, current);
                if (image.color.transfer == PL_COLOR_TRC_PQ) refreshInterfaceWhite(image.color.hdr.max_luma);
            }
            // The DELOS output's picture in the frame's place, with the frame's colour (the swapchain's colour and metadata stay the
            // frame's); the frame itself where the stage does not run
            pl_frame staged{};
            bool stagedNow = false;
            if (mapped) {
                int presentationWidth = 0;
                int presentationHeight = 0;
                StageLink::presentation(image.crop, scaleMode, width, height, presentationWidth, presentationHeight);
                const int64_t timestampNs = current->pts != AV_NOPTS_VALUE ? current->pts * 1000 : static_cast<int64_t>(currentAt);
                std::lock_guard<std::mutex> lock(stageMutex);
                stagedNow = link.run(stage, stageUser, compositor, image, currentId, timestampNs, presentationWidth, presentationHeight,
                    staged);
            }
            const uint64_t acquireStarted = nowNanos();
            pl_swapchain_frame swapchainFrame{};
            if (!pl_swapchain_start_frame(swapchain, &swapchainFrame)) {
                if (mapped) pl_unmap_avframe(gpu, &image);
                if (showsNew) counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                invalidate();
                continue;
            }
            const uint64_t acquired = nowNanos();
            acquireNanos.fetch_add(acquired - acquireStarted, std::memory_order_relaxed);
            pl_frame output{};
            pl_frame_from_swapchain(&output, &swapchainFrame);
            shape.remember(swapchainFrame, output);
            if (swapchainFrame.color_space.transfer != lastSwapchainTransfer) {
                lastSwapchainTransfer = swapchainFrame.color_space.transfer;
                logLine("swapchain colour: transfer=%s", transferName(lastSwapchainTransfer));
            }
            // A new frame is copied for Ambient mode and Remove letterboxing at most every DELOS_HDR_AMBIENT_INTERVAL_MS (Android's pace)
            const bool copyNow = mapped && showsNew && (ambientNow.enabled > 0.5f || ambientNow.profileSize[0] > 0.5f) &&
                Clock::now() - lastAmbientCopy >= std::chrono::milliseconds(DELOS_HDR_AMBIENT_INTERVAL_MS);
            read.copied = false;
            read.profile.copied = false;
            const uint64_t composeStarted = nowNanos();
            if (!compositor.compose(mapped ? (stagedNow ? &staged : &image) : nullptr, output, now, scaleMode, ambientNow, copyNow, read,
                    shown >= 0 ? slots[shown].tex : nullptr, stagedNow))
                logLine("drawing the window failed");
            if (copyNow) lastAmbientCopy = Clock::now();
            keep(read, glowCopy);
            keep(read.profile, profileCopy);
            const uint64_t composed = nowNanos();
            composeNanos += composed - composeStarted;
            ++composes;
            const bool submitted = pl_swapchain_submit_frame(swapchain);
            // pl_unmap_avframe clears the frame: its colour is read first
            const bool pq = mapped && image.color.transfer == PL_COLOR_TRC_PQ;
            if (mapped) pl_unmap_avframe(gpu, &image);
            if (!submitted) logLine("pl_swapchain_submit_frame failed");
            if (submitted) {
                if (counters[DELOS_HDR_STAT_REVEALED].fetch_add(1, std::memory_order_relaxed) == 0)
                    logLine("its first picture went to the screen %.1f ms after that (map %.1f, acquire %.1f, compose %.1f, submit %.1f)",
                        (nowNanos() - revealedAt) / 1e6, (acquireStarted - started) / 1e6, (acquired - acquireStarted) / 1e6,
                        (composed - acquired) / 1e6, (nowNanos() - composed) / 1e6);
                if (mapped) counters[DELOS_HDR_STAT_EFFECT_DRAWN].store(now.serial, std::memory_order_relaxed);
            }
            if (!showsNew) continue;
            if (!mapped || !submitted) {
                counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                continue;
            }
            const uint64_t done = nowNanos();
            const uint64_t wait = started > currentAt ? started - currentAt : 0;
            counters[DELOS_HDR_STAT_PRESENTED].fetch_add(1, std::memory_order_relaxed);
            presentedNew = true;
            if (pq) counters[DELOS_HDR_STAT_HDR_FRAMES].fetch_add(1, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_WAIT_NANOS].fetch_add(wait, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_RENDER_NANOS].fetch_add(done - started, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_STAGE_NANOS].fetch_add(link.stageNanos - stageBefore, std::memory_order_relaxed);
            std::lock_guard<std::mutex> lock(samplesMutex);
            if (samples.size() >= kSampleLimit) samples.pop_front();
            samples.push_back({static_cast<int64_t>(done), static_cast<int64_t>(wait), static_cast<int64_t>(done - started), currentId});
        }
        if (current != nullptr) av_frame_free(&current);
        report(reportedPresented, lastColour, lastSwapchainTransfer);
    }

    /**
     * The shown window's clear frame: fully transparent, so the window manager's opening animation (KWin's scale and fade) has nothing
     * to show. Without alpha in the swapchain it is black and the window is [revealed] at once. Whether the frame went in.
     */
    bool presentClear(pl_swapchain swapchain, Compositor& compositor, bool& revealed, TargetShape& shape) {
        int width = window.drawableWidth.load(std::memory_order_relaxed);
        int height = window.drawableHeight.load(std::memory_order_relaxed);
        if (width <= 0 || height <= 0 || !pl_swapchain_resize(swapchain, &width, &height)) return false;
        pl_swapchain_frame frame{};
        if (!pl_swapchain_start_frame(swapchain, &frame)) return false;
        if (frame.color_repr.alpha != PL_ALPHA_PREMULTIPLIED && frame.color_repr.alpha != PL_ALPHA_INDEPENDENT) {
            logLine("the stream window has no alpha: it shows its content at once");
            revealed = true;
            invalidate();
        }
        pl_frame output{};
        pl_frame_from_swapchain(&output, &frame);
        shape.remember(frame, output);
        const bool drawn = compositor.clear(output);
        const bool submitted = pl_swapchain_submit_frame(swapchain);
        if (submitted) pl_swapchain_swap_buffers(swapchain);
        return drawn && submitted;
    }

    /** A clone of the newest frame the stream handed over, or null. Presenter thread. */
    AVFrame* newestFrame() {
        std::lock_guard<std::mutex> lock(mutex);
        int newest = -1;
        for (int slot = 0; slot < DELOS_HDR_FRAME_SLOTS; ++slot)
            if (frames[slot] != nullptr && (newest < 0 || frameAt[slot] > frameAt[newest])) newest = slot;
        return newest >= 0 ? av_frame_clone(frames[newest]) : nullptr;
    }

    /**
     * The swapchain follows the stream's [colour]: the host switching HDR on or off mid-stream changes it (plvk.cpp). Its metadata is
     * the stream's as it is: capping it at what the compositor shows (its preferred image description, logged by hdr_session) made libplacebo tone-map the picture
     * on the Steam Deck's desktop, about a fifth less saturated than KWin's own mapping.
     */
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

    /**
     * Where the draws of the last 5 s went, per draw (the log's breakdown of renderMs): the DELOS output's turns ([StageLink::Timing])
     * and the window's composition; then the tallies start again. Presenter thread.
     */
    static void reportPasses(StageLink::Timing& stage, uint64_t& composeNanos, uint64_t& composes) {
        const auto ms = [](uint64_t nanos, uint64_t count) { return count > 0 ? nanos / static_cast<double>(count) / 1e6 : 0.0; };
        logLine("passes in 5 s: composed=%llu composeMs=%.2f stageRuns=%llu stageCopyMs=%.2f stageGlMs=%.2f stageDeliveries=%llu "
            "stageDeliverMs=%.2f", static_cast<unsigned long long>(composes), ms(composeNanos, composes),
            static_cast<unsigned long long>(stage.runs), ms(stage.copyNanos, stage.runs), ms(stage.glNanos, stage.runs),
            static_cast<unsigned long long>(stage.deliveries), ms(stage.deliverNanos, stage.deliveries));
        stage = StageLink::Timing{};
        composeNanos = 0;
        composes = 0;
    }

    void report(uint64_t& reportedPresented, const pl_color_space& colour, pl_color_transfer swapchainTransfer) {
        uint64_t values[DELOS_HDR_STAT_COUNT];
        stats(values, DELOS_HDR_STAT_COUNT);
        const uint64_t presented = values[DELOS_HDR_STAT_PRESENTED];
        const double frames = std::max<double>(1, static_cast<double>(presented));
        logLine("counters presented=%llu (+%llu in 5 s) dropped=%llu hdrFrames=%llu frameWaitMs=%.2f renderMs=%.2f acquireMs=%.2f "
            "interfacePictures=%llu stream=%s swapchain=%s",
            static_cast<unsigned long long>(presented), static_cast<unsigned long long>(presented - reportedPresented),
            static_cast<unsigned long long>(values[DELOS_HDR_STAT_DROPPED]), static_cast<unsigned long long>(values[DELOS_HDR_STAT_HDR_FRAMES]),
            values[DELOS_HDR_STAT_WAIT_NANOS] / frames / 1e6, values[DELOS_HDR_STAT_RENDER_NANOS] / frames / 1e6,
            acquireNanos.load() / frames / 1e6, static_cast<unsigned long long>(values[DELOS_HDR_STAT_INTERFACE_PICTURES]),
            transferName(colour.transfer), transferName(swapchainTransfer));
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
        case SDL_TEXTINPUT: {
            if (event->text.windowID != ours) return 0;
            // UTF-8 as code points, six per event
            InputQueue::Event text{DELOS_HDR_INPUT_TEXT, 0, 0, 0, 0, 0, 0};
            size_t filled = 0;
            const auto* at = reinterpret_cast<const unsigned char*>(event->text.text);
            while (*at != 0) {
                uint32_t point = *at++;
                if ((point & 0xC0) == 0x80) continue;
                int more = point >= 0xF0 ? 3 : point >= 0xE0 ? 2 : point >= 0xC0 ? 1 : 0;
                point &= more == 3 ? 0x07 : more == 2 ? 0x0F : more == 1 ? 0x1F : 0x7F;
                for (; more > 0 && (*at & 0xC0) == 0x80; --more) point = (point << 6) | (*at++ & 0x3F);
                if (more != 0) continue;
                text[1 + filled++] = static_cast<int32_t>(point);
                if (filled == DELOS_HDR_INPUT_FIELDS - 1) {
                    input.push(text);
                    text = {DELOS_HDR_INPUT_TEXT, 0, 0, 0, 0, 0, 0};
                    filled = 0;
                }
            }
            if (filled > 0) input.push(text);
            return 0;
        }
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
                // The surface's HDR10 alone is not the display's: KDE and GNOME list it for every output they can map PQ onto, an SDR
                // monitor's too; HDR is offered only where a display shows it (DelosHdrSession::displayHdr)
                const DelosHdrSession::DisplayHdr display = device.hdr10 ? DelosHdrSession::displayHdr(window, inGamescope())
                    : DelosHdrSession::DisplayHdr{false, "no HDR10 surface"};
                result = device.hdr10 && dmabuf && display.capable ? DELOS_HDR_PROBE_HDR10 : DELOS_HDR_PROBE_SDR;
                line = "driver=" + driver + " device=" + device.name + " hdr10=" + (device.hdr10 ? "yes" : "no") +
                    " dmabuf=" + (dmabuf ? "yes" : "no") + " hdrDisplay=" + (display.capable ? "yes" : "no") + " (" + display.report +
                    ") colourSpaces=" + device.colourSpaces;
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
    // Made at the display's size, so it has its full-screen size before it shows: it never changes size on screen (a resize there is
    // the window manager's full-screen animation, and the interface would have to be laid out again)
    SDL_Rect bounds{};
    const bool known = SDL_GetDisplayBounds(index, &bounds) == 0 && bounds.w > 0 && bounds.h > 0;
    state.window = SDL_CreateWindow("DELOS", SDL_WINDOWPOS_CENTERED_DISPLAY(index), SDL_WINDOWPOS_CENTERED_DISPLAY(index),
        known ? bounds.w : std::max(width, 64), known ? bounds.h : std::max(height, 64),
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
    // No system cursor over the launch: the stream shows it only when its pointer mode wants it (setPointer)
    SDL_ShowCursor(SDL_DISABLE);
    // Steam's on-screen keyboard types text (SDL_TEXTINPUT, watchEvents); only in gamescope, where no input method can take a game's keys.
    // Text input alone: on a Steam Deck SDL would open Steam's keyboard with it (steam://open/keyboard; owner, 2026-12-21: it opened
    // over the stream's launch); the player opens it with Steam + X
    if (inGamescope()) {
        SDL_SetHint(SDL_HINT_ENABLE_SCREEN_KEYBOARD, "0");
        SDL_StartTextInput();
    }
    // KDE Plasma: out of the task bar and the window switcher, as the player sees one DELOS window
    DelosHdrSession::keepOutOfTaskbar(state.window);
    // gamescope shows PQ as it is: the interface's white is the brightness it shows SDR windows at
    const float gamescopeWhite = inGamescope() ? DelosHdrSession::gamescopeSdrWhiteNits() : 0.0f;
    g_sdrWhiteNits.store(gamescopeWhite > 0.0f ? gamescopeWhite : PL_COLOR_SDR_WHITE, std::memory_order_relaxed);
    if (inGamescope()) logLine("gamescope's SDR white: %.0f nits%s", g_sdrWhiteNits.load(), gamescopeWhite > 0.0f ? "" : " (not known: BT.2408's)");
    // A desktop: the interface's white follows its EDR (refreshInterfaceWhite)
    g_edrInterfaceWhite.store(!inGamescope(), std::memory_order_relaxed);
    SDL_DisplayMode mode{};
    state.refreshMilliHz.store(SDL_GetDesktopDisplayMode(index, &mode) == 0 ? std::max(mode.refresh_rate, 0) * 1000 : 0);
    presenter.input.open();
    state.id.store(SDL_GetWindowID(state.window), std::memory_order_release);
    SDL_AddEventWatch(watchEvents, nullptr);
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "driver=%s display=%d size=%dx%d refresh=%d",
        state.driver.c_str(), index, state.drawableWidth.load(), state.drawableHeight.load(), state.refreshMilliHz.load() / 1000);
    return true;
}

void setVisible(bool visible) {
    Window& state = presenter.window;
    if (state.window == nullptr || state.visible.load() == visible) return;
    if (visible) {
        SDL_ShowWindow(state.window);
        // The stream's keyboard: the desktop's shortcuts (the volume keys' popup, Meta, Alt+Tab) reach DELOS and the PC, as in the
        // DELOS window while it streams full screen (X11KeyboardGrab); KWin inhibits them for this window
        SDL_SetWindowKeyboardGrab(state.window, SDL_TRUE);
        SDL_RaiseWindow(state.window);
    } else {
        // A held window (the stream ended) goes clear first: the window manager's closing animation then shows nothing
        presenter.vanish();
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
    DelosHdrSession::release();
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
    DelosHdrSession::pump();
    SDL_FlushEvents(SDL_QUIT, SDL_SYSWMEVENT);
    SDL_FlushEvents(SDL_KEYDOWN, SDL_MOUSEWHEEL);
    SDL_FlushEvents(SDL_FINGERDOWN, SDL_MULTIGESTURE);
}

int stageCheck(const AVFrame* frame, const DelosHdrMetadata* metadata, DelosHdrStage stage, void* user, int width, int height,
               uint16_t* plainOut, uint16_t* stagedOut, char* report, int capacity);

const DelosHdrApi api = {
    DELOS_HDR_API_VERSION,
    probe,
    openWindow,
    setVisible,
    setPointer,
    closeWindow,
    pumpEvents,
    [](int fps, int scaleMode, int revealMs) { return presenter.start(fps, scaleMode, revealMs); },
    [] { presenter.stop(); },
    [](const AVFrame* frame, const DelosHdrMetadata* metadata, int slot) { return presenter.submit(frame, metadata, slot); },
    [](const DelosHdrEffect* effect) { presenter.setEffect(effect != nullptr ? *effect : kIdentityEffect); },
    [](int32_t* events, int capacity, int timeoutMs) { return presenter.input.wait(events, capacity, timeoutMs); },
    [](uint64_t* values, int count) { presenter.stats(values, count); },
    [](int64_t* samples, int capacity) { return presenter.drainSamples(samples, capacity); },
    [](uint16_t** pixels, int* width, int* height) { return presenter.capture(pixels, width, height); },
    [](uint16_t* pixels) { std::free(pixels); },
    [](DelosHdrVulkan* device) { return presenter.vulkanDevice(device); },
    [](DelosHdrInterfaceRenderer renderer, void* user) { presenter.setInterfaceRenderer(renderer, user); },
    [] { presenter.interfaceChanged(); },
    [] { presenter.overlayClear(); },
    [](const DelosHdrAmbient* ambient) { presenter.setAmbient(ambient); },
    [](uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        return presenter.ambientCopy(after, pixels, capacity, width, height);
    },
    [](uint64_t after, uint32_t* pixels, int capacity, int* width, int* height) {
        return presenter.letterboxCopy(after, pixels, capacity, width, height);
    },
    [](DelosHdrPacing pacing, void* user) { presenter.setPacing(pacing, user); },
    [] { presenter.framePublished(); },
    [] { presenter.hold(); },
    [](DelosHdrStage stage, void* user) { presenter.setStage(stage, user); },
    stageCheck,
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

/** Smoke checks only: [pixels] (premultiplied RGBA8, [width] × [height]) as an interface texture, as the GPU interface's would be. */
pl_tex uploadInterface(pl_gpu gpu, const std::vector<uint8_t>& pixels, int width, int height) {
    pl_fmt format = pl_find_named_fmt(gpu, "rgba8");
    if (format == nullptr) return nullptr;
    pl_tex_params params{};
    params.w = width;
    params.h = height;
    params.format = format;
    params.sampleable = true;
    params.host_writable = true;
    pl_tex texture = pl_tex_create(gpu, &params);
    if (texture == nullptr) return nullptr;
    pl_tex_transfer_params transfer{};
    transfer.tex = texture;
    transfer.ptr = const_cast<uint8_t*>(pixels.data());
    if (!pl_tex_upload(gpu, &transfer)) pl_tex_destroy(gpu, &texture);
    return texture;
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
            return compositor.compose(&source, output, menu, 0, off, false, read, nullptr);
        });
    const bool edgeDrawn = renderAndRead(gpu, width, height, pl_color_space_hdr10, blurredEdge, [&](const pl_frame& output) {
        image.crop = full;
        return compositor.compose(&image, output, menu, 0, off, false, read, nullptr);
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

/** A Vulkan device without a window (the checks): libplacebo's instance and device, or [error] saying why there is none. */
struct OffscreenVulkan {
    void* loader = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    pl_log log = createLog();
    pl_vk_inst instance = nullptr;
    pl_vulkan vulkan = nullptr;
    std::string error;

    OffscreenVulkan() {
        auto getProcAddr = loader != nullptr ? reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(loader, "vkGetInstanceProcAddr")) : nullptr;
        if (getProcAddr == nullptr) {
            error = "no Vulkan loader";
            return;
        }
        pl_vk_inst_params instanceParams = pl_vk_inst_default_params;
        instanceParams.get_proc_addr = getProcAddr;
        instance = pl_vk_inst_create(log, &instanceParams);
        if (instance != nullptr) {
            pl_vulkan_params params = pl_vulkan_default_params;
            params.instance = instance->instance;
            params.get_proc_addr = instance->get_proc_addr;
            vulkan = pl_vulkan_create(log, &params);
        }
        if (vulkan == nullptr) error = "no Vulkan device";
    }

    OffscreenVulkan(const OffscreenVulkan&) = delete;
    OffscreenVulkan& operator=(const OffscreenVulkan&) = delete;

    ~OffscreenVulkan() {
        if (vulkan != nullptr) pl_vulkan_destroy(&vulkan);
        if (instance != nullptr) pl_vk_inst_destroy(&instance);
        pl_log_destroy(&log);
        if (loader != nullptr) dlclose(loader);
    }
};

int stageCheck(const AVFrame* frame, const DelosHdrMetadata* metadata, DelosHdrStage stage, void* user, int width, int height,
               uint16_t* plainOut, uint16_t* stagedOut, char* report, int capacity) {
    std::string line;
    int result = 0;
    OffscreenVulkan device;
    if (device.vulkan == nullptr) {
        line = device.error;
    } else {
        pl_gpu gpu = device.vulkan->gpu;
        auto getDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(
            device.vulkan->get_proc_addr(device.vulkan->instance, "vkGetDeviceProcAddr"));
        auto waitSemaphores = getDeviceProcAddr != nullptr ?
            reinterpret_cast<PFN_vkWaitSemaphores>(getDeviceProcAddr(device.vulkan->device, "vkWaitSemaphores")) : nullptr;
        auto compositor = std::make_unique<Compositor>(device.log, gpu);
        AVFrame* copy = av_frame_clone(frame);
        if (copy != nullptr && metadata != nullptr) attachMetadata(copy, *metadata);
        pl_frame image{};
        result = -1;
        if (!compositor->ready() || copy == nullptr || !mapFrame(gpu, copy, compositor->frameTextures, image)) {
            line = "map failed";
        } else {
            const pl_rect2df full = image.crop;
            const DelosHdrAmbient off{};
            AmbientRead read;
            std::vector<uint16_t> plain, staged;
            bool stagedRan = false;
            const bool plainDrawn = renderAndRead(gpu, width, height, pl_color_space_hdr10, plain, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, off, false, read, nullptr);
            });
            {
                // The stream's calls: the stage's GL side is freed with the link (DELOS_HDR_STAGE_RELEASE)
                StageLink link(device.vulkan, waitSemaphores);
                int presentationWidth = 0;
                int presentationHeight = 0;
                StageLink::presentation(full, 0, width, height, presentationWidth, presentationHeight);
                pl_frame result{};
                image.crop = full;
                stagedRan = link.run(stage, user, *compositor, image, 1, 0, presentationWidth, presentationHeight, result) &&
                    renderAndRead(gpu, width, height, pl_color_space_hdr10, staged, [&](const pl_frame& output) {
                        pl_frame shown = result;
                        return compositor->compose(&shown, output, kIdentityEffect, 0, off, false, read, nullptr, true);
                    });
            }
            if (plainDrawn) std::copy(plain.begin(), plain.end(), plainOut);
            if (stagedRan) std::copy(staged.begin(), staged.end(), stagedOut);
            line = std::string("device=") + deviceName(device.instance, device.vulkan->phys_device) + " stream=" +
                transferName(image.color.transfer) + " plain=" + (plainDrawn ? "drawn" : "failed") + " staged=" +
                (stagedRan ? "drawn" : "failed");
            if (plainDrawn && stagedRan) result = 1;
            pl_unmap_avframe(gpu, &image);
        }
        compositor.reset();
        if (copy != nullptr) av_frame_free(&copy);
    }
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}
} // namespace

extern "C" __attribute__((visibility("default"))) const DelosHdrApi* delos_hdr_api(void) { return &api; }

extern "C" __attribute__((visibility("default"))) bool delos_hdr_smoke_interface(const uint8_t* pixels, int width, int height) {
    return presenter.smokeInterface(pixels, width, height);
}

extern "C" __attribute__((visibility("default"))) int delos_hdr_offscreen_check(const AVFrame* frame, const DelosHdrMetadata* metadata,
                                                                                char* report, int capacity) {
    std::string line;
    int result = 0;
    OffscreenVulkan device;
    pl_log log = device.log;
    pl_vk_inst instance = device.instance;
    pl_vulkan vulkan = device.vulkan;
    AVFrame* copy = nullptr;
    if (vulkan == nullptr) line = device.error;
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
            const auto plain = [&](const pl_color_space& colour, std::vector<uint16_t>& pixels, const DelosHdrEffect& effect,
                                   pl_tex interface = nullptr) {
                return renderAndRead(gpu, width, height, colour, pixels, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, effect, 0, off, false, read, interface);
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
            // 2c. The launch's arrival, in a window twice the picture's height: at rest (scale 1, nothing else) it is the picture in its
            //     place, the 1000-nit patch still at 1000 nits (HDR from its first frame), the bars black, and libplacebo reports nothing
            //     (its clear of the bars needs a texture it can blit into); with its blur a flat patch keeps its value
            DelosHdrEffect arrival = kIdentityEffect;
            arrival.arrival = 1.0f;
            std::vector<uint16_t> arrived, arrivedBlurred;
            const int errorsBefore = placeboErrors.load();
            const auto arrive = [&](std::vector<uint16_t>& pixels, const DelosHdrEffect& effect) {
                return renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, pixels, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, effect, 0, off, false, read, nullptr);
                });
            };
            DelosHdrEffect blurredArrival = arrival;
            blurredArrival.arrivalBlurSigma = 4.0f;
            const bool arrivalDrawn = arrive(arrived, arrival) && arrive(arrivedBlurred, blurredArrival) &&
                placeboErrors.load() == errorsBefore;
            const auto arrivalGrey = arrivalDrawn ? pixelAt(arrived, width, width / 4, height) : std::array<float, 3>{};
            const auto arrivalBright = arrivalDrawn ? pixelAt(arrived, width, 3 * width / 4, height) : std::array<float, 3>{};
            const auto arrivalBar = arrivalDrawn ? pixelAt(arrived, width, width / 8, height / 4) : std::array<float, 3>{1, 1, 1};
            const auto arrivalSoft = arrivalDrawn ? pixelAt(arrivedBlurred, width, width / 4, height) : std::array<float, 3>{};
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
            pl_tex panelTexture = uploadInterface(gpu, panels, width, height);
            const bool overlaid = panelTexture != nullptr && plain(pl_color_space_hdr10, interface, kIdentityEffect, panelTexture);
            pl_tex_destroy(gpu, &panelTexture);
            // 5. The screenshot's source: the picture in PQ code values at its own size
            int shotWidth = 0;
            int shotHeight = 0;
            image.crop = full;
            const bool shotTaken = compositor->capturePq(image, shot, shotWidth, shotHeight);
            // 6. Ambient mode (Blur at full opacity): a window twice the picture's height has bars above and below it, filled with the
            //    picture in the interface's colour (the reference grey and the 1000-nit patch both SDR white) and blurred: SDR white;
            //    the picture between them is untouched. Remove letterboxing: two more bars over the picture's own left and right
            //    eighths (a game's pillarbox cut) get the same fill, over the 1000-nit patch too; the whole picture comes back at
            //    the copy size asked for its letterbox detection, at SDR white all through (no black row or column)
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
            ambient.barCount = 4;
            const float wide = static_cast<float>(width);
            const float bars[16] = {0, 0, wide, height / 2.0f, 0, 1.5f * height, wide, height / 2.0f, 0, height / 2.0f, wide / 8,
                                    static_cast<float>(height), 7 * wide / 8, height / 2.0f, wide / 8, static_cast<float>(height)};
            std::copy(std::begin(bars), std::end(bars), ambient.bars);
            ambient.profileSize[0] = 64;
            ambient.profileSize[1] = 36;
            AmbientRead letterboxRead;
            const bool ambientDrawn = renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, ambientPixels, [&](const pl_frame& output) {
                image.crop = full;
                return compositor->compose(&image, output, kIdentityEffect, 0, ambient, true, letterboxRead, nullptr);
            });
            pl_gpu_finish(gpu);
            if (!letterboxRead.profile.copied) {
                std::vector<uint16_t> again;
                renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, again, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, kIdentityEffect, 0, ambient, false, letterboxRead, nullptr);
                });
            }
            const ReadCopy& profile = letterboxRead.profile;
            uint32_t profileDarkest = 255;
            for (uint32_t pixel : profile.pixels) profileDarkest = std::min(profileDarkest, (pixel >> 8) & 0xFFu);
            const bool profiled = profile.copied && profile.width == 64 && profile.height == 36 &&
                profile.pixels.size() == 64u * 36u && profileDarkest >= 200;
            ambient.barCount = 2;
            ambient.profileSize[0] = 0;
            ambient.profileSize[1] = 0;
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
                return compositor->compose(&image, output, kIdentityEffect, 0, glow, true, glowRead, nullptr);
            });
            // The copy comes back asynchronously: once the GPU is done, the next drawing hands it over
            pl_gpu_finish(gpu);
            if (!glowRead.copied) {
                std::vector<uint16_t> again;
                renderAndRead(gpu, width, 2 * height, pl_color_space_hdr10, again, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, kIdentityEffect, 0, glow, false, glowRead, nullptr);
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
            const auto gameBar = ambientDrawn ? pixelAt(ambientPixels, width, 15 * width / 16, height) : std::array<float, 3>{};
            const auto lit = glowDrawn ? pixelAt(glowPixels, width, width / 2, height / 2 - 3) : std::array<float, 3>{};
            const auto dark = glowDrawn ? pixelAt(glowPixels, width, width / 2, 3 * height / 2 + 3) : std::array<float, 3>{};
            std::snprintf(text, sizeof(text),
                "device=%s format=%s dmabuf=%s stream=%s peak=%.0f hdr10=%.3f|%.3f srgb=%.3f|%.3f blurred=%.3f interfaceWhite=%.4f "
                "interfaceBlack=%.4f interfaceDark=%.4f(%.4f) besideInterface=%.3f capture=%dx%d:%.3f "
                "ambientBars=%.3f|%.3f ambientPicture=%.3f gameBar=%.3f letterboxCopy=%dx%d:%u glowLit=%.3f,%.3f,%.3f glowDark=%.3f glowCopy=%dx%d "
                "menuBlurStripes=%.3f..%.3f menuBlurStep=%.4f menuBlurAtSigma=%.3f(%.3f) menuClosedExact=%s arrival=%.3f|%.3f "
                "arrivalBar=%.3f arrivalBlurred=%.3f",
                deviceName(instance, vulkan->phys_device).c_str(), av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format)),
                (gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0 ? "yes" : "no", transferName(image.color.transfer),
                image.color.hdr.max_luma, hl[1], hr[1], sl[1], sr[1], bl[1], ui[1], uiBlack[1], uiDark[1], darkPq, under[1],
                shotWidth, shotHeight, sh[1], barTop[1], barBottom[1], between[1], gameBar[1], profile.width, profile.height,
                profileDarkest, lit[0], lit[1], lit[2],
                dark[1], glowRead.width, glowRead.height, blurCheck.stripesMin, blurCheck.stripesMax, blurCheck.maxStep,
                blurCheck.atSigma, blurCheck.expectedAtSigma, closedExact ? "yes" : "no", arrivalGrey[1], arrivalBright[1],
                arrivalBar[1], arrivalSoft[1]);
            line = text;
            const bool ok = hdrDrawn && sdrDrawn && blurDrawn && overlaid && shotTaken && ambientDrawn && glowDrawn &&
                near(hl, kSmokeGreyPq) && near(hr, kSmokeBrightPq) && sr[1] > sl[1] && sl[1] > 0.1f &&
                near(bl, kSmokeGreyPq) && near(ui, kSmokeSdrWhitePq, 0.01f) && near(uiBlack, 0.0f, 0.01f) && near(uiDark, darkPq, 0.01f) &&
                near(under, kSmokeBrightPq) &&
                shotWidth == width && shotHeight == height && near(sh, kSmokeBrightPq) &&
                near(barTop, kSmokeSdrWhitePq, 0.01f) && std::fabs(barBottom[1] - barTop[1]) < 0.01f &&
                near(between, kSmokeGreyPq) && near(gameBar, kSmokeSdrWhitePq, 0.01f) && profiled &&
                lit[1] > 0.2f && lit[1] > lit[0] + 0.1f && lit[1] > lit[2] + 0.1f && dark[1] < 0.05f &&
                glowRead.copied && glowRead.width == 256 && glowRead.height == static_cast<int>(glow.copySize[1]) &&
                glowRead.pixels.size() == static_cast<size_t>(glowRead.width) * glowRead.height &&
                blurCheck.ok() && closedExact && arrivalDrawn && near(arrivalGrey, kSmokeGreyPq) &&
                near(arrivalBright, kSmokeBrightPq) && near(arrivalBar, 0.0f, 0.01f) && near(arrivalSoft, kSmokeGreyPq);
            result = ok ? 1 : -1;
            pl_unmap_avframe(gpu, &image);
        }
        delete compositor;
    }
    if (copy != nullptr) av_frame_free(&copy);
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}
