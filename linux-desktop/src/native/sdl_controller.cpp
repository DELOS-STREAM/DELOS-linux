// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <SDL.h>
#include "Limelight.h"

#include <algorithm>
#include <cstdlib>
#include <mutex>
#include <unordered_map>
#include <vector>

namespace {
std::vector<SDL_GameController*> controllers;
std::unordered_map<SDL_JoystickID, Uint8> axisState;
bool streamForwarding = false;
std::mutex sdlMutex;
bool previousControllerStateValid = false;
bool exitChordDown = false;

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

bool pressed(SDL_GameController* controller, SDL_GameControllerButton button) {
    return SDL_GameControllerGetButton(controller, button) != 0;
}

short stickAxis(SDL_GameController* controller, SDL_GameControllerAxis axis, bool invert = false) {
    int value = SDL_GameControllerGetAxis(controller, axis);
    if (std::abs(value) < 4096) value = 0;
    if (invert) value = -value;
    return static_cast<short>(std::clamp(value, -32767, 32767));
}

Uint8 triggerAxis(SDL_GameController* controller, SDL_GameControllerAxis axis) {
    const int value = std::max(0, static_cast<int>(SDL_GameControllerGetAxis(controller, axis)));
    return static_cast<Uint8>(std::clamp((value * 255 + 16383) / 32767, 0, 255));
}

ControllerState readPrimaryController() {
    ControllerState state{};
    for (SDL_GameController* controller : controllers) {
        if (!SDL_GameControllerGetAttached(controller)) continue;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_A)) state.buttons |= A_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_B)) state.buttons |= B_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_X)) state.buttons |= X_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_Y)) state.buttons |= Y_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_DPAD_UP)) state.buttons |= UP_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_DPAD_DOWN)) state.buttons |= DOWN_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_DPAD_LEFT)) state.buttons |= LEFT_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_DPAD_RIGHT)) state.buttons |= RIGHT_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_LEFTSHOULDER)) state.buttons |= LB_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_RIGHTSHOULDER)) state.buttons |= RB_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_BACK)) state.buttons |= BACK_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_START)) state.buttons |= PLAY_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_LEFTSTICK)) state.buttons |= LS_CLK_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_RIGHTSTICK)) state.buttons |= RS_CLK_FLAG;
        if (pressed(controller, SDL_CONTROLLER_BUTTON_GUIDE)) state.buttons |= SPECIAL_FLAG;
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

void sendControllerState(const ControllerState& state) {
    LiSendControllerEvent(state.buttons, state.leftTrigger, state.rightTrigger,
                          state.leftX, state.leftY, state.rightX, state.rightY);
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInit(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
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
    while (SDL_PeepEvents(&event, 1, SDL_GETEVENT, SDL_CONTROLLERAXISMOTION, SDL_CONTROLLERDEVICEREMAPPED) > 0) {
        if (event.type == SDL_CONTROLLERDEVICEADDED) {
            openControllers();
        } else if (event.type == SDL_CONTROLLERDEVICEREMOVED) {
            for (auto it = controllers.begin(); it != controllers.end();) {
                SDL_GameController* controller = *it;
                if (SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller)) == event.cdevice.which) {
                    SDL_GameControllerClose(controller);
                    axisState.erase(event.cdevice.which);
                    it = controllers.erase(it);
                } else ++it;
            }
        } else if (event.type == SDL_CONTROLLERBUTTONDOWN) {
            const int action = actionForButton(event.cbutton.button);
            if (action != 0) actions.push_back(action);
        } else if (event.type == SDL_CONTROLLERAXISMOTION && event.caxis.axis <= SDL_CONTROLLER_AXIS_LEFTY) {
            const int value = event.caxis.value;
            const bool horizontal = event.caxis.axis == SDL_CONTROLLER_AXIS_LEFTX;
            const Uint8 negative = horizontal ? 1 : 4;
            const Uint8 positive = horizontal ? 2 : 8;
            Uint8& state = axisState[event.caxis.which];
            const Uint8 previous = state;
            int action = 0;
            if (value < -16000) { state = static_cast<Uint8>((state & ~positive) | negative); if (!(previous & negative)) action = horizontal ? 1 : 3; }
            else if (value > 16000) { state = static_cast<Uint8>((state & ~negative) | positive); if (!(previous & positive)) action = horizontal ? 2 : 4; }
            else if (std::abs(value) < 9000) state = static_cast<Uint8>(state & ~(negative | positive));
            if (action != 0) actions.push_back(action);
        }
    }
    const bool chord = !controllers.empty() && SDL_GameControllerGetAttached(controllers.front()) &&
        SDL_GameControllerGetButton(controllers.front(), SDL_CONTROLLER_BUTTON_BACK) &&
        SDL_GameControllerGetButton(controllers.front(), SDL_CONTROLLER_BUTTON_START);
    if (chord && !exitChordDown) actions.push_back(10); // Select + Start exits; either button alone remains game input.
    exitChordDown = chord;

    if (streamForwarding) {
        const ControllerState current = readPrimaryController();
        if (!previousControllerStateValid || current != previousControllerState) {
            sendControllerState(current);
            previousControllerState = current;
            previousControllerStateValid = true;
        }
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
Java_com_limelight_desktop_input_SdlController_nativeSetStreamingForwarding(JNIEnv*, jobject, jboolean enabled) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool shouldForward = enabled == JNI_TRUE;
    if (streamForwarding && !shouldForward && previousControllerStateValid) {
        sendControllerState(ControllerState{}); // Release held remote buttons and axes before teardown.
    }
    if (!shouldForward && !controllers.empty()) {
        SDL_GameControllerRumble(controllers.front(), 0, 0, 0);
        SDL_GameControllerRumbleTriggers(controllers.front(), 0, 0, 0);
    }
    streamForwarding = shouldForward;
    previousControllerStateValid = false;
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
    SDL_QuitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS);
}
