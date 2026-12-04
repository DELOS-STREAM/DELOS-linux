// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <SDL.h>
#include "Limelight.h"

#include <algorithm>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <mutex>
#include <string>
#include <vector>

namespace {
std::vector<SDL_GameController*> controllers;
// What nativePoll hands to Kotlin: records of four ints (kind, SDL instance id, two values), in event order.
std::vector<jint> pendingEvents;
constexpr jint EVENT_BUTTON = 1;   // button, 1 down / 0 up
constexpr jint EVENT_STICK = 2;    // left stick x, y (SDL range, y down)
constexpr jint EVENT_TRIGGERS = 3; // left, right trigger (0..32767)
constexpr jint EVENT_ADDED = 4;    // USB vendor, product
constexpr jint EVENT_REMOVED = 5;
constexpr jint EVENT_JOYSTICK = 6; // a joystick's own button or hat changed: SDL event type, index << 16 | value (the first few, for the log)
// SDL's joystick (0x600) and game controller (0x650) events share one page of event types, up to 0x6FF.
constexpr Uint32 PAD_EVENTS_FIRST = SDL_JOYAXISMOTION;
constexpr Uint32 PAD_EVENTS_LAST = SDL_JOYAXISMOTION + 0xFF;
// How many joystick button and hat changes go to Kotlin's diagnostic log after SDL starts.
constexpr int JOYSTICK_RECORDS = 64;
int joystickRecordsLeft = JOYSTICK_RECORDS;
bool streamForwarding = false;
// DELOS's stream menu owns the pad: the PC sees it at rest until the menu closes.
bool streamHeld = false;
// Guide as DELOS decided it (a tap opens the stream menu, a hold is Guide: GuideTapHold on the Kotlin side).
bool guideDown = false;
std::mutex sdlMutex;
bool previousControllerStateValid = false;
SDL_JoystickID registeredControllerInstance = -1;
SDL_JoystickID lastArrivalAttemptInstance = -1;
std::string streamSessionId = "unassigned";
uint64_t capturedControllerEvents = 0;
uint64_t capturedButtonChanges = 0;
uint64_t capturedAxisChanges = 0;
uint64_t capturedTriggerChanges = 0;
uint64_t forwardedControllerEvents = 0;
uint64_t acceptedControllerEvents = 0;
uint64_t failedControllerEvents = 0;
uint64_t controllerArrivalAttempts = 0;
uint64_t controllerArrivalAccepted = 0;
int lastInputReturnCode = 0;
int lastArrivalReturnCode = 0;
std::chrono::steady_clock::time_point lastArrivalAttemptAt{};
auto controllerDiagnosticsAt = std::chrono::steady_clock::now();

struct ControllerState {
    int buttons = 0;
    Uint8 leftTrigger = 0;
    Uint8 rightTrigger = 0;
    short leftX = 0;
    short leftY = 0;
    short rightX = 0;
    short rightY = 0;

    bool operator==(const ControllerState& other) const {
        return buttons == other.buttons && leftTrigger == other.leftTrigger && rightTrigger == other.rightTrigger &&
            leftX == other.leftX && leftY == other.leftY && rightX == other.rightX && rightY == other.rightY;
    }
    bool operator!=(const ControllerState& other) const { return !(*this == other); }
};
ControllerState previousControllerState{};

void pushEvent(jint kind, SDL_JoystickID instance, jint first, jint second) {
    pendingEvents.insert(pendingEvents.end(), {kind, static_cast<jint>(instance), first, second});
}

void openControllers() {
    for (int i = 0; i < SDL_NumJoysticks(); ++i) {
        if (!SDL_IsGameController(i)) continue;
        const SDL_JoystickID instance = SDL_JoystickGetDeviceInstanceID(i);
        const bool alreadyOpen = std::any_of(controllers.begin(), controllers.end(), [instance](SDL_GameController* c) {
            return SDL_GameControllerGetAttached(c) && SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(c)) == instance;
        });
        if (!alreadyOpen) {
            if (SDL_GameController* controller = SDL_GameControllerOpen(i)) {
                controllers.push_back(controller);
                pushEvent(EVENT_ADDED, instance, SDL_GameControllerGetVendor(controller), SDL_GameControllerGetProduct(controller));
            }
        }
    }
}

uint32_t buttonFlag(Uint8 button) {
    switch (button) {
        case SDL_CONTROLLER_BUTTON_A: return A_FLAG;
        case SDL_CONTROLLER_BUTTON_B: return B_FLAG;
        case SDL_CONTROLLER_BUTTON_X: return X_FLAG;
        case SDL_CONTROLLER_BUTTON_Y: return Y_FLAG;
        case SDL_CONTROLLER_BUTTON_DPAD_UP: return UP_FLAG;
        case SDL_CONTROLLER_BUTTON_DPAD_DOWN: return DOWN_FLAG;
        case SDL_CONTROLLER_BUTTON_DPAD_LEFT: return LEFT_FLAG;
        case SDL_CONTROLLER_BUTTON_DPAD_RIGHT: return RIGHT_FLAG;
        case SDL_CONTROLLER_BUTTON_LEFTSHOULDER: return LB_FLAG;
        case SDL_CONTROLLER_BUTTON_RIGHTSHOULDER: return RB_FLAG;
        case SDL_CONTROLLER_BUTTON_BACK: return BACK_FLAG;
        case SDL_CONTROLLER_BUTTON_START: return PLAY_FLAG;
        case SDL_CONTROLLER_BUTTON_LEFTSTICK: return LS_CLK_FLAG;
        case SDL_CONTROLLER_BUTTON_RIGHTSTICK: return RS_CLK_FLAG;
        case SDL_CONTROLLER_BUTTON_GUIDE: return SPECIAL_FLAG;
#if SDL_VERSION_ATLEAST(2, 0, 14)
        case SDL_CONTROLLER_BUTTON_MISC1: return MISC_FLAG;
        case SDL_CONTROLLER_BUTTON_PADDLE1: return PADDLE1_FLAG;
        case SDL_CONTROLLER_BUTTON_PADDLE2: return PADDLE2_FLAG;
        case SDL_CONTROLLER_BUTTON_PADDLE3: return PADDLE3_FLAG;
        case SDL_CONTROLLER_BUTTON_PADDLE4: return PADDLE4_FLAG;
#endif
        default: return 0;
    }
}

Uint8 normalizeTrigger(int value) {
    const int positive = std::max(0, value);
    return static_cast<Uint8>(std::clamp((positive * 255 + 16383) / 32767, 0, 255));
}

short normalizeStick(int value, bool invert = false) {
    if (std::abs(value) < 4096) value = 0;
    if (invert) value = -value;
    return static_cast<short>(std::clamp(value, -32767, 32767));
}

int mapButtonState(Uint8 button, bool isDown) {
    return isDown ? static_cast<int>(buttonFlag(button)) : 0;
}

uint8_t moonlightControllerType(SDL_GameControllerType type) {
    switch (type) {
        case SDL_CONTROLLER_TYPE_XBOX360:
        case SDL_CONTROLLER_TYPE_XBOXONE: return LI_CTYPE_XBOX;
        case SDL_CONTROLLER_TYPE_PS3:
        case SDL_CONTROLLER_TYPE_PS4:
#if SDL_VERSION_ATLEAST(2, 0, 14)
        case SDL_CONTROLLER_TYPE_PS5:
#endif
            return LI_CTYPE_PS;
        case SDL_CONTROLLER_TYPE_NINTENDO_SWITCH_PRO: return LI_CTYPE_NINTENDO;
        default: return LI_CTYPE_UNKNOWN;
    }
}

const char* moonlightControllerTypeName(uint8_t type) {
    switch (type) {
        case LI_CTYPE_XBOX: return "XBOX";
        case LI_CTYPE_PS: return "PLAYSTATION";
        case LI_CTYPE_NINTENDO: return "NINTENDO";
        default: return "UNKNOWN";
    }
}

bool pressed(SDL_GameController* controller, SDL_GameControllerButton button) {
    return SDL_GameControllerGetButton(controller, button) != 0;
}

short stickAxis(SDL_GameController* controller, SDL_GameControllerAxis axis, bool invert = false) {
    return normalizeStick(SDL_GameControllerGetAxis(controller, axis), invert);
}

Uint8 triggerAxis(SDL_GameController* controller, SDL_GameControllerAxis axis) {
    return normalizeTrigger(SDL_GameControllerGetAxis(controller, axis));
}

ControllerState readPrimaryController() {
    ControllerState state{};
    for (SDL_GameController* controller : controllers) {
        if (!SDL_GameControllerGetAttached(controller)) continue;
        for (Uint8 button = 0; button < SDL_CONTROLLER_BUTTON_MAX; ++button) {
            state.buttons |= mapButtonState(button, pressed(controller, static_cast<SDL_GameControllerButton>(button)));
        }
        state.leftTrigger = triggerAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERLEFT);
        state.rightTrigger = triggerAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERRIGHT);
        state.leftX = stickAxis(controller, SDL_CONTROLLER_AXIS_LEFTX);
        state.leftY = stickAxis(controller, SDL_CONTROLLER_AXIS_LEFTY, true);
        state.rightX = stickAxis(controller, SDL_CONTROLLER_AXIS_RIGHTX);
        state.rightY = stickAxis(controller, SDL_CONTROLLER_AXIS_RIGHTY, true);
        break; // Moonlight's primary-controller API maps the first SDL pad to controller zero.
    }
    return state;
}

/** What the PC is sent of the primary pad: at rest while the stream menu holds it, Guide only as DELOS decided it. */
ControllerState forwardedState() {
    if (streamHeld) return ControllerState{};
    ControllerState state = readPrimaryController();
    state.buttons &= ~static_cast<int>(SPECIAL_FLAG);
    if (guideDown) state.buttons |= SPECIAL_FLAG;
    return state;
}

int sendControllerState(const ControllerState& state, uint16_t activeMask = 0x0001) {
    ++forwardedControllerEvents;
    lastInputReturnCode = LiSendMultiControllerEvent(0, activeMask, state.buttons,
        state.leftTrigger, state.rightTrigger, state.leftX, state.leftY, state.rightX, state.rightY);
    if (lastInputReturnCode == 0) ++acceptedControllerEvents;
    else {
        ++failedControllerEvents;
        std::fprintf(stderr, "[DELOS input ts=%lld session=%s] LiSendMultiControllerEvent failed: controller=0 activeMask=0x%04x result=%d buttons=0x%x triggers=%u/%u sticks=%d,%d/%d,%d\n",
            static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()),
            streamSessionId.c_str(), static_cast<unsigned>(activeMask), lastInputReturnCode, state.buttons, state.leftTrigger, state.rightTrigger,
            state.leftX, state.leftY, state.rightX, state.rightY);
    }
    return lastInputReturnCode;
}

void recordCapturedState(const ControllerState& state) {
    ++capturedControllerEvents;
    if (!previousControllerStateValid || state.buttons != previousControllerState.buttons) ++capturedButtonChanges;
    if (!previousControllerStateValid || state.leftX != previousControllerState.leftX || state.leftY != previousControllerState.leftY ||
        state.rightX != previousControllerState.rightX || state.rightY != previousControllerState.rightY) ++capturedAxisChanges;
    if (!previousControllerStateValid || state.leftTrigger != previousControllerState.leftTrigger ||
        state.rightTrigger != previousControllerState.rightTrigger) ++capturedTriggerChanges;
}

uint32_t supportedButtons(SDL_GameController* controller) {
    uint32_t flags = 0;
    for (Uint8 button = 0; button < SDL_CONTROLLER_BUTTON_MAX; ++button)
        if (SDL_GameControllerHasButton(controller, static_cast<SDL_GameControllerButton>(button))) flags |= buttonFlag(button);
    return flags;
}

void announcePrimaryControllerIfNeeded() {
    if (!streamForwarding || controllers.empty()) return;
    SDL_GameController* controller = controllers.front();
    if (!SDL_GameControllerGetAttached(controller)) return;
    const SDL_JoystickID instance = SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller));
    if (instance == registeredControllerInstance) return;
    const auto now = std::chrono::steady_clock::now();
    if (lastArrivalReturnCode != 0 && instance == lastArrivalAttemptInstance && now - lastArrivalAttemptAt < std::chrono::seconds(1)) return;
    lastArrivalAttemptInstance = instance;
    lastArrivalAttemptAt = now;

    uint16_t capabilities = LI_CCAP_ANALOG_TRIGGERS;
    if (SDL_GameControllerHasRumble(controller)) capabilities |= LI_CCAP_RUMBLE;
#if SDL_VERSION_ATLEAST(2, 0, 18)
    if (SDL_GameControllerHasRumbleTriggers(controller)) capabilities |= LI_CCAP_TRIGGER_RUMBLE;
#endif
    const uint32_t flags = supportedButtons(controller);
    ++controllerArrivalAttempts;
    const uint8_t type = moonlightControllerType(SDL_GameControllerGetType(controller));
    lastArrivalReturnCode = LiSendControllerArrivalEvent(0, 0x0001, type, flags, capabilities);
    if (lastArrivalReturnCode == 0) {
        ++controllerArrivalAccepted;
        registeredControllerInstance = instance;
        previousControllerStateValid = false;
    }
    const char* name = SDL_GameControllerName(controller);
    std::fprintf(stderr, "[DELOS input ts=%lld session=%s] controller arrival queued: device=%s vid=0x%04x pid=0x%04x SDL instance=%d controllerIndex=0 type=%s activeMask=0x0001 supportedButtons=0x%06x capabilities=0x%04x apiResult=%d (queue acceptance; Sunshine receipt is not acknowledged by this API)\n",
        static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()),
        streamSessionId.c_str(), name != nullptr ? name : "unknown", SDL_GameControllerGetVendor(controller),
        SDL_GameControllerGetProduct(controller), static_cast<int>(instance), moonlightControllerTypeName(type), flags, capabilities, lastArrivalReturnCode);
}

void logControllerDiagnosticsIfDue() {
    const auto now = std::chrono::steady_clock::now();
    if (!streamForwarding || now - controllerDiagnosticsAt < std::chrono::seconds(5)) return;
    controllerDiagnosticsAt = now;
    const ControllerState state = readPrimaryController();
    const auto timestamp = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count();
    std::fprintf(stderr, "[DELOS input ts=%lld session=%s] controller counters capturedStateChanges=%llu buttonChanges=%llu axisChanges=%llu triggerChanges=%llu forwardedPackets=%llu apiAccepted=%llu apiFailures=%llu arrivalAttempts=%llu arrivalApiAccepted=%llu lastInputResult=%d lastArrivalResult=%d controllerIndex=0 activeMask=0x0001 buttons=0x%x triggers=%u/%u sticks=%d,%d/%d,%d attached=%zu\n",
        static_cast<long long>(timestamp), streamSessionId.c_str(), static_cast<unsigned long long>(capturedControllerEvents),
        static_cast<unsigned long long>(capturedButtonChanges), static_cast<unsigned long long>(capturedAxisChanges),
        static_cast<unsigned long long>(capturedTriggerChanges),
        static_cast<unsigned long long>(forwardedControllerEvents), static_cast<unsigned long long>(acceptedControllerEvents),
        static_cast<unsigned long long>(failedControllerEvents), static_cast<unsigned long long>(controllerArrivalAttempts),
        static_cast<unsigned long long>(controllerArrivalAccepted), lastInputReturnCode, lastArrivalReturnCode,
        state.buttons, state.leftTrigger, state.rightTrigger, state.leftX, state.leftY, state.rightX, state.rightY,
        static_cast<size_t>(std::count_if(controllers.begin(), controllers.end(), [](SDL_GameController* c) { return SDL_GameControllerGetAttached(c); })));
}

void closeController(SDL_JoystickID which) {
    for (auto it = controllers.begin(); it != controllers.end();) {
        SDL_GameController* controller = *it;
        if (SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller)) == which) {
            // The host must see the pad's last state as released and the pad gone (mask 0).
            if (streamForwarding && which == registeredControllerInstance) {
                const ControllerState released{};
                recordCapturedState(released);
                sendControllerState(released, 0);
                previousControllerStateValid = false;
                registeredControllerInstance = -1;
            }
            SDL_GameControllerClose(controller);
            pushEvent(EVENT_REMOVED, which, 0, 0);
            it = controllers.erase(it);
        } else ++it;
    }
}

void recordJoystick(const SDL_Event& event, SDL_JoystickID which, int index, int value) {
    if (joystickRecordsLeft <= 0) return;
    --joystickRecordsLeft;
    pushEvent(EVENT_JOYSTICK, which, static_cast<jint>(event.type), (index << 16) | (value & 0xFFFF));
}

// Takes every joystick and game controller event off SDL's queue and records the controller's. SDL also queues each joystick
// change (an axis, a hat, a button) as its own event; left there they filled the queue's 65535 places after minutes of stick use,
// and SDL then dropped every new event: the buttons and the D-pad went dead while the stick, read as state each poll, still moved.
void drainPadEvents() {
    SDL_Event event;
    while (SDL_PeepEvents(&event, 1, SDL_GETEVENT, PAD_EVENTS_FIRST, PAD_EVENTS_LAST) > 0) {
        switch (event.type) {
            case SDL_CONTROLLERDEVICEADDED: openControllers(); break;
            case SDL_CONTROLLERDEVICEREMOVED: closeController(event.cdevice.which); break;
            case SDL_CONTROLLERBUTTONDOWN:
            case SDL_CONTROLLERBUTTONUP:
                pushEvent(EVENT_BUTTON, event.cbutton.which, event.cbutton.button, event.type == SDL_CONTROLLERBUTTONDOWN ? 1 : 0);
                break;
            case SDL_JOYHATMOTION: recordJoystick(event, event.jhat.which, event.jhat.hat, event.jhat.value); break;
            case SDL_JOYBUTTONDOWN:
            case SDL_JOYBUTTONUP: recordJoystick(event, event.jbutton.which, event.jbutton.button, event.jbutton.state); break;
            default: break; // axes are read as state every poll; the rest has no use here
        }
    }
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInit(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    SDL_SetHint(SDL_HINT_GAMECONTROLLER_USE_BUTTON_LABELS, "0");
    if (SDL_InitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS) != 0) return JNI_FALSE;
    SDL_GameControllerEventState(SDL_ENABLE);
    joystickRecordsLeft = JOYSTICK_RECORDS;
    openControllers();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePoll(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    openControllers();
    SDL_PumpEvents();
    // DELOS uses its window's own keyboard and mouse events; drop SDL's copies so the queue
    // never fills up and hides pad events.
    SDL_FlushEvents(SDL_KEYDOWN, SDL_MOUSEWHEEL);
    drainPadEvents();
    // SDL emits axis-motion events only when the value changes. Sample the
    // controller state every poll so a held stick keeps repeating (the
    // repeat itself is timed on the Kotlin side).
    for (SDL_GameController* controller : controllers) {
        if (!SDL_GameControllerGetAttached(controller)) continue;
        const SDL_JoystickID instance = SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller));
        pushEvent(EVENT_STICK, instance, SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_LEFTX),
            SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_LEFTY));
        pushEvent(EVENT_TRIGGERS, instance, SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERLEFT),
            SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERRIGHT));
    }

    if (streamForwarding) {
        announcePrimaryControllerIfNeeded();
        const ControllerState current = forwardedState();
        if (registeredControllerInstance != -1 && !controllers.empty() && (!previousControllerStateValid || current != previousControllerState)) {
            recordCapturedState(current);
            sendControllerState(current);
            previousControllerState = current;
            previousControllerStateValid = true;
        }
        logControllerDiagnosticsIfDue();
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(pendingEvents.size()));
    if (result && !pendingEvents.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(pendingEvents.size()), pendingEvents.data());
    pendingEvents.clear();
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerName(JNIEnv* env, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (SDL_GameController* controller : controllers) {
        if (SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller)) != instance) continue;
        const char* name = SDL_GameControllerName(controller);
        return env->NewStringUTF(name != nullptr ? name : "");
    }
    return env->NewStringUTF("");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeRumble(JNIEnv*, jobject, jint low, jint high, jint milliseconds) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (controllers.empty()) return JNI_FALSE;
    return SDL_GameControllerRumble(controllers.front(), static_cast<Uint16>(std::clamp(low, 0, 65535)),
                                    static_cast<Uint16>(std::clamp(high, 0, 65535)),
                                    static_cast<Uint32>(std::max(milliseconds, 0))) == 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeRumbleTriggers(JNIEnv*, jobject, jint left, jint right, jint milliseconds) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (controllers.empty()) return JNI_FALSE;
    return SDL_GameControllerRumbleTriggers(controllers.front(), static_cast<Uint16>(std::clamp(left, 0, 65535)),
        static_cast<Uint16>(std::clamp(right, 0, 65535)), static_cast<Uint32>(std::max(milliseconds, 0))) == 0
        ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerCount(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    openControllers();
    return static_cast<jint>(std::count_if(controllers.begin(), controllers.end(), [](SDL_GameController* c) {
        return SDL_GameControllerGetAttached(c) == SDL_TRUE;
    }));
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetStreamingForwarding(JNIEnv* env, jobject, jboolean enabled, jstring sessionId) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool shouldForward = enabled == JNI_TRUE;
    if (shouldForward && sessionId != nullptr) {
        const char* utf = env->GetStringUTFChars(sessionId, nullptr);
        if (utf != nullptr) {
            if (utf[0] != '\0') streamSessionId = utf;
            env->ReleaseStringUTFChars(sessionId, utf);
        }
    }
    if (streamForwarding && !shouldForward && previousControllerStateValid) {
        sendControllerState(ControllerState{}); // Release held remote buttons and axes before teardown.
    }
    if (!shouldForward && !controllers.empty()) {
        SDL_GameControllerRumble(controllers.front(), 0, 0, 0);
        SDL_GameControllerRumbleTriggers(controllers.front(), 0, 0, 0);
    }
    streamForwarding = shouldForward;
    previousControllerStateValid = false;
    streamHeld = false;
    guideDown = false;
    if (shouldForward) {
        capturedControllerEvents = capturedButtonChanges = capturedAxisChanges = capturedTriggerChanges = 0;
        forwardedControllerEvents = acceptedControllerEvents = failedControllerEvents = 0;
        controllerArrivalAttempts = controllerArrivalAccepted = 0;
        lastInputReturnCode = lastArrivalReturnCode = 0;
        registeredControllerInstance = -1;
        lastArrivalAttemptInstance = -1;
        controllerDiagnosticsAt = std::chrono::steady_clock::now();
        std::fprintf(stderr, "[DELOS input session=%s] remote controller forwarding enabled; SDL primary controller maps to Moonlight index 0, active mask 0x0001\n", streamSessionId.c_str());
        announcePrimaryControllerIfNeeded();
        if (registeredControllerInstance != -1) {
            const ControllerState initial = forwardedState();
            recordCapturedState(initial);
            sendControllerState(initial);
            previousControllerState = initial;
            previousControllerStateValid = true;
        }
    } else {
        registeredControllerInstance = -1;
        std::fprintf(stderr, "[DELOS input session=%s] remote controller forwarding disabled; captured=%llu forwarded=%llu accepted=%llu failures=%llu arrivalAccepted=%llu\n",
            streamSessionId.c_str(), static_cast<unsigned long long>(capturedControllerEvents),
            static_cast<unsigned long long>(forwardedControllerEvents), static_cast<unsigned long long>(acceptedControllerEvents),
            static_cast<unsigned long long>(failedControllerEvents), static_cast<unsigned long long>(controllerArrivalAccepted));
    }
}

// The pad's part of a DELOS stream: [held] while the stream menu owns the pad (the PC sees it at rest), [guide] while a held
// Guide button is Guide on the PC. Takes effect at the next poll.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetStreamInput(JNIEnv*, jobject, jboolean held, jboolean guide) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    streamHeld = held == JNI_TRUE;
    guideDown = guide == JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeClose(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (streamForwarding && previousControllerStateValid) sendControllerState(ControllerState{});
    if (!controllers.empty()) {
        SDL_GameControllerRumble(controllers.front(), 0, 0, 0);
        SDL_GameControllerRumbleTriggers(controllers.front(), 0, 0, 0);
    }
    streamForwarding = false;
    previousControllerStateValid = false;
    for (SDL_GameController* controller : controllers) SDL_GameControllerClose(controller);
    controllers.clear();
    pendingEvents.clear();
    SDL_QuitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeMappingSmoke(JNIEnv* env, jobject) {
    uint32_t sampleButtons = static_cast<uint32_t>(mapButtonState(SDL_CONTROLLER_BUTTON_A, true) |
        mapButtonState(SDL_CONTROLLER_BUTTON_B, true) | mapButtonState(SDL_CONTROLLER_BUTTON_DPAD_UP, true));
#if SDL_VERSION_ATLEAST(2, 0, 14)
    sampleButtons |= static_cast<uint32_t>(mapButtonState(SDL_CONTROLLER_BUTTON_PADDLE1, true));
#endif
    const jint values[] = {
        static_cast<jint>(sampleButtons),
        normalizeTrigger(32767), normalizeTrigger(-32768),
        normalizeStick(-32768), normalizeStick(-32768, true), moonlightControllerType(SDL_CONTROLLER_TYPE_XBOXONE), 0x0001,
    };
    jintArray result = env->NewIntArray(static_cast<jsize>(sizeof(values) / sizeof(values[0])));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(sizeof(values) / sizeof(values[0])), values);
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_input_SdlController_nativeVersion(JNIEnv* env, jobject) {
    SDL_version linked{};
    SDL_GetVersion(&linked);
    char text[32];
    std::snprintf(text, sizeof(text), "%u.%u.%u", linked.major, linked.minor, linked.patch);
    return env->NewStringUTF(text);
}

// Fills SDL's event queue with joystick axis events, as a stick in use did, polls once and pushes a D-pad press: the press must
// still reach Kotlin. Returns the axis events the queue took, SDL_PushEvent's result for the press and the records the next poll made.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeQueueSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (SDL_InitSubSystem(SDL_INIT_EVENTS) != 0) return nullptr;
    pendingEvents.clear();
    SDL_Event axis{};
    axis.type = SDL_JOYAXISMOTION;
    axis.jaxis.which = 42;
    jint filled = 0;
    while (filled < (1 << 20) && SDL_PushEvent(&axis) == 1) ++filled;
    drainPadEvents();
    SDL_Event press{};
    press.type = SDL_CONTROLLERBUTTONDOWN;
    press.cbutton.which = 42;
    press.cbutton.button = SDL_CONTROLLER_BUTTON_DPAD_UP;
    press.cbutton.state = SDL_PRESSED;
    const jint pushed = SDL_PushEvent(&press);
    drainPadEvents();
    std::vector<jint> values{filled, pushed};
    values.insert(values.end(), pendingEvents.begin(), pendingEvents.end());
    pendingEvents.clear();
    SDL_FlushEvents(SDL_FIRSTEVENT, SDL_LASTEVENT);
    SDL_QuitSubSystem(SDL_INIT_EVENTS);
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}
