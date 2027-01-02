#include <aaudio/AAudio.h>
#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define TAG "DelosAAudio"
#define CHANNELS 2
#define RING_MS 180 // The most sound kept waiting through repeated pauses and a burst on top (AudioStalls.kt)

typedef struct {
    AAudioStream *stream;
    pthread_mutex_t lock;
    atomic_bool failed;
    size_t capacity, read, count; // All positions and counts are stereo frames.
    size_t lowest;                // Least count after a read since takeLowestAAudio; capacity + 1: nothing read.
    time_t last_overflow;
    int16_t pcm[];
} Renderer;

static void copy_out(Renderer *r, int16_t *out, size_t frames) {
    size_t first = r->capacity - r->read;
    if (first > frames) first = frames;
    memcpy(out, r->pcm + r->read * CHANNELS, first * CHANNELS * sizeof(*out));
    memcpy(out + first * CHANNELS, r->pcm, (frames - first) * CHANNELS * sizeof(*out));
    r->read = (r->read + frames) % r->capacity;
    r->count -= frames;
}

static aaudio_data_callback_result_t render(AAudioStream *stream, void *user, void *audio, int32_t frames) {
    (void)stream;
    Renderer *r = user;
    int16_t *out = audio;
    pthread_mutex_lock(&r->lock);
    size_t available = r->count < (size_t)frames ? r->count : (size_t)frames;
    copy_out(r, out, available);
    if (r->count < r->lowest) r->lowest = r->count;
    pthread_mutex_unlock(&r->lock);
    memset(out + available * CHANNELS, 0, ((size_t)frames - available) * CHANNELS * sizeof(*out));
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void failed(AAudioStream *stream, void *user, aaudio_result_t error) {
    (void)stream;
    (void)error;
    Renderer *r = user;
    atomic_store_explicit(&r->failed, 1, memory_order_relaxed);
}

static void close_renderer(Renderer *r) {
    if (r->stream) AAudioStream_close(r->stream);
    pthread_mutex_destroy(&r->lock);
    free(r);
}

JNIEXPORT jlong JNICALL Java_com_limelight_binding_audio_AndroidAudioRenderer_openAAudio(
        JNIEnv *env, jclass type, jint rate) {
    (void)env;
    (void)type;
    size_t capacity = (size_t)rate * RING_MS / 1000;
    // Reserve the ring plus a producer-only JNI staging area; the callback only reads the ring.
    Renderer *r = calloc(1, sizeof(*r) + 2 * capacity * CHANNELS * sizeof(int16_t));
    if (!r) return 0;
    r->capacity = capacity;
    r->lowest = capacity + 1;
    r->last_overflow = -10;
    atomic_init(&r->failed, 0);
    if (pthread_mutex_init(&r->lock, NULL) != 0) { free(r); return 0; }
    AAudioStreamBuilder *builder = NULL;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK) { close_renderer(r); return 0; }
    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_GAME);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(builder, CHANNELS);
    AAudioStreamBuilder_setSampleRate(builder, rate);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setDataCallback(builder, render, r);
    AAudioStreamBuilder_setErrorCallback(builder, failed, r);
    const aaudio_sharing_mode_t modes[] = { AAUDIO_SHARING_MODE_EXCLUSIVE, AAUDIO_SHARING_MODE_SHARED };
    for (size_t i = 0; i < sizeof(modes) / sizeof(*modes); i++) {
        AAudioStreamBuilder_setSharingMode(builder, modes[i]);
        if (AAudioStreamBuilder_openStream(builder, &r->stream) != AAUDIO_OK) continue;
        AAudioStream *s = r->stream;
        if (AAudioStream_getFormat(s) == AAUDIO_FORMAT_PCM_I16 && AAudioStream_getChannelCount(s) == CHANNELS &&
                AAudioStream_getSampleRate(s) == rate &&
                AAudioStream_getPerformanceMode(s) == AAUDIO_PERFORMANCE_MODE_LOW_LATENCY) {
            int32_t burst = AAudioStream_getFramesPerBurst(s);
            if (burst > 0) AAudioStream_setBufferSizeInFrames(s, burst * 2);
            if (AAudioStream_requestStart(s) == AAUDIO_OK) {
                __android_log_print(ANDROID_LOG_INFO, TAG,
                        "Stream audio: AAudio sharing=%d performance=%d burst=%d buffer=%d ring=%zu frames",
                        AAudioStream_getSharingMode(s), AAudioStream_getPerformanceMode(s), burst,
                        AAudioStream_getBufferSizeInFrames(s), capacity);
                AAudioStreamBuilder_delete(builder);
                return (jlong)(intptr_t)r;
            }
        }
        AAudioStream_close(s);
        r->stream = NULL;
        atomic_store_explicit(&r->failed, 0, memory_order_relaxed);
    }
    AAudioStreamBuilder_delete(builder);
    close_renderer(r);
    return 0;
}

JNIEXPORT jboolean JNICALL Java_com_limelight_binding_audio_AndroidAudioRenderer_writeAAudio(
        JNIEnv *env, jclass type, jlong handle, jshortArray data, jfloat gain) {
    (void)type;
    Renderer *r = (Renderer *)(intptr_t)handle;
    if (atomic_load_explicit(&r->failed, memory_order_relaxed)) return JNI_FALSE;
    size_t frames = (size_t)(*env)->GetArrayLength(env, data) / CHANNELS;
    size_t truncated = frames > r->capacity ? frames - r->capacity : 0;
    frames -= truncated;
    int16_t *input = r->pcm + r->capacity * CHANNELS;
    (*env)->GetShortArrayRegion(env, data, (jsize)(truncated * CHANNELS), (jsize)(frames * CHANNELS), input);
    if (gain != 1.f) {
        for (size_t i = 0; i < frames * CHANNELS; i++) {
            float value = input[i] * gain;
            input[i] = value > INT16_MAX ? INT16_MAX : value < INT16_MIN ? INT16_MIN : (int16_t)value;
        }
    }
    pthread_mutex_lock(&r->lock);
    size_t dropped = r->count + frames > r->capacity ? r->count + frames - r->capacity : 0;
    r->read = (r->read + dropped) % r->capacity;
    r->count -= dropped;
    size_t write = (r->read + r->count) % r->capacity;
    size_t first = r->capacity - write;
    if (first > frames) first = frames;
    memcpy(r->pcm + write * CHANNELS, input, first * CHANNELS * sizeof(*input));
    memcpy(r->pcm, input + first * CHANNELS, (frames - first) * CHANNELS * sizeof(*input));
    r->count += frames;
    pthread_mutex_unlock(&r->lock);
    if (dropped || truncated) {
        struct timespec now;
        if (clock_gettime(CLOCK_MONOTONIC, &now) == 0 && now.tv_sec - r->last_overflow >= 10) {
            r->last_overflow = now.tv_sec;
            __android_log_print(ANDROID_LOG_WARN, TAG, "AAudio ring overflow: dropped %zu oldest frames", dropped + truncated);
        }
    }
    return JNI_TRUE;
}

// The least sound left behind the output since the last call, in frames (0: it ran dry), or -1 when nothing was read.
JNIEXPORT jint JNICALL Java_com_limelight_binding_audio_AndroidAudioRenderer_takeLowestAAudio(
        JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    Renderer *r = (Renderer *)(intptr_t)handle;
    pthread_mutex_lock(&r->lock);
    size_t lowest = r->lowest;
    r->lowest = r->capacity + 1;
    pthread_mutex_unlock(&r->lock);
    return lowest > r->capacity ? -1 : (jint)lowest;
}

// The frames the output takes at once.
JNIEXPORT jint JNICALL Java_com_limelight_binding_audio_AndroidAudioRenderer_burstAAudio(
        JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    return AAudioStream_getFramesPerBurst(((Renderer *)(intptr_t)handle)->stream);
}

JNIEXPORT void JNICALL Java_com_limelight_binding_audio_AndroidAudioRenderer_closeAAudio(
        JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    close_renderer((Renderer *)(intptr_t)handle);
}
