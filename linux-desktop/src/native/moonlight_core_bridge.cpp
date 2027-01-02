// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include "linux_moonbridge.h"
#include "ffmpeg_video_decoder.h"
#include "linux_audio_renderer.h"
#include "ControllerHaptics.h"
#include "egl_dma_buf_renderer.h"
#include "hdr_presenter_bridge.h"
#include "pyrowave_video.h"
#include "sdl_video_renderer.h"
#include "stream_limits.h"
#include "video_gl_frames.h"
#include <SDL.h>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/buffer.h>
#include <libavutil/error.h>
#include <libavutil/hwcontext.h>
#include <libavutil/pixdesc.h>
}

#include <algorithm>
#include <atomic>
#include <climits>
#include <cstdio>
#include <cstdarg>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <chrono>
#include <memory>
#include <map>
#include <cstdlib>
#include <sstream>
#include <mutex>
#include <set>
#include <string>
#include <thread>
#include <tuple>
#include <vector>

#if defined(__aarch64__)
#include <asm/hwcap.h>
#include <sys/auxv.h>
#endif
#include <unistd.h>

namespace {
JavaVM* g_vm = nullptr;
jobject g_listener = nullptr;
jobject g_renderer = nullptr;
jobject g_owner = nullptr;
bool g_is_connected = false;
std::atomic<bool> g_cancel_requested{false};
std::mutex g_refs_mutex;
// Serialize native start/stop across owners. Callback refs stay installed
// until common-c has stopped and joined its callback threads.
std::mutex g_lifecycle_mutex;
bool g_core_started = false;
thread_local bool g_prepared_start = false;
bool g_host_terminated = false;
std::vector<uint8_t> g_decode_buffer;
jmethodID g_stage_starting = nullptr;
jmethodID g_stage_complete = nullptr;
jmethodID g_stage_failed = nullptr;
jmethodID g_connection_started = nullptr;
jmethodID g_connection_terminated = nullptr;
jmethodID g_status_update = nullptr;
jmethodID g_rumble = nullptr;
jmethodID g_rumble_triggers = nullptr;
jmethodID g_motion_state = nullptr;
jmethodID g_controller_led = nullptr;
jmethodID g_adaptive_triggers = nullptr;
jmethodID g_controller_haptics = nullptr;
// The one Java array every waveform haptics packet is copied into (cbControllerHaptics: the control receive thread only)
jbyteArray g_haptics_pcm = nullptr;
// The sound that waits (NativeConnectionListener.onAudioSetup, onAudioArrived and onAudioPacket), and the one Java array the decoded
// packets are copied into (adjustAudio: the core's audio thread only)
jmethodID g_audio_setup = nullptr;
jmethodID g_audio_arrived = nullptr;
jmethodID g_audio_packet = nullptr;
jshortArray g_audio_pcm = nullptr;
jmethodID g_video_setup = nullptr;
jmethodID g_video_start = nullptr;
jmethodID g_video_stop = nullptr;
jmethodID g_video_cleanup = nullptr;
jmethodID g_video_present = nullptr;
jmethodID g_video_received = nullptr;
jmethodID g_video_unit = nullptr;
// The one Java array the decode units are copied into for DELOS Pearl's stream QP (reportUnitBytes), grown as frames need
jbyteArray g_video_unit_array = nullptr;
jsize g_video_unit_capacity = 0;
jmethodID g_video_gpu_present = nullptr;
jmethodID g_video_uses_paced_slots = nullptr;
jmethodID g_video_choose_slot = nullptr;
// An HDR stream's pacing (NativeStreamRenderer.chooseHdrSlot and onHdrFramePublished)
jmethodID g_video_hdr_slot = nullptr;
jmethodID g_video_hdr_published = nullptr;
jmethodID g_video_decoder_status = nullptr;
std::unique_ptr<FfmpegVideoDecoder> g_video_decoder;
std::mutex g_video_decoder_mutex;
// Every stream's sound output. It has its own lock: one here, held while a packet waited for room, kept the UI thread waiting too when
// it asked for the numbers (nativeAudioStats, DELOS-STREAM/DELOS-linux#57).
LinuxAudioRenderer g_audio_renderer;
// Audio packets left out because Moonlight's playout queue held too much (cbAudioSubmit), for the diagnostic log
std::atomic<uint64_t> g_audio_queue_drops{0};
FfmpegVideoSurface g_video_surface{};
int g_video_format = 0;
// A PyroWave stream's frames (pyrowave_video.h): decoded, and of those how many went to the window's GL as GPU slots
std::atomic<uint64_t> g_pyrowave_decoded{0};
std::atomic<uint64_t> g_pyrowave_gpu_frames{0};
int g_pyrowave_cpu_slot = 0;
// A PyroWave stream's backlog window (Android: pyrowave_renderer.cpp WindowStats, PyroWaveRenderer.STAT_*), taken and reset by
// nativeTakePyroWaveStats once a second for the statistics' PyroWave reading (PyroWaveBacklog). Times in microseconds on
// moonlight-common-c's clock. DELOS for Linux presents on the window's thread, not on the video thread: the fence, swapchain and
// present waits Android measures there stay 0.
struct PyroWaveWindow {
    uint32_t totalFrames = 0;
    uint32_t receivedFrames = 0;
    uint32_t renderedFrames = 0;
    uint32_t lostFrames = 0;
    uint32_t partialFrames = 0;
    uint32_t hostLatencyFrames = 0;
    uint32_t hostLatencyMin = 0;
    uint32_t hostLatencyMax = 0;
    uint64_t hostLatencyTotal = 0;
    uint32_t skippedFrames = 0;
    uint64_t stallTotalUs = 0;
    uint64_t stallMaxUs = 0;
    uint32_t submitAgeFrames = 0;
    uint64_t submitAgeTotalUs = 0;
    uint64_t submitAgeMaxUs = 0;
    uint32_t presentAgeFrames = 0;
    uint64_t presentAgeTotalUs = 0;
    uint64_t presentAgeMaxUs = 0;
};
std::mutex g_pyrowave_window_lock;
PyroWaveWindow g_pyrowave_window;
int g_pyrowave_window_last_frame = 0;
std::string g_pyrowave_status;
// An HDR stream's PyroWave frames (the HDR stream window's presentation): 4:2:0 planes from these pools, 16-bit for a 10-bit stream,
// handed to the presenter as FFmpeg software frames (hdr_presenter_api.h's submit). The presenter keeps its references; a pool frees
// its buffers once the last one is returned, after its uninit. g_pyrowave_full_range: the range the stream asked the PC for.
AVBufferPool* g_pyrowave_hdr_pools[3] = {};
int g_pyrowave_hdr_strides[3] = {};
bool g_pyrowave_hdr_wide = false;
bool g_pyrowave_full_range = false;
int g_video_rate = 60;
int g_surface_width = 0;
int g_surface_height = 0;
bool g_prefer_hardware_decoder = true;
std::string g_preferred_hardware_api;
std::string g_session_id = "unassigned";
std::string g_last_reported_decoder_status;
std::string g_video_presentation = "compose";
// An input-only stream (NativeMoonlightConnection.NO_PICTURE; Android: NoPictureRenderer): no decoder, the PC's one black picture is dropped
bool g_no_picture = false;
std::atomic<bool> g_egl_direct_active{false};
std::atomic<bool> g_first_video_frame_logged{false};
std::atomic<uint64_t> g_video_packets_received{0};
std::atomic<uint64_t> g_video_decode_units_submitted{0};
std::atomic<uint64_t> g_video_decode_units_dropped{0};
std::atomic<uint64_t> g_video_frames_delivered{0};
std::atomic<uint64_t> g_video_frames_dropped{0};
std::atomic<bool> g_video_accepting{false};
// The statistics panel's decode time (submit to converted frame) and the frames the network lost (gaps in frame numbers).
std::atomic<uint64_t> g_decode_ns_total{0};
std::atomic<uint64_t> g_decode_units_timed{0};
std::atomic<uint64_t> g_decode_queue_ns{0};
std::atomic<uint64_t> g_decode_work_ns{0};
std::atomic<uint64_t> g_output_frames{0};
// Decoded frame to the window's hand (GPU conversion or CPU plane copy and the renderer's callback), outside the decode time
std::atomic<uint64_t> g_hand_off_ns_total{0};
std::atomic<uint64_t> g_frames_lost{0};
// The overlay's receive figures (Android: StreamReceiveWindow, fed with each decode unit's enqueue time and length): the video bytes
// received, and the spacing of complete frames (count, sum and sum of squares in µs, gaps under a second) for its jitter
std::atomic<uint64_t> g_video_bytes_received{0};
std::atomic<uint64_t> g_arrival_gaps{0};
std::atomic<uint64_t> g_arrival_gap_us_total{0};
std::atomic<uint64_t> g_arrival_gap_us_squares{0};
uint64_t g_previous_enqueue_us = 0;
// The PC's own processing time of the frames that report it, in its tenths of a millisecond (frameHostProcessingLatency)
std::atomic<uint64_t> g_host_latency_frames{0};
std::atomic<uint64_t> g_host_latency_total{0};
int g_last_frame_number = 0;
std::chrono::steady_clock::time_point g_video_metrics_started;
uint64_t g_previous_decoded_frames = 0;
uint64_t g_previous_delivered_frames = 0;
std::mutex g_input_mutex;
// The keys the PC holds down: key code, modifiers and flags (a key's release must carry the flags of its press)
std::set<std::tuple<short, unsigned char, unsigned char>> g_pressed_keys;
std::set<int> g_pressed_mouse_buttons;

long long logTimestampMs() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count();
}

void logVideoCounters(const char* reason) {
    const auto now = std::chrono::steady_clock::now();
    const auto intervalMs = std::chrono::duration_cast<std::chrono::milliseconds>(now - g_video_metrics_started).count();
    FfmpegVideoDecoder::Diagnostics stats{};
    // Callers hold g_video_decoder_mutex, serializing this snapshot with the
    // decoder and its teardown without recursively locking the same mutex.
    if (g_video_decoder != nullptr) stats = g_video_decoder->diagnostics();
    stats.framesDecoded += g_pyrowave_decoded.load();
    stats.directFramesSubmitted += g_pyrowave_gpu_frames.load();
    const double intervalSeconds = std::max(0.001, static_cast<double>(intervalMs) / 1000.0);
    const uint64_t decodedDelta = stats.framesDecoded >= g_previous_decoded_frames ? stats.framesDecoded - g_previous_decoded_frames : stats.framesDecoded;
    const uint64_t delivered = g_video_frames_delivered.load();
    const uint64_t deliveredDelta = delivered >= g_previous_delivered_frames ? delivered - g_previous_delivered_frames : delivered;
    std::fprintf(stderr,
        "[DELOS video ts=%lld session=%s] counters reason=%s intervalMs=%lld decodeFps=%.2f deliveryFps=%.2f packetsReceived=%llu decodeUnitsSubmitted=%llu decodedFrames=%llu directFramesHandled=%llu hwMap=%llu/%llu hwTransfer=%llu/%llu deliveredFrames=%llu droppedUnits=%llu droppedFrames=%llu errors=%llu\n",
        logTimestampMs(), g_session_id.c_str(), reason, static_cast<long long>(intervalMs),
        decodedDelta / intervalSeconds, deliveredDelta / intervalSeconds,
        static_cast<unsigned long long>(g_video_packets_received.load()),
        static_cast<unsigned long long>(g_video_decode_units_submitted.load()),
        static_cast<unsigned long long>(stats.framesDecoded),
        static_cast<unsigned long long>(stats.directFramesSubmitted),
        static_cast<unsigned long long>(stats.hardwareMaps),
        static_cast<unsigned long long>(stats.hardwareMapAttempts),
        static_cast<unsigned long long>(stats.hardwareTransfers),
        static_cast<unsigned long long>(stats.hardwareTransferAttempts),
        static_cast<unsigned long long>(g_video_frames_delivered.load()),
        static_cast<unsigned long long>(g_video_decode_units_dropped.load()),
        static_cast<unsigned long long>(g_video_frames_dropped.load() + stats.droppedFrames),
        static_cast<unsigned long long>(stats.errors));
    g_video_metrics_started = now;
    g_previous_decoded_frames = stats.framesDecoded;
    g_previous_delivered_frames = delivered;
}

void releaseForwardedInput() {
    for (const auto& key : g_pressed_keys) {
        LiSendKeyboardEvent2(std::get<0>(key), KEY_ACTION_UP, static_cast<char>(std::get<1>(key)), static_cast<char>(std::get<2>(key)));
    }
    for (int button : g_pressed_mouse_buttons) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, button);
    g_pressed_keys.clear();
    g_pressed_mouse_buttons.clear();
}

int streamEncryptionFlags() {
    if (sysconf(_SC_NPROCESSORS_ONLN) <= 2) return ENCFLG_AUDIO;
#if defined(__x86_64__) || defined(__i386__)
    __builtin_cpu_init();
    if (__builtin_cpu_supports("aes")) return ENCFLG_ALL;
#elif defined(__aarch64__)
    if ((getauxval(AT_HWCAP) & HWCAP_AES) != 0) return ENCFLG_ALL;
#endif
    return ENCFLG_AUDIO;
}

struct NativeThreadAttachment {
    JavaVM* vm = nullptr;
    ~NativeThreadAttachment() { if (vm != nullptr) vm->DetachCurrentThread(); }
};

JNIEnv* callbackEnv() {
    if (g_vm == nullptr) return nullptr;
    JNIEnv* env = nullptr;
    const jint result = g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (result == JNI_OK) return env;
    if (result != JNI_EDETACHED || g_vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
        return nullptr;
    }
    // Only the native threads we attached are detached here, once at thread exit.
    thread_local NativeThreadAttachment attachment;
    attachment.vm = g_vm;
    return env;
}

void finishCallback(JNIEnv* env) {
    if (env->ExceptionCheck()) env->ExceptionClear();
}

int choosePacedSlot(int preferred, bool gpu) {
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return -1;
    const jint slot = env->CallIntMethod(g_renderer, g_video_choose_slot, preferred, gpu ? JNI_TRUE : JNI_FALSE);
    if (!env->ExceptionCheck()) return slot;
    finishCallback(env);
    return -1;
}

int choosePacedCpuSlot(int preferred) { return choosePacedSlot(preferred, false); }

struct GpuSlotChoice { bool paced; int slot; };
GpuSlotChoice chooseGpuSlot() {
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return {true, -1};
    const jboolean paced = env->CallBooleanMethod(g_renderer, g_video_uses_paced_slots);
    if (env->ExceptionCheck()) { finishCallback(env); return {true, -1}; }
    if (paced != JNI_TRUE) return {false, -1}; // The unpaced converter chooses its own slot.
    const jint slot = env->CallIntMethod(g_renderer, g_video_choose_slot, -1, JNI_TRUE);
    if (env->ExceptionCheck()) { finishCallback(env); return {true, -1}; }
    return {true, slot};
}

/**
 * The HDR window's slot for an HDR stream's next frame, chosen by the stream's pacing (the DELOS window's own, StreamPacing); -1 when
 * the frame is dropped (counted): no pacing, or a paced mode whose queue is full, as it drops an SDR frame.
 */
int chooseHdrWindowSlot() {
    JNIEnv* env = g_video_hdr_slot != nullptr && g_video_hdr_published != nullptr ? callbackEnv() : nullptr;
    if (env == nullptr) {
        DelosHdr::refuse("the stream has no pacing for it");
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return -1;
    }
    const jint slot = env->CallIntMethod(g_renderer, g_video_hdr_slot);
    if (env->ExceptionCheck() || slot < 0) {
        finishCallback(env);
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return -1;
    }
    return slot;
}

/**
 * An HDR stream's [frame] into the HDR window's [slot] ([chooseHdrWindowSlot]), then queued by the stream's pacing; whether it was.
 * An HDR stream's frames show only in its HDR window: one it does not take is dropped and counted, never shown in the DELOS window
 * (the stream's watchdog ends a stream whose window takes none). A console's frames carry their own metadata.
 */
bool publishToHdrWindow(const AVFrame* frame, int slot, int64_t pts) {
    if (!DelosHdr::submit(frame, slot, g_session_id != "playstation")) {
        DelosHdr::refuse("the HDR window did not take it");
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    JNIEnv* env = callbackEnv();
    if (env == nullptr) {
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    const jboolean queued = env->CallBooleanMethod(g_renderer, g_video_hdr_published, slot, static_cast<jlong>(pts));
    const bool published = !env->ExceptionCheck() && queued == JNI_TRUE;
    finishCallback(env);
    if (published) {
        DelosHdr::framePublished();
        g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
    } else {
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
    }
    return published;
}

/**
 * A VA-API frame as it is: to the HDR presenter's window during an HDR stream (hdr_presenter_bridge.h), to Lee's EGL window when
 * that presentation runs, else into a GPU slot the DELOS window's GL reads (video_gl_frames.h). False sends it through the CPU instead.
 */
bool submitHardwareFrame(const AVFrame* frame, int frameNumber, int64_t pts, int colorSpace) {
    if (g_video_presentation == "hdr") {
        const int slot = chooseHdrWindowSlot();
        if (slot >= 0) publishToHdrWindow(frame, slot, pts);
        return true;
    }
    if (g_video_presentation == "egl") {
        if (!g_egl_direct_active.load(std::memory_order_acquire) || !DelosEglVideo::submit(frame)) return false;
        g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
        return true;
    }
    if (g_video_presentation != "compose" || g_renderer == nullptr || g_video_gpu_present == nullptr) return false;
    // Unsupported or disabled direct rendering must retain CPU fallback, even if old GPU slots are held.
    if (!DelosGlFrames::enabled() || frame->format != AV_PIX_FMT_VAAPI || frame->hw_frames_ctx == nullptr) return false;
    uint64_t generation = 0;
    const auto choice = chooseGpuSlot();
    if (choice.paced && choice.slot < 0) {
        // The GPU path is supported but full. Consume this presentation drop; a CPU copy would bypass its capacity limit.
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return true;
    }
    const int slot = DelosGlFrames::convert(frame, colorSpace, generation, choice.slot);
    if (slot < 0) return false;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return false;
    const jboolean accepted = env->CallBooleanMethod(g_renderer, g_video_gpu_present, slot, static_cast<jlong>(generation),
        frame->width, frame->height, frameNumber, static_cast<jlong>(pts));
    const bool delivered = !env->ExceptionCheck() && accepted == JNI_TRUE;
    finishCallback(env);
    if (delivered) g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
    else g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
    // A paced renderer can decline a full queue. Do not copy the same decoded hardware frame again through the CPU path.
    return delivered || choice.paced;
}

void listenerVoid(jmethodID method, jint value) {
    if (g_listener == nullptr || method == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, method, value);
    finishCallback(env);
}

void cbStageStarting(int stage) {
    if (g_cancel_requested.exchange(false)) LiInterruptConnection();
    listenerVoid(g_stage_starting, stage);
}
void cbStageComplete(int stage) { listenerVoid(g_stage_complete, stage); }
void cbConnectionStarted() {
    if (g_listener == nullptr || g_connection_started == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_connection_started);
    finishCallback(env);
}
void cbConnectionTerminated(int error) {
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    jobject listener = nullptr;
    jmethodID terminated = nullptr;
    {
        // Common-c dispatches termination on a detached thread. Pin the
        // listener before stop can release its global references.
        std::lock_guard<std::mutex> refs(g_refs_mutex);
        if (g_listener != nullptr) {
            listener = env->NewLocalRef(g_listener);
            terminated = g_connection_terminated;
        }
        std::lock_guard<std::mutex> guard(g_input_mutex);
        if (g_is_connected) releaseForwardedInput();
        g_is_connected = false;
        g_host_terminated = true;
    }
    if (listener != nullptr) {
        env->CallVoidMethod(listener, terminated, error);
        env->DeleteLocalRef(listener);
    }
    finishCallback(env);
}
// Keep only this non-sensitive Moonlight diagnostic. Forwarding every upstream
// debug line can expose RTSP/session URLs, while this specific line explains
// the otherwise ambiguous normalized termination callback code.
void cbLogMessage(const char* format, ...) {
    if (format == nullptr) return;
    char message[512]{};
    va_list args;
    va_start(args, format);
    std::vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    constexpr char prefix[] = "Server notified termination reason:";
    if (std::strncmp(message, prefix, sizeof(prefix) - 1) == 0) {
        std::fprintf(stderr, "[DELOS Moonlight ts=%lld session=%s] %s",
                     logTimestampMs(), g_session_id.c_str(), message);
    }
}
void cbStatusUpdate(int status) { listenerVoid(g_status_update, status); }
void cbSetHdrMode(bool enabled) {
    std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] host HDR mode %s\n", logTimestampMs(), g_session_id.c_str(), enabled ? "on" : "off");
}
void cbRumble(unsigned short controller, unsigned short low, unsigned short high) {
    if (g_listener == nullptr || g_rumble == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_rumble, static_cast<jint>(controller), static_cast<jint>(low), static_cast<jint>(high));
    finishCallback(env);
}
void cbRumbleTriggers(uint16_t controller, uint16_t left, uint16_t right) {
    if (g_listener == nullptr || g_rumble_triggers == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_rumble_triggers, static_cast<jint>(controller), static_cast<jint>(left), static_cast<jint>(right));
    finishCallback(env);
}
// The host asks for a controller's accelerometer or gyroscope at [reportRateHz] (0: off): DelosStreamActivity.setMotionEventState.
void cbSetMotionEventState(uint16_t controller, uint8_t motionType, uint16_t reportRateHz) {
    if (g_listener == nullptr || g_motion_state == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_motion_state, static_cast<jint>(controller), static_cast<jint>(motionType), static_cast<jint>(reportRateHz));
    finishCallback(env);
}
// The host sets a controller's light bar (DelosStreamActivity.setControllerLED).
void cbSetControllerLED(uint16_t controller, uint8_t r, uint8_t g, uint8_t b) {
    if (g_listener == nullptr || g_controller_led == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_controller_led, static_cast<jint>(controller), static_cast<jint>(r), static_cast<jint>(g), static_cast<jint>(b));
    finishCallback(env);
}
// The host sets a DualSense's adaptive triggers: DS_EFFECT_* flags, each trigger's effect type and DS_EFFECT_PAYLOAD_SIZE bytes.
void cbSetAdaptiveTriggers(uint16_t controller, uint8_t eventFlags, uint8_t typeLeft, uint8_t typeRight, uint8_t* left, uint8_t* right) {
    if (g_listener == nullptr || g_adaptive_triggers == nullptr || left == nullptr || right == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    jbyteArray leftBytes = env->NewByteArray(DS_EFFECT_PAYLOAD_SIZE);
    jbyteArray rightBytes = env->NewByteArray(DS_EFFECT_PAYLOAD_SIZE);
    if (leftBytes != nullptr && rightBytes != nullptr) {
        env->SetByteArrayRegion(leftBytes, 0, DS_EFFECT_PAYLOAD_SIZE, reinterpret_cast<const jbyte*>(left));
        env->SetByteArrayRegion(rightBytes, 0, DS_EFFECT_PAYLOAD_SIZE, reinterpret_cast<const jbyte*>(right));
        env->CallVoidMethod(g_listener, g_adaptive_triggers, static_cast<jint>(controller), static_cast<jint>(eventFlags),
            static_cast<jint>(typeLeft), static_cast<jint>(typeRight), leftBytes, rightBytes);
    }
    if (leftBytes != nullptr) env->DeleteLocalRef(leftBytes);
    if (rightBytes != nullptr) env->DeleteLocalRef(rightBytes);
    finishCallback(env);
}
// Vibepollo waveform haptics (0x5601, ControllerHaptics.h): a DualSense's actuator PCM, 48 kHz S16LE stereo, [frames] pairs every
// 5 ms (Android: callbacks.c BridgeClControllerHaptics). The listener plays them before returning: one array serves every packet.
void cbControllerHaptics(uint16_t controller, uint32_t, const uint8_t* pcm, uint16_t frames) {
    if (g_listener == nullptr || g_controller_haptics == nullptr || pcm == nullptr || frames == 0 || frames > ML_HAPTICS_MAX_FRAMES) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    if (g_haptics_pcm == nullptr) {
        jbyteArray local = env->NewByteArray(ML_HAPTICS_MAX_FRAMES * ML_HAPTICS_FRAME_BYTES);
        if (local == nullptr) { finishCallback(env); return; }
        g_haptics_pcm = static_cast<jbyteArray>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        if (g_haptics_pcm == nullptr) { finishCallback(env); return; }
    }
    env->SetByteArrayRegion(g_haptics_pcm, 0, frames * ML_HAPTICS_FRAME_BYTES, reinterpret_cast<const jbyte*>(pcm));
    env->CallVoidMethod(g_listener, g_controller_haptics, static_cast<jint>(controller), g_haptics_pcm, static_cast<jint>(frames));
    finishCallback(env);
}
void cbStageFailed(int stage, int error) {
    if (g_listener == nullptr || g_stage_failed == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_stage_failed, stage, error);
    finishCallback(env);
}

bool setupVideoSurface(int width, int height, FfmpegVideoSurface& surface) {
    constexpr int slots = FfmpegVideoSurface::kSlots;
    if (width == g_surface_width && height == g_surface_height && g_video_surface.lumaRowBytes > 0) {
        surface = g_video_surface;
        return true;
    }
    if (g_renderer == nullptr || g_video_setup == nullptr) return false;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return false;
    // The renderer answers with its slots' luma addresses, their Cb addresses, their Cr addresses, then the luma and the chroma row bytes
    auto buffers = static_cast<jlongArray>(env->CallObjectMethod(g_renderer, g_video_setup, g_video_format, width, height, g_video_rate));
    bool failed = env->ExceptionCheck();
    bool accepted = false;
    if (!failed && buffers != nullptr && env->GetArrayLength(buffers) == 3 * slots + 2) {
        jlong values[3 * slots + 2]{};
        env->GetLongArrayRegion(buffers, 0, 3 * slots + 2, values);
        failed = env->ExceptionCheck();
        if (!failed && std::all_of(values, values + 3 * slots, [](jlong address) { return address != 0; }) &&
            values[3 * slots] >= width && values[3 * slots + 1] >= (width + 1) / 2) {
            for (int i = 0; i < slots; ++i) {
                g_video_surface.luma[i] = static_cast<uintptr_t>(values[i]);
                g_video_surface.cb[i] = static_cast<uintptr_t>(values[slots + i]);
                g_video_surface.cr[i] = static_cast<uintptr_t>(values[2 * slots + i]);
            }
            g_video_surface.lumaRowBytes = static_cast<int>(values[3 * slots]);
            g_video_surface.chromaRowBytes = static_cast<int>(values[3 * slots + 1]);
            if (g_video_presentation == "compose" && env->CallBooleanMethod(g_renderer, g_video_uses_paced_slots) == JNI_TRUE)
                g_video_surface.chooseSlot = choosePacedCpuSlot;
            else
                g_video_surface.chooseSlot = nullptr;
            g_surface_width = width;
            g_surface_height = height;
            accepted = true;
        }
    }
    if (buffers != nullptr) env->DeleteLocalRef(buffers);
    finishCallback(env);
    if (!accepted || failed) return false;
    surface = g_video_surface;
    return true;
}
bool presentVideoFrame(int slot, int width, int height, int frameNumber, int64_t pts, bool hdr, int colorSpace, bool fullRange) {
    if (g_video_presentation == "hdr") {
        // A frame the decoder made on the CPU (a software decoder, or a hardware frame read back): never shown in the DELOS window
        DelosHdr::refuse("decoded on the CPU");
        g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    bool nativeAccepted = false;
    if (g_video_presentation == "sdl" || g_video_presentation == "compare") {
        nativeAccepted = DelosSdlVideo::submitYuv420(reinterpret_cast<const uint8_t*>(g_video_surface.luma[slot]), g_video_surface.lumaRowBytes,
            reinterpret_cast<const uint8_t*>(g_video_surface.cb[slot]), reinterpret_cast<const uint8_t*>(g_video_surface.cr[slot]),
            g_video_surface.chromaRowBytes, width, height, colorSpace, fullRange,
            static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count()),
            static_cast<uint64_t>(static_cast<uint32_t>(frameNumber)));
        if (nativeAccepted && g_video_presentation == "sdl") {
            g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
            return true;
        }
    }
    if (g_renderer == nullptr || g_video_present == nullptr) return false;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return false;
    const jboolean accepted = env->CallBooleanMethod(g_renderer, g_video_present, slot, width, height, frameNumber,
                        static_cast<jlong>(pts), hdr ? JNI_TRUE : JNI_FALSE, colorSpace, fullRange ? JNI_TRUE : JNI_FALSE);
    const bool delivered = !env->ExceptionCheck() && accepted == JNI_TRUE;
    finishCallback(env);
    if (delivered || nativeAccepted) g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
    else g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
    return delivered;
}

void reportDecoderStatusIfChanged() {
    if ((g_video_decoder == nullptr && g_pyrowave_status.empty()) || g_video_decoder_status == nullptr || g_renderer == nullptr) return;
    const std::string current = g_video_decoder != nullptr
        ? std::string("ffmpeg=") + g_video_decoder->codecName() + " " + g_video_decoder->backendName() : g_pyrowave_status;
    // A growing hardware-frame count confirms output, but is not a decoder-path change on every frame.
    const auto framesAt = current.find(" hardware-frames=");
    const std::string state = framesAt == std::string::npos ? current : current.substr(0, framesAt) + " hardware-frames=confirmed";
    if (state == g_last_reported_decoder_status) return;
    g_last_reported_decoder_status = state;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    jstring status = env->NewStringUTF(current.c_str());
    if (status != nullptr) env->CallVoidMethod(g_renderer, g_video_decoder_status, status);
    if (status != nullptr) env->DeleteLocalRef(status);
    finishCallback(env);
}

/** The HDR window's PyroWave pools ([g_pyrowave_hdr_pools]) go; frames the presenter still holds keep their buffers until it lets go. */
void closePyroWaveHdrFrames() {
    for (auto& pool : g_pyrowave_hdr_pools) av_buffer_pool_uninit(&pool);
}

/** The pools for an HDR stream's [width] × [height] PyroWave frames, 16-bit samples when [wide]. */
bool setupPyroWaveHdrFrames(int width, int height, bool wide) {
    closePyroWaveHdrFrames();
    g_pyrowave_hdr_wide = wide;
    const int bytes = wide ? 2 : 1;
    // Rows 64-byte aligned, as FFmpeg's own frames (libplacebo uploads them row by row either way)
    const auto aligned = [](int value) { return (value + 63) & ~63; };
    const int widths[3] = {width, width / 2, width / 2};
    const int heights[3] = {height, height / 2, height / 2};
    for (int i = 0; i < 3; ++i) {
        g_pyrowave_hdr_strides[i] = aligned(widths[i] * bytes);
        g_pyrowave_hdr_pools[i] = av_buffer_pool_init(static_cast<size_t>(g_pyrowave_hdr_strides[i]) * static_cast<size_t>(heights[i]), nullptr);
        if (g_pyrowave_hdr_pools[i] == nullptr) {
            closePyroWaveHdrFrames();
            return false;
        }
    }
    return true;
}

/**
 * A PyroWave stream (Android: MediaCodecDecoderRenderer.setup creating PyroWaveRenderer): the Vulkan decoder of pyrowave_video.h. The
 * CPU slots [setupVideoSurface] made stay for the frames the window's GL cannot read. Its colour is what DelosLinuxStartConnection asks
 * the host for (BT.709, limited range), as Android passes its requested range and colour space. An HDR stream's frames (the HDR
 * stream window) go to the presenter as 4:2:0 planes, a 10-bit stream's (HDR10, Android's PyroWaveFormats: 4:2:0 only) in 16 bits.
 */
int setupPyroWave(int format, int width, int height, int rate) {
    const bool tenBit = (format & VIDEO_FORMAT_MASK_10BIT) != 0;
    const bool chroma444 = (format & VIDEO_FORMAT_MASK_YUV444) != 0;
    const bool hdrWindow = g_video_presentation == "hdr";
    if ((tenBit && (!hdrWindow || chroma444)) || !DelosPyroWave::open(width, height, chroma444, COLORSPACE_REC_709, false) ||
        (hdrWindow && !setupPyroWaveHdrFrames(width, height, tenBit))) {
        DelosPyroWave::close();
        std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] PyroWave decoder initialization failed: format=0x%x size=%dx%d presentation=%s\n",
                     logTimestampMs(), g_session_id.c_str(), format, width, height, g_video_presentation.c_str());
        return -1;
    }
    g_pyrowave_cpu_slot = 0;
    g_pyrowave_status = DelosPyroWave::description() + (hdrWindow ? (tenBit ? ", 10-bit planes into the HDR window" : ", planes into the HDR window") : "");
    std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] PyroWave decoder initialized: format=0x%x size=%dx%d fps=%d %s\n",
                 logTimestampMs(), g_session_id.c_str(), format, width, height, rate, g_pyrowave_status.c_str());
    reportDecoderStatusIfChanged();
    return 0;
}

/**
 * The overlay's receive figures of one complete frame (Android: MediaCodecDecoderRenderer's statsReceive.record(enqueueTimeUs,
 * decodeUnitLength) and its host processing latency). Caller holds g_video_decoder_mutex.
 */
/**
 * The decode unit's assembled frame for DELOS Pearl's stream QP (Android: submitDecodeUnit's streamQp.add), copied into one
 * reused Java array, so a frame allocates nothing on either side. Caller holds g_video_decoder_mutex.
 */
void reportUnitBytes(const uint8_t* data, size_t length) {
    if (g_renderer == nullptr || g_video_unit == nullptr || length > static_cast<size_t>(INT32_MAX)) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    const auto size = static_cast<jsize>(length);
    if (g_video_unit_array == nullptr || g_video_unit_capacity < size) {
        if (g_video_unit_array != nullptr) env->DeleteGlobalRef(g_video_unit_array);
        g_video_unit_array = nullptr;
        g_video_unit_capacity = 0;
        const jsize capacity = std::max<jsize>(size, 256 * 1024);
        jbyteArray local = env->NewByteArray(capacity);
        if (local == nullptr) { finishCallback(env); return; }
        g_video_unit_array = static_cast<jbyteArray>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        if (g_video_unit_array == nullptr) return;
        g_video_unit_capacity = capacity;
    }
    env->SetByteArrayRegion(g_video_unit_array, 0, size, reinterpret_cast<const jbyte*>(data));
    env->CallVoidMethod(g_renderer, g_video_unit, g_video_unit_array, static_cast<jint>(size));
    finishCallback(env);
}

void recordReceived(PDECODE_UNIT unit) {
    // Correlate the completed decode unit with its own eventual SDR/HDR picture. Translate clock domains using age,
    // never reinterpret the core clock as Java nanoTime. Missing enqueue timestamps stay unavailable.
    if (g_renderer != nullptr && g_video_received != nullptr) {
        if (JNIEnv* env = callbackEnv()) {
            const uint64_t nowUs = LiGetMicroseconds();
            const jlong ageNs = unit->enqueueTimeUs != 0 && unit->enqueueTimeUs <= nowUs
                ? static_cast<jlong>((nowUs - unit->enqueueTimeUs) * 1000) : -1;
            // The unit's frame number and size feed DELOS Pearl's bit-rate input (Android: submitDecodeUnit's pearlQuality.add)
            env->CallVoidMethod(g_renderer, g_video_received, static_cast<jlong>(unit->presentationTimeUs), ageNs,
                                static_cast<jint>(unit->frameNumber), static_cast<jint>(unit->fullLength));
            finishCallback(env);
        }
    }
    g_video_bytes_received.fetch_add(static_cast<uint64_t>(unit->fullLength), std::memory_order_relaxed);
    const uint64_t enqueued = unit->enqueueTimeUs;
    if (enqueued != 0) {
        // StreamReceiveWindow.record: a gap counts when it is positive and under a second
        if (g_previous_enqueue_us != 0 && enqueued > g_previous_enqueue_us && enqueued - g_previous_enqueue_us < 1000000) {
            const uint64_t gap = enqueued - g_previous_enqueue_us;
            g_arrival_gaps.fetch_add(1, std::memory_order_relaxed);
            g_arrival_gap_us_total.fetch_add(gap, std::memory_order_relaxed);
            g_arrival_gap_us_squares.fetch_add(gap * gap, std::memory_order_relaxed);
        }
        g_previous_enqueue_us = enqueued;
    }
    if (unit->frameHostProcessingLatency != 0) {
        g_host_latency_frames.fetch_add(1, std::memory_order_relaxed);
        g_host_latency_total.fetch_add(unit->frameHostProcessingLatency, std::memory_order_relaxed);
    }
}

/**
 * One PyroWave frame (Android: PyroWave_SubmitDecodeUnit): one buffer per RTP packet, lost packets zero-filled and typed
 * BUFFER_TYPE_LOST, record starts BUFFER_TYPE_RECORD_START. It goes to the window's GL as a GPU slot while the window can read
 * them, else through the CPU slots. Every frame is independent: a host keyframe is never asked for. Caller holds g_video_decoder_mutex.
 */
/**
 * One PyroWave frame into the backlog window, as PyroWave_SubmitDecodeUnit counts it (Android pyrowave_renderer.cpp:3794): the time
 * the call held the video thread (and with it common-c's socket reads), the frame's age when the decoder started on it and, when it
 * reached the window, when it was handed over; a frame that did not is skipped.
 */
struct PyroWaveWindowRecord {
    PDECODE_UNIT unit;
    uint64_t startUs = LiGetMicroseconds();
    bool partial = false;
    bool rendered = false;

    ~PyroWaveWindowRecord() {
        const uint64_t endUs = LiGetMicroseconds();
        const uint64_t stallUs = endUs > startUs ? endUs - startUs : 0;
        const auto ageUs = [](uint64_t now, uint64_t since) { return since != 0 && now > since ? now - since : 0; };
        const uint64_t submitAgeUs = ageUs(startUs, unit->receiveTimeUs);
        const uint64_t presentAgeUs = ageUs(endUs, unit->receiveTimeUs);
        std::lock_guard<std::mutex> lock(g_pyrowave_window_lock);
        PyroWaveWindow& w = g_pyrowave_window;
        if (g_pyrowave_window_last_frame != 0 && unit->frameNumber > g_pyrowave_window_last_frame + 1) {
            w.lostFrames += static_cast<uint32_t>(unit->frameNumber - g_pyrowave_window_last_frame - 1);
            w.totalFrames += static_cast<uint32_t>(unit->frameNumber - g_pyrowave_window_last_frame - 1);
        }
        g_pyrowave_window_last_frame = unit->frameNumber;
        w.totalFrames++;
        w.receivedFrames++;
        w.stallTotalUs += stallUs;
        w.stallMaxUs = std::max(w.stallMaxUs, stallUs);
        if (unit->receiveTimeUs != 0) {
            w.submitAgeFrames++;
            w.submitAgeTotalUs += submitAgeUs;
            w.submitAgeMaxUs = std::max(w.submitAgeMaxUs, submitAgeUs);
        }
        if (rendered) {
            w.renderedFrames++;
            if (unit->receiveTimeUs != 0) {
                w.presentAgeFrames++;
                w.presentAgeTotalUs += presentAgeUs;
                w.presentAgeMaxUs = std::max(w.presentAgeMaxUs, presentAgeUs);
            }
        } else {
            w.skippedFrames++;
        }
        if (partial) w.partialFrames++;
        if (unit->frameHostProcessingLatency != 0) {
            const uint32_t latency = unit->frameHostProcessingLatency;
            w.hostLatencyMin = w.hostLatencyFrames == 0 ? latency : std::min(w.hostLatencyMin, latency);
            w.hostLatencyMax = std::max(w.hostLatencyMax, latency);
            w.hostLatencyTotal += latency;
            w.hostLatencyFrames++;
        }
    }
};

/**
 * An HDR stream's decoded PyroWave frame (after [DelosPyroWave::push]) into the HDR window: 4:2:0 planes ([setupPyroWaveHdrFrames])
 * as an FFmpeg software frame the presenter uploads, in the colour Android's renderer shows it in (pyrowave_renderer.cpp: hdrActive =
 * a 10-bit stream while the host is in HDR mode, then BT.2020 PQ passed through as HDR10; otherwise the SDR matrix, BT.709 here). The
 * transform is centre-sited (pyrowave.h). -1 when it did not decode, 0 when the window did not take it, 1 when it is queued there.
 */
int presentPyroWaveHdr(PDECODE_UNIT unit) {
    const int slot = chooseHdrWindowSlot();
    if (slot < 0) return 0;
    AVFrame* frame = av_frame_alloc();
    if (frame == nullptr) return -1;
    frame->format = g_pyrowave_hdr_wide ? AV_PIX_FMT_YUV420P16 : AV_PIX_FMT_YUV420P;
    frame->width = g_surface_width;
    frame->height = g_surface_height;
    for (int i = 0; i < 3; ++i) {
        frame->buf[i] = av_buffer_pool_get(g_pyrowave_hdr_pools[i]);
        if (frame->buf[i] == nullptr) {
            av_frame_free(&frame);
            return -1;
        }
        frame->data[i] = frame->buf[i]->data;
        frame->linesize[i] = g_pyrowave_hdr_strides[i];
    }
    const bool decoded = g_pyrowave_hdr_wide
        ? DelosPyroWave::decodeToPlanes16(reinterpret_cast<uint16_t*>(frame->data[0]), frame->linesize[0],
              reinterpret_cast<uint16_t*>(frame->data[1]), reinterpret_cast<uint16_t*>(frame->data[2]), frame->linesize[1])
        : DelosPyroWave::decodeToPlanes(frame->data[0], frame->linesize[0], frame->data[1], frame->data[2], frame->linesize[1]);
    if (!decoded) {
        av_frame_free(&frame);
        return -1;
    }
    const bool hdr = g_pyrowave_hdr_wide && LiGetCurrentHostDisplayHdrMode();
    frame->color_range = g_pyrowave_full_range ? AVCOL_RANGE_JPEG : AVCOL_RANGE_MPEG;
    frame->color_primaries = hdr ? AVCOL_PRI_BT2020 : AVCOL_PRI_BT709;
    frame->color_trc = hdr ? AVCOL_TRC_SMPTE2084 : AVCOL_TRC_BT709;
    frame->colorspace = hdr ? AVCOL_SPC_BT2020_NCL : AVCOL_SPC_BT709;
    frame->chroma_location = AVCHROMA_LOC_CENTER;
    frame->pts = static_cast<int64_t>(unit->presentationTimeUs);
    const bool published = publishToHdrWindow(frame, slot, static_cast<int64_t>(unit->presentationTimeUs));
    av_frame_free(&frame);
    return published ? 1 : 0;
}

int submitPyroWave(PDECODE_UNIT unit) {
    PyroWaveWindowRecord record{unit};
    static thread_local std::vector<uint8_t> frame;
    static thread_local std::vector<PyroWaveFraming::Segment> segments;
    frame.resize(static_cast<size_t>(unit->fullLength));
    segments.clear();
    size_t offset = 0;
    for (PLENTRY entry = unit->bufferList; entry != nullptr; entry = entry->next) {
        g_video_packets_received.fetch_add(1, std::memory_order_relaxed);
        if (entry->data == nullptr || entry->length < 0) continue;
        if (offset + static_cast<size_t>(entry->length) > frame.size()) frame.resize(offset + static_cast<size_t>(entry->length));
        std::memcpy(frame.data() + offset, entry->data, static_cast<size_t>(entry->length));
        segments.push_back({offset, static_cast<size_t>(entry->length), entry->bufferType == BUFFER_TYPE_LOST,
                            entry->bufferType == BUFFER_TYPE_RECORD_START});
        offset += static_cast<size_t>(entry->length);
        record.partial |= entry->bufferType == BUFFER_TYPE_LOST;
    }
    if (g_last_frame_number != 0 && unit->frameNumber > g_last_frame_number + 1) {
        g_frames_lost.fetch_add(static_cast<uint64_t>(unit->frameNumber - g_last_frame_number - 1), std::memory_order_relaxed);
    }
    g_last_frame_number = unit->frameNumber;
    const uint64_t nowUs = LiGetMicroseconds();
    const uint64_t queuedNs = unit->enqueueTimeUs != 0 && unit->enqueueTimeUs <= nowUs ? (nowUs - unit->enqueueTimeUs) * 1000 : 0;
    const auto started = std::chrono::steady_clock::now();
    const auto pushed = DelosPyroWave::push(frame.data(), offset, segments, unit->pyrowaveCriticalPackets);
    if (pushed != DelosPyroWave::Result::Decoded) {
        g_video_decode_units_dropped.fetch_add(1, std::memory_order_relaxed);
        return DR_OK;
    }
    g_output_frames.fetch_add(1, std::memory_order_relaxed);
    bool delivered = false;
    bool decoded = false;
    if (g_video_presentation == "hdr") {
        // An HDR stream's frames show only in its HDR window
        const int shown = presentPyroWaveHdr(unit);
        if (shown < 0) {
            g_video_decode_units_dropped.fetch_add(1, std::memory_order_relaxed);
            return DR_OK;
        }
        decoded = true;
        record.rendered = shown > 0;
    } else if (DelosGlFrames::enabled() && g_video_presentation == "compose" && g_renderer != nullptr && g_video_gpu_present != nullptr) {
        const int preferred = g_video_surface.chooseSlot ? choosePacedSlot(-1, true) : -1;
        if (g_video_surface.chooseSlot && preferred < 0) {
            // The paced renderer's GPU slots are all queued: this frame gives way, as a VA-API frame does
            g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
            return DR_OK;
        }
        int slot = -1;
        uint64_t generation = 0;
        if (DelosPyroWave::decodeToSlot(preferred, slot, generation)) {
            decoded = true;
            g_pyrowave_gpu_frames.fetch_add(1, std::memory_order_relaxed);
            JNIEnv* env = callbackEnv();
            if (env != nullptr) {
                const jboolean accepted = env->CallBooleanMethod(g_renderer, g_video_gpu_present, slot, static_cast<jlong>(generation),
                    g_surface_width, g_surface_height, unit->frameNumber, static_cast<jlong>(unit->presentationTimeUs));
                delivered = !env->ExceptionCheck() && accepted == JNI_TRUE;
                finishCallback(env);
            }
            record.rendered = delivered;
            if (delivered) g_video_frames_delivered.fetch_add(1, std::memory_order_relaxed);
            else g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
        } else {
            DelosGlFrames::disable("PyroWave's Vulkan images cannot be handed to the window");
        }
    }
    if (!decoded) {
        const int preferred = g_pyrowave_cpu_slot;
        g_pyrowave_cpu_slot = (g_pyrowave_cpu_slot + 1) % FfmpegVideoSurface::kSlots;
        const int slot = g_video_surface.chooseSlot ? g_video_surface.chooseSlot(preferred) : preferred;
        if (slot < 0 || slot >= FfmpegVideoSurface::kSlots) {
            g_video_frames_dropped.fetch_add(1, std::memory_order_relaxed);
            return DR_OK;
        }
        if (!DelosPyroWave::decodeToPlanes(reinterpret_cast<uint8_t*>(g_video_surface.luma[slot]), g_video_surface.lumaRowBytes,
                reinterpret_cast<uint8_t*>(g_video_surface.cb[slot]), reinterpret_cast<uint8_t*>(g_video_surface.cr[slot]),
                g_video_surface.chromaRowBytes)) {
            g_video_decode_units_dropped.fetch_add(1, std::memory_order_relaxed);
            return DR_OK;
        }
        decoded = true;
        presentVideoFrame(slot, g_surface_width, g_surface_height, unit->frameNumber, static_cast<int64_t>(unit->presentationTimeUs),
            false, COLORSPACE_REC_709, false);
        record.rendered = true;
    }
    g_pyrowave_decoded.fetch_add(1, std::memory_order_relaxed);
    const auto submitNs = static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now() - started).count());
    g_decode_ns_total.fetch_add(queuedNs + submitNs, std::memory_order_relaxed);
    g_decode_queue_ns.fetch_add(queuedNs, std::memory_order_relaxed);
    g_decode_work_ns.fetch_add(submitNs, std::memory_order_relaxed);
    g_decode_units_timed.fetch_add(1, std::memory_order_relaxed);
    if (!g_first_video_frame_logged.exchange(true)) {
        std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] first decoded video frame: %dx%d backend=%s (%s)\n",
                     logTimestampMs(), g_session_id.c_str(), g_surface_width, g_surface_height, g_pyrowave_status.c_str(),
                     DelosGlFrames::enabled() ? "GPU frames" : "CPU frames");
    }
    if (std::chrono::steady_clock::now() - g_video_metrics_started >= std::chrono::seconds(5)) logVideoCounters("periodic");
    return DR_OK;
}

int cbVideoSetup(int format, int width, int height, int rate, void*, int) {
    std::lock_guard<std::mutex> decoderGuard(g_video_decoder_mutex);
    g_video_accepting.store(false, std::memory_order_release);
    g_first_video_frame_logged.store(false);
    g_video_decoder.reset();
    DelosGlFrames::reset();
    DelosPyroWave::close();
    closePyroWaveHdrFrames();
    g_pyrowave_status.clear();
    g_pyrowave_decoded.store(0);
    g_pyrowave_gpu_frames.store(0);
    {
        std::lock_guard<std::mutex> lock(g_pyrowave_window_lock);
        g_pyrowave_window = {};
        g_pyrowave_window_last_frame = 0;
    }
    g_video_packets_received.store(0);
    g_video_decode_units_submitted.store(0);
    g_video_decode_units_dropped.store(0);
    g_video_frames_delivered.store(0);
    g_video_frames_dropped.store(0);
    g_decode_ns_total.store(0);
    g_decode_units_timed.store(0);
    g_decode_queue_ns.store(0);
    g_decode_work_ns.store(0);
    g_output_frames.store(0);
    g_hand_off_ns_total.store(0);
    g_frames_lost.store(0);
    g_video_bytes_received.store(0);
    g_arrival_gaps.store(0);
    g_arrival_gap_us_total.store(0);
    g_arrival_gap_us_squares.store(0);
    g_previous_enqueue_us = 0;
    g_host_latency_frames.store(0);
    g_host_latency_total.store(0);
    g_last_frame_number = 0;
    g_video_metrics_started = std::chrono::steady_clock::now();
    g_previous_decoded_frames = 0;
    g_previous_delivered_frames = 0;
    g_video_format = format;
    g_video_rate = rate;
    g_last_reported_decoder_status.clear();
    FfmpegVideoSurface surface;
    if (!setupVideoSurface(width, height, surface)) return -1;
    if ((format & VIDEO_FORMAT_MASK_PYROWAVE) != 0) return setupPyroWave(format, width, height, rate);
    g_video_decoder = std::make_unique<FfmpegVideoDecoder>(
        [](int frameWidth, int frameHeight, FfmpegVideoSurface& target) {
            return setupVideoSurface(frameWidth, frameHeight, target);
        },
        [](int slot, int frameWidth, int frameHeight, int frameNumber, int64_t pts, bool hdr, int colorSpace, bool fullRange) {
            return presentVideoFrame(slot, frameWidth, frameHeight, frameNumber, pts, hdr, colorSpace, fullRange);
        },
        [](const AVFrame* frame, int frameNumber, int64_t pts, int colorSpace) { return submitHardwareFrame(frame, frameNumber, pts, colorSpace); });
    const char* codec = (format & VIDEO_FORMAT_MASK_H264) != 0 ? "H.264" : ((format & VIDEO_FORMAT_MASK_H265) != 0 ? "HEVC"
        : ((format & VIDEO_FORMAT_MASK_AV1) != 0 ? "AV1" : "unknown"));
    if (!g_video_decoder->open(format, width, height, g_prefer_hardware_decoder, g_preferred_hardware_api)) {
        std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] FFmpeg decoder initialization failed: codec=%s format=0x%x size=%dx%d hardware-requested=%s\n",
                     logTimestampMs(), g_session_id.c_str(),
                     codec, format, width, height, g_prefer_hardware_decoder ? "yes" : "no");
        g_video_decoder.reset();
        return -1;
    }
    std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] FFmpeg decoder initialized: codec=%s format=0x%x size=%dx%d fps=%d %s\n",
                 logTimestampMs(), g_session_id.c_str(),
                 codec, format, width, height, rate, g_video_decoder->backendName().c_str());
    reportDecoderStatusIfChanged();
    return 0;
}
void rendererVoid(jmethodID method) {
    if (g_renderer == nullptr || method == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_renderer, method);
    finishCallback(env);
}
void cbVideoStart() {
    std::lock_guard<std::mutex> decoderGuard(g_video_decoder_mutex);
    g_video_accepting.store(true, std::memory_order_release);
    rendererVoid(g_video_start);
}
void cbVideoStop() {
    // Moonlight invokes stop() before interrupting and joining VideoDec. A
    // flush here would race avcodec_receive_frame/av_hwframe_transfer_data in
    // submitDecodeUnit. Keep the decoder alive until cleanup(), which occurs
    // after Moonlight has joined its decoder thread.
    {
        std::lock_guard<std::mutex> decoderGuard(g_video_decoder_mutex);
        g_video_accepting.store(false, std::memory_order_release);
        logVideoCounters("final-stop");
    }
    rendererVoid(g_video_stop);
}
void cbVideoCleanup() {
    {
        std::lock_guard<std::mutex> decoderGuard(g_video_decoder_mutex);
        g_video_accepting.store(false, std::memory_order_release);
        g_video_decoder.reset();
        DelosGlFrames::reset();
        DelosPyroWave::close();
        closePyroWaveHdrFrames();
        g_pyrowave_status.clear();
        g_video_surface = {};
        g_surface_width = 0;
        g_surface_height = 0;
        if (g_video_unit_array != nullptr) {
            if (JNIEnv* env = callbackEnv()) env->DeleteGlobalRef(g_video_unit_array);
        }
        g_video_unit_array = nullptr;
        g_video_unit_capacity = 0;
    }
    rendererVoid(g_video_cleanup);
}

int cbVideoSubmit(PDECODE_UNIT unit) {
    std::lock_guard<std::mutex> decoderGuard(g_video_decoder_mutex);
    const bool pyroWave = (g_video_format & VIDEO_FORMAT_MASK_PYROWAVE) != 0;
    if (!g_video_accepting.load(std::memory_order_acquire) || (g_video_decoder == nullptr && !pyroWave) || unit == nullptr ||
        unit->fullLength <= 0 || unit->fullLength > 256 * 1024 * 1024) {
        g_video_decode_units_dropped.fetch_add(1, std::memory_order_relaxed);
        return pyroWave ? DR_OK : DR_NEED_IDR;
    }
    g_video_decode_units_submitted.fetch_add(1, std::memory_order_relaxed);
    recordReceived(unit);
    if (pyroWave) return submitPyroWave(unit);
    for (PLENTRY entry = unit->bufferList; entry != nullptr; entry = entry->next) {
        g_video_packets_received.fetch_add(1, std::memory_order_relaxed);
    }
    const auto length = static_cast<size_t>(unit->fullLength);
    g_decode_buffer.resize(length + AV_INPUT_BUFFER_PADDING_SIZE);
    size_t copied = 0;
    for (PLENTRY entry = unit->bufferList; entry != nullptr; entry = entry->next) {
        if (entry->data == nullptr || entry->length <= 0 || static_cast<size_t>(entry->length) > length - copied) return DR_NEED_IDR;
        std::memcpy(g_decode_buffer.data() + copied, entry->data, static_cast<size_t>(entry->length));
        copied += static_cast<size_t>(entry->length);
    }
    if (copied != length) return DR_NEED_IDR;
    std::memset(g_decode_buffer.data() + length, 0, AV_INPUT_BUFFER_PADDING_SIZE);
    reportUnitBytes(g_decode_buffer.data(), length);
    if (g_last_frame_number != 0 && unit->frameNumber > g_last_frame_number + 1) {
        g_frames_lost.fetch_add(static_cast<uint64_t>(unit->frameNumber - g_last_frame_number - 1), std::memory_order_relaxed);
    }
    g_last_frame_number = unit->frameNumber;
    // Decode time as Moonlight Qt counts it: from the decode unit's queueing (common-c) until FFmpeg returned the frame, so
    // the wait in the decode-unit queue counts and the hand-off to the window does not
    const uint64_t nowUs = LiGetMicroseconds();
    const uint64_t queuedNs = unit->enqueueTimeUs != 0 && unit->enqueueTimeUs <= nowUs ? (nowUs - unit->enqueueTimeUs) * 1000 : 0;
    const uint64_t handOffBefore = g_video_decoder->diagnostics().handOffNanos;
    const int framesBefore = g_video_decoder->decodedFrameCount();
    const auto decodeStarted = std::chrono::steady_clock::now();
    const int result = g_video_decoder->submit(g_decode_buffer.data(), length, unit->frameNumber, unit->frameType,
        static_cast<int64_t>(unit->presentationTimeUs), unit->hdrActive, unit->colorspace);
    const auto submitNs = static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now() - decodeStarted).count());
    const uint64_t handOffAfter = g_video_decoder->diagnostics().handOffNanos;
    const uint64_t handOffNs = handOffAfter >= handOffBefore ? handOffAfter - handOffBefore : handOffAfter;
    const uint64_t workNs = submitNs - std::min(handOffNs, submitNs);
    g_decode_ns_total.fetch_add(queuedNs + workNs, std::memory_order_relaxed);
    g_decode_queue_ns.fetch_add(queuedNs, std::memory_order_relaxed);
    g_decode_work_ns.fetch_add(workNs, std::memory_order_relaxed);
    g_output_frames.fetch_add(static_cast<uint64_t>(std::max(0, g_video_decoder->decodedFrameCount() - framesBefore)), std::memory_order_relaxed);
    g_hand_off_ns_total.fetch_add(handOffNs, std::memory_order_relaxed);
    g_decode_units_timed.fetch_add(1, std::memory_order_relaxed);
    reportDecoderStatusIfChanged();
    if (g_video_decoder->decodedFrameCount() > 0 && !g_first_video_frame_logged.exchange(true)) {
        std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] first decoded video frame: %dx%d backend=%s\n",
                     logTimestampMs(), g_session_id.c_str(),
                     g_surface_width, g_surface_height, g_video_decoder->backendName().c_str());
    }
    if (result != DR_OK) g_video_decode_units_dropped.fetch_add(1, std::memory_order_relaxed);
    if (std::chrono::steady_clock::now() - g_video_metrics_started >= std::chrono::seconds(5)) {
        logVideoCounters("periodic");
    }
    return result;
}

/** The stream's sound opened: the listener's backlog starts anew (Android: AndroidAudioRenderer.setup). */
void setUpBacklog(int sampleRate, int channels) {
    if (g_listener == nullptr || g_audio_setup == nullptr) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(g_listener, g_audio_setup, sampleRate, channels);
    finishCallback(env);
}

/** Whether the packet with [pendingMs] of sound behind it in the core's queue plays (the shared AudioBacklog.takes). */
bool takesAudio(int pendingMs) {
    if (g_listener == nullptr || g_audio_arrived == nullptr) return true;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return true;
    const jboolean takes = env->CallBooleanMethod(g_listener, g_audio_arrived, pendingMs);
    if (env->ExceptionCheck()) { finishCallback(env); return true; }
    return takes == JNI_TRUE;
}

/**
 * A decoded packet [pcm] before it plays, with [backlogMs] of sound waiting in front of it (negative: unknown) at an output that takes
 * [blockMs] at once: after a stall the listener gives back a shorter one, while hardly any sound waits a longer one (the shared
 * AudioBacklog.play; Android: AndroidAudioRenderer.playDecodedAudio), or the same one with other samples. Any failure leaves it as it is.
 */
void adjustAudio(std::vector<std::int16_t>& pcm, float backlogMs, float blockMs, bool ranDry) {
    if (g_listener == nullptr || g_audio_packet == nullptr || pcm.empty()) return;
    JNIEnv* env = callbackEnv();
    if (env == nullptr) return;
    const auto size = static_cast<jsize>(pcm.size());
    if (g_audio_pcm == nullptr || env->GetArrayLength(g_audio_pcm) != size) {
        if (g_audio_pcm != nullptr) env->DeleteGlobalRef(g_audio_pcm);
        g_audio_pcm = nullptr;
        jshortArray local = env->NewShortArray(size);
        if (local == nullptr) { finishCallback(env); return; }
        g_audio_pcm = static_cast<jshortArray>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        if (g_audio_pcm == nullptr) return;
    }
    env->SetShortArrayRegion(g_audio_pcm, 0, size, pcm.data());
    auto played = static_cast<jshortArray>(env->CallObjectMethod(g_listener, g_audio_packet, g_audio_pcm, backlogMs, blockMs, ranDry ? JNI_TRUE : JNI_FALSE));
    if (env->ExceptionCheck()) { finishCallback(env); return; }
    if (played == nullptr) return;
    // The packet itself comes back while enough sound waits and not too much, but quieter while a start's loader shows (LaunchFade)
    const jsize length = env->GetArrayLength(played);
    if (length > 0) {
        pcm.resize(static_cast<size_t>(length));
        env->GetShortArrayRegion(played, 0, length, pcm.data());
    }
    // This thread never returns to Java, which would free it
    env->DeleteLocalRef(played);
}

int cbAudioInit(int audioConfig, const POPUS_MULTISTREAM_CONFIGURATION opus, void*, int) {
    (void)audioConfig;
    if (opus == nullptr || opus->channelCount < 1 || opus->channelCount > AUDIO_CONFIGURATION_MAX_CHANNEL_COUNT) return -1;
    if (!g_audio_renderer.initialize(opus->sampleRate, opus->channelCount, opus->streams,
            opus->coupledStreams, opus->mapping, opus->channelCount, opus->samplesPerFrame)) {
        std::fprintf(stderr, "[DELOS stream] Opus/PulseAudio-compatible output initialization failed: rate=%d channels=%d\n",
                     opus->sampleRate, opus->channelCount);
        return -1;
    }
    std::fprintf(stderr, "[DELOS stream] Opus audio initialized: rate=%d channels=%d backend=%s\n",
                 opus->sampleRate, opus->channelCount, g_audio_renderer.backendName().c_str());
    setUpBacklog(opus->sampleRate, opus->channelCount);
    return 0;
}
void cbAudioStart() {
    g_audio_queue_drops.store(0, std::memory_order_relaxed);
    const bool started = g_audio_renderer.start();
    const auto stats = g_audio_renderer.takeStats();
    std::fprintf(stderr, "[DELOS stream ts=%lld session=%s] audio renderer start: rate=%d channels=%d backend=%s started=%s\n",
                 logTimestampMs(), g_session_id.c_str(), stats.sampleRate, stats.channels, g_audio_renderer.backendName().c_str(),
                 started ? "yes" : "no");
    if (!started) LiInterruptConnection();
}
void cbAudioStop() { g_audio_renderer.stop(); }
void cbAudioCleanup() { g_audio_renderer.cleanup(); }
void cbAudioSubmit(char* data, int length) {
    if (length < 0 || (data == nullptr && length != 0) || length > 65536) return;
    // Keep the playout queue bounded like Android's audio renderer: 40 ms, more while the network pauses again and again
    const int pendingMs = LiGetPendingAudioDuration();
    if (!takesAudio(pendingMs)) {
        g_audio_queue_drops.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    // The write blocks once the server's queue is full, so a backlog waits in that queue and in the core's
    g_audio_renderer.submit(reinterpret_cast<const unsigned char*>(data), length,
        [pendingMs](std::vector<std::int16_t>& pcm, const LinuxAudioRenderer::Queue& queue, bool ranDry) {
            adjustAudio(pcm, queue.queuedMs < 0 ? queue.queuedMs : queue.queuedMs + static_cast<float>(pendingMs), queue.blockMs, ranDry);
        });
}

CONNECTION_LISTENER_CALLBACKS connectionCallbacks = {
    .stageStarting = cbStageStarting, .stageComplete = cbStageComplete, .stageFailed = cbStageFailed,
    .connectionStarted = cbConnectionStarted, .connectionTerminated = cbConnectionTerminated,
    .logMessage = cbLogMessage,
    .rumble = cbRumble, .connectionStatusUpdate = cbStatusUpdate, .setHdrMode = cbSetHdrMode, .rumbleTriggers = cbRumbleTriggers,
    .setMotionEventState = cbSetMotionEventState, .setControllerLED = cbSetControllerLED, .setAdaptiveTriggers = cbSetAdaptiveTriggers,
    // Set, it advertises ML_FF_HAPTICS_PCM: a pad announced with LI_CCAP_HAPTICS_PCM (SdlController) gets the host's waveforms
    .controllerHaptics = cbControllerHaptics,
};
DECODER_RENDERER_CALLBACKS videoCallbacks = {
    .setup = cbVideoSetup, .start = cbVideoStart, .stop = cbVideoStop, .cleanup = cbVideoCleanup,
    .submitDecodeUnit = cbVideoSubmit,
};
AUDIO_RENDERER_CALLBACKS audioCallbacks = {
    .init = cbAudioInit, .start = cbAudioStart, .stop = cbAudioStop, .cleanup = cbAudioCleanup,
    .decodeAndPlaySample = cbAudioSubmit, .capabilities = CAPABILITY_SUPPORTS_ARBITRARY_AUDIO_DURATION,
};

void releaseRefs(JNIEnv* env) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_listener != nullptr) env->DeleteGlobalRef(g_listener);
    if (g_renderer != nullptr) env->DeleteGlobalRef(g_renderer);
    if (g_owner != nullptr) env->DeleteGlobalRef(g_owner);
    g_listener = nullptr;
    g_renderer = nullptr;
    g_owner = nullptr;
    g_cancel_requested.store(false);
}

bool installRefs(JNIEnv* env, jobject owner, jobject listener, jobject renderer) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_listener != nullptr || g_renderer != nullptr) return false;
    jclass listenerClass = env->GetObjectClass(listener);
    jclass rendererClass = env->GetObjectClass(renderer);
    if (listenerClass == nullptr || rendererClass == nullptr) return false;
    g_stage_starting = env->GetMethodID(listenerClass, "onStageStarting", "(I)V");
    g_stage_complete = env->GetMethodID(listenerClass, "onStageComplete", "(I)V");
    g_stage_failed = env->GetMethodID(listenerClass, "onStageFailed", "(II)V");
    g_connection_started = env->GetMethodID(listenerClass, "onConnectionStarted", "()V");
    g_connection_terminated = env->GetMethodID(listenerClass, "onConnectionTerminated", "(I)V");
    g_status_update = env->GetMethodID(listenerClass, "onStatusUpdate", "(I)V");
    g_rumble = env->GetMethodID(listenerClass, "onRumble", "(III)V");
    g_rumble_triggers = env->GetMethodID(listenerClass, "onRumbleTriggers", "(III)V");
    // Optional: a listener without it (a smoke test's) gets no motion requests
    g_motion_state = env->GetMethodID(listenerClass, "onSetMotionEventState", "(III)V");
    if (g_motion_state == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_controller_led = env->GetMethodID(listenerClass, "onSetControllerLED", "(IIII)V");
    if (g_controller_led == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_adaptive_triggers = env->GetMethodID(listenerClass, "onSetAdaptiveTriggers", "(IIII[B[B)V");
    if (g_adaptive_triggers == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_controller_haptics = env->GetMethodID(listenerClass, "onControllerHaptics", "(I[BI)V");
    if (g_controller_haptics == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_audio_setup = env->GetMethodID(listenerClass, "onAudioSetup", "(II)V");
    if (g_audio_setup == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_audio_arrived = env->GetMethodID(listenerClass, "onAudioArrived", "(I)Z");
    if (g_audio_arrived == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_audio_packet = env->GetMethodID(listenerClass, "onAudioPacket", "([SFFZ)[S");
    if (g_audio_packet == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_video_received = env->GetMethodID(rendererClass, "onVideoFrameReceived", "(JJII)V");
    if (g_video_received == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_video_unit = env->GetMethodID(rendererClass, "onVideoUnit", "([BI)V");
    if (g_video_unit == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_video_setup = env->GetMethodID(rendererClass, "setupVideo", "(IIII)[J");
    g_video_start = env->GetMethodID(rendererClass, "startVideo", "()V");
    g_video_stop = env->GetMethodID(rendererClass, "stopVideo", "()V");
    g_video_cleanup = env->GetMethodID(rendererClass, "cleanupVideo", "()V");
    g_video_present = env->GetMethodID(rendererClass, "onVideoFramePresented", "(IIIIJZIZ)Z");
    g_video_gpu_present = env->GetMethodID(rendererClass, "onGpuFramePresented", "(IJIIIJ)Z");
    g_video_uses_paced_slots = env->GetMethodID(rendererClass, "usesPacedSlots", "()Z");
    g_video_choose_slot = env->GetMethodID(rendererClass, "chooseVideoSlot", "(IZ)I");
    // Optional: a renderer without an HDR window (a smoke test's) has no HDR pacing
    g_video_hdr_slot = env->GetMethodID(rendererClass, "chooseHdrSlot", "()I");
    if (g_video_hdr_slot == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_video_hdr_published = env->GetMethodID(rendererClass, "onHdrFramePublished", "(IJ)Z");
    if (g_video_hdr_published == nullptr && env->ExceptionCheck()) env->ExceptionClear();
    g_video_decoder_status = env->GetMethodID(rendererClass, "onDecoderStatus", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(listenerClass);
    env->DeleteLocalRef(rendererClass);
    if (env->ExceptionCheck() || g_stage_starting == nullptr || g_stage_complete == nullptr || g_stage_failed == nullptr ||
        g_connection_started == nullptr || g_connection_terminated == nullptr || g_status_update == nullptr ||
        g_rumble == nullptr || g_rumble_triggers == nullptr ||
        g_video_setup == nullptr || g_video_start == nullptr || g_video_stop == nullptr || g_video_cleanup == nullptr ||
        g_video_present == nullptr || g_video_gpu_present == nullptr || g_video_decoder_status == nullptr ||
        g_video_uses_paced_slots == nullptr || g_video_choose_slot == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    g_listener = env->NewGlobalRef(listener);
    g_renderer = env->NewGlobalRef(renderer);
    g_owner = env->NewGlobalRef(owner);
    if (g_listener == nullptr || g_renderer == nullptr || g_owner == nullptr) {
        if (g_listener != nullptr) env->DeleteGlobalRef(g_listener);
        if (g_renderer != nullptr) env->DeleteGlobalRef(g_renderer);
        if (g_owner != nullptr) env->DeleteGlobalRef(g_owner);
        g_listener = nullptr;
        g_renderer = nullptr;
        g_owner = nullptr;
        return false;
    }
    return true;
}

int preferredColorRange(jboolean fullRange) {
    return fullRange == JNI_TRUE ? COLOR_RANGE_FULL : COLOR_RANGE_LIMITED;
}

jstring smokeDescription(JNIEnv* env, jboolean fullRange) {
    SERVER_INFORMATION server{};
    STREAM_CONFIGURATION stream{};
    CONNECTION_LISTENER_CALLBACKS conn{};
    DECODER_RENDERER_CALLBACKS video{};
    AUDIO_RENDERER_CALLBACKS audio{};
    LiInitializeServerInformation(&server);
    LiInitializeStreamConfiguration(&stream);
    LiInitializeConnectionCallbacks(&conn);
    LiInitializeVideoCallbacks(&video);
    LiInitializeAudioCallbacks(&audio);
    server.address = "smoke.invalid";
    server.serverInfoAppVersion = "7.1.431";
    server.serverCodecModeSupport = SCM_H264;
    stream.width = 1280;
    stream.height = 720;
    stream.fps = 60;
    stream.bitrate = 10000;
    stream.packetSize = 1392;
    stream.streamingRemotely = STREAM_CFG_AUTO;
    stream.audioConfiguration = AUDIO_CONFIGURATION_STEREO;
    stream.supportedVideoFormats = VIDEO_FORMAT_H264;
    stream.colorRange = preferredColorRange(fullRange);
    if (server.serverCodecModeSupport != SCM_H264 || stream.width != 1280 || stream.height != 720 ||
        stream.fps != 60 || stream.audioConfiguration != AUDIO_CONFIGURATION_STEREO || conn.stageStarting != nullptr ||
        video.setup != nullptr || audio.init != nullptr || LiGetStageName(STAGE_RTSP_HANDSHAKE) == nullptr) return nullptr;
    return env->NewStringUTF(stream.colorRange == COLOR_RANGE_FULL
        ? "dry-run: SERVER_INFORMATION, STREAM_CONFIGURATION colorRange=full; no host contacted"
        : "dry-run: SERVER_INFORMATION, STREAM_CONFIGURATION colorRange=limited; no host contacted");
}
} // namespace

extern "C" int DelosLinuxStartConnection(PSERVER_INFORMATION server, PSTREAM_CONFIGURATION stream, int videoCapabilities) {
    if (!g_prepared_start) return -2;
    stream->encryptionFlags = streamEncryptionFlags();
    videoCallbacks.capabilities = videoCapabilities;
    // Without video callbacks the core takes every picture with DR_OK, so it asks for no key frame
    return LiStartConnection(server, stream, &connectionCallbacks, g_no_picture ? nullptr : &videoCallbacks, &audioCallbacks, nullptr, 0, nullptr, 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_init(JNIEnv* env, jclass) {
    // Platform callbacks use the VM registered when the host loaded the library.
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm != g_vm) {
        if (jclass error = env->FindClass("java/lang/IllegalStateException")) {
            env->ThrowNew(error, "MoonBridge native connection library is not initialized");
        }
    }
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) { g_vm = vm; return JNI_VERSION_1_6; }

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeStageName(JNIEnv* env, jobject, jint stage) {
    const char* name = LiGetStageName(stage);
    return name ? env->NewStringUTF(name) : nullptr;
}
extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeClockMillis(JNIEnv*, jobject) { return static_cast<jlong>(LiGetMillis()); }
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeCanDecode(JNIEnv*, jobject, jint format) {
    // PyroWave: a Vulkan 1.3 device with its features (Android: PyroWaveRenderer.isAvailable); its HDR10 in 4:2:0 only (PyroWaveFormats),
    // shown in the HDR stream window
    if ((format & VIDEO_FORMAT_MASK_PYROWAVE) != 0) {
        const bool hdr444 = (format & VIDEO_FORMAT_MASK_10BIT) != 0 && (format & VIDEO_FORMAT_MASK_YUV444) != 0;
        return !hdr444 && DelosPyroWave::available() ? JNI_TRUE : JNI_FALSE;
    }
    return FfmpegVideoDecoder::canDecode(format) ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativePyroWaveSmoke(JNIEnv* env, jobject, jint width, jint height, jboolean chroma444) {
    return env->NewStringUTF(DelosPyroWave::smoke(width, height, chroma444 == JNI_TRUE).c_str());
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeLaunchQueryParameters(JNIEnv* env, jobject) {
    const char* query = LiGetLaunchUrlQueryParameters();
    return query ? env->NewStringUTF(query) : nullptr;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeConnectionSmoke(JNIEnv* env, jobject, jboolean fullRange) { return smokeDescription(env, fullRange); }
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeCallbackSmoke(JNIEnv* env, jobject owner, jobject listener, jobject renderer) {
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    if (!installRefs(env, owner, listener, renderer)) return JNI_FALSE;
    cbStageStarting(STAGE_RTSP_HANDSHAKE);
    cbStageComplete(STAGE_RTSP_HANDSHAKE);
    cbConnectionStarted();
    cbStatusUpdate(1);
    cbRumble(0, 1000, 2000);
    cbRumbleTriggers(0, 3000, 4000);
    // Two frames of waveform haptics for controller 1: left 0x0102 and right 0x0304, then left -1 and right 0x7fff
    const uint8_t haptics[]{0x02, 0x01, 0x04, 0x03, 0xff, 0xff, 0xff, 0x7f};
    cbControllerHaptics(1, 9, haptics, 2);
    // A packet the listener shortens and then lengthens, and what became of it each time
    setUpBacklog(48000, 2);
    if (takesAudio(40) || !takesAudio(35)) return JNI_FALSE;
    std::vector<std::int16_t> sound{1, -1, 2, -2, 3, -3};
    adjustAudio(sound, 25.5f, 5.0f, false);
    adjustAudio(sound, -1.0f, 5.0f, true);
    adjustAudio(sound, 0.0f, 5.0f, false);
    bool ok = cbVideoSetup(VIDEO_FORMAT_H264, 1280, 720, 60, nullptr, 0) == 0;
    cbVideoStart();
    presentVideoFrame(1, 1280, 720, 7, 123456, false, COLORSPACE_REC_709, false);
    cbVideoStop();
    cbStageFailed(STAGE_VIDEO_STREAM_INIT, -42);
    cbConnectionTerminated(0);
    cbVideoCleanup();
    releaseRefs(env);
    return ok ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeVideoSmoke(JNIEnv* env, jobject, jint codec, jbyteArray sample, jboolean forceSoftware) {
    if (sample == nullptr) return nullptr;
    const jsize length = env->GetArrayLength(sample);
    if (length <= 0 || length > 32 * 1024 * 1024) return nullptr;
    std::vector<uint8_t> compressed(static_cast<size_t>(length) + AV_INPUT_BUFFER_PADDING_SIZE);
    env->GetByteArrayRegion(sample, 0, length, reinterpret_cast<jbyte*>(compressed.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    std::vector<uint8_t> lumaPlanes[FfmpegVideoSurface::kSlots];
    std::vector<uint8_t> cbPlanes[FfmpegVideoSurface::kSlots];
    std::vector<uint8_t> crPlanes[FfmpegVideoSurface::kSlots];
    int imageWidth = 0;
    int imageHeight = 0;
    uint64_t checksum = 1469598103934665603ULL;
    uint64_t visibleSamples = 0;
    uint64_t sampledPixels = 0;
    uint64_t variedFrames = 0;
    uint64_t previousFrameHash = 0;
    std::map<int, int> frameNumbers;
    int previousFrameNumber = 0;
    int reorderedFrames = 0;
    int invalidFrameMetadata = 0;
    FfmpegVideoDecoder decoder(
        [&](int width, int height, FfmpegVideoSurface& surface) {
            const int chromaWidth = (width + 1) / 2;
            if (width != imageWidth || height != imageHeight) {
                imageWidth = width;
                imageHeight = height;
                for (auto& plane : lumaPlanes) plane.assign(static_cast<size_t>(width) * height, 0);
                for (auto& plane : cbPlanes) plane.assign(static_cast<size_t>(chromaWidth) * ((height + 1) / 2), 0);
                for (auto& plane : crPlanes) plane.assign(static_cast<size_t>(chromaWidth) * ((height + 1) / 2), 0);
            }
            surface.lumaRowBytes = width;
            surface.chromaRowBytes = chromaWidth;
            for (int slot = 0; slot < FfmpegVideoSurface::kSlots; ++slot) {
                surface.luma[slot] = reinterpret_cast<uintptr_t>(lumaPlanes[slot].data());
                surface.cb[slot] = reinterpret_cast<uintptr_t>(cbPlanes[slot].data());
                surface.cr[slot] = reinterpret_cast<uintptr_t>(crPlanes[slot].data());
            }
            return true;
        },
        [&](int slot, int, int, int number, int64_t ptsUs, bool, int, bool) -> bool {
            ++frameNumbers[number];
            if (number < previousFrameNumber) ++reorderedFrames;
            previousFrameNumber = number;
            if (ptsUs != static_cast<int64_t>(number) * 83333 || number <= 0) ++invalidFrameMetadata;
            if (slot < 0 || slot >= FfmpegVideoSurface::kSlots) return false;
            const int chromaWidth = (imageWidth + 1) / 2;
            uint64_t frameHash = 1469598103934665603ULL;
            const int sampleColumns = std::min(imageWidth, 8);
            const int sampleRows = std::min(imageHeight, 8);
            for (int y = 0; y < sampleRows; ++y) {
                const int py = (y * imageHeight) / sampleRows;
                for (int x = 0; x < sampleColumns; ++x) {
                    const int px = (x * imageWidth) / sampleColumns;
                    const size_t chromaIndex = static_cast<size_t>(py / 2) * chromaWidth + static_cast<size_t>(px / 2);
                    // Luma, Cb and Cr of the pixel; visible means brighter than black's luma (16) by a margin
                    const uint8_t values[] = {lumaPlanes[slot][static_cast<size_t>(py) * imageWidth + px], cbPlanes[slot][chromaIndex], crPlanes[slot][chromaIndex]};
                    for (const uint8_t value : values) {
                        checksum = (checksum ^ value) * 1099511628211ULL;
                        frameHash = (frameHash ^ value) * 1099511628211ULL;
                    }
                    ++sampledPixels;
                    if (values[0] > 32) ++visibleSamples;
                }
            }
            if (variedFrames == 0 || frameHash != previousFrameHash) ++variedFrames;
            previousFrameHash = frameHash;
            return true;
        });
    if (!decoder.open(codec, 320, 180, forceSoftware != JNI_TRUE)) return nullptr;
    const AVCodecID codecId = (codec & VIDEO_FORMAT_MASK_H264) != 0 ? AV_CODEC_ID_H264 : AV_CODEC_ID_HEVC;
    AVCodecParserContext* parser = av_parser_init(codecId);
    const AVCodec* parserCodec = avcodec_find_decoder(codecId);
    AVCodecContext* parserContext = parserCodec == nullptr ? nullptr : avcodec_alloc_context3(parserCodec);
    if (parser == nullptr || parserContext == nullptr) {
        if (parser != nullptr) av_parser_close(parser);
        if (parserContext != nullptr) avcodec_free_context(&parserContext);
        return nullptr;
    }
    int frameNumber = 0;
    size_t offset = 0;
    std::vector<uint8_t> packet;
    const auto submitParsed = [&](const uint8_t* data, int bytes) {
        packet.resize(static_cast<size_t>(bytes) + AV_INPUT_BUFFER_PADDING_SIZE);
        std::memcpy(packet.data(), data, bytes);
        std::memset(packet.data() + bytes, 0, AV_INPUT_BUFFER_PADDING_SIZE);
        ++frameNumber;
        return decoder.submit(packet.data(), static_cast<size_t>(bytes), frameNumber, static_cast<int>(FRAME_TYPE_IDR),
                              static_cast<int64_t>(frameNumber) * 83333, false, COLORSPACE_REC_709);
    };
    while (offset < static_cast<size_t>(length)) {
        uint8_t* parsed = nullptr;
        int parsedLength = 0;
        const int consumed = av_parser_parse2(parser, parserContext, &parsed, &parsedLength,
            compressed.data() + offset, length - static_cast<int>(offset), AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
        if (consumed < 0) break;
        offset += static_cast<size_t>(consumed);
        if (parsedLength > 0 && submitParsed(parsed, parsedLength) == DR_NEED_IDR) break;
        if (consumed == 0 && parsedLength == 0) break;
    }
    for (;;) {
        uint8_t* parsed = nullptr;
        int parsedLength = 0;
        const int consumed = av_parser_parse2(parser, parserContext, &parsed, &parsedLength, nullptr, 0,
                                               AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
        if (consumed < 0 || parsedLength == 0) break;
        if (submitParsed(parsed, parsedLength) == DR_NEED_IDR) break;
    }
    av_parser_close(parser);
    avcodec_free_context(&parserContext);
    if (decoder.flush() < 0 || decoder.decodedFrameCount() == 0 || visibleSamples == 0 || variedFrames < 2) return nullptr;
    const auto& stats = decoder.diagnostics();
    char result[512]{};
    std::snprintf(result, sizeof(result), "backend=%s frames=%d delivered=%llu dropped=%llu packets=%llu hw-map=%llu/%llu hw-transfer=%llu/%llu errors=%llu size=%dx%d contentChecksum=%016llx pictureSamples=%llu visibleSamples=%llu variedContentFrames=%llu uniqueFrameNumbers=%zu reorderedFrames=%d invalidFrameMetadata=%d",
                  decoder.backendName().c_str(), decoder.decodedFrameCount(),
                  static_cast<unsigned long long>(stats.framesDelivered),
                  static_cast<unsigned long long>(stats.droppedFrames),
                  static_cast<unsigned long long>(stats.packetsSubmitted),
                  static_cast<unsigned long long>(stats.hardwareMaps),
                  static_cast<unsigned long long>(stats.hardwareMapAttempts),
                  static_cast<unsigned long long>(stats.hardwareTransfers),
                  static_cast<unsigned long long>(stats.hardwareTransferAttempts),
                  static_cast<unsigned long long>(stats.errors),
                  imageWidth, imageHeight,
                  static_cast<unsigned long long>(checksum),
                  static_cast<unsigned long long>(sampledPixels),
                  static_cast<unsigned long long>(visibleSamples),
                  static_cast<unsigned long long>(variedFrames), frameNumbers.size(), reorderedFrames, invalidFrameMetadata);
    return env->NewStringUTF(result);
}

// Drives the stream's own video path with a local Annex-B sample, paced at [fps] as the network delivers it: the video callbacks
// (setup, start, submit of one decode unit per frame, stop, cleanup) into the Kotlin [renderer], exactly as a connection does. No host
// is contacted. Returns the decode units submitted, or a negative step that failed.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativePipelineSmoke(JNIEnv* env, jobject owner, jobject listener, jobject renderer,
                                                                         jint codec, jbyteArray sample, jint width, jint height, jint fps,
                                                                         jboolean preferHardware) {
    if (sample == nullptr || fps < 1 || fps > 240 || width < 16 || height < 16 || width > 8192 || height > 8192) return -1;
    const jsize length = env->GetArrayLength(sample);
    if (length <= 0 || length > 64 * 1024 * 1024) return -1;
    std::vector<uint8_t> compressed(static_cast<size_t>(length) + AV_INPUT_BUFFER_PADDING_SIZE);
    env->GetByteArrayRegion(sample, 0, length, reinterpret_cast<jbyte*>(compressed.data()));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return -1; }
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    if (!installRefs(env, owner, listener, renderer)) return -2;
    g_session_id = "pipeline-smoke";
    g_video_presentation = "compose";
    DelosGlFrames::enable();
    g_prefer_hardware_decoder = preferHardware == JNI_TRUE;
    g_preferred_hardware_api.clear();
    if ((codec & VIDEO_FORMAT_MASK_PYROWAVE) != 0) {
        // PyroWave: one synthetic frame from the vendored encoder (the sample is not used), sent [frames] times as the host's packets
        std::vector<uint8_t> source[3];
        std::vector<uint8_t> frame;
        std::vector<PyroWaveFraming::Segment> segments;
        if (!DelosPyroWave::encodeSynthetic(width, height, (codec & VIDEO_FORMAT_MASK_YUV444) != 0, source, frame, segments).empty()) {
            releaseRefs(env);
            return -4;
        }
        if (cbVideoSetup(codec, width, height, fps, nullptr, 0) != 0) { releaseRefs(env); return -3; }
        cbVideoStart();
        std::vector<LENTRY> entries(segments.size());
        const auto interval = std::chrono::nanoseconds(1'000'000'000LL / fps);
        auto due = std::chrono::steady_clock::now();
        int submitted = 0;
        const int frames = static_cast<int>(length);
        while (submitted < frames) {
            std::this_thread::sleep_until(due);
            due += interval;
            for (size_t i = 0; i < segments.size(); ++i) {
                entries[i] = LENTRY{};
                entries[i].data = reinterpret_cast<char*>(frame.data() + segments[i].offset);
                entries[i].length = static_cast<int>(segments[i].size);
                entries[i].bufferType = BUFFER_TYPE_RECORD_START;
                entries[i].next = i + 1 < segments.size() ? &entries[i + 1] : nullptr;
            }
            DECODE_UNIT unit{};
            unit.frameNumber = ++submitted;
            unit.frameType = FRAME_TYPE_IDR;
            unit.fullLength = static_cast<int>(frame.size());
            unit.bufferList = entries.data();
            unit.presentationTimeUs = static_cast<uint64_t>(submitted) * 1'000'000ULL / static_cast<uint64_t>(fps);
            unit.colorspace = COLORSPACE_REC_709;
            unit.enqueueTimeUs = LiGetMicroseconds();
            cbVideoSubmit(&unit);
        }
        cbVideoStop();
        cbVideoCleanup();
        releaseRefs(env);
        return submitted;
    }
    if (cbVideoSetup(codec, width, height, fps, nullptr, 0) != 0) { releaseRefs(env); return -3; }
    cbVideoStart();
    const AVCodecID codecId = (codec & VIDEO_FORMAT_MASK_H264) != 0 ? AV_CODEC_ID_H264 : AV_CODEC_ID_HEVC;
    AVCodecParserContext* parser = av_parser_init(codecId);
    const AVCodec* parserCodec = avcodec_find_decoder(codecId);
    AVCodecContext* parserContext = parserCodec == nullptr ? nullptr : avcodec_alloc_context3(parserCodec);
    int submitted = 0;
    if (parser != nullptr && parserContext != nullptr) {
        const auto interval = std::chrono::nanoseconds(1'000'000'000LL / fps);
        auto due = std::chrono::steady_clock::now();
        const auto submit = [&](uint8_t* data, int bytes) {
            std::this_thread::sleep_until(due);
            due += interval;
            LENTRY entry{};
            entry.data = reinterpret_cast<char*>(data);
            entry.length = bytes;
            entry.bufferType = BUFFER_TYPE_PICDATA;
            DECODE_UNIT unit{};
            unit.frameNumber = ++submitted;
            unit.frameType = FRAME_TYPE_PFRAME;
            unit.fullLength = bytes;
            unit.bufferList = &entry;
            unit.presentationTimeUs = static_cast<uint64_t>(submitted) * 1'000'000ULL / static_cast<uint64_t>(fps);
            unit.colorspace = COLORSPACE_REC_709;
            unit.enqueueTimeUs = LiGetMicroseconds();
            cbVideoSubmit(&unit);
        };
        size_t offset = 0;
        while (offset < static_cast<size_t>(length)) {
            uint8_t* parsed = nullptr;
            int parsedLength = 0;
            const int consumed = av_parser_parse2(parser, parserContext, &parsed, &parsedLength,
                compressed.data() + offset, length - static_cast<int>(offset), AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
            if (consumed < 0) break;
            offset += static_cast<size_t>(consumed);
            if (parsedLength > 0) submit(parsed, parsedLength);
            if (consumed == 0 && parsedLength == 0) break;
        }
        for (;;) {
            uint8_t* parsed = nullptr;
            int parsedLength = 0;
            const int consumed = av_parser_parse2(parser, parserContext, &parsed, &parsedLength, nullptr, 0, AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
            if (consumed < 0 || parsedLength == 0) break;
            submit(parsed, parsedLength);
        }
    }
    if (parser != nullptr) av_parser_close(parser);
    if (parserContext != nullptr) avcodec_free_context(&parserContext);
    cbVideoStop();
    cbVideoCleanup();
    releaseRefs(env);
    return submitted;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightCore_nativeAudioSmoke(JNIEnv* env, jobject) {
    int decodedFrames = 0;
    int concealedFrames = 0;
    std::uint64_t checksum = 0;
    if (!LinuxAudioRenderer::decoderSmoke(decodedFrames, concealedFrames, checksum)) return nullptr;
    char result[128]{};
    std::snprintf(result, sizeof(result), "decoder=opus-multistream frames=%d plc=%d channels=2 rate=48000 checksum=%016llx playback=not-attempted",
                  decodedFrames, concealedFrames, static_cast<unsigned long long>(checksum));
    return env->NewStringUTF(result);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeStart(
    JNIEnv* env, jobject owner, jstring sessionId, jstring address, jstring appVersion, jstring gfeVersion, jstring sessionUrl,
    jint codecSupport, jint width, jint height, jint fps, jint bitrate, jint packetSize, jint streamingRemotely, jint audioConfiguration,
    jint supportedFormats, jint refreshRate, jstring preferredHardwareApi, jstring selectedRenderer,
    jstring selectedRendererImplementation,
    jbyteArray inputKey, jbyteArray inputIv,
    jobject listener, jobject renderer, jboolean preferHardwareDecoder, jboolean fullRange, jobject shutdownRequested) {
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    if (sessionId == nullptr || address == nullptr || appVersion == nullptr || inputKey == nullptr || inputIv == nullptr || listener == nullptr || renderer == nullptr ||
        env->GetArrayLength(inputKey) != 16 || env->GetArrayLength(inputIv) != 16 || codecSupport == 0 ||
        !DelosStreamLimits::accepts(width, height, fps, bitrate) || packetSize < 16 || supportedFormats == 0) {
        return -1;
    }
    if (!installRefs(env, owner, listener, renderer)) return -2;
    {
        std::lock_guard<std::mutex> input(g_input_mutex);
        g_host_terminated = false;
    }
    // Close may have raced the handshake before this owner installed its refs.
    // Read that owner's flag after installation; later closes see the installed owner.
    jclass cancellationClass = env->GetObjectClass(shutdownRequested);
    jmethodID isCancelled = cancellationClass == nullptr ? nullptr : env->GetMethodID(cancellationClass, "get", "()Z");
    const bool cancelled = isCancelled != nullptr && env->CallBooleanMethod(shutdownRequested, isCancelled);
    if (cancellationClass != nullptr) env->DeleteLocalRef(cancellationClass);
    if (isCancelled == nullptr || env->ExceptionCheck() || cancelled) {
        releaseRefs(env);
        return -5;
    }

    const char* session = env->GetStringUTFChars(sessionId, nullptr);
    const char* selectedApi = preferredHardwareApi == nullptr ? nullptr : env->GetStringUTFChars(preferredHardwareApi, nullptr);
    const char* rendererChoice = selectedRenderer == nullptr ? nullptr : env->GetStringUTFChars(selectedRenderer, nullptr);
    const char* rendererImplementation = selectedRendererImplementation == nullptr ? nullptr : env->GetStringUTFChars(selectedRendererImplementation, nullptr);
    if (session == nullptr || (preferredHardwareApi != nullptr && selectedApi == nullptr) ||
        (selectedRenderer != nullptr && rendererChoice == nullptr) ||
        (selectedRendererImplementation != nullptr && rendererImplementation == nullptr)) {
        if (session) env->ReleaseStringUTFChars(sessionId, session);
        if (selectedApi) env->ReleaseStringUTFChars(preferredHardwareApi, selectedApi);
        if (rendererChoice) env->ReleaseStringUTFChars(selectedRenderer, rendererChoice);
        if (rendererImplementation) env->ReleaseStringUTFChars(selectedRendererImplementation, rendererImplementation);
        releaseRefs(env);
        return -3;
    }
    g_session_id = session;
    g_no_picture = rendererChoice != nullptr && std::strcmp(rendererChoice, "none") == 0;
    const char* presentation = g_no_picture ? nullptr : std::getenv("DELOS_VIDEO_PRESENTATION");
    g_video_presentation = presentation != nullptr ? presentation : (rendererChoice ? rendererChoice : "compose");
    g_egl_direct_active.store(false, std::memory_order_release);
    DelosGlFrames::enable();
    if (!g_no_picture && g_video_presentation != "compose" && g_video_presentation != "sdl" && g_video_presentation != "compare" &&
        g_video_presentation != "egl" && g_video_presentation != "hdr") {
        std::fprintf(stderr, "[DELOS SDL video] unknown DELOS_VIDEO_PRESENTATION='%s'; using Compose\n", g_video_presentation.c_str());
        g_video_presentation = "compose";
    }
    g_preferred_hardware_api = selectedApi ? selectedApi : "";
    std::fprintf(stderr, "[DELOS graphics session=%s] selection decoder=%s presentation=%s source=%s (native initialization and first frames remain authoritative)\n",
        g_session_id.c_str(), g_preferred_hardware_api.empty() ? "AUTO" : g_preferred_hardware_api.c_str(),
        g_video_presentation.c_str(), presentation != nullptr ? "user-override" : "capability-engine");
    env->ReleaseStringUTFChars(sessionId, session);

    g_prefer_hardware_decoder = preferHardwareDecoder == JNI_TRUE;
    g_pyrowave_full_range = fullRange == JNI_TRUE;
    g_prepared_start = true;
    const int result = Java_com_limelight_nvstream_jni_MoonBridge_startConnection(
        env, nullptr, address, appVersion, gfeVersion, sessionUrl, codecSupport,
        width, height, fps, bitrate, packetSize, streamingRemotely, audioConfiguration,
        supportedFormats, refreshRate, inputKey, inputIv, 0, COLORSPACE_REC_709, preferredColorRange(fullRange));
    g_prepared_start = false;
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (selectedApi) env->ReleaseStringUTFChars(preferredHardwareApi, selectedApi);
    if (rendererChoice) env->ReleaseStringUTFChars(selectedRenderer, rendererChoice);
    if (rendererImplementation) env->ReleaseStringUTFChars(selectedRendererImplementation, rendererImplementation);
    g_core_started = result == 0;
    { std::lock_guard<std::mutex> guard(g_input_mutex); g_is_connected = g_core_started && !g_host_terminated; }
    if (result != 0) {
        cbVideoCleanup();
        cbAudioCleanup();
        releaseRefs(env);
    }
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeSdlVideoPresentation_nativeStart(JNIEnv* env, jobject, jint width, jint height, jint fps, jstring rendererName) {
    const char* name = rendererName == nullptr ? nullptr : env->GetStringUTFChars(rendererName, nullptr);
    const bool started = DelosSdlVideo::start(width, height, fps, name ? name : "");
    if (name != nullptr) env->ReleaseStringUTFChars(rendererName, name);
    return started ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeSdlVideoPresentation_nativeRender(JNIEnv*, jobject) {
    return DelosSdlVideo::renderNewest() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeSdlVideoPresentation_nativeStop(JNIEnv*, jobject) {
    DelosSdlVideo::stop();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativeEglVideoPresentation_nativeStart(JNIEnv*, jobject, jint width, jint height, jint fps) {
    const bool started = DelosEglVideo::start(width, height, fps);
    g_egl_direct_active.store(started, std::memory_order_release);
    if (!started && g_video_presentation == "egl")
        std::fprintf(stderr, "[DELOS EGL] initialization failed; switching future frames to Compose fallback\n");
    return started ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeEglVideoPresentation_nativeStop(JNIEnv*, jobject) {
    DelosEglVideo::stop();
    g_egl_direct_active.store(false, std::memory_order_release);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeGraphicsProbe_nativeInventory(JNIEnv* env, jobject) {
    std::ostringstream report;
    std::map<AVHWDeviceType, std::pair<bool, std::string>> deviceProbeResults;
    const auto codecLabel = [](AVCodecID id) -> const char* {
        switch (id) { case AV_CODEC_ID_H264: return "h264"; case AV_CODEC_ID_HEVC: return "hevc"; case AV_CODEC_ID_AV1: return "av1"; default: return "unknown"; }
    };
    for (const auto codecId : {AV_CODEC_ID_H264, AV_CODEC_ID_HEVC, AV_CODEC_ID_AV1}) {
        const AVCodec* codec = avcodec_find_decoder(codecId);
        if (codec == nullptr) continue;
        std::ostringstream profiles;
        if (codec->profiles != nullptr) for (const AVProfile* p = codec->profiles; p->profile != AV_PROFILE_UNKNOWN; ++p) {
            if (profiles.tellp() > 0) profiles << ',';
            if (p->name) profiles << p->name; else profiles << p->profile;
        }
        report << "software|codec=" << codecLabel(codecId) << "|profiles=" << profiles.str() << "|pixel_formats=bgra\n";
        for (int i = 0;; ++i) {
            const AVCodecHWConfig* config = avcodec_get_hw_config(codec, i);
            if (config == nullptr) break;
            const char* deviceType = av_hwdevice_get_type_name(config->device_type);
            const char* pixelFormat = av_get_pix_fmt_name(config->pix_fmt);
            auto probe = deviceProbeResults.find(config->device_type);
            if (probe == deviceProbeResults.end()) {
                std::vector<std::string> deviceCandidates{std::string{}};
                const char* configuredDirectory = std::getenv("DELOS_DRM_DEVICE_DIR");
                const std::filesystem::path deviceDirectory = configuredDirectory != nullptr && configuredDirectory[0] != '\0'
                    ? configuredDirectory : "/dev/dri";
                std::error_code filesystemError;
                if (config->device_type == AV_HWDEVICE_TYPE_VAAPI && std::filesystem::exists(deviceDirectory, filesystemError)) {
                    for (const auto& entry : std::filesystem::directory_iterator(deviceDirectory, filesystemError)) {
                        const std::string name = entry.path().filename().string();
                        if (name.rfind("renderD", 0) == 0 && name.size() > 7 &&
                            std::all_of(name.begin() + 7, name.end(), [](unsigned char c) { return c >= '0' && c <= '9'; }) &&
                            entry.is_character_file(filesystemError)) deviceCandidates.push_back(entry.path().string());
                    }
                }
                std::pair<bool, std::string> value{false, "no-device-probe-succeeded"};
                for (const auto& candidate : deviceCandidates) {
                    AVBufferRef* device = nullptr;
                    const int result = av_hwdevice_ctx_create(&device, config->device_type,
                        candidate.empty() ? nullptr : candidate.c_str(), nullptr, 0);
                    if (result >= 0) {
                        value = {true, ""};
                        if (device != nullptr) av_buffer_unref(&device);
                        break;
                    }
                    char errorText[AV_ERROR_MAX_STRING_SIZE]{};
                    av_strerror(result, errorText, sizeof(errorText));
                    value.second = errorText;
                    if (device != nullptr) av_buffer_unref(&device);
                }
                probe = deviceProbeResults.emplace(config->device_type, std::move(value)).first;
            }
            report << "decoder|codec=" << codecLabel(codecId) << "|api=" << (deviceType ? deviceType : "unknown")
                   << "|profiles=unknown|pixel_formats=" << (pixelFormat ? pixelFormat : "unknown")
                   << "|device_available=" << (probe->second.first ? "true" : "false")
                   << "|device_error=" << probe->second.second
                   << "|methods=0x" << std::hex << config->methods << std::dec
                   << "|max_resolution=unknown\n";
        }
    }
    report << "hardware_device_apis|";
    bool firstDevice = true;
    for (AVHWDeviceType type = av_hwdevice_iterate_types(AV_HWDEVICE_TYPE_NONE); type != AV_HWDEVICE_TYPE_NONE;
         type = av_hwdevice_iterate_types(type)) {
        if (!firstDevice) report << ',';
        report << av_hwdevice_get_type_name(type);
        firstDevice = false;
    }
    if (firstDevice) report << "none";

    const int initResult = SDL_InitSubSystem(SDL_INIT_VIDEO);
    report << "\nsdl_init|" << (initResult == 0 ? "ok" : SDL_GetError()) << '\n';
    if (initResult == 0) {
        const char* driver = SDL_GetCurrentVideoDriver();
        report << "display_server|server=" << (driver ? driver : "unknown") << '\n';
        const int displayCount = SDL_GetNumVideoDisplays();
        for (int display = 0; display < displayCount; ++display) {
            SDL_DisplayMode mode{};
            report << "monitor|index=" << display;
            if (SDL_GetCurrentDisplayMode(display, &mode) == 0) report << "|refresh_hz=" << mode.refresh_rate << "|width=" << mode.w << "|height=" << mode.h;
            report << '\n';
        }
        report << "monitor_count|" << displayCount << '\n';
        const int rendererCount = SDL_GetNumRenderDrivers();
        for (int i = 0; i < rendererCount; ++i) {
            SDL_RendererInfo info{};
            if (SDL_GetRenderDriverInfo(i, &info) != 0) continue;
            report << "renderer|name=" << (info.name ? info.name : "unknown") << "|flags=0x" << std::hex << info.flags << std::dec << "|formats=";
            for (Uint32 f = 0; f < info.num_texture_formats; ++f) {
                if (f != 0) report << ',';
                report << (SDL_GetPixelFormatName(info.texture_formats[f]) ? SDL_GetPixelFormatName(info.texture_formats[f]) : "unknown");
            }
            report << '\n';
        }
        report << DelosEglVideo::probe() << '\n';
        SDL_QuitSubSystem(SDL_INIT_VIDEO);
    }
    return env->NewStringUTF(report.str().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_nativeapi_NativeGraphicsProbe_nativeBenchmark(
    JNIEnv* env, jobject, jint width, jint height, jint fps, jint frames) {
    const std::string result = DelosSdlVideo::benchmark(width, height, fps, frames);
    return env->NewStringUTF(result.c_str());
}

extern "C" void DelosLinuxInterruptConnection(JNIEnv* env, jobject owner) {
    std::lock_guard<std::mutex> guard(g_refs_mutex);
    if (g_owner != nullptr && (owner == nullptr || env->IsSameObject(g_owner, owner))) {
        g_cancel_requested.store(true);
        LiInterruptConnection();
    }
}

extern "C" void DelosLinuxStopConnection(JNIEnv* env, jobject owner) {
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    {
        std::lock_guard<std::mutex> guard(g_refs_mutex);
        if (g_owner == nullptr || (owner != nullptr && !env->IsSameObject(g_owner, owner))) return;
    }
    {
        std::lock_guard<std::mutex> guard(g_input_mutex);
        if (g_is_connected) {
            releaseForwardedInput();
            g_is_connected = false;
        }
    }
    if (g_core_started) {
        LiStopConnection();
        g_core_started = false;
    }
    cbVideoCleanup();
    cbAudioCleanup();
    releaseRefs(env);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeInterrupt(JNIEnv* env, jobject owner) {
    DelosLinuxInterruptConnection(env, owner);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeStop(JNIEnv* env, jobject owner) {
    DelosLinuxStopConnection(env, owner);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendKey(JNIEnv*, jobject, jint keyCode, jint action, jint modifiers, jint flags) {
    if (keyCode <= 0 || keyCode > 0xffff || (action != KEY_ACTION_DOWN && action != KEY_ACTION_UP) || modifiers < 0 || modifiers > 0xff ||
        (flags & ~SS_KBE_FLAG_NON_NORMALIZED) != 0) return;
    const auto code = static_cast<short>(keyCode);
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (!g_is_connected) return;
    LiSendKeyboardEvent2(code, static_cast<char>(action), static_cast<char>(modifiers), static_cast<char>(flags));
    if (action == KEY_ACTION_DOWN) g_pressed_keys.insert(std::make_tuple(code, static_cast<unsigned char>(modifiers), static_cast<unsigned char>(flags)));
    else {
        for (auto it = g_pressed_keys.begin(); it != g_pressed_keys.end();) {
            if (std::get<0>(*it) == code && std::get<2>(*it) == flags) it = g_pressed_keys.erase(it); else ++it;
        }
    }
}

// A whole picture: the ones so far could not be drawn, and a still desktop sends no other by itself.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeRequestKeyframe(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiRequestIdrFrame();
}

// Text without a key on the PC's keyboard, as UTF-8 (StreamKeyHandler's text fallback, LiSendUtf8TextEvent). The bytes come from Kotlin:
// JNI's own UTF-8 of a string writes an emoji as two surrogates, which is no UTF-8 to the PC.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendUtf8Text(JNIEnv* env, jobject, jbyteArray text) {
    if (text == nullptr) return;
    std::string utf8(static_cast<size_t>(env->GetArrayLength(text)), '\0');
    env->GetByteArrayRegion(text, 0, static_cast<jsize>(utf8.size()), reinterpret_cast<jbyte*>(utf8.data()));
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendUtf8TextEvent(utf8.data(), static_cast<unsigned int>(utf8.size()));
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendMousePosition(JNIEnv*, jobject, jint x, jint y, jint width, jint height) {
    if (width < 1 || width > 32767 || height < 1 || height > 32767) return;
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendMousePositionEvent(static_cast<short>(std::clamp(x, 0, width - 1)),
        static_cast<short>(std::clamp(y, 0, height - 1)), static_cast<short>(width), static_cast<short>(height));
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendMouseButton(JNIEnv*, jobject, jint button, jint action) {
    if (button < BUTTON_LEFT || button > BUTTON_X2 || (action != BUTTON_ACTION_PRESS && action != BUTTON_ACTION_RELEASE)) return;
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (!g_is_connected) return;
    LiSendMouseButtonEvent(static_cast<char>(action), button);
    if (action == BUTTON_ACTION_PRESS) g_pressed_mouse_buttons.insert(button);
    else g_pressed_mouse_buttons.erase(button);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendMouseScroll(JNIEnv*, jobject, jint amount) {
    if (amount < SHRT_MIN || amount > SHRT_MAX || amount == 0) return;
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendHighResScrollEvent(static_cast<short>(amount));
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeReleaseForwardedInput(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) releaseForwardedInput();
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendKeepAlive(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendEmptyPayload();
}

// Relative mouse motion (a captured pointer), in client pixels.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendMouseMove(JNIEnv*, jobject, jint dx, jint dy) {
    if (dx == 0 && dy == 0) return;
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendMouseMoveEvent(static_cast<short>(std::clamp(dx, SHRT_MIN, SHRT_MAX)),
        static_cast<short>(std::clamp(dy, SHRT_MIN, SHRT_MAX)));
}

// Horizontal wheel, positive right, in 120ths of a notch.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeSendMouseHScroll(JNIEnv*, jobject, jint amount) {
    if (amount < SHRT_MIN || amount > SHRT_MAX || amount == 0) return;
    std::lock_guard<std::mutex> guard(g_input_mutex);
    if (g_is_connected) LiSendHighResHScrollEvent(static_cast<short>(amount));
}

// The statistics panel's numbers since the stream's video started: decode time in ns, decode units timed, decode units received,
// frames the network lost, the hand-off time in ns, video bytes received, the gaps between complete frames (count, sum and sum of
// squares in µs) and the PC's processing time (frames reporting it, total in tenths of a millisecond).
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeVideoStats(JNIEnv* env, jobject) {
    const jlong values[14] = {
        static_cast<jlong>(g_decode_ns_total.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_decode_units_timed.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_video_decode_units_submitted.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_frames_lost.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_hand_off_ns_total.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_video_bytes_received.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_arrival_gaps.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_arrival_gap_us_total.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_arrival_gap_us_squares.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_host_latency_frames.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_host_latency_total.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_decode_queue_ns.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_decode_work_ns.load(std::memory_order_relaxed)),
        static_cast<jlong>(g_output_frames.load(std::memory_order_relaxed)),
    };
    jlongArray result = env->NewLongArray(14);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, 14, values);
    return result;
}

// A PyroWave stream's backlog window since the last call, in PyroWaveRenderer.STAT_* order into [out] (Android:
// PyroWaveRenderer.nativeTakeStats), then reset. What DELOS for Linux does not measure there is 0 (GPU timings, Sharpen, the video
// thread's present waits), the 1 % low -100 (too few frames) and the swapchain's -1 (none on the video thread).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeTakePyroWaveStats(JNIEnv* env, jobject, jlongArray out) {
    PyroWaveWindow w;
    {
        std::lock_guard<std::mutex> lock(g_pyrowave_window_lock);
        w = g_pyrowave_window;
        g_pyrowave_window = {};
    }
    const jlong values[] = {w.totalFrames, w.receivedFrames, w.renderedFrames, w.lostFrames, w.partialFrames,
                            w.hostLatencyFrames, w.hostLatencyMin, w.hostLatencyMax, static_cast<jlong>(w.hostLatencyTotal),
                            0, 0, -100, 0, 0,
                            w.skippedFrames, static_cast<jlong>(w.stallTotalUs), static_cast<jlong>(w.stallMaxUs),
                            w.submitAgeFrames, static_cast<jlong>(w.submitAgeTotalUs), static_cast<jlong>(w.submitAgeMaxUs),
                            w.presentAgeFrames, static_cast<jlong>(w.presentAgeTotalUs), static_cast<jlong>(w.presentAgeMaxUs),
                            0, 0, 0,
                            0, 0, 0, 0, 0,
                            -1, -1, -1};
    env->SetLongArrayRegion(out, 0, std::min<jsize>(env->GetArrayLength(out), static_cast<jsize>(std::size(values))), values);
}

// The stream's sound for the statistics overlay's Audio reading (Android: AndroidAudioRenderer.publishReading): its channels while
// the audio renderer plays it, 0 before it opened or after it closed. The UI thread asks once a second.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeAudioChannels(JNIEnv*, jobject) {
    return g_audio_renderer.streamChannels();
}

// The audio side of the stream's diagnostic log (LinuxAudioRenderer::Stats): sample rate, channels, packets submitted, packets Opus
// refused, sample frames written and dropped, packets left out by the queue bound (AudioBacklog), and the loudest sample since the last call
// (0: the PC sends silence), the sound server's underruns, the moves to another output, the losses of the output, the last one's reason,
// the times it opened again and whether it is open. Null while no stream has sound. The UI thread asks.
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeAudioStats(JNIEnv* env, jobject) {
    const LinuxAudioRenderer::Stats stats = g_audio_renderer.takeStats();
    if (stats.sampleRate == 0) return nullptr;
    const jlong values[14] = {stats.sampleRate, stats.channels, static_cast<jlong>(stats.packets), static_cast<jlong>(stats.decodeFailures),
        static_cast<jlong>(stats.framesWritten), static_cast<jlong>(stats.framesDropped),
        static_cast<jlong>(g_audio_queue_drops.load(std::memory_order_relaxed)), stats.peak, static_cast<jlong>(stats.underruns),
        static_cast<jlong>(stats.deviceMoves), static_cast<jlong>(stats.losses), stats.lossReason, static_cast<jlong>(stats.reopens),
        stats.open ? 1 : 0};
    jlongArray result = env->NewLongArray(14);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, 14, values);
    return result;
}

// A PlayStation stream (NativePsMedia, Kotlin): PsConnection speaks the console's protocol in Kotlin and hands over whole frames and
// decoded PCM. Its frames take the PC stream's own video path from here on (the same callbacks into the same FfmpegVideoRenderer,
// the VA-API GPU frames, the HDR presenter), with no moonlight-common-c connection behind them.

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativeVideoStart(JNIEnv* env, jobject owner, jobject listener, jobject renderer,
                                                                   jint format, jint width, jint height, jint fps, jstring presentation,
                                                                   jboolean preferHardware) {
    if (listener == nullptr || renderer == nullptr || presentation == nullptr || width < 16 || height < 16 || width > 8192 ||
        height > 8192 || fps < 1 || fps > 240) return -1;
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    if (!installRefs(env, owner, listener, renderer)) return -2;
    const char* chosen = env->GetStringUTFChars(presentation, nullptr);
    if (chosen == nullptr) { releaseRefs(env); return -3; }
    const char* overridden = std::getenv("DELOS_VIDEO_PRESENTATION");
    g_video_presentation = overridden != nullptr ? overridden : chosen;
    env->ReleaseStringUTFChars(presentation, chosen);
    if (g_video_presentation != "compose" && g_video_presentation != "sdl" && g_video_presentation != "compare" && g_video_presentation != "egl" &&
        g_video_presentation != "hdr") g_video_presentation = "compose";
    g_session_id = "playstation";
    g_egl_direct_active.store(false, std::memory_order_release);
    DelosGlFrames::enable();
    g_prefer_hardware_decoder = preferHardware == JNI_TRUE;
    g_preferred_hardware_api.clear();
    if (cbVideoSetup(format, width, height, fps, nullptr, 0) != 0) { releaseRefs(env); return -4; }
    cbVideoStart();
    return 0;
}

// A PlayStation frame's time (PsConnection's System.nanoTime / 1000: CLOCK_MONOTONIC, as steady_clock reads it) on common-c's clock
// (LiGetMicroseconds: microseconds since the core's own start), which a PC stream's decode units carry and recordReceived ages them
// on: kept as it was, every console frame looked younger than the core's clock and its complete time (the statistics' Total latency)
// was lost. 0 (unavailable) stays 0, and so does a time from before the core's clock started.
static uint64_t coreMicroseconds(jlong javaMicroseconds) {
    if (javaMicroseconds <= 0) return 0;
    const auto nowUs = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
    const uint64_t ageUs = nowUs > javaMicroseconds ? static_cast<uint64_t>(nowUs - javaMicroseconds) : 0;
    const uint64_t coreNowUs = LiGetMicroseconds();
    return ageUs < coreNowUs ? coreNowUs - ageUs : 0;
}

// One frame of the console (Annex-B: the parameter sets of a keyframe and the picture), as a decode unit of common-c's would be.
// DR_OK, or DR_NEED_IDR when the decoder wants a keyframe.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativeVideoSubmit(JNIEnv* env, jobject, jbyteArray data, jint length, jint frameNumber,
                                                                    jint frameType, jlong receiveTimeUs, jlong enqueueTimeUs) {
    if (data == nullptr || length <= 0 || length > env->GetArrayLength(data)) return DR_NEED_IDR;
    thread_local std::vector<uint8_t> frame;
    frame.resize(static_cast<size_t>(length));
    env->GetByteArrayRegion(data, 0, length, reinterpret_cast<jbyte*>(frame.data()));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return DR_NEED_IDR; }
    LENTRY entry{};
    entry.data = reinterpret_cast<char*>(frame.data());
    entry.length = length;
    entry.bufferType = BUFFER_TYPE_PICDATA;
    DECODE_UNIT unit{};
    unit.frameNumber = frameNumber;
    unit.frameType = frameType;
    unit.fullLength = length;
    unit.bufferList = &entry;
    unit.receiveTimeUs = coreMicroseconds(receiveTimeUs);
    unit.enqueueTimeUs = coreMicroseconds(enqueueTimeUs);
    // The frame's identity and the game's cadence through the decoder, the pacing and DELOS Tide: the console's own clock
    unit.presentationTimeUs = static_cast<uint64_t>(enqueueTimeUs);
    // The console's HEVC Main10 stream is HDR10 (BT.2020, PQ); its other streams BT.709
    unit.hdrActive = (g_video_format & VIDEO_FORMAT_MASK_10BIT) != 0;
    unit.colorspace = unit.hdrActive ? COLORSPACE_REC_2020 : COLORSPACE_REC_709;
    return cbVideoSubmit(&unit);
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativeVideoStop(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lifecycle(g_lifecycle_mutex);
    cbVideoStop();
    cbVideoCleanup();
    releaseRefs(env);
}

// The statistics panel's numbers of the console's video, as NativeMoonlightConnection.nativeVideoStats.
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativeVideoStats(JNIEnv* env, jobject owner) {
    return Java_com_limelight_desktop_nativeapi_NativeMoonlightConnection_nativeVideoStats(env, owner);
}

// 16-bit PCM playback through the PulseAudio-protocol output (LinuxAudioRenderer): the console's sound on the default sink, or a
// DualSense's voice coils on its own four-channel sink ([sinkMatch]). A handle, 0 when it did not open.
extern "C" JNIEXPORT jlong JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativePcmOpen(JNIEnv* env, jobject, jint sampleRate, jint channels, jstring sinkMatch) {
    std::string match;
    if (sinkMatch != nullptr) {
        const char* utf = env->GetStringUTFChars(sinkMatch, nullptr);
        if (utf == nullptr) return 0;
        match = utf;
        env->ReleaseStringUTFChars(sinkMatch, utf);
    }
    auto renderer = std::make_unique<LinuxAudioRenderer>();
    if (!renderer->initializePcm(sampleRate, channels, match) || !renderer->start()) return 0;
    std::fprintf(stderr, "[DELOS PlayStation] PCM output: rate=%d channels=%d backend=%s\n", sampleRate, channels, renderer->backendName().c_str());
    return static_cast<jlong>(reinterpret_cast<intptr_t>(renderer.release()));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativePcmPlay(JNIEnv* env, jobject, jlong handle, jshortArray pcm, jint frames, jint channels,
                                                                jboolean blocking) {
    auto* renderer = reinterpret_cast<LinuxAudioRenderer*>(static_cast<intptr_t>(handle));
    if (renderer == nullptr || pcm == nullptr || frames <= 0 || channels <= 0 || frames * channels > env->GetArrayLength(pcm)) return JNI_FALSE;
    thread_local std::vector<std::int16_t> samples;
    samples.resize(static_cast<size_t>(frames) * static_cast<size_t>(channels));
    env->GetShortArrayRegion(pcm, 0, frames * channels, reinterpret_cast<jshort*>(samples.data()));
    if (env->ExceptionCheck()) { env->ExceptionClear(); return JNI_FALSE; }
    return renderer->submitPcm(samples.data(), frames, blocking == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

// What waits in front of the next nativePcmPlay: the sound the server holds and what it takes at once, in ms; null when unknown
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativePcmQueue(JNIEnv* env, jobject, jlong handle) {
    auto* renderer = reinterpret_cast<LinuxAudioRenderer*>(static_cast<intptr_t>(handle));
    const auto queue = renderer == nullptr ? LinuxAudioRenderer::Queue{} : renderer->pcmQueue();
    if (queue.queuedMs < 0) return nullptr;
    const jfloat values[]{queue.queuedMs, queue.blockMs};
    jfloatArray result = env->NewFloatArray(2);
    if (result != nullptr) env->SetFloatArrayRegion(result, 0, 2, values);
    return result;
}

// Discards what is queued and plays on (Android's AudioTrack pause, flush, play): DualSenseHaptics.clearSynthesized.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativePcmFlush(JNIEnv*, jobject, jlong handle) {
    auto* renderer = reinterpret_cast<LinuxAudioRenderer*>(static_cast<intptr_t>(handle));
    if (renderer == nullptr) return;
    renderer->stop();
    renderer->start();
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_nativeapi_NativePsMedia_nativePcmClose(JNIEnv*, jobject, jlong handle) {
    auto* renderer = reinterpret_cast<LinuxAudioRenderer*>(static_cast<intptr_t>(handle));
    if (renderer == nullptr) return;
    renderer->stop();
    renderer->cleanup();
    delete renderer;
}
