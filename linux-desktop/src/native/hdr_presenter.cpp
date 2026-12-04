// SPDX-License-Identifier: GPL-3.0-or-later
// The HDR presenter (DELOS-STREAM/DELOS-linux#7): a stream window of its own whose Vulkan swapchain libplacebo draws the decoded
// frames into, in the display's HDR10 colour space where the window's surface offers it. The device choice, the swapchain, the
// frame mapping (pl_map_avframe_ex), the HDR metadata and the pacing are ported from Moonlight Qt's Vulkan renderer
// (app/streaming/video/ffmpeg-renderers/plvk.cpp, GPL-3.0, Cameron Gutman and the Moonlight contributors).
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
#include <libplacebo/log.h>
#include <libplacebo/renderer.h>
#include <libplacebo/vulkan.h>

#include <SDL.h>
#include <SDL_vulkan.h>
#include <dlfcn.h>
#include <strings.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <atomic>
#include <chrono>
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
 * DELOS (Lee's EGL window, the graphics probe) keeps its own choice: the hint is put back once video runs.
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

/**
 * A Vulkan instance, a window's surface, the device that draws into it (libplacebo's) and, for the stream, its swapchain and renderer.
 * The device choice is plvk.cpp's chooseVulkanDevice/tryInitializeDevice: the first device (device-selection layers put the user's
 * choice there), then integrated, discrete and any other GPU, each first with HDR10 required and, failing all, without it.
 */
struct VulkanWindow {
    pl_log log = nullptr;
    pl_vk_inst instance = nullptr;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    pl_vulkan vulkan = nullptr;
    pl_swapchain swapchain = nullptr;
    pl_renderer renderer = nullptr;
    bool hdr10 = false;
    std::string deviceName;
    std::string colourSpaces;

    PFN_vkDestroySurfaceKHR destroySurface = nullptr;
    PFN_vkEnumeratePhysicalDevices enumerateDevices = nullptr;
    PFN_vkGetPhysicalDeviceProperties deviceProperties = nullptr;
    PFN_vkGetPhysicalDeviceQueueFamilyProperties queueFamilies = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceSupportKHR surfaceSupport = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceFormatsKHR surfaceFormats = nullptr;

    bool open(SDL_Window* window, bool presenting, std::string& error) {
        log = createLog();
        unsigned int count = 0;
        if (!SDL_Vulkan_GetInstanceExtensions(window, &count, nullptr)) { error = std::string("instance extensions: ") + SDL_GetError(); return false; }
        std::vector<const char*> extensions(count);
        if (!SDL_Vulkan_GetInstanceExtensions(window, &count, extensions.data())) { error = std::string("instance extensions: ") + SDL_GetError(); return false; }
        pl_vk_inst_params instanceParams = pl_vk_inst_default_params;
        instanceParams.debug = std::getenv("DELOS_HDR_VULKAN_DEBUG") != nullptr;
        instanceParams.get_proc_addr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(SDL_Vulkan_GetVkGetInstanceProcAddr());
        instanceParams.extensions = extensions.data();
        instanceParams.num_extensions = static_cast<int>(extensions.size());
        instance = pl_vk_inst_create(log, &instanceParams);
        if (instance == nullptr) { error = "no Vulkan instance"; return false; }
        if (!loadFunctions()) { error = "Vulkan functions missing"; return false; }
        if (!SDL_Vulkan_CreateSurface(window, instance->instance, &surface)) { error = std::string("surface: ") + SDL_GetError(); return false; }
        if (!chooseDevice(true) && !chooseDevice(false)) { error = "no Vulkan device presents to this window"; return false; }
        if (!presenting) return true;
        pl_vulkan_swapchain_params swapchainParams{};
        swapchainParams.surface = surface;
        // FIFO: the display's refresh paces the stream (plvk.cpp with V-Sync on); one queued image keeps the latency at a frame
        swapchainParams.present_mode = VK_PRESENT_MODE_FIFO_KHR;
        swapchainParams.swapchain_depth = 1;
        // Some drivers do not dither 10-bit SDR output correctly (plvk.cpp)
        swapchainParams.disable_10bit_sdr = true;
        swapchain = pl_vulkan_create_swapchain(vulkan, &swapchainParams);
        if (swapchain == nullptr) { error = "no swapchain"; return false; }
        renderer = pl_renderer_create(log, vulkan->gpu);
        if (renderer == nullptr) { error = "no renderer"; return false; }
        return true;
    }

    void close() {
        if (renderer != nullptr) pl_renderer_destroy(&renderer);
        if (swapchain != nullptr) pl_swapchain_destroy(&swapchain);
        if (vulkan != nullptr) pl_vulkan_destroy(&vulkan);
        if (surface != VK_NULL_HANDLE && destroySurface != nullptr) destroySurface(instance->instance, surface, nullptr);
        surface = VK_NULL_HANDLE;
        if (instance != nullptr) pl_vk_inst_destroy(&instance);
        if (log != nullptr) pl_log_destroy(&log);
    }

    /** Whether the device imports dma-bufs as textures: VA-API frames reach it without a copy. */
    bool importsDmaBuf() const { return vulkan != nullptr && (vulkan->gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0; }

private:
    bool loadFunctions() {
        const auto load = [this](const char* name) { return instance->get_proc_addr(instance->instance, name); };
        destroySurface = reinterpret_cast<PFN_vkDestroySurfaceKHR>(load("vkDestroySurfaceKHR"));
        enumerateDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(load("vkEnumeratePhysicalDevices"));
        deviceProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(load("vkGetPhysicalDeviceProperties"));
        queueFamilies = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(load("vkGetPhysicalDeviceQueueFamilyProperties"));
        surfaceSupport = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceSupportKHR>(load("vkGetPhysicalDeviceSurfaceSupportKHR"));
        surfaceFormats = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceFormatsKHR>(load("vkGetPhysicalDeviceSurfaceFormatsKHR"));
        return destroySurface && enumerateDevices && deviceProperties && queueFamilies && surfaceSupport && surfaceFormats;
    }

    bool presents(VkPhysicalDevice device) const {
        uint32_t count = 0;
        queueFamilies(device, &count, nullptr);
        for (uint32_t family = 0; family < count; ++family) {
            VkBool32 supported = VK_FALSE;
            if (surfaceSupport(device, family, surface, &supported) == VK_SUCCESS && supported == VK_TRUE) return true;
        }
        return false;
    }

    std::vector<VkSurfaceFormatKHR> formatsOf(VkPhysicalDevice device) const {
        uint32_t count = 0;
        surfaceFormats(device, surface, &count, nullptr);
        std::vector<VkSurfaceFormatKHR> formats(count);
        if (count > 0) surfaceFormats(device, surface, &count, formats.data());
        formats.resize(count);
        return formats;
    }

    bool tryDevice(VkPhysicalDevice device, const VkPhysicalDeviceProperties& properties, bool hdrRequired) {
        if (properties.apiVersion < PL_VK_MIN_VERSION || !presents(device)) return false;
        const auto formats = formatsOf(device);
        const bool hasHdr10 = std::any_of(formats.begin(), formats.end(),
            [](const VkSurfaceFormatKHR& format) { return format.colorSpace == VK_COLOR_SPACE_HDR10_ST2084_EXT; });
        if (hdrRequired && !hasHdr10) return false;
        // A software rasterizer cannot keep up with a stream (plvk.cpp: PLVK_ALLOW_SOFTWARE)
        if (properties.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU && std::getenv("DELOS_HDR_ALLOW_SOFTWARE") == nullptr) return false;
        pl_vulkan_params params = pl_vulkan_default_params;
        params.instance = instance->instance;
        params.get_proc_addr = instance->get_proc_addr;
        params.surface = surface;
        params.device = device;
        vulkan = pl_vulkan_create(log, &params);
        if (vulkan == nullptr) return false;
        hdr10 = hasHdr10;
        deviceName = properties.deviceName;
        std::set<std::string> names;
        for (const auto& format : formats) {
            const char* name = colourSpaceName(format.colorSpace);
            names.insert(name != nullptr ? name : std::to_string(static_cast<int>(format.colorSpace)));
        }
        colourSpaces.clear();
        for (const auto& name : names) colourSpaces += (colourSpaces.empty() ? "" : ",") + name;
        return true;
    }

    bool chooseDevice(bool hdrRequired) {
        uint32_t count = 0;
        enumerateDevices(instance->instance, &count, nullptr);
        std::vector<VkPhysicalDevice> devices(count);
        if (count > 0) enumerateDevices(instance->instance, &count, devices.data());
        std::vector<VkPhysicalDeviceProperties> properties(count);
        for (uint32_t i = 0; i < count; ++i) deviceProperties(devices[i], &properties[i]);
        std::vector<bool> tried(count, false);
        const auto attempt = [&](uint32_t i) { tried[i] = true; return tryDevice(devices[i], properties[i], hdrRequired); };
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

/** The one stream window. */
class Presenter {
public:
    bool start(int width, int height, int fps, int scaleMode) {
        std::unique_lock<std::mutex> lock(mutex);
        if (thread.joinable()) return false;
        stopRequested = false;
        wantedVisible = false;
        relativeWanted = false;
        cursorWanted = false;
        state = State::STARTING;
        for (auto& counter : counters) counter.store(0);
        this->scaleMode = scaleMode;
        this->fps = std::max(fps, 1);
        thread = std::thread(&Presenter::run, this, std::max(width, 64), std::max(height, 64));
        changed.wait_for(lock, std::chrono::seconds(5), [this] { return state != State::STARTING; });
        if (state == State::RUNNING) return true;
        stopRequested = true;
        changed.notify_all();
        lock.unlock();
        thread.join();
        return false;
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
            // A frame replaced while the window is hidden (the loader, the menu) was never meant to be shown
            if (shown.load(std::memory_order_relaxed)) counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
        }
        return true;
    }

    void setVisible(bool visible) {
        { std::lock_guard<std::mutex> lock(mutex); wantedVisible = visible; }
        changed.notify_all();
    }

    void setPointer(bool relative, bool cursor) {
        std::lock_guard<std::mutex> lock(mutex);
        relativeWanted = relative;
        cursorWanted = cursor;
    }

    int waitInput(int32_t* events, int capacity, int timeoutMs) {
        std::unique_lock<std::mutex> lock(inputMutex);
        if (!inputOpen) return -1;
        inputArrived.wait_for(lock, std::chrono::milliseconds(std::max(timeoutMs, 0)), [this] { return !input.empty() || !inputOpen; });
        if (!inputOpen) return -1;
        int written = 0;
        while (!input.empty() && (written + 1) * DELOS_HDR_INPUT_FIELDS <= capacity) {
            std::copy(input.front().begin(), input.front().end(), events + written * DELOS_HDR_INPUT_FIELDS);
            input.pop_front();
            ++written;
        }
        return written;
    }

    void stats(uint64_t* values, int count) const {
        for (int i = 0; i < std::min(count, static_cast<int>(DELOS_HDR_STAT_COUNT)); ++i) values[i] = counters[i].load(std::memory_order_relaxed);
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

    /** Pushes the stream window's keyboard, mouse and window events; runs on whichever thread pumps SDL's events. */
    static int watchEvents(void* self, SDL_Event* event) {
        static_cast<Presenter*>(self)->onEvent(*event);
        return 0;
    }

private:
    enum class State { STOPPED, STARTING, RUNNING, FAILED };
    using InputEvent = std::array<int32_t, DELOS_HDR_INPUT_FIELDS>;

    std::mutex mutex;
    std::condition_variable changed;
    std::thread thread;
    State state = State::STOPPED;
    bool stopRequested = false;
    bool wantedVisible = false;
    bool relativeWanted = false;
    bool cursorWanted = false;
    AVFrame* pending = nullptr;
    uint64_t pendingAt = 0;
    int scaleMode = 0;
    int fps = 60;
    std::atomic<uint64_t> counters[DELOS_HDR_STAT_COUNT]{};
    /** The window is on screen (the presenter's thread sets it). */
    std::atomic<bool> shown{false};

    std::mutex inputMutex;
    std::condition_variable inputArrived;
    std::deque<InputEvent> input;
    bool inputOpen = false;
    std::atomic<uint32_t> windowId{0};
    std::atomic<int> windowWidth{0};
    std::atomic<int> windowHeight{0};

    void push(InputEvent event) {
        {
            std::lock_guard<std::mutex> lock(inputMutex);
            if (!inputOpen) return;
            // A stalled reader must not grow the queue without end: the oldest events go (motion is the bulk of them)
            if (input.size() >= kInputLimit) input.pop_front();
            input.push_back(event);
        }
        inputArrived.notify_all();
    }

    void onEvent(const SDL_Event& event) {
        const uint32_t ours = windowId.load(std::memory_order_acquire);
        if (ours == 0) return;
        switch (event.type) {
            case SDL_KEYDOWN:
            case SDL_KEYUP:
                if (event.key.windowID != ours) return;
                push({DELOS_HDR_INPUT_KEY, static_cast<int32_t>(event.key.keysym.scancode), static_cast<int32_t>(event.key.keysym.sym),
                      event.type == SDL_KEYDOWN ? 1 : 0, event.key.repeat != 0 ? 1 : 0, static_cast<int32_t>(event.key.keysym.mod), 0});
                return;
            case SDL_MOUSEMOTION:
                if (event.motion.windowID != ours) return;
                push({DELOS_HDR_INPUT_MOTION, event.motion.x, event.motion.y, event.motion.xrel, event.motion.yrel,
                      windowWidth.load(std::memory_order_relaxed), windowHeight.load(std::memory_order_relaxed)});
                return;
            case SDL_MOUSEBUTTONDOWN:
            case SDL_MOUSEBUTTONUP:
                if (event.button.windowID != ours) return;
                push({DELOS_HDR_INPUT_BUTTON, event.button.button, event.type == SDL_MOUSEBUTTONDOWN ? 1 : 0, 0, 0, 0, 0});
                return;
            case SDL_MOUSEWHEEL: {
                if (event.wheel.windowID != ours) return;
                const float flip = event.wheel.direction == SDL_MOUSEWHEEL_FLIPPED ? -1.0f : 1.0f;
                push({DELOS_HDR_INPUT_WHEEL, static_cast<int32_t>(event.wheel.preciseY * flip * 120.0f),
                      static_cast<int32_t>(event.wheel.preciseX * flip * 120.0f), 0, 0, 0, 0});
                return;
            }
            case SDL_WINDOWEVENT:
                if (event.window.windowID != ours) return;
                if (event.window.event == SDL_WINDOWEVENT_FOCUS_GAINED || event.window.event == SDL_WINDOWEVENT_FOCUS_LOST)
                    push({DELOS_HDR_INPUT_FOCUS, event.window.event == SDL_WINDOWEVENT_FOCUS_GAINED ? 1 : 0, 0, 0, 0, 0, 0});
                else if (event.window.event == SDL_WINDOWEVENT_CLOSE) push({DELOS_HDR_INPUT_CLOSE, 0, 0, 0, 0, 0, 0});
                return;
            default:
                return;
        }
    }

    void finish(State result) {
        std::lock_guard<std::mutex> lock(mutex);
        state = result;
        if (pending != nullptr) av_frame_free(&pending);
        changed.notify_all();
    }

    void run(int width, int height) {
        std::string driver;
        std::string error;
        if (!startVideo(driver, error)) {
            logLine("stream window unavailable: SDL video: %s", error.c_str());
            finish(State::FAILED);
            return;
        }
        // The controllers keep reaching the stream and its menu while another window (the DELOS window with the menu) has the focus
        SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");
        // A full-screen stream window that loses the focus (the menu) stays as it is (Moonlight Qt sets the same)
        SDL_SetHint(SDL_HINT_VIDEO_MINIMIZE_ON_FOCUS_LOSS, "0");
        SDL_Window* window = SDL_CreateWindow("DELOS", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, width, height,
            SDL_WINDOW_VULKAN | SDL_WINDOW_HIDDEN | SDL_WINDOW_FULLSCREEN_DESKTOP | SDL_WINDOW_ALLOW_HIGHDPI);
        VulkanWindow target;
        if (window == nullptr || !target.open(window, true, error)) {
            logLine("stream window unavailable: %s", window == nullptr ? SDL_GetError() : error.c_str());
            target.close();
            if (window != nullptr) SDL_DestroyWindow(window);
            SDL_QuitSubSystem(SDL_INIT_VIDEO);
            finish(State::FAILED);
            return;
        }
        logLine("stream window: driver=%s device=%s hdr10=%s dmabuf=%s colourSpaces=%s gamescopeWsi=%s", driver.c_str(),
            target.deviceName.c_str(), target.hdr10 ? "yes" : "no", target.importsDmaBuf() ? "yes" : "no", target.colourSpaces.c_str(),
            std::getenv("ENABLE_GAMESCOPE_WSI") != nullptr ? std::getenv("ENABLE_GAMESCOPE_WSI") : "unset");
        { std::lock_guard<std::mutex> lock(inputMutex); input.clear(); inputOpen = true; }
        windowId.store(SDL_GetWindowID(window), std::memory_order_release);
        SDL_AddEventWatch(&Presenter::watchEvents, this);
        { std::lock_guard<std::mutex> lock(mutex); state = State::RUNNING; }
        changed.notify_all();

        present(window, target);

        SDL_DelEventWatch(&Presenter::watchEvents, this);
        windowId.store(0, std::memory_order_release);
        { std::lock_guard<std::mutex> lock(inputMutex); inputOpen = false; input.clear(); }
        inputArrived.notify_all();
        if (SDL_GetRelativeMouseMode()) SDL_SetRelativeMouseMode(SDL_FALSE);
        target.close();
        SDL_DestroyWindow(window);
        SDL_QuitSubSystem(SDL_INIT_VIDEO);
        finish(State::STOPPED);
        logLine("stream window closed");
    }

    /** The presenter's loop: newest frame wins, drawn once the swapchain can take it (plvk.cpp's waitToRender and renderFrame). */
    void present(SDL_Window* window, VulkanWindow& target) {
        pl_tex textures[4]{};
        pl_color_space lastColour{};
        pl_color_transfer lastSwapchainTransfer = PL_COLOR_TRC_UNKNOWN;
        bool visible = false;
        bool relative = false;
        bool cursor = true;
        // Someone else's thread pumps SDL's events in DELOS (the controllers'); a lone presenter (the smoke) pumps them itself
        const bool pumpsEvents = SDL_WasInit(SDL_INIT_GAMECONTROLLER) == 0;
        auto reportAt = Clock::now() + std::chrono::seconds(5);
        uint64_t reportedPresented = 0;
        for (;;) {
            bool wantVisible = false;
            bool wantRelative = false;
            bool wantCursor = false;
            {
                std::lock_guard<std::mutex> lock(mutex);
                if (stopRequested) break;
                wantVisible = wantedVisible;
                wantRelative = relativeWanted;
                wantCursor = cursorWanted;
            }
            if (wantVisible != visible) {
                visible = wantVisible;
                shown.store(visible, std::memory_order_relaxed);
                if (visible) { SDL_ShowWindow(window); SDL_RaiseWindow(window); } else SDL_HideWindow(window);
                logLine("stream window %s", visible ? "shown" : "hidden");
            }
            const bool pointerRelative = wantRelative && visible;
            if (pointerRelative != relative) {
                relative = pointerRelative;
                SDL_SetRelativeMouseMode(relative ? SDL_TRUE : SDL_FALSE);
            }
            if ((wantCursor && !relative) != cursor) {
                cursor = wantCursor && !relative;
                SDL_ShowCursor(cursor ? SDL_ENABLE : SDL_DISABLE);
            }
            int pointsWidth = 0;
            int pointsHeight = 0;
            SDL_GetWindowSize(window, &pointsWidth, &pointsHeight);
            windowWidth.store(pointsWidth, std::memory_order_relaxed);
            windowHeight.store(pointsHeight, std::memory_order_relaxed);
            if (pumpsEvents) SDL_PumpEvents();
            if (Clock::now() >= reportAt) {
                report(reportedPresented, lastColour, lastSwapchainTransfer);
                reportAt = Clock::now() + std::chrono::seconds(5);
            }
            if (!visible) {
                // A hidden window is not presented to: its frames are let go (a Wayland compositor would hold a hidden surface's
                // presents back for good)
                std::unique_lock<std::mutex> lock(mutex);
                changed.wait_for(lock, std::chrono::milliseconds(50), [this] { return stopRequested || wantedVisible || pending != nullptr; });
                if (pending != nullptr && !wantedVisible) av_frame_free(&pending);
                continue;
            }
            // Waits for the queued present: a frame picked after it reaches the screen with the least delay (plvk.cpp)
            pl_swapchain_swap_buffers(target.swapchain);
            int drawableWidth = 0;
            int drawableHeight = 0;
            SDL_Vulkan_GetDrawableSize(window, &drawableWidth, &drawableHeight);
            if (!pl_swapchain_resize(target.swapchain, &drawableWidth, &drawableHeight)) {
                // The window is occluded or being set up: try again shortly
                std::this_thread::sleep_for(std::chrono::milliseconds(10));
                continue;
            }
            AVFrame* frame = nullptr;
            uint64_t handedAt = 0;
            {
                std::unique_lock<std::mutex> lock(mutex);
                changed.wait_for(lock, std::chrono::milliseconds(100),
                    [this, visible] { return stopRequested || pending != nullptr || wantedVisible != visible; });
                frame = pending;
                handedAt = pendingAt;
                pending = nullptr;
            }
            if (frame == nullptr) continue;
            const uint64_t started = nowNanos();
            pl_swapchain_frame swapchainFrame{};
            if (!pl_swapchain_start_frame(target.swapchain, &swapchainFrame)) {
                av_frame_free(&frame);
                counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                continue;
            }
            pl_frame image{};
            pl_frame output{};
            pl_frame_from_swapchain(&output, &swapchainFrame);
            const bool mapped = mapFrame(target.vulkan->gpu, frame, textures, image);
            if (mapped) {
                // The swapchain follows the stream's colour: the host switching HDR on or off mid-stream changes it (plvk.cpp)
                if (!pl_color_space_equal(&image.color, &lastColour)) {
                    lastColour = image.color;
                    pl_swapchain_colorspace_hint(target.swapchain, &image.color);
                    logLine("stream colour: transfer=%s peak=%.0f nits%s", transferName(image.color.transfer), image.color.hdr.max_luma,
                        av_frame_get_side_data(frame, AV_FRAME_DATA_MASTERING_DISPLAY_METADATA) != nullptr ? " (mastering metadata)" : "");
                }
                if (swapchainFrame.color_space.transfer != lastSwapchainTransfer) {
                    lastSwapchainTransfer = swapchainFrame.color_space.transfer;
                    logLine("swapchain colour: transfer=%s", transferName(lastSwapchainTransfer));
                }
                place(image.crop, output.crop, scaleMode);
                if (!pl_render_image(target.renderer, &image, &output, &pl_render_fast_params)) logLine("pl_render_image failed");
            } else {
                // Nothing to show: the image is cleared, and the swapchain image still goes back
                pl_render_image(target.renderer, nullptr, &output, &pl_render_fast_params);
            }
            const bool submitted = pl_swapchain_submit_frame(target.swapchain);
            // pl_unmap_avframe clears the frame: its colour is read first
            const bool pq = mapped && image.color.transfer == PL_COLOR_TRC_PQ;
            if (mapped) pl_unmap_avframe(target.vulkan->gpu, &image);
            av_frame_free(&frame);
            if (!submitted) logLine("pl_swapchain_submit_frame failed");
            if (!mapped || !submitted) {
                counters[DELOS_HDR_STAT_DROPPED].fetch_add(1, std::memory_order_relaxed);
                if (!mapped) logLine("a decoded frame could not be mapped (pl_map_avframe_ex)");
                continue;
            }
            counters[DELOS_HDR_STAT_PRESENTED].fetch_add(1, std::memory_order_relaxed);
            if (pq) counters[DELOS_HDR_STAT_HDR_FRAMES].fetch_add(1, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_WAIT_NANOS].fetch_add(started > handedAt ? started - handedAt : 0, std::memory_order_relaxed);
            counters[DELOS_HDR_STAT_RENDER_NANOS].fetch_add(nowNanos() - started, std::memory_order_relaxed);
        }
        for (pl_tex& texture : textures) pl_tex_destroy(target.vulkan->gpu, &texture);
        report(reportedPresented, lastColour, lastSwapchainTransfer);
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

    static constexpr size_t kInputLimit = 1024;
};

Presenter presenter;
std::mutex probeMutex;

int probe(char* report, int capacity) {
    std::lock_guard<std::mutex> guard(probeMutex);
    std::string line;
    int result = DELOS_HDR_PROBE_UNAVAILABLE;
    if (presenter.running()) {
        line = "busy: the stream window is open";
    } else {
        std::string driver;
        std::string error;
        if (!startVideo(driver, error)) {
            line = "sdl-video=" + error;
        } else {
            SDL_Window* window = SDL_CreateWindow("DELOS HDR probe", SDL_WINDOWPOS_UNDEFINED, SDL_WINDOWPOS_UNDEFINED, 64, 64,
                SDL_WINDOW_VULKAN | SDL_WINDOW_HIDDEN);
            VulkanWindow target;
            if (window == nullptr) {
                line = "driver=" + driver + " window=" + SDL_GetError();
            } else if (!target.open(window, false, error)) {
                line = "driver=" + driver + " vulkan=" + error;
            } else {
                const bool dmabuf = target.importsDmaBuf();
                result = target.hdr10 && dmabuf ? DELOS_HDR_PROBE_HDR10 : DELOS_HDR_PROBE_SDR;
                line = "driver=" + driver + " device=" + target.deviceName + " hdr10=" + (target.hdr10 ? "yes" : "no") +
                    " dmabuf=" + (dmabuf ? "yes" : "no") + " colourSpaces=" + target.colourSpaces;
            }
            target.close();
            if (window != nullptr) SDL_DestroyWindow(window);
            SDL_QuitSubSystem(SDL_INIT_VIDEO);
        }
        const char* wsi = std::getenv("ENABLE_GAMESCOPE_WSI");
        line += std::string(" gamescopeWsi=") + (wsi != nullptr ? wsi : "unset");
    }
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}

const DelosHdrApi api = {
    DELOS_HDR_API_VERSION,
    probe,
    [](int width, int height, int fps, int scaleMode) { return presenter.start(width, height, fps, scaleMode); },
    [](const AVFrame* frame, const DelosHdrMetadata* metadata) { return presenter.submit(frame, metadata); },
    [](bool visible) { presenter.setVisible(visible); },
    [](bool relative, bool cursor) { presenter.setPointer(relative, cursor); },
    [](int32_t* events, int capacity, int timeoutMs) { return presenter.waitInput(events, capacity, timeoutMs); },
    [](uint64_t* values, int count) { presenter.stats(values, count); },
    [] { presenter.stop(); },
};

std::string deviceName(pl_vk_inst instance, VkPhysicalDevice device) {
    auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(instance->get_proc_addr(instance->instance, "vkGetPhysicalDeviceProperties"));
    if (properties == nullptr) return "unknown";
    VkPhysicalDeviceProperties values{};
    properties(device, &values);
    return values.deviceName;
}

/** The test picture's two patches as RGB in 0..1, read back from a 16-bit texture rendered in [colour]. */
bool renderOffscreen(pl_gpu gpu, pl_renderer renderer, const pl_frame& image, const pl_color_space& colour, float left[3], float right[3]) {
    pl_fmt format = pl_find_named_fmt(gpu, "rgba16");
    if (format == nullptr || !(format->caps & PL_FMT_CAP_RENDERABLE)) return false;
    const int width = static_cast<int>(image.crop.x1 - image.crop.x0);
    const int height = static_cast<int>(image.crop.y1 - image.crop.y0);
    pl_tex_params params{};
    params.w = width;
    params.h = height;
    params.format = format;
    params.renderable = true;
    params.host_readable = true;
    pl_tex texture = pl_tex_create(gpu, &params);
    if (texture == nullptr) return false;
    pl_frame output{};
    output.num_planes = 1;
    output.planes[0].texture = texture;
    output.planes[0].components = 4;
    for (int i = 0; i < 4; ++i) output.planes[0].component_mapping[i] = i;
    output.repr = pl_color_repr_rgb;
    output.color = colour;
    output.crop = {0, 0, static_cast<float>(width), static_cast<float>(height)};
    std::vector<uint16_t> pixels(static_cast<size_t>(width) * height * 4);
    bool ok = pl_render_image(renderer, &image, &output, &pl_render_fast_params);
    if (ok) {
        pl_tex_transfer_params transfer{};
        transfer.tex = texture;
        transfer.ptr = pixels.data();
        ok = pl_tex_download(gpu, &transfer);
    }
    pl_tex_destroy(gpu, &texture);
    if (!ok) return false;
    const auto sample = [&](int x, float out[3]) {
        const size_t at = (static_cast<size_t>(height / 2) * width + x) * 4;
        for (int c = 0; c < 3; ++c) out[c] = pixels[at + c] / 65535.0f;
    };
    sample(width / 4, left);
    sample(3 * width / 4, right);
    return true;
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
    pl_renderer renderer = nullptr;
    pl_tex textures[4]{};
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
        renderer = pl_renderer_create(log, vulkan->gpu);
        copy = av_frame_clone(frame);
        if (copy != nullptr && metadata != nullptr) attachMetadata(copy, *metadata);
        pl_frame image{};
        if (renderer == nullptr || copy == nullptr || !mapFrame(vulkan->gpu, copy, textures, image)) {
            line = std::string("map failed for ") + av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format));
            result = -1;
        } else {
            float hdrLeft[3], hdrRight[3], sdrLeft[3], sdrRight[3];
            const bool hdr = renderOffscreen(vulkan->gpu, renderer, image, pl_color_space_hdr10, hdrLeft, hdrRight);
            const bool sdr = renderOffscreen(vulkan->gpu, renderer, image, pl_color_space_srgb, sdrLeft, sdrRight);
            char text[512];
            std::snprintf(text, sizeof(text),
                "device=%s format=%s dmabuf=%s stream=%s peak=%.0f hdr10=%.3f,%.3f,%.3f|%.3f,%.3f,%.3f srgb=%.3f,%.3f,%.3f|%.3f,%.3f,%.3f",
                deviceName(instance, vulkan->phys_device).c_str(), av_get_pix_fmt_name(static_cast<AVPixelFormat>(frame->format)),
                (vulkan->gpu->import_caps.tex & PL_HANDLE_DMA_BUF) != 0 ? "yes" : "no", transferName(image.color.transfer),
                image.color.hdr.max_luma, hdrLeft[0], hdrLeft[1], hdrLeft[2], hdrRight[0], hdrRight[1], hdrRight[2],
                sdrLeft[0], sdrLeft[1], sdrLeft[2], sdrRight[0], sdrRight[1], sdrRight[2]);
            line = text;
            if (hdr && sdr) {
                // The PQ code values must come through an HDR10 target unchanged, and the SDR target must keep the bright patch brighter
                const auto near = [](const float rgb[3], float expected) {
                    return std::all_of(rgb, rgb + 3, [expected](float value) { return std::fabs(value - expected) < 0.02f; });
                };
                result = near(hdrLeft, kSmokeGreyPq) && near(hdrRight, kSmokeBrightPq) && sdrRight[1] > sdrLeft[1] && sdrLeft[1] > 0.1f ? 1 : -1;
            } else {
                line += " render=failed";
                result = -1;
            }
            pl_unmap_avframe(vulkan->gpu, &image);
        }
        for (pl_tex& texture : textures) pl_tex_destroy(vulkan->gpu, &texture);
    }
    if (copy != nullptr) av_frame_free(&copy);
    if (renderer != nullptr) pl_renderer_destroy(&renderer);
    if (vulkan != nullptr) pl_vulkan_destroy(&vulkan);
    if (instance != nullptr) pl_vk_inst_destroy(&instance);
    pl_log_destroy(&log);
    if (loader != nullptr) dlclose(loader);
    if (report != nullptr && capacity > 0) std::snprintf(report, static_cast<size_t>(capacity), "%s", line.c_str());
    return result;
}
