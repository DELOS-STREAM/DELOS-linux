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
#include <unordered_map>
#include <vector>

namespace {
std::vector<SDL_GameController*> controllers;
std::unordered_map<SDL_JoystickID, Uint8> axisState;
std::unordered_map<SDL_JoystickID, std::chrono::steady_clock::time_point> axisRepeatAt;
bool streamForwarding = false;
std::mutex sdlMutex;
bool previousControllerStateValid = false;
bool exitChordDown = false;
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

void openControllers() {
    for (int i = 0; i < SDL_NumJoysticks(); ++i) {
        if (!SDL_IsGameController(i)) continue;
        const SDL_JoystickID instance = SDL_JoystickGetDeviceInstanceID(i);
        const bool alreadyOpen = std::any_of(controllers.begin(), controllers.end(), [instance](SDL_GameController* c) {
            return SDL_GameControllerGetAttached(c) && SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(c)) == instance;
        });
        if (!alreadyOpen) {
            if (SDL_GameController* controller = SDL_GameControllerOpen(i)) controllers.push_back(controller);
        }
    }
}

int actionForButton(Uint8 button) {
    switch (button) {
        case SDL_CONTROLLER_BUTTON_DPAD_LEFT: return 1;
        case SDL_CONTROLLER_BUTTON_DPAD_RIGHT: return 2;
        case SDL_CONTROLLER_BUTTON_DPAD_UP: return 3;
        case SDL_CONTROLLER_BUTTON_DPAD_DOWN: return 4;
        case SDL_CONTROLLER_BUTTON_A: return 5;
        case SDL_CONTROLLER_BUTTON_B: return 6;
        case SDL_CONTROLLER_BUTTON_X: return 7;
        case SDL_CONTROLLER_BUTTON_Y: return 8;
        case SDL_CONTROLLER_BUTTON_START: return 9;
        default: return 0;
    }
}

int navigationActionForAxis(Uint8 axis, int value) {
    if (axis == SDL_CONTROLLER_AXIS_LEFTX) {
        if (value < -16000) return 1;
        if (value > 16000) return 2;
    } else if (axis == SDL_CONTROLLER_AXIS_LEFTY) {
        if (value < -16000) return 3;
        if (value > 16000) return 4;
    }
    return 0;
}

void appendAxisNavigation(SDL_JoystickID instance, SDL_GameControllerAxis axis, int value, std::vector<jint>& actions) {
    const bool horizontal = axis == SDL_CONTROLLER_AXIS_LEFTX;
    const Uint8 negative = horizontal ? 1 : 4;
    const Uint8 positive = horizontal ? 2 : 8;
    Uint8& state = axisState[instance];
    const Uint8 previous = state;
    const int direction = navigationActionForAxis(static_cast<Uint8>(axis), value);
    const auto now = std::chrono::steady_clock::now();
    int action = 0;
    if (direction == (horizontal ? 1 : 3)) {
        state = static_cast<Uint8>((state & ~positive) | negative);
        if (!(previous & negative) || now >= axisRepeatAt[instance]) action = direction;
    } else if (direction == (horizontal ? 2 : 4)) {
        state = static_cast<Uint8>((state & ~negative) | positive);
        if (!(previous & positive) || now >= axisRepeatAt[instance]) action = direction;
    } else if (std::abs(value) < 9000) {
        state = static_cast<Uint8>(state & ~(negative | positive));
        if (state == 0) axisRepeatAt.erase(instance);
    }
    if (action != 0) {
        actions.push_back(action);
        axisRepeatAt[instance] = now + std::chrono::milliseconds(previous == 0 ? 360 : 125);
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
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInit(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    SDL_SetHint(SDL_HINT_GAMECONTROLLER_USE_BUTTON_LABELS, "0");
    if (SDL_InitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS) != 0) return JNI_FALSE;
    SDL_GameControllerEventState(SDL_ENABLE);
    openControllers();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePoll(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    openControllers();
    std::vector<jint> actions;
    SDL_Event event;
    SDL_PumpEvents();
    // The host currently uses its Compose input events. Do not retain duplicate SDL
    // keyboard, mouse or joystick events, or consume the presenter's window events.
    SDL_FlushEvents(SDL_KEYDOWN, SDL_KEYUP);
    SDL_FlushEvents(SDL_MOUSEMOTION, SDL_MOUSEWHEEL);
    SDL_FlushEvents(SDL_JOYAXISMOTION, SDL_JOYDEVICEREMOVED);
    SDL_FlushEvents(SDL_CONTROLLERTOUCHPADDOWN, SDL_CONTROLLERSENSORUPDATE);
    while (SDL_PeepEvents(&event, 1, SDL_GETEVENT, SDL_CONTROLLERAXISMOTION, SDL_CONTROLLERDEVICEREMAPPED) > 0) {
        if (event.type == SDL_CONTROLLERDEVICEADDED) {
            openControllers();
        } else if (event.type == SDL_CONTROLLERDEVICEREMOVED) {
            for (auto it = controllers.begin(); it != controllers.end();) {
                SDL_GameController* controller = *it;
                if (SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller)) == event.cdevice.which) {
                    if (streamForwarding && event.cdevice.which == registeredControllerInstance) {
                        const ControllerState released{};
                        recordCapturedState(released);
                        sendControllerState(released, 0);
                        previousControllerStateValid = false;
                        registeredControllerInstance = -1;
                    }
                    SDL_GameControllerClose(controller);
                    axisState.erase(event.cdevice.which);
                    axisRepeatAt.erase(event.cdevice.which);
                    it = controllers.erase(it);
                } else ++it;
            }
        } else if (event.type == SDL_CONTROLLERBUTTONDOWN) {
            const int action = actionForButton(event.cbutton.button);
            if (action != 0) actions.push_back(action);
        }
    }
    // SDL emits axis-motion events only when the value changes. Sample the
    // controller state every poll so held sticks repeat predictably through
    // long host lists even after SDL stops generating motion events.
    for (SDL_GameController* controller : controllers) {
        if (!SDL_GameControllerGetAttached(controller)) continue;
        const SDL_JoystickID instance = SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller));
        appendAxisNavigation(instance, SDL_CONTROLLER_AXIS_LEFTX,
            SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_LEFTX), actions);
        appendAxisNavigation(instance, SDL_CONTROLLER_AXIS_LEFTY,
            SDL_GameControllerGetAxis(controller, SDL_CONTROLLER_AXIS_LEFTY), actions);
    }
    const bool chord = !controllers.empty() && SDL_GameControllerGetAttached(controllers.front()) &&
        SDL_GameControllerGetButton(controllers.front(), SDL_CONTROLLER_BUTTON_BACK) &&
        SDL_GameControllerGetButton(controllers.front(), SDL_CONTROLLER_BUTTON_START);
    if (chord && !exitChordDown) actions.push_back(10); // Select + Start exits; either button alone remains game input.
    exitChordDown = chord;

    if (streamForwarding) {
        announcePrimaryControllerIfNeeded();
        const ControllerState current = readPrimaryController();
        if (registeredControllerInstance != -1 && !controllers.empty() && (!previousControllerStateValid || current != previousControllerState)) {
            recordCapturedState(current);
            sendControllerState(current);
            previousControllerState = current;
            previousControllerStateValid = true;
        }
        logControllerDiagnosticsIfDue();
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(actions.size()));
    if (result && !actions.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(actions.size()), actions.data());
    return result;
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
            const ControllerState initial = readPrimaryController();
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
    exitChordDown = false;
    for (SDL_GameController* controller : controllers) SDL_GameControllerClose(controller);
    controllers.clear();
    axisState.clear();
    axisRepeatAt.clear();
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
        navigationActionForAxis(SDL_CONTROLLER_AXIS_LEFTX, 20000),
        navigationActionForAxis(SDL_CONTROLLER_AXIS_LEFTY, -20000),
        navigationActionForAxis(SDL_CONTROLLER_AXIS_LEFTX, 0),
    };
    jintArray result = env->NewIntArray(static_cast<jsize>(sizeof(values) / sizeof(values[0])));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(sizeof(values) / sizeof(values[0])), values);
    return result;
}
