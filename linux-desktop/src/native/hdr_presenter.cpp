// SPDX-License-Identifier: GPL-3.0-or-later
// The HDR presenter (DELOS-STREAM/DELOS-linux#7): a stream window of its own whose Vulkan swapchain libplacebo draws the decoded
// frames into, in the display's HDR10 colour space where the window's surface offers it, with the stream's interface over them as a
// libplacebo overlay. The device choice, the swapchain, the frame mapping (pl_map_avframe_ex), the HDR metadata, the overlay and
// the pacing are ported from Moonlight Qt's Vulkan renderer (app/streaming/video/ffmpeg-renderers/plvk.cpp, GPL-3.0, Cameron Gutman
// and the Moonlight contributors). The video's effects (blur, zoom, the launch arrival's pose) follow the DELOS window's own
// (StreamScreen's video layer, LaunchArrivalPass, Android's arrival.frag).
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

void placeboLog(void*, pl_log_level level, const char* message) {
    // libplacebo's own notice that it masks unsupported extensions is noise (plvk.cpp's pl_log_cb drops it too)
    if (level == PL_LOG_WARN && std::strncmp(message, "Masking `", 9) == 0) return;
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

bool isIdentity(const DelosHdrEffect& effect) {
    return effect.zoom == 1.0f && effect.blurBox <= 1.0f && effect.pose[0] == 1.0f && effect.pose[1] == 1.0f && effect.pose[2] == 0.0f &&
        effect.pose[3] == 0.0f && effect.chromatic < 0.05f;
}

constexpr DelosHdrEffect kIdentityEffect = {1.0f, 1.0f, {1.0f, 1.0f, 0.0f, 0.0f}, 0.0f};

/**
 * The video's pose in the window, as the DELOS window's video layer and its launch arrival draw it: [zoom] about the window's middle
 * ([center]), then within the picture's [area] the arrival's pose (Android's arrival.frag and LaunchArrivalPass's SkSL, the same maths
 * in top-left coordinates): scale, skew, wave and RGB split. [src] is the picture already sampled at the blur's scale; outside the
 * picture is black.
 */
constexpr const char* kPoseShader = R"(
    color = vec4(0.0, 0.0, 0.0, 1.0);
    vec2 q = (gl_FragCoord.xy - center) / zoom + center;
    if (q.x >= area.x && q.y >= area.y && q.x <= area.x + area.z && q.y <= area.y + area.w) {
        vec2 p = (q - area.xy) / area.zw - 0.5;
        p.y -= p.x * pose.z;
        p /= pose.xy;
        p += vec2(sin(p.y * 8.0) * cos(p.x * 3.0), sin(p.x * 7.0) * cos(p.y * 3.0)) * pose.w * 0.45 / sourceSize;
        p += 0.5;
        vec2 lo = 0.5 / sourceSize;
        vec2 hi = 1.0 - lo;
        if (chromatic < 0.05) {
            color.rgb = texture(src, clamp(p, lo, hi)).rgb;
        } else {
            vec2 split = vec2(1.0, 0.2) * chromatic / sourceSize;
            color.rgb = vec3(texture(src, clamp(p - split, lo, hi)).r, texture(src, clamp(p, lo, hi)).g,
                             texture(src, clamp(p + split, lo, hi)).b);
        }
    }
)";

/**
 * Composes a window's picture: the video placed by the scale mode, its effects, and the interface over it as an overlay (sRGB,
 * premultiplied, SDR white at PL_COLOR_SDR_WHITE = 203 nits in an HDR target, as BT.2408 places it). Owned by one thread.
 */
class Compositor {
public:
    Compositor(pl_log log, pl_gpu gpu) : gpu(gpu), renderer(pl_renderer_create(log, gpu)), dispatch(pl_dispatch_create(log, gpu)) {}

    ~Compositor() {
        for (pl_tex* texture : {&overlay, &mid, &posed}) pl_tex_destroy(gpu, texture);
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
     * Draws [image] (null: none yet, black) into [output] with the scale mode, [effect] and the overlay. [image]'s crop is changed
     * to the part shown.
     */
    bool compose(pl_frame* image, const pl_frame& output, const DelosHdrEffect& effect, int scaleMode) {
        pl_overlay_part part{};
        pl_overlay layer{};
        pl_frame target = output;
        const float width = static_cast<float>(output.planes[0].texture->params.w);
        const float height = static_cast<float>(output.planes[0].texture->params.h);
        if (overlay != nullptr) {
            part.src = {0, 0, static_cast<float>(overlay->params.w), static_cast<float>(overlay->params.h)};
            part.dst = {0, 0, width, height};
            layer.tex = overlay;
            layer.mode = PL_OVERLAY_NORMAL;
            layer.coords = PL_OVERLAY_COORDS_DST_FRAME;
            layer.repr = pl_color_repr_rgb;
            layer.repr.alpha = PL_ALPHA_PREMULTIPLIED;
            layer.color = pl_color_space_srgb;
            // The interface's white is SDR reference white, 203 nits (ITU-R BT.2408) in an HDR picture
            layer.color.hdr.max_luma = PL_COLOR_SDR_WHITE;
            layer.parts = &part;
            layer.num_parts = 1;
            target.overlays = &layer;
            target.num_overlays = 1;
        }
        if (image == nullptr) return pl_render_image(renderer, nullptr, &target, &pl_render_fast_params);
        pl_rect2df area = target.crop;
        place(image->crop, area, scaleMode);
        if (isIdentity(effect)) {
            target.crop = area;
            return pl_render_image(renderer, image, &target, &pl_render_fast_params);
        }
        return composeWithEffect(*image, target, area, effect, width, height);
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

private:
    pl_gpu gpu;
    pl_renderer renderer;
    pl_dispatch dispatch;
    pl_tex overlay = nullptr;
    pl_tex mid = nullptr;
    pl_tex posed = nullptr;

    bool texture(pl_tex& tex, int width, int height) {
        pl_fmt format = pl_find_named_fmt(gpu, "rgba16f");
        if (format == nullptr) return false;
        pl_tex_params params{};
        params.w = std::max(width, 1);
        params.h = std::max(height, 1);
        params.format = format;
        params.renderable = true;
        params.sampleable = true;
        return pl_tex_recreate(gpu, &tex, &params);
    }

    /**
     * The video with effects: drawn into [area]'s size divided by the blur's box (the picture sampled at the blur's scale, as a mip
     * level is: Android's arrival.frag), posed into a window-sized picture by [kPoseShader], then drawn with the overlay. All in the
     * target's colour, so HDR stays HDR behind the menu.
     */
    bool composeWithEffect(const pl_frame& image, pl_frame& target, const pl_rect2df& area, const DelosHdrEffect& effect,
                           float width, float height) {
        const float areaWidth = area.x1 - area.x0;
        const float areaHeight = area.y1 - area.y0;
        const float box = std::max(effect.blurBox, 1.0f);
        if (!texture(mid, static_cast<int>(std::lround(areaWidth / box)), static_cast<int>(std::lround(areaHeight / box))) ||
            !texture(posed, static_cast<int>(width), static_cast<int>(height))) return false;
        pl_frame small = textureFrame(mid, target.color);
        if (!pl_render_image(renderer, &image, &small, &pl_render_fast_params)) return false;

        const float areaValue[4] = {area.x0, area.y0, areaWidth, areaHeight};
        const float centerValue[2] = {width / 2, height / 2};
        const float zoomValue = std::max(effect.zoom, 0.01f);
        const float poseValue[4] = {effect.pose[0], effect.pose[1], effect.pose[2], effect.pose[3]};
        const float sourceValue[2] = {image.crop.x1 - image.crop.x0, image.crop.y1 - image.crop.y0};
        const float chromaticValue = effect.chromatic;
        const pl_shader_var variables[] = {
            {pl_var_vec4("area"), areaValue, true},
            {pl_var_vec2("center"), centerValue, true},
            {pl_var_float("zoom"), &zoomValue, true},
            {pl_var_vec4("pose"), poseValue, true},
            {pl_var_vec2("sourceSize"), sourceValue, true},
            {pl_var_float("chromatic"), &chromaticValue, true},
        };
        pl_shader_desc source{};
        source.desc.name = "src";
        source.desc.type = PL_DESC_SAMPLED_TEX;
        source.binding.object = mid;
        source.binding.sample_mode = PL_TEX_SAMPLE_LINEAR;
        source.binding.address_mode = PL_TEX_ADDRESS_CLAMP;
        pl_custom_shader custom{};
        custom.description = "DELOS video pose";
        custom.body = kPoseShader;
        custom.input = PL_SHADER_SIG_NONE;
        custom.output = PL_SHADER_SIG_COLOR;
        custom.descriptors = &source;
        custom.num_descriptors = 1;
        custom.variables = variables;
        custom.num_variables = static_cast<int>(std::size(variables));
        pl_shader shader = pl_dispatch_begin(dispatch);
        if (!pl_shader_custom(shader, &custom)) {
            pl_dispatch_abort(dispatch, &shader);
            return false;
        }
        pl_dispatch_params params{};
        params.shader = &shader;
        params.target = posed;
        if (!pl_dispatch_finish(dispatch, &params)) return false;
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
        samples.clear();
        effect = kIdentityEffect;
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

    void setOverlay(const void* pixels, int width, int height, int rowBytes, bool rgba) {
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (pixels != nullptr && width > 0 && height > 0 && rowBytes >= width * 4) {
                const auto* bytes = static_cast<const uint8_t*>(pixels);
                overlayPixels.assign(bytes, bytes + static_cast<size_t>(rowBytes) * height);
                overlayWidth = width;
                overlayHeight = height;
                overlayRowBytes = rowBytes;
                overlayRgba = rgba;
            } else {
                overlayPixels.clear();
            }
            overlayDirty = true;
            redraw = true;
        }
        changed.notify_all();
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
    std::vector<uint8_t> overlayPixels;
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
    std::mutex samplesMutex;
    std::deque<std::array<int64_t, DELOS_HDR_SAMPLE_FIELDS>> samples;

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
        // FIFO: the display's refresh paces the stream (plvk.cpp with V-Sync on); one queued image keeps the latency at a frame
        swapchainParams.present_mode = VK_PRESENT_MODE_FIFO_KHR;
        swapchainParams.swapchain_depth = 1;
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
     * last one again when the interface, the effect or the window changed. A hidden window is not presented to.
     */
    void present(pl_swapchain swapchain, Compositor& compositor, pl_gpu gpu) {
        AVFrame* current = nullptr;
        uint64_t currentAt = 0;
        pl_color_space lastColour{};
        pl_color_transfer lastSwapchainTransfer = PL_COLOR_TRC_UNKNOWN;
        auto reportAt = Clock::now() + std::chrono::seconds(5);
        uint64_t reportedPresented = 0;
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
            if (visible) {
                // Waits for the queued present: a frame picked after it reaches the screen with the least delay (plvk.cpp)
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
            {
                std::unique_lock<std::mutex> lock(mutex);
                changed.wait_for(lock, std::chrono::milliseconds(visible ? 100 : 50),
                    [this] { return stopRequested || pending != nullptr || redraw || (captureRequested && !captureDone); });
                if (stopRequested) break;
                arrived = pending;
                arrivedAt = pendingAt;
                pending = nullptr;
                again = redraw;
                redraw = false;
                now = effect;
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
            pl_frame output{};
            pl_frame_from_swapchain(&output, &swapchainFrame);
            pl_frame image{};
            const bool mapped = current != nullptr && mapFrame(gpu, current, compositor.frameTextures, image);
            if (current != nullptr && !mapped) logLine("a decoded frame could not be mapped (pl_map_avframe_ex)");
            if (mapped && !pl_color_space_equal(&image.color, &lastColour)) {
                // The swapchain follows the stream's colour: the host switching HDR on or off mid-stream changes it (plvk.cpp)
                lastColour = image.color;
                pl_swapchain_colorspace_hint(swapchain, &image.color);
                logLine("stream colour: transfer=%s peak=%.0f nits%s", transferName(image.color.transfer), image.color.hdr.max_luma,
                    av_frame_get_side_data(current, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA) != nullptr ? " (mastering metadata)" : "");
            }
            if (swapchainFrame.color_space.transfer != lastSwapchainTransfer) {
                lastSwapchainTransfer = swapchainFrame.color_space.transfer;
                logLine("swapchain colour: transfer=%s", transferName(lastSwapchainTransfer));
            }
            if (!compositor.compose(mapped ? &image : nullptr, output, now, scaleMode)) logLine("drawing the window failed");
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
        logLine("counters presented=%llu (+%llu in 5 s) dropped=%llu hdrFrames=%llu frameWaitMs=%.2f renderMs=%.2f stream=%s swapchain=%s",
            static_cast<unsigned long long>(presented), static_cast<unsigned long long>(presented - reportedPresented),
            static_cast<unsigned long long>(values[DELOS_HDR_STAT_DROPPED]), static_cast<unsigned long long>(values[DELOS_HDR_STAT_HDR_FRAMES]),
            values[DELOS_HDR_STAT_WAIT_NANOS] / frames / 1e6, values[DELOS_HDR_STAT_RENDER_NANOS] / frames / 1e6,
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
    [](const void* pixels, int width, int height, int rowBytes, bool rgba) { presenter.setOverlay(pixels, width, height, rowBytes, rgba); },
    [](const DelosHdrEffect* effect) { presenter.setEffect(effect != nullptr ? *effect : kIdentityEffect); },
    [](int32_t* events, int capacity, int timeoutMs) { return presenter.input.wait(events, capacity, timeoutMs); },
    [](uint64_t* values, int count) { presenter.stats(values, count); },
    [](int64_t* samples, int capacity) { return presenter.drainSamples(samples, capacity); },
    [](uint16_t** pixels, int* width, int* height) { return presenter.capture(pixels, width, height); },
    [](uint16_t* pixels) { std::free(pixels); },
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
            const auto plain = [&](const pl_color_space& colour, std::vector<uint16_t>& pixels, const DelosHdrEffect& effect) {
                return renderAndRead(gpu, width, height, colour, pixels, [&](const pl_frame& output) {
                    image.crop = full;
                    return compositor->compose(&image, output, effect, 0);
                });
            };
            std::vector<uint16_t> hdr, sdr, blurred, interface, shot;
            // 1. The PQ code values come through an HDR10 target unchanged; an SDR target keeps the bright patch brighter
            const bool hdrDrawn = plain(pl_color_space_hdr10, hdr, kIdentityEffect);
            const bool sdrDrawn = plain(pl_color_space_srgb, sdr, kIdentityEffect);
            // 2. The effect path (the menu's blur): a flat patch keeps its value away from the edge between the patches
            DelosHdrEffect blur = kIdentityEffect;
            blur.blurBox = 8.0f;
            const bool blurDrawn = plain(pl_color_space_hdr10, blurred, blur);
            // 3. The interface: an opaque white overlay over the right quarter (the 1000-nit patch) is SDR white, 203 nits,
            //    PQ 0.5806 (BT.2408); the transparent rest leaves the picture as it is
            std::vector<uint8_t> white(static_cast<size_t>(width) * height * 4, 0);
            for (int y = 0; y < height; ++y)
                for (int x = 3 * width / 4; x < width; ++x) std::fill_n(&white[(static_cast<size_t>(y) * width + x) * 4], 4, uint8_t{255});
            const bool overlaid = compositor->setOverlay(white.data(), width, height, width * 4, false) &&
                plain(pl_color_space_hdr10, interface, kIdentityEffect);
            compositor->setOverlay(nullptr, 0, 0, 0, false);
            // 4. The screenshot's source: the picture in PQ code values at its own size
            int shotWidth = 0;
            int shotHeight = 0;
            image.crop = full;
            const bool shotTaken = compositor->capturePq(image, shot, shotWidth, shotHeight);
            const int y = height / 2;
            char text[768];
            const auto hl = hdrDrawn ? pixelAt(hdr, width, width / 4, y) : std::array<float, 3>{};
            const auto hr = hdrDrawn ? pixelAt(hdr, width, 3 * width / 4, y) : std::array<float, 3>{};
            const auto sl = sdrDrawn ? pixelAt(sdr, width, width / 4, y) : std::array<float, 3>{};
            const auto sr = sdrDrawn ? pixelAt(sdr, width, 3 * width / 4, y) : std::array<float, 3>{};
            const auto bl = blurDrawn ? pixelAt(blurred, width, width / 4, y) : std::array<float, 3>{};
            const auto ui = overlaid ? pixelAt(interface, width, 7 * width / 8, y) : std::array<float, 3>{};
            const auto under = overlaid ? pixelAt(interface, width, 5 * width / 8, y) : std::array<float, 3>{};
            const auto sh = shotTaken ? pixelAt(shot, shotWidth, 3 * shotWidth / 4, shotHeight / 2) : std::array<float, 3>{};
            std::snprintf(text, sizeof(text),
                "device=%s format=%s dmabuf=%s stream=%s peak=%.0f hdr10=%.3f|%.3f srgb=%.3f|%.3f blurred=%.3f interfaceWhite=%.4f "
                "besideInterface=%.3f capture=%dx%d:%.3f",
                deviceName(instance, vulkan->phys_device).c_str(), av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format)),
                (gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0 ? "yes" : "no", transferName(image.color.transfer),
                image.color.hdr.max_luma, hl[1], hr[1], sl[1], sr[1], bl[1], ui[1], under[1], shotWidth, shotHeight, sh[1]);
            line = text;
            const bool ok = hdrDrawn && sdrDrawn && blurDrawn && overlaid && shotTaken &&
                near(hl, kSmokeGreyPq) && near(hr, kSmokeBrightPq) && sr[1] > sl[1] && sl[1] > 0.1f &&
                near(bl, kSmokeGreyPq) && near(ui, kSmokeSdrWhitePq, 0.01f) && near(under, kSmokeBrightPq) &&
                shotWidth == width && shotHeight == height && near(sh, kSmokeBrightPq);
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
