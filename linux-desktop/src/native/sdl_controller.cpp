// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <SDL.h>
#include "Limelight.h"
#include "ControllerHaptics.h"
extern "C" {
#include "controller_type.h"
}

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <limits>
#include <mutex>
#include <string>
#include <utility>
#include <vector>
#include <fcntl.h>
#include <linux/hidraw.h>
#include <sys/ioctl.h>
#include <unistd.h>

namespace {
// What nativePoll hands to Kotlin: records of four ints (kind, SDL instance id, two values), in event order.
std::vector<jint> pendingEvents;
// What nativePollMotion hands to Kotlin: records of six floats (SDL instance id, LI_MOTION_TYPE_*, x, y, z in the host's units, SDL
// timestamp in ms) for the shared GyroSmoother (Kotlin), in event order.
std::vector<jfloat> pendingMotion;
// Settings: "Gamepad motion sensors" (PreferenceConfiguration.gamepadMotionSensors): announce and forward a pad's sensors
bool gamepadMotion = true;
// Settings: "Gyroscope on other gamepads" (gamepadMotionOtherPads): a pad that is not a PlayStation pad announces and forwards its
// sensors too, and the PC then shows it as a PlayStation pad (PadArrival.ownMotion)
bool otherPadMotion = false;
// Settings: "Touchpad as mouse" (PreferenceConfiguration.gamepadTouchpadAsMouse): a pad's touchpad moves the PC's mouse and its click
// is also the left button, even when the PC was told of the touchpad (ControllerHandler.tryHandleTouchpadEvent). A touchpad the PC
// was not told of (every pad's but a PlayStation pad's, PadArrival) always works that way, as touch contacts have nowhere to go.
bool touchpadAsMouse = false;
// Settings: the stick dead zone as a share of the stick's travel (deadzonePercentage / 100; ControllerHandler.handleDeadZone)
double stickDeadzone = 0.05;
// Settings: "Swap face buttons" (flipFaceButtons): A and B, X and Y trade places for the PC (ControllerHandler.handleFlipFaceButtons)
bool flipFaceButtons = false;
bool batteryReport = true;
// ControllerHandler.BATTERY_RECHECK_INTERVAL_MS: a pad's battery is read this often and sent when it changed
constexpr int BATTERY_RECHECK_SECONDS = 120;
// Touchpad as mouse: a full swipe across the touchpad at a middling speed moves the mouse this many pixels (half that up and down on a
// pad's one wide touchpad, the same on the Steam Deck's square trackpads); TRACKPAD_*_GAIN scales it with the finger's speed
constexpr float TOUCHPAD_MOUSE_PIXELS = 1200.0f;
// A trackpad mouse that feels like Steam's own: the finger's position is smoothed over about this long and its speed over this long.
// The Deck's trackpads report every 4 ms with a jitter of a few thousandths of the pad; followed raw, a resting or slightly shaking
// finger wandered the mouse by hundreds of pixels a second
constexpr float TRACKPAD_SMOOTHING_MS = 35.0f;
constexpr float TRACKPAD_SPEED_MS = 60.0f;
// A finger slower than this (pad widths a second) rests and moves nothing; up to twice this the movement fades in
constexpr float TRACKPAD_REST_SPEED = 0.1f;
// Acceleration: a slow finger moves the mouse or wheel this share of its units a stroke, a fast one this share, eased between these
// speeds (pad widths a second), so small moves are precise and a flick crosses the screen or a long list. The wheel's curve is steeper
// (the owner, 2026-12-12): a slow swipe across the pad scrolls about four notches, a fast one about forty, then spins on
struct Acceleration {
    float slowGain, fastGain;
};
constexpr Acceleration MOUSE_ACCELERATION{0.35f, 1.25f};
constexpr Acceleration WHEEL_ACCELERATION{0.4f, 4.5f};
constexpr float TRACKPAD_SLOW_SPEED = 0.15f;
constexpr float TRACKPAD_FAST_SPEED = 2.5f;
// The Steam Deck's left trackpad is the wheel, as in Steam's desktop layout: a full swipe across scrolls this many 120ths of a notch
// (ten notches, about 3 mm of the 32.5 mm pad each) before WHEEL_ACCELERATION
constexpr float TRACKPAD_SCROLL_UNITS = 10 * 120.0f;
// The wheel is a flywheel the whole time: its speed eases towards the finger's (accelerated) speed over this long while a finger is
// on it, so a finger at rest slows it smoothly and a new touch never stops it hard
constexpr float WHEEL_FLYWHEEL_MS = 200.0f;
// A flick glides on, as Steam's trackball mouse and its scroll wheel's spin do on the Deck: a finger lifted faster than [start] (pad
// widths a second) keeps its speed, which fades over [fadeMs] (Steam's friction) until it is slower than [stop] (units a second). A
// touch stops the trackball; the wheel's flywheel takes the finger again, and a flick hands it the finger's speed, so its spin
// follows the release speed
struct GlideFriction {
    float start, fadeMs, stop;
};
constexpr GlideFriction WHEEL_GLIDE{0.5f, 500.0f, 50.0f};
constexpr GlideFriction TRACKBALL_GLIDE{0.8f, 260.0f, 25.0f};
// The Steam Deck's trackpads have no switch: as in Steam, a press is the finger's pressure (SDL's, 0..1) rising to
// TRACKPAD_PRESS_PRESSURE, and it lets go below TRACKPAD_RELEASE_PRESSURE, with a haptic click each way. A touch never clicks.
// Measured on a Deck OLED in Game Mode (2026-12-12, raw 0..32767): a resting finger reads 800 to 1600 and a firm press 4400 to 12800;
// Steam's own click went down at about 2650 and up at about 1500. The firmware's click bit (SDL's trackpad buttons) needs about 9000,
// which a firm press of the right trackpad did not reach.
constexpr float TRACKPAD_PRESS_PRESSURE = 0.08f;
constexpr float TRACKPAD_RELEASE_PRESSURE = 0.045f;
// The trackpads' haptics, as Steam gives them: the Deck's own haptic command on that trackpad (Steam's tick and click; SDL's rumble
// where it is refused) for each notch the wheel turns and each so many pixels the pointer moves, at most one in this many ms, and a
// click when a trackpad's press goes down and when it comes up. The rumble fallback never plays over the PC's rumble.
constexpr Uint8 HAPTIC_TICK = 1;
constexpr Uint8 HAPTIC_CLICK = 2;
constexpr Uint8 DECK_HAPTIC_COMMAND = 0xEA; // ID_TRIGGER_HAPTIC_CMD (SDL's steam/controller_constants.h)
constexpr Uint32 TRACKPAD_TICK_GAP_MS = 25;
constexpr float WHEEL_TICK_UNITS = 120.0f;
constexpr float POINTER_TICK_PIXELS = 80.0f;
constexpr Uint16 TRACKPAD_RUMBLE_STRENGTH = 0x5000;
constexpr Uint32 TRACKPAD_RUMBLE_MS = 18;
// SDL 3's Valve pads with two trackpads (the Steam Deck, Valve's newer Steam Controller) report the right trackpad's firmware click as
// joystick button 16 (SDL_GAMEPAD_BUTTON_STEAM_DECK_RIGHT_TOUCHPAD, the mapping's misc2, which the SDL 2 API has no name for, so
// under sdl2-compat it is only a joystick button) and the left one's as the touchpad button. SDL 2's own Deck driver has no trackpads.
constexpr int VALVE_RIGHT_PAD_CLICK_BUTTON = 16;
// After a finger leaves a trackpad that drives the PC's mouse or wheel, the window's own pointer motion or wheel stays Steam's copy
// of it this long (see trackpadOwnerUntil): Steam's own trackball and wheel spin keep moving it for a moment
constexpr long long TRACKPAD_STEAM_COPY_MS = 1000;
constexpr jint EVENT_BUTTON = 1;   // button, 1 down / 0 up
constexpr jint EVENT_STICK = 2;    // left stick x, y (SDL range, y down)
constexpr jint EVENT_TRIGGERS = 3; // left, right trigger (0..32767)
constexpr jint EVENT_ADDED = 4;    // USB vendor, product
constexpr jint EVENT_REMOVED = 5;
constexpr jint EVENT_JOYSTICK = 6; // a joystick's own button or hat changed: SDL event type, index << 16 | value (the first few, for the log)
constexpr jint EVENT_POINTER = 7;      // the shell's pointer from a trackpad: pixels right, down
constexpr jint EVENT_WHEEL = 8;        // the shell's wheel from a trackpad: 120ths of a notch up, right
constexpr jint EVENT_MOUSE_BUTTON = 9; // the shell's mouse button from a trackpad: BUTTON_LEFT or BUTTON_RIGHT, 1 down / 0 up
constexpr jint EVENT_WHEEL_FINGER = 10; // the finger on the shell's wheel trackpad: WHEEL_FINGER_*
// EVENT_WHEEL_FINGER's states: the finger went down; it lifted with the wheel spinning on, or still; the spin stopped
constexpr jint WHEEL_FINGER_DOWN = 0;
constexpr jint WHEEL_FINGER_UP_SPINNING = 1;
constexpr jint WHEEL_FINGER_UP = 2;
constexpr jint WHEEL_FINGER_STOPPED = 3;
// The finger moved sideways, unaccelerated (the viewer's paging follows it 1:1): thousandths of a notch right, a stroke across the
// pad TRACKPAD_SCROLL_UNITS
constexpr jint WHEEL_FINGER_MOVE = 4;
// SDL's joystick (0x600) and game controller (0x650) events share one page of event types, up to 0x6FF.
constexpr Uint32 PAD_EVENTS_FIRST = SDL_JOYAXISMOTION;
constexpr Uint32 PAD_EVENTS_LAST = SDL_JOYAXISMOTION + 0xFF;
// How many joystick button and hat changes go to Kotlin's diagnostic log after SDL starts.
constexpr int JOYSTICK_RECORDS = 64;
// How many ints of inputTimings wait for Kotlin at most: a second of changes on several pads.
constexpr size_t INPUT_TIMINGS_MAX = 8192;
// Moonlight's controller numbers: limited by the bits of the active gamepad mask (ControllerHandler.MAX_GAMEPADS).
constexpr short MAX_GAMEPADS = 16;
int joystickRecordsLeft = JOYSTICK_RECORDS;
bool streamForwarding = false;
// DELOS's stream menu owns the pads: the PC sees them at rest until the menu closes.
bool streamHeld = false;
// The on-screen controls rest too: under the DELOS keyboard, which holds the pads, they go on
bool oscHeld = false;
// The shell's pointer (SdlController.setShellPointer: gamescope's Game Mode, a desktop while DELOS has the focus): while no stream runs, the Steam Deck's trackpads move
// DELOS's own pointer, scroll and click (EVENT_POINTER, EVENT_WHEEL, EVENT_MOUSE_BUTTON) as they drive the PC's mouse in a stream
bool shellPointer = false;
// The shell's wheel ticks (a haptic each notch) on, or off while the media viewer pages by the finger (SdlController.setShellWheelTicks,
// owner 2026-12-16)
bool shellWheelTicks = true;
// Until when (SDL's ms) the PC's rumble runs (nativeRumble): the trackpads' haptic ticks wait for it
Uint32 hostRumbleUntil = 0;
// Guide as DELOS decided it (a tap opens the stream menu, a hold is Guide: PadMenuButtons on the Kotlin side), on the pad it came from.
bool guideDown = false;
SDL_JoystickID guideInstance = -1;
// Home on a PC stream is a tap or a hold, decided in Kotlin (PadMenuButtons), unless something else is used meanwhile (Pad.home); and a
// pad's Share is DELOS' own screenshot, which the host does not hear of
bool homeTaps = false;
bool shareTaken = false;
// The kinds of input the PC was sent since they were last asked for (nativeTakeInputUsed): INPUT_CONTROLLER, INPUT_MOUSE
constexpr int INPUT_CONTROLLER = 1;
constexpr int INPUT_MOUSE = 2;
int inputUsed = 0;
// The Steam Deck's built-in controller (Valve 28de:1205): its back buttons (L4, R4, L5, R5: SDL's paddles) are DELOS's shortcuts
// (PadMenuButtons.DECK_BACK_BUTTONS) and never reach the PC.
constexpr Uint16 STEAM_DECK_VENDOR = 0x28de;
constexpr Uint16 STEAM_DECK_PRODUCT = 0x1205;
// Steam Input's virtual controller on the Deck (28de:11ff, or the Deck's own ids on an evdev node)
constexpr Uint16 STEAM_VIRTUAL_PRODUCT = 0x11ff;
// What one of a pad's first two touchpads does in the stream (trackpadUse)
enum TrackpadUse { TRACKPAD_UNUSED = 0, TRACKPAD_TOUCHES = 1, TRACKPAD_MOUSE = 2, TRACKPAD_SCROLL = 3 };
// A trackpad that drives the PC's mouse (index 0) or wheel (1) from a pad's own report: until when (steady clock, ms) the window's own
// pointer motion or wheel is Steam's copy of the same finger, which Steam's desktop layout also turns into a mouse; StreamInput drops
// it then (SdlController.trackpadOwner). Read without the SDL lock.
std::atomic<long long> trackpadOwnerUntil[2] = {{0}, {0}};
// ControllerHandler's mouse emulation: which stick moves and which scrolls (PreferenceConfiguration.AnalogStickForScrolling ordinal)
constexpr int SCROLL_NONE = 0;
constexpr int SCROLL_RIGHT = 1;
constexpr int MOUSE_EMULATION_REPORT_MS = 50;
std::mutex sdlMutex;
std::string streamSessionId = "unassigned";
// The controllers' way to the PC measured for the diagnostic log (SdlController.setInputTiming; debug builds), two ints for each change
// sent (µs): since the read before it, the longest the change can have waited to be read, and from SDL's stamp of its event to the send.
// SDL 2 stamps an event when it reads it, so the second one is the way through DELOS alone.
bool inputTiming = false;
std::vector<jint> inputTimings;
std::chrono::steady_clock::time_point padsReadAt{};
std::chrono::steady_clock::duration padsReadGap{};
// The oldest unsent event's stamp (SDL's ms); only while [padEventStamped]
Uint32 padEventStamp = 0;
bool padEventStamped = false;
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

// The finger a trackpad follows as the PC's mouse or wheel (-1: none): its smoothed position, speed and velocity (pad widths a
// second) at the time of its last report (SDL's ms) and the acceleration's gain then, and the movement not yet sent.
struct TrackpadFinger {
    int finger = -1;
    float x = 0, y = 0, restX = 0, restY = 0, speed = 0, vx = 0, vy = 0, gain = 0;
    // The unaccelerated sideways travel not yet sent as WHEEL_FINGER_MOVE (thousandths of a notch)
    float travelRest = 0;
    Uint32 at = 0;
};

// A trackpad's glide (GlideFriction): the trackball after a flick, or the wheel's flywheel. Its friction, its speed and the speed it
// eases towards (units a second: the finger's while one [held] the flywheel, else none), the units not yet sent and its time (SDL's ms).
struct Glide {
    bool on = false;
    GlideFriction friction{};
    float vx = 0, vy = 0, restX = 0, restY = 0;
    Uint32 at = 0;
    bool held = false;
    float tx = 0, ty = 0;
};

// Select of one source of a player's input, as the PC gets it (selectToHost). A press keeps what it was sent as until its release.
struct SelectKey {
    bool down = false;
    bool touchpad = false;
    bool create = false;
    bool bumperKept = false;
};

// A finger on a pad's touchpad that the PC or the console has down, by its id there, at its last place.
struct HostTouch {
    uint32_t finger;
    float x, y;
};

// One SDL game controller and what the PC knows of it (Android's ControllerHandler context of an input device).
struct Pad {
    SDL_GameController* controller = nullptr;
    SDL_JoystickID instance = -1;
    // The built-in Steam Deck pad only: Steam Input's virtual copy of it, whose sticks, triggers and buttons stand for the pad's own
    // (the player's Steam Input layout), and its SDL instance; the back buttons, trackpads, motion and rumble stay the real pad's
    SDL_GameController* steamCopy = nullptr;
    SDL_JoystickID steamCopyInstance = -1;
    // The pad has its controller number (it sent input during the stream), and whether it holds that number in currentControllers
    bool assigned = false;
    bool reserved = false;
    short number = 0;
    // The PC was told of it (its arrival was queued), and when that was last tried
    bool announced = false;
    // What its arrival announced (PadArrival): its own motion sensors and its touchpad, the only ones the PC gets. The touchpad is
    // known from the pad's opening already (the same rule), so its trackpads have their use before its first input.
    bool motionAnnounced = false;
    bool touchpadAnnounced = false;
    int lastArrivalResult = 0;
    std::chrono::steady_clock::time_point lastArrivalAttemptAt{};
    ControllerState previous{};
    bool previousValid = false;
    bool steamDeck = false;
    // No Guide button: Start+Select is Guide (ControllerHandler's EMULATING_SPECIAL)
    bool hasGuide = true;
    bool emulatingSpecial = false;
    // Home during a PC stream (GuideTapHold): up; down and undecided; Guide until its release, since something else was used with it; or
    // decided otherwise (Task View, the menu took the pads). [inputBefore]: what was pressed, pulled and pushed at the last look
    enum class Home { UP, UNDECIDED, CHORD, DECIDED } home = Home::UP;
    bool homeChorded = false;
    int inputBefore = 0;
    // A PlayStation pad: its MISC button is Mute, no Share
    bool playStation = false;
    SelectKey select;
    // ControllerHandler's mouse emulation of this pad (hold Start, or the Deck's R5): the PC sees the pad at rest and gets a mouse
    bool mouseEmulation = false;
    int mouseScrollStick = SCROLL_NONE;
    int mouseLastButtons = 0;
    bool mouseXDown = false;
    int mousePixelMultiplier = 1;
    std::chrono::steady_clock::time_point mouseReportAt{};
    // The host's motion requests for this pad's number (handleSetMotionEventState; 0: off) and when each sensor last reported
    int accelRateHz = 0;
    int gyroRateHz = 0;
    Uint32 accelSentAt = 0;
    Uint32 gyroSentAt = 0;
    // SDL's touchpads of the pad (the Steam Deck's two: 0 the left, 1 the right), its right one's click as a joystick button (-1:
    // none), the finger each of the first two follows as the PC's mouse or wheel, whether each of them is pressed by its finger's
    // pressure (trackpadPressDown) and pressed at all (pressTrackpads), the left mouse button its click holds and the right one the
    // Deck's left trackpad's click holds, and the shell's mouse buttons the clicks hold (bit 1 left, 2 right)
    int touchpads = 0;
    int rightPadClickButton = -1;
    TrackpadFinger trackpadFingers[2];
    bool pressureDown[2] = {false, false};
    bool trackpadDown[2] = {false, false};
    bool touchpadClick = false;
    bool touchpadRightClick = false;
    int shellButtons = 0;
    std::vector<HostTouch> touches;
    // Each trackpad's glide after a flick (as SDL numbers them), and the haptics: the wheel's units and the pointer's pixels since
    // their last tick, and when the last pulse was
    Glide glides[2];
    float wheelTickUnits = 0;
    float pointerTickPixels = 0;
    Uint32 tickAt = 0;
    // The battery the PC was told of (LI_BATTERY_STATE_*, percentage; -1: nothing yet) and when it was last read
    int batteryState = -1;
    int batteryPercent = -1;
    std::chrono::steady_clock::time_point batteryReadAt{};
    // A DualSense on USB whose own sound card is there (usbAudioBehind): its voice coils play through that audio (VoiceCoilPads)
    bool voiceCoils = false;
};
std::vector<Pad> pads;

// The glass light follows the device's tilt (SdlController.setGlassTilt; shell-desktop GlassTilt.kt): while on, the Steam Deck's own
// controller keeps its accelerometer on and its newest reading (m/s², SDL's controller axes) waits for nativeGlassGravity. Only the
// built-in controller stands for the device: an external pad's tilt is not the screen's.
bool glassTilt = false;
bool glassGravityRead = false;
float glassGravity[3] = {0, 0, 0};

}  // namespace
/** [pad]'s sensor of LI_MOTION_TYPE_* [type] on while the host wants it, or (the accelerometer) while the glass follows the tilt. */
void applyMotion(Pad& pad, int type);
/** One pad's sensors of player [number] on, as the host wants them (ControllerHandler.refreshMotion); whether a gyroscope of his can play. */
bool settleMotion(short number);
/** The Steam Deck pad [pad]'s accelerometer on while the glass follows the tilt, else as the host wants it (applyMotion). */
void applyGlassTilt(Pad& pad);
namespace {
// The PC may send waveform haptics for a pad with voice coils (SdlController.setVoiceCoils: the DualSense USB setting)
bool voiceCoilsAllowed = true;

// ControllerHandler's numbering: each pad takes the lowest free number on its first input while multi-controller is on, else
// every pad is controller 0; the pads attached when the stream started count as present until one of them takes their number.
bool multiController = true;
uint16_t currentControllers = 0;
uint16_t initialControllers = 0;

void pushEvent(jint kind, SDL_JoystickID instance, jint first, jint second) {
    pendingEvents.insert(pendingEvents.end(), {kind, static_cast<jint>(instance), first, second});
}

// A PlayStation stream (PsConnection, Kotlin) takes the pads instead of moonlight-common-c: while [padSink] is set, the pads' state,
// arrivals, touchpad contacts and motion go to its methods (StreamConnection's controller calls), and nothing goes to the PC as a
// mouse or a battery report (a console has neither). Every caller runs inside a JNI call, on a Java thread.
JavaVM* padSinkVm = nullptr;
jobject padSink = nullptr;
jmethodID padSinkInput = nullptr;
jmethodID padSinkArrival = nullptr;
jmethodID padSinkTouch = nullptr;
jmethodID padSinkMotion = nullptr;

JNIEnv* padSinkEnv() {
    JNIEnv* env = nullptr;
    if (padSink == nullptr || padSinkVm == nullptr || padSinkVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return nullptr;
    return env;
}

void finishSinkCall(JNIEnv* env) {
    if (env->ExceptionCheck()) env->ExceptionClear();
}

int padInput(short number, uint16_t activeMask, int buttons, Uint8 leftTrigger, Uint8 rightTrigger, short leftX, short leftY,
             short rightX, short rightY) {
    if (padSink == nullptr) {
        // A connected or released controller sends a neutral packet: that is no use of it
        if ((buttons | leftTrigger | rightTrigger | leftX | leftY | rightX | rightY) != 0) inputUsed |= INPUT_CONTROLLER;
        return LiSendMultiControllerEvent(number, activeMask, buttons, leftTrigger, rightTrigger, leftX, leftY, rightX, rightY);
    }
    JNIEnv* env = padSinkEnv();
    if (env == nullptr) return -1;
    env->CallVoidMethod(padSink, padSinkInput, static_cast<jint>(number), static_cast<jint>(activeMask), static_cast<jint>(buttons),
        static_cast<jint>(leftTrigger), static_cast<jint>(rightTrigger), static_cast<jint>(leftX), static_cast<jint>(leftY),
        static_cast<jint>(rightX), static_cast<jint>(rightY));
    finishSinkCall(env);
    return 0;
}

int padArrival(uint8_t number, uint16_t activeMask, uint8_t type, uint32_t buttons, uint16_t capabilities) {
    if (padSink == nullptr) return LiSendControllerArrivalEvent(number, activeMask, type, buttons, capabilities);
    JNIEnv* env = padSinkEnv();
    if (env == nullptr) return -1;
    env->CallVoidMethod(padSink, padSinkArrival, static_cast<jint>(number), static_cast<jint>(activeMask), static_cast<jint>(type),
        static_cast<jint>(buttons), static_cast<jint>(capabilities));
    finishSinkCall(env);
    return 0;
}

void padTouch(uint8_t number, uint8_t kind, uint32_t finger, float x, float y, float pressure) {
    if (padSink == nullptr) { LiSendControllerTouchEvent(number, kind, finger, x, y, pressure); return; }
    JNIEnv* env = padSinkEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(padSink, padSinkTouch, static_cast<jint>(number), static_cast<jint>(kind), static_cast<jint>(finger), x, y, pressure);
    finishSinkCall(env);
}

void padMotion(uint8_t number, uint8_t type, float x, float y, float z) {
    if (padSink == nullptr) { LiSendControllerMotionEvent(number, type, x, y, z); return; }
    JNIEnv* env = padSinkEnv();
    if (env == nullptr) return;
    env->CallVoidMethod(padSink, padSinkMotion, static_cast<jint>(number), static_cast<jint>(type), x, y, z);
    finishSinkCall(env);
}

// The stream's on-screen controls (Android: ControllerHandler's defaultContext, reportOscState): player 1's state from the stream
// window's touch overlay (VirtualController). [oscOn] while they show: player 1 is then in the active mask, and the pads that are
// player 1 are sent fused with [oscState] (sendControllerInputPacket fuses every context with the same number).
bool oscOn = false;
ControllerState oscState{};
SelectKey oscSelect{};
// They are on in the settings of the running stream, and only while no pad is there (GeranosPresence)
bool oscWanted = false;
bool oscOnlyWithoutPads = false;

int attachedCount();

/** ControllerHandler.touchControlsPlay: the on-screen controls play, or will as soon as the pad that left stays away. */
bool onScreenControlsPlay() { return oscOn || (oscWanted && (!oscOnlyWithoutPads || attachedCount() == 0)); }

/** ControllerHandler.getActiveControllerMask: only player 1 with multi-controller off; player 1 while the on-screen controls play. */
uint16_t activeControllerMask() {
    return multiController ? static_cast<uint16_t>(currentControllers | initialControllers | (onScreenControlsPlay() ? 1 : 0)) : 1;
}

/**
 * ControllerHandler.keepPlayerOne: where the on-screen controls [played] and give way to a pad without a number yet, player 1 is kept for
 * it, else the PC would lose him until the pad's first input.
 */
void keepPlayerOne(bool played) {
    if (!played || onScreenControlsPlay() || (currentControllers & 1) != 0) return;
    const auto numbered = std::count_if(pads.begin(), pads.end(), [](const Pad& pad) { return pad.assigned; });
    if (numbered < attachedCount()) initialControllers |= 1;
}

// What the PC has for each player, a bit each (ControllerHandler's knownPlayers, nintendoPads, playStationPads). It makes a player's pad once,
// with his first packet or arrival, and keeps it until he leaves, whoever plays him meanwhile: [knownPlayers] have one, [nintendoPlayers] one
// made for a Nintendo pad. [playStationHosts] have a PlayStation one: the PC asked for their motion, as a host does for the DualShock 4 and the
// DualSense it made; it does so for a Switch Pro pad too, which has no touchpad, so Nintendo players are left out.
uint16_t knownPlayers = 0;
uint16_t nintendoPlayers = 0;
uint16_t playStationHosts = 0;

// The motion the host wants of each player. It asks once, as it makes his pad, so whichever pad takes his number gets it (gyroPlayers, accelPlayers)
int gyroRates[MAX_GAMEPADS] = {};
int accelRates[MAX_GAMEPADS] = {};

// The tests' sink stands for a PC, not for a console
bool sinkIsPc = false;
bool playsPc() { return padSink == nullptr || sinkIsPc; }

bool playStationHost(short number) { return (playStationHosts & (1 << number)) != 0; }

/** The PC heard of player [number]'s pad of LI_CTYPE_* [type]; for a player it knows it keeps the pad it has. */
void playerAnnounced(short number, uint8_t type) {
    const uint16_t bit = static_cast<uint16_t>(1 << number);
    if ((knownPlayers & bit) != 0) return;
    knownPlayers |= bit;
    if (type != LI_CTYPE_NINTENDO) return;
    // A resumed session's PC may have asked for the motion of the pad it kept before this
    nintendoPlayers |= bit;
    playStationHosts &= static_cast<uint16_t>(~bit);
}

/** The PC wants player [number]'s motion. */
void motionAsked(short number) { playStationHosts |= static_cast<uint16_t>((1 << number) & ~nintendoPlayers); }

/** A packet of player [number] tells the PC that only the players of [activeMask] are there. A console's motion requests outlive the absence. */
void keepPlayers(short number, uint16_t activeMask) {
    knownPlayers = static_cast<uint16_t>((knownPlayers | (1 << number)) & activeMask);
    nintendoPlayers &= activeMask;
    playStationHosts &= activeMask;
    if (!playsPc()) return;
    for (int i = 0; i < MAX_GAMEPADS; ++i) if ((activeMask & (1 << i)) == 0) gyroRates[i] = accelRates[i] = 0;
}

/** No host has a pad or wants motion: a stream ends, or the next one begins to connect. Not as it takes the pads: a host may have asked by then. */
void forgetPlayers() {
    keepPlayers(0, 0);
    std::fill_n(gyroRates, MAX_GAMEPADS, 0);
    std::fill_n(accelRates, MAX_GAMEPADS, 0);
}

/**
 * The [buttons] of a source that is no PlayStation pad itself for the PC's controller (ControllerHandler.hostButtons): on a PlayStation one
 * ([playStation]) Select is the touchpad's press; with L1 it is Create until it is let go, and L1 is kept from the PC until its own release.
 */
int selectToHost(SelectKey& key, int buttons, bool playStation) {
    if ((buttons & BACK_FLAG) == 0) key.down = key.touchpad = key.create = false;
    else if (!key.down) {
        key.down = true;
        key.touchpad = playStation;
    }
    if (key.touchpad && buttons == (BACK_FLAG | LB_FLAG)) key.create = key.bumperKept = true;
    if ((buttons & LB_FLAG) == 0) key.bumperKept = false;
    if (key.bumperKept) buttons &= ~static_cast<int>(LB_FLAG);
    if (key.touchpad && !key.create) buttons = (buttons & ~static_cast<int>(BACK_FLAG)) | TOUCHPAD_FLAG;
    return buttons;
}

/** ControllerHandler.maxByMagnitude: of two axis values, the one further from rest. */
template <typename T> T maxByMagnitude(T a, T b) { return std::abs(int(a)) >= std::abs(int(b)) ? a : b; }

/** Two sources of one player (ControllerHandler.sendPlayerState): the buttons of both, of each axis and trigger the one further from rest. */
ControllerState fuse(const ControllerState& a, const ControllerState& b) {
    return {a.buttons | b.buttons, std::max(a.leftTrigger, b.leftTrigger), std::max(a.rightTrigger, b.rightTrigger),
        maxByMagnitude(a.leftX, b.leftX), maxByMagnitude(a.leftY, b.leftY), maxByMagnitude(a.rightX, b.rightX), maxByMagnitude(a.rightY, b.rightY)};
}

/** [state] of controller [number] as the PC gets it: player 1's with the on-screen controls', unless the stream menu or another window has the input. */
ControllerState withOnScreenControls(short number, const ControllerState& state) {
    return !oscOn || number != 0 || oscHeld ? state : fuse(state, oscState);
}

/** All that the pads of player [number] hold as the PC was last to hear of each ([Pad.previous]); one that is the mouse holds nothing. */
ControllerState heldByPads(short number) {
    ControllerState held{};
    for (const Pad& pad : pads) if (pad.announced && pad.previousValid && pad.number == number) held = fuse(held, pad.previous);
    return held;
}

/** ControllerHandler.getAttachedControllerMask: a bit for each of [count] pads, from player 1. */
uint16_t attachedControllerMask(int count) {
    uint16_t mask = 0;
    for (int i = 0; i < std::min<int>(count, MAX_GAMEPADS); ++i) mask |= static_cast<uint16_t>(1 << i);
    return mask;
}

/** ControllerHandler.assignControllerNumberIfNeeded: the lowest free number (all 16 taken: 0 without a reservation). */
void assignControllerNumber(Pad& pad) {
    if (pad.assigned) return;
    pad.number = 0;
    if (multiController) {
        for (short i = 0; i < MAX_GAMEPADS; ++i) {
            if ((currentControllers & (1 << i)) == 0) {
                currentControllers |= static_cast<uint16_t>(1 << i);
                initialControllers &= static_cast<uint16_t>(~(1 << i));
                pad.number = i;
                pad.reserved = true;
                break;
            }
        }
    }
    pad.assigned = true;
}

/** ControllerHandler.releaseControllerNumber's reservation part: the number is free again (the caller sends the pad's rest). */
void releaseControllerNumber(Pad& pad) {
    if (pad.reserved) currentControllers &= static_cast<uint16_t>(~(1 << pad.number));
    pad.reserved = false;
}

/** A stream starts or ends: no pad has a number yet, and those attached now are present for the PC from the start. */
void resetNumbering(bool multi, int attached) {
    multiController = multi;
    currentControllers = 0;
    initialControllers = attachedControllerMask(attached);
    for (Pad& pad : pads) {
        pad.assigned = pad.reserved = pad.announced = pad.previousValid = false;
        pad.number = 0;
        pad.lastArrivalResult = 0;
    }
}

SDL_JoystickID instanceOf(SDL_GameController* controller) {
    return SDL_JoystickInstanceID(SDL_GameControllerGetJoystick(controller));
}

void learnTrackpads(Pad& pad);
void closeController(SDL_JoystickID which);

// Steam started DELOS with Steam Input on for the Deck's own controller (it is on Steam's ignore list, allowRealSteamDeck): the
// virtual pad then carries the player's layout. Without it (DELOS started outside Steam, or Steam Input off for it) a virtual pad
// may exist and stay silent, so the real pad is read alone.
bool steamInputHandlesDeck = false;

// A diagnostic switch: DELOS_STEAM_DECK_FORCE_REAL=1 reads the real Deck alone, whatever the Steam Input layout does.
bool forceRealSteamDeck() {
    static const char* const value = std::getenv("DELOS_STEAM_DECK_FORCE_REAL");
    return value != nullptr && value[0] != '\0' && std::strcmp(value, "0") != 0;
}

// One SDL joystick as controller selection sees it ([hidraw]: SDL's Deck driver opened the physical pad).
struct JoystickInfo {
    Uint16 vendor;
    Uint16 product;
    bool gameController;
    bool hidraw;
};

bool isSteamDeckDevice(const JoystickInfo& device) {
    return device.vendor == STEAM_DECK_VENDOR && device.product == STEAM_DECK_PRODUCT;
}

bool isVirtualSteamDeck(const JoystickInfo& device) {
    return device.vendor == STEAM_DECK_VENDOR
        && (device.product == STEAM_DECK_PRODUCT || device.product == STEAM_VIRTUAL_PRODUCT) && !device.hidraw;
}

bool isPhysicalSteamDeck(const JoystickInfo& device) {
    return isSteamDeckDevice(device) && device.hidraw;
}

// What openControllers does with an SDL joystick: nothing, a pad of its own, or the sticks and buttons of the real Deck (Pad.steamCopy)
enum ControllerRole { ROLE_SKIP = 0, ROLE_PAD = 1, ROLE_STEAM_COPY = 2 };

/**
 * The role of each SDL joystick. The Deck is one player: beside the real Deck, Steam Input's virtual copy of it is its sticks and
 * buttons with [steamInput], else it is skipped. SDL names the copy by the Deck's ids; one under Steam's own ids counts only when no
 * other has the Deck's, and any further virtual pad belongs to another controller. Everything else is a pad of its own.
 */
std::vector<ControllerRole> controllerRoles(const std::vector<JoystickInfo>& devices, bool steamInput) {
    bool physical = false;
    int copy = -1;
    for (size_t i = 0; i < devices.size(); ++i) {
        const JoystickInfo& device = devices[i];
        if (!device.gameController) continue;
        physical = physical || isPhysicalSteamDeck(device);
        if (isVirtualSteamDeck(device) && (copy < 0 || (isSteamDeckDevice(device) && !isSteamDeckDevice(devices[copy])))) copy = static_cast<int>(i);
    }
    std::vector<ControllerRole> roles(devices.size(), ROLE_SKIP);
    for (size_t i = 0; i < devices.size(); ++i) {
        if (!devices[i].gameController) continue;
        if (physical && static_cast<int>(i) == copy) roles[i] = steamInput ? ROLE_STEAM_COPY : ROLE_SKIP;
        else roles[i] = ROLE_PAD;
    }
    return roles;
}

/**
 * A game Steam launches (Game Mode, or a Steam shortcut on the desktop) gets SDL_GAMECONTROLLER_IGNORE_DEVICES with the Deck's own
 * controller in it, so SDL sees only Steam Input's virtual copy, which has no back buttons (L4, R4, L5, R5). DELOS's shortcuts need
 * them: the Deck is taken off the list so SDL's Deck driver opens the real pad, and openControllers joins the virtual copy to it.
 */
void allowRealSteamDeck() {
    const char* list = SDL_GetHint(SDL_HINT_GAMECONTROLLER_IGNORE_DEVICES);
    if (list == nullptr) return;
    std::string kept;
    const char* entry = list;
    while (*entry != '\0') {
        const char* end = std::strchr(entry, ',');
        const std::string item(entry, end != nullptr ? end - entry : std::strlen(entry));
        unsigned vendor = 0, product = 0;
        const bool deck = std::sscanf(item.c_str(), "%x/%x", &vendor, &product) == 2
            && vendor == STEAM_DECK_VENDOR && product == STEAM_DECK_PRODUCT;
        if (deck) steamInputHandlesDeck = true;
        if (!deck && !item.empty()) {
            if (!kept.empty()) kept += ',';
            kept += item;
        }
        if (end == nullptr) break;
        entry = end + 1;
    }
    SDL_SetHintWithPriority(SDL_HINT_GAMECONTROLLER_IGNORE_DEVICES, kept.c_str(), SDL_HINT_OVERRIDE);
}

// A DualSense or DualSense Edge (DualSenseController's ids)
bool isDualSense(Uint16 vendor, Uint16 product) { return vendor == 0x054c && (product == 0x0ce6 || product == 0x0df2); }

// A Razer Kishi V3 Pro XL (RazerHaptics.hasSensa: 1532:0729, 1532:0728 behind an Apple host)
bool isKishiXl(Uint16 vendor, Uint16 product) { return vendor == 0x1532 && (product == 0x0729 || product == 0x0728); }

// "0003:054C:0CE6.0007", a HID device's sysfs name: its bus (3 USB, 5 Bluetooth)
bool hidDeviceBus(const std::string& name, unsigned& bus) {
    unsigned vendor = 0, product = 0, id = 0;
    return name.size() == 19 && std::sscanf(name.c_str(), "%4x:%4x:%4x.%4x", &bus, &vendor, &product, &id) == 4;
}

/**
 * Whether the pad at the device node [node] (SDL_JoystickPath: /dev/hidrawN through HIDAPI, /dev/input/eventN through evdev) is on USB
 * with a sound card on the same USB device: a wired DualSense whose four-channel audio carries its voice coils (Android: a
 * DualSenseController with DualSenseHaptics.device). [sysRoot] is /sys; the tests give a tree of their own.
 */
bool usbAudioBehind(const char* node, const std::string& sysRoot) {
    namespace fs = std::filesystem;
    if (node == nullptr) return false;
    const std::string base = fs::path(node).filename().string();
    fs::path link;
    if (base.rfind("hidraw", 0) == 0) link = fs::path(sysRoot) / "class" / "hidraw" / base / "device";
    else if (base.rfind("event", 0) == 0) link = fs::path(sysRoot) / "class" / "input" / base / "device";
    else return false;
    std::error_code error;
    const fs::path root = fs::canonical(sysRoot, error);
    if (error) return false;
    fs::path dir = fs::canonical(link, error);
    if (error) return false;
    const auto inside = [&root](const fs::path& path) { return path.native().size() > root.native().size() && path != path.parent_path(); };
    // The HID device the node belongs to: on USB, or the pad is not wired
    for (;; dir = dir.parent_path()) {
        if (!inside(dir)) return false;
        unsigned bus = 0;
        if (hidDeviceBus(dir.filename().string(), bus)) {
            if (bus != 0x03) return false;
            break;
        }
    }
    // The USB device above it (it has idVendor); one of its interfaces with a sound card is the pad's own audio
    for (dir = dir.parent_path(); inside(dir); dir = dir.parent_path()) {
        if (!fs::exists(dir / "idVendor", error)) continue;
        for (fs::directory_iterator it(dir, error), end; !error && it != end; it.increment(error)) {
            if (fs::exists(it->path() / "sound", error)) return true;
        }
        return false;
    }
    return false;
}

/** The controller whose sticks, triggers and buttons are [pad]'s: Steam Input's copy of the Steam Deck while it has one, else its own. */
SDL_GameController* inputOf(const Pad& pad) {
    return pad.steamCopy != nullptr ? pad.steamCopy : pad.controller;
}

bool isPaddle(int button) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    return button >= SDL_CONTROLLER_BUTTON_PADDLE1 && button <= SDL_CONTROLLER_BUTTON_PADDLE4;
#else
    return false;
#endif
}

/**
 * [pad]'s sticks and buttons come from [copy] (SDL instance [instance]) from now on, or from the pad itself (null). A button held on
 * the controller read until now is let go for the shell, as its release will not be heard.
 */
void setSteamCopy(Pad& pad, SDL_GameController* copy, SDL_JoystickID instance) {
    SDL_GameController* before = inputOf(pad);
    for (int button = 0; button < SDL_CONTROLLER_BUTTON_MAX; ++button) {
        if (!isPaddle(button) && SDL_GameControllerGetButton(before, static_cast<SDL_GameControllerButton>(button)) != 0)
            pushEvent(EVENT_BUTTON, pad.instance, button, 0);
    }
    if (pad.steamCopy != nullptr) SDL_GameControllerClose(pad.steamCopy);
    pad.steamCopy = copy;
    pad.steamCopyInstance = copy != nullptr ? instance : -1;
    std::fprintf(stderr, "[DELOS input] Steam Deck sticks and buttons from %s\n", copy != nullptr ? "Steam Input" : "the controller itself");
}

// Not -1: that is the instance sdl2-compat gives an event it can match to no open controller, and such an event is passed on.
constexpr SDL_JoystickID NO_OWNER = -2;

/**
 * The pad (its SDL instance) a button event of [which] belongs to, or NO_OWNER for none: Steam Input's copy speaks for the Steam Deck, whose
 * own report then counts for the back buttons only.
 */
SDL_JoystickID buttonOwner(const std::vector<Pad>& from, SDL_JoystickID which, int button) {
    for (const Pad& pad : from) {
        if (pad.steamCopyInstance < 0) continue;
        if (pad.steamCopyInstance == which) return isPaddle(button) ? NO_OWNER : pad.instance;
        if (pad.instance == which) return isPaddle(button) ? which : NO_OWNER;
    }
    return which;
}

void openControllers() {
    const int count = SDL_NumJoysticks();
    std::vector<JoystickInfo> devices;
    devices.reserve(static_cast<size_t>(std::max(count, 0)));
    for (int i = 0; i < count; ++i) {
        const char* path = SDL_JoystickPathForIndex(i);
        devices.push_back({SDL_JoystickGetDeviceVendor(i), SDL_JoystickGetDeviceProduct(i), SDL_IsGameController(i) == SDL_TRUE,
            path != nullptr && std::strncmp(path, "/dev/hidraw", 11) == 0});
    }
    const std::vector<ControllerRole> roles = controllerRoles(devices, steamInputHandlesDeck && !forceRealSteamDeck());
    // A virtual Deck opened as a pad before the real one arrived goes now; one pad, one player
    std::vector<SDL_JoystickID> closing;
    for (const Pad& pad : pads) {
        for (int i = 0; i < count; ++i) {
            if (SDL_JoystickGetDeviceInstanceID(i) == pad.instance) {
                if (roles[static_cast<size_t>(i)] != ROLE_PAD) closing.push_back(pad.instance);
                break;
            }
        }
    }
    for (SDL_JoystickID which : closing) closeController(which);
    const bool touchPlayed = onScreenControlsPlay();
    for (int i = 0; i < count; ++i) {
        if (roles[static_cast<size_t>(i)] != ROLE_PAD) continue;
        const SDL_JoystickID instance = SDL_JoystickGetDeviceInstanceID(i);
        const bool alreadyOpen = std::any_of(pads.begin(), pads.end(), [instance](const Pad& pad) {
            return SDL_GameControllerGetAttached(pad.controller) && pad.instance == instance;
        });
        if (!alreadyOpen) {
            if (SDL_GameController* controller = SDL_GameControllerOpen(i)) {
                Pad pad;
                pad.controller = controller;
                pad.instance = instance;
                pad.steamDeck = SDL_GameControllerGetVendor(controller) == STEAM_DECK_VENDOR
                    && SDL_GameControllerGetProduct(controller) == STEAM_DECK_PRODUCT;
                pad.hasGuide = SDL_GameControllerHasButton(controller, SDL_CONTROLLER_BUTTON_GUIDE) == SDL_TRUE;
                pad.voiceCoils = isDualSense(SDL_GameControllerGetVendor(controller), SDL_GameControllerGetProduct(controller))
                    && usbAudioBehind(SDL_JoystickPath(SDL_GameControllerGetJoystick(controller)), "/sys");
                learnTrackpads(pad);
                pads.push_back(pad);
                if (pad.steamDeck && glassTilt) applyGlassTilt(pads.back());
                pushEvent(EVENT_ADDED, instance, SDL_GameControllerGetVendor(controller), SDL_GameControllerGetProduct(controller));
            }
        }
    }
    keepPlayerOne(touchPlayed);
    for (int i = 0; i < count; ++i) {
        if (roles[static_cast<size_t>(i)] != ROLE_STEAM_COPY) continue;
        const SDL_JoystickID instance = SDL_JoystickGetDeviceInstanceID(i);
        const auto deck = std::find_if(pads.begin(), pads.end(), [](const Pad& pad) { return pad.steamDeck; });
        if (deck == pads.end() || deck->steamCopyInstance == instance) continue;
        if (SDL_GameController* copy = SDL_GameControllerOpen(i)) setSteamCopy(*deck, copy, instance);
    }
}

int attachedCount() {
    return static_cast<int>(std::count_if(pads.begin(), pads.end(), [](const Pad& pad) {
        return SDL_GameControllerGetAttached(pad.controller) == SDL_TRUE;
    }));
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
        case SDL_CONTROLLER_BUTTON_TOUCHPAD: return TOUCHPAD_FLAG;
#endif
        default: return 0;
    }
}

Uint8 normalizeTrigger(int value) {
    const int positive = std::max(0, value);
    return static_cast<Uint8>(std::clamp((positive * 255 + 16383) / 32767, 0, 255));
}

short normalizeStick(int value, bool invert = false) {
    if (invert) value = -value;
    return static_cast<short>(std::clamp(value, -32767, 32767));
}

/**
 * ControllerHandler.handleDeadZone on a stick's ([x], [y]): within the dead zone's radius the stick is at rest, outside it the value
 * is not rescaled (the PC applies its own dead zone); without a dead zone a 1 % one still centres it.
 */
void applyDeadzone(short& x, short& y) {
    const double magnitude = std::hypot(x / 32767.0, y / 32767.0);
    if (magnitude <= (stickDeadzone > 0 ? stickDeadzone : 0.01)) x = y = 0;
}

int mapButtonState(Uint8 button, bool isDown) {
    return isDown ? static_cast<int>(buttonFlag(button)) : 0;
}

/**
 * PadArrival.type: by vendor, a PlayStation name under another vendor id, else SDL's controller list as
 * MoonBridge.guessControllerType (simplejni.c) maps it; the Steam Deck (28de:1205) is LI_CTYPE_STEAM.
 */
uint8_t arrivalType(Uint16 vendor, Uint16 product, const char* name) {
    switch (vendor) {
        case 0x045e: return LI_CTYPE_XBOX; // Microsoft
        case 0x054c: return LI_CTYPE_PS; // Sony
        case 0x057e: return LI_CTYPE_NINTENDO; // Nintendo
        default: break;
    }
    if (name != nullptr && (std::strstr(name, "DualSense") != nullptr || std::strstr(name, "DualShock") != nullptr ||
                            std::strstr(name, "DUALSHOCK") != nullptr)) return LI_CTYPE_PS;
    switch (GuessControllerType(vendor, product)) {
        case k_eControllerType_XBox360Controller:
        case k_eControllerType_XBoxOneController:
        case k_eControllerType_XBoxEliteController:
            return LI_CTYPE_XBOX;
        case k_eControllerType_PS3Controller:
        case k_eControllerType_PS4Controller:
        case k_eControllerType_PS5Controller:
        case k_eControllerType_PS5EdgeController:
            return LI_CTYPE_PS;
        case k_eControllerType_WiiController:
        case k_eControllerType_SwitchProController:
        case k_eControllerType_SwitchJoyConLeft:
        case k_eControllerType_SwitchJoyConRight:
        case k_eControllerType_SwitchJoyConPair:
        case k_eControllerType_SwitchInputOnlyController:
        case k_eControllerType_Switch2ProController:
        case k_eControllerType_Switch2InputOnlyController:
            return LI_CTYPE_NINTENDO;
        case k_eControllerType_SteamController:
        case k_eControllerType_SteamControllerV2:
        case k_eControllerType_SteamControllerNeptune:
        case k_eControllerType_SteamControllerTriton:
        case k_eControllerType_HoriSteamController:
        case k_eControllerType_UnknownSteamController:
            return LI_CTYPE_STEAM;
        default:
            return LI_CTYPE_UNKNOWN;
    }
}

/** What a pad's arrival announces besides its buttons (PadArrival): the type the PC is told, its own motion and its touchpad. */
struct Arrival {
    uint8_t type;
    bool motion;
    bool touchpad;
};

/**
 * PadArrival for a pad of [type] with motion sensors ([hasMotion]) and a touchpad ([hasTouchpad]): its own motion only for a
 * PlayStation pad, or for any other with "Gyroscope on other gamepads" (then it is announced as LI_CTYPE_UNKNOWN); the touchpad only
 * for a PlayStation pad, as Android announces only a SOURCE_TOUCHPAD (DualShock 4, DualSense), never the Steam Deck's trackpads.
 */
Arrival arrivalFor(uint8_t type, bool hasMotion, bool hasTouchpad) {
    const bool motion = hasMotion && gamepadMotion && (type == LI_CTYPE_PS || otherPadMotion);
    return {static_cast<uint8_t>(type != LI_CTYPE_PS && motion ? LI_CTYPE_UNKNOWN : type), motion, hasTouchpad && type == LI_CTYPE_PS};
}

/**
 * The touchpad facts of a newly opened [pad]: how many SDL reports, whether the PC is told of it (PadArrival: a PlayStation pad's)
 * and, on SDL 3's Valve pads with two trackpads, which joystick button is the right trackpad's click.
 */
void learnTrackpads(Pad& pad) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    pad.touchpads = SDL_GameControllerGetNumTouchpads(pad.controller);
#endif
    SDL_GameController* controller = pad.controller;
    const Uint16 vendor = SDL_GameControllerGetVendor(controller);
    const uint8_t type = arrivalType(vendor, SDL_GameControllerGetProduct(controller), SDL_GameControllerName(controller));
    pad.playStation = type == LI_CTYPE_PS;
    pad.touchpadAnnounced = arrivalFor(type, false, pad.touchpads > 0).touchpad;
    pad.rightPadClickButton = vendor == STEAM_DECK_VENDOR && pad.touchpads >= 2
        && SDL_JoystickNumButtons(SDL_GameControllerGetJoystick(controller)) > VALVE_RIGHT_PAD_CLICK_BUTTON ? VALVE_RIGHT_PAD_CLICK_BUTTON : -1;
}

/**
 * What touchpad [touchpad] of a pad with [touchpads] does (ControllerHandler.tryHandleTouchpadEvent): on a console ([console]) every
 * pad's touchpad is the DualSense touchpad (Android sends any pad's touchpad to PsConnection); on a PC a touchpad it was told of
 * ([hostTouchpad], a PlayStation pad's) sends touch contacts unless "Touchpad as mouse" is on; else the touchpad is the PC's mouse,
 * and on a pad with two (the Steam Deck) as in Steam's desktop layout the right one is the mouse and the left one the wheel.
 */
TrackpadUse trackpadUse(int touchpads, int touchpad, bool console, bool hostTouchpad) {
    if (touchpad < 0 || touchpad >= std::min(touchpads, 2)) return TRACKPAD_UNUSED;
    if (console) return TRACKPAD_TOUCHES;
    if (hostTouchpad && !touchpadAsMouse) return touchpad == 0 ? TRACKPAD_TOUCHES : TRACKPAD_UNUSED;
    if (touchpads >= 2) return touchpad == 1 ? TRACKPAD_MOUSE : TRACKPAD_SCROLL;
    return TRACKPAD_MOUSE;
}

/** A finger's contact on the one touchpad the PC or the console knows: a pad's two trackpads are its left and right halves. */
struct TouchContact {
    uint32_t finger;
    float x;
};

/** [finger] at [x] (0..1) on touchpad [touchpad] of a pad with [touchpads] as a [TouchContact]; each trackpad's fingers keep their own ids. */
TouchContact touchContact(int touchpads, int touchpad, int finger, float x) {
    if (touchpads < 2) return {static_cast<uint32_t>(finger), x};
    return {static_cast<uint32_t>(touchpad * 8 + finger), (touchpad + x) / 2};
}

/**
 * A full stroke across a trackpad of [use] on a pad with [touchpads], sideways ([unitsX]) and down ([unitsY]): the mouse's pixels
 * (half up and down on a pad's one wide touchpad, the same on the Deck's square ones), or the wheel's 120ths of a notch, scrolling
 * naturally as on a touch screen: the content follows the finger, so a finger going up scrolls down and going right scrolls left.
 */
void trackpadUnits(int touchpads, TrackpadUse use, float& unitsX, float& unitsY) {
    if (use == TRACKPAD_SCROLL) {
        unitsX = -TRACKPAD_SCROLL_UNITS;
        unitsY = TRACKPAD_SCROLL_UNITS;
    } else {
        unitsX = TOUCHPAD_MOUSE_PIXELS;
        unitsY = touchpads >= 2 ? TOUCHPAD_MOUSE_PIXELS : TOUCHPAD_MOUSE_PIXELS / 2;
    }
}

float smoothstep(float from, float to, float value) {
    const float t = std::clamp((value - from) / (to - from), 0.0f, 1.0f);
    return t * t * (3 - 2 * t);
}

/**
 * Touchpad as mouse: the first finger down on a trackpad ([down], a press; [up], a lift; else a move) is followed at SDL's [time] (ms).
 * Its position (0..1) [x], [y] is smoothed over TRACKPAD_SMOOTHING_MS and its speed over TRACKPAD_SPEED_MS; a finger slower than
 * TRACKPAD_REST_SPEED moves nothing (the trackpad's jitter), up to twice that it fades in. The smoothed movement goes out as whole
 * units, [unitsX] and [unitsY] for a stroke across the pad, times the [acceleration] at the finger's speed, the rest kept for the next
 * move. A touch never clicks: only a press of the trackpad does (TrackpadPress). True when ([outX], [outY]) is a movement to send.
 */
bool followFinger(TrackpadFinger& tracked, bool down, bool up, int finger, float x, float y, Uint32 time, float unitsX, float unitsY,
                  const Acceleration& acceleration, short& outX, short& outY) {
    if (down) {
        if (tracked.finger < 0) {
            tracked = TrackpadFinger{};
            tracked.finger = finger;
            tracked.x = x;
            tracked.y = y;
            tracked.at = time;
        }
        return false;
    }
    if (finger != tracked.finger) return false;
    if (up) {
        tracked.finger = -1;
        return false;
    }
    const float seconds = std::max<Uint32>(time - tracked.at, 1) / 1000.0f;
    tracked.at = time;
    const float follow = 1 - std::exp(-seconds * 1000 / TRACKPAD_SMOOTHING_MS);
    const float dx = (x - tracked.x) * follow;
    const float dy = (y - tracked.y) * follow;
    tracked.x += dx;
    tracked.y += dy;
    const float settle = 1 - std::exp(-seconds * 1000 / TRACKPAD_SPEED_MS);
    tracked.speed += (std::hypot(dx, dy) / seconds - tracked.speed) * settle;
    tracked.vx += (dx / seconds - tracked.vx) * settle;
    tracked.vy += (dy / seconds - tracked.vy) * settle;
    const float fade = smoothstep(TRACKPAD_REST_SPEED, 2 * TRACKPAD_REST_SPEED, tracked.speed);
    tracked.gain = acceleration.slowGain
        + (acceleration.fastGain - acceleration.slowGain) * smoothstep(TRACKPAD_SLOW_SPEED, TRACKPAD_FAST_SPEED, tracked.speed);
    const float gain = tracked.gain;
    tracked.restX += dx * unitsX * gain * fade;
    tracked.restY += dy * unitsY * gain * fade;
    outX = static_cast<short>(tracked.restX);
    outY = static_cast<short>(tracked.restY);
    tracked.restX -= outX;
    tracked.restY -= outY;
    return outX != 0 || outY != 0;
}

/**
 * The lift of [tracked] at [time]: a flick faster than [friction]'s start sets [glide] going at the finger's last speed ([unitsX],
 * [unitsY] a stroke, times its last gain). True when it glides.
 */
bool startGlide(Glide& glide, const TrackpadFinger& tracked, const GlideFriction& friction, float unitsX, float unitsY, Uint32 time) {
    if (tracked.speed < friction.start) return false;
    glide = Glide{true, friction, tracked.vx * unitsX * tracked.gain, tracked.vy * unitsY * tracked.gain, tracked.restX, tracked.restY, time};
    return true;
}

/**
 * The wheel's flywheel [glide] and its finger: [down] at [time] it takes hold (a spinning wheel keeps spinning), and each move sets
 * the speed it eases towards: the finger's smoothed speed ([unitsX], [unitsY] a stroke, times the acceleration's gain, faded in above
 * TRACKPAD_REST_SPEED as the mouse is) along its main axis only, so a swipe down never scrolls sideways too. [up] it lets go: a flick
 * hands it the finger's speed at once (the spin follows the release speed), and it glides on with WHEEL_GLIDE's friction; a wheel
 * slower than its stop speed stops there.
 */
void driveFlywheel(Glide& glide, const TrackpadFinger& tracked, bool down, bool up, float unitsX, float unitsY, Uint32 time) {
    if (down && !glide.on) glide = Glide{true, WHEEL_GLIDE, 0, 0, 0, 0, time};
    if (!glide.on) return;
    const float fade = smoothstep(TRACKPAD_REST_SPEED, 2 * TRACKPAD_REST_SPEED, tracked.speed);
    float fingerX = tracked.vx * unitsX * tracked.gain * fade;
    float fingerY = tracked.vy * unitsY * tracked.gain * fade;
    if (std::abs(fingerY) >= std::abs(fingerX)) fingerX = 0;
    else fingerY = 0;
    glide.held = !up && tracked.finger >= 0;
    if (glide.held) {
        glide.tx = fingerX;
        glide.ty = fingerY;
        return;
    }
    if (tracked.speed >= glide.friction.start && std::hypot(fingerX, fingerY) > std::hypot(glide.vx, glide.vy)) {
        glide.vx = fingerX;
        glide.vy = fingerY;
    }
    glide.tx = glide.ty = 0;
    if (std::hypot(glide.vx, glide.vy) < glide.friction.stop) glide.on = false;
}

/**
 * The [glide] at SDL's [time] (ms): the whole units it went since its last step ([outX], [outY]). Its speed eases towards its target
 * over WHEEL_FLYWHEEL_MS while held, else fades over its friction's time and stops below its stop speed. True when there is
 * something to send.
 */
bool glideStep(Glide& glide, Uint32 time, short& outX, short& outY) {
    outX = outY = 0;
    if (!glide.on || static_cast<Sint32>(time - glide.at) <= 0) return false;
    const float easeMs = glide.held ? WHEEL_FLYWHEEL_MS : glide.friction.fadeMs;
    const float seconds = static_cast<float>(time - glide.at) / 1000;
    const float ease = std::exp(-seconds * 1000 / easeMs);
    glide.at = time;
    // The distance a speed easing exponentially towards its target covers in the step
    glide.restX += glide.tx * seconds + (glide.vx - glide.tx) * easeMs / 1000 * (1 - ease);
    glide.restY += glide.ty * seconds + (glide.vy - glide.ty) * easeMs / 1000 * (1 - ease);
    glide.vx = glide.tx + (glide.vx - glide.tx) * ease;
    glide.vy = glide.ty + (glide.vy - glide.ty) * ease;
    if (!glide.held && std::hypot(glide.vx, glide.vy) < glide.friction.stop) glide.on = false;
    outX = static_cast<short>(glide.restX);
    outY = static_cast<short>(glide.restY);
    glide.restX -= outX;
    glide.restY -= outY;
    return outX != 0 || outY != 0;
}

/**
 * One report of a finger on a trackpad that is the mouse ([mouse]) or the wheel: the followed finger ([tracked], followFinger) and the
 * trackpad's [glide]. Any touch of the mouse's trackpad stops its trackball, and the followed finger's lift sets it rolling after a
 * flick; the wheel turns only by its flywheel, which the followed finger drives. True when ([outX], [outY]) moves the pointer.
 */
bool trackpadReport(TrackpadFinger& tracked, Glide& glide, bool mouse, bool down, bool up, int finger, float x, float y, Uint32 time,
                    float unitsX, float unitsY, short& outX, short& outY) {
    const bool followed = down ? tracked.finger < 0 : finger == tracked.finger;
    if (down && mouse) glide.on = false;
    const bool moved = followFinger(tracked, down, up, finger, x, y, time, unitsX, unitsY,
        mouse ? MOUSE_ACCELERATION : WHEEL_ACCELERATION, outX, outY);
    if (!followed) return false;
    if (!mouse) {
        driveFlywheel(glide, tracked, down, up, unitsX, unitsY, time);
        return false;
    }
    if (up) startGlide(glide, tracked, TRACKBALL_GLIDE, unitsX, unitsY, time);
    return moved;
}

/** Whether a trackpad's press, [down] until now, is down at its finger's [pressure] (0..1; 0 without a finger), TRACKPAD_*_PRESSURE. */
bool trackpadPressDown(bool down, float pressure) {
    return pressure >= (down ? TRACKPAD_RELEASE_PRESSURE : TRACKPAD_PRESS_PRESSURE);
}

// replayTrackpad's result: the units sent until the lift (their path, the sum of every unit either way, and where they ended: x, y),
// the presses, and what the glide sent after the lift (the wheel's spin, the mouse's trackball): its units (x, y) and how long it ran
using TrackpadReplay = std::array<jint, 7>;

/**
 * One recorded touch of trackpad [touchpad] of a pad with [touchpads] through the trackpad filter as that trackpad's use on a PC has
 * it and the poll runs it: [values] holds six floats a report (SDL's ms, 0 down / 1 move / 2 up, finger, x, y, pressure 0..1); the
 * trackpad's glide steps to each report's time before it, and every 4 ms after the lift.
 */
TrackpadReplay replayTrackpad(const std::vector<jfloat>& values, int touchpads, int touchpad) {
    const TrackpadUse use = trackpadUse(touchpads, touchpad, false, false);
    float unitsX = 0, unitsY = 0;
    trackpadUnits(touchpads, use, unitsX, unitsY);
    TrackpadFinger tracked;
    Glide glide;
    bool pressDown = false;
    jint path = 0, netX = 0, netY = 0, presses = 0;
    const auto send = [&](short x, short y) {
        path += std::abs(x) + std::abs(y);
        netX += x;
        netY += y;
    };
    for (size_t i = 0; i + 5 < values.size(); i += 6) {
        const Uint32 time = static_cast<Uint32>(values[i]);
        const int kind = static_cast<int>(values[i + 1]);
        short x = 0, y = 0;
        if (glideStep(glide, time, x, y)) send(x, y);
        if (trackpadReport(tracked, glide, use == TRACKPAD_MOUSE, kind == 0, kind == 2, static_cast<int>(values[i + 2]), values[i + 3],
                values[i + 4], time, unitsX, unitsY, x, y))
            send(x, y);
        const bool down = trackpadPressDown(pressDown, kind == 2 ? 0.0f : values[i + 5]);
        if (down && !pressDown) ++presses;
        pressDown = down;
    }
    jint glideX = 0, glideY = 0, glideMs = 0;
    for (const Uint32 start = glide.at; glide.on && glideMs < 10000;) {
        short x = 0, y = 0;
        glideStep(glide, glide.at + 4, x, y);
        glideX += x;
        glideY += y;
        glideMs = static_cast<jint>(glide.at - start);
    }
    return {path, netX, netY, presses, glideX, glideY, glideMs};
}

long long steadyMs() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

/** A finger came down on ([down]) or left a trackpad that drives the PC's mouse ([owner] 0) or wheel (1) at [now] ms. */
void noteTrackpadFinger(int owner, bool down, long long now) {
    trackpadOwnerUntil[owner] = down ? std::numeric_limits<long long>::max() : now + TRACKPAD_STEAM_COPY_MS;
}

/** What a pad's own trackpad drives at [now] ms, so the window's copy is dropped: bit 1 the mouse, bit 2 the wheel. */
int trackpadOwner(long long now) {
    return (trackpadOwnerUntil[0] > now ? 1 : 0) | (trackpadOwnerUntil[1] > now ? 2 : 0);
}

/**
 * Whether the click of [pad]'s touchpad that moves the PC's mouse is down, for the left mouse button (Android leaves a touchpad's
 * click to its mouse handling): the right trackpad's press on a pad with two (pressTrackpads), else the touchpad button of its [own]
 * state.
 */
bool mouseClickDown(const Pad& pad, const ControllerState& own) {
    if (pad.touchpads >= 2) return trackpadUse(pad.touchpads, 1, false, pad.touchpadAnnounced) == TRACKPAD_MOUSE && pad.trackpadDown[1];
    return trackpadUse(pad.touchpads, 0, false, pad.touchpadAnnounced) == TRACKPAD_MOUSE && (own.buttons & TOUCHPAD_FLAG) != 0;
}

/** Whether [pad]'s left trackpad is the PC's wheel (the Steam Deck's): its press is then the right mouse button, never the pad's touchpad button. */
bool wheelTrackpad(const Pad& pad) {
    return pad.touchpads >= 2 && trackpadUse(pad.touchpads, 0, false, pad.touchpadAnnounced) == TRACKPAD_SCROLL;
}

/** Whether the press of [pad]'s trackpad that is the PC's wheel is down (pressTrackpads), for the right mouse button. */
bool mouseRightClickDown(const Pad& pad) {
    return wheelTrackpad(pad) && pad.trackpadDown[0];
}

const char* moonlightControllerTypeName(uint8_t type) {
    switch (type) {
        case LI_CTYPE_XBOX: return "XBOX";
        case LI_CTYPE_PS: return "PLAYSTATION";
        case LI_CTYPE_NINTENDO: return "NINTENDO";
        case LI_CTYPE_STEAM: return "STEAM";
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

ControllerState readController(SDL_GameController* controller) {
    ControllerState state{};
    for (Uint8 button = 0; button < SDL_CONTROLLER_BUTTON_MAX; ++button) {
        state.buttons |= mapButtonState(button, pressed(controller, static_cast<SDL_GameControllerButton>(button)));
    }
    state.leftTrigger = triggerAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERLEFT);
    state.rightTrigger = triggerAxis(controller, SDL_CONTROLLER_AXIS_TRIGGERRIGHT);
    if (flipFaceButtons) {
        const int b = state.buttons;
        state.buttons &= ~static_cast<int>(A_FLAG | B_FLAG | X_FLAG | Y_FLAG);
        if (b & A_FLAG) state.buttons |= B_FLAG;
        if (b & B_FLAG) state.buttons |= A_FLAG;
        if (b & X_FLAG) state.buttons |= Y_FLAG;
        if (b & Y_FLAG) state.buttons |= X_FLAG;
    }
    state.leftX = stickAxis(controller, SDL_CONTROLLER_AXIS_LEFTX);
    state.leftY = stickAxis(controller, SDL_CONTROLLER_AXIS_LEFTY, true);
    state.rightX = stickAxis(controller, SDL_CONTROLLER_AXIS_RIGHTX);
    state.rightY = stickAxis(controller, SDL_CONTROLLER_AXIS_RIGHTY, true);
    applyDeadzone(state.leftX, state.leftY);
    applyDeadzone(state.rightX, state.rightY);
    return state;
}

/** SDL's power level of [controller] as Moonlight's battery state and percentage (moonlight-qt's mapping); false when unknown. */
bool batteryOf(SDL_GameController* controller, int& state, int& percent) {
    switch (SDL_JoystickCurrentPowerLevel(SDL_GameControllerGetJoystick(controller))) {
        case SDL_JOYSTICK_POWER_EMPTY: state = LI_BATTERY_STATE_DISCHARGING; percent = 5; return true;
        case SDL_JOYSTICK_POWER_LOW: state = LI_BATTERY_STATE_DISCHARGING; percent = 20; return true;
        case SDL_JOYSTICK_POWER_MEDIUM: state = LI_BATTERY_STATE_DISCHARGING; percent = 70; return true;
        case SDL_JOYSTICK_POWER_FULL: state = LI_BATTERY_STATE_DISCHARGING; percent = 100; return true;
        case SDL_JOYSTICK_POWER_WIRED: state = LI_BATTERY_STATE_CHARGING; percent = LI_BATTERY_PERCENTAGE_UNKNOWN; return true;
        default: return false;
    }
}

/** ControllerHandler.sendControllerBatteryPacket every [BATTERY_RECHECK_SECONDS]: the pad's battery, when it changed. */
bool shouldReportBattery() { return batteryReport && padSink == nullptr; }

void reportBattery(Pad& pad) {
    if (!shouldReportBattery()) return;
    const auto now = std::chrono::steady_clock::now();
    if (pad.batteryState >= 0 && now - pad.batteryReadAt < std::chrono::seconds(BATTERY_RECHECK_SECONDS)) return;
    pad.batteryReadAt = now;
    int state = 0, percent = 0;
    if (!batteryOf(pad.controller, state, percent)) return;
    if (state == pad.batteryState && percent == pad.batteryPercent) return;
    pad.batteryState = state;
    pad.batteryPercent = percent;
    if (padSink == nullptr) LiSendControllerBatteryEvent(static_cast<uint8_t>(pad.number), static_cast<uint8_t>(state), static_cast<uint8_t>(percent));
}

/**
 * What the PC is sent of [state] (the pad [pad]'s own): at rest while the stream menu holds the pads, Guide only as DELOS decided it
 * (or Start+Select on a pad without Guide, ControllerHandler), never a Steam Deck's back buttons.
 */
ControllerState forwardedState(ControllerState state, Pad& pad) {
    if (streamHeld) {
        pad.select = SelectKey{};
        return ControllerState{};
    }
    state.buttons &= ~static_cast<int>(SPECIAL_FLAG);
    if (!pad.hasGuide) {
        const int startSelect = PLAY_FLAG | BACK_FLAG;
        if (pad.emulatingSpecial) {
            // If either start or select and RB is up, the special button comes up too
            if ((state.buttons & PLAY_FLAG) == 0 || (state.buttons & (BACK_FLAG | RB_FLAG)) == 0) pad.emulatingSpecial = false;
        } else if (state.buttons == startSelect) {
            pad.emulatingSpecial = true;
        }
        if (pad.emulatingSpecial) state.buttons = (state.buttons & ~startSelect) | SPECIAL_FLAG;
    }
    if (!pad.playStation) state.buttons = selectToHost(pad.select, state.buttons, playStationHost(pad.number));
    if ((guideDown && pad.instance == guideInstance) || pad.home == Pad::Home::CHORD) state.buttons |= SPECIAL_FLAG;
    if (pad.steamDeck) state.buttons &= ~static_cast<int>(PADDLE1_FLAG | PADDLE2_FLAG | PADDLE3_FLAG | PADDLE4_FLAG);
    return state;
}

/** Whether [pad]'s MISC button is a Share that DELOS takes. A PlayStation pad's is Mute, the Steam Deck's Steam's quick access menu. */
bool shareIsScreenshot(const Pad& pad) { return shareTaken && !pad.playStation && !pad.steamDeck; }

// What is no button of a packet: a trigger pulled and a stick pushed past the middle (freshInput)
constexpr int L2_PULLED = 1 << 30, R2_PULLED = 1 << 29, LEFT_PUSHED = 1 << 28, RIGHT_PUSHED = 1 << 27;

/** ControllerHandler.freshInput: what of [own] was pressed, pulled or pushed since the last look, Guide aside. A release is none. */
int freshInput(Pad& pad, const ControllerState& own) {
    int now = own.buttons & ~static_cast<int>(SPECIAL_FLAG);
    if (shareIsScreenshot(pad)) now &= ~static_cast<int>(MISC_FLAG);
    if (pad.steamDeck) now &= ~static_cast<int>(PADDLE1_FLAG | PADDLE2_FLAG | PADDLE3_FLAG | PADDLE4_FLAG);
    if (own.leftTrigger > 0x7F) now |= L2_PULLED;
    if (own.rightTrigger > 0x7F) now |= R2_PULLED;
    const auto pushed = [](short x, short y) { return std::hypot(static_cast<float>(x), static_cast<float>(y)) > 0x7FFE / 2; };
    if (pushed(own.leftX, own.leftY)) now |= LEFT_PUSHED;
    if (pushed(own.rightX, own.rightY)) now |= RIGHT_PUSHED;
    const int fresh = now & ~pad.inputBefore;
    pad.inputBefore = now;
    return fresh;
}

/**
 * Follows Home of [pad], whose own state is [own]. Something else used while its press is undecided makes a chord (Steam's Guide chords):
 * returns whether that happened now, with [first] the state that goes to the PC before the others, with Guide but without what is new.
 */
bool homeChord(Pad& pad, const ControllerState& own, ControllerState& first) {
    const int fresh = freshInput(pad, own);
    const bool down = (own.buttons & SPECIAL_FLAG) != 0;
    if (!down) pad.home = Pad::Home::UP;
    else if (!homeTaps || streamHeld || pad.steamDeck) pad.home = Pad::Home::DECIDED;
    else if (pad.home == Pad::Home::UP) {
        pad.home = Pad::Home::UNDECIDED;
        pad.homeChorded = false;
    }
    if (pad.home != Pad::Home::UNDECIDED || fresh == 0) return false;
    pad.home = Pad::Home::CHORD;
    pad.homeChorded = true;
    first = own;
    first.buttons &= ~fresh;
    if (fresh & L2_PULLED) first.leftTrigger = 0;
    if (fresh & R2_PULLED) first.rightTrigger = 0;
    return true;
}

/** ControllerHandler.convertRawStickAxisToPixelMovement: faster the further the stick is from its centre. */
void stickPixels(short stickX, short stickY, float& x, float& y) {
    x = stickX / 32766.0f * 4;
    y = stickY / 32766.0f * 4;
    const float magnitude = std::sqrt(x * x + y * y);
    if (magnitude > 0) {
        x *= magnitude * magnitude;
        y *= magnitude * magnitude;
    }
}

/** ControllerHandler.sendEmulatedMouseMove: X held moves a fixed amount (its multiplier) in the stick's direction. */
void emulatedMouseMove(const Pad& pad, short stickX, short stickY) {
    float x, y;
    stickPixels(stickX, stickY, x, y);
    if (std::sqrt(x * x + y * y) < 1) return;
    inputUsed |= INPUT_MOUSE;
    if (pad.mouseXDown) {
        const int sx = static_cast<int>(x), sy = static_cast<int>(-y);
        LiSendMouseMoveEvent(static_cast<short>(((sx > 0) - (sx < 0)) * pad.mousePixelMultiplier),
            static_cast<short>(((sy > 0) - (sy < 0)) * pad.mousePixelMultiplier));
    } else {
        LiSendMouseMoveEvent(static_cast<short>(x), static_cast<short>(-y));
    }
}

/** ControllerHandler.sendEmulatedMouseScroll. */
void emulatedMouseScroll(short stickX, short stickY) {
    float x, y;
    stickPixels(stickX, stickY, x, y);
    if (std::sqrt(x * x + y * y) < 1) return;
    inputUsed |= INPUT_MOUSE;
    LiSendHighResScrollEvent(static_cast<short>(y));
    LiSendHighResHScrollEvent(static_cast<short>(x));
}

/**
 * ControllerHandler's mouse emulation of [pad] with its own [state]: A and B are the left and right mouse buttons, the D-pad scrolls a
 * notch, X held moves a fixed amount, Y doubles that amount (back to 1 past 255) and every [MOUSE_EMULATION_REPORT_MS] the sticks
 * move the mouse or scroll (mouseEmulationRunnable).
 */
void emulateMouse(Pad& pad, const ControllerState& state) {
    const int buttons = state.buttons;
    const int changed = buttons ^ pad.mouseLastButtons;
    pad.mouseLastButtons = buttons;
    if (changed & buttons & (A_FLAG | B_FLAG | UP_FLAG | DOWN_FLAG | LEFT_FLAG | RIGHT_FLAG)) inputUsed |= INPUT_MOUSE;
    if (changed & X_FLAG) pad.mouseXDown = (buttons & X_FLAG) != 0;
    if ((changed & Y_FLAG) && (buttons & Y_FLAG)) {
        pad.mousePixelMultiplier *= 2;
        if (pad.mousePixelMultiplier > 255) pad.mousePixelMultiplier = 1;
    }
    if (changed & A_FLAG) LiSendMouseButtonEvent((buttons & A_FLAG) ? BUTTON_ACTION_PRESS : BUTTON_ACTION_RELEASE, BUTTON_LEFT);
    if (changed & B_FLAG) LiSendMouseButtonEvent((buttons & B_FLAG) ? BUTTON_ACTION_PRESS : BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
    if ((changed & UP_FLAG) && (buttons & UP_FLAG)) LiSendScrollEvent(1);
    if ((changed & DOWN_FLAG) && (buttons & DOWN_FLAG)) LiSendScrollEvent(-1);
    if ((changed & RIGHT_FLAG) && (buttons & RIGHT_FLAG)) LiSendHScrollEvent(1);
    if ((changed & LEFT_FLAG) && (buttons & LEFT_FLAG)) LiSendHScrollEvent(-1);

    const auto now = std::chrono::steady_clock::now();
    if (now < pad.mouseReportAt) return;
    pad.mouseReportAt = now + std::chrono::milliseconds(MOUSE_EMULATION_REPORT_MS);
    if (pad.mouseScrollStick == SCROLL_RIGHT) {
        emulatedMouseMove(pad, state.leftX, state.leftY);
        emulatedMouseScroll(state.rightX, state.rightY);
    } else if (pad.mouseScrollStick == SCROLL_NONE) {
        emulatedMouseMove(pad, state.leftX, state.leftY);
        emulatedMouseMove(pad, state.rightX, state.rightY);
    } else {
        emulatedMouseMove(pad, state.rightX, state.rightY);
        emulatedMouseScroll(state.leftX, state.leftY);
    }
}

/** Lets go of the mouse buttons a pad's mouse emulation holds. */
void releaseEmulatedMouse(Pad& pad) {
    if (pad.mouseLastButtons & A_FLAG) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_LEFT);
    if (pad.mouseLastButtons & B_FLAG) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
    pad.mouseLastButtons = 0;
}

/** Player [number]'s state goes out: of all his pads and the on-screen controls together. */
int sendPlayerState(short number) {
    const ControllerState state = withOnScreenControls(number, heldByPads(number));
    const uint16_t activeMask = activeControllerMask();
    keepPlayers(number, activeMask);
    ++forwardedControllerEvents;
    lastInputReturnCode = padInput(number, activeMask, state.buttons,
        state.leftTrigger, state.rightTrigger, state.leftX, state.leftY, state.rightX, state.rightY);
    if (lastInputReturnCode == 0) ++acceptedControllerEvents;
    else {
        ++failedControllerEvents;
        std::fprintf(stderr, "[DELOS input ts=%lld session=%s] LiSendMultiControllerEvent failed: controller=%d activeMask=0x%04x result=%d buttons=0x%x triggers=%u/%u sticks=%d,%d/%d,%d\n",
            static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()),
            streamSessionId.c_str(), number, static_cast<unsigned>(activeMask), lastInputReturnCode, state.buttons, state.leftTrigger,
            state.rightTrigger, state.leftX, state.leftY, state.rightX, state.rightY);
    }
    return lastInputReturnCode;
}

/**
 * Lifts the touchpad fingers of [pad], which goes or whose input goes elsewhere (ControllerHandler.releaseTouches). One that another pad of the
 * same player holds too stays that pad's.
 */
void releaseTouches(Pad& pad) {
    for (const HostTouch& touch : pad.touches) {
        const bool held = std::any_of(pads.begin(), pads.end(), [&](const Pad& other) {
            return &other != &pad && other.number == pad.number && std::any_of(other.touches.begin(), other.touches.end(),
                [&](const HostTouch& its) { return its.finger == touch.finger; });
        });
        if (!held) padTouch(static_cast<uint8_t>(pad.number), LI_TOUCH_EVENT_UP, touch.finger, touch.x, touch.y, 0);
    }
    pad.touches.clear();
}

void recordCapturedState(const Pad& pad, const ControllerState& state) {
    ++capturedControllerEvents;
    const ControllerState& previous = pad.previous;
    if (!pad.previousValid || state.buttons != previous.buttons) ++capturedButtonChanges;
    if (!pad.previousValid || state.leftX != previous.leftX || state.leftY != previous.leftY ||
        state.rightX != previous.rightX || state.rightY != previous.rightY) ++capturedAxisChanges;
    if (!pad.previousValid || state.leftTrigger != previous.leftTrigger || state.rightTrigger != previous.rightTrigger) ++capturedTriggerChanges;
}

uint32_t supportedButtons(SDL_GameController* controller) {
    uint32_t flags = 0;
    for (Uint8 button = 0; button < SDL_CONTROLLER_BUTTON_MAX; ++button)
        if (SDL_GameControllerHasButton(controller, static_cast<SDL_GameControllerButton>(button))) flags |= buttonFlag(button);
    return flags;
}

/** Tells the PC of [pad] under its number (InputDeviceContext.sendControllerArrival); a refused arrival is tried again after 1 s. */
void announce(Pad& pad) {
    if (pad.announced) return;
    const auto now = std::chrono::steady_clock::now();
    if (pad.lastArrivalResult != 0 && now - pad.lastArrivalAttemptAt < std::chrono::seconds(1)) return;
    pad.lastArrivalAttemptAt = now;
    SDL_GameController* controller = pad.controller;
    const char* name = SDL_GameControllerName(controller);
    const uint8_t detected = arrivalType(SDL_GameControllerGetVendor(controller), SDL_GameControllerGetProduct(controller), name);
    bool hasMotion = false, hasTouchpad = false;
#if SDL_VERSION_ATLEAST(2, 0, 14)
    hasMotion = SDL_GameControllerHasSensor(controller, SDL_SENSOR_ACCEL) || SDL_GameControllerHasSensor(controller, SDL_SENSOR_GYRO);
    hasTouchpad = SDL_GameControllerGetNumTouchpads(controller) > 0;
#endif
    const Arrival arrival = arrivalFor(detected, hasMotion, hasTouchpad);
    uint16_t capabilities = LI_CCAP_ANALOG_TRIGGERS;
#if SDL_VERSION_ATLEAST(2, 0, 14)
    if (arrival.motion && SDL_GameControllerHasSensor(controller, SDL_SENSOR_ACCEL)) capabilities |= LI_CCAP_ACCEL;
    if (arrival.motion && SDL_GameControllerHasSensor(controller, SDL_SENSOR_GYRO)) capabilities |= LI_CCAP_GYRO;
    if (arrival.touchpad) capabilities |= LI_CCAP_TOUCHPAD;
#endif
    int batteryState = 0, batteryPercent = 0;
    if (batteryOf(controller, batteryState, batteryPercent)) capabilities |= LI_CCAP_BATTERY_STATE;
#if SDL_VERSION_ATLEAST(2, 0, 14)
    if (SDL_GameControllerHasLED(controller)) capabilities |= LI_CCAP_RGB_LED;
#endif
    if (SDL_GameControllerHasRumble(controller)) capabilities |= LI_CCAP_RUMBLE;
    // Vibepollo waveform haptics: only a DualSense whose voice coils DELOS can reach, on a PC stream (ControllerHandler's arrival)
    if (pad.voiceCoils && voiceCoilsAllowed && padSink == nullptr) capabilities |= LI_CCAP_HAPTICS_PCM;
    // and a Razer Kishi V3 Pro XL, which plays them as Sensa HD frames through its haptics interface (RazerHaptics.hasSensa)
    if (padSink == nullptr && isKishiXl(SDL_GameControllerGetVendor(controller), SDL_GameControllerGetProduct(controller))) {
        capabilities |= LI_CCAP_HAPTICS_PCM;
    }
#if SDL_VERSION_ATLEAST(2, 0, 18)
    if (SDL_GameControllerHasRumbleTriggers(controller)) capabilities |= LI_CCAP_TRIGGER_RUMBLE;
#endif
    const uint32_t flags = supportedButtons(controller);
    const uint16_t activeMask = activeControllerMask();
    ++controllerArrivalAttempts;
    const uint8_t type = arrival.type;
    pad.lastArrivalResult = lastArrivalReturnCode = padArrival(static_cast<uint8_t>(pad.number), activeMask, type, flags, capabilities);
    pad.motionAnnounced = arrival.motion;
    if (pad.lastArrivalResult == 0) {
        ++controllerArrivalAccepted;
        pad.announced = true;
        pad.previousValid = false;
        playerAnnounced(pad.number, type);
        // A player the PC kept: it does not ask for his motion again
        settleMotion(pad.number);
    }
    std::fprintf(stderr, "[DELOS input ts=%lld session=%s] controller arrival queued: device=%s vid=0x%04x pid=0x%04x SDL instance=%d controllerIndex=%d detected=%s type=%s activeMask=0x%04x supportedButtons=0x%06x capabilities=0x%04x apiResult=%d (queue acceptance; Sunshine receipt is not acknowledged by this API)\n",
        static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()),
        streamSessionId.c_str(), name != nullptr ? name : "unknown", SDL_GameControllerGetVendor(controller),
        SDL_GameControllerGetProduct(controller), static_cast<int>(pad.instance), pad.number, moonlightControllerTypeName(detected),
        moonlightControllerTypeName(type), static_cast<unsigned>(activeMask), flags, capabilities, pad.lastArrivalResult);
}

/**
 * Forwards every attached pad: a pad gets its number on its first input (a button, a stick out of its dead zone or a trigger),
 * is announced, and from then on each change of its state goes to the PC under its number.
 */
void forwardPads() {
    for (Pad& pad : pads) {
        if (streamHeld) releaseTouches(pad);
        if (!SDL_GameControllerGetAttached(pad.controller)) continue;
        ControllerState own = readController(inputOf(pad));
        // A console's DualSense touchpad: a press of either trackpad of a pad with two is its click (pressTrackpads)
        if (padSink != nullptr && pad.touchpads >= 2) {
            if (pad.trackpadDown[0] || pad.trackpadDown[1]) own.buttons |= TOUCHPAD_FLAG;
            else own.buttons &= ~static_cast<int>(TOUCHPAD_FLAG);
        }
        // Touchpad as mouse: the click of the touchpad that moves the mouse is the left mouse button too, also before the pad's first
        // input (the mouse needs no controller number); a console has no mouse
        const bool click = padSink == nullptr && !streamHeld && mouseClickDown(pad, own);
        if (click != pad.touchpadClick) {
            pad.touchpadClick = click;
            if (click) inputUsed |= INPUT_MOUSE;
            LiSendMouseButtonEvent(click ? BUTTON_ACTION_PRESS : BUTTON_ACTION_RELEASE, BUTTON_LEFT);
        }
        // The press of the trackpad that is the wheel (the Deck's left one) is the right mouse button instead of the pad's button
        if (padSink == nullptr && wheelTrackpad(pad)) own.buttons &= ~static_cast<int>(TOUCHPAD_FLAG);
        const bool rightClick = padSink == nullptr && !streamHeld && mouseRightClickDown(pad);
        if (rightClick != pad.touchpadRightClick) {
            pad.touchpadRightClick = rightClick;
            if (rightClick) inputUsed |= INPUT_MOUSE;
            LiSendMouseButtonEvent(rightClick ? BUTTON_ACTION_PRESS : BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
        }
        if (!pad.assigned) {
            if (own == ControllerState{}) {
                // Its Home is up too: pressed as the pad's first input it is a press of this stream (nativeSetStreamingForwarding)
                pad.home = Pad::Home::UP;
                continue;
            }
            assignControllerNumber(pad);
            std::fprintf(stderr, "[DELOS input session=%s] SDL instance %d assigned as controller %d, active mask 0x%04x\n",
                streamSessionId.c_str(), static_cast<int>(pad.instance), pad.number, static_cast<unsigned>(activeControllerMask()));
        }
        announce(pad);
        if (!pad.announced) continue;
        reportBattery(pad);
        ControllerState first;
        if (homeChord(pad, own, first) && !pad.mouseEmulation) {
            if (shareIsScreenshot(pad)) first.buttons &= ~static_cast<int>(MISC_FLAG);
            // The Guide before the other button, in a packet of its own
            const ControllerState guide = forwardedState(first, pad);
            recordCapturedState(pad, guide);
            pad.previous = guide;
            pad.previousValid = true;
            sendPlayerState(pad.number);
        }
        if (shareIsScreenshot(pad)) own.buttons &= ~static_cast<int>(MISC_FLAG);
        ControllerState current = forwardedState(own, pad);
        if (pad.mouseEmulation) {
            // The PC gets a mouse instead and sees the pad at rest (ControllerHandler.sendState)
            if (streamHeld) releaseEmulatedMouse(pad);
            else emulateMouse(pad, own);
            current = ControllerState{};
        }
        if (pad.previousValid && current == pad.previous) continue;
        recordCapturedState(pad, current);
        pad.previous = current;
        pad.previousValid = true;
        sendPlayerState(pad.number);
        if (inputTiming && padEventStamped && inputTimings.size() < INPUT_TIMINGS_MAX) {
            inputTimings.push_back(static_cast<jint>(std::chrono::duration_cast<std::chrono::microseconds>(padsReadGap).count()));
            inputTimings.push_back(static_cast<jint>((SDL_GetTicks() - padEventStamp) * 1000));
        }
    }
    padEventStamped = false;
}

// The shell's mouse buttons a pad holds (Pad.shellButtons)
constexpr int SHELL_LEFT = 1;
constexpr int SHELL_RIGHT = 2;

/** [pad]'s shell mouse buttons are [buttons] (SHELL_* bits) now: each change goes to Kotlin (EVENT_MOUSE_BUTTON). */
void setShellButtons(Pad& pad, int buttons) {
    for (const int bit : {SHELL_LEFT, SHELL_RIGHT}) {
        if (((pad.shellButtons ^ buttons) & bit) == 0) continue;
        pushEvent(EVENT_MOUSE_BUTTON, pad.instance, bit == SHELL_LEFT ? BUTTON_LEFT : BUTTON_RIGHT, (buttons & bit) != 0 ? 1 : 0);
    }
    pad.shellButtons = buttons;
}

/** The shell's pointer (shellPointer): the trackpads' presses are its buttons as in a stream, the mouse's the left, the wheel's the right. */
void shellPointerButtons() {
    for (Pad& pad : pads) {
        if (pad.touchpads == 0 || !SDL_GameControllerGetAttached(pad.controller)) continue;
        const ControllerState own = readController(inputOf(pad));
        setShellButtons(pad, (mouseClickDown(pad, own) ? SHELL_LEFT : 0) | (mouseRightClickDown(pad) ? SHELL_RIGHT : 0));
    }
}

/** Every pad the PC knows goes to rest (the stream ends). */
void releaseForwardedPads() {
    for (Pad& pad : pads) {
        releaseTouches(pad);
        pad.previous = ControllerState{};
    }
    for (Pad& pad : pads) {
        if (pad.announced && pad.previousValid) sendPlayerState(pad.number);
        pad.previousValid = false;
    }
}

void stopRumble() {
    for (const Pad& pad : pads) {
        SDL_GameControllerRumble(pad.controller, 0, 0, 0);
        SDL_GameControllerRumbleTriggers(pad.controller, 0, 0, 0);
    }
}

void logControllerDiagnosticsIfDue() {
    const auto now = std::chrono::steady_clock::now();
    if (!streamForwarding || now - controllerDiagnosticsAt < std::chrono::seconds(5)) return;
    controllerDiagnosticsAt = now;
    std::string numbers;
    for (const Pad& pad : pads) {
        if (!pad.assigned) continue;
        if (!numbers.empty()) numbers += ",";
        numbers += std::to_string(pad.instance) + ":" + std::to_string(pad.number);
    }
    const auto timestamp = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count();
    std::fprintf(stderr, "[DELOS input ts=%lld session=%s] controller counters capturedStateChanges=%llu buttonChanges=%llu axisChanges=%llu triggerChanges=%llu forwardedPackets=%llu apiAccepted=%llu apiFailures=%llu arrivalAttempts=%llu arrivalApiAccepted=%llu lastInputResult=%d lastArrivalResult=%d activeMask=0x%04x controllers(instance:number)=%s attached=%d\n",
        static_cast<long long>(timestamp), streamSessionId.c_str(), static_cast<unsigned long long>(capturedControllerEvents),
        static_cast<unsigned long long>(capturedButtonChanges), static_cast<unsigned long long>(capturedAxisChanges),
        static_cast<unsigned long long>(capturedTriggerChanges),
        static_cast<unsigned long long>(forwardedControllerEvents), static_cast<unsigned long long>(acceptedControllerEvents),
        static_cast<unsigned long long>(failedControllerEvents), static_cast<unsigned long long>(controllerArrivalAttempts),
        static_cast<unsigned long long>(controllerArrivalAccepted), lastInputReturnCode, lastArrivalReturnCode,
        static_cast<unsigned>(activeControllerMask()), numbers.empty() ? "none" : numbers.c_str(), attachedCount());
}

void closeController(SDL_JoystickID which) {
    for (Pad& pad : pads) {
        if (pad.steamCopyInstance == which) setSteamCopy(pad, nullptr, -1);
    }
    for (auto it = pads.begin(); it != pads.end();) {
        if (it->instance == which) {
            // ControllerHandler.release: the number is freed first, then what its player holds without the pad goes with the new mask,
            // so the PC removes one who has nothing else to play with
            releaseControllerNumber(*it);
            if (streamForwarding && it->announced) {
                releaseTouches(*it);
                recordCapturedState(*it, ControllerState{});
                it->previousValid = false;
                sendPlayerState(it->number);
            }
            if (guideInstance == which) guideInstance = -1;
            if (it->mouseEmulation) releaseEmulatedMouse(*it);
            if (it->touchpadClick) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_LEFT);
            if (it->touchpadRightClick) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
            setShellButtons(*it, 0);
            if (it->steamCopy != nullptr) SDL_GameControllerClose(it->steamCopy);
            SDL_GameControllerClose(it->controller);
            pushEvent(EVENT_REMOVED, which, 0, 0);
            const short number = it->number;
            const bool played = streamForwarding && it->announced;
            const bool turned = it->gyroRateHz > 0;
            it = pads.erase(it);
            // The last gyroscope has left, but the host keeps the pad: it would go on turning
            if (played && !settleMotion(number) && turned && gyroRates[number] > 0) {
                padMotion(static_cast<uint8_t>(number), LI_MOTION_TYPE_GYRO, 0, 0, 0);
            }
        } else ++it;
    }
}

#if SDL_VERSION_ATLEAST(2, 0, 14)
/**
 * A pad's gyroscope or accelerometer reading while the host wants it: at most at the host's rate, converted to the host's units (the
 * gyroscope from rad/s to deg/s, the accelerometer in m/s² as it is; SDL's axes are the host's), queued for the shared GyroSmoother.
 */
void queueMotion(const SDL_ControllerSensorEvent& sensor) {
    if (!streamForwarding || streamHeld || !gamepadMotion) return;
    for (Pad& pad : pads) {
        if (pad.instance != sensor.which || !pad.announced || !pad.motionAnnounced) continue;
        const bool gyro = sensor.sensor == SDL_SENSOR_GYRO;
        if (!gyro && sensor.sensor != SDL_SENSOR_ACCEL) return;
        const int rate = gyro ? pad.gyroRateHz : pad.accelRateHz;
        if (rate <= 0) return;
        Uint32& sentAt = gyro ? pad.gyroSentAt : pad.accelSentAt;
        if (sentAt != 0 && sensor.timestamp - sentAt < static_cast<Uint32>(1000 / rate)) return;
        sentAt = sensor.timestamp;
        const float scale = gyro ? 57.2957795f : 1.0f;
        // The time as a float stays exact in its low 24 bits (4.6 hours); the wrap restarts the smoother once, as a gap does
        pendingMotion.insert(pendingMotion.end(), {static_cast<jfloat>(pad.instance),
            static_cast<jfloat>(gyro ? LI_MOTION_TYPE_GYRO : LI_MOTION_TYPE_ACCEL),
            sensor.data[0] * scale, sensor.data[1] * scale, sensor.data[2] * scale, static_cast<jfloat>(sensor.timestamp & 0xFFFFFF)});
        return;
    }
}
#endif

/**
 * A haptic pulse of [pad]'s trackpad [touchpad] at SDL's [now] (ms), [kind] HAPTIC_TICK (at most one in TRACKPAD_TICK_GAP_MS) or
 * HAPTIC_CLICK: on a Steam Deck its own haptic command (SDL's Deck driver passes a whole feature report through
 * SDL_GameControllerSendEffect: report id, type, length, then side 1 left / 2 right and the command), else, or when that is refused,
 * a short rumble of that side's motor.
 */
void trackpadHaptic(Pad& pad, int touchpad, Uint8 kind, Uint32 now) {
    if (kind == HAPTIC_TICK && now - pad.tickAt < TRACKPAD_TICK_GAP_MS) return;
    pad.tickAt = now;
#if SDL_VERSION_ATLEAST(2, 0, 16)
    if (pad.steamDeck) {
        Uint8 report[65] = {};
        report[1] = DECK_HAPTIC_COMMAND;
        report[3] = touchpad == 0 ? 1 : 2;
        report[4] = kind;
        if (SDL_GameControllerSendEffect(pad.controller, report, sizeof(report)) == 0) return;
    }
#endif
    if (static_cast<Sint32>(hostRumbleUntil - now) > 0) return;
    const Uint16 strength = kind == HAPTIC_CLICK ? TRACKPAD_RUMBLE_STRENGTH * 3 / 2 : TRACKPAD_RUMBLE_STRENGTH;
    SDL_GameControllerRumble(pad.controller, touchpad == 0 ? strength : 0, touchpad != 0 ? strength : 0, TRACKPAD_RUMBLE_MS);
}

/**
 * The presses of [pad]'s first two trackpads at SDL's [now] (ms), on a pad with two (Valve's): each is down while its finger's
 * pressure holds it (pressureDown, from handleTouchpad) or the firmware's click button is down (the left one's touchpad button, the
 * right one's joystick button), and its haptic click plays when it goes down and when it comes up ([haptics]: while the trackpads
 * are the shell's pointer or the stream's).
 */
void pressTrackpads(Pad& pad, Uint32 now, bool haptics) {
    if (pad.touchpads < 2) return;
    const bool firmware[2] = {pressed(pad.controller, SDL_CONTROLLER_BUTTON_TOUCHPAD), pad.rightPadClickButton >= 0
        && SDL_JoystickGetButton(SDL_GameControllerGetJoystick(pad.controller), pad.rightPadClickButton) != 0};
    for (int touchpad = 0; touchpad < 2; ++touchpad) {
        const bool down = pad.pressureDown[touchpad] || firmware[touchpad];
        if (down == pad.trackpadDown[touchpad]) continue;
        pad.trackpadDown[touchpad] = down;
        if (haptics) trackpadHaptic(pad, touchpad, HAPTIC_CLICK, now);
    }
}

/**
 * [pad]'s wheel trackpad (its left one) turned by [x] right and [y] up (120ths of a notch) at SDL's [now]: the shell's wheel ([shell])
 * or the PC's (not while the stream menu holds the pads), with a haptic tick for each notch.
 */
void turnWheel(Pad& pad, bool shell, short x, short y, Uint32 now) {
    if (shell) {
        pushEvent(EVENT_WHEEL, pad.instance, y, x);
        if (!shellWheelTicks) return;
    } else {
        if (streamHeld) return;
        inputUsed |= INPUT_MOUSE;
        if (y != 0) LiSendHighResScrollEvent(y);
        if (x != 0) LiSendHighResHScrollEvent(x);
    }
    pad.wheelTickUnits += static_cast<float>(std::abs(x) + std::abs(y));
    if (pad.wheelTickUnits < WHEEL_TICK_UNITS) return;
    pad.wheelTickUnits = std::fmod(pad.wheelTickUnits, WHEEL_TICK_UNITS);
    trackpadHaptic(pad, 0, HAPTIC_TICK, now);
}

/** [pad]'s mouse trackpad [touchpad] moved the pointer by ([x], [y]) pixels at SDL's [now]: the shell's or the PC's, with ticks. */
void movePointer(Pad& pad, int touchpad, bool shell, short x, short y, Uint32 now) {
    if (shell) {
        pushEvent(EVENT_POINTER, pad.instance, x, y);
    } else {
        if (streamHeld) return;
        inputUsed |= INPUT_MOUSE;
        LiSendMouseMoveEvent(x, y);
    }
    pad.pointerTickPixels += static_cast<float>(std::abs(x) + std::abs(y));
    if (pad.pointerTickPixels < POINTER_TICK_PIXELS) return;
    pad.pointerTickPixels = std::fmod(pad.pointerTickPixels, POINTER_TICK_PIXELS);
    trackpadHaptic(pad, touchpad, HAPTIC_TICK, now);
}

/** Every trackpad gliding after a flick goes on at SDL's [now] (ms): the wheel turns, the pointer rolls on as a trackball. */
void glideTrackpads(Uint32 now) {
    const bool shell = !streamForwarding;
    for (Pad& pad : pads) {
        for (int touchpad = 0; touchpad < 2; ++touchpad) {
            Glide& glide = pad.glides[touchpad];
            const bool spinning = glide.on && !glide.held;
            short x = 0, y = 0;
            const bool moved = glideStep(glide, now, x, y);
            const bool wheel = trackpadUse(pad.touchpads, touchpad, false, pad.touchpadAnnounced) == TRACKPAD_SCROLL;
            // The shell's carousels page once a swipe's spin is over (WheelFinger)
            if (wheel && shell && spinning && !glide.on) pushEvent(EVENT_WHEEL_FINGER, pad.instance, WHEEL_FINGER_STOPPED, 0);
            if (!moved) continue;
            if (wheel) turnWheel(pad, shell, x, y, now);
            else movePointer(pad, touchpad, shell, x, y, now);
        }
    }
}

#if SDL_VERSION_ATLEAST(2, 0, 14)
/**
 * A finger on a pad's touchpad (ControllerHandler.tryHandleTouchpadEvent), SDL's position and pressure already 0..1, as its
 * [trackpadUse] has it: a touch contact for the pad's own touchpad (its number, so only once it is announced), the PC's mouse moved
 * by the first finger down, or the PC's wheel (the Deck's left trackpad, scrolling naturally: the content follows the finger) turned
 * by its flywheel (trackpadReport). A touch never clicks; the wheel ticks each notch, the pointer every so many pixels. While the
 * stream menu holds the pads nothing goes out but the lift of a finger the host has down (the others lift with the next poll, releaseTouches,
 * and are the host's again once they come down anew), but the followed fingers still come and go. Without a stream the shell's pointer
 * (shellPointer) takes the mouse and wheel instead. A finger's pressure presses the first two trackpads of a pad with two
 * (trackpadPressDown; pressTrackpads makes the click of it), whatever they drive.
 */
void handleTouchpad(const SDL_ControllerTouchpadEvent& touch, Uint32 type) {
    const bool shell = !streamForwarding && shellPointer;
    for (Pad& pad : pads) {
        if (pad.instance != touch.which) continue;
        if (pad.touchpads >= 2 && touch.touchpad >= 0 && touch.touchpad < 2 && touch.finger == 0) {
            bool& down = pad.pressureDown[touch.touchpad];
            down = trackpadPressDown(down, type == SDL_CONTROLLERTOUCHPADUP ? 0.0f : touch.pressure);
        }
        if (!streamForwarding && !shell) return;
        const TrackpadUse use = trackpadUse(pad.touchpads, touch.touchpad, !shell && padSink != nullptr, pad.touchpadAnnounced);
        if (use == TRACKPAD_UNUSED) return;
        if (use == TRACKPAD_TOUCHES) {
            if (shell || !pad.announced) return;
            const uint8_t kind = type == SDL_CONTROLLERTOUCHPADDOWN ? LI_TOUCH_EVENT_DOWN
                : type == SDL_CONTROLLERTOUCHPADUP ? LI_TOUCH_EVENT_UP : LI_TOUCH_EVENT_MOVE;
            if (streamHeld && kind != LI_TOUCH_EVENT_UP) return;
            const TouchContact contact = touchContact(pad.touchpads, touch.touchpad, touch.finger, touch.x);
            auto known = std::find_if(pad.touches.begin(), pad.touches.end(), [&](const HostTouch& its) { return its.finger == contact.finger; });
            if (known == pad.touches.end()) {
                if (kind != LI_TOUCH_EVENT_DOWN) return;
                known = pad.touches.insert(known, HostTouch{});
            }
            *known = {contact.finger, contact.x, touch.y};
            if (kind == LI_TOUCH_EVENT_UP) pad.touches.erase(known);
            padTouch(static_cast<uint8_t>(pad.number), kind, contact.finger, contact.x, touch.y, touch.pressure);
            return;
        }
        const bool mouse = use == TRACKPAD_MOUSE;
        float unitsX = 0, unitsY = 0;
        trackpadUnits(pad.touchpads, use, unitsX, unitsY);
        TrackpadFinger& tracked = pad.trackpadFingers[touch.touchpad];
        const bool wasDown = tracked.finger >= 0;
        const float wasX = tracked.x;
        short x = 0, y = 0;
        const bool moved = trackpadReport(tracked, pad.glides[touch.touchpad], mouse, type == SDL_CONTROLLERTOUCHPADDOWN,
            type == SDL_CONTROLLERTOUCHPADUP, touch.finger, touch.x, touch.y, touch.timestamp, unitsX, unitsY, x, y);
        // The shell's viewer follows the wheel's finger itself, unaccelerated (WheelTouch.travel): the accelerated wheel paged a
        // picture after a short flick (owner, 2026-12-16)
        if (shell && !mouse && wasDown && tracked.finger >= 0 && type == SDL_CONTROLLERTOUCHPADMOTION) {
            tracked.travelRest += (tracked.x - wasX) * unitsX * 1000 / 120;
            const jint travel = static_cast<jint>(tracked.travelRest);
            if (travel != 0) {
                tracked.travelRest -= static_cast<float>(travel);
                pushEvent(EVENT_WHEEL_FINGER, pad.instance, WHEEL_FINGER_MOVE, travel);
            }
        }
        if (wasDown != (tracked.finger >= 0)) {
            noteTrackpadFinger(mouse ? 0 : 1, !wasDown, steadyMs());
            // The shell hears the wheel's finger come and go: a swipe over a carousel ends at the lift (WheelFinger)
            if (shell && !mouse) {
                pushEvent(EVENT_WHEEL_FINGER, pad.instance,
                    !wasDown ? WHEEL_FINGER_DOWN : pad.glides[touch.touchpad].on ? WHEEL_FINGER_UP_SPINNING : WHEEL_FINGER_UP, 0);
            }
        }
        if (moved) movePointer(pad, touch.touchpad, shell, x, y, touch.timestamp);
        return;
    }
}
#endif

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
        if (inputTiming && !padEventStamped) {
            padEventStamp = event.common.timestamp;
            padEventStamped = true;
        }
        switch (event.type) {
            case SDL_CONTROLLERDEVICEADDED: openControllers(); break;
            case SDL_CONTROLLERDEVICEREMOVED: closeController(event.cdevice.which); break;
            case SDL_CONTROLLERBUTTONDOWN:
            case SDL_CONTROLLERBUTTONUP: {
                const SDL_JoystickID owner = buttonOwner(pads, event.cbutton.which, event.cbutton.button);
#if SDL_VERSION_ATLEAST(2, 0, 14)
                // A PlayStation pad's is Mute, which is no Share for DELOS
                if (event.cbutton.button == SDL_CONTROLLER_BUTTON_MISC1 &&
                    std::any_of(pads.begin(), pads.end(), [owner](const Pad& pad) { return pad.instance == owner && pad.playStation; })) break;
#endif
                if (owner != NO_OWNER) pushEvent(EVENT_BUTTON, owner, event.cbutton.button, event.type == SDL_CONTROLLERBUTTONDOWN ? 1 : 0);
                break;
            }
            case SDL_JOYHATMOTION: recordJoystick(event, event.jhat.which, event.jhat.hat, event.jhat.value); break;
#if SDL_VERSION_ATLEAST(2, 0, 14)
            case SDL_CONTROLLERSENSORUPDATE:
                if (glassTilt && event.csensor.sensor == SDL_SENSOR_ACCEL) {
                    for (const Pad& pad : pads) {
                        if (pad.instance != event.csensor.which || !pad.steamDeck) continue;
                        std::copy(event.csensor.data, event.csensor.data + 3, glassGravity);
                        glassGravityRead = true;
                    }
                }
                queueMotion(event.csensor);
                break;
            case SDL_CONTROLLERTOUCHPADDOWN:
            case SDL_CONTROLLERTOUCHPADMOTION:
            case SDL_CONTROLLERTOUCHPADUP: handleTouchpad(event.ctouchpad, event.type); break;
#endif
            case SDL_JOYBUTTONDOWN:
            case SDL_JOYBUTTONUP: recordJoystick(event, event.jbutton.which, event.jbutton.button, event.jbutton.state); break;
            default: break; // axes are read as state every poll; the rest has no use here
        }
    }
}

// Takes what the controllers did since the last read off SDL.
void readPads() {
    SDL_PumpEvents();
    // DELOS uses its window's own keyboard and mouse events; drop SDL's copies so the queue
    // never fills up and hides pad events.
    SDL_FlushEvents(SDL_KEYDOWN, SDL_MOUSEWHEEL);
    drainPadEvents();
    if (inputTiming) {
        const auto now = std::chrono::steady_clock::now();
        padsReadGap = now - padsReadAt;
        padsReadAt = now;
    }
}

// The trackpads' glides and presses at SDL's time now, then the pads' state to the PC while a stream forwards them.
void drivePads() {
    if (streamForwarding || shellPointer) glideTrackpads(SDL_GetTicks());
    for (Pad& pad : pads) {
        if (SDL_GameControllerGetAttached(pad.controller)) pressTrackpads(pad, SDL_GetTicks(), streamForwarding || shellPointer);
    }
    if (streamForwarding) forwardPads();
}

// How many queued events nativeQueuedEvents looks at (sdl2-compat hands out at most 1000 at once), and how many types it names
constexpr int QUEUE_PEEK = 1000;
constexpr size_t QUEUE_TYPES = 4;

// What SDL's event queue holds, for the diagnostic log (SdlQueueWatch): the number of queued events (at most QUEUE_PEEK), then up to
// QUEUE_TYPES of their types with how many of each, the most frequent first; {-1} when SDL's event queue is shut down. Nothing is
// taken off the queue. Under sdlMutex.
std::vector<jint> queuedEventRecords() {
    static SDL_Event peeked[QUEUE_PEEK];
    const int count = SDL_PeepEvents(peeked, QUEUE_PEEK, SDL_PEEKEVENT, SDL_FIRSTEVENT, SDL_LASTEVENT);
    std::vector<jint> records{static_cast<jint>(count < 0 ? -1 : count)};
    std::vector<std::pair<Uint32, jint>> types;
    for (int i = 0; i < count; ++i) {
        const auto type = std::find_if(types.begin(), types.end(), [&](const auto& seen) { return seen.first == peeked[i].type; });
        if (type != types.end()) ++type->second;
        else types.emplace_back(peeked[i].type, 1);
    }
    std::stable_sort(types.begin(), types.end(), [](const auto& a, const auto& b) { return a.second > b.second; });
    for (size_t i = 0; i < types.size() && i < QUEUE_TYPES; ++i) {
        records.push_back(static_cast<jint>(types[i].first));
        records.push_back(types[i].second);
    }
    return records;
}

jintArray toIntArray(JNIEnv* env, const std::vector<jint>& values) {
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr && !values.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInit(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    SDL_SetHint(SDL_HINT_GAMECONTROLLER_USE_BUTTON_LABELS, "0");
    allowRealSteamDeck();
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
    readPads();
    // SDL emits axis-motion events only when the value changes. Sample the
    // controller state every poll so a held stick keeps repeating (the
    // repeat itself is timed on the Kotlin side).
    for (const Pad& pad : pads) {
        if (!SDL_GameControllerGetAttached(pad.controller)) continue;
        SDL_GameController* input = inputOf(pad);
        pushEvent(EVENT_STICK, pad.instance, SDL_GameControllerGetAxis(input, SDL_CONTROLLER_AXIS_LEFTX),
            SDL_GameControllerGetAxis(input, SDL_CONTROLLER_AXIS_LEFTY));
        pushEvent(EVENT_TRIGGERS, pad.instance, SDL_GameControllerGetAxis(input, SDL_CONTROLLER_AXIS_TRIGGERLEFT),
            SDL_GameControllerGetAxis(input, SDL_CONTROLLER_AXIS_TRIGGERRIGHT));
    }

    drivePads();
    if (streamForwarding) {
        logControllerDiagnosticsIfDue();
    } else if (shellPointer) {
        shellPointerButtons();
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(pendingEvents.size()));
    if (result && !pendingEvents.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(pendingEvents.size()), pendingEvents.data());
    pendingEvents.clear();
    return result;
}

// Between two polls while a stream forwards the pads (PadSchedule): their changes go to the PC now, and SDL's window events reach the HDR
// stream window's watch. Kotlin's records wait for the next poll; returns whether motion samples wait for nativePollMotion.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativePump(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (!streamForwarding) return JNI_FALSE;
    readPads();
    drivePads();
    return pendingMotion.empty() ? JNI_FALSE : JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetInputTiming(JNIEnv*, jobject, jboolean on) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    inputTiming = on == JNI_TRUE;
    padsReadAt = std::chrono::steady_clock::now();
    padEventStamped = false;
    inputTimings.clear();
}

// inputTimings since the last call
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeInputTimings(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    jintArray result = toIntArray(env, inputTimings);
    inputTimings.clear();
    return result;
}

// Made-up controllers for the tests: attached and opened as a plugged-in one, its SDL instance or -1 where SDL has no virtual ones. The newest is played
std::vector<SDL_Joystick*> virtualPads;

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeAttachVirtualPad(JNIEnv*, jobject, jint vendor, jint product) {
#if SDL_VERSION_ATLEAST(2, 24, 0)
    std::lock_guard<std::mutex> guard(sdlMutex);
    SDL_VirtualJoystickDesc made{};
    made.version = SDL_VIRTUAL_JOYSTICK_DESC_VERSION;
    made.type = SDL_JOYSTICK_TYPE_GAMECONTROLLER;
    made.naxes = SDL_CONTROLLER_AXIS_MAX;
    made.nbuttons = SDL_CONTROLLER_BUTTON_MAX;
    made.vendor_id = static_cast<Uint16>(vendor);
    made.product_id = static_cast<Uint16>(product);
    const int index = SDL_JoystickAttachVirtualEx(&made);
    if (index < 0) return -1;
    SDL_Joystick* const pad = SDL_JoystickOpen(index);
    if (pad == nullptr) return -1;
    virtualPads.push_back(pad);
    return static_cast<jint>(SDL_JoystickInstanceID(pad));
#else
    return -1;
#endif
}

// The gyroscope's rate the pad [instance] sends at, for the tests; -1: no such pad
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeGyroRate(JNIEnv*, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (const Pad& pad : pads) if (pad.instance == static_cast<SDL_JoystickID>(instance)) return pad.gyroRateHz;
    return -1;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetVirtualButton(JNIEnv*, jobject, jint button, jboolean down) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (!virtualPads.empty()) SDL_JoystickSetVirtualButton(virtualPads.back(), button, down == JNI_TRUE ? 1 : 0);
#endif
}

// A finger on the one touchpad of the made-up controller [instance], which SDL's have none of: [type] 0 down, 1 move, 2 up
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeTouchVirtualPad(JNIEnv*, jobject, jint instance, jint type, jint finger, jfloat x, jfloat y) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (Pad& pad : pads) if (pad.instance == static_cast<SDL_JoystickID>(instance)) pad.touchpads = 1;
    SDL_ControllerTouchpadEvent touch{};
    touch.type = type == 0 ? SDL_CONTROLLERTOUCHPADDOWN : type == 1 ? SDL_CONTROLLERTOUCHPADMOTION : SDL_CONTROLLERTOUCHPADUP;
    touch.timestamp = SDL_GetTicks();
    touch.which = static_cast<SDL_JoystickID>(instance);
    touch.finger = finger;
    touch.x = x;
    touch.y = y;
    handleTouchpad(touch, touch.type);
#endif
}

// Unplugs the oldest one
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeDetachVirtualPad(JNIEnv*, jobject) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (virtualPads.empty()) return;
    const SDL_JoystickID instance = SDL_JoystickInstanceID(virtualPads.front());
    SDL_JoystickClose(virtualPads.front());
    virtualPads.erase(virtualPads.begin());
    for (int i = 0; i < SDL_NumJoysticks(); ++i) {
        if (SDL_JoystickGetDeviceInstanceID(i) == instance) { SDL_JoystickDetachVirtual(i); return; }
    }
#endif
}

// What the poll left in SDL's event queue (queuedEventRecords), for the diagnostic log's watch of it
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeQueuedEvents(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    return toIntArray(env, queuedEventRecords());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerName(JNIEnv* env, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (const Pad& pad : pads) {
        if (pad.instance != instance) continue;
        const char* name = SDL_GameControllerName(pad.controller);
        return env->NewStringUTF(name != nullptr ? name : "");
    }
    return env->NewStringUTF("");
}

// Whether this stream's first non-zero rumble was logged (its controller number, the pads it reached and the motor values)
bool firstRumbleLogged = false;

// The PC's rumble for controller [number] goes to the pads it knows by that number (ControllerHandler.handleRumble); before a
// stream numbers them, to the first pad.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeRumble(JNIEnv*, jobject, jint number, jint low, jint high, jint milliseconds) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    hostRumbleUntil = low > 0 || high > 0 ? SDL_GetTicks() + static_cast<Uint32>(std::max(milliseconds, 0)) : 0;
    bool rumbled = false;
    std::string instances;
    for (const Pad& pad : pads) {
        if (!(pad.assigned ? pad.number == number : (!streamForwarding && &pad == &pads.front()))) continue;
        const bool accepted = SDL_GameControllerRumble(pad.controller, static_cast<Uint16>(std::clamp(low, 0, 65535)),
            static_cast<Uint16>(std::clamp(high, 0, 65535)), static_cast<Uint32>(std::max(milliseconds, 0))) == 0;
        rumbled |= accepted;
        instances += (instances.empty() ? "" : ",") + std::to_string(pad.instance) + (accepted ? "" : "(refused)");
    }
    if (streamForwarding && !firstRumbleLogged && (low > 0 || high > 0)) {
        firstRumbleLogged = true;
        std::fprintf(stderr, "[DELOS input session=%s] first rumble: controller=%d SDL instance=%s low=%d high=%d (SDL's 0-65535 after the rumble feel and intensity)\n",
            streamSessionId.c_str(), number, instances.empty() ? "none (no pad has that number)" : instances.c_str(), low, high);
    }
    return rumbled ? JNI_TRUE : JNI_FALSE;
}

// The USB ids (vendor << 16 | product) of the pads the PC's rumble for controller [number] reaches (nativeRumble's choice): a
// Razer Kishi's motors are behind its own haptics interface (RazerHapticsHidraw), not SDL's rumble.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePadIds(JNIEnv* env, jobject, jint number) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    std::vector<jint> ids;
    for (const Pad& pad : pads) {
        if (!(pad.assigned ? pad.number == number : (!streamForwarding && &pad == &pads.front()))) continue;
        ids.push_back(static_cast<jint>((static_cast<Uint32>(SDL_GameControllerGetVendor(pad.controller)) << 16)
            | SDL_GameControllerGetProduct(pad.controller)));
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(ids.size()));
    if (result != nullptr && !ids.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(ids.size()), ids.data());
    return result;
}

// The pad the PC's controller [number] reaches (nativeRumble's choice) whose voice coils DELOS can play (Pad.voiceCoils): its SDL
// instance, so an unplugged and replugged DualSense is a new one; -1 when there is none.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeVoiceCoilPad(JNIEnv*, jobject, jint number) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (const Pad& pad : pads) {
        if (!(pad.assigned ? pad.number == number : (!streamForwarding && &pad == &pads.front()))) continue;
        if (pad.voiceCoils && SDL_GameControllerGetAttached(pad.controller)) return static_cast<jint>(pad.instance);
    }
    return -1;
}

// Whether the pad with voice coils SDL knows as [instance] is still plugged in
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeVoiceCoilPadPresent(JNIEnv*, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    return std::any_of(pads.begin(), pads.end(), [instance](const Pad& pad) {
        return pad.voiceCoils && pad.instance == instance && SDL_GameControllerGetAttached(pad.controller);
    }) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetVoiceCoils(JNIEnv*, jobject, jboolean allowed) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    voiceCoilsAllowed = allowed == JNI_TRUE;
}

// usbAudioBehind for the device node [node] under the sysfs tree [sysRoot] (the tests' own tree)
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeUsbAudioBehindSmoke(JNIEnv* env, jobject, jstring node, jstring sysRoot) {
    if (node == nullptr || sysRoot == nullptr) return JNI_FALSE;
    const char* nodeUtf = env->GetStringUTFChars(node, nullptr);
    const char* rootUtf = env->GetStringUTFChars(sysRoot, nullptr);
    const bool behind = nodeUtf != nullptr && rootUtf != nullptr && usbAudioBehind(nodeUtf, rootUtf);
    if (nodeUtf != nullptr) env->ReleaseStringUTFChars(node, nodeUtf);
    if (rootUtf != nullptr) env->ReleaseStringUTFChars(sysRoot, rootUtf);
    return behind ? JNI_TRUE : JNI_FALSE;
}

// The interface haptics' view of the open pads (LinuxCuePads): per pad its USB ids (vendor << 16 | product) and 1 when SDL can
// rumble it, else 0.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeCuePads(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    std::vector<jint> records;
    for (const Pad& pad : pads) {
        records.push_back(static_cast<jint>((static_cast<Uint32>(SDL_GameControllerGetVendor(pad.controller)) << 16)
            | SDL_GameControllerGetProduct(pad.controller)));
        records.push_back(SDL_GameControllerHasRumble(pad.controller) ? 1 : 0);
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(records.size()));
    if (result != nullptr && !records.empty()) env->SetIntArrayRegion(result, 0, static_cast<jsize>(records.size()), records.data());
    return result;
}

// One step of an interface cue's pulse (LinuxCuePads): [low] and [high] (SDL's 0-65535) for [milliseconds] on every pad SDL can
// rumble, whatever its controller number; SDL stops the rumble on its own when the time is up.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeCueRumble(JNIEnv*, jobject, jint low, jint high, jint milliseconds) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    bool rumbled = false;
    for (const Pad& pad : pads) {
        if (!SDL_GameControllerHasRumble(pad.controller)) continue;
        rumbled |= SDL_GameControllerRumble(pad.controller, static_cast<Uint16>(std::clamp(low, 0, 65535)),
            static_cast<Uint16>(std::clamp(high, 0, 65535)), static_cast<Uint32>(std::max(milliseconds, 0))) == 0;
    }
    return rumbled ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeRumbleTriggers(JNIEnv*, jobject, jint number, jint left, jint right, jint milliseconds) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    bool rumbled = false;
    for (const Pad& pad : pads) {
        if (!(pad.assigned ? pad.number == number : (!streamForwarding && &pad == &pads.front()))) continue;
        rumbled |= SDL_GameControllerRumbleTriggers(pad.controller, static_cast<Uint16>(std::clamp(left, 0, 65535)),
            static_cast<Uint16>(std::clamp(right, 0, 65535)), static_cast<Uint32>(std::max(milliseconds, 0))) == 0;
    }
    return rumbled ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerCount(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    openControllers();
    return static_cast<jint>(attachedCount());
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetStreamingForwarding(JNIEnv* env, jobject, jboolean enabled, jstring sessionId,
                                                                             jboolean multi) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool shouldForward = enabled == JNI_TRUE;
    if (shouldForward && sessionId != nullptr) {
        const char* utf = env->GetStringUTFChars(sessionId, nullptr);
        if (utf != nullptr) {
            if (utf[0] != '\0') streamSessionId = utf;
            env->ReleaseStringUTFChars(sessionId, utf);
        }
    }
    if (streamForwarding && !shouldForward) releaseForwardedPads(); // Release held remote buttons and axes before teardown.
    if (!shouldForward) stopRumble();
    // The on-screen controls belong to the stream that showed them
    if (!shouldForward) {
        oscOn = oscWanted = false;
        oscState = ControllerState{};
        oscSelect = SelectKey{};
    }
    firstRumbleLogged = false;
    streamForwarding = shouldForward;
    streamHeld = false;
    oscHeld = false;
    guideDown = false;
    guideInstance = -1;
    homeTaps = shareTaken = false;
    inputUsed = 0;
    for (Pad& pad : pads) {
        if (pad.mouseEmulation && !shouldForward) releaseEmulatedMouse(pad);
        // The mouse buttons a touchpad's click holds go up with the stream (the shell's as the stream starts), and no finger is
        // followed into the next one
        if (pad.touchpadClick && !shouldForward) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_LEFT);
        if (pad.touchpadRightClick && !shouldForward) LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
        pad.touchpadClick = pad.touchpadRightClick = false;
        setShellButtons(pad, 0);
        for (TrackpadFinger& finger : pad.trackpadFingers) finger = TrackpadFinger{};
        for (Glide& glide : pad.glides) glide = Glide{};
        pad.wheelTickUnits = pad.pointerTickPixels = 0;
        pad.mouseEmulation = false;
        pad.emulatingSpecial = false;
        // A Home held into the stream or out of it is no press of it
        pad.home = Pad::Home::DECIDED;
        pad.inputBefore = 0;
        pad.select = SelectKey{};
        pad.accelRateHz = pad.gyroRateHz = 0;
        pad.accelSentAt = pad.gyroSentAt = 0;
        pad.batteryState = pad.batteryPercent = -1;
#if SDL_VERSION_ATLEAST(2, 0, 14)
        // Off with the rates, except the Steam Deck's accelerometer while the glass light follows the tilt (applyMotion)
        applyMotion(pad, LI_MOTION_TYPE_ACCEL);
        applyMotion(pad, LI_MOTION_TYPE_GYRO);
#endif
    }
    trackpadOwnerUntil[0] = 0;
    trackpadOwnerUntil[1] = 0;
    resetNumbering(multi == JNI_TRUE, attachedCount());
    if (!shouldForward) forgetPlayers();
    if (shouldForward) {
        capturedControllerEvents = capturedButtonChanges = capturedAxisChanges = capturedTriggerChanges = 0;
        forwardedControllerEvents = acceptedControllerEvents = failedControllerEvents = 0;
        controllerArrivalAttempts = controllerArrivalAccepted = 0;
        lastInputReturnCode = lastArrivalReturnCode = 0;
        controllerDiagnosticsAt = std::chrono::steady_clock::now();
        std::fprintf(stderr, "[DELOS input session=%s] remote controller forwarding enabled; multi-controller %s, %d attached, active mask 0x%04x; each pad takes the lowest free controller number on its first input\n",
            streamSessionId.c_str(), multiController ? "on" : "off", attachedCount(), static_cast<unsigned>(activeControllerMask()));
    } else {
        std::fprintf(stderr, "[DELOS input session=%s] remote controller forwarding disabled; captured=%llu forwarded=%llu accepted=%llu failures=%llu arrivalAccepted=%llu\n",
            streamSessionId.c_str(), static_cast<unsigned long long>(capturedControllerEvents),
            static_cast<unsigned long long>(forwardedControllerEvents), static_cast<unsigned long long>(acceptedControllerEvents),
            static_cast<unsigned long long>(failedControllerEvents), static_cast<unsigned long long>(controllerArrivalAccepted));
    }
}

// The pads' part of a DELOS stream: [held] while the stream menu or the DELOS keyboard owns them (the PC sees them at rest),
// [controlsHeld] while the on-screen controls rest too, [guide] while the pad
// [instance] has Guide down on the PC. Takes effect at the next poll.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetStreamInput(JNIEnv*, jobject, jboolean held, jboolean controlsHeld, jboolean guide, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    streamHeld = held == JNI_TRUE;
    oscHeld = controlsHeld == JNI_TRUE;
    guideDown = guide == JNI_TRUE;
    guideInstance = static_cast<SDL_JoystickID>(instance);
}

// The stream's own meaning of two buttons: Home is a tap or a hold on a PC ([home]), Share DELOS' screenshot ([share]).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetStreamButtons(JNIEnv*, jobject, jboolean home, jboolean share) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    homeTaps = home == JNI_TRUE;
    shareTaken = share == JNI_TRUE;
}

/** The pad with SDL's [instance], or null. */
Pad* padOf(SDL_JoystickID instance) {
    for (Pad& pad : pads) if (pad.instance == instance) return &pad;
    return nullptr;
}

// Home of the pad [instance] was held long enough for Task View: whether it is still undecided, which it is no longer then.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeDecideHome(JNIEnv*, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    Pad* pad = padOf(static_cast<SDL_JoystickID>(instance));
    if (pad == nullptr) return JNI_TRUE;
    if (pad->home != Pad::Home::UNDECIDED) return JNI_FALSE;
    pad->home = Pad::Home::DECIDED;
    return JNI_TRUE;
}

// Whether the newest press of Home of the pad [instance] was Guide with something else: its release is no tap.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeHomeChorded(JNIEnv*, jobject, jint instance) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const Pad* pad = padOf(static_cast<SDL_JoystickID>(instance));
    return pad != nullptr && pad->homeChorded ? JNI_TRUE : JNI_FALSE;
}

// INPUT_* of what the PC was sent since the last call.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeTakeInputUsed(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const int used = inputUsed;
    inputUsed = 0;
    return used;
}

// The on-screen controls in the running stream's settings: [on], and [onlyWithout] only while no pad is there (onScreenControlsPlay).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetTouchControls(JNIEnv*, jobject, jboolean on, jboolean onlyWithout) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    oscWanted = on == JNI_TRUE;
    oscOnlyWithoutPads = onlyWithout == JNI_TRUE;
}

// The on-screen controls' state (ControllerHandler.reportOscState): [on] while they show, then player 1 is sent at once with them,
// fused with the pads that are player 1 (their last states), as the pads' own changes are from now on.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetOscState(JNIEnv*, jobject, jboolean on, jint buttons, jint leftTrigger,
                                                                jint rightTrigger, jint leftX, jint leftY, jint rightX, jint rightY) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool wasOn = oscOn;
    oscOn = on == JNI_TRUE;
    if (oscOn) {
        oscState = ControllerState{selectToHost(oscSelect, buttons, playStationHost(0)), static_cast<Uint8>(leftTrigger),
                                   static_cast<Uint8>(rightTrigger), static_cast<short>(leftX), static_cast<short>(leftY),
                                   static_cast<short>(rightX), static_cast<short>(rightY)};
    } else {
        oscState = ControllerState{};
        oscSelect = SelectKey{};
        keepPlayerOne(wasOn);
    }
    if (streamForwarding && (wasOn || oscOn)) sendPlayerState(0);
}

// A PlayStation stream's pads ([sink]: SdlController.PadSink) instead of moonlight-common-c's, or the PC's again (null).
extern "C" JNIEXPORT jboolean JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetPadSink(JNIEnv* env, jobject, jobject sink, jboolean pc) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (padSink != nullptr) env->DeleteGlobalRef(padSink);
    padSink = nullptr;
    sinkIsPc = pc == JNI_TRUE;
    if (sink == nullptr) return JNI_TRUE;
    if (env->GetJavaVM(&padSinkVm) != JNI_OK) return JNI_FALSE;
    jclass type = env->GetObjectClass(sink);
    padSinkInput = env->GetMethodID(type, "controllerInput", "(IIIIIIIII)V");
    padSinkArrival = env->GetMethodID(type, "controllerArrival", "(IIIII)V");
    padSinkTouch = env->GetMethodID(type, "controllerTouch", "(IIIFFF)V");
    padSinkMotion = env->GetMethodID(type, "controllerMotion", "(IIFFF)V");
    env->DeleteLocalRef(type);
    if (env->ExceptionCheck() || padSinkInput == nullptr || padSinkArrival == nullptr || padSinkTouch == nullptr || padSinkMotion == nullptr) {
        env->ExceptionClear();
        return JNI_FALSE;
    }
    // A console that asked for motion before it took the pads was taken for a PC with a PlayStation pad
    if (!sinkIsPc) playStationHosts = 0;
    padSink = env->NewGlobalRef(sink);
    return padSink != nullptr ? JNI_TRUE : JNI_FALSE;
}

// ControllerHandler.toggleMouseEmulation for the pad [instance]: [on] or off, [scrollStick] the AnalogStickForScrolling ordinal.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetMouseEmulation(JNIEnv*, jobject, jint instance, jboolean on, jint scrollStick) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (Pad& pad : pads) {
        if (pad.instance != static_cast<SDL_JoystickID>(instance)) continue;
        if (pad.mouseEmulation && on != JNI_TRUE) releaseEmulatedMouse(pad);
        pad.mouseEmulation = on == JNI_TRUE;
        pad.mouseScrollStick = scrollStick;
        // The buttons already down when it starts are not clicks (mouseEmulationLastInputMap carries on from the pad's state)
        pad.mouseLastButtons = pad.mouseEmulation ? readController(inputOf(pad)).buttons : 0;
        pad.mouseReportAt = std::chrono::steady_clock::now() + std::chrono::milliseconds(MOUSE_EMULATION_REPORT_MS);
    }
}

/** Turns [pad]'s sensor of LI_MOTION_TYPE_* [type] on while the host wants it at a rate (ControllerHandler's enableSensorRunnable). */
void applyMotion(Pad& pad, int type) {
#if SDL_VERSION_ATLEAST(2, 0, 14)
    const bool gyro = type == LI_MOTION_TYPE_GYRO;
    const SDL_SensorType sensor = gyro ? SDL_SENSOR_GYRO : SDL_SENSOR_ACCEL;
    // The Steam Deck's accelerometer also while the glass light follows the tilt (applyGlassTilt)
    const bool on = gamepadMotion && (gyro ? pad.gyroRateHz : pad.accelRateHz) > 0 || !gyro && glassTilt && pad.steamDeck;
    if (SDL_GameControllerHasSensor(pad.controller, sensor)) SDL_GameControllerSetSensorEnabled(pad.controller, sensor, on ? SDL_TRUE : SDL_FALSE);
#endif
}

void applyGlassTilt(Pad& pad) { applyMotion(pad, LI_MOTION_TYPE_ACCEL); }

bool settleMotion(short number) {
    bool turns = false;
    for (const int type : {LI_MOTION_TYPE_GYRO, LI_MOTION_TYPE_ACCEL}) {
        const bool gyro = type == LI_MOTION_TYPE_GYRO;
        const auto rateOf = [gyro](Pad& pad) -> int& { return gyro ? pad.gyroRateHz : pad.accelRateHz; };
        // Several pads of one player would pull at the aim: the one that plays goes on, but one without the sensor gives way
        Pad* source = nullptr;
        int best = -1;
        for (Pad& pad : pads) {
            if (!pad.announced || pad.number != number) continue;
            bool sensor = false;
#if SDL_VERSION_ATLEAST(2, 0, 14)
            sensor = pad.motionAnnounced && SDL_GameControllerHasSensor(pad.controller, gyro ? SDL_SENSOR_GYRO : SDL_SENSOR_ACCEL);
#endif
            const int rank = (sensor ? 2 : 0) + (rateOf(pad) > 0 ? 1 : 0);
            if (rank <= best) continue;
            best = rank;
            source = &pad;
        }
        if (gyro) turns = best >= 2;
        for (Pad& pad : pads) {
            if (!pad.announced || pad.number != number) continue;
            rateOf(pad) = &pad == source ? (gyro ? gyroRates : accelRates)[number] : 0;
            applyMotion(pad, type);
        }
    }
    return turns;
}

// The glass light follows the tilt ([on]): the Steam Deck's accelerometer on, else back to what the host wants.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetGlassTilt(JNIEnv*, jobject, jboolean on) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    glassTilt = on == JNI_TRUE;
    glassGravityRead = false;
    for (Pad& pad : pads) if (pad.steamDeck) applyGlassTilt(pad);
}

// Asks the Steam Deck's controller for raw accelerometer and gyroscope data (owner, 2026-12-20: the readings were zeros). Steam switches
// the controller's IMU off while the layout of what it runs binds no gyro, and SDL's sensor request does not turn it back on; a
// SETTING_IMU_MODE feature report does (SDL's steam/controller_constants.h: ID_SET_SETTINGS_VALUES 0x87, setting 48,
// SETTING_GYRO_MODE_SEND_RAW_ACCEL | SEND_RAW_GYRO: report id 0, type, length, then the setting and its 16-bit value), written as a
// feature report to the controller's hidraw node (SDL's effect passthrough does not carry it: tested on the Steam Deck, 2026-12-20).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeWakeDeckImu(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    for (Pad& pad : pads) {
        if (!pad.steamDeck) continue;
        const char* path = SDL_JoystickPath(SDL_GameControllerGetJoystick(pad.controller));
        if (path == nullptr || std::strncmp(path, "/dev/hidraw", 11) != 0) continue;
        const int fd = open(path, O_RDWR | O_CLOEXEC);
        if (fd < 0) continue;
        unsigned char report[65] = {};
        report[1] = 0x87;
        report[2] = 3;
        report[3] = 48;
        report[4] = 0x18;
        ioctl(fd, HIDIOCSFEATURE(sizeof(report)), report);
        close(fd);
    }
}

// The Steam Deck's newest accelerometer reading (x, y, z in m/s², SDL's controller axes) while the glass follows the tilt, else null.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeGlassGravity(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (!glassTilt || !glassGravityRead) return nullptr;
    jfloatArray result = env->NewFloatArray(3);
    if (result) env->SetFloatArrayRegion(result, 0, 3, glassGravity);
    return result;
}

// The host wants controller [number]'s LI_MOTION_TYPE_* [type] at [rateHz] (0: off), capped at 200 Hz as on Android
// (handleSetMotionEventState). The player keeps the rate for the next pad that takes his number.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetMotionEventState(JNIEnv*, jobject, jint number, jint type, jint rateHz) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const int rate = std::clamp(rateHz, 0, 200);
    if (number < 0 || number >= MAX_GAMEPADS || (type != LI_MOTION_TYPE_GYRO && type != LI_MOTION_TYPE_ACCEL)) return;
    (type == LI_MOTION_TYPE_GYRO ? gyroRates : accelRates)[number] = rate;
    if (rate > 0 && padSink == nullptr) motionAsked(static_cast<short>(number));
    settleMotion(static_cast<short>(number));
}

// A stream begins to connect: what an earlier one's host asked for late is not its own
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeForgetPlayers(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    forgetPlayers();
}

// The pad settings for the next stream: "Gamepad motion sensors", "Gyroscope on other gamepads", "Touchpad as mouse", the stick dead
// zone in percent and "Swap face buttons".
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetPadOptions(JNIEnv*, jobject, jboolean motion, jboolean otherPads,
                                                                   jboolean touchpadMouse, jint deadzonePercent, jboolean flipFace, jboolean reportBatteryEnabled) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    gamepadMotion = motion == JNI_TRUE;
    otherPadMotion = otherPads == JNI_TRUE;
    touchpadAsMouse = touchpadMouse == JNI_TRUE;
    stickDeadzone = std::clamp(deadzonePercent, 0, 100) / 100.0;
    flipFaceButtons = flipFace == JNI_TRUE;
    batteryReport = reportBatteryEnabled == JNI_TRUE;
}

// The motion samples queued since the last call (six floats each, see pendingMotion).
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePollMotion(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(pendingMotion.size()));
    if (result && !pendingMotion.empty()) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(pendingMotion.size()), pendingMotion.data());
    pendingMotion.clear();
    return result;
}

// A (smoothed) motion sample of the pad [instance] goes to the PC under its number (ControllerHandler.sendMotion).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSendMotion(JNIEnv*, jobject, jint instance, jint type, jfloat x, jfloat y, jfloat z) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (!streamForwarding || streamHeld) return;
    for (const Pad& pad : pads) {
        if (pad.instance != instance || !pad.announced) continue;
        padMotion(static_cast<uint8_t>(pad.number), static_cast<uint8_t>(type), x, y, z);
    }
}

// The host's light bar colour for controller [number] (ControllerHandler.handleSetControllerLED), through SDL.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetLed(JNIEnv*, jobject, jint number, jint r, jint g, jint b) {
    std::lock_guard<std::mutex> guard(sdlMutex);
#if SDL_VERSION_ATLEAST(2, 0, 14)
    for (const Pad& pad : pads) {
        if (!pad.assigned || pad.number != number) continue;
        SDL_GameControllerSetLED(pad.controller, static_cast<Uint8>(r), static_cast<Uint8>(g), static_cast<Uint8>(b));
    }
#endif
}

// SDL's DualSense effects report (DS5EffectsState_t in SDL_hidapi_ps5.c): where the enable bits and the triggers' effects go.
constexpr int DS5_EFFECTS_SIZE = 47;
constexpr int DS5_ENABLE_BITS1 = 0;
constexpr int DS5_RIGHT_TRIGGER = 10;
constexpr int DS5_LEFT_TRIGGER = 21;

/** Packs the host's DS_EFFECT_* [flags], effect types and payloads into SDL's DualSense effects report [effects]; false when empty. */
bool packTriggerEffects(Uint8* effects, int flags, int typeLeft, int typeRight, const Uint8* left, const Uint8* right) {
    std::fill(effects, effects + DS5_EFFECTS_SIZE, 0);
    if (flags & DS_EFFECT_RIGHT_TRIGGER) {
        effects[DS5_ENABLE_BITS1] |= DS_EFFECT_RIGHT_TRIGGER;
        effects[DS5_RIGHT_TRIGGER] = static_cast<Uint8>(typeRight);
        std::copy(right, right + DS_EFFECT_PAYLOAD_SIZE, effects + DS5_RIGHT_TRIGGER + 1);
    }
    if (flags & DS_EFFECT_LEFT_TRIGGER) {
        effects[DS5_ENABLE_BITS1] |= DS_EFFECT_LEFT_TRIGGER;
        effects[DS5_LEFT_TRIGGER] = static_cast<Uint8>(typeLeft);
        std::copy(left, left + DS_EFFECT_PAYLOAD_SIZE, effects + DS5_LEFT_TRIGGER + 1);
    }
    return effects[DS5_ENABLE_BITS1] != 0;
}

// The host's adaptive triggers for controller [number] (ControllerHandler.handleSetAdaptiveTriggers, Android's DualSense driver): each
// trigger the DS_EFFECT_* [flags] name gets its effect type and payload, sent to a DualSense as SDL's effects report, as moonlight-qt does.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetAdaptiveTriggers(JNIEnv* env, jobject, jint number, jint flags, jint typeLeft,
                                                                        jint typeRight, jbyteArray left, jbyteArray right) {
    Uint8 leftPayload[DS_EFFECT_PAYLOAD_SIZE] = {};
    Uint8 rightPayload[DS_EFFECT_PAYLOAD_SIZE] = {};
    env->GetByteArrayRegion(left, 0, DS_EFFECT_PAYLOAD_SIZE, reinterpret_cast<jbyte*>(leftPayload));
    env->GetByteArrayRegion(right, 0, DS_EFFECT_PAYLOAD_SIZE, reinterpret_cast<jbyte*>(rightPayload));
    Uint8 effects[DS5_EFFECTS_SIZE];
    if (env->ExceptionCheck() || !packTriggerEffects(effects, flags, typeLeft, typeRight, leftPayload, rightPayload)) return;
    std::lock_guard<std::mutex> guard(sdlMutex);
#if SDL_VERSION_ATLEAST(2, 0, 16)
    for (const Pad& pad : pads) {
        if (!pad.assigned || pad.number != number || SDL_GameControllerGetType(pad.controller) != SDL_CONTROLLER_TYPE_PS5) continue;
        SDL_GameControllerSendEffect(pad.controller, effects, sizeof(effects));
    }
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeClose(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (streamForwarding) releaseForwardedPads();
    stopRumble();
    streamForwarding = false;
    for (const Pad& pad : pads) SDL_GameControllerClose(pad.controller);
    pads.clear();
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
        normalizeStick(-32768), normalizeStick(-32768, true), arrivalType(0x045e, 0x0b12, "Xbox Series X Controller"), 0x0001,
    };
    jintArray result = env->NewIntArray(static_cast<jsize>(sizeof(values) / sizeof(values[0])));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(sizeof(values) / sizeof(values[0])), values);
    return result;
}

// The arrival rule (PadArrival) without devices, in order: the type of the Steam Deck (28de:1205), Steam's virtual pad (28de:11ff),
// an Xbox pad, a DualSense, a DualSense under another vendor id by its name; then for the Deck with motion and trackpads and for a
// DualSense: type, motion and touchpad (1/0) with the default settings, then the Deck's with "Gyroscope on other gamepads". The
// settings are kept aside.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeArrivalSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool savedMotion = gamepadMotion;
    const bool savedOther = otherPadMotion;
    gamepadMotion = true;
    otherPadMotion = false;
    const uint8_t deck = arrivalType(0x28de, 0x1205, "Steam Deck Controller");
    std::vector<jint> values = {deck, arrivalType(0x28de, 0x11ff, "Steam Virtual Gamepad"),
        arrivalType(0x045e, 0x0b12, "Xbox Series X Controller"), arrivalType(0x054c, 0x0ce6, "PS5 Controller"),
        arrivalType(0x2020, 0x0111, "DualSense Wireless Controller")};
    const auto add = [&values](const Arrival& arrival) {
        values.insert(values.end(), {arrival.type, arrival.motion ? 1 : 0, arrival.touchpad ? 1 : 0});
    };
    add(arrivalFor(deck, true, true));
    add(arrivalFor(LI_CTYPE_PS, true, true));
    otherPadMotion = true;
    add(arrivalFor(deck, true, true));
    gamepadMotion = savedMotion;
    otherPadMotion = savedOther;
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}

// Controller selection without SDL devices: each scripted case's roles (controllerRoles), then the owners of button events
// (buttonOwner) of a Steam Deck (instance 1) joined to Steam Input's copy (instance 2) beside another pad (instance 3).
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeControllerSelectionSmoke(JNIEnv* env, jobject) {
    const JoystickInfo real{STEAM_DECK_VENDOR, STEAM_DECK_PRODUCT, true, true};
    const JoystickInfo copy{STEAM_DECK_VENDOR, STEAM_DECK_PRODUCT, true, false};
    const JoystickInfo unnamed{STEAM_DECK_VENDOR, STEAM_VIRTUAL_PRODUCT, true, false};
    const JoystickInfo xbox{0x045e, 0x0b12, true, false};
    std::vector<jint> values;
    const auto add = [&values](const std::vector<JoystickInfo>& devices, bool steamInput) {
        for (const ControllerRole role : controllerRoles(devices, steamInput)) values.push_back(role);
    };
    add({real, copy}, true);
    add({real, copy}, false);
    add({real}, true);
    add({copy}, true);
    add({unnamed, xbox, real, copy}, true);
    add({real, unnamed}, true);
#if SDL_VERSION_ATLEAST(2, 0, 14)
    std::vector<Pad> joined(2);
    joined[0].instance = 1;
    joined[0].steamCopyInstance = 2;
    joined[1].instance = 3;
    const auto owner = [&](SDL_JoystickID which, int button) { values.push_back(buttonOwner(joined, which, button)); };
    owner(1, SDL_CONTROLLER_BUTTON_A);
    owner(1, SDL_CONTROLLER_BUTTON_PADDLE2);
    owner(2, SDL_CONTROLLER_BUTTON_A);
    owner(3, SDL_CONTROLLER_BUTTON_A);
    owner(3, SDL_CONTROLLER_BUTTON_PADDLE2);
    joined[0].steamCopyInstance = -1;
    owner(1, SDL_CONTROLLER_BUTTON_A);
#endif
    return toIntArray(env, values);
}

// The pad rules without SDL devices, in order: the touchpad click's flag; a Steam Deck's state with A and every paddle down as the PC
// gets it (the paddles never go); another pad's paddles (they go); a pad without Guide: Start+Select is Guide, then Start alone (back to
// Start after Select's release); a pad with Guide: Start+Select stay as they are. The live state is kept aside.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativePadRulesSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool savedHeld = streamHeld;
    const bool savedGuide = guideDown;
    streamHeld = false;
    guideDown = false;
    std::vector<jint> values;
#if SDL_VERSION_ATLEAST(2, 0, 14)
    values.push_back(static_cast<jint>(buttonFlag(SDL_CONTROLLER_BUTTON_TOUCHPAD)));
#else
    values.push_back(0);
#endif
    const int paddles = PADDLE1_FLAG | PADDLE2_FLAG | PADDLE3_FLAG | PADDLE4_FLAG;
    ControllerState state{};
    Pad deck;
    deck.steamDeck = true;
    state.buttons = A_FLAG | paddles;
    values.push_back(forwardedState(state, deck).buttons);
    Pad other;
    values.push_back(forwardedState(state, other).buttons);
    Pad noGuide;
    noGuide.hasGuide = false;
    state.buttons = PLAY_FLAG | BACK_FLAG;
    values.push_back(forwardedState(state, noGuide).buttons);
    state.buttons = PLAY_FLAG;
    values.push_back(forwardedState(state, noGuide).buttons);
    state.buttons = PLAY_FLAG | BACK_FLAG;
    values.push_back(forwardedState(state, other).buttons);
    // A 10 % dead zone: a stick at 3000 rests, one at 4000 (12 %) goes as it is; no dead zone keeps a 1 % one (300 rests)
    const double savedDeadzone = stickDeadzone;
    stickDeadzone = 0.10;
    short x = 3000, y = 0;
    applyDeadzone(x, y);
    values.push_back(x);
    x = 4000;
    applyDeadzone(x, y);
    values.push_back(x);
    stickDeadzone = 0;
    x = 300;
    applyDeadzone(x, y);
    values.push_back(x);
    stickDeadzone = savedDeadzone;
    // The right trigger's effect 0x21 with payload 1..10: its enable bit, type, first and last payload byte; the left one stays empty
    Uint8 payload[DS_EFFECT_PAYLOAD_SIZE];
    for (int i = 0; i < DS_EFFECT_PAYLOAD_SIZE; ++i) payload[i] = static_cast<Uint8>(i + 1);
    Uint8 effects[DS5_EFFECTS_SIZE];
    packTriggerEffects(effects, DS_EFFECT_RIGHT_TRIGGER, 0x26, 0x21, payload, payload);
    for (int at : {DS5_ENABLE_BITS1, DS5_RIGHT_TRIGGER, DS5_RIGHT_TRIGGER + 1, DS5_RIGHT_TRIGGER + DS_EFFECT_PAYLOAD_SIZE, DS5_LEFT_TRIGGER})
        values.push_back(effects[at]);
    // Select while the PC's controller of the player is a PlayStation one, as the PC gets it: alone the touchpad; with L1 Create, L1 kept
    // back; L1 still down after Select: nothing; L1 anew: L1; L1 first, then Select with X: the touchpad beside them. On another controller
    // it stays Select, a press that began there also once the PC asks for motion, and the next one is the touchpad; a PlayStation pad's own
    // Create stays Create. A Nintendo pad whose PC asks for motion keeps Select, and so do the touch controls that take him over; once he has
    // left, the next player there has the touchpad, also when a Nintendo pad then takes over the pad the PC made for him
    {
        const uint16_t savedHosts = playStationHosts;
        const uint16_t savedNintendo = nintendoPlayers;
        const uint16_t savedKnown = knownPlayers;
        playStationHosts = 1;
        Pad plain;
        for (const int buttons : {BACK_FLAG, 0, BACK_FLAG | LB_FLAG, BACK_FLAG, LB_FLAG | BACK_FLAG, int(LB_FLAG), 0, int(LB_FLAG), LB_FLAG | X_FLAG | BACK_FLAG}) {
            state.buttons = buttons;
            values.push_back(forwardedState(state, plain).buttons);
        }
        Pad other;
        for (const auto& [host, buttons] : {std::pair{0, int(BACK_FLAG)}, std::pair{1, int(BACK_FLAG)}, std::pair{1, 0}, std::pair{1, int(BACK_FLAG)}}) {
            playStationHosts = static_cast<uint16_t>(host);
            state.buttons = buttons;
            values.push_back(forwardedState(state, other).buttons);
        }
        Pad own;
        own.playStation = true;
        values.push_back(forwardedState(state, own).buttons);
        keepPlayers(0, 0);
        playerAnnounced(0, LI_CTYPE_NINTENDO);
        motionAsked(0);
        Pad nintendo, next;
        values.push_back(forwardedState(state, nintendo).buttons);
        SelectKey touch;
        values.push_back(selectToHost(touch, BACK_FLAG, playStationHost(0)));
        keepPlayers(0, 0);
        playerAnnounced(0, LI_CTYPE_UNKNOWN);
        playerAnnounced(0, LI_CTYPE_NINTENDO);
        motionAsked(0);
        values.push_back(forwardedState(state, next).buttons);
        // Resumed: the PC asks for the pad it kept before it hears of the Nintendo one
        keepPlayers(0, 0);
        motionAsked(0);
        playerAnnounced(0, LI_CTYPE_NINTENDO);
        Pad resumed;
        values.push_back(forwardedState(state, resumed).buttons);
        playStationHosts = savedHosts;
        nintendoPlayers = savedNintendo;
        knownPlayers = savedKnown;
    }
    // Home on a PC: with A held before nothing; then B: Guide with A first, then with both, until its release; a trigger and a stick
    // chord too; one that DELOS decided, and one while the menu has the pads, does not
    {
        const bool savedTaps = homeTaps;
        homeTaps = true;
        Pad home;
        ControllerState own{}, first{};
        const auto look = [&](int buttons, int trigger, int stick) {
            own = ControllerState{};
            own.buttons = buttons;
            own.leftTrigger = static_cast<Uint8>(trigger);
            own.leftX = static_cast<short>(stick);
            const bool chord = homeChord(home, own, first);
            values.push_back(chord ? forwardedState(first, home).buttons : -1);
            values.push_back(forwardedState(own, home).buttons);
        };
        look(A_FLAG, 0, 0);
        look(A_FLAG | SPECIAL_FLAG, 0, 0);
        look(A_FLAG | B_FLAG | SPECIAL_FLAG, 0, 0);
        look(SPECIAL_FLAG, 0, 0);
        look(0, 0, 0);
        look(SPECIAL_FLAG, 100, 16000);
        look(SPECIAL_FLAG, 200, 16000);
        values.push_back(first.leftTrigger);
        look(0, 0, 0);
        look(SPECIAL_FLAG, 0, 0);
        look(SPECIAL_FLAG, 0, 20000);
        look(0, 0, 0);
        look(SPECIAL_FLAG, 0, 0);
        home.home = Pad::Home::DECIDED;
        look(SPECIAL_FLAG | A_FLAG, 0, 0);
        homeTaps = savedTaps;
    }
    // The on-screen controls hold A, the pad B: together; under the DELOS keyboard the controls alone; under the stream menu nothing
    {
        const bool savedOn = oscOn;
        const bool savedOscHeld = oscHeld;
        const ControllerState savedOsc = oscState;
        oscOn = true;
        oscState = ControllerState{};
        oscState.buttons = A_FLAG;
        state.buttons = B_FLAG;
        for (const auto& [pads, controls] : {std::pair{false, false}, std::pair{true, false}, std::pair{true, true}}) {
            streamHeld = pads;
            oscHeld = controls;
            values.push_back(withOnScreenControls(0, forwardedState(state, other)).buttons);
        }
        oscOn = savedOn;
        oscHeld = savedOscHeld;
        oscState = savedOsc;
    }
    values.push_back(shouldReportBattery() ? 1 : 0);
    streamHeld = savedHeld;
    guideDown = savedGuide;
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}

// ControllerHandler's numbering without SDL devices: three pads attached at the start of a multi-controller stream; the third, then
// the first send input (numbers 0 and 1, the mask keeps the untouched second); the first goes (its number frees, the mask drops
// it); a fourth pad comes and takes the freed number 1; then with multi-controller off every pad is 0 and the mask is player 1.
// Returns, in order: the mask at the start, the third's number, the first's number, the mask then, the mask after the first went,
// the fourth's number, the mask then, then with multi-controller off a pad's number and the mask. The live pads are kept aside.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeNumberingSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    std::vector<Pad> live;
    live.swap(pads);
    const bool savedMulti = multiController;
    const uint16_t savedCurrent = currentControllers;
    const uint16_t savedInitial = initialControllers;
    std::vector<jint> values;
    Pad first, second, third, fourth;
    resetNumbering(true, 3);
    values.push_back(activeControllerMask());
    assignControllerNumber(third);
    assignControllerNumber(first);
    assignControllerNumber(first); // a pad keeps its number
    values.push_back(third.number);
    values.push_back(first.number);
    values.push_back(activeControllerMask());
    releaseControllerNumber(first);
    values.push_back(activeControllerMask());
    assignControllerNumber(fourth);
    values.push_back(fourth.number);
    values.push_back(activeControllerMask());
    resetNumbering(false, 2);
    assignControllerNumber(second);
    values.push_back(second.number);
    values.push_back(activeControllerMask());
    multiController = savedMulti;
    currentControllers = savedCurrent;
    initialControllers = savedInitial;
    pads.swap(live);
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}

// What a pad's own trackpad drives on the PC now or drove a moment ago (1 the mouse, 2 the wheel): the window's own pointer motion and
// wheel are then Steam's copy of the same finger. No SDL lock: the window's thread asks on every pointer event.
extern "C" JNIEXPORT jint JNICALL
Java_com_limelight_desktop_input_SdlController_nativeTrackpadOwner(JNIEnv*, jobject) {
    return trackpadOwner(steadyMs());
}

// The shell's wheel ticks [on] or off (shellWheelTicks).
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetShellWheelTicks(JNIEnv*, jobject, jboolean on) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    shellWheelTicks = on == JNI_TRUE;
}

// The shell's pointer [on] (gamescope's Game Mode, a desktop while DELOS has the focus) or off: while no stream runs, the trackpads drive DELOS's own pointer.
extern "C" JNIEXPORT void JNICALL
Java_com_limelight_desktop_input_SdlController_nativeSetShellPointer(JNIEnv*, jobject, jboolean on) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    shellPointer = on == JNI_TRUE;
    for (Pad& pad : pads) {
        if (!streamForwarding) for (TrackpadFinger& finger : pad.trackpadFingers) finger = TrackpadFinger{};
        if (!shellPointer) setShellButtons(pad, 0);
    }
}

// One recorded touch of trackpad [touchpad] of a pad with [touchpads] through the trackpad filter (replayTrackpad): [samples] holds
// six floats a report (SDL's ms, 0 down / 1 move / 2 up, finger, x, y, pressure 0..1).
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeTrackpadReplay(JNIEnv* env, jobject, jfloatArray samples, jint touchpads, jint touchpad) {
    const jsize count = env->GetArrayLength(samples);
    std::vector<jfloat> values(static_cast<size_t>(count));
    env->GetFloatArrayRegion(samples, 0, count, values.data());
    std::lock_guard<std::mutex> guard(sdlMutex);
    const TrackpadReplay out = replayTrackpad(values, touchpads, touchpad);
    jintArray result = env->NewIntArray(static_cast<jsize>(out.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(out.size()), out.data());
    return result;
}

// The trackpad rules without SDL devices, in order: the use (TrackpadUse) of the Deck's right and left trackpads on a PC, its right
// one on a console, a DualSense's touchpad on a PC, another pad's one touchpad on a PC, a pad without touchpad, a third touchpad; with
// "Touchpad as mouse" a DualSense's touchpad on a PC and on a console. Then the Deck's right trackpad (followFinger's result): a second
// finger's move and a move after the lift. Then a trackpad's press (trackpadPressDown) as the pressure goes just under the press
// threshold, to it, between the thresholds, just under the release threshold and between them again. Then the console's contacts
// (finger, x in percent): the Deck's left and right trackpads at their middle, a DualSense's second finger at its middle. Then the
// window's copy: a finger down on the mouse's trackpad at 1000 ms, lifted at 1000 ms, asked at 1050 and 2100 ms, then the wheel's at
// 2000 ms. Then the left mouse button from the touchpad button of another pad's one touchpad and of a DualSense's; the Deck's left
// and right buttons with only its touchpad button, with its right trackpad pressed (pressTrackpads), then with its left one pressed;
// a DualSense's right button. The live settings are kept aside.
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeTrackpadSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    const bool savedAsMouse = touchpadAsMouse;
    const long long savedOwners[2] = {trackpadOwnerUntil[0], trackpadOwnerUntil[1]};
    touchpadAsMouse = false;
    std::vector<jint> values = {trackpadUse(2, 1, false, false), trackpadUse(2, 0, false, false), trackpadUse(2, 1, true, false),
        trackpadUse(1, 0, false, true), trackpadUse(1, 0, false, false), trackpadUse(0, 0, false, false), trackpadUse(3, 2, false, false)};
    touchpadAsMouse = true;
    values.insert(values.end(), {trackpadUse(1, 0, false, true), trackpadUse(1, 0, true, true)});
    touchpadAsMouse = false;
    const float units = TOUCHPAD_MOUSE_PIXELS;
    short x = 0, y = 0;
    TrackpadFinger followed;
    followFinger(followed, true, false, 0, 0.5f, 0.5f, 0, units, units, MOUSE_ACCELERATION, x, y);
    const bool second = followFinger(followed, false, false, 1, 0.9f, 0.9f, 4, units, units, MOUSE_ACCELERATION, x, y);
    followFinger(followed, false, true, 0, 0.5f, 0.5f, 8, units, units, MOUSE_ACCELERATION, x, y);
    const bool afterLift = followFinger(followed, false, false, 0, 0.9f, 0.9f, 12, units, units, MOUSE_ACCELERATION, x, y);
    values.insert(values.end(), {second ? 1 : 0, afterLift ? 1 : 0});
    const float between = (TRACKPAD_PRESS_PRESSURE + TRACKPAD_RELEASE_PRESSURE) / 2;
    bool pressDown = false;
    for (const float pressure : {TRACKPAD_PRESS_PRESSURE - 0.01f, TRACKPAD_PRESS_PRESSURE, between, TRACKPAD_RELEASE_PRESSURE - 0.01f, between}) {
        pressDown = trackpadPressDown(pressDown, pressure);
        values.push_back(pressDown ? 1 : 0);
    }
    for (const TouchContact contact : {touchContact(2, 0, 0, 0.5f), touchContact(2, 1, 0, 0.5f), touchContact(1, 0, 1, 0.5f)})
        values.insert(values.end(), {static_cast<jint>(contact.finger), static_cast<jint>(std::lround(contact.x * 100))});
    noteTrackpadFinger(0, true, 1000);
    values.push_back(trackpadOwner(1000));
    noteTrackpadFinger(0, false, 1000);
    values.insert(values.end(), {trackpadOwner(1050), trackpadOwner(2100)});
    noteTrackpadFinger(1, true, 2000);
    values.push_back(trackpadOwner(2000));
    ControllerState clicked{};
    clicked.buttons = TOUCHPAD_FLAG;
    Pad other, dualSense;
    other.touchpads = dualSense.touchpads = 1;
    dualSense.touchpadAnnounced = true;
    values.insert(values.end(), {mouseClickDown(other, clicked) ? 1 : 0, mouseClickDown(dualSense, clicked) ? 1 : 0});
    Pad deck;
    deck.touchpads = 2;
    values.push_back(mouseClickDown(deck, clicked) ? 1 : 0);
    deck.trackpadDown[1] = true;
    values.insert(values.end(), {mouseClickDown(deck, ControllerState{}) ? 1 : 0, mouseRightClickDown(deck) ? 1 : 0});
    deck.trackpadDown[1] = false;
    deck.trackpadDown[0] = true;
    values.insert(values.end(), {mouseClickDown(deck, ControllerState{}) ? 1 : 0, mouseRightClickDown(deck) ? 1 : 0,
        mouseRightClickDown(dualSense) ? 1 : 0});
    touchpadAsMouse = savedAsMouse;
    trackpadOwnerUntil[0] = savedOwners[0];
    trackpadOwnerUntil[1] = savedOwners[1];
    jintArray result = env->NewIntArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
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

// Leaves 600 user events and two joystick axis events in an otherwise empty SDL event queue: what nativeQueuedEvents reports of them
extern "C" JNIEXPORT jintArray JNICALL
Java_com_limelight_desktop_input_SdlController_nativeQueuedEventsSmoke(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(sdlMutex);
    if (SDL_InitSubSystem(SDL_INIT_EVENTS) != 0) return nullptr;
    SDL_FlushEvents(SDL_FIRSTEVENT, SDL_LASTEVENT);
    SDL_Event user{};
    user.type = SDL_USEREVENT;
    for (int i = 0; i < 600; ++i) SDL_PushEvent(&user);
    SDL_Event axis{};
    axis.type = SDL_JOYAXISMOTION;
    SDL_PushEvent(&axis);
    SDL_PushEvent(&axis);
    const std::vector<jint> values = queuedEventRecords();
    SDL_FlushEvents(SDL_FIRSTEVENT, SDL_LASTEVENT);
    SDL_QuitSubSystem(SDL_INIT_EVENTS);
    return toIntArray(env, values);
}
