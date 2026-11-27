// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <SDL.h>

#include <algorithm>
#include <cstdlib>
#include <unordered_map>
#include <vector>

namespace {
std::vector<SDL_GameController*> controllers;
std::unordered_map<SDL_JoystickID, Uint8> axisState;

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
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInit(JNIEnv*, jobject) {
    if (SDL_InitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS) != 0) return JNI_FALSE;
    SDL_GameControllerEventState(SDL_ENABLE);
    openControllers();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePoll(JNIEnv* env, jobject) {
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
    jintArray result = env->NewIntArray(static_cast<jsize>(actions.size()));
    if (result && !actions.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(actions.size()), actions.data());
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeRumble(JNIEnv*, jobject, jint low, jint high, jint milliseconds) {
    if (controllers.empty()) return JNI_FALSE;
    return SDL_GameControllerRumble(controllers.front(), static_cast<Uint16>(std::clamp(low, 0, 65535)),
                                    static_cast<Uint16>(std::clamp(high, 0, 65535)),
                                    static_cast<Uint32>(std::clamp(milliseconds, 0, 60000))) == 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerCount(JNIEnv*, jobject) {
    openControllers();
    return static_cast<jint>(std::count_if(controllers.begin(), controllers.end(), [](SDL_GameController* c) {
        return SDL_GameControllerGetAttached(c) == SDL_TRUE;
    }));
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeClose(JNIEnv*, jobject) {
    for (SDL_GameController* controller : controllers) SDL_GameControllerClose(controller);
    controllers.clear();
    SDL_QuitSubSystem(SDL_INIT_GAMECONTROLLER | SDL_INIT_EVENTS);
}
