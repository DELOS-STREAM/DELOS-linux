// SPDX-License-Identifier: GPL-3.0-or-later
// The GL side of the stream's video in the DELOS window. Skiko draws the window with GLX on Linux; this file reaches that context
// from the window's draw (the current context on the drawing thread).
#include <jni.h>

#include <GL/gl.h>
#include <GL/glx.h>
#include <X11/Xlib.h>

#include <cstdint>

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
