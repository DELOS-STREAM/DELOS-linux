// SPDX-License-Identifier: GPL-3.0-or-later
// The GL side of the stream's video in the DELOS window. Skiko draws the window with GLX on Linux; the window's draw reaches that
// context as the current one on the drawing thread. VA-API frames reach it without a CPU copy (video_gl_frames.h); the surfaces
// are exported with Lee's VA export (va_surface_export.cpp) and their colour follows the frame as his EGL renderer reads it.
#include "video_gl_frames.h"

#include "va_surface_export.h"
#include "video_colour.h"

#include <jni.h>

#include <GL/gl.h>
#include <GL/glext.h>
#include <GL/glx.h>
#include <X11/Xlib.h>
#include <drm_fourcc.h>

extern "C" {
#include <libavutil/buffer.h>
#include <libavutil/frame.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_vaapi.h>
#include <va/va.h>
#include <va/va_drmcommon.h>
#include <va/va_vpp.h>
}

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <unistd.h>
#include <vector>

namespace DelosGlFrames {
namespace {
/** The slots, and one more surface that carries the known picture of the import check. */
struct Ring {
    AVBufferRef* device = nullptr; // keeps the VA display alive while the ring exists
    VADisplay display = nullptr;
    VAConfigID config = VA_INVALID_ID;
    VAContextID context = VA_INVALID_ID;
    VASurfaceID surfaces[kSlots + 1]{};
    AVDRMFrameDescriptor exports[kSlots + 1]{};
    int exported = 0;
    bool surfacesMade = false;
    int width = 0;
    int height = 0;
    uint64_t generation = 0;
    int next = 0;
};
constexpr int kProbe = kSlots;

std::mutex g_mutex;
Ring g_ring;
uint64_t g_generations = 0;
std::atomic<bool> g_allowed{[] {
    const char* setting = std::getenv("DELOS_VIDEO_GPU_FRAMES");
    return setting == nullptr || std::strcmp(setting, "0") != 0;
}()};
std::atomic<bool> g_enabled{false};
// The GL context the import check passed in, and for which ring
GLXContext g_checked_context = nullptr;
uint64_t g_checked_generation = 0;

void destroyRing(Ring& ring) {
    for (int i = 0; i < ring.exported; ++i) closeVaExport(ring.exports[i]);
    if (ring.context != VA_INVALID_ID) vaDestroyContext(ring.display, ring.context);
    if (ring.config != VA_INVALID_ID) vaDestroyConfig(ring.display, ring.config);
    if (ring.surfacesMade) vaDestroySurfaces(ring.display, ring.surfaces, kSlots + 1);
    if (ring.device != nullptr) av_buffer_unref(&ring.device);
    ring = Ring{};
}

VAProcColorStandardType standardOf(int colorSpace) {
    return colorSpace == COLORSPACE_REC_601 ? VAProcColorStandardBT601
        : (colorSpace == COLORSPACE_REC_2020 ? VAProcColorStandardBT2020 : VAProcColorStandardBT709);
}

/** The video engine draws [source] into [target] as full-range RGB, from the picture's [colour]. */
bool process(const Ring& ring, VASurfaceID source, VASurfaceID target, const VideoColour& colour) {
    VARectangle region{0, 0, static_cast<uint16_t>(ring.width), static_cast<uint16_t>(ring.height)};
    VAProcPipelineParameterBuffer pipeline{};
    pipeline.surface = source;
    pipeline.surface_region = &region;
    pipeline.output_region = &region;
    pipeline.surface_color_standard = standardOf(colour.colorSpace);
    pipeline.input_color_properties.color_range = colour.fullRange ? VA_SOURCE_RANGE_FULL : VA_SOURCE_RANGE_REDUCED;
    // The same standard out as in: only the matrix and the range change. An sRGB output also changes the transfer curve
    // (radeonsi turned limited luma 76 into 62 instead of 70; the import check caught it)
    pipeline.output_color_standard = pipeline.surface_color_standard;
    pipeline.output_color_properties.color_range = VA_SOURCE_RANGE_FULL;
    VABufferID buffer = VA_INVALID_ID;
    if (vaCreateBuffer(ring.display, ring.context, VAProcPipelineParameterBufferType, sizeof(pipeline), 1, &pipeline, &buffer) != VA_STATUS_SUCCESS)
        return false;
    VAStatus status = vaBeginPicture(ring.display, ring.context, target);
    if (status == VA_STATUS_SUCCESS) status = vaRenderPicture(ring.display, ring.context, &buffer, 1);
    if (status == VA_STATUS_SUCCESS) status = vaEndPicture(ring.display, ring.context);
    vaDestroyBuffer(ring.display, buffer);
    // The decoder thread does not wait for the GPU: the drawing thread waits for the slot just before it draws ([waitSlot])
    return status == VA_STATUS_SUCCESS;
}

/**
 * The known picture of the import check: 8x8 blocks of grey levels that change from block to block along both axes, so a wrong
 * tiling reads wrong values; the check samples block centres, where the video engine's filtering cannot blur in a neighbour.
 */
uint8_t probeLuma(int x, int y) { return static_cast<uint8_t>(16 + ((x / 8) * 37 + (y / 8) * 23) % 220); }

/** Fills the probe slot with the known picture, through the same video processing as the frames. */
bool writeProbe(const Ring& ring) {
    VASurfaceID source = VA_INVALID_ID;
    if (vaCreateSurfaces(ring.display, VA_RT_FORMAT_YUV420, ring.width, ring.height, &source, 1, nullptr, 0) != VA_STATUS_SUCCESS) return false;
    VAImageFormat format{};
    format.fourcc = VA_FOURCC_NV12;
    format.byte_order = VA_LSB_FIRST;
    format.bits_per_pixel = 12;
    VAImage image{};
    bool written = false;
    if (vaCreateImage(ring.display, &format, ring.width, ring.height, &image) == VA_STATUS_SUCCESS) {
        uint8_t* pixels = nullptr;
        if (vaMapBuffer(ring.display, image.buf, reinterpret_cast<void**>(&pixels)) == VA_STATUS_SUCCESS) {
            for (int y = 0; y < ring.height; ++y)
                for (int x = 0; x < ring.width; ++x) pixels[image.offsets[0] + static_cast<size_t>(y) * image.pitches[0] + x] = probeLuma(x, y);
            for (int y = 0; y < (ring.height + 1) / 2; ++y)
                std::memset(pixels + image.offsets[1] + static_cast<size_t>(y) * image.pitches[1], 128, static_cast<size_t>((ring.width + 1) / 2 * 2));
            vaUnmapBuffer(ring.display, image.buf);
            written = vaPutImage(ring.display, source, image.image_id, 0, 0, ring.width, ring.height, 0, 0, ring.width, ring.height) == VA_STATUS_SUCCESS;
        }
        vaDestroyImage(ring.display, image.image_id);
    }
    written = written && process(ring, source, ring.surfaces[kProbe], VideoColour{COLORSPACE_REC_709, false}) &&
        vaSyncSurface(ring.display, ring.surfaces[kProbe]) == VA_STATUS_SUCCESS;
    vaDestroySurfaces(ring.display, &source, 1);
    return written;
}

/** Whether the VA driver offers video processing at all (nvidia-vaapi-driver, for one, does not). */
bool hasVideoProcessing(VADisplay display) {
    std::vector<VAEntrypoint> entrypoints(static_cast<size_t>(std::max(vaMaxNumEntrypoints(display), 1)));
    int count = 0;
    if (vaQueryConfigEntrypoints(display, VAProfileNone, entrypoints.data(), &count) != VA_STATUS_SUCCESS) return false;
    return std::find(entrypoints.begin(), entrypoints.begin() + count, VAEntrypointVideoProc) != entrypoints.begin() + count;
}

/** RGBX slots of [width]x[height] on [display], each exported once for the window's GL. Returns why it cannot, or null. */
const char* createRing(Ring& ring, VADisplay display, AVBufferRef* device, int width, int height) {
    if (!hasVideoProcessing(display)) return "the VA-API driver has no video processing (VAEntrypointVideoProc)";
    ring.display = display;
    ring.device = av_buffer_ref(device);
    ring.width = width;
    ring.height = height;
    // Linear rows: GL imports a linear surface without guessing its tiling (the tiled layout read back wrong on radeonsi)
    uint64_t linear = DRM_FORMAT_MOD_LINEAR;
    VADRMFormatModifierList modifiers{1, &linear};
    VASurfaceAttrib attributes[2]{};
    attributes[0].type = VASurfaceAttribPixelFormat;
    attributes[0].flags = VA_SURFACE_ATTRIB_SETTABLE;
    attributes[0].value.type = VAGenericValueTypeInteger;
    attributes[0].value.value.i = VA_FOURCC_RGBX;
    attributes[1].type = VASurfaceAttribDRMFormatModifiers;
    attributes[1].flags = VA_SURFACE_ATTRIB_SETTABLE;
    attributes[1].value.type = VAGenericValueTypePointer;
    attributes[1].value.value.p = &modifiers;
    if (ring.device == nullptr ||
        vaCreateSurfaces(display, VA_RT_FORMAT_RGB32, width, height, ring.surfaces, kSlots + 1, attributes, 2) != VA_STATUS_SUCCESS)
        return "the VA-API driver cannot make RGBX surfaces";
    ring.surfacesMade = true;
    if (vaCreateConfig(display, VAProfileNone, VAEntrypointVideoProc, nullptr, 0, &ring.config) != VA_STATUS_SUCCESS ||
        vaCreateContext(display, ring.config, width, height, VA_PROGRESSIVE, ring.surfaces, kSlots + 1, &ring.context) != VA_STATUS_SUCCESS)
        return "the VA-API video processing context could not be made";
    for (int i = 0; i < kSlots + 1; ++i) {
        if (!exportVaSurface(display, ring.surfaces[i], ring.exports[i])) return "the RGB surfaces cannot be exported as dma-buf";
        ++ring.exported;
        const auto& layer = ring.exports[i].layers[0];
        // One RGBX plane, R G B X in memory: the GL texture's RGBA8
        if (ring.exports[i].nb_objects != 1 || layer.nb_planes != 1 || layer.format != DRM_FORMAT_XBGR8888) {
            std::fprintf(stderr, "[DELOS GL frames] the video engine's RGB surfaces export as format=%08x planes=%d objects=%d\n",
                layer.format, layer.nb_planes, ring.exports[i].nb_objects);
            return "the RGB surfaces export in an unexpected layout";
        }
    }
    if (!writeProbe(ring)) return "the video processing of a known picture failed";
    ring.generation = ++g_generations;
    return nullptr;
}

// GL entry points beyond GL 1.1, from the GL library Skiko uses
struct GlFunctions {
    PFNGLGETSTRINGIPROC getStringi = nullptr;
    PFNGLCREATEMEMORYOBJECTSEXTPROC createMemoryObjects = nullptr;
    PFNGLMEMORYOBJECTPARAMETERIVEXTPROC memoryObjectParameteriv = nullptr;
    PFNGLIMPORTMEMORYFDEXTPROC importMemoryFd = nullptr;
    PFNGLTEXSTORAGEMEM2DEXTPROC texStorageMem2D = nullptr;
    PFNGLDELETEMEMORYOBJECTSEXTPROC deleteMemoryObjects = nullptr;
    PFNGLGENFRAMEBUFFERSPROC genFramebuffers = nullptr;
    PFNGLBINDFRAMEBUFFERPROC bindFramebuffer = nullptr;
    PFNGLFRAMEBUFFERTEXTURE2DPROC framebufferTexture2D = nullptr;
    PFNGLCHECKFRAMEBUFFERSTATUSPROC checkFramebufferStatus = nullptr;
    PFNGLDELETEFRAMEBUFFERSPROC deleteFramebuffers = nullptr;
};
GlFunctions g_gl;
bool g_gl_loaded = false;

template <typename T> void load(T& function, const char* name) {
    function = reinterpret_cast<T>(glXGetProcAddressARB(reinterpret_cast<const GLubyte*>(name)));
}

bool loadGl() {
    if (g_gl_loaded) return true;
    load(g_gl.getStringi, "glGetStringi");
    load(g_gl.createMemoryObjects, "glCreateMemoryObjectsEXT");
    load(g_gl.memoryObjectParameteriv, "glMemoryObjectParameterivEXT");
    load(g_gl.importMemoryFd, "glImportMemoryFdEXT");
    load(g_gl.texStorageMem2D, "glTexStorageMem2DEXT");
    load(g_gl.deleteMemoryObjects, "glDeleteMemoryObjectsEXT");
    load(g_gl.genFramebuffers, "glGenFramebuffers");
    load(g_gl.bindFramebuffer, "glBindFramebuffer");
    load(g_gl.framebufferTexture2D, "glFramebufferTexture2D");
    load(g_gl.checkFramebufferStatus, "glCheckFramebufferStatus");
    load(g_gl.deleteFramebuffers, "glDeleteFramebuffers");
    g_gl_loaded = g_gl.getStringi && g_gl.createMemoryObjects && g_gl.memoryObjectParameteriv && g_gl.importMemoryFd &&
        g_gl.texStorageMem2D && g_gl.deleteMemoryObjects && g_gl.genFramebuffers && g_gl.bindFramebuffer &&
        g_gl.framebufferTexture2D && g_gl.checkFramebufferStatus && g_gl.deleteFramebuffers;
    return g_gl_loaded;
}

bool hasMemoryObjectFd() {
    GLint count = 0;
    glGetIntegerv(GL_NUM_EXTENSIONS, &count);
    for (GLint i = 0; i < count; ++i) {
        const auto* name = reinterpret_cast<const char*>(g_gl.getStringi(GL_EXTENSIONS, static_cast<GLuint>(i)));
        if (name != nullptr && std::strcmp(name, "GL_EXT_memory_object_fd") == 0) return true;
    }
    return false;
}

/** A GL texture over the exported surface [exported] (the surface's own memory: no copy), 0 when GL refuses it. */
GLuint importTexture(const AVDRMFrameDescriptor& exported, int width, int height) {
    while (glGetError() != GL_NO_ERROR) {}
    GLint previous = 0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &previous);
    GLuint memory = 0;
    g_gl.createMemoryObjects(1, &memory);
    // A linear surface is imported as plain rows; a tiled one takes its layout from the memory's own metadata
    const GLint dedicated = exported.objects[0].format_modifier == DRM_FORMAT_MOD_LINEAR ? GL_FALSE : GL_TRUE;
    g_gl.memoryObjectParameteriv(memory, GL_DEDICATED_MEMORY_OBJECT_EXT, &dedicated);
    const int fd = dup(exported.objects[0].fd); // GL owns the copy once the import succeeds
    g_gl.importMemoryFd(memory, exported.objects[0].size, GL_HANDLE_TYPE_OPAQUE_FD_EXT, fd);
    bool failed = glGetError() != GL_NO_ERROR;
    if (failed) close(fd);
    GLuint texture = 0;
    if (!failed) {
        glGenTextures(1, &texture);
        glBindTexture(GL_TEXTURE_2D, texture);
        g_gl.texStorageMem2D(GL_TEXTURE_2D, 1, GL_RGBA8, width, height, memory, exported.layers[0].planes[0].offset);
        failed = glGetError() != GL_NO_ERROR;
        glBindTexture(GL_TEXTURE_2D, static_cast<GLuint>(previous));
    }
    g_gl.deleteMemoryObjects(1, &memory); // the texture keeps the memory
    if (failed && texture != 0) {
        glDeleteTextures(1, &texture);
        texture = 0;
    }
    return texture;
}

/** Imports the probe slot and reads it back at points spread over the picture: the import shows what the video engine wrote. */
bool importShowsThePicture(const Ring& ring) {
    const GLuint texture = importTexture(ring.exports[kProbe], ring.width, ring.height);
    if (texture == 0) return false;
    GLint previousRead = 0;
    GLint previousDraw = 0;
    GLint previousPackBuffer = 0;
    GLint previousAlignment = 4;
    GLint previousRowLength = 0;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &previousRead);
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING, &previousDraw);
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING, &previousPackBuffer);
    glGetIntegerv(GL_PACK_ALIGNMENT, &previousAlignment);
    glGetIntegerv(GL_PACK_ROW_LENGTH, &previousRowLength);
    GLuint framebuffer = 0;
    g_gl.genFramebuffers(1, &framebuffer);
    g_gl.bindFramebuffer(GL_FRAMEBUFFER, framebuffer);
    g_gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
    bool matches = g_gl.checkFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
    if (matches) {
        auto bindBuffer = reinterpret_cast<PFNGLBINDBUFFERPROC>(glXGetProcAddressARB(reinterpret_cast<const GLubyte*>("glBindBuffer")));
        if (bindBuffer != nullptr) bindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        glPixelStorei(GL_PACK_ALIGNMENT, 1);
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        for (int row = 0; row < 4 && matches; ++row) {
            for (int column = 0; column < 4 && matches; ++column) {
                const int x = std::min(ring.width / 8 - 1, column * (ring.width / 8 - 1) / 3 + (row % 2)) * 8 + 4;
                const int y = std::min(ring.height / 8 - 1, row * (ring.height / 8 - 1) / 3 + (column % 2)) * 8 + 4;
                uint8_t pixel[4]{};
                glReadPixels(x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
                // Limited-range grey to full range
                const int expected = std::clamp(static_cast<int>(std::lround((probeLuma(x, y) - 16) * 255.0 / 219.0)), 0, 255);
                for (int channel = 0; channel < 3; ++channel) matches = matches && std::abs(pixel[channel] - expected) <= 4;
                if (!matches) {
                    std::fprintf(stderr, "[DELOS GL frames] import check: at %d,%d the window's GL reads %d,%d,%d where the video engine wrote %d\n",
                        x, y, pixel[0], pixel[1], pixel[2], expected);
                }
            }
        }
        glPixelStorei(GL_PACK_ALIGNMENT, previousAlignment);
        glPixelStorei(GL_PACK_ROW_LENGTH, previousRowLength);
        if (bindBuffer != nullptr) bindBuffer(GL_PIXEL_PACK_BUFFER, static_cast<GLuint>(previousPackBuffer));
    }
    g_gl.bindFramebuffer(GL_READ_FRAMEBUFFER, static_cast<GLuint>(previousRead));
    g_gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, static_cast<GLuint>(previousDraw));
    g_gl.deleteFramebuffers(1, &framebuffer);
    glDeleteTextures(1, &texture);
    return matches && glGetError() == GL_NO_ERROR;
}
} // namespace

void setAllowed(bool allowed) { g_allowed.store(allowed); }

void enable() {
    g_enabled.store(g_allowed.load());
    std::fprintf(stderr, "[DELOS GL frames] VA-API frames to the window's GL without a CPU copy: %s\n",
        g_enabled.load() ? "on (when the decoder and the window's GL allow it)" : "off (DELOS_VIDEO_GPU_FRAMES=0)");
}

void disable(const char* reason) {
    if (g_enabled.exchange(false)) std::fprintf(stderr, "[DELOS GL frames] off for this session, frames go through the CPU: %s\n", reason);
}

bool enabled() { return g_enabled.load(); }

int convert(const AVFrame* frame, int streamColorSpace, uint64_t& generation, int preferredSlot) {
    if (!g_enabled.load() || frame == nullptr || frame->format != AV_PIX_FMT_VAAPI || frame->hw_frames_ctx == nullptr) return -1;
    auto* frames = reinterpret_cast<AVHWFramesContext*>(frame->hw_frames_ctx->data);
    auto* va = reinterpret_cast<AVVAAPIDeviceContext*>(frames->device_ctx->hwctx);
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ring.display != va->display || g_ring.width != frame->width || g_ring.height != frame->height || g_ring.generation == 0) {
        destroyRing(g_ring);
        if (const char* refusal = createRing(g_ring, va->display, frames->device_ref, frame->width, frame->height)) {
            destroyRing(g_ring);
            disable(refusal);
            return -1;
        }
    }
    const int slot = preferredSlot >= 0 ? preferredSlot : g_ring.next;
    g_ring.next = (g_ring.next + 1) % kSlots;
    const auto source = static_cast<VASurfaceID>(reinterpret_cast<uintptr_t>(frame->data[3]));
    if (!process(g_ring, source, g_ring.surfaces[slot], frameColour(frame, streamColorSpace))) {
        disable("video processing of a frame failed");
        return -1;
    }
    generation = g_ring.generation;
    return slot;
}

void reset() {
    std::lock_guard<std::mutex> lock(g_mutex);
    destroyRing(g_ring);
}

void waitSlot(uint64_t generation, int slot) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (generation != g_ring.generation || slot < 0 || slot >= kSlots) return;
    vaSyncSurface(g_ring.display, g_ring.surfaces[slot]);
}

int importSlot(uint64_t generation, int slot) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (generation != g_ring.generation || slot < 0 || slot >= kSlots) return 0;
    const GLXContext context = glXGetCurrentContext();
    if (context == nullptr || !loadGl()) return -1;
    if (context != g_checked_context || generation != g_checked_generation) {
        if (!hasMemoryObjectFd()) {
            std::fprintf(stderr, "[DELOS GL frames] the window's GL has no GL_EXT_memory_object_fd\n");
            return -1;
        }
        if (!importShowsThePicture(g_ring)) return -1;
        g_checked_context = context;
        g_checked_generation = generation;
        std::fprintf(stderr, "[DELOS GL frames] the window's GL reads the video engine's %dx%d RGB surfaces as they are (import check passed)\n",
            g_ring.width, g_ring.height);
    }
    const GLuint texture = importTexture(g_ring.exports[slot], g_ring.width, g_ring.height);
    return texture == 0 ? -1 : static_cast<int>(texture);
}
} // namespace DelosGlFrames

namespace {
// The pipeline smoke's offscreen context (a 16x16 pbuffer: Skia draws into its own render targets).
Display* g_offscreen_display = nullptr;
GLXContext g_offscreen_context = nullptr;
GLXPbuffer g_offscreen_pbuffer = 0;

void releaseOffscreen() {
    if (g_offscreen_display == nullptr) return;
    glXMakeContextCurrent(g_offscreen_display, None, None, nullptr);
    if (g_offscreen_pbuffer != 0) glXDestroyPbuffer(g_offscreen_display, g_offscreen_pbuffer);
    if (g_offscreen_context != nullptr) glXDestroyContext(g_offscreen_display, g_offscreen_context);
    XCloseDisplay(g_offscreen_display);
    g_offscreen_display = nullptr;
    g_offscreen_context = nullptr;
    g_offscreen_pbuffer = 0;
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeWaitSlot(JNIEnv*, jobject, jlong generation, jint slot) {
    DelosGlFrames::waitSlot(static_cast<uint64_t>(generation), slot);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeImportSlot(JNIEnv*, jobject, jlong generation, jint slot) {
    return DelosGlFrames::importSlot(static_cast<uint64_t>(generation), slot);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeDisable(JNIEnv* env, jobject, jstring reason) {
    const char* text = reason == nullptr ? nullptr : env->GetStringUTFChars(reason, nullptr);
    DelosGlFrames::disable(text != nullptr ? text : "the window could not draw them");
    if (text != nullptr) env->ReleaseStringUTFChars(reason, text);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeSetAllowed(JNIEnv*, jobject, jboolean allowed) {
    DelosGlFrames::setAllowed(allowed == JNI_TRUE);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeCurrentGlContext(JNIEnv*, jobject) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(glXGetCurrentContext()));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeMakeOffscreenGlCurrent(JNIEnv*, jobject) {
    releaseOffscreen();
    g_offscreen_display = XOpenDisplay(nullptr);
    if (g_offscreen_display == nullptr) return JNI_FALSE;
    const int attributes[] = {GLX_DRAWABLE_TYPE, GLX_PBUFFER_BIT, GLX_RENDER_TYPE, GLX_RGBA_BIT,
        GLX_RED_SIZE, 8, GLX_GREEN_SIZE, 8, GLX_BLUE_SIZE, 8, GLX_ALPHA_SIZE, 8, GLX_STENCIL_SIZE, 8, None};
    int count = 0;
    GLXFBConfig* configs = glXChooseFBConfig(g_offscreen_display, DefaultScreen(g_offscreen_display), attributes, &count);
    if (configs == nullptr || count == 0) {
        if (configs != nullptr) XFree(configs);
        releaseOffscreen();
        return JNI_FALSE;
    }
    const int pbuffer[] = {GLX_PBUFFER_WIDTH, 16, GLX_PBUFFER_HEIGHT, 16, None};
    g_offscreen_context = glXCreateNewContext(g_offscreen_display, configs[0], GLX_RGBA_TYPE, nullptr, True);
    if (g_offscreen_context != nullptr) g_offscreen_pbuffer = glXCreatePbuffer(g_offscreen_display, configs[0], pbuffer);
    XFree(configs);
    if (g_offscreen_context == nullptr || g_offscreen_pbuffer == 0 ||
        !glXMakeContextCurrent(g_offscreen_display, g_offscreen_pbuffer, g_offscreen_pbuffer, g_offscreen_context)) {
        releaseOffscreen();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeVideoFrames_nativeReleaseOffscreenGl(JNIEnv*, jobject) {
    releaseOffscreen();
}
