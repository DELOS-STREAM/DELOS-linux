// SPDX-License-Identifier: GPL-3.0-or-later
// PyroWave on DELOS for Linux (pyrowave_video.h). The Vulkan set-up, the feature probe, the decode recording and the colour
// conversion follow Android's renderer (app/src/main/jni/pyrowave-renderer/pyrowave_renderer.cpp); the frame parsing is the same
// pyrowaveframing.cpp. What differs is the output: Android presents into a swapchain on its Surface, DELOS for Linux hands RGBA8
// images to the window's GL (video_gl_frames.cpp), or 4:2:0 planes to the CPU path.
//
// Vulkan is loaded at run time (libvulkan.so.1), as on Android, so a computer without a Vulkan loader loses PyroWave and nothing else.
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>

#include <pyrowave/pyrowave.h>

#include "pyrowave_video.h"
#include "video_gl_frames.h"

// Android's SPIR-V (shaders/fullscreen.vert, shaders/planar_csc.frag); only those two are used here
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-variable"
#include "shaders_spv.h"
#pragma GCC diagnostic pop

#include "Limelight.h"

#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <iterator>
#include <memory>
#include <mutex>
#include <vector>

namespace {
constexpr uint64_t FENCE_TIMEOUT_NS = 2'000'000'000;
constexpr int kProbeSlot = DelosPyroWave::kSlots;

// Push constants of planar_csc.frag (Android: CscParams)
struct CscParams {
    int32_t fullRange;
    // 0 = BT.601, 1 = BT.709, 2 = BT.2020
    int32_t matrix;
    int32_t sixteenBit;
};

#define VK_GLOBAL_FUNCTIONS(X) \
    X(CreateInstance) \
    X(EnumerateInstanceVersion)

#define VK_INSTANCE_FUNCTIONS(X) \
    X(DestroyInstance) \
    X(EnumeratePhysicalDevices) \
    X(GetPhysicalDeviceProperties) \
    X(GetPhysicalDeviceProperties2) \
    X(GetPhysicalDeviceFeatures2) \
    X(GetPhysicalDeviceQueueFamilyProperties) \
    X(GetPhysicalDeviceMemoryProperties) \
    X(EnumerateDeviceExtensionProperties) \
    X(CreateDevice) \
    X(GetDeviceProcAddr)

#define VK_DEVICE_FUNCTIONS(X) \
    X(DestroyDevice) \
    X(GetDeviceQueue) \
    X(DeviceWaitIdle) \
    X(CreateImage) \
    X(DestroyImage) \
    X(GetImageMemoryRequirements) \
    X(AllocateMemory) \
    X(FreeMemory) \
    X(BindImageMemory) \
    X(CreateImageView) \
    X(DestroyImageView) \
    X(CreateSampler) \
    X(DestroySampler) \
    X(CreateDescriptorSetLayout) \
    X(DestroyDescriptorSetLayout) \
    X(CreatePipelineLayout) \
    X(DestroyPipelineLayout) \
    X(CreateDescriptorPool) \
    X(DestroyDescriptorPool) \
    X(AllocateDescriptorSets) \
    X(UpdateDescriptorSets) \
    X(CreateShaderModule) \
    X(DestroyShaderModule) \
    X(CreateRenderPass) \
    X(DestroyRenderPass) \
    X(CreateGraphicsPipelines) \
    X(DestroyPipeline) \
    X(CreateFramebuffer) \
    X(DestroyFramebuffer) \
    X(CreateCommandPool) \
    X(DestroyCommandPool) \
    X(AllocateCommandBuffers) \
    X(BeginCommandBuffer) \
    X(EndCommandBuffer) \
    X(ResetCommandBuffer) \
    X(CmdPipelineBarrier) \
    X(CmdBeginRenderPass) \
    X(CmdEndRenderPass) \
    X(CmdBindPipeline) \
    X(CmdBindDescriptorSets) \
    X(CmdSetViewport) \
    X(CmdSetScissor) \
    X(CmdDraw) \
    X(CmdPushConstants) \
    X(CmdCopyBufferToImage) \
    X(CmdCopyImageToBuffer) \
    X(CreateFence) \
    X(DestroyFence) \
    X(WaitForFences) \
    X(ResetFences) \
    X(QueueSubmit) \
    X(CreateBuffer) \
    X(DestroyBuffer) \
    X(GetBufferMemoryRequirements) \
    X(BindBufferMemory) \
    X(MapMemory) \
    X(UnmapMemory)

struct VulkanLoader {
    void* library = nullptr;
    PFN_vkGetInstanceProcAddr GetInstanceProcAddr = nullptr;
    PFN_vkGetMemoryFdKHR GetMemoryFdKHR = nullptr;
#define X(name) PFN_vk##name name = nullptr;
    VK_GLOBAL_FUNCTIONS(X)
    VK_INSTANCE_FUNCTIONS(X)
    VK_DEVICE_FUNCTIONS(X)
#undef X

    VulkanLoader() = default;
    VulkanLoader(const VulkanLoader&) = delete;
    VulkanLoader& operator=(const VulkanLoader&) = delete;
    ~VulkanLoader() {
        if (library != nullptr) dlclose(library);
    }

    bool loadGlobal() {
        library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
        if (library == nullptr) library = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (library == nullptr) return false;
        GetInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
        if (GetInstanceProcAddr == nullptr) return false;
#define X(name) name = reinterpret_cast<PFN_vk##name>(GetInstanceProcAddr(VK_NULL_HANDLE, "vk" #name));
        VK_GLOBAL_FUNCTIONS(X)
#undef X
        // vkEnumerateInstanceVersion is missing on Vulkan 1.0 loaders, which is fine: 1.0 is not enough.
        return CreateInstance != nullptr && EnumerateInstanceVersion != nullptr;
    }

    bool loadInstance(VkInstance instance) {
        bool ok = true;
#define X(name) name = reinterpret_cast<PFN_vk##name>(GetInstanceProcAddr(instance, "vk" #name)); ok = ok && name != nullptr;
        VK_INSTANCE_FUNCTIONS(X)
#undef X
        return ok;
    }

    bool loadDevice(VkDevice device) {
        bool ok = true;
#define X(name) name = reinterpret_cast<PFN_vk##name>(GetDeviceProcAddr(device, "vk" #name)); ok = ok && name != nullptr;
        VK_DEVICE_FUNCTIONS(X)
#undef X
        GetMemoryFdKHR = reinterpret_cast<PFN_vkGetMemoryFdKHR>(GetDeviceProcAddr(device, "vkGetMemoryFdKHR"));
        return ok;
    }
};

// Features PyroWave's decode kernels use unconditionally; shaderFloat16 is optional (Android: FeatureProbe)
struct FeatureProbe {
    bool ok = false;
    bool float16 = false;
    bool hostQueryReset = false;
    uint32_t apiVersion = 0;
    char name[VK_MAX_PHYSICAL_DEVICE_NAME_SIZE] = {};
};

FeatureProbe probeFeatures(const VulkanLoader& vk, VkPhysicalDevice device) {
    FeatureProbe probe;
    VkPhysicalDeviceProperties props;
    vk.GetPhysicalDeviceProperties(device, &props);
    probe.apiVersion = props.apiVersion;
    std::memcpy(probe.name, props.deviceName, sizeof(probe.name));
    if (props.apiVersion < VK_API_VERSION_1_3) return probe;
    VkPhysicalDeviceVulkan13Features f13 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
    VkPhysicalDeviceVulkan12Features f12 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES};
    f12.pNext = &f13;
    VkPhysicalDeviceFeatures2 f2 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2};
    f2.pNext = &f12;
    vk.GetPhysicalDeviceFeatures2(device, &f2);
    probe.ok = f2.features.shaderInt16 && f12.storageBuffer8BitAccess && f12.timelineSemaphore &&
               f13.subgroupSizeControl && f13.computeFullSubgroups && f13.synchronization2;
    probe.float16 = f12.shaderFloat16;
    probe.hostQueryReset = f12.hostQueryReset;
    return probe;
}

bool apiVersionSupported() {
    uint32_t major = 0, minor = 0, patch = 0;
    pyrowave_get_api_version(&major, &minor, &patch);
    if (major != PYROWAVE_API_VERSION_MAJOR || minor != PYROWAVE_API_VERSION_MINOR) {
        std::fprintf(stderr, "[DELOS PyroWave] runtime %u.%u.%u does not match %u.%u\n", major, minor, patch,
            PYROWAVE_API_VERSION_MAJOR, PYROWAVE_API_VERSION_MINOR);
        return false;
    }
    return true;
}

/** Android: probeAvailable(), against the desktop's loader. */
bool probeAvailable() {
    if (!apiVersionSupported()) return false;
    VulkanLoader vk;
    if (!vk.loadGlobal()) {
        std::fprintf(stderr, "[DELOS PyroWave] no Vulkan loader on this computer\n");
        return false;
    }
    uint32_t loaderVersion = 0;
    vk.EnumerateInstanceVersion(&loaderVersion);
    if (loaderVersion < VK_API_VERSION_1_3) {
        std::fprintf(stderr, "[DELOS PyroWave] the Vulkan loader is older than 1.3\n");
        return false;
    }
    VkApplicationInfo appInfo = {VK_STRUCTURE_TYPE_APPLICATION_INFO};
    appInfo.apiVersion = VK_API_VERSION_1_3;
    VkInstanceCreateInfo instanceInfo = {VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    instanceInfo.pApplicationInfo = &appInfo;
    VkInstance instance = VK_NULL_HANDLE;
    if (vk.CreateInstance(&instanceInfo, nullptr, &instance) != VK_SUCCESS) return false;
    bool capable = false;
    if (vk.loadInstance(instance)) {
        uint32_t count = 0;
        vk.EnumeratePhysicalDevices(instance, &count, nullptr);
        std::vector<VkPhysicalDevice> devices(count);
        vk.EnumeratePhysicalDevices(instance, &count, devices.data());
        for (auto device : devices) {
            const auto probe = probeFeatures(vk, device);
            std::fprintf(stderr, "[DELOS PyroWave] %s (Vulkan %u.%u) PyroWave-capable: %d\n", probe.name,
                VK_API_VERSION_MAJOR(probe.apiVersion), VK_API_VERSION_MINOR(probe.apiVersion), probe.ok);
            capable = capable || probe.ok;
        }
    }
    auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(vk.GetInstanceProcAddr(instance, "vkDestroyInstance"));
    if (destroy != nullptr) destroy(instance, nullptr);
    return capable;
}

struct Target {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFramebuffer framebuffer = VK_NULL_HANDLE;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    uint32_t width = 0;
    uint32_t height = 0;
    VkDeviceSize size = 0;
    int fd = -1;
    bool submitted = false;
};

/** One stream's decoder: its Vulkan device, PyroWave, the planes and the RGBA8 slots. */
class Session {
public:
    Session(uint32_t width, uint32_t height, bool chroma444, int colorSpace, bool fullRange)
        : width(width), height(height), chroma444(chroma444), fullRange(fullRange),
          matrix(colorSpace == COLORSPACE_REC_601 ? 0 : (colorSpace == COLORSPACE_REC_2020 ? 2 : 1)) {}
    Session(const Session&) = delete;
    Session& operator=(const Session&) = delete;
    ~Session() { destroy(); }

    bool create() {
        return createInstance() && createDevice() && createDecoder() && createPlanes() && createCommandPool() &&
               createConversion() && createTargets() && (!exportable || writeProbe());
    }

    std::string description() const {
        return std::string("PyroWave ") + (chroma444 ? "4:4:4" : "4:2:0") + " (Vulkan " + (fragmentPath ? "fragment" : "compute") +
               ", " + deviceName + ")";
    }

    DelosPyroWave::Result push(const uint8_t* data, size_t length, const std::vector<PyroWaveFraming::Segment>& segments,
                               size_t criticalPackets) {
        std::string error;
        const PyroWaveFraming::StreamGeometry geometry = {int(width), int(height), chroma444};
        if (!PyroWaveFraming::parse(data, length, segments, criticalPackets, geometry, parsed, error)) {
            std::fprintf(stderr, "[DELOS PyroWave] dropping a frame: %s\n", error.c_str());
            return DelosPyroWave::Result::Skipped;
        }
        // Independent reconstruction also prevents stale sequence state after dropped frames
        pyrowave_decoder_clear(decoder);
        for (const auto& span : parsed.spans) {
            if (pyrowave_decoder_push_packet(decoder, data + span.offset, span.size) != PYROWAVE_SUCCESS) {
                std::fprintf(stderr, "[DELOS PyroWave] dropping a frame: the decoder rejected a packet\n");
                return DelosPyroWave::Result::Skipped;
            }
        }
        // A partial frame decodes whenever its coarsest wavelet level is intact: every other loss only blurs the area it covered
        const bool ready = parsed.partial ? parsed.coarseLevelIntact && pyrowave_decoder_decode_is_ready(decoder, true)
                                          : pyrowave_decoder_decode_is_ready(decoder, false);
        return ready ? DelosPyroWave::Result::Decoded : DelosPyroWave::Result::Skipped;
    }

    bool decodeToSlot(int preferredSlot, int& slot) {
        if (!exportable) return false;
        slot = preferredSlot >= 0 && preferredSlot < DelosPyroWave::kSlots ? preferredSlot : next;
        next = (slot + 1) % DelosPyroWave::kSlots;
        Target& target = targets[size_t(slot)];
        if (!waitTarget(target)) return false;
        VkCommandBufferBeginInfo begin = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vk.ResetCommandBuffer(target.cmd, 0);
        vk.BeginCommandBuffer(target.cmd, &begin);
        // The planes are written by this frame's decode once the previous frame's conversion has sampled them (same queue)
        planeBarrier(target.cmd, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, decodeWriteStage(), decodeWriteAccess(),
                     planesInitialized ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_UNDEFINED);
        pyrowave_gpu_buffers buffers = {};
        for (int i = 0; i < 3; ++i) {
            auto& view = buffers.planes[i];
            view.image = planes[i].image;
            view.width = planes[i].width;
            view.height = planes[i].height;
            view.image_format = VK_FORMAT_R8_UNORM;
            view.view_format = VK_FORMAT_R8_UNORM;
            view.aspect = VK_IMAGE_ASPECT_COLOR_BIT;
            view.swizzle = VK_COMPONENT_SWIZZLE_IDENTITY;
            view.layout = VK_IMAGE_LAYOUT_GENERAL;
        }
        pyrowave_device_set_command_buffer(pyroDevice, target.cmd);
        const auto decoded = pyrowave_decoder_decode_gpu_buffer(decoder, nullptr, nullptr, &buffers);
        pyrowave_device_set_command_buffer(pyroDevice, VK_NULL_HANDLE);
        if (decoded != PYROWAVE_SUCCESS) {
            std::fprintf(stderr, "[DELOS PyroWave] pyrowave_decoder_decode_gpu_buffer failed: %d\n", decoded);
            vk.EndCommandBuffer(target.cmd);
            return false;
        }
        planesInitialized = true;
        planeBarrier(target.cmd, decodeWriteStage(), decodeWriteAccess(), VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                     VK_ACCESS_SHADER_READ_BIT, VK_IMAGE_LAYOUT_GENERAL);
        recordConversion(target.cmd, target);
        return submit(target);
    }

    bool decodeToPlanes(uint8_t* luma, int lumaRowBytes, uint8_t* cb, uint8_t* cr, int chromaRowBytes) {
        const uint32_t chromaWidth = (width + 1) / 2, chromaHeight = (height + 1) / 2;
        pyrowave_cpu_buffer buffer = {};
        buffer.width = int(width);
        buffer.height = int(height);
        if (!chroma444) {
            buffer.format = PYROWAVE_CPU_BUFFER_FORMAT_YUV420P;
            uint8_t* data[3] = {luma, cb, cr};
            const size_t rows[3] = {size_t(lumaRowBytes), size_t(chromaRowBytes), size_t(chromaRowBytes)};
            const size_t heights[3] = {height, chromaHeight, chromaHeight};
            for (int i = 0; i < 3; ++i) {
                buffer.data[i] = data[i];
                buffer.row_stride_in_bytes[i] = rows[i];
                buffer.plane_size_in_bytes[i] = rows[i] * heights[i];
            }
            return check(pyrowave_decoder_decode_cpu_buffer_synchronous(decoder, &buffer), "CPU decode");
        }
        // 4:4:4: full planes, then the chroma of each 2x2 quad averaged, as the host makes 4:2:0 chroma
        const size_t planeSize = size_t(width) * height;
        cpuPlanes.resize(planeSize * 3);
        buffer.format = PYROWAVE_CPU_BUFFER_FORMAT_YUV444P;
        for (int i = 0; i < 3; ++i) {
            buffer.data[i] = cpuPlanes.data() + planeSize * size_t(i);
            buffer.row_stride_in_bytes[i] = width;
            buffer.plane_size_in_bytes[i] = planeSize;
        }
        if (!check(pyrowave_decoder_decode_cpu_buffer_synchronous(decoder, &buffer), "CPU decode")) return false;
        for (uint32_t y = 0; y < height; ++y) std::memcpy(luma + size_t(y) * size_t(lumaRowBytes), cpuPlanes.data() + size_t(y) * width, width);
        for (int plane = 1; plane < 3; ++plane) {
            const uint8_t* source = cpuPlanes.data() + planeSize * size_t(plane);
            uint8_t* target = plane == 1 ? cb : cr;
            for (uint32_t y = 0; y < chromaHeight; ++y) {
                const uint32_t y0 = y * 2, y1 = std::min(y0 + 1, height - 1);
                for (uint32_t x = 0; x < chromaWidth; ++x) {
                    const uint32_t x0 = x * 2, x1 = std::min(x0 + 1, width - 1);
                    const unsigned sum = source[y0 * width + x0] + source[y0 * width + x1] + source[y1 * width + x0] + source[y1 * width + x1];
                    target[size_t(y) * size_t(chromaRowBytes) + x] = uint8_t((sum + 2) / 4);
                }
            }
        }
        return true;
    }

    /**
     * A 4:2:0 stream into 16-bit planes (native-endian R16 UNORM, PYROWAVE_CPU_BUFFER_FORMAT_YUV420P16): a 10-bit (HDR10) stream's
     * precision, as Android's renderer keeps it in R16 planes for its P010 output (pyrowave_renderer.cpp planeFormat).
     */
    bool decodeToPlanes16(uint16_t* luma, int lumaRowBytes, uint16_t* cb, uint16_t* cr, int chromaRowBytes) {
        if (chroma444) return false;
        const size_t heights[3] = {height, height / 2, height / 2};
        uint16_t* data[3] = {luma, cb, cr};
        const size_t rows[3] = {size_t(lumaRowBytes), size_t(chromaRowBytes), size_t(chromaRowBytes)};
        pyrowave_cpu_buffer buffer = {};
        buffer.width = int(width);
        buffer.height = int(height);
        buffer.format = PYROWAVE_CPU_BUFFER_FORMAT_YUV420P16;
        for (int i = 0; i < 3; ++i) {
            buffer.data[i] = data[i];
            buffer.row_stride_in_bytes[i] = rows[i];
            buffer.plane_size_in_bytes[i] = rows[i] * heights[i];
        }
        return check(pyrowave_decoder_decode_cpu_buffer_synchronous(decoder, &buffer), "CPU decode (16-bit)");
    }

    bool waitSlot(int slot) {
        return slot >= 0 && slot <= kProbeSlot && waitTarget(targets[size_t(slot)]);
    }

    bool slotMemory(int slot, DelosPyroWave::SlotMemory& memory) const {
        if (!exportable) return false;
        const Target& target = targets[size_t(slot < 0 ? kProbeSlot : slot)];
        if (target.fd < 0) return false;
        memory.fd = dup(target.fd);
        memory.size = target.size;
        memory.width = int(target.width);
        memory.height = int(target.height);
        std::memcpy(memory.deviceUuid, deviceUuid, sizeof(deviceUuid));
        return memory.fd >= 0;
    }

    bool gpuFrames() const { return exportable; }

    /** The smoke's read-back: the RGBA8 pixels of [slot] after the GPU finished it. */
    bool readSlot(int slot, std::vector<uint8_t>& rgba) {
        Target& target = targets[size_t(slot)];
        if (!waitTarget(target)) return false;
        const VkDeviceSize bytes = VkDeviceSize(target.width) * target.height * 4;
        HostBuffer staging;
        if (!createHostBuffer(staging, bytes, VK_BUFFER_USAGE_TRANSFER_DST_BIT)) return false;
        bool ok = runOnce([&](VkCommandBuffer cmd) {
            VkImageMemoryBarrier barrier = targetBarrier(target, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, true);
            barrier.srcAccessMask = 0;
            barrier.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
            vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &barrier);
            VkBufferImageCopy copy = {};
            copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            copy.imageExtent = {target.width, target.height, 1};
            vk.CmdCopyImageToBuffer(cmd, target.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, staging.buffer, 1, &copy);
            VkImageMemoryBarrier back = targetBarrier(target, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL, false);
            back.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
            back.dstAccessMask = 0;
            vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &back);
        });
        if (ok) {
            rgba.assign(staging.mapped, staging.mapped + bytes);
        }
        destroyHostBuffer(staging);
        return ok;
    }

    /** The smoke's GPU path without exportable memory (a device without VK_KHR_external_memory_fd still checks the decode). */
    void forceSlotsForSmoke() { smokeSlots = true; }

private:
    struct Plane {
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        uint32_t width = 0;
        uint32_t height = 0;
    };
    struct HostBuffer {
        VkBuffer buffer = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        uint8_t* mapped = nullptr;
    };

    VulkanLoader vk;
    uint32_t width, height;
    bool chroma444, fullRange;
    int matrix;

    VkApplicationInfo appInfo = {VK_STRUCTURE_TYPE_APPLICATION_INFO};
    VkInstanceCreateInfo instanceInfo = {VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkPhysicalDeviceMemoryProperties memoryProps = {};
    float queuePriority = 1.0f;
    VkDeviceQueueCreateInfo queueInfo = {VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    VkPhysicalDeviceVulkan13Features features13 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
    VkPhysicalDeviceVulkan12Features features12 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES};
    VkPhysicalDeviceFeatures2 features2 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2};
    std::vector<const char*> deviceExtensions;
    VkDeviceCreateInfo deviceInfo = {VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t queueFamily = 0;
    std::string deviceName;
    uint8_t deviceUuid[VK_UUID_SIZE]{};
    bool externalMemoryFd = false;
    bool exportable = false;
    bool smokeSlots = false;

    pyrowave_device pyroDevice = nullptr;
    pyrowave_decoder decoder = nullptr;
    bool fragmentPath = false;
    PyroWaveFraming::Frame parsed;
    std::vector<uint8_t> cpuPlanes;

    Plane planes[3];
    bool planesInitialized = false;
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkSampler sampler = VK_NULL_HANDLE;
    VkDescriptorSetLayout setLayout = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool = VK_NULL_HANDLE;
    VkDescriptorSet descriptorSet = VK_NULL_HANDLE;
    VkRenderPass renderPass = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
    Target targets[DelosPyroWave::kSlots + 1];
    int next = 0;

    static bool check(VkResult result, const char* what) {
        if (result == VK_SUCCESS) return true;
        std::fprintf(stderr, "[DELOS PyroWave] %s failed: %d\n", what, int(result));
        return false;
    }
    static bool check(pyrowave_result result, const char* what) {
        if (result == PYROWAVE_SUCCESS) return true;
        std::fprintf(stderr, "[DELOS PyroWave] %s failed: %d\n", what, int(result));
        return false;
    }

    bool createInstance() {
        if (!apiVersionSupported() || !vk.loadGlobal()) return false;
        appInfo.pApplicationName = "DELOS";
        appInfo.apiVersion = VK_API_VERSION_1_3;
        instanceInfo.pApplicationInfo = &appInfo;
        if (!check(vk.CreateInstance(&instanceInfo, nullptr, &instance), "vkCreateInstance")) return false;
        if (!vk.loadInstance(instance)) {
            std::fprintf(stderr, "[DELOS PyroWave] the Vulkan instance lacks required functions\n");
            return false;
        }
        return true;
    }

    bool createDevice() {
        uint32_t count = 0;
        vk.EnumeratePhysicalDevices(instance, &count, nullptr);
        std::vector<VkPhysicalDevice> devices(count);
        vk.EnumeratePhysicalDevices(instance, &count, devices.data());
        FeatureProbe chosen;
        for (auto candidate : devices) {
            const auto probe = probeFeatures(vk, candidate);
            if (!probe.ok) continue;
            uint32_t familyCount = 0;
            vk.GetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, nullptr);
            std::vector<VkQueueFamilyProperties> families(familyCount);
            vk.GetPhysicalDeviceQueueFamilyProperties(candidate, &familyCount, families.data());
            for (uint32_t i = 0; i < familyCount && physicalDevice == VK_NULL_HANDLE; ++i) {
                if (families[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) {
                    physicalDevice = candidate;
                    queueFamily = i;
                    chosen = probe;
                }
            }
            if (physicalDevice != VK_NULL_HANDLE) break;
        }
        if (physicalDevice == VK_NULL_HANDLE) {
            std::fprintf(stderr, "[DELOS PyroWave] no Vulkan 1.3 device can decode PyroWave\n");
            return false;
        }
        deviceName = chosen.name;
        VkPhysicalDeviceIDProperties ids = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES};
        VkPhysicalDeviceProperties2 props2 = {VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2};
        props2.pNext = &ids;
        vk.GetPhysicalDeviceProperties2(physicalDevice, &props2);
        std::memcpy(deviceUuid, ids.deviceUUID, sizeof(deviceUuid));
        vk.GetPhysicalDeviceMemoryProperties(physicalDevice, &memoryProps);

        queueInfo.queueFamilyIndex = queueFamily;
        queueInfo.queueCount = 1;
        queueInfo.pQueuePriorities = &queuePriority;
        features13.synchronization2 = VK_TRUE;
        features13.subgroupSizeControl = VK_TRUE;
        features13.computeFullSubgroups = VK_TRUE;
        features12.pNext = &features13;
        features12.timelineSemaphore = VK_TRUE;
        features12.storageBuffer8BitAccess = VK_TRUE;
        features12.shaderFloat16 = chosen.float16 ? VK_TRUE : VK_FALSE;
        // Granite (inside PyroWave) reads the enabled features from this create info; with host query resets it never resets its
        // timestamp queries inside render passes (Android's note: a frozen stream on Adreno without it)
        features12.hostQueryReset = chosen.hostQueryReset ? VK_TRUE : VK_FALSE;
        features2.pNext = &features12;
        features2.features.shaderInt16 = VK_TRUE;

        uint32_t extensionCount = 0;
        vk.EnumerateDeviceExtensionProperties(physicalDevice, nullptr, &extensionCount, nullptr);
        std::vector<VkExtensionProperties> available(extensionCount);
        vk.EnumerateDeviceExtensionProperties(physicalDevice, nullptr, &extensionCount, available.data());
        for (const auto& extension : available) {
            if (std::strcmp(extension.extensionName, VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME) == 0) {
                deviceExtensions.push_back(VK_KHR_EXTERNAL_MEMORY_FD_EXTENSION_NAME);
                externalMemoryFd = true;
            }
        }
        deviceInfo.pNext = &features2;
        deviceInfo.queueCreateInfoCount = 1;
        deviceInfo.pQueueCreateInfos = &queueInfo;
        deviceInfo.enabledExtensionCount = uint32_t(deviceExtensions.size());
        deviceInfo.ppEnabledExtensionNames = deviceExtensions.data();
        if (!check(vk.CreateDevice(physicalDevice, &deviceInfo, nullptr, &device), "vkCreateDevice")) return false;
        if (!vk.loadDevice(device)) {
            std::fprintf(stderr, "[DELOS PyroWave] the Vulkan device lacks required functions\n");
            auto destroyDevice = reinterpret_cast<PFN_vkDestroyDevice>(vk.GetDeviceProcAddr(device, "vkDestroyDevice"));
            if (destroyDevice != nullptr) destroyDevice(device, nullptr);
            device = VK_NULL_HANDLE;
            return false;
        }
        vk.GetDeviceQueue(device, queueFamily, 0, &queue);
        std::fprintf(stderr, "[DELOS PyroWave] %s on Vulkan %u.%u (float16: %d, host query reset: %d, exportable memory: %d)\n",
            chosen.name, VK_API_VERSION_MAJOR(chosen.apiVersion), VK_API_VERSION_MINOR(chosen.apiVersion), chosen.float16,
            chosen.hostQueryReset, externalMemoryFd && vk.GetMemoryFdKHR != nullptr);
        return true;
    }

    bool createDecoder() {
        pyrowave_device_create_queue_info pyroQueue = {queue, queueFamily, 0};
        pyrowave_device_create_info info = {};
        info.GetInstanceProcAddr = vk.GetInstanceProcAddr;
        info.instance = instance;
        info.physical_device = physicalDevice;
        info.device = device;
        info.instance_create_info = &instanceInfo;
        info.device_create_info = &deviceInfo;
        info.queue_info = &pyroQueue;
        info.queue_info_count = 1;
        // All submissions happen on the decoder thread, so no queue lock is needed
        if (!check(pyrowave_create_device(&info, &pyroDevice), "pyrowave_create_device")) return false;
        fragmentPath = pyrowave_decoder_device_prefers_fragment_path(pyroDevice);
        if (const char* path = std::getenv("DELOS_PYROWAVE_PATH")) {
            if (std::strcmp(path, "compute") == 0) fragmentPath = false;
            else if (std::strcmp(path, "fragment") == 0) fragmentPath = true;
        }
        // Command buffers are recorded for the graphics queue, which also does compute
        pyrowave_device_set_queue_type(pyroDevice, fragmentPath ? VK_QUEUE_GRAPHICS_BIT : VK_QUEUE_COMPUTE_BIT);
        pyrowave_decoder_create_info decoderInfo = {};
        decoderInfo.device = pyroDevice;
        decoderInfo.width = int(width);
        decoderInfo.height = int(height);
        decoderInfo.chroma = chroma444 ? PYROWAVE_CHROMA_SUBSAMPLING_444 : PYROWAVE_CHROMA_SUBSAMPLING_420;
        decoderInfo.fragment_path = fragmentPath;
        return check(pyrowave_decoder_create(&decoderInfo, &decoder), "pyrowave_decoder_create");
    }

    uint32_t memoryType(uint32_t bits, VkMemoryPropertyFlags flags) const {
        for (uint32_t i = 0; i < memoryProps.memoryTypeCount; ++i)
            if ((bits & (1u << i)) && (memoryProps.memoryTypes[i].propertyFlags & flags) == flags) return i;
        return UINT32_MAX;
    }

    bool createPlane(Plane& plane, uint32_t planeWidth, uint32_t planeHeight) {
        plane.width = planeWidth;
        plane.height = planeHeight;
        VkImageCreateInfo info = {VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        info.imageType = VK_IMAGE_TYPE_2D;
        info.format = VK_FORMAT_R8_UNORM;
        info.extent = {planeWidth, planeHeight, 1};
        info.mipLevels = 1;
        info.arrayLayers = 1;
        info.samples = VK_SAMPLE_COUNT_1_BIT;
        info.tiling = VK_IMAGE_TILING_OPTIMAL;
        // The probe picture is copied in (TRANSFER_DST)
        info.usage = (fragmentPath ? VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT : VK_IMAGE_USAGE_STORAGE_BIT) | VK_IMAGE_USAGE_SAMPLED_BIT |
                     VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (!check(vk.CreateImage(device, &info, nullptr, &plane.image), "plane image")) return false;
        VkMemoryRequirements requirements;
        vk.GetImageMemoryRequirements(device, plane.image, &requirements);
        VkMemoryAllocateInfo allocation = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = memoryType(requirements.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (allocation.memoryTypeIndex == UINT32_MAX) return false;
        if (!check(vk.AllocateMemory(device, &allocation, nullptr, &plane.memory), "plane memory") ||
            !check(vk.BindImageMemory(device, plane.image, plane.memory, 0), "plane bind")) return false;
        VkImageViewCreateInfo view = {VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        view.image = plane.image;
        view.viewType = VK_IMAGE_VIEW_TYPE_2D;
        view.format = VK_FORMAT_R8_UNORM;
        view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        return check(vk.CreateImageView(device, &view, nullptr, &plane.view), "plane view");
    }

    bool createPlanes() {
        const uint32_t chromaWidth = chroma444 ? width : width / 2;
        const uint32_t chromaHeight = chroma444 ? height : height / 2;
        return createPlane(planes[0], width, height) && createPlane(planes[1], chromaWidth, chromaHeight) &&
               createPlane(planes[2], chromaWidth, chromaHeight);
    }

    bool createCommandPool() {
        VkCommandPoolCreateInfo info = {VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        info.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        info.queueFamilyIndex = queueFamily;
        return check(vk.CreateCommandPool(device, &info, nullptr, &commandPool), "command pool");
    }

    VkShaderModule shader(const uint32_t* code, size_t bytes) {
        VkShaderModuleCreateInfo info = {VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        info.codeSize = bytes;
        info.pCode = code;
        VkShaderModule module = VK_NULL_HANDLE;
        return check(vk.CreateShaderModule(device, &info, nullptr, &module), "shader module") ? module : VK_NULL_HANDLE;
    }

    /** Android's colour conversion pass (planar_csc.frag), into an RGBA8 target of the stream's size. */
    bool createConversion() {
        VkSamplerCreateInfo samplerInfo = {VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
        samplerInfo.magFilter = samplerInfo.minFilter = VK_FILTER_LINEAR;
        samplerInfo.addressModeU = samplerInfo.addressModeV = samplerInfo.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        if (!check(vk.CreateSampler(device, &samplerInfo, nullptr, &sampler), "sampler")) return false;
        VkDescriptorSetLayoutBinding bindings[3] = {};
        for (uint32_t i = 0; i < 3; ++i) {
            bindings[i].binding = i;
            bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            bindings[i].descriptorCount = 1;
            bindings[i].stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
        }
        VkDescriptorSetLayoutCreateInfo setInfo = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        setInfo.bindingCount = 3;
        setInfo.pBindings = bindings;
        if (!check(vk.CreateDescriptorSetLayout(device, &setInfo, nullptr, &setLayout), "set layout")) return false;
        VkPushConstantRange push = {VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(CscParams)};
        VkPipelineLayoutCreateInfo layoutInfo = {VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        layoutInfo.setLayoutCount = 1;
        layoutInfo.pSetLayouts = &setLayout;
        layoutInfo.pushConstantRangeCount = 1;
        layoutInfo.pPushConstantRanges = &push;
        if (!check(vk.CreatePipelineLayout(device, &layoutInfo, nullptr, &pipelineLayout), "pipeline layout")) return false;
        VkDescriptorPoolSize poolSize = {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 3};
        VkDescriptorPoolCreateInfo poolInfo = {VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        poolInfo.maxSets = 1;
        poolInfo.poolSizeCount = 1;
        poolInfo.pPoolSizes = &poolSize;
        if (!check(vk.CreateDescriptorPool(device, &poolInfo, nullptr, &descriptorPool), "descriptor pool")) return false;
        VkDescriptorSetAllocateInfo allocation = {VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        allocation.descriptorPool = descriptorPool;
        allocation.descriptorSetCount = 1;
        allocation.pSetLayouts = &setLayout;
        if (!check(vk.AllocateDescriptorSets(device, &allocation, &descriptorSet), "descriptor set")) return false;
        VkDescriptorImageInfo images[3] = {};
        VkWriteDescriptorSet writes[3] = {};
        for (uint32_t i = 0; i < 3; ++i) {
            images[i] = {sampler, planes[i].view, VK_IMAGE_LAYOUT_GENERAL};
            writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[i].dstSet = descriptorSet;
            writes[i].dstBinding = i;
            writes[i].descriptorCount = 1;
            writes[i].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            writes[i].pImageInfo = &images[i];
        }
        vk.UpdateDescriptorSets(device, 3, writes, 0, nullptr);

        VkAttachmentDescription attachment = {};
        attachment.format = VK_FORMAT_R8G8B8A8_UNORM;
        attachment.samples = VK_SAMPLE_COUNT_1_BIT;
        attachment.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        attachment.initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        attachment.finalLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        VkAttachmentReference colorRef = {0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription subpass = {};
        subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        subpass.colorAttachmentCount = 1;
        subpass.pColorAttachments = &colorRef;
        VkRenderPassCreateInfo passInfo = {VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
        passInfo.attachmentCount = 1;
        passInfo.pAttachments = &attachment;
        passInfo.subpassCount = 1;
        passInfo.pSubpasses = &subpass;
        if (!check(vk.CreateRenderPass(device, &passInfo, nullptr, &renderPass), "render pass")) return false;

        VkShaderModule vertex = shader(fullscreen_vert_spv, sizeof(fullscreen_vert_spv));
        VkShaderModule fragment = shader(planar_csc_frag_spv, sizeof(planar_csc_frag_spv));
        bool ok = vertex != VK_NULL_HANDLE && fragment != VK_NULL_HANDLE;
        if (ok) {
            VkPipelineShaderStageCreateInfo stages[2] = {};
            stages[0].sType = stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
            stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
            stages[0].module = vertex;
            stages[0].pName = "main";
            stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
            stages[1].module = fragment;
            stages[1].pName = "main";
            VkPipelineVertexInputStateCreateInfo vertexInput = {VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
            VkPipelineInputAssemblyStateCreateInfo assembly = {VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
            assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            VkPipelineViewportStateCreateInfo viewport = {VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
            viewport.viewportCount = 1;
            viewport.scissorCount = 1;
            VkPipelineRasterizationStateCreateInfo raster = {VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
            raster.polygonMode = VK_POLYGON_MODE_FILL;
            raster.cullMode = VK_CULL_MODE_NONE;
            raster.lineWidth = 1.0f;
            VkPipelineMultisampleStateCreateInfo multisample = {VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
            multisample.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
            VkPipelineColorBlendAttachmentState blendAttachment = {};
            blendAttachment.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
            VkPipelineColorBlendStateCreateInfo blend = {VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
            blend.attachmentCount = 1;
            blend.pAttachments = &blendAttachment;
            const VkDynamicState dynamicStates[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
            VkPipelineDynamicStateCreateInfo dynamic = {VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
            dynamic.dynamicStateCount = 2;
            dynamic.pDynamicStates = dynamicStates;
            VkGraphicsPipelineCreateInfo info = {VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
            info.stageCount = 2;
            info.pStages = stages;
            info.pVertexInputState = &vertexInput;
            info.pInputAssemblyState = &assembly;
            info.pViewportState = &viewport;
            info.pRasterizationState = &raster;
            info.pMultisampleState = &multisample;
            info.pColorBlendState = &blend;
            info.pDynamicState = &dynamic;
            info.layout = pipelineLayout;
            info.renderPass = renderPass;
            ok = check(vk.CreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &info, nullptr, &pipeline), "conversion pipeline");
        }
        if (vertex != VK_NULL_HANDLE) vk.DestroyShaderModule(device, vertex, nullptr);
        if (fragment != VK_NULL_HANDLE) vk.DestroyShaderModule(device, fragment, nullptr);
        return ok;
    }

    /**
     * The RGBA8 targets: their memory exported as OPAQUE_FD (a dedicated allocation, so the window's GL takes the image's layout with
     * it) where the device has VK_KHR_external_memory_fd. Without it the slots stay (the smoke reads them back), only unexported.
     */
    bool createTarget(Target& target, bool exported) {
        target.width = width;
        target.height = height;
        VkExternalMemoryImageCreateInfo external = {VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
        external.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_OPAQUE_FD_BIT;
        VkImageCreateInfo info = {VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        info.pNext = exported ? &external : nullptr;
        info.imageType = VK_IMAGE_TYPE_2D;
        info.format = VK_FORMAT_R8G8B8A8_UNORM;
        info.extent = {width, height, 1};
        info.mipLevels = 1;
        info.arrayLayers = 1;
        info.samples = VK_SAMPLE_COUNT_1_BIT;
        info.tiling = VK_IMAGE_TILING_OPTIMAL;
        info.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (!check(vk.CreateImage(device, &info, nullptr, &target.image), "target image")) return false;
        VkMemoryRequirements requirements;
        vk.GetImageMemoryRequirements(device, target.image, &requirements);
        VkMemoryDedicatedAllocateInfo dedicated = {VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
        dedicated.image = target.image;
        VkExportMemoryAllocateInfo exportInfo = {VK_STRUCTURE_TYPE_EXPORT_MEMORY_ALLOCATE_INFO};
        exportInfo.pNext = &dedicated;
        exportInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_OPAQUE_FD_BIT;
        VkMemoryAllocateInfo allocation = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocation.pNext = exported ? static_cast<const void*>(&exportInfo) : static_cast<const void*>(&dedicated);
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = memoryType(requirements.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (allocation.memoryTypeIndex == UINT32_MAX) return false;
        if (!check(vk.AllocateMemory(device, &allocation, nullptr, &target.memory), "target memory") ||
            !check(vk.BindImageMemory(device, target.image, target.memory, 0), "target bind")) return false;
        target.size = requirements.size;
        if (exported) {
            VkMemoryGetFdInfoKHR fdInfo = {VK_STRUCTURE_TYPE_MEMORY_GET_FD_INFO_KHR};
            fdInfo.memory = target.memory;
            fdInfo.handleType = VK_EXTERNAL_MEMORY_HANDLE_TYPE_OPAQUE_FD_BIT;
            if (!check(vk.GetMemoryFdKHR(device, &fdInfo, &target.fd), "vkGetMemoryFdKHR")) return false;
        }
        VkImageViewCreateInfo view = {VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        view.image = target.image;
        view.viewType = VK_IMAGE_VIEW_TYPE_2D;
        view.format = VK_FORMAT_R8G8B8A8_UNORM;
        view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (!check(vk.CreateImageView(device, &view, nullptr, &target.view), "target view")) return false;
        VkFramebufferCreateInfo framebuffer = {VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        framebuffer.renderPass = renderPass;
        framebuffer.attachmentCount = 1;
        framebuffer.pAttachments = &target.view;
        framebuffer.width = width;
        framebuffer.height = height;
        framebuffer.layers = 1;
        if (!check(vk.CreateFramebuffer(device, &framebuffer, nullptr, &target.framebuffer), "framebuffer")) return false;
        VkCommandBufferAllocateInfo cmdInfo = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        cmdInfo.commandPool = commandPool;
        cmdInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cmdInfo.commandBufferCount = 1;
        VkFenceCreateInfo fenceInfo = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        return check(vk.AllocateCommandBuffers(device, &cmdInfo, &target.cmd), "command buffer") &&
               check(vk.CreateFence(device, &fenceInfo, nullptr, &target.fence), "fence");
    }

    bool createTargets() {
        const bool exportSupported = externalMemoryFd && vk.GetMemoryFdKHR != nullptr;
        for (auto& target : targets) {
            if (!createTarget(target, exportSupported)) {
                if (!exportSupported) return false;
                // The memory cannot be exported after all: the slots without it (the stream's frames go through the CPU)
                std::fprintf(stderr, "[DELOS PyroWave] exportable RGB images unavailable; frames go through the CPU\n");
                for (auto& made : targets) destroyTarget(made);
                for (auto& plain : targets) if (!createTarget(plain, false)) return false;
                return true;
            }
        }
        exportable = exportSupported;
        return true;
    }

    // Queue family ownership of an exported target: the window's GL reads it (VK_QUEUE_FAMILY_EXTERNAL) between conversions
    VkImageMemoryBarrier targetBarrier(const Target& target, VkImageLayout from, VkImageLayout to, bool acquire) const {
        VkImageMemoryBarrier barrier = {VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        barrier.oldLayout = from;
        barrier.newLayout = to;
        const uint32_t other = target.fd >= 0 ? VK_QUEUE_FAMILY_EXTERNAL : VK_QUEUE_FAMILY_IGNORED;
        const uint32_t own = target.fd >= 0 ? queueFamily : VK_QUEUE_FAMILY_IGNORED;
        barrier.srcQueueFamilyIndex = acquire ? other : own;
        barrier.dstQueueFamilyIndex = acquire ? own : other;
        barrier.image = target.image;
        barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        return barrier;
    }

    VkPipelineStageFlags decodeWriteStage() const {
        return fragmentPath ? VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT : VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    }
    VkAccessFlags decodeWriteAccess() const {
        return fragmentPath ? VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT : VK_ACCESS_SHADER_WRITE_BIT;
    }

    void planeBarrier(VkCommandBuffer cmd, VkPipelineStageFlags srcStage, VkAccessFlags srcAccess, VkPipelineStageFlags dstStage,
                      VkAccessFlags dstAccess, VkImageLayout oldLayout) {
        VkImageMemoryBarrier barriers[3] = {};
        for (int i = 0; i < 3; ++i) {
            barriers[i].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
            barriers[i].srcAccessMask = srcAccess;
            barriers[i].dstAccessMask = dstAccess;
            barriers[i].oldLayout = oldLayout;
            barriers[i].newLayout = VK_IMAGE_LAYOUT_GENERAL;
            barriers[i].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            barriers[i].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            barriers[i].image = planes[i].image;
            barriers[i].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        }
        vk.CmdPipelineBarrier(cmd, srcStage, dstStage, 0, 0, nullptr, 0, nullptr, 3, barriers);
    }

    /** The planes to RGB in [target], which the window's GL then owns (GENERAL layout, released to the external queue family). */
    void recordConversion(VkCommandBuffer cmd, Target& target) {
        // The previous contents are not needed: from UNDEFINED
        VkImageMemoryBarrier acquire = targetBarrier(target, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, true);
        acquire.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, 0, 0, nullptr,
                              0, nullptr, 1, &acquire);
        VkRenderPassBeginInfo begin = {VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
        begin.renderPass = renderPass;
        begin.framebuffer = target.framebuffer;
        begin.renderArea = {{0, 0}, {width, height}};
        vk.CmdBeginRenderPass(cmd, &begin, VK_SUBPASS_CONTENTS_INLINE);
        vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
        vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipelineLayout, 0, 1, &descriptorSet, 0, nullptr);
        VkViewport viewport = {0, 0, float(width), float(height), 0, 1};
        VkRect2D scissor = {{0, 0}, {width, height}};
        vk.CmdSetViewport(cmd, 0, 1, &viewport);
        vk.CmdSetScissor(cmd, 0, 1, &scissor);
        const CscParams params = {fullRange ? 1 : 0, matrix, 0};
        vk.CmdPushConstants(cmd, pipelineLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(params), &params);
        vk.CmdDraw(cmd, 3, 1, 0, 0);
        vk.CmdEndRenderPass(cmd);
        VkImageMemoryBarrier release = targetBarrier(target, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL, false);
        release.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr,
                              0, nullptr, 1, &release);
    }

    bool submit(Target& target) {
        if (!check(vk.EndCommandBuffer(target.cmd), "vkEndCommandBuffer")) return false;
        VkSubmitInfo submitInfo = {VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submitInfo.commandBufferCount = 1;
        submitInfo.pCommandBuffers = &target.cmd;
        if (!check(vk.ResetFences(device, 1, &target.fence), "vkResetFences") ||
            !check(vk.QueueSubmit(queue, 1, &submitInfo, target.fence), "vkQueueSubmit")) return false;
        target.submitted = true;
        return true;
    }

    bool waitTarget(Target& target) {
        if (!target.submitted) return true;
        if (!check(vk.WaitForFences(device, 1, &target.fence, VK_TRUE, FENCE_TIMEOUT_NS), "frame fence")) return false;
        target.submitted = false;
        return true;
    }

    bool createHostBuffer(HostBuffer& buffer, VkDeviceSize bytes, VkBufferUsageFlags usage) {
        VkBufferCreateInfo info = {VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        info.size = bytes;
        info.usage = usage;
        info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (!check(vk.CreateBuffer(device, &info, nullptr, &buffer.buffer), "staging buffer")) return false;
        VkMemoryRequirements requirements;
        vk.GetBufferMemoryRequirements(device, buffer.buffer, &requirements);
        VkMemoryAllocateInfo allocation = {VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = memoryType(requirements.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        void* mapped = nullptr;
        if (allocation.memoryTypeIndex == UINT32_MAX ||
            !check(vk.AllocateMemory(device, &allocation, nullptr, &buffer.memory), "staging memory") ||
            !check(vk.BindBufferMemory(device, buffer.buffer, buffer.memory, 0), "staging bind") ||
            !check(vk.MapMemory(device, buffer.memory, 0, VK_WHOLE_SIZE, 0, &mapped), "staging map")) {
            destroyHostBuffer(buffer);
            return false;
        }
        buffer.mapped = static_cast<uint8_t*>(mapped);
        return true;
    }

    void destroyHostBuffer(HostBuffer& buffer) {
        if (buffer.mapped != nullptr) vk.UnmapMemory(device, buffer.memory);
        if (buffer.buffer != VK_NULL_HANDLE) vk.DestroyBuffer(device, buffer.buffer, nullptr);
        if (buffer.memory != VK_NULL_HANDLE) vk.FreeMemory(device, buffer.memory, nullptr);
        buffer = HostBuffer{};
    }

    template <typename Record> bool runOnce(Record&& record) {
        VkCommandBufferAllocateInfo cmdInfo = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        cmdInfo.commandPool = commandPool;
        cmdInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cmdInfo.commandBufferCount = 1;
        VkCommandBuffer cmd = VK_NULL_HANDLE;
        VkFence fence = VK_NULL_HANDLE;
        VkFenceCreateInfo fenceInfo = {VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        if (!check(vk.AllocateCommandBuffers(device, &cmdInfo, &cmd), "command buffer") ||
            !check(vk.CreateFence(device, &fenceInfo, nullptr, &fence), "fence")) return false;
        VkCommandBufferBeginInfo begin = {VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vk.BeginCommandBuffer(cmd, &begin);
        record(cmd);
        VkSubmitInfo submitInfo = {VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submitInfo.commandBufferCount = 1;
        submitInfo.pCommandBuffers = &cmd;
        const bool ok = check(vk.EndCommandBuffer(cmd), "vkEndCommandBuffer") &&
                        check(vk.QueueSubmit(queue, 1, &submitInfo, fence), "vkQueueSubmit") &&
                        check(vk.WaitForFences(device, 1, &fence, VK_TRUE, FENCE_TIMEOUT_NS), "fence");
        vk.DestroyFence(device, fence, nullptr);
        return ok;
    }

    /**
     * The window GL's import check reads this picture back (DelosGlFrames::probeLuma, neutral chroma, limited range), converted by the
     * same pass as the frames into the probe slot.
     */
    bool writeProbe() {
        const uint32_t chromaWidth = planes[1].width, chromaHeight = planes[1].height;
        const VkDeviceSize lumaBytes = VkDeviceSize(width) * height, chromaBytes = VkDeviceSize(chromaWidth) * chromaHeight;
        HostBuffer staging;
        if (!createHostBuffer(staging, lumaBytes + 2 * chromaBytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT)) return false;
        for (uint32_t y = 0; y < height; ++y)
            for (uint32_t x = 0; x < width; ++x) staging.mapped[size_t(y) * width + x] = DelosGlFrames::probeLuma(int(x), int(y));
        std::memset(staging.mapped + lumaBytes, 128, size_t(2 * chromaBytes));
        Target& probe = targets[kProbeSlot];
        const bool ok = runOnce([&](VkCommandBuffer cmd) {
            planeBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, 0, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                         VK_IMAGE_LAYOUT_UNDEFINED);
            VkDeviceSize offset = 0;
            for (int i = 0; i < 3; ++i) {
                VkBufferImageCopy copy = {};
                copy.bufferOffset = offset;
                copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                copy.imageExtent = {planes[i].width, planes[i].height, 1};
                vk.CmdCopyBufferToImage(cmd, staging.buffer, planes[i].image, VK_IMAGE_LAYOUT_GENERAL, 1, &copy);
                offset += VkDeviceSize(planes[i].width) * planes[i].height;
            }
            planeBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                         VK_ACCESS_SHADER_READ_BIT, VK_IMAGE_LAYOUT_GENERAL);
            const bool savedRange = fullRange;
            const int savedMatrix = matrix;
            fullRange = false;
            matrix = 1;
            recordConversion(cmd, probe);
            fullRange = savedRange;
            matrix = savedMatrix;
        });
        destroyHostBuffer(staging);
        planesInitialized = ok;
        return ok;
    }

    void destroyTarget(Target& target) {
        if (device == VK_NULL_HANDLE) return;
        if (target.fence != VK_NULL_HANDLE) vk.DestroyFence(device, target.fence, nullptr);
        if (target.framebuffer != VK_NULL_HANDLE) vk.DestroyFramebuffer(device, target.framebuffer, nullptr);
        if (target.view != VK_NULL_HANDLE) vk.DestroyImageView(device, target.view, nullptr);
        if (target.image != VK_NULL_HANDLE) vk.DestroyImage(device, target.image, nullptr);
        if (target.memory != VK_NULL_HANDLE) vk.FreeMemory(device, target.memory, nullptr);
        if (target.fd >= 0) ::close(target.fd);
        // The command buffer goes with the pool
        target = Target{};
    }

    void destroy() {
        if (device != VK_NULL_HANDLE) vk.DeviceWaitIdle(device);
        if (decoder != nullptr) pyrowave_decoder_destroy(decoder);
        if (pyroDevice != nullptr) pyrowave_device_destroy(pyroDevice);
        decoder = nullptr;
        pyroDevice = nullptr;
        if (device != VK_NULL_HANDLE) {
            for (auto& target : targets) destroyTarget(target);
            for (auto& plane : planes) {
                if (plane.view != VK_NULL_HANDLE) vk.DestroyImageView(device, plane.view, nullptr);
                if (plane.image != VK_NULL_HANDLE) vk.DestroyImage(device, plane.image, nullptr);
                if (plane.memory != VK_NULL_HANDLE) vk.FreeMemory(device, plane.memory, nullptr);
            }
            if (pipeline != VK_NULL_HANDLE) vk.DestroyPipeline(device, pipeline, nullptr);
            if (renderPass != VK_NULL_HANDLE) vk.DestroyRenderPass(device, renderPass, nullptr);
            if (descriptorPool != VK_NULL_HANDLE) vk.DestroyDescriptorPool(device, descriptorPool, nullptr);
            if (pipelineLayout != VK_NULL_HANDLE) vk.DestroyPipelineLayout(device, pipelineLayout, nullptr);
            if (setLayout != VK_NULL_HANDLE) vk.DestroyDescriptorSetLayout(device, setLayout, nullptr);
            if (sampler != VK_NULL_HANDLE) vk.DestroySampler(device, sampler, nullptr);
            if (commandPool != VK_NULL_HANDLE) vk.DestroyCommandPool(device, commandPool, nullptr);
            vk.DestroyDevice(device, nullptr);
            device = VK_NULL_HANDLE;
        }
        if (instance != VK_NULL_HANDLE && vk.DestroyInstance != nullptr) vk.DestroyInstance(instance, nullptr);
        instance = VK_NULL_HANDLE;
    }

public:
    /** The smoke's GPU path: the decode and conversion into slot 0 even without exportable memory. */
    bool decodeForSmoke() {
        const bool saved = exportable;
        exportable = exportable || smokeSlots;
        int slot = 0;
        next = 0;
        const bool ok = decodeToSlot(0, slot);
        exportable = saved;
        return ok && slot == 0;
    }
};

std::mutex g_mutex;
std::unique_ptr<Session> g_session;
uint64_t g_generation = 0;
std::string g_description;
} // namespace

namespace DelosPyroWave {
bool available() {
    static std::once_flag once;
    static bool result = false;
    std::call_once(once, [] { result = probeAvailable(); });
    return result;
}

bool open(int width, int height, bool chroma444, int colorSpace, bool fullRange) {
    close();
    if (width <= 0 || height <= 0 || (!chroma444 && ((width & 1) || (height & 1))) || !available()) return false;
    auto session = std::make_unique<Session>(uint32_t(width), uint32_t(height), chroma444, colorSpace, fullRange);
    if (!session->create()) return false;
    std::lock_guard<std::mutex> lock(g_mutex);
    g_description = session->description() + (session->gpuFrames() ? "" : ", frames through the CPU");
    g_session = std::move(session);
    g_generation = DelosGlFrames::newGeneration();
    std::fprintf(stderr, "[DELOS PyroWave] decoder open: %dx%d %s\n", width, height, g_description.c_str());
    return true;
}

void close() {
    std::unique_ptr<Session> closing;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        closing = std::move(g_session);
        g_generation = 0;
    }
}

bool isOpen() {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session != nullptr;
}

std::string description() {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_description;
}

// The decoder thread is the only one that pushes and decodes; the lock keeps the drawing thread's waits and imports off a session
// that closes.
Result push(const uint8_t* data, size_t size, const std::vector<PyroWaveFraming::Segment>& segments, size_t criticalPackets) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session != nullptr ? g_session->push(data, size, segments, criticalPackets) : Result::Failed;
}

bool decodeToSlot(int preferredSlot, int& slot, uint64_t& generation) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session == nullptr || !g_session->decodeToSlot(preferredSlot, slot)) return false;
    generation = g_generation;
    return true;
}

bool decodeToPlanes(uint8_t* luma, int lumaRowBytes, uint8_t* cb, uint8_t* cr, int chromaRowBytes) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session != nullptr && g_session->decodeToPlanes(luma, lumaRowBytes, cb, cr, chromaRowBytes);
}

bool decodeToPlanes16(uint16_t* luma, int lumaRowBytes, uint16_t* cb, uint16_t* cr, int chromaRowBytes) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session != nullptr && g_session->decodeToPlanes16(luma, lumaRowBytes, cb, cr, chromaRowBytes);
}

uint64_t currentGeneration() {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_generation;
}

bool ownsGeneration(uint64_t generation) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return generation != 0 && generation == g_generation;
}

void waitSlot(uint64_t generation, int slot) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session != nullptr && generation == g_generation) g_session->waitSlot(slot < 0 ? kProbeSlot : slot);
}

bool slotMemory(uint64_t generation, int slot, SlotMemory& memory) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session != nullptr && generation == g_generation && slot >= -1 && slot < kSlots && g_session->slotMemory(slot, memory);
}

std::string encodeSynthetic(int width, int height, bool chroma444, std::vector<uint8_t> (&source)[3], std::vector<uint8_t>& frame,
                            std::vector<PyroWaveFraming::Segment>& segments) {
    if (!available()) return "SKIP no Vulkan 1.3 device with PyroWave's features";
    // The source picture: smooth gradients in all three planes, which a wavelet codec keeps close at a generous rate
    const int chromaWidth = chroma444 ? width : width / 2, chromaHeight = chroma444 ? height : height / 2;
    source[0].resize(size_t(width) * height);
    source[1].resize(size_t(chromaWidth) * chromaHeight);
    source[2].resize(size_t(chromaWidth) * chromaHeight);
    for (int y = 0; y < height; ++y)
        for (int x = 0; x < width; ++x) source[0][size_t(y) * width + x] = uint8_t(16 + (219 * (x + y)) / (width + height));
    for (int y = 0; y < chromaHeight; ++y)
        for (int x = 0; x < chromaWidth; ++x) {
            source[1][size_t(y) * chromaWidth + x] = uint8_t(96 + (64 * x) / chromaWidth);
            source[2][size_t(y) * chromaWidth + x] = uint8_t(160 - (64 * y) / chromaHeight);
        }

    // The host's side: the vendored encoder, its default device, record framing cut at the stream's packet size
    pyrowave_device encodeDevice = nullptr;
    if (pyrowave_create_default_device(&encodeDevice) != PYROWAVE_SUCCESS) return "FAIL the encoder's Vulkan device";
    pyrowave_encoder encoder = nullptr;
    pyrowave_encoder_create_info encoderInfo = {encodeDevice, width, height,
        chroma444 ? PYROWAVE_CHROMA_SUBSAMPLING_444 : PYROWAVE_CHROMA_SUBSAMPLING_420};
    std::vector<uint8_t> bitstream;
    std::vector<pyrowave_packet> packets;
    std::string failure;
    if (pyrowave_encoder_create(&encoderInfo, &encoder) != PYROWAVE_SUCCESS) failure = "the encoder";
    if (failure.empty()) {
        pyrowave_cpu_buffer input = {};
        input.width = width;
        input.height = height;
        input.format = chroma444 ? PYROWAVE_CPU_BUFFER_FORMAT_YUV444P : PYROWAVE_CPU_BUFFER_FORMAT_YUV420P;
        for (int i = 0; i < 3; ++i) {
            input.data[i] = source[i].data();
            input.row_stride_in_bytes[i] = size_t(i == 0 ? width : chromaWidth);
            input.plane_size_in_bytes[i] = source[i].size();
        }
        pyrowave_rate_control rate = {size_t(width) * height * 2};
        constexpr size_t kPacketSize = 1392;
        size_t count = 0;
        if (pyrowave_encoder_encode_cpu_synchronous(encoder, &input, &rate) != PYROWAVE_SUCCESS ||
            pyrowave_encoder_compute_num_packets(encoder, kPacketSize, &count) != PYROWAVE_SUCCESS) {
            failure = "the encode";
        } else {
            packets.resize(count + 1);
            bitstream.resize(rate.maximum_bitstream_size + 4096);
            size_t written = 0;
            if (pyrowave_encoder_packetize(encoder, packets.data(), kPacketSize, &written, bitstream.data(), bitstream.size()) != PYROWAVE_SUCCESS)
                failure = "the packetizing";
            packets.resize(written);
        }
        pyrowave_encoder_destroy(encoder);
    }
    pyrowave_device_destroy(encodeDevice);
    if (!failure.empty()) return "FAIL " + failure;
    // As moonlight-common-c delivers it: the packets one after another, one segment each
    frame.clear();
    segments.clear();
    for (const auto& packet : packets) {
        segments.push_back({frame.size(), packet.size, false, true});
        frame.insert(frame.end(), bitstream.begin() + long(packet.offset), bitstream.begin() + long(packet.offset + packet.size));
    }
    return "";
}

std::string smoke(int width, int height, bool chroma444) {
    char line[512];
    std::vector<uint8_t> source[3];
    std::vector<uint8_t> frame;
    std::vector<PyroWaveFraming::Segment> segments;
    const std::string encoded = encodeSynthetic(width, height, chroma444, source, frame, segments);
    if (!encoded.empty()) return encoded;
    const int chromaWidth = chroma444 ? width : width / 2;

    Session session(uint32_t(width), uint32_t(height), chroma444, COLORSPACE_REC_709, false);
    if (!session.create()) return "FAIL the decoder's Vulkan set-up";
    session.forceSlotsForSmoke();
    if (session.push(frame.data(), frame.size(), segments, 0) != Result::Decoded) return "FAIL the frame did not parse into a decodable frame";
    std::vector<uint8_t> rgba;
    if (!session.decodeForSmoke() || !session.readSlot(0, rgba)) return "FAIL the GPU decode and conversion";
    // The expected RGB of each source pixel: BT.709, limited range (planar_csc.frag's arithmetic)
    int worst = 0;
    double total = 0;
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const int cx = chroma444 ? x : x / 2, cy = chroma444 ? y : y / 2;
            const double luma = (source[0][size_t(y) * width + x] - 16) / 219.0;
            const double cb = (source[1][size_t(cy) * chromaWidth + cx] - 128) / 224.0;
            const double cr = (source[2][size_t(cy) * chromaWidth + cx] - 128) / 224.0;
            const double kr = 0.2126, kb = 0.0722, kg = 1 - kr - kb;
            const double rgb[3] = {luma + 2 * (1 - kr) * cr, luma - (2 * kb * (1 - kb) / kg) * cb - (2 * kr * (1 - kr) / kg) * cr,
                                   luma + 2 * (1 - kb) * cb};
            for (int c = 0; c < 3; ++c) {
                const int expected = int(std::lround(std::clamp(rgb[c], 0.0, 1.0) * 255));
                const int error = std::abs(int(rgba[(size_t(y) * width + x) * 4 + c]) - expected);
                worst = std::max(worst, error);
                total += error;
            }
        }
    }
    const double mean = total / (double(width) * height * 3);
    // 4:2:0's chroma is sampled between its samples (linear filter), so a gradient's edge pixels differ a little more
    if (mean > 3.0 || worst > 40) {
        std::snprintf(line, sizeof(line), "FAIL GPU picture differs: mean %.2f worst %d", mean, worst);
        return line;
    }
    // The CPU path of the same frame: the decoder's 4:2:0 planes against the source's
    std::vector<uint8_t> luma(size_t(width) * height), cbPlane(size_t((width + 1) / 2) * ((height + 1) / 2)), crPlane(cbPlane.size());
    if (session.push(frame.data(), frame.size(), segments, 0) != Result::Decoded ||
        !session.decodeToPlanes(luma.data(), width, cbPlane.data(), crPlane.data(), (width + 1) / 2)) return "FAIL the CPU decode";
    int lumaWorst = 0;
    for (size_t i = 0; i < luma.size(); ++i) lumaWorst = std::max(lumaWorst, std::abs(int(luma[i]) - int(source[0][i])));
    if (lumaWorst > 24) {
        std::snprintf(line, sizeof(line), "FAIL CPU luma differs by %d", lumaWorst);
        return line;
    }
    // The HDR stream window's path of a 4:2:0 frame: 16-bit planes (a session of its own: the decoder makes its CPU planes once, in
    // the first call's precision), whose top byte is the 8-bit sample
    int wideWorst = -1;
    if (!chroma444) {
        Session wide(uint32_t(width), uint32_t(height), false, COLORSPACE_REC_709, false);
        std::vector<uint16_t> wideLuma(size_t(width) * height), wideCb(size_t(width / 2) * (height / 2)), wideCr(wideCb.size());
        if (!wide.create() || wide.push(frame.data(), frame.size(), segments, 0) != Result::Decoded ||
            !wide.decodeToPlanes16(wideLuma.data(), width * 2, wideCb.data(), wideCr.data(), (width / 2) * 2)) return "FAIL the 16-bit CPU decode";
        wideWorst = 0;
        for (size_t i = 0; i < wideLuma.size(); ++i)
            wideWorst = std::max(wideWorst, std::abs(int(std::lround(wideLuma[i] / 257.0)) - int(source[0][i])));
        if (wideWorst > 24) {
            std::snprintf(line, sizeof(line), "FAIL 16-bit CPU luma differs by %d", wideWorst);
            return line;
        }
    }
    std::snprintf(line, sizeof(line), "PASS %dx%d %s: %zu packets, GPU RGB mean error %.2f worst %d, CPU luma worst %d, 16-bit luma worst %d, %s",
        width, height, chroma444 ? "4:4:4" : "4:2:0", segments.size(), mean, worst, lumaWorst, wideWorst,
        session.gpuFrames() ? "exportable RGB slots" : "no exportable memory (frames would go through the CPU)");
    return line;
}
} // namespace DelosPyroWave
