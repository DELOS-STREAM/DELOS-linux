// SPDX-License-Identifier: GPL-3.0-or-later
// The DELOS output in an HDR stream (DELOS-STREAM/DELOS-linux#29, #30): the HDR presenter's DelosHdrStage (hdr_presenter_api.h). The
// presenter lends its stream copy and its result texture (RGBA16F Vulkan images, dedicated OPAQUE_FD memory); this side runs the
// DELOS window's own passes on them (HdrDelosOutput: LinuxDelosOutput's DELOS Pearl, Sharpen only and DELOS Tide) in a GL context of
// its own, made on the presenter's thread (a pbuffer of its own X connection, the kind of context Skiko's windows and the GL tests
// use), so neither thread ever shares a context with the DELOS window.
#include "hdr_presenter_bridge.h"
#include "video_gl_frames.h"

#include <jni.h>

#include <GL/gl.h>
#include <GL/glext.h>
#include <GL/glx.h>
#include <X11/Xlib.h>

extern "C" {
#include <libavutil/frame.h>
#include <libavutil/pixfmt.h>
}

#include <cmath>
#include <cstdio>
#include <mutex>
#include <string>

namespace {
/** A GL context of its own for the presenter's thread: a 16x16 pbuffer on its own X connection (the passes draw into their own textures). */
struct OwnGl {
    Display* display = nullptr;
    GLXContext context = nullptr;
    GLXPbuffer pbuffer = 0;

    bool make() {
        display = XOpenDisplay(nullptr);
        if (display == nullptr) return false;
        const int attributes[] = {GLX_DRAWABLE_TYPE, GLX_PBUFFER_BIT, GLX_RENDER_TYPE, GLX_RGBA_BIT,
            GLX_RED_SIZE, 8, GLX_GREEN_SIZE, 8, GLX_BLUE_SIZE, 8, GLX_ALPHA_SIZE, 8, None};
        int count = 0;
        GLXFBConfig* configs = glXChooseFBConfig(display, DefaultScreen(display), attributes, &count);
        if (configs != nullptr && count > 0) {
            const int size[] = {GLX_PBUFFER_WIDTH, 16, GLX_PBUFFER_HEIGHT, 16, None};
            context = glXCreateNewContext(display, configs[0], GLX_RGBA_TYPE, nullptr, True);
            if (context != nullptr) pbuffer = glXCreatePbuffer(display, configs[0], size);
        }
        if (configs != nullptr) XFree(configs);
        if (context == nullptr || pbuffer == 0 || !current()) {
            close();
            return false;
        }
        return true;
    }

    bool current() const { return display != nullptr && glXMakeContextCurrent(display, pbuffer, pbuffer, context); }

    void close() {
        if (display == nullptr) return;
        glXMakeContextCurrent(display, None, None, nullptr);
        if (pbuffer != 0) glXDestroyPbuffer(display, pbuffer);
        if (context != nullptr) glXDestroyContext(display, context);
        XCloseDisplay(display);
        display = nullptr;
        context = nullptr;
        pbuffer = 0;
    }
};

/** A texture of the presenter's, imported into the own context (once per serial). */
struct Shared {
    uint64_t serial = 0;
    GLuint texture = 0;
};

/** HdrDelosOutput in Kotlin, its GL context and the presenter's textures. Presenter thread only (or the check's thread). */
struct KotlinStage {
    JavaVM* vm = nullptr;
    jobject object = nullptr;
    jmethodID render = nullptr;
    jmethodID release = nullptr;
    jmethodID idle = nullptr;
    jmethodID unavailable = nullptr;
    jfieldID outputTexture = nullptr;
    jfieldID outputWidth = nullptr;
    jfieldID outputHeight = nullptr;
    jfieldID outputVersion = nullptr;
    OwnGl gl;
    bool checked = false;
    bool refused = false;
    Shared picture;
    Shared target;
    GLuint output = 0;
    int outputWidthNow = 0;
    int outputHeightNow = 0;
    PFNGLCOPYIMAGESUBDATAPROC copyImage = nullptr;
};

KotlinStage* g_stage = nullptr;

JNIEnv* threadEnv(JavaVM* vm) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        JavaVMAttachArgs args{JNI_VERSION_1_6, const_cast<char*>("DELOS HDR presenter"), nullptr};
        if (vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), &args) != JNI_OK) return nullptr;
    }
    return env;
}

bool cleared(JNIEnv* env) {
    if (!env->ExceptionCheck()) return false;
    env->ExceptionDescribe();
    env->ExceptionClear();
    return true;
}

/** The stage cannot run on this machine: said once, and the menu shows the upscaler and frame generation unavailable (HdrDelosOutput). */
bool refuse(JNIEnv* env, KotlinStage& stage, const char* reason) {
    if (!stage.refused) {
        std::fprintf(stderr, "[DELOS HDR] DELOS output unavailable in the stream window: %s\n", reason);
        jstring text = env->NewStringUTF(reason);
        env->CallVoidMethod(stage.object, stage.unavailable, text);
        cleared(env);
        if (text != nullptr) env->DeleteLocalRef(text);
    }
    stage.refused = true;
    return false;
}

bool import(Shared& shared, const DelosHdrStageTexture& texture) {
    if (shared.serial == texture.serial && shared.texture != 0) return true;
    if (shared.texture != 0) glDeleteTextures(1, &shared.texture);
    shared.texture = DelosGlFrames::importShared(texture.fd, texture.size, texture.offset, texture.width, texture.height, GL_RGBA16F);
    shared.serial = shared.texture != 0 ? texture.serial : 0;
    return shared.texture != 0;
}

void releaseGl(JNIEnv* env, KotlinStage& stage) {
    if (stage.gl.current()) {
        env->CallVoidMethod(stage.object, stage.release);
        cleared(env);
        for (Shared* shared : {&stage.picture, &stage.target}) {
            if (shared->texture != 0) glDeleteTextures(1, &shared->texture);
            *shared = Shared{};
        }
    }
    stage.gl.close();
    stage.checked = false;
    stage.output = 0;
}

bool stageCall(void* user, DelosHdrStageCall* call) {
    auto& stage = *static_cast<KotlinStage*>(user);
    JNIEnv* env = threadEnv(stage.vm);
    if (env == nullptr) return false;
    if (call->op == DELOS_HDR_STAGE_RELEASE) {
        releaseGl(env, stage);
        return true;
    }
    if (call->op == DELOS_HDR_STAGE_IDLE) {
        if (stage.refused) return true;
        const bool idle = env->CallBooleanMethod(stage.object, stage.idle) == JNI_TRUE;
        return !cleared(env) && idle;
    }
    if (stage.refused) return false;
    if (stage.gl.display == nullptr ? !stage.gl.make() : !stage.gl.current()) return refuse(env, stage, "no GL context of its own");
    if (!stage.checked) {
        if (const char* refusal = DelosGlFrames::sharesWith(call->deviceUuid)) return refuse(env, stage, refusal);
        stage.copyImage = reinterpret_cast<PFNGLCOPYIMAGESUBDATAPROC>(
            glXGetProcAddressARB(reinterpret_cast<const GLubyte*>("glCopyImageSubData")));
        if (stage.copyImage == nullptr) return refuse(env, stage, "the GL has no glCopyImageSubData");
        stage.checked = true;
        std::fprintf(stderr, "[DELOS HDR] DELOS output in the stream window on %s\n",
            reinterpret_cast<const char*>(glGetString(GL_RENDERER)));
    }
    if (call->op == DELOS_HDR_STAGE_RENDER) {
        if (!import(stage.picture, call->texture)) return refuse(env, stage, "the stream copy could not be imported");
        jobject output = env->CallObjectMethod(stage.object, stage.render, static_cast<jint>(stage.picture.texture),
            call->texture.width, call->texture.height, call->hdr != 0 ? JNI_TRUE : JNI_FALSE, call->presentationWidth,
            call->presentationHeight, static_cast<jlong>(call->picture), static_cast<jlong>(call->timestampNs),
            static_cast<jlong>(reinterpret_cast<uintptr_t>(stage.gl.context)));
        // The passes read the stream copy: done before the presenter takes it back
        glFinish();
        if (cleared(env) || output == nullptr) return false;
        stage.output = static_cast<GLuint>(env->GetIntField(output, stage.outputTexture));
        stage.outputWidthNow = env->GetIntField(output, stage.outputWidth);
        stage.outputHeightNow = env->GetIntField(output, stage.outputHeight);
        call->outputWidth = stage.outputWidthNow;
        call->outputHeight = stage.outputHeightNow;
        call->outputVersion = static_cast<uint64_t>(env->GetLongField(output, stage.outputVersion));
        env->DeleteLocalRef(output);
        return true;
    }
    if (call->op != DELOS_HDR_STAGE_DELIVER || stage.output == 0) return false;
    if (call->texture.width != stage.outputWidthNow || call->texture.height != stage.outputHeightNow) return false;
    if (!import(stage.target, call->texture)) return refuse(env, stage, "the result texture could not be imported");
    while (glGetError() != GL_NO_ERROR) {}
    stage.copyImage(stage.output, GL_TEXTURE_2D, 0, 0, 0, 0, stage.target.texture, GL_TEXTURE_2D, 0, 0, 0, 0, stage.outputWidthNow,
        stage.outputHeightNow, 1);
    glFinish();
    return glGetError() == GL_NO_ERROR;
}

/** [object] (HdrDelosOutput) as a stage, null when its methods are missing. */
KotlinStage* stageOf(JNIEnv* env, jobject object) {
    jclass type = env->GetObjectClass(object);
    jclass output = env->FindClass("com/limelight/binding/video/LinuxDelosOutput$Output");
    auto* stage = new KotlinStage();
    env->GetJavaVM(&stage->vm);
    stage->render = env->GetMethodID(type, "render", "(IIIZIIJJJ)Lcom/limelight/binding/video/LinuxDelosOutput$Output;");
    stage->release = env->GetMethodID(type, "release", "()V");
    stage->idle = env->GetMethodID(type, "idle", "()Z");
    stage->unavailable = env->GetMethodID(type, "unavailable", "(Ljava/lang/String;)V");
    if (output != nullptr) {
        stage->outputTexture = env->GetFieldID(output, "texture", "I");
        stage->outputWidth = env->GetFieldID(output, "width", "I");
        stage->outputHeight = env->GetFieldID(output, "height", "I");
        stage->outputVersion = env->GetFieldID(output, "version", "J");
        env->DeleteLocalRef(output);
    }
    env->DeleteLocalRef(type);
    if (stage->render == nullptr || stage->release == nullptr || stage->unavailable == nullptr || stage->idle == nullptr ||
        stage->outputTexture == nullptr ||
        stage->outputWidth == nullptr || stage->outputHeight == nullptr || stage->outputVersion == nullptr) {
        env->ExceptionClear();
        delete stage;
        return nullptr;
    }
    stage->object = env->NewGlobalRef(object);
    return stage;
}

void freeStage(JNIEnv* env, KotlinStage* stage) {
    if (stage == nullptr) return;
    // The GL side went with the presenter (DELOS_HDR_STAGE_RELEASE on its thread); a context still open is only closed here
    stage->gl.close();
    env->DeleteGlobalRef(stage->object);
    delete stage;
}

/** A 10-bit limited-range code of the PQ value [pq], in P010's high bits. */
uint16_t code(float pq) { return static_cast<uint16_t>((64 + std::lround(pq * 876.0f)) << 6); }
} // namespace

/** The stream window's DELOS output ([stage]: HdrDelosOutput, null for none); set before the presenter starts, unset after it stopped. */
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSetStage(JNIEnv* env, jobject, jobject stage) {
    const DelosHdrApi* api = DelosHdr::api();
    if (api == nullptr) return;
    api->setStage(nullptr, nullptr);
    freeStage(env, g_stage);
    g_stage = nullptr;
    if (stage == nullptr) return;
    g_stage = stageOf(env, stage);
    if (g_stage != nullptr) api->setStage(stageCall, g_stage);
}

namespace {
/**
 * The checks' P010 BT.2020 PQ picture of [width] × [height]: the top half [level] 0 on the left and 1 on the right, the bottom half a
 * ramp from [level] 2 to 3 across, moved right by [shift] pixels (it wraps). Null when it cannot be made.
 */
AVFrame* testFrame(int width, int height, const float level[4], int shift) {
    AVFrame* frame = av_frame_alloc();
    if (frame == nullptr) return nullptr;
    frame->format = AV_PIX_FMT_P010LE;
    frame->width = width;
    frame->height = height;
    if (av_frame_get_buffer(frame, 32) < 0) {
        av_frame_free(&frame);
        return nullptr;
    }
    for (int y = 0; y < height; ++y) {
        auto* row = reinterpret_cast<uint16_t*>(frame->data[0] + static_cast<size_t>(y) * frame->linesize[0]);
        for (int x = 0; x < width; ++x) {
            const int at = ((x - shift) % width + width) % width;
            const float pq = y < height / 2 ? (x < width / 2 ? level[0] : level[1])
                : level[2] + (level[3] - level[2]) * static_cast<float>(at) / static_cast<float>(width - 1);
            row[x] = code(pq);
        }
    }
    for (int y = 0; y < height / 2; ++y) {
        auto* row = reinterpret_cast<uint16_t*>(frame->data[1] + static_cast<size_t>(y) * frame->linesize[1]);
        for (int x = 0; x < width; ++x) row[x] = static_cast<uint16_t>(512 << 6);
    }
    frame->color_primaries = AVCOL_PRI_BT2020;
    frame->color_trc = AVCOL_TRC_SMPTE2084;
    frame->colorspace = AVCOL_SPC_BT2020_NCL;
    frame->color_range = AVCOL_RANGE_MPEG;
    return frame;
}

/** A host's HDR10 metadata: BT.2020 primaries, D65, a 1000-nit mastering display. */
DelosHdrMetadata testMetadata() {
    DelosHdrMetadata metadata{};
    const float primaries[3][2] = {{0.708f, 0.292f}, {0.170f, 0.797f}, {0.131f, 0.046f}};
    for (int i = 0; i < 3; ++i)
        for (int c = 0; c < 2; ++c) metadata.primaries[i][c] = static_cast<uint16_t>(std::lround(primaries[i][c] * 50000));
    metadata.whitePoint[0] = 15635;
    metadata.whitePoint[1] = 16450;
    metadata.maxDisplayLuminance = 1000;
    metadata.minDisplayLuminance = 50;
    metadata.maxContentLightLevel = 1000;
    metadata.maxFrameAverageLightLevel = 400;
    return metadata;
}

bool levelsOf(JNIEnv* env, jfloatArray levels, float (&level)[4]) {
    if (levels == nullptr || env->GetArrayLength(levels) < 4) return false;
    env->GetFloatArrayRegion(levels, 0, 4, level);
    return true;
}
} // namespace

/**
 * The stage's check without a window (tests): the checks' picture (testFrame) of [width] × [height] with [levels] through the
 * presenter's plain path and through [stage] into BT.2020 PQ targets of [targetWidth] × [targetHeight], read back into [plain] and
 * [staged] (RGBA16). Returns "<result>|<report>" (1 ran, 0 no Vulkan device, -1 failed), null without the presenter library.
 */
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeStageCheck(JNIEnv* env, jobject, jobject stage, jint width, jint height,
        jfloatArray levels, jint targetWidth, jint targetHeight, jshortArray plain, jshortArray staged) {
    const DelosHdrApi* api = DelosHdr::api();
    float level[4];
    if (api == nullptr || stage == nullptr || !levelsOf(env, levels, level)) return nullptr;
    const jsize pixels = targetWidth * targetHeight * 4;
    if (env->GetArrayLength(plain) < pixels || env->GetArrayLength(staged) < pixels) return nullptr;
    AVFrame* frame = testFrame(width, height, level, 0);
    if (frame == nullptr) return nullptr;
    const DelosHdrMetadata metadata = testMetadata();
    KotlinStage* own = stageOf(env, stage);
    std::string line = "-1|the stage's methods are missing";
    if (own != nullptr) {
        jshort* plainPixels = env->GetShortArrayElements(plain, nullptr);
        jshort* stagedPixels = env->GetShortArrayElements(staged, nullptr);
        char report[512]{};
        const int result = api->stageCheck(frame, &metadata, stageCall, own, targetWidth, targetHeight,
            reinterpret_cast<uint16_t*>(plainPixels), reinterpret_cast<uint16_t*>(stagedPixels), report, sizeof(report));
        env->ReleaseShortArrayElements(staged, stagedPixels, 0);
        env->ReleaseShortArrayElements(plain, plainPixels, 0);
        line = std::to_string(result) + "|" + report;
        freeStage(env, own);
    }
    av_frame_free(&frame);
    return env->NewStringUTF(line.c_str());
}

/** The HDR window's tests: the checks' picture (testFrame, moved by [shift]) with a host's HDR10 metadata into the presenter's [slot]. */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeSubmitTestFrame(JNIEnv* env, jobject, jint slot, jint width, jint height,
        jfloatArray levels, jint shift) {
    const DelosHdrApi* api = DelosHdr::api();
    float level[4];
    if (api == nullptr || !levelsOf(env, levels, level)) return JNI_FALSE;
    AVFrame* frame = testFrame(width, height, level, shift);
    if (frame == nullptr) return JNI_FALSE;
    const DelosHdrMetadata metadata = testMetadata();
    const bool submitted = api->submit(frame, &metadata, slot);
    av_frame_free(&frame);
    return submitted ? JNI_TRUE : JNI_FALSE;
}

/** The HDR window's tests: the pacing has the frame the test submitted (as the stream bridge says after its pacing took one). */
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeHdrPresentation_nativeFramePublished(JNIEnv*, jobject) {
    DelosHdr::framePublished();
}
