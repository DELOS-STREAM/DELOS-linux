// SPDX-License-Identifier: GPL-3.0-or-later
// EGL/DMA-BUF presentation follows the public renderer architecture used by
// Moonlight Qt (GPL-3.0-or-later): ref-count decoded frames, export VA surfaces
// as composed DRM PRIME layers, import plane metadata/modifiers through
// EGL_EXT_image_dma_buf_import, then sample the EGLImage in GLES. This compact
// Linux implementation is independent of Qt. See the Moonlight Qt attribution
// and license notices shipped with DELOS.
#include "egl_dma_buf_renderer.h"

#include <SDL.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <drm_fourcc.h>
extern "C" {
#include <libavutil/frame.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_drm.h>
#include <libavutil/hwcontext_vaapi.h>
#include <va/va.h>
#include <va/va_drmcommon.h>
}

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <sys/resource.h>
#include <string>
#include <thread>
#include <unistd.h>
#include <vector>

#ifndef DRM_FORMAT_MOD_INVALID
#define DRM_FORMAT_MOD_INVALID ((1ULL << 56) - 1)
#endif

namespace DelosEglVideo {
bool renderNewest();
namespace {
using Clock = std::chrono::steady_clock;
constexpr size_t INPUT_QUEUE_LIMIT = 2;
constexpr size_t GPU_FRAME_LIMIT = 4;

struct InputFrame { AVFrame* frame = nullptr; Clock::time_point queuedAt; uint64_t id = 0; };
struct GpuFrame {
    AVFrame* frame = nullptr;
    AVDRMFrameDescriptor* descriptor = nullptr;
    EGLImageKHR image = EGL_NO_IMAGE_KHR;
    EGLSyncKHR fence = EGL_NO_SYNC_KHR;
    Clock::time_point submittedAt;
};

std::mutex queueMutex;
std::deque<InputFrame> inputQueue;
std::deque<GpuFrame> inFlight;
SDL_Window* window = nullptr;
SDL_GLContext context = nullptr;
std::thread::id ownerThread;
std::thread::id renderThreadId;
std::thread renderThread;
std::condition_variable queueChanged;
std::condition_variable rendererReady;
std::mutex rendererReadyMutex;
bool rendererReadyDone = false;
bool rendererReadyOk = false;
std::string rendererReadyError;
EGLDisplay display = EGL_NO_DISPLAY;
EGLContext eglContext = EGL_NO_CONTEXT;
EGLSurface eglSurface = EGL_NO_SURFACE;
PFNEGLCREATEIMAGEKHRPROC createImage = nullptr;
PFNEGLDESTROYIMAGEKHRPROC destroyImage = nullptr;
PFNEGLCREATESYNCKHRPROC createSync = nullptr;
PFNEGLDESTROYSYNCKHRPROC destroySync = nullptr;
PFNEGLCLIENTWAITSYNCKHRPROC clientWaitSync = nullptr;
PFNGLEGLIMAGETARGETTEXTURE2DOESPROC imageTargetTexture = nullptr;
GLuint program = 0;
GLuint texture = 0;
GLint textureUniform = -1;
int streamWidth = 0, streamHeight = 0, targetFps = 60;
std::atomic<bool> running{false};
std::atomic<bool> failed{false};
uint64_t nextFrameId = 0, renderedCount = 0, mappedCount = 0, importFailures = 0, renderFailures = 0;
std::atomic<uint64_t> submittedCount{0}, droppedCount{0};
uint64_t latencyTotalUs = 0, latencySamples = 0;
double intervalErrorTotalMs = 0.0;
uint64_t intervalSamples = 0;
Clock::time_point startedAt{}, lastPresent{}, metricsWindowStarted{};

bool extensionPresent(const char* extensions, const char* name) {
    if (!extensions || !name || !*name) return false;
    const size_t n = std::strlen(name);
    const char* cursor = extensions;
    while ((cursor = std::strstr(cursor, name)) != nullptr) {
        if ((cursor == extensions || cursor[-1] == ' ') && (cursor[n] == '\0' || cursor[n] == ' ')) return true;
        cursor += n;
    }
    return false;
}

bool onOwner(const char* operation) {
    if (std::this_thread::get_id() == ownerThread) return true;
    std::fprintf(stderr, "[DELOS EGL] rejected %s from non-window-owner thread\n", operation);
    return false;
}

unsigned long long threadId(const std::thread::id& id) {
    return static_cast<unsigned long long>(std::hash<std::thread::id>{}(id));
}

std::string sdlGlError(const char* operation) {
    const char* raw = SDL_GetError();
    const std::string sdl = raw ? raw : "no SDL error detail";
    // SDL's EGL backend consumes eglGetError() while building its message. Keep
    // that message as the authoritative error; a later EGL_SUCCESS is not the
    // error from the failed call.
    return std::string(operation) + " failed: " + sdl;
}

void freeInputFrame(InputFrame& queued) {
    if (queued.frame) av_frame_free(&queued.frame);
}

void freeGpuFrame(GpuFrame& frame) {
    if (frame.fence != EGL_NO_SYNC_KHR && destroySync) destroySync(display, frame.fence);
    if (frame.image != EGL_NO_IMAGE_KHR && destroyImage) destroyImage(display, frame.image);
    if (frame.descriptor) {
        for (int i = 0; i < frame.descriptor->nb_objects; ++i) {
            if (frame.descriptor->objects[i].fd >= 0) close(frame.descriptor->objects[i].fd);
        }
        delete frame.descriptor;
    }
    if (frame.frame) av_frame_free(&frame.frame);
}

void drainFrames(bool waitForGpu) {
    if (waitForGpu && display != EGL_NO_DISPLAY && eglContext != EGL_NO_CONTEXT) glFinish();
    for (auto& frame : inFlight) freeGpuFrame(frame);
    inFlight.clear();
    std::lock_guard<std::mutex> lock(queueMutex);
    while (!inputQueue.empty()) { freeInputFrame(inputQueue.front()); inputQueue.pop_front(); }
}

GLuint compileShader(GLenum type, const char* source) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint okay = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &okay);
    if (okay != GL_TRUE) {
        GLint length = 0; glGetShaderiv(shader, GL_INFO_LOG_LENGTH, &length);
        std::string log(static_cast<size_t>(std::max(length, 1)), '\0');
        glGetShaderInfoLog(shader, length, nullptr, log.data());
        std::fprintf(stderr, "[DELOS EGL] shader compile failed: %s\n", log.c_str());
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

bool makeProgram() {
    static constexpr char vertexSource[] =
        "attribute vec2 aPosition; attribute vec2 aTexCoord; varying vec2 vTexCoord;"
        "void main(){vTexCoord=aTexCoord;gl_Position=vec4(aPosition,0.0,1.0);}";
    static constexpr char fragmentSource[] =
        "#extension GL_OES_EGL_image_external : require\n"
        "precision mediump float; varying vec2 vTexCoord; uniform samplerExternalOES uTexture;"
        "void main(){gl_FragColor=texture2D(uTexture,vTexCoord);}";
    const GLuint vertex = compileShader(GL_VERTEX_SHADER, vertexSource);
    const GLuint fragment = compileShader(GL_FRAGMENT_SHADER, fragmentSource);
    if (!vertex || !fragment) { if (vertex) glDeleteShader(vertex); if (fragment) glDeleteShader(fragment); return false; }
    program = glCreateProgram();
    glAttachShader(program, vertex); glAttachShader(program, fragment);
    glBindAttribLocation(program, 0, "aPosition"); glBindAttribLocation(program, 1, "aTexCoord");
    glLinkProgram(program);
    glDeleteShader(vertex); glDeleteShader(fragment);
    GLint okay = GL_FALSE; glGetProgramiv(program, GL_LINK_STATUS, &okay);
    if (okay != GL_TRUE) {
        GLint length = 0; glGetProgramiv(program, GL_INFO_LOG_LENGTH, &length);
        std::string log(static_cast<size_t>(std::max(length, 1)), '\0');
        glGetProgramInfoLog(program, length, nullptr, log.data());
        std::fprintf(stderr, "[DELOS EGL] shader link failed: %s\n", log.c_str());
        glDeleteProgram(program); program = 0; return false;
    }
    textureUniform = glGetUniformLocation(program, "uTexture");
    glGenTextures(1, &texture);
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    imageTargetTexture = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(eglGetProcAddress("glEGLImageTargetTexture2DOES"));
    return texture != 0 && textureUniform >= 0 && imageTargetTexture != nullptr && glGetError() == GL_NO_ERROR;
}

bool initializeWindow(int width, int height, bool hidden, std::string& failure) {
    if (SDL_InitSubSystem(SDL_INIT_VIDEO) != 0) { failure = std::string("SDL_InitSubSystem: ") + SDL_GetError(); return false; }
#if defined(SDL_HINT_VIDEO_X11_FORCE_EGL)
    SDL_SetHint(SDL_HINT_VIDEO_X11_FORCE_EGL, "1");
#endif
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 2);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 0);
    SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1);
    SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, 0);
    SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, 0);
    Uint32 flags = SDL_WINDOW_OPENGL | SDL_WINDOW_ALLOW_HIGHDPI | SDL_WINDOW_RESIZABLE;
    if (hidden) flags |= SDL_WINDOW_HIDDEN;
    else flags |= SDL_WINDOW_FULLSCREEN_DESKTOP;
    window = SDL_CreateWindow("DELOS — Game Stream", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, width, height, flags);
    if (!window) { failure = std::string("SDL_CreateWindow: ") + SDL_GetError(); return false; }
    context = SDL_GL_CreateContext(window);
    if (!context) { failure = sdlGlError("SDL_GL_CreateContext"); return false; }
    // SDL_GL_CreateContext makes the new context current on this thread. Avoid
    // a redundant EGL make-current call, which can fail with EGL_BAD_ACCESS
    // when another toolkit context is current on this thread.
    if (SDL_GL_GetCurrentContext() != context && SDL_GL_MakeCurrent(window, context) != 0) {
        failure = sdlGlError("SDL_GL_MakeCurrent during initialization");
        return false;
    }
    display = eglGetCurrentDisplay();
    eglContext = eglGetCurrentContext();
    eglSurface = eglGetCurrentSurface(EGL_DRAW);
    if (display == EGL_NO_DISPLAY || eglContext == EGL_NO_CONTEXT || eglSurface == EGL_NO_SURFACE) {
        failure = "SDL created a context but EGL display/context/draw surface query returned a null handle";
        return false;
    }
    const char* eglExtensions = eglQueryString(display, EGL_EXTENSIONS);
    const char* glExtensions = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
    if (!extensionPresent(eglExtensions, "EGL_EXT_image_dma_buf_import") ||
        !extensionPresent(glExtensions, "GL_OES_EGL_image_external")) {
        failure = "required EGL DMA-BUF or GLES external-texture extension is absent";
        return false;
    }
    createImage = reinterpret_cast<PFNEGLCREATEIMAGEKHRPROC>(eglGetProcAddress("eglCreateImageKHR"));
    destroyImage = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(eglGetProcAddress("eglDestroyImageKHR"));
    createSync = reinterpret_cast<PFNEGLCREATESYNCKHRPROC>(eglGetProcAddress("eglCreateSyncKHR"));
    destroySync = reinterpret_cast<PFNEGLDESTROYSYNCKHRPROC>(eglGetProcAddress("eglDestroySyncKHR"));
    clientWaitSync = reinterpret_cast<PFNEGLCLIENTWAITSYNCKHRPROC>(eglGetProcAddress("eglClientWaitSyncKHR"));
    if (!createImage || !destroyImage) { failure = "eglCreateImageKHR/eglDestroyImageKHR entrypoints are unavailable"; return false; }
    const bool modifiers = extensionPresent(eglExtensions, "EGL_EXT_image_dma_buf_import_modifiers");
    const char* vendor = eglQueryString(display, EGL_VENDOR);
    std::fprintf(stderr, "[DELOS EGL] context initialized ownerThread=%llu setupThread=%llu SDL driver=%s EGL vendor=%s version=%s modifiers=%s GLES=%s vsync=%s\n",
        threadId(ownerThread), threadId(std::this_thread::get_id()),
        SDL_GetCurrentVideoDriver() ? SDL_GetCurrentVideoDriver() : "unknown",
        vendor ? vendor : "unknown", eglQueryString(display, EGL_VERSION), modifiers ? "available" : "unavailable",
        reinterpret_cast<const char*>(glGetString(GL_VERSION)), SDL_GL_SetSwapInterval(1) == 0 ? "enabled" : "unavailable");
    if (!makeProgram()) { failure = "GLES shader/texture initialization failed"; return false; }
    // SDL_GL_CreateContext binds on the creating thread. Release it before
    // handing context ownership to the dedicated presentation thread.
    if (SDL_GL_MakeCurrent(window, nullptr) != 0) {
        failure = sdlGlError("SDL_GL_MakeCurrent(detach after setup)");
        return false;
    }
    std::fprintf(stderr, "[DELOS EGL] context detached after setup ownerThread=%llu; presentation will bind on rendererThread\n", threadId(ownerThread));
    return true;
}

void rendererLoop() {
    renderThreadId = std::this_thread::get_id();
    std::string bindError;
    const bool bound = SDL_GL_MakeCurrent(window, context) == 0;
    if (!bound) bindError = sdlGlError("SDL_GL_MakeCurrent(renderer thread)");
    {
        std::lock_guard<std::mutex> lock(rendererReadyMutex);
        rendererReadyOk = bound;
        rendererReadyError = bindError;
        rendererReadyDone = true;
    }
    rendererReady.notify_one();
    if (!bound) return;
    std::fprintf(stderr, "[DELOS EGL] context current rendererThread=%llu windowOwnerThread=%llu display=%p context=%p surface=%p\n",
        threadId(renderThreadId), threadId(ownerThread), (void*)eglGetCurrentDisplay(),
        (void*)eglGetCurrentContext(), (void*)eglGetCurrentSurface(EGL_DRAW));
    while (running.load(std::memory_order_acquire)) {
        {
            std::unique_lock<std::mutex> lock(queueMutex);
            queueChanged.wait_for(lock, std::chrono::milliseconds(100), [] {
                return !running.load(std::memory_order_acquire) || !inputQueue.empty();
            });
        }
        if (!running.load(std::memory_order_acquire)) break;
        if (!renderNewest()) {
            failed.store(true, std::memory_order_release);
            running.store(false, std::memory_order_release);
            break;
        }
    }
    drainFrames(true);
    if (texture) glDeleteTextures(1, &texture);
    if (program) glDeleteProgram(program);
    texture = program = 0; textureUniform = -1;
    if (SDL_GL_MakeCurrent(window, nullptr) != 0)
        std::fprintf(stderr, "[DELOS EGL] context detach failed on renderer thread: %s\n", SDL_GetError());
    std::fprintf(stderr, "[DELOS EGL] renderer thread detached context thread=%llu rendered=%llu dropped=%llu\n",
        threadId(renderThreadId), static_cast<unsigned long long>(renderedCount),
        static_cast<unsigned long long>(droppedCount.load()));
}

bool exportVaSurface(const AVFrame* source, GpuFrame& output) {
    if (!source || source->format != AV_PIX_FMT_VAAPI || !source->hw_frames_ctx) return false;
    AVHWFramesContext* frames = reinterpret_cast<AVHWFramesContext*>(source->hw_frames_ctx->data);
    if (!frames || frames->format != AV_PIX_FMT_VAAPI || frames->sw_format != AV_PIX_FMT_NV12) return false;
    AVVAAPIDeviceContext* va = reinterpret_cast<AVVAAPIDeviceContext*>(frames->device_ctx->hwctx);
    if (!va || !va->display) return false;
    const VASurfaceID surface = static_cast<VASurfaceID>(reinterpret_cast<uintptr_t>(source->data[3]));
    auto* descriptor = new AVDRMFrameDescriptor{};
    VADRMPRIMESurfaceDescriptor prime{};
    VAStatus result = vaExportSurfaceHandle(va->display, surface, VA_SURFACE_ATTRIB_MEM_TYPE_DRM_PRIME_2,
        VA_EXPORT_SURFACE_READ_ONLY | VA_EXPORT_SURFACE_COMPOSED_LAYERS, &prime);
    if (result != VA_STATUS_SUCCESS) {
        delete descriptor;
        std::fprintf(stderr, "[DELOS EGL] VA surface export failed status=%d\n", result);
        return false;
    }
    result = vaSyncSurface(va->display, surface);
    if (result != VA_STATUS_SUCCESS) {
        for (uint32_t i = 0; i < prime.num_objects; ++i) close(prime.objects[i].fd);
        delete descriptor;
        std::fprintf(stderr, "[DELOS EGL] VA surface sync failed status=%d\n", result);
        return false;
    }
    if (prime.num_objects > AV_DRM_MAX_PLANES || prime.num_layers != 1 || prime.layers[0].num_planes > AV_DRM_MAX_PLANES) {
        for (uint32_t i = 0; i < prime.num_objects; ++i) close(prime.objects[i].fd);
        delete descriptor; return false;
    }
    descriptor->nb_objects = static_cast<int>(prime.num_objects);
    for (uint32_t i = 0; i < prime.num_objects; ++i) {
        descriptor->objects[i] = {prime.objects[i].fd, prime.objects[i].size, prime.objects[i].drm_format_modifier};
    }
    descriptor->nb_layers = 1;
    auto& layer = descriptor->layers[0];
    layer.format = prime.layers[0].drm_format;
    layer.nb_planes = static_cast<int>(prime.layers[0].num_planes);
    for (uint32_t i = 0; i < prime.layers[0].num_planes; ++i) {
        layer.planes[i] = {static_cast<int>(prime.layers[0].object_index[i]), prime.layers[0].offset[i], prime.layers[0].pitch[i]};
    }
    if (layer.format != DRM_FORMAT_NV12 || layer.nb_planes != 2) {
        for (int i = 0; i < descriptor->nb_objects; ++i) close(descriptor->objects[i].fd);
        delete descriptor; return false;
    }

    std::vector<EGLint> attrs = {EGL_LINUX_DRM_FOURCC_EXT, static_cast<EGLint>(layer.format),
        EGL_WIDTH, source->width, EGL_HEIGHT, source->height, EGL_IMAGE_PRESERVED_KHR, EGL_TRUE};
    const EGLint fdKeys[] = {EGL_DMA_BUF_PLANE0_FD_EXT, EGL_DMA_BUF_PLANE1_FD_EXT, EGL_DMA_BUF_PLANE2_FD_EXT, EGL_DMA_BUF_PLANE3_FD_EXT};
    const EGLint offsetKeys[] = {EGL_DMA_BUF_PLANE0_OFFSET_EXT, EGL_DMA_BUF_PLANE1_OFFSET_EXT, EGL_DMA_BUF_PLANE2_OFFSET_EXT, EGL_DMA_BUF_PLANE3_OFFSET_EXT};
    const EGLint pitchKeys[] = {EGL_DMA_BUF_PLANE0_PITCH_EXT, EGL_DMA_BUF_PLANE1_PITCH_EXT, EGL_DMA_BUF_PLANE2_PITCH_EXT, EGL_DMA_BUF_PLANE3_PITCH_EXT};
    const EGLint modLoKeys[] = {EGL_DMA_BUF_PLANE0_MODIFIER_LO_EXT, EGL_DMA_BUF_PLANE1_MODIFIER_LO_EXT, EGL_DMA_BUF_PLANE2_MODIFIER_LO_EXT, EGL_DMA_BUF_PLANE3_MODIFIER_LO_EXT};
    const EGLint modHiKeys[] = {EGL_DMA_BUF_PLANE0_MODIFIER_HI_EXT, EGL_DMA_BUF_PLANE1_MODIFIER_HI_EXT, EGL_DMA_BUF_PLANE2_MODIFIER_HI_EXT, EGL_DMA_BUF_PLANE3_MODIFIER_HI_EXT};
    const bool modifiers = extensionPresent(eglQueryString(display, EGL_EXTENSIONS), "EGL_EXT_image_dma_buf_import_modifiers");
    for (int i = 0; i < layer.nb_planes; ++i) {
        const auto& plane = layer.planes[i];
        if (plane.object_index < 0 || plane.object_index >= descriptor->nb_objects) {
            for (int j = 0; j < descriptor->nb_objects; ++j) close(descriptor->objects[j].fd);
            delete descriptor; return false;
        }
        const auto& object = descriptor->objects[plane.object_index];
        if (!modifiers && object.format_modifier != DRM_FORMAT_MOD_INVALID && object.format_modifier != DRM_FORMAT_MOD_LINEAR) {
            std::fprintf(stderr, "[DELOS EGL] rejected non-linear DRM modifier without EGL modifier-import support modifier=%016llx\n",
                static_cast<unsigned long long>(object.format_modifier));
            for (int j = 0; j < descriptor->nb_objects; ++j) close(descriptor->objects[j].fd);
            delete descriptor; return false;
        }
        attrs.insert(attrs.end(), {fdKeys[i], object.fd, offsetKeys[i], static_cast<EGLint>(plane.offset),
            pitchKeys[i], static_cast<EGLint>(plane.pitch)});
        if (modifiers && object.format_modifier != DRM_FORMAT_MOD_INVALID) {
            attrs.insert(attrs.end(), {modLoKeys[i], static_cast<EGLint>(object.format_modifier & 0xffffffffu),
                modHiKeys[i], static_cast<EGLint>(object.format_modifier >> 32)});
        }
    }
    switch (source->colorspace) {
        case AVCOL_SPC_BT470BG: case AVCOL_SPC_SMPTE170M:
            attrs.insert(attrs.end(), {EGL_YUV_COLOR_SPACE_HINT_EXT, EGL_ITU_REC601_EXT}); break;
        case AVCOL_SPC_BT2020_NCL: case AVCOL_SPC_BT2020_CL:
            attrs.insert(attrs.end(), {EGL_YUV_COLOR_SPACE_HINT_EXT, EGL_ITU_REC2020_EXT}); break;
        default: attrs.insert(attrs.end(), {EGL_YUV_COLOR_SPACE_HINT_EXT, EGL_ITU_REC709_EXT}); break;
    }
    attrs.insert(attrs.end(), {EGL_SAMPLE_RANGE_HINT_EXT,
        source->color_range == AVCOL_RANGE_JPEG ? EGL_YUV_FULL_RANGE_EXT : EGL_YUV_NARROW_RANGE_EXT, EGL_NONE});
    EGLImageKHR image = createImage(display, EGL_NO_CONTEXT, EGL_LINUX_DMA_BUF_EXT, nullptr, attrs.data());
    if (image == EGL_NO_IMAGE_KHR) {
        std::fprintf(stderr, "[DELOS EGL] DRM PRIME NV12 import failed eglError=0x%x modifier=%016llx planes=%d\n",
            eglGetError(), static_cast<unsigned long long>(descriptor->objects[0].format_modifier), layer.nb_planes);
        for (int i = 0; i < descriptor->nb_objects; ++i) close(descriptor->objects[i].fd);
        delete descriptor; return false;
    }
    AVFrame* retained = av_frame_alloc();
    if (!retained || av_frame_ref(retained, source) < 0) {
        if (retained) av_frame_free(&retained);
        destroyImage(display, image);
        for (int i = 0; i < descriptor->nb_objects; ++i) close(descriptor->objects[i].fd);
        delete descriptor; return false;
    }
    output.frame = retained;
    output.descriptor = descriptor;
    output.image = image;
    output.submittedAt = Clock::now();
    return true;
}

bool reapGpuFrames() {
    if (!clientWaitSync) return false;
    while (!inFlight.empty()) {
        auto& frame = inFlight.front();
        if (frame.fence == EGL_NO_SYNC_KHR) { freeGpuFrame(frame); inFlight.pop_front(); continue; }
        const EGLint result = clientWaitSync(display, frame.fence, 0, 0);
        if (result == EGL_TIMEOUT_EXPIRED_KHR) break;
        if (result == EGL_FALSE) return false;
        freeGpuFrame(frame); inFlight.pop_front();
    }
    return true;
}
} // namespace

std::string probe() {
    const auto callingThread = std::this_thread::get_id();
    if (SDL_InitSubSystem(SDL_INIT_VIDEO) != 0) return std::string("renderer|name=egl_dmabuf|rejected=sdl-init:") + SDL_GetError();
    SDL_SetHint(SDL_HINT_VIDEO_X11_FORCE_EGL, "1");
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 2);
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 0);
    SDL_Window* probeWindow = SDL_CreateWindow("DELOS EGL capability probe", 0, 0, 32, 32, SDL_WINDOW_OPENGL | SDL_WINDOW_HIDDEN);
    SDL_GLContext probeContext = probeWindow ? SDL_GL_CreateContext(probeWindow) : nullptr;
    std::string result;
    if (!probeContext || (SDL_GL_GetCurrentContext() != probeContext && SDL_GL_MakeCurrent(probeWindow, probeContext) != 0)) {
        result = std::string("renderer|name=egl_dmabuf|rejected=context-init:") + SDL_GetError();
    } else {
        EGLDisplay probeDisplay = eglGetCurrentDisplay();
        const char* extensions = probeDisplay == EGL_NO_DISPLAY ? nullptr : eglQueryString(probeDisplay, EGL_EXTENSIONS);
        const char* glExt = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
        const bool import = extensionPresent(extensions, "EGL_EXT_image_dma_buf_import");
        const bool external = extensionPresent(glExt, "GL_OES_EGL_image_external");
        bool nv12 = false;
        if (import) {
            auto queryFormats = reinterpret_cast<PFNEGLQUERYDMABUFFORMATSEXTPROC>(eglGetProcAddress("eglQueryDmaBufFormatsEXT"));
            if (queryFormats) {
                EGLint count = 0;
                if (queryFormats(probeDisplay, 0, nullptr, &count) && count > 0 && count < 4096) {
                    std::vector<EGLint> formats(static_cast<size_t>(count));
                    if (queryFormats(probeDisplay, count, formats.data(), &count))
                        nv12 = std::find(formats.begin(), formats.end(), DRM_FORMAT_NV12) != formats.end();
                }
            }
        }
        const bool modifiers = extensionPresent(extensions, "EGL_EXT_image_dma_buf_import_modifiers");
        const bool usable = import && external && nv12;
        const char* vendor = probeDisplay == EGL_NO_DISPLAY ? "unknown" : eglQueryString(probeDisplay, EGL_VENDOR);
        if (usable) {
            result = std::string("renderer|name=egl_dmabuf|flags=0x6|formats=nv12|initialized=true|interop=vaapi|vendor=") + (vendor ? vendor : "unknown") + "|modifiers=" + (modifiers ? "true" : "false");
        } else {
            result = "renderer|name=egl_dmabuf|rejected=missing-extension-or-nv12-format|egl_dma_buf=" + std::string(import ? "true" : "false") + "|external_texture=" + (external ? "true" : "false") + "|nv12=" + (nv12 ? "true" : "false");
        }
    }
    // A probe context must not remain current on the calling thread. Leaving it
    // bound can make SDL fail to bind the real stream context with EGL_BAD_ACCESS.
    if (probeContext && SDL_GL_MakeCurrent(probeWindow, nullptr) != 0) {
        std::fprintf(stderr, "[DELOS EGL] capability probe context detach failed thread=%llu: %s\n",
            threadId(callingThread), SDL_GetError());
    }
    if (probeContext) SDL_GL_DeleteContext(probeContext);
    if (probeWindow) SDL_DestroyWindow(probeWindow);
    SDL_QuitSubSystem(SDL_INIT_VIDEO);
    (void)callingThread;
    return result;
}

bool start(int width, int height, int frameRate) {
    if (window || context || renderThread.joinable()) stop();
    ownerThread = std::this_thread::get_id();
    streamWidth = width; streamHeight = height; targetFps = std::clamp(frameRate, 1, 240);
    std::string failure;
    if (!initializeWindow(width, height, false, failure)) {
        std::fprintf(stderr, "[DELOS EGL] initialization rejected thread=%llu: %s\n", threadId(ownerThread), failure.c_str());
        // Initialization failed on the window owner. It still owns the context
        // unless setup already detached it; make-current only when necessary.
        if (context && window && SDL_GL_GetCurrentContext() != context && SDL_GL_MakeCurrent(window, context) != 0)
            std::fprintf(stderr, "[DELOS EGL] cleanup bind failed: %s\n", SDL_GetError());
        if (texture) glDeleteTextures(1, &texture);
        if (program) glDeleteProgram(program);
        texture = program = 0;
        if (context && window) SDL_GL_MakeCurrent(window, nullptr);
        if (context) SDL_GL_DeleteContext(context);
        if (window) SDL_DestroyWindow(window);
        context = nullptr; window = nullptr;
        display = EGL_NO_DISPLAY; eglContext = EGL_NO_CONTEXT; eglSurface = EGL_NO_SURFACE;
        SDL_QuitSubSystem(SDL_INIT_VIDEO);
        return false;
    }
    ownerThread = std::this_thread::get_id();
    failed.store(false); running.store(true);
    nextFrameId = renderedCount = mappedCount = importFailures = renderFailures = 0;
    submittedCount.store(0); droppedCount.store(0);
    latencyTotalUs = latencySamples = intervalSamples = 0; intervalErrorTotalMs = 0;
    startedAt = lastPresent = metricsWindowStarted = Clock::now();
    {
        std::lock_guard<std::mutex> lock(rendererReadyMutex);
        rendererReadyDone = rendererReadyOk = false;
        rendererReadyError.clear();
    }
    renderThread = std::thread(rendererLoop);
    {
        std::unique_lock<std::mutex> lock(rendererReadyMutex);
        rendererReady.wait(lock, [] { return rendererReadyDone; });
        if (!rendererReadyOk) {
            const std::string error = rendererReadyError;
            lock.unlock();
            running.store(false);
            if (renderThread.joinable()) renderThread.join();
            std::fprintf(stderr, "[DELOS EGL] initialization rejected: renderer thread could not bind context: %s\n", error.c_str());
            if (SDL_GL_MakeCurrent(window, context) != 0)
                std::fprintf(stderr, "[DELOS EGL] cleanup bind after renderer-thread failure failed: %s\n", SDL_GetError());
            if (texture) glDeleteTextures(1, &texture);
            if (program) glDeleteProgram(program);
            texture = program = 0;
            SDL_GL_MakeCurrent(window, nullptr);
            SDL_GL_DeleteContext(context); SDL_DestroyWindow(window);
            context = nullptr; window = nullptr;
            display = EGL_NO_DISPLAY; eglContext = EGL_NO_CONTEXT; eglSurface = EGL_NO_SURFACE;
            SDL_QuitSubSystem(SDL_INIT_VIDEO);
            return false;
        }
    }
    return true;
}

bool submit(const AVFrame* source) {
    if (!running.load() || failed.load() || !source || source->format != AV_PIX_FMT_VAAPI || !source->hw_frames_ctx) return false;
    AVFrame* retained = av_frame_alloc();
    if (!retained || av_frame_ref(retained, source) < 0) { if (retained) av_frame_free(&retained); return false; }
    std::lock_guard<std::mutex> lock(queueMutex);
    // Stop may race with a decoder callback between the initial running check
    // and taking this lock. Do not enqueue a frame after stop drained the queue.
    if (!running.load(std::memory_order_acquire) || failed.load(std::memory_order_acquire)) {
        av_frame_free(&retained);
        return false;
    }
    submittedCount.fetch_add(1, std::memory_order_relaxed);
    while (inputQueue.size() >= INPUT_QUEUE_LIMIT) { freeInputFrame(inputQueue.front()); inputQueue.pop_front(); ++droppedCount; }
    inputQueue.push_back({retained, Clock::now(), ++nextFrameId});
    queueChanged.notify_one();
    return true;
}

bool renderNewest() {
    if (!running.load() || failed.load() || std::this_thread::get_id() != renderThreadId) return false;
    if (!reapGpuFrames()) { failed.store(true); return false; }
    InputFrame queued;
    {
        std::lock_guard<std::mutex> lock(queueMutex);
        if (inputQueue.empty()) return true;
        while (inputQueue.size() > 1) { freeInputFrame(inputQueue.front()); inputQueue.pop_front(); droppedCount.fetch_add(1, std::memory_order_relaxed); }
        queued = inputQueue.back(); inputQueue.pop_back();
    }
    if (inFlight.size() >= GPU_FRAME_LIMIT) {
        freeInputFrame(queued); droppedCount.fetch_add(1, std::memory_order_relaxed);
        return true;
    }
    GpuFrame gpu{};
    const auto importStarted = Clock::now();
    if (!exportVaSurface(queued.frame, gpu)) {
        freeInputFrame(queued); ++importFailures; failed.store(true);
        std::fprintf(stderr, "[DELOS EGL] rejected decoded frame: VAAPI export/NV12 EGLImage import failed; switching subsequent frames to Compose fallback\n");
        return false;
    }
    gpu.submittedAt = queued.queuedAt;
    const auto importedAt = Clock::now();
    freeInputFrame(queued);
    ++mappedCount;
    imageTargetTexture(GL_TEXTURE_EXTERNAL_OES, reinterpret_cast<GLeglImageOES>(gpu.image));
    if (glGetError() != GL_NO_ERROR) { freeGpuFrame(gpu); ++renderFailures; failed.store(true); return false; }
    int drawableWidth = 0, drawableHeight = 0;
    SDL_GL_GetDrawableSize(window, &drawableWidth, &drawableHeight);
    if (drawableWidth <= 0 || drawableHeight <= 0) { freeGpuFrame(gpu); return true; }
    const double scale = std::min(static_cast<double>(drawableWidth) / streamWidth, static_cast<double>(drawableHeight) / streamHeight);
    const int viewportWidth = static_cast<int>(streamWidth * scale);
    const int viewportHeight = static_cast<int>(streamHeight * scale);
    glViewport((drawableWidth - viewportWidth) / 2, (drawableHeight - viewportHeight) / 2, viewportWidth, viewportHeight);
    glClearColor(0, 0, 0, 1); glClear(GL_COLOR_BUFFER_BIT);
    static constexpr GLfloat vertices[] = {
        1.f, 1.f, 1.f, 0.f, -1.f, 1.f, 0.f, 0.f, -1.f, -1.f, 0.f, 1.f,
        -1.f, -1.f, 0.f, 1.f, 1.f, -1.f, 1.f, 1.f, 1.f, 1.f, 1.f, 0.f,
    };
    glUseProgram(program); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture);
    glUniform1i(textureUniform, 0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), vertices); glEnableVertexAttribArray(0);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), vertices + 2); glEnableVertexAttribArray(1);
    glDrawArrays(GL_TRIANGLES, 0, 6);
    glDisableVertexAttribArray(0); glDisableVertexAttribArray(1);
    if (createSync && destroySync && clientWaitSync && extensionPresent(eglQueryString(display, EGL_EXTENSIONS), "EGL_KHR_fence_sync")) {
        gpu.fence = createSync(display, EGL_SYNC_FENCE_KHR, nullptr);
        glFlush();
        if (gpu.fence == EGL_NO_SYNC_KHR) { glFinish(); freeGpuFrame(gpu); ++renderFailures; failed.store(true); return false; }
    } else {
        // Correctness fallback for drivers without EGL fence support.
        glFinish();
    }
    SDL_GL_SwapWindow(window);
    const auto swappedAt = Clock::now();
    // SDL_GL_SwapWindow has no result code. Do not interpret an unrelated/stale
    // EGL error as a swap failure; import and GL operations are checked above.
    const auto now = Clock::now();
    if (lastPresent.time_since_epoch().count() != 0) {
        const double interval = std::chrono::duration<double, std::milli>(now - lastPresent).count();
        intervalErrorTotalMs += std::abs(interval - 1000.0 / targetFps); ++intervalSamples;
    }
    lastPresent = now;
    latencyTotalUs += static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::microseconds>(now - gpu.submittedAt).count());
    ++latencySamples; ++renderedCount;
    if (gpu.fence == EGL_NO_SYNC_KHR) freeGpuFrame(gpu); else inFlight.push_back(gpu);
    if (renderedCount % 300 == 0) {
        size_t queueDepth;
        { std::lock_guard<std::mutex> lock(queueMutex); queueDepth = inputQueue.size(); }
        const double windowSeconds = std::chrono::duration<double>(now - metricsWindowStarted).count();
        const double renderedWindowFps = windowSeconds > 0.0 ? 300.0 / windowSeconds : 0.0;
        const double importMs = std::chrono::duration<double, std::milli>(importedAt - importStarted).count();
        const double swapMs = std::chrono::duration<double, std::milli>(swappedAt - importedAt).count();
        std::fprintf(stderr, "[DELOS EGL] metrics submitted=%llu imported=%llu rendered=%llu dropped=%llu importFailures=%llu renderFailures=%llu queueDepth=%zu inFlight=%zu approximateRenderFps=%.2f latestImportMs=%.3f latestPresentBlockMs=%.3f avgQueueAndRenderMs=%.3f meanIntervalErrorMs=%.3f vsync=enabled backend=VAAPI-DMABUF/EGLImage/GLES\n",
            static_cast<unsigned long long>(submittedCount.load()), static_cast<unsigned long long>(mappedCount),
            static_cast<unsigned long long>(renderedCount), static_cast<unsigned long long>(droppedCount.load()),
            static_cast<unsigned long long>(importFailures), static_cast<unsigned long long>(renderFailures), queueDepth, inFlight.size(),
            renderedWindowFps, importMs, swapMs,
            latencySamples ? static_cast<double>(latencyTotalUs) / latencySamples / 1000.0 : 0.0,
            intervalSamples ? intervalErrorTotalMs / intervalSamples : 0.0);
        latencyTotalUs = latencySamples = intervalSamples = 0; intervalErrorTotalMs = 0;
        metricsWindowStarted = now;
    }
    return true;
}

void stop() {
    if (!window && !context && !running.load()) return;
    if (!onOwner("stop")) return;
    running.store(false);
    queueChanged.notify_all();
    if (renderThread.joinable()) renderThread.join();
    // If startup failed before a worker was created, the owner still performs
    // GL resource cleanup while it owns the detached context.
    renderThreadId = {};
    texture = program = 0; textureUniform = -1;
    if (context) SDL_GL_DeleteContext(context);
    if (window) SDL_DestroyWindow(window);
    context = nullptr; window = nullptr;
    display = EGL_NO_DISPLAY; eglContext = EGL_NO_CONTEXT; eglSurface = EGL_NO_SURFACE;
    createImage = nullptr; destroyImage = nullptr; createSync = nullptr; destroySync = nullptr; clientWaitSync = nullptr; imageTargetTexture = nullptr;
    SDL_QuitSubSystem(SDL_INIT_VIDEO);
    std::fprintf(stderr, "[DELOS EGL] stopped submitted=%llu rendered=%llu dropped=%llu imported=%llu importFailures=%llu renderFailures=%llu\n",
        static_cast<unsigned long long>(submittedCount.load()), static_cast<unsigned long long>(renderedCount),
        static_cast<unsigned long long>(droppedCount.load()), static_cast<unsigned long long>(mappedCount),
        static_cast<unsigned long long>(importFailures), static_cast<unsigned long long>(renderFailures));
}

bool active() { return running.load() && !failed.load(); }
} // namespace DelosEglVideo
