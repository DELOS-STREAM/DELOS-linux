// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * The GL calls of the DELOS output's passes (DELOS Pearl, Sharpen only, DELOS Tide) and of the launch tunnels for the JVM: LinuxGl.kt, the counterpart of
 * the android.opengl.GLES31 calls Android's Pearl.java, Tide.java and TideCamera.java make. Every call runs in the GL context current
 * on the calling thread (the DELOS window's, which Skiko draws with, or the offscreen one of the tests); the entry points beyond
 * GL 1.1 come from the same GL library through glXGetProcAddressARB, resolved once. A missing entry point throws
 * IllegalStateException instead of crashing, so a GL without it turns the pass off (as Android turns a pass off on a GL error).
 */
#include <jni.h>

#include <GL/gl.h>
#include <GL/glext.h>
#include <GL/glx.h>

#include <mutex>
#include <string>
#include <vector>

namespace {

struct Functions {
    PFNGLCREATESHADERPROC createShader;
    PFNGLSHADERSOURCEPROC shaderSource;
    PFNGLCOMPILESHADERPROC compileShader;
    PFNGLGETSHADERIVPROC getShaderiv;
    PFNGLGETSHADERINFOLOGPROC getShaderInfoLog;
    PFNGLDELETESHADERPROC deleteShader;
    PFNGLCREATEPROGRAMPROC createProgram;
    PFNGLATTACHSHADERPROC attachShader;
    PFNGLLINKPROGRAMPROC linkProgram;
    PFNGLGETPROGRAMIVPROC getProgramiv;
    PFNGLGETPROGRAMINFOLOGPROC getProgramInfoLog;
    PFNGLDELETEPROGRAMPROC deleteProgram;
    PFNGLUSEPROGRAMPROC useProgram;
    PFNGLGETUNIFORMLOCATIONPROC getUniformLocation;
    PFNGLUNIFORM1IPROC uniform1i;
    PFNGLUNIFORM2IPROC uniform2i;
    PFNGLUNIFORM1FPROC uniform1f;
    PFNGLUNIFORM2FPROC uniform2f;
    PFNGLUNIFORM3FPROC uniform3f;
    PFNGLUNIFORM4FPROC uniform4f;
    PFNGLGENERATEMIPMAPPROC generateMipmap;
    PFNGLDRAWARRAYSINSTANCEDPROC drawArraysInstanced;
    PFNGLUNIFORM1FVPROC uniform1fv;
    PFNGLUNIFORMMATRIX3FVPROC uniformMatrix3fv;
    PFNGLACTIVETEXTUREPROC activeTexture;
    PFNGLTEXSTORAGE2DPROC texStorage2D;
    PFNGLGENFRAMEBUFFERSPROC genFramebuffers;
    PFNGLDELETEFRAMEBUFFERSPROC deleteFramebuffers;
    PFNGLBINDFRAMEBUFFERPROC bindFramebuffer;
    PFNGLFRAMEBUFFERTEXTURE2DPROC framebufferTexture2D;
    PFNGLCHECKFRAMEBUFFERSTATUSPROC checkFramebufferStatus;
    PFNGLDRAWBUFFERSPROC drawBuffers;
    PFNGLGENVERTEXARRAYSPROC genVertexArrays;
    PFNGLBINDVERTEXARRAYPROC bindVertexArray;
    PFNGLDELETEVERTEXARRAYSPROC deleteVertexArrays;
    PFNGLBINDBUFFERPROC bindBuffer;
    PFNGLCOPYIMAGESUBDATAPROC copyImageSubData;
    PFNGLGENQUERIESPROC genQueries;
    PFNGLDELETEQUERIESPROC deleteQueries;
    PFNGLBEGINQUERYPROC beginQuery;
    PFNGLENDQUERYPROC endQuery;
    PFNGLQUERYCOUNTERPROC queryCounter;
    PFNGLGETQUERYOBJECTIVPROC getQueryObjectiv;
    PFNGLGETQUERYOBJECTUI64VPROC getQueryObjectui64v;
    PFNGLGETINTEGER64VPROC getInteger64v;
    PFNGLGETSTRINGIPROC getStringi;
    PFNGLBINDSAMPLERPROC bindSampler;
};

Functions g;
std::once_flag g_loaded;

template <typename T> void load(T& function, const char* name) {
    function = reinterpret_cast<T>(glXGetProcAddressARB(reinterpret_cast<const GLubyte*>(name)));
}

const Functions& gl() {
    std::call_once(g_loaded, [] {
        load(g.createShader, "glCreateShader");
        load(g.shaderSource, "glShaderSource");
        load(g.compileShader, "glCompileShader");
        load(g.getShaderiv, "glGetShaderiv");
        load(g.getShaderInfoLog, "glGetShaderInfoLog");
        load(g.deleteShader, "glDeleteShader");
        load(g.createProgram, "glCreateProgram");
        load(g.attachShader, "glAttachShader");
        load(g.linkProgram, "glLinkProgram");
        load(g.getProgramiv, "glGetProgramiv");
        load(g.getProgramInfoLog, "glGetProgramInfoLog");
        load(g.deleteProgram, "glDeleteProgram");
        load(g.useProgram, "glUseProgram");
        load(g.getUniformLocation, "glGetUniformLocation");
        load(g.uniform1i, "glUniform1i");
        load(g.uniform2i, "glUniform2i");
        load(g.uniform1f, "glUniform1f");
        load(g.uniform2f, "glUniform2f");
        load(g.uniform3f, "glUniform3f");
        load(g.uniform4f, "glUniform4f");
        load(g.generateMipmap, "glGenerateMipmap");
        load(g.drawArraysInstanced, "glDrawArraysInstanced");
        load(g.uniform1fv, "glUniform1fv");
        load(g.uniformMatrix3fv, "glUniformMatrix3fv");
        load(g.activeTexture, "glActiveTexture");
        load(g.texStorage2D, "glTexStorage2D");
        load(g.genFramebuffers, "glGenFramebuffers");
        load(g.deleteFramebuffers, "glDeleteFramebuffers");
        load(g.bindFramebuffer, "glBindFramebuffer");
        load(g.framebufferTexture2D, "glFramebufferTexture2D");
        load(g.checkFramebufferStatus, "glCheckFramebufferStatus");
        load(g.drawBuffers, "glDrawBuffers");
        load(g.genVertexArrays, "glGenVertexArrays");
        load(g.bindVertexArray, "glBindVertexArray");
        load(g.deleteVertexArrays, "glDeleteVertexArrays");
        load(g.bindBuffer, "glBindBuffer");
        load(g.copyImageSubData, "glCopyImageSubData");
        load(g.genQueries, "glGenQueries");
        load(g.deleteQueries, "glDeleteQueries");
        load(g.beginQuery, "glBeginQuery");
        load(g.endQuery, "glEndQuery");
        load(g.queryCounter, "glQueryCounter");
        load(g.getQueryObjectiv, "glGetQueryObjectiv");
        load(g.getQueryObjectui64v, "glGetQueryObjectui64v");
        load(g.getInteger64v, "glGetInteger64v");
        load(g.getStringi, "glGetStringi");
        load(g.bindSampler, "glBindSampler");
    });
    return g;
}

/** True when [function] is there; otherwise IllegalStateException("<name> is missing") is pending in [env]. */
template <typename T> bool have(JNIEnv* env, T function, const char* name) {
    if (function != nullptr) return true;
    const std::string message = std::string(name) + " is missing in this GL";
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type != nullptr) env->ThrowNew(type, message.c_str());
    return false;
}

#define NEED(field, name) if (!have(env, gl().field, name)) return
#define NEED_OR(field, name, value) if (!have(env, gl().field, name)) return value

std::string text(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out = chars != nullptr ? chars : "";
    if (chars != nullptr) env->ReleaseStringUTFChars(value, chars);
    return out;
}

}  // namespace

#define GL_JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_limelight_desktop_nativeapi_LinuxGl_##name

GL_JNI(jint, glGetInteger)(JNIEnv*, jobject, jint name) {
    GLint value = 0;
    glGetIntegerv(static_cast<GLenum>(name), &value);
    return value;
}

GL_JNI(jstring, glGetString)(JNIEnv* env, jobject, jint name) {
    const auto* value = reinterpret_cast<const char*>(glGetString(static_cast<GLenum>(name)));
    return value != nullptr ? env->NewStringUTF(value) : nullptr;
}

GL_JNI(jboolean, hasExtension)(JNIEnv* env, jobject, jstring name) {
    if (gl().getStringi == nullptr) return JNI_FALSE;
    const std::string wanted = text(env, name);
    GLint count = 0;
    glGetIntegerv(GL_NUM_EXTENSIONS, &count);
    for (GLint i = 0; i < count; ++i) {
        const auto* extension = reinterpret_cast<const char*>(gl().getStringi(GL_EXTENSIONS, static_cast<GLuint>(i)));
        if (extension != nullptr && wanted == extension) return JNI_TRUE;
    }
    return JNI_FALSE;
}

GL_JNI(jint, glGetError)(JNIEnv*, jobject) { return static_cast<jint>(glGetError()); }

GL_JNI(jint, glCreateShader)(JNIEnv* env, jobject, jint type) {
    NEED_OR(createShader, "glCreateShader", 0);
    return static_cast<jint>(gl().createShader(static_cast<GLenum>(type)));
}

GL_JNI(void, glShaderSource)(JNIEnv* env, jobject, jint shader, jstring source) {
    NEED(shaderSource, "glShaderSource");
    const std::string code = text(env, source);
    const GLchar* lines[] = {code.c_str()};
    const GLint lengths[] = {static_cast<GLint>(code.size())};
    gl().shaderSource(static_cast<GLuint>(shader), 1, lines, lengths);
}

GL_JNI(void, glCompileShader)(JNIEnv* env, jobject, jint shader) {
    NEED(compileShader, "glCompileShader");
    gl().compileShader(static_cast<GLuint>(shader));
}

GL_JNI(jint, glGetShader)(JNIEnv* env, jobject, jint shader, jint name) {
    NEED_OR(getShaderiv, "glGetShaderiv", 0);
    GLint value = 0;
    gl().getShaderiv(static_cast<GLuint>(shader), static_cast<GLenum>(name), &value);
    return value;
}

GL_JNI(jstring, glGetShaderInfoLog)(JNIEnv* env, jobject, jint shader) {
    NEED_OR(getShaderInfoLog, "glGetShaderInfoLog", nullptr);
    std::vector<GLchar> log(4096);
    GLsizei length = 0;
    gl().getShaderInfoLog(static_cast<GLuint>(shader), static_cast<GLsizei>(log.size()), &length, log.data());
    return env->NewStringUTF(std::string(log.data(), static_cast<size_t>(length)).c_str());
}

GL_JNI(void, glDeleteShader)(JNIEnv* env, jobject, jint shader) {
    NEED(deleteShader, "glDeleteShader");
    gl().deleteShader(static_cast<GLuint>(shader));
}

GL_JNI(jint, glCreateProgram)(JNIEnv* env, jobject) {
    NEED_OR(createProgram, "glCreateProgram", 0);
    return static_cast<jint>(gl().createProgram());
}

GL_JNI(void, glAttachShader)(JNIEnv* env, jobject, jint program, jint shader) {
    NEED(attachShader, "glAttachShader");
    gl().attachShader(static_cast<GLuint>(program), static_cast<GLuint>(shader));
}

GL_JNI(void, glLinkProgram)(JNIEnv* env, jobject, jint program) {
    NEED(linkProgram, "glLinkProgram");
    gl().linkProgram(static_cast<GLuint>(program));
}

GL_JNI(jint, glGetProgram)(JNIEnv* env, jobject, jint program, jint name) {
    NEED_OR(getProgramiv, "glGetProgramiv", 0);
    GLint value = 0;
    gl().getProgramiv(static_cast<GLuint>(program), static_cast<GLenum>(name), &value);
    return value;
}

GL_JNI(jstring, glGetProgramInfoLog)(JNIEnv* env, jobject, jint program) {
    NEED_OR(getProgramInfoLog, "glGetProgramInfoLog", nullptr);
    std::vector<GLchar> log(4096);
    GLsizei length = 0;
    gl().getProgramInfoLog(static_cast<GLuint>(program), static_cast<GLsizei>(log.size()), &length, log.data());
    return env->NewStringUTF(std::string(log.data(), static_cast<size_t>(length)).c_str());
}

GL_JNI(void, glDeleteProgram)(JNIEnv* env, jobject, jint program) {
    NEED(deleteProgram, "glDeleteProgram");
    gl().deleteProgram(static_cast<GLuint>(program));
}

GL_JNI(void, glUseProgram)(JNIEnv* env, jobject, jint program) {
    NEED(useProgram, "glUseProgram");
    gl().useProgram(static_cast<GLuint>(program));
}

GL_JNI(jint, glGetUniformLocation)(JNIEnv* env, jobject, jint program, jstring name) {
    NEED_OR(getUniformLocation, "glGetUniformLocation", -1);
    return gl().getUniformLocation(static_cast<GLuint>(program), text(env, name).c_str());
}

GL_JNI(void, glUniform1i)(JNIEnv* env, jobject, jint location, jint x) {
    NEED(uniform1i, "glUniform1i");
    gl().uniform1i(location, x);
}

GL_JNI(void, glUniform2i)(JNIEnv* env, jobject, jint location, jint x, jint y) {
    NEED(uniform2i, "glUniform2i");
    gl().uniform2i(location, x, y);
}

GL_JNI(void, glUniform1f)(JNIEnv* env, jobject, jint location, jfloat x) {
    NEED(uniform1f, "glUniform1f");
    gl().uniform1f(location, x);
}

GL_JNI(void, glUniform2f)(JNIEnv* env, jobject, jint location, jfloat x, jfloat y) {
    NEED(uniform2f, "glUniform2f");
    gl().uniform2f(location, x, y);
}

GL_JNI(void, glUniform3f)(JNIEnv* env, jobject, jint location, jfloat x, jfloat y, jfloat z) {
    NEED(uniform3f, "glUniform3f");
    gl().uniform3f(location, x, y, z);
}

GL_JNI(void, glUniform4f)(JNIEnv* env, jobject, jint location, jfloat x, jfloat y, jfloat z, jfloat w) {
    NEED(uniform4f, "glUniform4f");
    gl().uniform4f(location, x, y, z, w);
}

GL_JNI(void, glUniform1fv)(JNIEnv* env, jobject, jint location, jint count, jfloatArray values) {
    NEED(uniform1fv, "glUniform1fv");
    jfloat* data = env->GetFloatArrayElements(values, nullptr);
    gl().uniform1fv(location, count, data);
    env->ReleaseFloatArrayElements(values, data, JNI_ABORT);
}

GL_JNI(void, glUniformMatrix3fv)(JNIEnv* env, jobject, jint location, jfloatArray values) {
    NEED(uniformMatrix3fv, "glUniformMatrix3fv");
    jfloat* data = env->GetFloatArrayElements(values, nullptr);
    gl().uniformMatrix3fv(location, 1, GL_FALSE, data);
    env->ReleaseFloatArrayElements(values, data, JNI_ABORT);
}

GL_JNI(jint, glGenTexture)(JNIEnv*, jobject) {
    GLuint texture = 0;
    glGenTextures(1, &texture);
    return static_cast<jint>(texture);
}

GL_JNI(void, glDeleteTexture)(JNIEnv*, jobject, jint texture) {
    const GLuint name = static_cast<GLuint>(texture);
    glDeleteTextures(1, &name);
}

GL_JNI(void, glBindTexture)(JNIEnv*, jobject, jint target, jint texture) {
    glBindTexture(static_cast<GLenum>(target), static_cast<GLuint>(texture));
}

GL_JNI(void, glActiveTexture)(JNIEnv* env, jobject, jint unit) {
    NEED(activeTexture, "glActiveTexture");
    gl().activeTexture(static_cast<GLenum>(unit));
}

GL_JNI(void, glTexParameteri)(JNIEnv*, jobject, jint target, jint name, jint value) {
    glTexParameteri(static_cast<GLenum>(target), static_cast<GLenum>(name), value);
}

GL_JNI(void, glTexImage2D)(JNIEnv* env, jobject, jint target, jint level, jint internalFormat, jint width, jint height, jint format,
                           jint type) {
    // No pixels: a bound unpack buffer would make the null pointer an offset into it
    if (gl().bindBuffer != nullptr) gl().bindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
    glTexImage2D(static_cast<GLenum>(target), level, internalFormat, width, height, 0, static_cast<GLenum>(format),
                 static_cast<GLenum>(type), nullptr);
}

GL_JNI(void, glTexSubImage2DFloat)(JNIEnv* env, jobject, jint target, jint level, jint x, jint y, jint width, jint height, jint format,
                                   jfloatArray pixels) {
    if (gl().bindBuffer != nullptr) gl().bindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
    jfloat* data = env->GetFloatArrayElements(pixels, nullptr);
    glTexSubImage2D(static_cast<GLenum>(target), level, x, y, width, height, static_cast<GLenum>(format), GL_FLOAT, data);
    env->ReleaseFloatArrayElements(pixels, data, JNI_ABORT);
}

GL_JNI(void, glTexStorage2D)(JNIEnv* env, jobject, jint target, jint levels, jint internalFormat, jint width, jint height) {
    NEED(texStorage2D, "glTexStorage2D");
    gl().texStorage2D(static_cast<GLenum>(target), levels, static_cast<GLenum>(internalFormat), width, height);
}

GL_JNI(jint, glGetTexLevelParameteri)(JNIEnv*, jobject, jint target, jint level, jint name) {
    GLint value = 0;
    glGetTexLevelParameteriv(static_cast<GLenum>(target), level, static_cast<GLenum>(name), &value);
    return value;
}

GL_JNI(jint, glGenFramebuffer)(JNIEnv* env, jobject) {
    NEED_OR(genFramebuffers, "glGenFramebuffers", 0);
    GLuint framebuffer = 0;
    gl().genFramebuffers(1, &framebuffer);
    return static_cast<jint>(framebuffer);
}

GL_JNI(void, glDeleteFramebuffer)(JNIEnv* env, jobject, jint framebuffer) {
    NEED(deleteFramebuffers, "glDeleteFramebuffers");
    const GLuint name = static_cast<GLuint>(framebuffer);
    gl().deleteFramebuffers(1, &name);
}

GL_JNI(void, glBindFramebuffer)(JNIEnv* env, jobject, jint target, jint framebuffer) {
    NEED(bindFramebuffer, "glBindFramebuffer");
    gl().bindFramebuffer(static_cast<GLenum>(target), static_cast<GLuint>(framebuffer));
}

GL_JNI(void, glFramebufferTexture2D)(JNIEnv* env, jobject, jint target, jint attachment, jint textureTarget, jint texture, jint level) {
    NEED(framebufferTexture2D, "glFramebufferTexture2D");
    gl().framebufferTexture2D(static_cast<GLenum>(target), static_cast<GLenum>(attachment), static_cast<GLenum>(textureTarget),
                              static_cast<GLuint>(texture), level);
}

GL_JNI(jint, glCheckFramebufferStatus)(JNIEnv* env, jobject, jint target) {
    NEED_OR(checkFramebufferStatus, "glCheckFramebufferStatus", 0);
    return static_cast<jint>(gl().checkFramebufferStatus(static_cast<GLenum>(target)));
}

GL_JNI(void, glDrawBuffers)(JNIEnv* env, jobject, jintArray buffers) {
    NEED(drawBuffers, "glDrawBuffers");
    const jsize count = env->GetArrayLength(buffers);
    jint* data = env->GetIntArrayElements(buffers, nullptr);
    std::vector<GLenum> names(data, data + count);
    env->ReleaseIntArrayElements(buffers, data, JNI_ABORT);
    gl().drawBuffers(count, names.data());
}

GL_JNI(jint, glGenVertexArray)(JNIEnv* env, jobject) {
    NEED_OR(genVertexArrays, "glGenVertexArrays", 0);
    GLuint array = 0;
    gl().genVertexArrays(1, &array);
    return static_cast<jint>(array);
}

GL_JNI(void, glBindVertexArray)(JNIEnv* env, jobject, jint array) {
    NEED(bindVertexArray, "glBindVertexArray");
    gl().bindVertexArray(static_cast<GLuint>(array));
}

GL_JNI(void, glDeleteVertexArray)(JNIEnv* env, jobject, jint array) {
    NEED(deleteVertexArrays, "glDeleteVertexArrays");
    const GLuint name = static_cast<GLuint>(array);
    gl().deleteVertexArrays(1, &name);
}

GL_JNI(void, glBindSampler)(JNIEnv*, jobject, jint unit, jint sampler) {
    if (gl().bindSampler != nullptr) gl().bindSampler(static_cast<GLuint>(unit), static_cast<GLuint>(sampler));
}

GL_JNI(void, glViewport)(JNIEnv*, jobject, jint x, jint y, jint width, jint height) { glViewport(x, y, width, height); }

GL_JNI(void, glDrawArrays)(JNIEnv*, jobject, jint mode, jint first, jint count) {
    glDrawArrays(static_cast<GLenum>(mode), first, count);
}

GL_JNI(void, glDrawArraysInstanced)(JNIEnv* env, jobject, jint mode, jint first, jint count, jint instances) {
    NEED(drawArraysInstanced, "glDrawArraysInstanced");
    gl().drawArraysInstanced(static_cast<GLenum>(mode), first, count, instances);
}

GL_JNI(void, glGenerateMipmap)(JNIEnv* env, jobject, jint target) {
    NEED(generateMipmap, "glGenerateMipmap");
    gl().generateMipmap(static_cast<GLenum>(target));
}

GL_JNI(void, glBlendFunc)(JNIEnv*, jobject, jint source, jint destination) {
    glBlendFunc(static_cast<GLenum>(source), static_cast<GLenum>(destination));
}

GL_JNI(void, glEnable)(JNIEnv*, jobject, jint capability) { glEnable(static_cast<GLenum>(capability)); }

GL_JNI(void, glDisable)(JNIEnv*, jobject, jint capability) { glDisable(static_cast<GLenum>(capability)); }

GL_JNI(void, glColorMask)(JNIEnv*, jobject, jboolean red, jboolean green, jboolean blue, jboolean alpha) {
    glColorMask(red, green, blue, alpha);
}

GL_JNI(void, glFlush)(JNIEnv*, jobject) { glFlush(); }

GL_JNI(void, glFinish)(JNIEnv*, jobject) { glFinish(); }

GL_JNI(void, glCopyImageSubData)(JNIEnv* env, jobject, jint source, jint sourceTarget, jint target, jint targetTarget, jint width,
                                 jint height) {
    NEED(copyImageSubData, "glCopyImageSubData");
    gl().copyImageSubData(static_cast<GLuint>(source), static_cast<GLenum>(sourceTarget), 0, 0, 0, 0, static_cast<GLuint>(target),
                          static_cast<GLenum>(targetTarget), 0, 0, 0, 0, width, height, 1);
}

GL_JNI(void, glReadPixelsFloat)(JNIEnv* env, jobject, jint x, jint y, jint width, jint height, jint format, jfloatArray out) {
    if (gl().bindBuffer != nullptr) gl().bindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glPixelStorei(GL_PACK_ROW_LENGTH, 0);
    jfloat* data = env->GetFloatArrayElements(out, nullptr);
    glReadPixels(x, y, width, height, static_cast<GLenum>(format), GL_FLOAT, data);
    env->ReleaseFloatArrayElements(out, data, 0);
}

GL_JNI(void, glReadPixelsBytes)(JNIEnv* env, jobject, jint x, jint y, jint width, jint height, jint format, jbyteArray out) {
    if (gl().bindBuffer != nullptr) gl().bindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glPixelStorei(GL_PACK_ROW_LENGTH, 0);
    jbyte* data = env->GetByteArrayElements(out, nullptr);
    glReadPixels(x, y, width, height, static_cast<GLenum>(format), GL_UNSIGNED_BYTE, data);
    env->ReleaseByteArrayElements(out, data, 0);
}

GL_JNI(jint, glGenQuery)(JNIEnv* env, jobject) {
    NEED_OR(genQueries, "glGenQueries", 0);
    GLuint query = 0;
    gl().genQueries(1, &query);
    return static_cast<jint>(query);
}

GL_JNI(void, glDeleteQuery)(JNIEnv* env, jobject, jint query) {
    NEED(deleteQueries, "glDeleteQueries");
    const GLuint name = static_cast<GLuint>(query);
    gl().deleteQueries(1, &name);
}

GL_JNI(void, glBeginQuery)(JNIEnv* env, jobject, jint target, jint query) {
    NEED(beginQuery, "glBeginQuery");
    gl().beginQuery(static_cast<GLenum>(target), static_cast<GLuint>(query));
}

GL_JNI(void, glEndQuery)(JNIEnv* env, jobject, jint target) {
    NEED(endQuery, "glEndQuery");
    gl().endQuery(static_cast<GLenum>(target));
}

GL_JNI(void, glQueryCounter)(JNIEnv* env, jobject, jint query) {
    NEED(queryCounter, "glQueryCounter");
    gl().queryCounter(static_cast<GLuint>(query), GL_TIMESTAMP);
}

// The GPU's clock now (GL_TIMESTAMP, ns), the clock glQueryCounter's results are in
GL_JNI(jlong, glTimestamp)(JNIEnv* env, jobject) {
    NEED_OR(getInteger64v, "glGetInteger64v", 0);
    GLint64 value = 0;
    gl().getInteger64v(GL_TIMESTAMP, &value);
    return static_cast<jlong>(value);
}

GL_JNI(jboolean, glQueryResultAvailable)(JNIEnv* env, jobject, jint query) {
    NEED_OR(getQueryObjectiv, "glGetQueryObjectiv", JNI_FALSE);
    GLint available = 0;
    gl().getQueryObjectiv(static_cast<GLuint>(query), GL_QUERY_RESULT_AVAILABLE, &available);
    return available != 0 ? JNI_TRUE : JNI_FALSE;
}

GL_JNI(jlong, glQueryResult)(JNIEnv* env, jobject, jint query) {
    NEED_OR(getQueryObjectui64v, "glGetQueryObjectui64v", 0);
    GLuint64 value = 0;
    gl().getQueryObjectui64v(static_cast<GLuint>(query), GL_QUERY_RESULT, &value);
    return static_cast<jlong>(value);
}

GL_JNI(void, glBindBuffer)(JNIEnv* env, jobject, jint target, jint buffer) {
    NEED(bindBuffer, "glBindBuffer");
    gl().bindBuffer(static_cast<GLenum>(target), static_cast<GLuint>(buffer));
}
