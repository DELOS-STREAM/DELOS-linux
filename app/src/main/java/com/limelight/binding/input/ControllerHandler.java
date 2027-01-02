package com.limelight.binding.input;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.graphics.PointF;
import android.hardware.BatteryState;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.hardware.lights.Light;
import android.hardware.lights.LightState;
import android.hardware.lights.LightsManager;
import android.hardware.lights.LightsRequest;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.KeyCharacterMap;
import android.view.MotionEvent;
import android.view.Surface;
import com.limelight.utils.DelosToast;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.driver.AbstractController;
import com.limelight.binding.input.driver.DualSenseController;
import com.limelight.binding.input.driver.UsbDriverListener;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.console.ConsoleConnection;
import com.limelight.nvstream.StreamConnection;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.GameGestures;
import com.limelight.utils.Vector2d;

import org.cgutman.shieldcontrollerextensions.SceChargingState;
import org.cgutman.shieldcontrollerextensions.SceConnectionType;
import org.cgutman.shieldcontrollerextensions.SceManager;

import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class ControllerHandler implements InputManager.InputDeviceListener, UsbDriverListener {

    private static final int MAXIMUM_BUMPER_UP_DELAY_MS = 100;
    private static final int GUIDE_TAP_PULSE_MS = 80;
    private static final short[] TASK_VIEW_KEYS = {
            (short) KeyboardTranslator.VK_LWIN, (short) KeyboardTranslator.VK_TAB
    };

    private static final int START_DOWN_TIME_MOUSE_MODE_MS = 750;

    private static final int MINIMUM_BUTTON_DOWN_TIME_MS = 25;

    private static final int QUICK_MENU_FIRST_STAGE_MS = 200;

    private static final int EMULATING_SPECIAL = 0x1;
    private static final int EMULATING_SELECT = 0x2;
    private static final int EMULATING_TOUCHPAD = 0x4;

    private static final short MAX_GAMEPADS = 16; // Limited by bits in activeGamepadMask

    private static final int BATTERY_RECHECK_INTERVAL_MS = 120 * 1000;

    @SuppressLint("InlinedApi")
    private static final Map<Integer, Integer> ANDROID_TO_LI_BUTTON_MAP = Map.ofEntries(
            Map.entry(KeyEvent.KEYCODE_BUTTON_A, ControllerPacket.A_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_B, ControllerPacket.B_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_X, ControllerPacket.X_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_Y, ControllerPacket.Y_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_UP, ControllerPacket.UP_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_DOWN, ControllerPacket.DOWN_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_LEFT, ControllerPacket.LEFT_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_RIGHT, ControllerPacket.RIGHT_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_UP_LEFT, ControllerPacket.UP_FLAG | ControllerPacket.LEFT_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_UP_RIGHT, ControllerPacket.UP_FLAG | ControllerPacket.RIGHT_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_DOWN_LEFT, ControllerPacket.DOWN_FLAG | ControllerPacket.LEFT_FLAG),
            Map.entry(KeyEvent.KEYCODE_DPAD_DOWN_RIGHT, ControllerPacket.DOWN_FLAG | ControllerPacket.RIGHT_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_L1, ControllerPacket.LB_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_R1, ControllerPacket.RB_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_THUMBL, ControllerPacket.LS_CLK_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_THUMBR, ControllerPacket.RS_CLK_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_START, ControllerPacket.PLAY_FLAG),
            Map.entry(KeyEvent.KEYCODE_MENU, ControllerPacket.PLAY_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_SELECT, ControllerPacket.BACK_FLAG),
            Map.entry(KeyEvent.KEYCODE_BACK, ControllerPacket.BACK_FLAG),
            Map.entry(KeyEvent.KEYCODE_BUTTON_MODE, ControllerPacket.SPECIAL_BUTTON_FLAG),

            // This is the Xbox Series X Share button
            Map.entry(KeyEvent.KEYCODE_MEDIA_RECORD, ControllerPacket.MISC_FLAG),

            // This is a weird one, but it's what Android does prior to 4.10 kernels
            // where DualShock/DualSense touchpads weren't mapped as separate devices.
            // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_0ce6_fallback.kl
            // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_09cc.kl
            Map.entry(KeyEvent.KEYCODE_BUTTON_1, ControllerPacket.TOUCHPAD_FLAG)

            // FIXME: Paddles?
    );

    /**
     * The controllers of one kind by their ids. They come and go on the main or a USB thread while the host's rumble, the input and the motion are
     * handled on others: whoever goes over {@link #all} has the ones there were as he began.
     */
    static final class Contexts<T extends InputDeviceContext> {
        private volatile T[] all;

        Contexts(T[] none) { all = none; }

        /** In the order of their ids; not to be written to. */
        T[] all() { return all; }

        T get(int id) {
            for (T context : all) if (context.id == id) return context;
            return null;
        }

        synchronized void put(T context) {
            remove(context.id);
            T[] more = Arrays.copyOf(all, all.length + 1);
            more[all.length] = context;
            Arrays.sort(more, Comparator.comparingInt(c -> c.id));
            all = more;
        }

        synchronized void remove(int id) {
            T gone = get(id);
            if (gone == null) return;
            T[] less = Arrays.copyOf(all, all.length - 1);
            int next = 0;
            for (T context : all) if (context != gone) less[next++] = context;
            all = less;
        }
    }

    private final Contexts<InputDeviceContext> inputDeviceContexts = new Contexts<>(new InputDeviceContext[0]);
    private final Contexts<UsbDeviceContext> usbDeviceContexts = new Contexts<>(new UsbDeviceContext[0]);

    /**
     * Held from reading the controllers' state until the host has been told: USB controllers report on threads of their own, and an older state
     * sent last would press a released button again. Never taken with another lock of this class held.
     */
    private final Object inputLock = new Object();
    /** The motion listeners: the host's thread, the main and the background one start and stop them. */
    private final Object sensorLock = new Object();
    /** Picture-in-Picture: no sensor runs, whatever the host asks for or a pad does meanwhile. Under sensorLock. */
    private boolean sensorsPaused;
    /**
     * Bit n: the PC runs a PlayStation pad for player n ({@link InputDeviceContext#hostButtons}). It asks for a player's motion as it makes a pad
     * with a gyroscope for him, a PlayStation one unless he was announced with a Nintendo pad ({@link #nintendoPads}), and keeps the pad, whichever
     * controller plays it, until he leaves.
     */
    private final AtomicInteger playStationPads = new AtomicInteger();
    /** Bit n: the PC made player n's pad for a Nintendo one. The host's thread reads it; written under inputLock. */
    private volatile int nintendoPads;
    /** Bit n: the PC has a pad for player n. Under inputLock. */
    private int knownPlayers;
    /** Bit n: the host wants player n's gyroscope, or accelerometer. It says so once, so whichever controller takes his number gets it. */
    private final AtomicInteger gyroPlayers = new AtomicInteger(), accelPlayers = new AtomicInteger();

    private final StreamConnection conn;
    private final Activity activityContext;
    private final double stickDeadzone;
    private final InputDeviceContext defaultContext = new InputDeviceContext();
    /** Delos: the player's own buttons for the stream menu as a USB controller sends them ([menuFlags]); 0: none. */
    private final int ownMenuButtons;
    /** The controller's Share is DELOS' own screenshot on every stream (owner, 2026-12-30), unless the player recorded it for the stream menu. */
    private final boolean shareIsScreenshot;
    /** Home is the host's from the press: a console's own button, or recorded for the stream menu, whose combination may be held long. */
    private final boolean homeFromThePress;
    private final GameGestures gestures;
    private final InputManager inputManager;
    private final Vibrator deviceVibrator;
    private final VibratorManager deviceVibratorManager;
    private final SensorManager deviceSensorManager;
    private final SceManager sceManager;
    // Delos: a wired Razer Kishi V3 Pro (XL) rumbles through its own haptics interface; null with "Device rumble" on
    private final com.limelight.binding.input.razer.RazerHapticsOutput.Hold razerHaptics;
    private final Handler mainThreadHandler;
    private final HandlerThread backgroundHandlerThread;
    private final Handler backgroundThreadHandler;
    /** The controllers that are there, seen last ({@link #countControllers}). */
    private volatile int controllers;
    private Runnable controllersListener;
    /** DELOS Geranos is over the stream, beside a controller too. */
    private volatile boolean touchControlsUp;
    // Written by stop() on the UI thread, read by the native rumble thread: without volatile that thread can keep
    // seeing false after stop() and start a rumble that nothing cancels any more
    private volatile boolean stopped = false;
    // Delos: the Full keyboard owns the controller while it is up (setInputSuspended)
    private volatile boolean inputSuspended = false;
    /** Whether the USB driver claims a wired DualSense for this stream ([setUsbClaimsDualSense]); null until set. */
    private volatile Boolean usbClaimsDualSense;
    /** The names of the USB devices the driver claims but does not drive ([deviceLeftToAndroid]). */
    private final java.util.Set<String> leftToAndroid = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final PreferenceConfiguration prefConfig;
    // The stream menu switches the rumble preset live, so the rumble playback follows
    // prefConfig.rumbleTranslatorEnabled/rumbleProfile at every rumble event instead of being fixed at construction.
    // Once a preset is chosen this can go back to a final field built in the constructor.
    private final Object rumbleLock = new Object();
    private volatile ActiveRumble activeRumble;
    // Diagnostics (docs/CONTROLLER_STATE.md)
    private final ControllerSendLog sendLog = new ControllerSendLog();
    private final MotionSendRate motionRate = new MotionSendRate();
    private static final long MOTION_RATE_INTERVAL_MS = 1000;
    // Background thread only
    private boolean motionRateScheduled;
    private long motionRateWindowStartMs;
    private final Runnable motionRateRunnable = this::logMotionRate;
    // Under inputLock
    private short currentControllers, initialControllers;

    public ControllerHandler(Activity activityContext, StreamConnection conn, GameGestures gestures, PreferenceConfiguration prefConfig) {
        this.activityContext = activityContext;
        this.conn = conn;
        this.gestures = gestures;
        this.prefConfig = prefConfig;
        final java.util.Set<Integer> recorded = com.limelight.shell.settings.StreamMenuSettings.additionalButtons(activityContext);
        this.ownMenuButtons = menuFlags(recorded);
        this.homeFromThePress = conn instanceof ConsoleConnection || recorded.contains(KeyEvent.KEYCODE_BUTTON_MODE);
        this.shareIsScreenshot = !recorded.contains(KeyEvent.KEYCODE_MEDIA_RECORD);
		
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            this.deviceVibratorManager = (VibratorManager) activityContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            this.deviceVibrator = (Vibrator) this.deviceVibratorManager.getDefaultVibrator();
        }
        else {
            this.deviceVibratorManager = null;
            this.deviceVibrator = (Vibrator) activityContext.getSystemService(Context.VIBRATOR_SERVICE);
        }
		
        this.deviceSensorManager = (SensorManager) activityContext.getSystemService(Context.SENSOR_SERVICE);
        this.inputManager = (InputManager) activityContext.getSystemService(Context.INPUT_SERVICE);
        this.mainThreadHandler = new Handler(Looper.getMainLooper());

        // Create a HandlerThread to process battery state updates. These can be slow enough
        // that they lead to ANRs if we do them on the main thread.
        this.backgroundHandlerThread = new HandlerThread("ControllerHandler");
        this.backgroundHandlerThread.start();
        this.backgroundThreadHandler = new Handler(backgroundHandlerThread.getLooper());

        this.sceManager = new SceManager(activityContext);
        this.sceManager.start();
        this.razerHaptics = prefConfig.enableDeviceRumble ? null
                : com.limelight.binding.input.razer.RazerHapticsOutput.acquire(activityContext);

        int deadzonePercentage = prefConfig.deadzonePercentage;

        controllers = countControllers(-1);

        this.stickDeadzone = (double)deadzonePercentage / 100.0;

        // Initialize the default context for events with no device
        defaultContext.leftStickXAxis = MotionEvent.AXIS_X;
        defaultContext.leftStickYAxis = MotionEvent.AXIS_Y;
        defaultContext.leftStickDeadzoneRadius = (float) stickDeadzone;
        defaultContext.rightStickXAxis = MotionEvent.AXIS_Z;
        defaultContext.rightStickYAxis = MotionEvent.AXIS_RZ;
        defaultContext.rightStickDeadzoneRadius = (float) stickDeadzone;
        defaultContext.leftTriggerAxis = MotionEvent.AXIS_BRAKE;
        defaultContext.rightTriggerAxis = MotionEvent.AXIS_GAS;
        defaultContext.hatXAxis = MotionEvent.AXIS_HAT_X;
        defaultContext.hatYAxis = MotionEvent.AXIS_HAT_Y;
        defaultContext.controllerNumber = (short) 0;
        defaultContext.assignedControllerNumber = true;
        defaultContext.external = false;

        // Some devices (GPD XD) have a back button which sends input events
        // with device ID == 0. This hits the default context which would normally
        // consume these. Instead, let's ignore them since that's probably the
        // most likely case.
        defaultContext.ignoreBack = true;

        // Get the initially attached set of gamepads. As each gamepad receives
        // its initial InputEvent, we will move these from this set onto the
        // currentControllers set which will allow them to properly unplug
        // if they are removed.
        initialControllers = getAttachedControllerMask(activityContext);

        // Register ourselves for input device notifications
        inputManager.registerInputDeviceListener(this, null);
    }

    private static InputDevice.MotionRange getMotionRangeForJoystickAxis(InputDevice dev, int axis) {
        InputDevice.MotionRange range;

        // First get the axis for SOURCE_JOYSTICK
        range = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        if (range == null) {
            // Now try the axis for SOURCE_GAMEPAD
            range = dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD);
        }

        return range;
    }

    /** How many controllers are there: built in, USB (Android's or our driver's) and Bluetooth. */
    public int getControllers() {
        return controllers;
    }

    /** No controller is there yet, but one is attached that our USB driver is about to run. */
    public boolean awaitsUsbController() {
        return controllers == 0 && prefConfig.usbDriver && awaitedUsbControllers(activityContext) > 0;
    }

    /** {@code listener} runs on the main thread each time {@link #getControllers} may have changed. */
    public void setControllersListener(Runnable listener) {
        controllersListener = listener;
    }

    /**
     * Counts the real controllers: input devices with a joystick's X and Y (no keyboard, remote, mouse, touchpad or fingerprint sensor that only
     * claims a gamepad's keys) and those our USB driver runs, which Android does not list meanwhile. {@code leaving}: a device on its way out.
     */
    private int countControllers(int leaving) {
        int count = usbDeviceContexts.all().length;
        for (int id : inputManager.getInputDeviceIds()) {
            InputDevice device = id == leaving ? null : inputManager.getInputDevice(id);
            if (device != null && !device.isVirtual() && hasJoystickAxes(device)) count++;
        }
        return count;
    }

    private void controllersMoved() {
        if (stopped) return;
        boolean played = touchControlsPlay();
        controllers = countControllers(-1);
        keepPlayerOne(played);
        if (controllersListener != null) controllersListener.run();
        refreshDeviceRumble();
    }

    /** DELOS Geranos came or went; it is player 1. */
    public void setTouchControlsUp(boolean up) {
        boolean played = touchControlsPlay();
        touchControlsUp = up;
        keepPlayerOne(played);
        refreshDeviceRumble();
    }

    /**
     * Where the touch controls {@code played} and give way to a controller without a number yet, player 1 is kept for it: the host would lose him
     * until the controller's first input.
     */
    private void keepPlayerOne(boolean played) {
        synchronized (inputLock) {
            if (played && !touchControlsPlay() && (currentControllers & 1) == 0 && numberedControllers() < controllers) {
                initialControllers |= 1;
            }
        }
    }

    private int numberedControllers() {
        int count = 0;
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (context.assignedControllerNumber && context.hasJoystickAxes) count++;
        }
        for (UsbDeviceContext context : usbDeviceContexts.all()) {
            if (context.assignedControllerNumber) count++;
        }
        return count;
    }

    /** Whether the touch controls play, or will as soon as the controller that left stays away. */
    private boolean touchControlsPlay() {
        return touchControlsUp || (prefConfig.geranos && (!prefConfig.geranosOnlyWithout || controllers == 0));
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        controllersMoved();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        // Before the host hears of it: where the touch controls follow, player 1 stays
        controllers = countControllers(deviceId);
        InputDeviceContext context = inputDeviceContexts.get(deviceId);
        if (context != null) {
            LimeLog.info("Removed controller: "+context.name+" ("+deviceId+")");
            release(context, inputDeviceContexts);
            context.destroy();
            if (context.assignedControllerNumber) refreshMotion(context.controllerNumber);
            padRemoved(context);
        }
        controllersMoved();
    }

    // This can happen when gaining/losing input focus with some devices.
    // Input devices that have a trackpad may gain/lose AXIS_RELATIVE_X/Y.
    @Override
    public void onInputDeviceChanged(int deviceId) {
        InputDevice device = inputManager.getInputDevice(deviceId);
        if (device == null) {
            return;
        }
        if (countControllers(-1) != controllers) controllersMoved();

        // If we don't have a context for this device, we don't need to update anything
        InputDeviceContext existingContext = inputDeviceContexts.get(deviceId);
        if (existingContext == null) {
            return;
        }

        LimeLog.info("Device changed: "+existingContext.name+" ("+deviceId+")");

        // Migrate the existing context into this new one by moving any stateful elements
        InputDeviceContext newContext = createInputDeviceContextForDevice(device);
        newContext.migrateContext(existingContext);
        inputDeviceContexts.put(newContext);
        // The new context knows no press of Guide, so its release would tell the host nothing
        if ((existingContext.inputMap & ControllerPacket.SPECIAL_BUTTON_FLAG) != 0) sendControllerInputPacket(newContext);

        diag(() -> "InputDeviceContext migrated device " + deviceId + " '" + existingContext.name + "' (context "
                + System.identityHashCode(existingContext) + " -> " + System.identityHashCode(newContext) + ") controller "
                + newContext.controllerNumber + ": held before the change buttons=0x"
                + String.format(java.util.Locale.ROOT, "%04x", existingContext.inputMap)
                + " (" + ControllerSendLog.describeButtons(existingContext.inputMap) + ") lt=" + (existingContext.leftTrigger & 0xFF)
                + " rt=" + (existingContext.rightTrigger & 0xFF) + ", buttons carried=0x"
                + String.format(java.util.Locale.ROOT, "%04x", newContext.inputMap) + " lt=" + (newContext.leftTrigger & 0xFF)
                + " rt=" + (newContext.rightTrigger & 0xFF)
                + (existingContext.inputMap != newContext.inputMap || existingContext.leftTrigger != newContext.leftTrigger
                        || existingContext.rightTrigger != newContext.rightTrigger ? " (held state NOT carried over)" : "")
                + ", motion sensors " + describeSensorSource(existingContext) + " -> " + describeSensorSource(newContext));
    }

    // One playback per effective rumble profile; see activeRumble.
    private final class ActiveRumble {
        final com.limelight.utils.RumbleTranslator.Profile profile;
        final com.limelight.utils.RumblePlayback playback;
        final com.limelight.utils.RumblePlayback devicePlayback;

        ActiveRumble(com.limelight.utils.RumbleTranslator.Profile profile) {
            this.profile = profile;
            this.playback = new com.limelight.utils.RumblePlayback(profile, prefConfig.controllerRumbleIntensity);
            this.devicePlayback = new com.limelight.utils.RumblePlayback(profile);
        }
    }

    /**
     * The playback for the rumble settings in effect right now, or null once the handler has stopped. Every Android
     * vibrator rumble goes through it, translation off included (the ORIGINAL profile is the game's rumble as it
     * sends it), so a rumble event that races stop() can never vibrate afterwards: RumblePlayback checks its own
     * stopped flag under the lock that also covers the vibrate call. A change of
     * prefConfig.rumbleTranslatorEnabled/rumbleProfile (the stream menu's live preset switch) takes effect on the
     * next rumble event: the old playback is stopped (its vibration cancelled) and a new one starts.
     */
    private com.limelight.utils.RumblePlayback rumblePlayback() {
        ActiveRumble active = activeRumble;
        if (active != null && active.profile == effectiveRumbleProfile()) {
            return active.playback;
        }
        return resyncRumblePlayback();
    }

    private com.limelight.utils.RumbleTranslator.Profile effectiveRumbleProfile() {
        return prefConfig.rumbleTranslatorEnabled ? prefConfig.rumbleProfile : com.limelight.utils.RumbleTranslator.ORIGINAL;
    }

    private com.limelight.utils.RumblePlayback resyncRumblePlayback() {
        synchronized (rumbleLock) {
            ActiveRumble active = activeRumble;
            if (stopped) {
                return active == null ? null : active.playback;
            }
            com.limelight.utils.RumbleTranslator.Profile profile = effectiveRumbleProfile();
            if (active != null && active.profile == profile) {
                return active.playback;
            }
            if (active != null) {
                active.playback.stop("rumble preset changed");
                active.devicePlayback.stop("rumble preset changed");
            }
            active = new ActiveRumble(profile);
            activeRumble = active;
            LimeLog.info("RumblePlayback started: translator " + (prefConfig.rumbleTranslatorEnabled ? "on" : "off")
                    + ", profile " + profile);
            return active.playback;
        }
    }

    /** Why the running rumble preset could not use its technique, or null. */
    public com.limelight.utils.RumbleProblem getRumbleProblem() {
        ActiveRumble active = activeRumble;
        if (active == null) return null;
        com.limelight.utils.RumbleProblem problem = active.playback.getProblem();
        return problem != null ? problem : active.devicePlayback.getProblem();
    }

    /**
     * Whether a game's rumble plays now on a vibrator Android drives. The device's motor plays one vibration at a time, so a tick of the
     * companion screen's touchpad would end a rumble that lasts until the game's next value.
     */
    public boolean isGameRumbling() {
        ActiveRumble active = activeRumble;
        return active != null && (active.playback.getLastAmplitude() > 0 || active.devicePlayback.getLastAmplitude() > 0);
    }

    /** The stream menu's live gain applies to held controller rumble, not emulated device vibration. */
    public void refreshRumbleIntensity() {
        ActiveRumble active = activeRumble;
        if (active != null) active.playback.setIntensity(prefConfig.controllerRumbleIntensity);
    }

    private void stopRumblePlayback() {
        synchronized (rumbleLock) {
            ActiveRumble active = activeRumble;
            if (active != null) {
                active.playback.stop("stream teardown (ControllerHandler.stop)");
                active.devicePlayback.stop("stream teardown (ControllerHandler.stop)");
            }
        }
    }

    private static String hex4(short value) {
        return String.format(java.util.Locale.ROOT, "%04x", value);
    }

    private static String rumbleObject(Object vibratorOrManager) {
        return Integer.toHexString(System.identityHashCode(vibratorOrManager));
    }

    // ---- Diagnostics (docs/CONTROLLER_STATE.md) ----

    /** A diagnostic must never take the stream down (one did on Android 13): a failure while building its line is logged as one warning. */
    private static void diag(java.util.function.Supplier<String> line) {
        try {
            LimeLog.info(line.get());
        } catch (RuntimeException e) {
            LimeLog.warning("Diagnostic line failed: " + e);
        }
    }

    private String describeSensorSource(InputDeviceContext context) {
        if (context.sensorManager == null) {
            return "none";
        }
        return context.sensorManager == deviceSensorManager ? "built-in device" : "input device";
    }

    /** The one place a controller state packet is handed to the connection; its ControllerSend line is written just before. Holds inputLock. */
    private void sendControllerState(short controllerNumber, int buttons, byte leftTrigger, byte rightTrigger,
                                     short leftStickX, short leftStickY, short rightStickX, short rightStickY) {
        try {
            String line = sendLog.onSend(controllerNumber, buttons, leftTrigger, rightTrigger,
                    leftStickX, leftStickY, rightStickX, rightStickY, SystemClock.elapsedRealtime());
            if (line != null) {
                LimeLog.info(line);
            }
        } catch (RuntimeException e) {
            LimeLog.warning("ControllerSend diagnostic failed: " + e);
        }
        final short mask = getActiveControllerMask();
        keepPlayers(controllerNumber, mask);
        conn.sendControllerInput(controllerNumber, mask, buttons,
                leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
    }

    /** The PC takes the pad of a player who left away, and makes one for a player it did not have. A console's requests are for the player himself. */
    private void keepPlayers(short playing, int mask) {
        knownPlayers = (knownPlayers | 1 << playing) & mask;
        if ((nintendoPads & ~mask) != 0) nintendoPads &= mask;
        keep(playStationPads, mask);
        if (conn instanceof ConsoleConnection) return;
        keep(gyroPlayers, mask);
        keep(accelPlayers, mask);
    }

    private static void keep(AtomicInteger players, int mask) {
        if ((players.get() & ~mask) != 0) players.updateAndGet(all -> all & mask);
    }

    /** Before a controller is announced: for a player the PC knows it keeps the pad it has. */
    private void announcing(short player, byte type) {
        final int bit = 1 << player;
        if ((knownPlayers & bit) == 0 && type == MoonBridge.LI_CTYPE_NINTENDO) {
            nintendoPads |= bit;
            // Back in a game that kept running the PC has asked already, for the pad it kept
            playStationPads.updateAndGet(pads -> pads & ~bit);
        }
        knownPlayers |= bit;
    }

    /** A motion event handed to the connection; counted for the MotionSend line. */
    private void sendMotion(short controllerNumber, byte motionType, float x, float y, float z) {
        motionRate.onHandedOver(controllerNumber, motionType,
                conn.sendControllerMotionEvent((byte) controllerNumber, motionType, x, y, z));
    }

    /** Bit n set: controller n has a gyro (or accelerometer) listener registered. */
    private int motionMask(boolean gyro) {
        int mask = 0;
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            mask |= motionBit(context, gyro);
        }
        for (UsbDeviceContext context : usbDeviceContexts.all()) {
            mask |= motionBit(context, gyro);
        }
        return mask;
    }

    private static int motionBit(InputDeviceContext context, boolean gyro) {
        if ((gyro ? context.gyroListener : context.accelListener) == null) {
            return 0;
        }
        return context.controllerNumber >= 0 && context.controllerNumber < MAX_GAMEPADS ? 1 << context.controllerNumber : 0;
    }

    /** Starts the once-per-second MotionSend line while a motion listener is registered; the line stops with the last listener. */
    private void startMotionRateLogging() {
        backgroundThreadHandler.post(() -> {
            if (!motionRateScheduled && !stopped) {
                motionRateScheduled = true;
                motionRateWindowStartMs = SystemClock.elapsedRealtime();
                backgroundThreadHandler.postDelayed(motionRateRunnable, MOTION_RATE_INTERVAL_MS);
            }
        });
    }

    private void logMotionRate() {
        long now = SystemClock.elapsedRealtime();
        int gyroMask = 0;
        int accelMask = 0;
        try {
            // The contexts are changed on the main thread; a race only costs this second's line
            gyroMask = motionMask(true);
            accelMask = motionMask(false);
            for (String line : motionRate.drainLines(now - motionRateWindowStartMs, gyroMask, accelMask)) {
                LimeLog.info(line);
            }
        } catch (RuntimeException e) {
            LimeLog.warning("MotionSend diagnostic failed: " + e);
        }
        motionRateWindowStartMs = now;
        if (!stopped && (gyroMask | accelMask) != 0) {
            backgroundThreadHandler.postDelayed(motionRateRunnable, MOTION_RATE_INTERVAL_MS);
        } else {
            motionRateScheduled = false;
        }
    }

    /** Where the rumble of a controller context goes, for the diagnostic log; the hash matches the output labels of RumblePlayback. */
    private String describeRumbleRoute(InputDeviceContext context) {
        if (context.vibratorManager != null) {
            return (context.quadVibrators ? "the quad" : "the dual") + " vibrators of the "
                    + (context.vibratorManager == deviceVibratorManager ? "device" : "input device")
                    + " (manager#" + rumbleObject(context.vibratorManager) + ")";
        }
        if (context.vibrator != null) {
            return "the " + (context.vibrator == deviceVibrator ? "device vibrator" : "input device's vibrator")
                    + " (single#" + rumbleObject(context.vibrator) + ")";
        }
        return "no vibrator (its rumble is dropped unless a fallback applies)";
    }

    public void stop() {
        if (stopped) {
            return;
        }

        // Stop new device contexts from being created or used
        stopped = true;
        backgroundThreadHandler.removeCallbacks(motionRateRunnable);
        stopRumblePlayback();
        synchronized (hapticsLock) {
            stopVoiceCoils();
            if (waveformHaptics != null) {
                waveformHaptics.close();
                waveformHaptics = null;
            }
        }

        // Unregister our input device callbacks
        inputManager.unregisterInputDeviceListener(this);

        for (InputDeviceContext deviceContext : inputDeviceContexts.all()) {
            deviceContext.destroy();
        }

        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            deviceContext.destroy();
        }
        // A tap's end or the emulated mouse may still wait for their time
        defaultContext.destroy();

        LimeLog.info("RumblePlayback teardown: ControllerHandler.stop() cancels the device vibrator single#"
                + rumbleObject(deviceVibrator));
        deviceVibrator.cancel();
        // After the playback stop above (which queued the silent frame): give the Kishi back (its interface is released with the
        // last hold)
        if (razerHaptics != null) {
            razerHaptics.close();
        }
    }

    public void destroy() {
        if (!stopped) {
            stop();
        }

        sceManager.stop();
        backgroundHandlerThread.quit();
    }

    public void disableSensors() {
        int turning = 0;
        synchronized (sensorLock) {
            sensorsPaused = true;
            for (InputDeviceContext deviceContext : inputDeviceContexts.all()) if (deviceContext.disableSensors()) turning |= 1 << deviceContext.controllerNumber;
            for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) if (deviceContext.disableSensors()) turning |= 1 << deviceContext.controllerNumber;
        }
        // Send a gyro event to ensure the virtual controller is stationary
        for (int i = 0; i < MAX_GAMEPADS; i++) {
            if ((turning & 1 << i) != 0) conn.sendControllerMotionEvent((byte) i, MoonBridge.LI_MOTION_TYPE_GYRO, 0.f, 0.f, 0.f);
        }
    }

    public void enableSensors() {
        if (stopped) {
            return;
        }

        synchronized (sensorLock) { sensorsPaused = false; }
        for (InputDeviceContext deviceContext : inputDeviceContexts.all()) deviceContext.enableSensors();
        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) deviceContext.enableSensors();
    }

    private static boolean hasJoystickAxes(InputDevice device) {
        return (device.getSources() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
                getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_X) != null &&
                getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_Y) != null;
    }

    private static boolean hasGamepadButtons(InputDevice device) {
        return (device.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
    }

    public static boolean isGameControllerDevice(InputDevice device) {
        if (device == null) {
            return true;
        }

        if (hasJoystickAxes(device) || hasGamepadButtons(device)) {
            // Has real joystick axes or gamepad buttons
            return true;
        }

        // HACK for https://issuetracker.google.com/issues/163120692
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
            if (device.getId() == -1) {
                // This "virtual" device could be input from any of the attached devices.
                // Look to see if any gamepads are connected.
                int[] ids = InputDevice.getDeviceIds();
                for (int id : ids) {
                    InputDevice dev = InputDevice.getDevice(id);
                    if (dev == null) {
                        // This device was removed during enumeration
                        continue;
                    }

                    // If there are any gamepad devices connected, we'll
                    // report that this virtual device is a gamepad.
                    if (hasJoystickAxes(dev) || hasGamepadButtons(dev)) {
                        return true;
                    }
                }
            }
        }

        // Otherwise, we'll try anything that claims to be a non-alphabetic keyboard
        return device.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC;
    }

    /** The attached USB controllers that only our driver runs, as long as it has not started them. */
    public static int awaitedUsbControllers(Context context) {
        int count = 0;
        UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usbManager != null) {
            for (UsbDevice dev : usbManager.getDeviceList().values()) {
                // We explicitly check not to claim devices that appear as InputDevices
                // otherwise we will double count them.
                if (UsbDriverService.shouldClaimDevice(dev, false, false) &&
                        !UsbDriverService.isRecognizedInputDevice(dev)) {
                    LimeLog.info("Counting UsbDevice: "+dev.getDeviceName());
                    count++;
                }
            }
        }
        return count;
    }

    public static short getAttachedControllerMask(Context context) {
        int count = 0;
        short mask = 0;

        // Count all input devices that are gamepads
        InputManager im = (InputManager) context.getSystemService(Context.INPUT_SERVICE);
        for (int id : im.getInputDeviceIds()) {
            InputDevice dev = im.getInputDevice(id);
            if (dev == null) {
                continue;
            }

            if (hasJoystickAxes(dev)) {
                LimeLog.info("Counting InputDevice: "+dev.getName());
                mask |= 1 << count++;
            }
        }

        // Count all USB devices that match our drivers
        if (PreferenceConfiguration.readPreferences(context).usbDriver) {
            for (int i = awaitedUsbControllers(context); i > 0; i--) {
                mask |= 1 << count++;
            }
        }

        if (PreferenceConfiguration.readPreferences(context).geranos) {
            LimeLog.info("Counting OSC gamepad");
            mask |= 1;
        }

        LimeLog.info("Enumerated "+count+" gamepads");
        return mask;
    }

    /**
     * Delos: while the Full keyboard is up the physical controllers drive the keyboard, not the game. Starting and ending
     * the suspension lets go of everything they hold (a neutral packet each, which also ends a mouse emulation click);
     * while it lasts no controller state reaches the host (the on-screen gamepad is not a physical controller and keeps going).
     */
    public void setInputSuspended(boolean suspended) {
        synchronized (inputLock) {
            if (inputSuspended == suspended) return;
            releaseHeld();
            inputSuspended = false;
            for (InputDeviceContext context : inputDeviceContexts.all()) clearControllerState(context);
            for (UsbDeviceContext context : usbDeviceContexts.all()) clearControllerState(context);
            for (InputDeviceContext context : inputDeviceContexts.all()) sendNeutralPacket(context);
            for (UsbDeviceContext context : usbDeviceContexts.all()) sendNeutralPacket(context);
            inputSuspended = suspended;
        }
    }

    private void clearControllerState(GenericControllerContext context) {
        context.inputMap = 0;
        context.leftTrigger = 0;
        context.rightTrigger = 0;
        context.leftStickX = 0;
        context.leftStickY = 0;
        context.rightStickX = 0;
        context.rightStickY = 0;
    }

    private void sendNeutralPacket(GenericControllerContext context) {
        // A controller the host never heard of has nothing to release
        if (context.assignedControllerNumber) {
            sendControllerInputPacket(context);
        }
    }

    /** A controller leaves: the host hears what its player holds without it, and no later state counts it any more. */
    private <T extends InputDeviceContext> void release(T context, Contexts<T> from) {
        synchronized (inputLock) {
            from.remove(context.id);
            // If we reserved a controller number, remove that reservation
            if (context.reservedControllerNumber) {
                LimeLog.info("Controller number "+context.controllerNumber+" is now available");
                currentControllers &= ~(1 << context.controllerNumber);
            }

            // While the host still has its player
            releaseTouches(context);

            // If this device sent data as a gamepad, tell the host without it. This must follow the clearing of the currentControllers entry, so
            // a player who has nothing else to play with is removed on the server PC
            if (context.assignedControllerNumber) sendPlayerState(context.controllerNumber);
        }
    }

    /**
     * Lifts the touchpad fingers of [context], which has gone or whose input goes elsewhere: their own lift never gets here. One that another
     * controller of the same player holds too stays that controller's. What the fingers still do until they come down anew is not the host's.
     */
    private void releaseTouches(InputDeviceContext context) {
        for (int i = 0; i < context.touches.size(); i++) {
            final int finger = context.touches.keyAt(i);
            boolean held = false;
            for (InputDeviceContext other : inputDeviceContexts.all()) {
                held |= other != context && other.controllerNumber == context.controllerNumber && other.touches.indexOfKey(finger) >= 0;
            }
            final PointF at = context.touches.valueAt(i);
            if (!held) conn.sendControllerTouchEvent((byte) context.controllerNumber, MoonBridge.LI_TOUCH_EVENT_UP, finger, at.x, at.y, 0);
            context.touchesKept |= 1 << finger;
        }
        context.touches.clear();
    }

    private boolean isAssociatedJoystick(InputDevice originalDevice, InputDevice possibleAssociatedJoystick) {
        if (possibleAssociatedJoystick == null) {
            return false;
        }

        // This can't be an associated joystick if it's not a joystick
        if ((possibleAssociatedJoystick.getSources() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) {
            return false;
        }

        // Make sure the device names *don't* match in order to prevent us from accidentally matching
        // on another of the exact same device.
        if (possibleAssociatedJoystick.getName().equals(originalDevice.getName())) {
            return false;
        }

        // Make sure the descriptor matches. This can match in cases where two of the exact same
        // input device are connected, so we perform the name check to exclude that case.
        if (!possibleAssociatedJoystick.getDescriptor().equals(originalDevice.getDescriptor())) {
            return false;
        }

        return true;
    }

    // Called before sending input but after we've determined that this
    // is definitely a controller (not a keyboard, mouse, or something else)
    private void assignControllerNumberIfNeeded(GenericControllerContext context) {
        if (context.assignedControllerNumber) {
            return;
        }

        if (context instanceof InputDeviceContext) {
            InputDeviceContext devContext = (InputDeviceContext) context;

            if (context instanceof UsbDeviceContext) {
                if (prefConfig.multiController) {
                    LimeLog.info("Reserving the next available controller number for USB device");
                    for (short i = 0; i < MAX_GAMEPADS; i++) {
                        if ((currentControllers & (1 << i)) == 0) {
                            // Found an unused controller value
                            currentControllers |= (1 << i);

                            // Take this value out of the initial gamepad set
                            initialControllers &= ~(1 << i);

                            context.controllerNumber = i;
                            context.reservedControllerNumber = true;
                            break;
                        }
                    }
                }
                else {
                    LimeLog.info("Not reserving a controller number");
                    context.controllerNumber = 0;
                }

                // If the gamepad doesn't have motion sensors, use the on-device sensors as a fallback for player 1
                if (prefConfig.gamepadMotionSensorsFallbackToDevice && context.controllerNumber == 0 && (prefConfig.forceMotionSensorsFallbackToDevice || devContext.sensorManager == null)) {
                    devContext.sensorManager = deviceSensorManager;
                }
            } else {

                LimeLog.info(devContext.name+" ("+context.id+") needs a controller number assigned");
                if (!devContext.external) {
                    LimeLog.info("Built-in buttons hardcoded as controller 0");
                    context.controllerNumber = 0;
                }
                else if (prefConfig.multiController && devContext.hasJoystickAxes) {
                    LimeLog.info("Reserving the next available controller number");
                    for (short i = 0; i < MAX_GAMEPADS; i++) {
                        if ((currentControllers & (1 << i)) == 0) {
                            // Found an unused controller value
                            currentControllers |= (1 << i);

                            // Take this value out of the initial gamepad set
                            initialControllers &= ~(1 << i);

                            context.controllerNumber = i;
                            context.reservedControllerNumber = true;
                            break;
                        }
                    }
                }
                else if (!devContext.hasJoystickAxes) {
                    // If this device doesn't have joystick axes, it may be an input device associated
                    // with another joystick (like a PS4 touchpad). We'll propagate that joystick's
                    // controller number to this associated device.

                    context.controllerNumber = 0;

                    // For the DS4 case, the associated joystick is the next device after the touchpad.
                    // We'll try the opposite case too, just to be a little future-proof.
                    InputDevice associatedDevice = InputDevice.getDevice(devContext.id + 1);
                    if (!isAssociatedJoystick(devContext.inputDevice, associatedDevice)) {
                        associatedDevice = InputDevice.getDevice(devContext.id - 1);
                        if (!isAssociatedJoystick(devContext.inputDevice, associatedDevice)) {
                            LimeLog.info("No associated joystick device found");
                            associatedDevice = null;
                        }
                    }

                    if (associatedDevice != null) {
                        InputDeviceContext associatedDeviceContext = inputDeviceContexts.get(associatedDevice.getId());

                        // Create a new context for the associated device if one doesn't exist
                        if (associatedDeviceContext == null) {
                            associatedDeviceContext = createInputDeviceContextForDevice(associatedDevice);
                            inputDeviceContexts.put(associatedDeviceContext);
                        }

                        // Assign a controller number for the associated device if one isn't assigned
                        if (!associatedDeviceContext.assignedControllerNumber) {
                            assignControllerNumberIfNeeded(associatedDeviceContext);
                        }

                        // Propagate the associated controller number
                        context.controllerNumber = associatedDeviceContext.controllerNumber;

                        LimeLog.info("Propagated controller number from "+associatedDeviceContext.name);
                    }
                }
                else {
                    LimeLog.info("Not reserving a controller number");
                    context.controllerNumber = 0;
                }

                // If the gamepad doesn't have motion sensors, use the on-device sensors as a fallback for player 1
                if (prefConfig.gamepadMotionSensorsFallbackToDevice && context.controllerNumber == 0 && (prefConfig.forceMotionSensorsFallbackToDevice || devContext.sensorManager == null)) {
                    devContext.sensorManager = deviceSensorManager;
                }
            }
        }

        LimeLog.info("Assigned as controller "+context.controllerNumber);
        context.assignedControllerNumber = true;

        // Report attributes of this new controller to the host
        context.sendControllerArrival();
        // A player the host kept: it does not ask for his motion again
        if (((gyroPlayers.get() | accelPlayers.get()) & 1 << context.controllerNumber) != 0) {
            backgroundThreadHandler.post(((InputDeviceContext) context).enableSensorRunnable);
        }
    }

    private UsbDeviceContext createUsbDeviceContextForDevice(AbstractController device) {
        UsbDeviceContext context = new UsbDeviceContext();

        context.id = device.getControllerId();
        context.device = device;
        context.external = true;

        context.vendorId = device.getVendorId();
        context.productId = device.getProductId();

        context.leftStickDeadzoneRadius = (float) stickDeadzone;
        context.rightStickDeadzoneRadius = (float) stickDeadzone;
        context.triggerDeadzone = 0.13f;

        return context;
    }

    /**
     * The pad's type (PadArrival.type): some firmwares re-create a controller under their own vendor id and keep only its name (a
     * Bluetooth DualSense as "DualSense Wireless Controller" 2020:0111 in the AYN Odin's TV mode, verified 2026-11-27); otherwise
     * SDL's controller type list decides.
     */
    private static byte controllerType(InputDevice dev) {
        return PadArrival.type(dev.getVendorId(), dev.getName(), () -> MoonBridge.guessControllerType(dev.getVendorId(), dev.getProductId()));
    }

    private static boolean hasButtonUnderTouchpad(InputDevice dev, byte type) {
        // It has to have a touchpad to have a button under it
        if ((dev.getSources() & InputDevice.SOURCE_TOUCHPAD) != InputDevice.SOURCE_TOUCHPAD) {
            return false;
        }

        // Landroid/view/InputDevice;->hasButtonUnderPad()Z is blocked after O
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.O) {
            try {
                return (Boolean) dev.getClass().getMethod("hasButtonUnderPad").invoke(dev);
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            } catch (ClassCastException e) {
                e.printStackTrace();
            }
        }

        // We can't use the platform API, so we'll have to just guess based on the gamepad type.
        // If this is a PlayStation controller with a touchpad, we know it has a clickpad.
        return type == MoonBridge.LI_CTYPE_PS;
    }

    private static boolean isExternal(InputDevice dev) {
        // The ASUS Tinker Board inaccurately reports Bluetooth gamepads as internal,
        // causing shouldIgnoreBack() to believe it should pass through back as a
        // navigation event for any attached gamepads.
        if (Build.MODEL.equals("Tinker Board")) {
            return true;
        }

        String deviceName = dev.getName();
        if (deviceName.contains("gpio") || // This is the back button on Shield portable consoles
                deviceName.contains("joy_key") || // These are the gamepad buttons on the Archos Gamepad 2
                deviceName.contains("keypad") || // These are gamepad buttons on the XPERIA Play
                deviceName.equalsIgnoreCase("NVIDIA Corporation NVIDIA Controller v01.01") || // Gamepad on Shield Portable
                deviceName.equalsIgnoreCase("NVIDIA Corporation NVIDIA Controller v01.02") || // Gamepad on Shield Portable (?)
                deviceName.equalsIgnoreCase("GR0006") // Gamepad on Logitech G Cloud
        )
        {
            LimeLog.info(dev.getName()+" is internal by hardcoded mapping");
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Landroid/view/InputDevice;->isExternal()Z is officially public on Android Q
            return dev.isExternal();
        }
        else {
            try {
                // Landroid/view/InputDevice;->isExternal()Z is on the light graylist in Android P
                return (Boolean)dev.getClass().getMethod("isExternal").invoke(dev);
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            } catch (ClassCastException e) {
                e.printStackTrace();
            }
        }

        // Answer true if we don't know
        return true;
    }

    private boolean shouldIgnoreBack(InputDevice dev) {
        String devName = dev.getName();

        // The Serval has a Select button but the framework doesn't
        // know about that because it uses a non-standard scancode.
        if (devName.contains("Razer Serval")) {
            return true;
        }

        // Classify this device as a remote by name if it has no joystick axes
        if (!hasJoystickAxes(dev) && devName.toLowerCase().contains("remote")) {
            return true;
        }

        // Otherwise, dynamically try to determine whether we should allow this
        // back button to function for navigation.
        //
        // First, check if this is an internal device we're being called on.
        if (!isExternal(dev)) {
            InputManager im = (InputManager) activityContext.getSystemService(Context.INPUT_SERVICE);

            boolean foundInternalGamepad = false;
            boolean foundInternalSelect = false;
            for (int id : im.getInputDeviceIds()) {
                InputDevice currentDev = im.getInputDevice(id);

                // Ignore external devices
                if (currentDev == null || isExternal(currentDev)) {
                    continue;
                }

                // Note that we are explicitly NOT excluding the current device we're examining here,
                // since the other gamepad buttons may be on our current device and that's fine.
                if (currentDev.hasKeys(KeyEvent.KEYCODE_BUTTON_SELECT)[0]) {
                    foundInternalSelect = true;
                }

                // We don't check KEYCODE_BUTTON_A here, since the Shield Android TV has a
                // virtual mouse device that claims to have KEYCODE_BUTTON_A. Instead, we rely
                // on the SOURCE_GAMEPAD flag to be set on gamepad devices.
                if (hasGamepadButtons(currentDev)) {
                    foundInternalGamepad = true;
                }
            }

            return internalBackIsSystems(foundInternalGamepad, foundInternalSelect, com.limelight.shell.ui.TvDevice.isTvDevice(activityContext));
        }
        else {
            // For external devices, we want to pass through the back button if the device
            // has no gamepad axes or gamepad buttons.
            return !hasJoystickAxes(dev) && !hasGamepadButtons(dev);
        }
    }

    /**
     * Whether the Back key of the device itself is left to the system, which opens the stream menu with it: on a phone, and on a TV, whose
     * remote it is. Delos: a handheld's own Back is the stream's button (owner, 2026-12-28), with an internal Select or without one.
     */
    static boolean internalBackIsSystems(boolean internalGamepad, boolean internalSelect, boolean tv) {
        return !internalGamepad || internalSelect && tv;
    }

    /** Delos: a handheld's Back key from an input device of its own, which has no other button of a controller (gpio-keys). */
    public boolean isHandheldBack(KeyEvent event) {
        InputDevice device = event.getDevice();
        return event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getDeviceId() > 0 && device != null && !isExternal(device) && !shouldIgnoreBack(device);
    }

    private InputDeviceContext createInputDeviceContextForDevice(InputDevice dev) {
        InputDeviceContext context = new InputDeviceContext();
        String devName = dev.getName();

        LimeLog.info("Creating controller context for device: "+devName);
        LimeLog.info("Vendor ID: " + dev.getVendorId());
        LimeLog.info("Product ID: "+dev.getProductId());
        LimeLog.info(dev.toString());

        context.inputDevice = dev;
        context.name = devName;
        context.id = dev.getId();
        context.external = isExternal(dev);

        context.vendorId = dev.getVendorId();
        context.productId = dev.getProductId();

        // These aren't always present in the Android key layout files, so they won't show up
        // in our normal InputDevice.hasKeys() probing.
        context.hasPaddles = MoonBridge.guessControllerHasPaddles(context.vendorId, context.productId);
        context.hasShare = MoonBridge.guessControllerHasShareButton(context.vendorId, context.productId);

        if (prefConfig.enableDeviceRumble) {
            context.vibrator = deviceVibrator;
        } else {
            // Try to use the InputDevice's associated vibrators first
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasQuadAmplitudeControlledRumbleVibrators(dev.getVibratorManager())) {
                context.vibratorManager = dev.getVibratorManager();
                context.quadVibrators = true;
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasDualAmplitudeControlledRumbleVibrators(dev.getVibratorManager())) {
                context.vibratorManager = dev.getVibratorManager();
                context.quadVibrators = false;
            }
            else if (dev.getVibrator().hasVibrator()) {
                context.vibrator = dev.getVibrator();
            }
            else if (!context.external) {
                // If this is an internal controller, try to use the device's vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasQuadAmplitudeControlledRumbleVibrators(deviceVibratorManager)) {
                    context.vibratorManager = deviceVibratorManager;
                    context.quadVibrators = true;
                }
                else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasDualAmplitudeControlledRumbleVibrators(deviceVibratorManager)) {
                    context.vibratorManager = deviceVibratorManager;
                    context.quadVibrators = false;
                }
                else if (deviceVibrator.hasVibrator()) {
                    context.vibrator = deviceVibrator;
                }
            }
        }
        // Volume keys, a remote or a handheld's Back are no gamepad the game could rumble: the device's motor is not theirs
        context.keysOnly = !hasJoystickAxes(dev) && !hasGamepadButtons(dev);
        if (context.keysOnly) {
            context.vibratorManager = null;
            context.quadVibrators = false;
            context.vibrator = null;
        }
        LimeLog.info("RumblePlayback route: controller context '" + devName + "' (input device " + dev.getId()
                + ", external=" + context.external + ", enableDeviceRumble=" + prefConfig.enableDeviceRumble
                + ") rumbles via " + describeRumbleRoute(context));
        // On Android 12, we can try to use the InputDevice's sensors. This may not work if the
        // Linux kernel version doesn't have motion sensor support, which is common for third-party
        // gamepads.
        //
        // Android 12 has a bug that causes InputDeviceSensorManager to cause a NPE on a background
        // thread due to bad error checking in InputListener callbacks. InputDeviceSensorManager is
        // created upon the first call to InputDevice.getSensorManager(), so we avoid calling this
        // on Android 12 unless we have a gamepad that could plausibly have motion sensors.
        // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
        // A pad that is not a PlayStation pad uses its sensors only with "Gyroscope on other gamepads" (PadArrival.ownMotion): its
        // motion would make the PC show it as a PlayStation pad
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if ((Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || context.vendorId == 0x054c || context.vendorId == 0x057e) && // Sony or Nintendo
                    PadArrival.ownMotion(controllerType(dev), prefConfig.gamepadMotionSensors, prefConfig.gamepadMotionOtherPads)) {
                if (dev.getSensorManager().getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null || dev.getSensorManager().getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
                    context.sensorManager = dev.getSensorManager();
                }
            }
        }

        // Check if this device has a usable RGB LED and cache that result
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (Light light : dev.getLightsManager().getLights()) {
                if (light.hasRgbControl()) {
                    context.hasRgbLed = true;
                    break;
                }
            }

            // Light.hasRgbControl() was totally broken prior to Android 14.
            // It always returned true because LIGHT_CAPABILITY_RGB was defined as 0,
            // so we will just guess RGB is supported if it's a PlayStation controller.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && context.vendorId != 0x054c) {
                context.hasRgbLed = false;
            }
        }

        // Detect if the gamepad has Mode and Select buttons according to the Android key layouts.
        // We do this first because other codepaths below may override these defaults.
        boolean[] buttons = dev.hasKeys(KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BACK, 0);
        context.hasMode = buttons[0];
        context.hasSelect = buttons[1] || buttons[2];

        context.touchpadXRange = dev.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_TOUCHPAD);
        context.touchpadYRange = dev.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_TOUCHPAD);
        context.touchpadPressureRange = dev.getMotionRange(MotionEvent.AXIS_PRESSURE, InputDevice.SOURCE_TOUCHPAD);

        context.leftStickXAxis = MotionEvent.AXIS_X;
        context.leftStickYAxis = MotionEvent.AXIS_Y;
        if (getMotionRangeForJoystickAxis(dev, context.leftStickXAxis) != null &&
                getMotionRangeForJoystickAxis(dev, context.leftStickYAxis) != null) {
            // This is a gamepad
            context.hasJoystickAxes = true;
        }

        // This is hack to deal with the Nvidia Shield's modifications that causes the DS4 clickpad
        // to work as a duplicate Select button instead of a unique button we can handle separately.
        context.isDualShockStandaloneTouchpad =
                context.vendorId == 0x054c && // Sony
                devName.endsWith(" Touchpad") &&
                dev.getSources() == (InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_MOUSE);

        InputDevice.MotionRange leftTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_LTRIGGER);
        InputDevice.MotionRange rightTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RTRIGGER);
        InputDevice.MotionRange brakeRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_BRAKE);
        InputDevice.MotionRange gasRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_GAS);
        InputDevice.MotionRange throttleRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_THROTTLE);
        if (leftTriggerRange != null && rightTriggerRange != null)
        {
            // Some controllers use LTRIGGER and RTRIGGER (like Ouya)
            context.leftTriggerAxis = MotionEvent.AXIS_LTRIGGER;
            context.rightTriggerAxis = MotionEvent.AXIS_RTRIGGER;
        }
        else if (brakeRange != null && gasRange != null)
        {
            // Others use GAS and BRAKE (like Moga)
            context.leftTriggerAxis = MotionEvent.AXIS_BRAKE;
            context.rightTriggerAxis = MotionEvent.AXIS_GAS;
        }
        else if (brakeRange != null && throttleRange != null)
        {
            // Others use THROTTLE and BRAKE (like Xiaomi)
            context.leftTriggerAxis = MotionEvent.AXIS_BRAKE;
            context.rightTriggerAxis = MotionEvent.AXIS_THROTTLE;
        }
        else
        {
            InputDevice.MotionRange rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX);
            InputDevice.MotionRange ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY);
            if (rxRange != null && ryRange != null && devName != null) {
                if (dev.getVendorId() == 0x054c) { // Sony
                    if (dev.hasKeys(KeyEvent.KEYCODE_BUTTON_C)[0]) {
                        LimeLog.info("Detected non-standard DualShock 4 mapping");
                        context.isNonStandardDualShock4 = true;
                    } else {
                        LimeLog.info("Detected DualShock 4 (Linux standard mapping)");
                        context.usesLinuxGamepadStandardFaceButtons = true;
                    }
                }

                if (context.isNonStandardDualShock4) {
                    // The old DS4 driver uses RX and RY for triggers
                    context.leftTriggerAxis = MotionEvent.AXIS_RX;
                    context.rightTriggerAxis = MotionEvent.AXIS_RY;

                    // DS4 has Select and Mode buttons (possibly mapped non-standard)
                    context.hasSelect = true;
                    context.hasMode = true;
                }
                else {
                    // If it's not a non-standard DS4 controller, it's probably an Xbox controller or
                    // other sane controller that uses RX and RY for right stick and Z and RZ for triggers.
                    context.rightStickXAxis = MotionEvent.AXIS_RX;
                    context.rightStickYAxis = MotionEvent.AXIS_RY;

                    // While it's likely that Z and RZ are triggers, we may have digital trigger buttons
                    // instead. We must check that we actually have Z and RZ axes before assigning them.
                    if (getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z) != null &&
                            getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ) != null) {
                        context.leftTriggerAxis = MotionEvent.AXIS_Z;
                        context.rightTriggerAxis = MotionEvent.AXIS_RZ;
                    }
                }

                // Triggers always idle negative on axes that are centered at zero
                context.triggersIdleNegative = true;
            }
        }

        if (context.rightStickXAxis == -1 && context.rightStickYAxis == -1) {
            InputDevice.MotionRange zRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z);
            InputDevice.MotionRange rzRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ);

            // Most other controllers use Z and RZ for the right stick
            if (zRange != null && rzRange != null) {
                context.rightStickXAxis = MotionEvent.AXIS_Z;
                context.rightStickYAxis = MotionEvent.AXIS_RZ;
            }
            else {
                InputDevice.MotionRange rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX);
                InputDevice.MotionRange ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY);

                // Try RX and RY now
                if (rxRange != null && ryRange != null) {
                    context.rightStickXAxis = MotionEvent.AXIS_RX;
                    context.rightStickYAxis = MotionEvent.AXIS_RY;
                }
            }
        }

        // Some devices have "hats" for d-pads
        InputDevice.MotionRange hatXRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_X);
        InputDevice.MotionRange hatYRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_Y);
        if (hatXRange != null && hatYRange != null) {
            context.hatXAxis = MotionEvent.AXIS_HAT_X;
            context.hatYAxis = MotionEvent.AXIS_HAT_Y;
        }

        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            context.leftStickDeadzoneRadius = (float) stickDeadzone;
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            context.rightStickDeadzoneRadius = (float) stickDeadzone;
        }

        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            InputDevice.MotionRange ltRange = getMotionRangeForJoystickAxis(dev, context.leftTriggerAxis);
            InputDevice.MotionRange rtRange = getMotionRangeForJoystickAxis(dev, context.rightTriggerAxis);

            // It's important to have a valid deadzone so controller packet batching works properly
            context.triggerDeadzone = Math.max(Math.abs(ltRange.getFlat()), Math.abs(rtRange.getFlat()));

            // For triggers without (valid) deadzones, we'll use 13% (around XInput's default)
            if (context.triggerDeadzone < 0.13f ||
                context.triggerDeadzone > 0.30f)
            {
                context.triggerDeadzone = 0.13f;
            }
        }

        // The ADT-1 controller needs a similar fixup to the ASUS Gamepad
        if (dev.getVendorId() == 0x18d1 && dev.getProductId() == 0x2c40) {
            context.backIsStart = true;
            context.modeIsSelect = true;
            context.triggerDeadzone = 0.30f;
            context.hasSelect = true;
            context.hasMode = false;
        }

        context.ignoreBack = shouldIgnoreBack(dev);

        if (devName != null) {
            // For the Nexus Player (and probably other ATV devices), we should
            // use the back button as start since it doesn't have a start/menu button
            // on the controller
            if (devName.contains("ASUS Gamepad")) {
                boolean[] hasStartKey = dev.hasKeys(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU, 0);
                if (!hasStartKey[0] && !hasStartKey[1]) {
                    context.backIsStart = true;
                    context.modeIsSelect = true;
                    context.hasSelect = true;
                    context.hasMode = false;
                }

                // The ASUS Gamepad has triggers that sit far forward and are prone to false presses
                // so we increase the deadzone on them to minimize this
                context.triggerDeadzone = 0.30f;
            }
            // SHIELD controllers will use small stick deadzones
            else if (devName.contains("SHIELD") || devName.contains("NVIDIA Controller")) {
                // The big Nvidia button on the Shield controllers acts like a Search button. It
                // summons the Google Assistant on the Shield TV. On my Pixel 4, it seems to do
                // nothing, so we can hijack it to act like a mode button.
                if (devName.contains("NVIDIA Controller v01.03") || devName.contains("NVIDIA Controller v01.04")) {
                    context.searchIsMode = true;
                    context.hasMode = true;
                }
            }
            // The Serval has a couple of unknown buttons that are start and select. It also has
            // a back button which we want to ignore since there's already a select button.
            else if (devName.contains("Razer Serval")) {
                context.isServal = true;

                // Serval has Select and Mode buttons (possibly mapped non-standard)
                context.hasMode = true;
                context.hasSelect = true;
            }
            // The Xbox One S Bluetooth controller has some mappings that need fixing up.
            // However, Microsoft released a firmware update with no change to VID/PID
            // or device name that fixed the mappings for Android. Since there's
            // no good way to detect this, we'll use the presence of GAS/BRAKE axes
            // that were added in the latest firmware. If those are present, the only
            // required fixup is ignoring the select button.
            else if (devName.equals("Xbox Wireless Controller")) {
                if (gasRange == null) {
                    context.isNonStandardXboxBtController = true;

                    // Xbox One S has Select and Mode buttons (possibly mapped non-standard)
                    context.hasMode = true;
                    context.hasSelect = true;
                }
            }
        }

        // Thrustmaster Score A gamepad home button reports directly to android as
        // KEY_HOMEPAGE event on another event channel
        if (dev.getVendorId() == 0x044f && dev.getProductId() == 0xb328) {
            context.hasMode = false;
        }

        LimeLog.info("Analog stick deadzone: "+context.leftStickDeadzoneRadius+" "+context.rightStickDeadzoneRadius);
        LimeLog.info("Trigger deadzone: "+context.triggerDeadzone);

        return context;
    }

    private InputDeviceContext getContextForEvent(InputEvent event) {
        // Don't return a context if we're stopped
        if (stopped) {
            return null;
        }
        else if (event.getDeviceId() == 0) {
            // Unknown devices use the default context
            return defaultContext;
        }
        else if (event.getDevice() == null) {
            // During device removal, sometimes we can get events after the
            // input device has been destroyed. In this case we'll see a
            // != 0 device ID but no device attached.
            return null;
        }

        // HACK for https://issuetracker.google.com/issues/163120692
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
            if (event.getDeviceId() == -1) {
                return defaultContext;
            }
        }

        // Return the existing context if it exists
        InputDeviceContext context = inputDeviceContexts.get(event.getDeviceId());
        if (context != null) {
            return context;
        }

        // Otherwise create a new context
        context = createInputDeviceContextForDevice(event.getDevice());
        if (event instanceof KeyEvent && isHandheldBack((KeyEvent) event) && !isGameControllerDevice(event.getDevice())) {
            // Delos: a key of the handheld, no controller of its own: it plays as player 1 without an arrival
            context.controllerNumber = 0;
            context.assignedControllerNumber = true;
        }
        inputDeviceContexts.put(context);

        return context;
    }

    /** The trigger pulled farther (unsigned). */
    private static byte stronger(byte a, byte b) { return (a & 0xFF) > (b & 0xFF) ? a : b; }

    private short maxByMagnitude(short a, short b) {
        int absA = Math.abs(a);
        int absB = Math.abs(b);
        if (absA > absB) {
            return a;
        }
        else {
            return b;
        }
    }

    /** A handheld's own controls have played: they are player 1 without a reserved number, so a gamepad that shared it and leaves takes it with it. */
    private boolean ownControlsPlay() {
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (context.assignedControllerNumber && !context.external && context.hasJoystickAxes) return true;
        }
        return false;
    }

    private short getActiveControllerMask() {
        if (prefConfig.multiController) {
            return (short)(currentControllers | initialControllers | (touchControlsPlay() || ownControlsPlay() ? 1 : 0));
        }
        else {
            // Only Player 1 is active with multi-controller disabled
            return 1;
        }
    }

    /**
     * Whether [keyCode] is a gamepad's Select that the Shield TV ([model]) reports as Back (#293): only Back, only on the Shield, only
     * from a gamepad ([fromGamepad]); the Shield remote's Back stays Back.
     */
    static boolean isShieldGamepadSelect(int keyCode, String model, boolean fromGamepad) {
        return keyCode == KeyEvent.KEYCODE_BACK && fromGamepad && isShieldTv(model);
    }

    /** Linux' BTN_SELECT. */
    private static final int SCAN_BTN_SELECT = 314;

    /** Whether a key layout made Back of a gamepad's Select: it must stay Select, or Select + Start could not open the stream menu. */
    static boolean isBackFromSelect(int keyCode, int scanCode, boolean fromGamepad) {
        return keyCode == KeyEvent.KEYCODE_BACK && scanCode == SCAN_BTN_SELECT && fromGamepad;
    }

    /** Whether [model] (`Build.MODEL`) is an NVIDIA Shield TV. */
    public static boolean isShieldTv(String model) {
        return "SHIELD Android TV".equalsIgnoreCase(model);
    }

    private static boolean areBatteryCapacitiesEqual(float first, float second) {
        // With no NaNs involved, it is a simple equality comparison.
        if (!Float.isNaN(first) && !Float.isNaN(second)) {
            return first == second;
        }
        else {
            // If we have a NaN in one or both positions, compare NaN-ness instead.
            // Equality comparisons will always return false for NaN.
            return Float.isNaN(first) == Float.isNaN(second);
        }
    }

    // This must not be called on the main thread due to risk of ANRs!
    @SuppressLint("InlinedApi")
    private void sendControllerBatteryPacket(InputDeviceContext context) {
        int currentBatteryStatus = BatteryState.STATUS_FULL;
        float currentBatteryCapacity = 0;

        boolean batteryPresent = false;

        // Use the BatteryState object introduced in Android S, if it's available and present.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BatteryState batteryState = context.inputDevice.getBatteryState();
            batteryPresent = batteryState.isPresent();
            if (batteryPresent) {
                currentBatteryStatus = batteryState.getStatus();
                currentBatteryCapacity = batteryState.getCapacity();
            }
        }

        if (!batteryPresent) {
            if (sceManager.isRecognizedDevice(context.inputDevice)) {
                // On the SHIELD Android TV, we can use a proprietary API to access battery/charge state.
                // We will convert it to the same form used by BatteryState to share code.
                int batteryPercentage = sceManager.getBatteryPercentage(context.inputDevice);
                if (batteryPercentage < 0) {
                    currentBatteryCapacity = Float.NaN;
                }
                else {
                    currentBatteryCapacity = batteryPercentage / 100.f;
                }

                SceConnectionType connectionType = sceManager.getConnectionType(context.inputDevice);
                SceChargingState chargingState = sceManager.getChargingState(context.inputDevice);

                // We can make some assumptions about charge state based on the connection type
                if (connectionType == SceConnectionType.WIRED || connectionType == SceConnectionType.BOTH) {
                    if (batteryPercentage == 100) {
                        currentBatteryStatus = BatteryState.STATUS_FULL;
                    }
                    else if (chargingState == SceChargingState.NOT_CHARGING) {
                        currentBatteryStatus = BatteryState.STATUS_NOT_CHARGING;
                    }
                    else {
                        currentBatteryStatus = BatteryState.STATUS_CHARGING;
                    }
                }
                else if (connectionType == SceConnectionType.WIRELESS) {
                    if (chargingState == SceChargingState.CHARGING) {
                        currentBatteryStatus = BatteryState.STATUS_CHARGING;
                    }
                    else {
                        currentBatteryStatus = BatteryState.STATUS_DISCHARGING;
                    }
                }
                else {
                    // If connection type is unknown, just use the charge state
                    if (batteryPercentage == 100) {
                        currentBatteryStatus = BatteryState.STATUS_FULL;
                    }
                    else if (chargingState == SceChargingState.NOT_CHARGING) {
                        currentBatteryStatus = BatteryState.STATUS_DISCHARGING;
                    }
                    else if (chargingState == SceChargingState.CHARGING) {
                        currentBatteryStatus = BatteryState.STATUS_CHARGING;
                    }
                    else {
                        currentBatteryStatus = BatteryState.STATUS_UNKNOWN;
                    }
                }
            }
            else {
                return;
            }
        }

        if (currentBatteryStatus != context.lastReportedBatteryStatus ||
                !areBatteryCapacitiesEqual(currentBatteryCapacity, context.lastReportedBatteryCapacity)) {
            byte state;
            byte percentage;

            switch (currentBatteryStatus) {
                case BatteryState.STATUS_UNKNOWN:
                    state = MoonBridge.LI_BATTERY_STATE_UNKNOWN;
                    break;

                case BatteryState.STATUS_CHARGING:
                    state = MoonBridge.LI_BATTERY_STATE_CHARGING;
                    break;

                case BatteryState.STATUS_DISCHARGING:
                    state = MoonBridge.LI_BATTERY_STATE_DISCHARGING;
                    break;

                case BatteryState.STATUS_NOT_CHARGING:
                    state = MoonBridge.LI_BATTERY_STATE_NOT_CHARGING;
                    break;

                case BatteryState.STATUS_FULL:
                    state = MoonBridge.LI_BATTERY_STATE_FULL;
                    break;

                default:
                    return;
            }

            if (Float.isNaN(currentBatteryCapacity)) {
                percentage = MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN;
            }
            else {
                percentage = (byte)(currentBatteryCapacity * 100);
            }

            conn.sendControllerBatteryEvent((byte)context.controllerNumber, state, percentage);

            context.lastReportedBatteryStatus = currentBatteryStatus;
            context.lastReportedBatteryCapacity = currentBatteryCapacity;
        }
    }

    /**
     * Delos: tells whether this stream's USB driver claims a wired DualSense, before any controller is used (the stream
     * activity sets it right after creating the handler). When it does not, Android's own devices for it are ordinary
     * controllers.
     */
    public void setUsbClaimsDualSense(boolean claims) {
        usbClaimsDualSense = claims;
    }

    /**
     * Delos: Android's input device for a controller the USB driver claims for this stream. It must never become a player:
     * it vanishes once the driver takes the controller, and a player the host already made from it (an Xbox pad without
     * rumble when pressed during the loader, or a third controller) stays the one games use, while the real controller
     * becomes another player. Some firmwares keep a copy of it under their own ids (the AYN Odin as 2020:0111), so it is
     * matched by the USB device's name ("Sony Interactive Entertainment DualSense Wireless Controller"), which is also the
     * name Linux gives a USB HID controller; a Bluetooth DualSense has a different name and stays a player. Until the player has
     * answered Android's USB prompt it plays nothing; a controller the driver did not get is an ordinary one of Android's.
     */
    private boolean isTakenByUsbDriver(InputDeviceContext context) {
        if (context.takenByUsbDriver != null) {
            return context.takenByUsbDriver;
        }
        boolean taken = false;
        if (usbClaimsDualSense != null && prefConfig.usbDriver) {
            UsbManager usbManager = (UsbManager) activityContext.getSystemService(Context.USB_SERVICE);
            if (usbManager != null) {
                for (UsbDevice dev : usbManager.getDeviceList().values()) {
                    if (leftToAndroid.contains(dev.getDeviceName())) continue;
                    String usbName = (dev.getManufacturerName() == null ? "" : dev.getManufacturerName().trim() + " ")
                            + (dev.getProductName() == null ? "" : dev.getProductName().trim());
                    if (usbName.equals(context.name) && UsbDriverService.shouldClaimDevice(dev, prefConfig.bindAllUsb, usbClaimsDualSense)) {
                        LimeLog.info(context.name + " (" + context.id + ") is the USB driver's controller, not a player of its own");
                        taken = true;
                        break;
                    }
                }
            }
        }
        // Not cached before the claim setting is known
        if (usbClaimsDualSense != null) {
            context.takenByUsbDriver = taken;
        }
        return taken;
    }

    private void sendControllerInputPacket(GenericControllerContext originalContext) {
        // Delos: the Full keyboard owns the physical controllers (the on-screen gamepad is the default context)
        if (inputSuspended && originalContext != defaultContext) {
            return;
        }
        if (originalContext instanceof InputDeviceContext && !(originalContext instanceof UsbDeviceContext)
                && isTakenByUsbDriver((InputDeviceContext) originalContext)) {
            return;
        }

        synchronized (inputLock) {
            // Delos: another button while Home is down and undecided is a chord (Steam's Guide chords): Guide goes down first, in a state of its own
            if (originalContext instanceof InputDeviceContext) {
                final InputDeviceContext context = (InputDeviceContext) originalContext;
                final int fresh = context.freshInput();
                if (fresh != 0 && context.guideTapHold.gesture.chord()) {
                    final int buttons = context.inputMap;
                    final byte left = context.leftTrigger, right = context.rightTrigger;
                    context.inputMap = buttons & ~fresh | ControllerPacket.SPECIAL_BUTTON_FLAG;
                    if ((fresh & L2_PULLED) != 0) context.leftTrigger = 0;
                    if ((fresh & R2_PULLED) != 0) context.rightTrigger = 0;
                    sendState(context);
                    context.inputMap = buttons | ControllerPacket.SPECIAL_BUTTON_FLAG;
                    context.leftTrigger = left;
                    context.rightTrigger = right;
                }
            }
            sendState(originalContext);
        }
    }

    /** What [context] holds now goes out: to the host's mouse while it is one, and its player's state either way. Holds inputLock. */
    private void sendState(GenericControllerContext context) {
        assignControllerNumberIfNeeded(context);
        if (context.mouseEmulationActive) emulateMouse(context);
        sendPlayerState(context.controllerNumber);
    }

    /** All that player [controllerNumber] holds, without his controllers that are the mouse now; neutral where nothing is left. Holds inputLock. */
    private void sendPlayerState(short controllerNumber) {
        int inputMap = 0;
        byte leftTrigger = 0;
        byte rightTrigger = 0;
        short leftStickX = 0;
        short leftStickY = 0;
        short rightStickX = 0;
        short rightStickY = 0;

        // In order to properly handle controllers that are split into multiple devices,
        // we must aggregate all controllers with the same controller number into a single
        // device before we send it.
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (context.assignedControllerNumber &&
                    context.controllerNumber == controllerNumber &&
                    !context.mouseEmulationActive) {
                inputMap |= context.hostButtons();
                leftTrigger = stronger(leftTrigger, context.leftTrigger);
                rightTrigger = stronger(rightTrigger, context.rightTrigger);
                leftStickX = maxByMagnitude(leftStickX, context.leftStickX);
                leftStickY = maxByMagnitude(leftStickY, context.leftStickY);
                rightStickX = maxByMagnitude(rightStickX, context.rightStickX);
                rightStickY = maxByMagnitude(rightStickY, context.rightStickY);
            }
        }
        for (UsbDeviceContext context : usbDeviceContexts.all()) {
            if (context.assignedControllerNumber &&
                    context.controllerNumber == controllerNumber &&
                    !context.mouseEmulationActive) {
                inputMap |= context.hostButtons();
                leftTrigger = stronger(leftTrigger, context.leftTrigger);
                rightTrigger = stronger(rightTrigger, context.rightTrigger);
                leftStickX = maxByMagnitude(leftStickX, context.leftStickX);
                leftStickY = maxByMagnitude(leftStickY, context.leftStickY);
                rightStickX = maxByMagnitude(rightStickX, context.rightStickX);
                rightStickY = maxByMagnitude(rightStickY, context.rightStickY);
            }
        }
        if (defaultContext.controllerNumber == controllerNumber && !defaultContext.mouseEmulationActive) {
            inputMap |= defaultContext.hostButtons();
            leftTrigger = stronger(leftTrigger, defaultContext.leftTrigger);
            rightTrigger = stronger(rightTrigger, defaultContext.rightTrigger);
            leftStickX = maxByMagnitude(leftStickX, defaultContext.leftStickX);
            leftStickY = maxByMagnitude(leftStickY, defaultContext.leftStickY);
            rightStickX = maxByMagnitude(rightStickX, defaultContext.rightStickX);
            rightStickY = maxByMagnitude(rightStickY, defaultContext.rightStickY);
        }

        sendControllerState(controllerNumber, inputMap,
                leftTrigger, rightTrigger,
                leftStickX, leftStickY,
                rightStickX, rightStickY);
    }

    /** [context] is the mouse: its own buttons click and scroll, never those of the on-screen controls or of the player's other controller. Holds inputLock. */
    private void emulateMouse(GenericControllerContext context) {
        final int inputMap = context.hostButtons();
        final int changed = inputMap ^ context.mouseEmulationLastInputMap, pressed = changed & inputMap;
        context.mouseEmulationLastInputMap = inputMap;

        // X held moves the mouse a fixed number of pixels, each press of Y doubles it
        context.mouseEmulationXDown = (inputMap & ControllerPacket.X_FLAG) != 0;
        if ((pressed & ControllerPacket.Y_FLAG) != 0) {
            context.mouseEmulationPixelMultiplier *= 2;
            if (context.mouseEmulationPixelMultiplier > 255) context.mouseEmulationPixelMultiplier = 1;
        }
        emulateMouseButton(changed, pressed, ControllerPacket.A_FLAG, MouseButtonPacket.BUTTON_LEFT);
        emulateMouseButton(changed, pressed, ControllerPacket.B_FLAG, MouseButtonPacket.BUTTON_RIGHT);
        if ((pressed & ControllerPacket.UP_FLAG) != 0) conn.sendMouseScroll((byte) 1);
        if ((pressed & ControllerPacket.DOWN_FLAG) != 0) conn.sendMouseScroll((byte) -1);
        if ((pressed & ControllerPacket.RIGHT_FLAG) != 0) conn.sendMouseHScroll((byte) 1);
        if ((pressed & ControllerPacket.LEFT_FLAG) != 0) conn.sendMouseHScroll((byte) -1);
    }

    private void emulateMouseButton(int changed, int pressed, int flag, byte mouseButton) {
        if ((pressed & flag) != 0) conn.sendMouseButtonDown(mouseButton);
        else if ((changed & flag) != 0) conn.sendMouseButtonUp(mouseButton);
    }

    private final int REMAP_IGNORE = -1;
    private final int REMAP_CONSUME = -2;

    /**
     * Delos: the button the key means on the controller it comes from, as the stream gets it (a Shield TV's Select is Back, some controllers
     * without Select or Start send another key for it); the key itself for everything that is no controller.
     */
    public int button(KeyEvent event) {
        InputDeviceContext context = isGameControllerDevice(event.getDevice()) ? getContextForEvent(event) : null;
        int button = context == null ? REMAP_IGNORE : handleRemapping(context, event);
        // A controller's Menu is its Start (handleButtonDown)
        if (button == KeyEvent.KEYCODE_MENU) return KeyEvent.KEYCODE_BUTTON_START;
        return button < 0 ? event.getKeyCode() : button;
    }

    // Return a valid keycode, -2 to consume, or -1 to not consume the event
    // Device MAY BE NULL
    private int handleRemapping(InputDeviceContext context, KeyEvent event) {
        // Don't capture the back button if configured
        if (context.ignoreBack) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                return REMAP_IGNORE;
            }
        }

        // If we know this gamepad has a share button and receive an unmapped
        // KEY_RECORD event, report that as a share button press.
        if (context.hasShare) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_UNKNOWN &&
                    event.getScanCode() == 167) {
                return KeyEvent.KEYCODE_MEDIA_RECORD;
            }
        }

        // The Shield's key layout files map the DualShock 4 clickpad button to
        // BUTTON_SELECT instead of something sane like BUTTON_1 as the standard AOSP
        // mapping does. If we get a button from a Sony device reported as BUTTON_SELECT
        // that matches the keycode used by hid-sony for the clickpad or it's from the
        // separate touchpad input device, remap it to BUTTON_1 to match the current AOSP
        // layout and trigger our touchpad button logic.
        if (context.vendorId == 0x054c &&
                event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT &&
                (event.getScanCode() == 317 || context.isDualShockStandaloneTouchpad)) {
            return KeyEvent.KEYCODE_BUTTON_1;
        }

        // Override mode button for 8BitDo controllers
        if (context.vendorId == 0x2dc8 && event.getScanCode() == 306) {
            return KeyEvent.KEYCODE_BUTTON_MODE;
        }

        // This mapping was adding in Android 10, then changed based on
        // kernel changes (adding hid-nintendo) in Android 11. If we're
        // on anything newer than Pie, just use the built-in mapping.
        if ((context.vendorId == 0x057e && context.productId == 0x2009 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) || // Switch Pro controller
                (context.vendorId == 0x0f0d && context.productId == 0x00c1)) { // HORIPAD for Switch
            switch (event.getScanCode()) {
                case 0x130://304
                    return KeyEvent.KEYCODE_BUTTON_A;
                case 0x131:
                    return KeyEvent.KEYCODE_BUTTON_B;
                case 0x132:
                    return KeyEvent.KEYCODE_BUTTON_X;
                case 0x133:
                    return KeyEvent.KEYCODE_BUTTON_Y;
                case 0x134:
                    return KeyEvent.KEYCODE_BUTTON_L1;
                case 0x135:
                    return KeyEvent.KEYCODE_BUTTON_R1;
                case 0x136:
                    return KeyEvent.KEYCODE_BUTTON_L2;
                case 0x137:
                    return KeyEvent.KEYCODE_BUTTON_R2;
                case 0x138:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
                case 0x139:
                    return KeyEvent.KEYCODE_BUTTON_START;
                case 0x13A:
                    return KeyEvent.KEYCODE_BUTTON_THUMBL;
                case 0x13B:
                    return KeyEvent.KEYCODE_BUTTON_THUMBR;
                case 0x13D:
                    return KeyEvent.KEYCODE_BUTTON_MODE;
            }
        }


        // Fix Joy-Con (L) D-pad
        if(prefConfig.enableJoyConFix&&context.vendorId == 0x057e && context.productId == 0x2006){
            switch (event.getScanCode())
            {
                case 546:// D-pad
                    return KeyEvent.KEYCODE_DPAD_LEFT;
                case 547:
                    return KeyEvent.KEYCODE_DPAD_RIGHT;
                case 544:
                    return KeyEvent.KEYCODE_DPAD_UP;
                case 545:
                    return KeyEvent.KEYCODE_DPAD_DOWN;
                case 309:// Capture button
                    return KeyEvent.KEYCODE_BUTTON_MODE;
                case 310:
                    return KeyEvent.KEYCODE_BUTTON_L1;
                case 312:
                    return KeyEvent.KEYCODE_BUTTON_L2;
                case 314:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
                case 317:
                    return KeyEvent.KEYCODE_BUTTON_THUMBL;
            }
        }
        // Fix Joy-Con (R): swap X and Y
        if(prefConfig.enableJoyConFix&&context.vendorId == 0x057e && context.productId == 0x2007){
            switch (event.getScanCode())
            {
                case 307:// X/Y swapped
                    return KeyEvent.KEYCODE_BUTTON_Y;
                case 308:
                    return KeyEvent.KEYCODE_BUTTON_X;
                case 304:
                    return KeyEvent.KEYCODE_BUTTON_A;
                case 305:
                    return KeyEvent.KEYCODE_BUTTON_B;
                case 311:
                    return KeyEvent.KEYCODE_BUTTON_R1;
                case 313:
                    return KeyEvent.KEYCODE_BUTTON_R2;
                case 315:
                    return KeyEvent.KEYCODE_BUTTON_START;
                case 316:
                    return KeyEvent.KEYCODE_BUTTON_MODE;
                case 318:
                    return KeyEvent.KEYCODE_BUTTON_THUMBR;
            }
        }


        if (context.usesLinuxGamepadStandardFaceButtons) {
            // Android's Generic.kl swaps BTN_NORTH and BTN_WEST
            switch (event.getScanCode()) {
                case 304:
                    return KeyEvent.KEYCODE_BUTTON_A;
                case 305:
                    return KeyEvent.KEYCODE_BUTTON_B;
                case 307:
                    return KeyEvent.KEYCODE_BUTTON_Y;
                case 308:
                    return KeyEvent.KEYCODE_BUTTON_X;
            }
        }

        if (context.isNonStandardDualShock4) {
            switch (event.getScanCode()) {
                case 304:
                    return KeyEvent.KEYCODE_BUTTON_X;
                case 305:
                    return KeyEvent.KEYCODE_BUTTON_A;
                case 306:
                    return KeyEvent.KEYCODE_BUTTON_B;
                case 307:
                    return KeyEvent.KEYCODE_BUTTON_Y;
                case 308:
                    return KeyEvent.KEYCODE_BUTTON_L1;
                case 309:
                    return KeyEvent.KEYCODE_BUTTON_R1;
                /*
                **** Using analog triggers instead ****
                case 310:
                    return KeyEvent.KEYCODE_BUTTON_L2;
                case 311:
                    return KeyEvent.KEYCODE_BUTTON_R2;
                */
                case 312:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
                case 313:
                    return KeyEvent.KEYCODE_BUTTON_START;
                case 314:
                    return KeyEvent.KEYCODE_BUTTON_THUMBL;
                case 315:
                    return KeyEvent.KEYCODE_BUTTON_THUMBR;
                case 316:
                    return KeyEvent.KEYCODE_BUTTON_MODE;
                default:
                    return REMAP_CONSUME;
            }
        }
        // If this is a Serval controller sending an unknown key code, it's probably
        // the start and select buttons
        else if (context.isServal && event.getKeyCode() == KeyEvent.KEYCODE_UNKNOWN) {
            switch (event.getScanCode())  {
                case 314:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
                case 315:
                    return KeyEvent.KEYCODE_BUTTON_START;
            }
        }
        else if (context.isNonStandardXboxBtController) {
            switch (event.getScanCode()) {
                case 306:
                    return KeyEvent.KEYCODE_BUTTON_X;
                case 307:
                    return KeyEvent.KEYCODE_BUTTON_Y;
                case 308:
                    return KeyEvent.KEYCODE_BUTTON_L1;
                case 309:
                    return KeyEvent.KEYCODE_BUTTON_R1;
                case 310:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
                case 311:
                    return KeyEvent.KEYCODE_BUTTON_START;
                case 312:
                    return KeyEvent.KEYCODE_BUTTON_THUMBL;
                case 313:
                    return KeyEvent.KEYCODE_BUTTON_THUMBR;
                case 139:
                    return KeyEvent.KEYCODE_BUTTON_MODE;
                default:
                    // Other buttons are mapped correctly
            }

            // The Xbox button is sent as MENU
            if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                return KeyEvent.KEYCODE_BUTTON_MODE;
            }
        }
        else if (context.vendorId == 0x0b05 && // ASUS
                     (context.productId == 0x7900 || // Kunai - USB
                      context.productId == 0x7902)) // Kunai - Bluetooth
        {
            // ROG Kunai has special M1-M4 buttons that are accessible via the
            // joycon-style detachable controllers that we should map to Start
            // and Select.
            switch (event.getScanCode()) {
                case 264:
                case 266:
                    return KeyEvent.KEYCODE_BUTTON_START;

                case 265:
                case 267:
                    return KeyEvent.KEYCODE_BUTTON_SELECT;
            }
        }

        if (context.hatXAxis == -1 &&
                 context.hatYAxis == -1 &&
                 /* FIXME: There's no good way to know for sure if xpad is bound
                    to this device, so we won't use the name to validate if these
                    scancodes should be mapped to DPAD

                    context.isXboxController &&
                  */
                 event.getKeyCode() == KeyEvent.KEYCODE_UNKNOWN) {
            // If there's not a proper Xbox controller mapping, we'll translate the raw d-pad
            // scan codes into proper key codes
            switch (event.getScanCode())
            {
            case 704:
                return KeyEvent.KEYCODE_DPAD_LEFT;
            case 705:
                return KeyEvent.KEYCODE_DPAD_RIGHT;
            case 706:
                return KeyEvent.KEYCODE_DPAD_UP;
            case 707:
                return KeyEvent.KEYCODE_DPAD_DOWN;
            }
        }

        // Past here we can fixup the keycode and potentially trigger
        // another special case so we need to remember what keycode we're using
        int keyCode = event.getKeyCode();

        // This is a hack for (at least) the "Tablet Remote" app
        // which sends BACK with META_ALT_ON instead of KEYCODE_BUTTON_B
        if (keyCode == KeyEvent.KEYCODE_BACK &&
                !event.hasNoModifiers() &&
                (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0)
        {
            keyCode = KeyEvent.KEYCODE_BUTTON_B;
        }

        if (keyCode == KeyEvent.KEYCODE_BUTTON_START ||
                keyCode == KeyEvent.KEYCODE_MENU) {
            // Ensure that we never use back as start if we have a real start
            context.backIsStart = false;
        }
        else if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            // Don't use mode as select if we have a select
            context.modeIsSelect = false;
        }
        else if (context.backIsStart && keyCode == KeyEvent.KEYCODE_BACK) {
            // Emulate the start button with back
            return KeyEvent.KEYCODE_BUTTON_START;
        }
        else if (context.modeIsSelect && keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
            // Emulate the select button with mode
            return KeyEvent.KEYCODE_BUTTON_SELECT;
        }
        else if (context.searchIsMode && keyCode == KeyEvent.KEYCODE_SEARCH) {
            // Emulate the mode button with search
            return KeyEvent.KEYCODE_BUTTON_MODE;
        }

        // Shield TV can report gamepad Select as Back. Normalize both edges before
        // tap/hold handling, after remote filtering and controller-specific overrides.
        // So can a gamepad on Android's generic layout elsewhere: its scan code tells that it is no Back key.
        boolean gamepad = context.hasJoystickAxes || event.isFromSource(InputDevice.SOURCE_GAMEPAD);
        if (isShieldGamepadSelect(keyCode, Build.MODEL, gamepad) || isBackFromSelect(keyCode, event.getScanCode(), gamepad)) {
            return KeyEvent.KEYCODE_BUTTON_SELECT;
        }

        return keyCode;
    }

    private int handleFlipFaceButtons(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A:
                return KeyEvent.KEYCODE_BUTTON_B;
            case KeyEvent.KEYCODE_BUTTON_B:
                return KeyEvent.KEYCODE_BUTTON_A;
            case KeyEvent.KEYCODE_BUTTON_X:
                return KeyEvent.KEYCODE_BUTTON_Y;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return KeyEvent.KEYCODE_BUTTON_X;
            default:
                return keyCode;
        }
    }

    private void handleDeadZone(Vector2d stickVector, float deadzoneRadius) {
        if (deadzoneRadius > 0) {
            // We're not normalizing here because we let the computer handle the deadzones.
            // Normalizing can make the deadzones larger than they should be after the computer also
            // evaluates the deadzone.
            if (stickVector.getMagnitude() <= deadzoneRadius) {
                // Deadzone
                stickVector.initialize(0, 0);
            }
        } else {
            double currentMagnitude = stickVector.getMagnitude();
            if (currentMagnitude < 0.01) {
                // Keep a 1% actual deadzone for actual centering
                stickVector.initialize(0, 0);
                return;
            }
            double remainingMagnitude = 1 + deadzoneRadius;
            double normalizedMagnitude = -deadzoneRadius + currentMagnitude * remainingMagnitude;
            if (normalizedMagnitude >= 1) {
                return;
            }
            double scaleFactor = normalizedMagnitude / currentMagnitude;
            stickVector.setX((float) (stickVector.getX() * scaleFactor));
            stickVector.setY((float) (stickVector.getY() * scaleFactor));
        }
    }

    private void handleAxisSet(InputDeviceContext context, float lsX, float lsY, float rsX,
                               float rsY, float lt, float rt, float hatX, float hatY) {

        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            Vector2d leftStickVector = context.stick(lsX, lsY);

            handleDeadZone(leftStickVector, context.leftStickDeadzoneRadius);

            context.leftStickX = (short) (leftStickVector.getX() * 0x7FFE);
            context.leftStickY = (short) (-leftStickVector.getY() * 0x7FFE);
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            Vector2d rightStickVector = context.stick(rsX, rsY);

            handleDeadZone(rightStickVector, context.rightStickDeadzoneRadius);

            context.rightStickX = (short) (rightStickVector.getX() * 0x7FFE);
            context.rightStickY = (short) (-rightStickVector.getY() * 0x7FFE);
        }

        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            // Android sends an initial 0 value for trigger axes even if the trigger
            // should be negative when idle. After the first touch, the axes will go back
            // to normal behavior, so ignore triggersIdleNegative for each trigger until
            // first touch.
            if (lt != 0) {
                context.leftTriggerAxisUsed = true;
            }
            if (rt != 0) {
                context.rightTriggerAxisUsed = true;
            }
            if (context.triggersIdleNegative) {
                if (context.leftTriggerAxisUsed) {
                    lt = (lt + 1) / 2;
                }
                if (context.rightTriggerAxisUsed) {
                    rt = (rt + 1) / 2;
                }
            }

            if (lt <= context.triggerDeadzone) {
                lt = 0;
            }
            if (rt <= context.triggerDeadzone) {
                rt = 0;
            }

            context.leftTrigger = (byte)(lt * 0xFF);
            context.rightTrigger = (byte)(rt * 0xFF);
        }

        if (context.hatXAxis != -1 && context.hatYAxis != -1) {
            context.inputMap &= ~(ControllerPacket.LEFT_FLAG | ControllerPacket.RIGHT_FLAG);
            if (hatX < -0.5) {
                context.inputMap |= ControllerPacket.LEFT_FLAG;
                context.hatXAxisUsed = true;
            }
            else if (hatX > 0.5) {
                context.inputMap |= ControllerPacket.RIGHT_FLAG;
                context.hatXAxisUsed = true;
            }

            context.inputMap &= ~(ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG);
            if (hatY < -0.5) {
                context.inputMap |= ControllerPacket.UP_FLAG;
                context.hatYAxisUsed = true;
            }
            else if (hatY > 0.5) {
                context.inputMap |= ControllerPacket.DOWN_FLAG;
                context.hatYAxisUsed = true;
            }
        }

        sendControllerInputPacket(context);
    }

    // Normalize the given raw float value into a 0.0-1.0f range
    private float normalizeRawValueWithRange(float value, InputDevice.MotionRange range) {
        value = Math.max(value, range.getMin());
        value = Math.min(value, range.getMax());

        value -= range.getMin();

        return value / range.getRange();
    }

    private boolean sendTouchpadEventForPointer(InputDeviceContext context, MotionEvent event, byte touchType, int pointerIndex) {
        final int finger = event.getPointerId(pointerIndex);
        if (touchType == MoonBridge.LI_TOUCH_EVENT_DOWN) {
            // An external display's menu leaves the touchpad's events to the stream
            if (inputSuspended || gestures.isStreamMenuOpen()) context.touchesKept |= 1 << finger;
            else context.touchesKept &= ~(1 << finger);
        }
        if ((context.touchesKept & 1 << finger) != 0) return true;
        float normalizedX = normalizeRawValueWithRange(event.getX(pointerIndex), context.touchpadXRange);
        float normalizedY = normalizeRawValueWithRange(event.getY(pointerIndex), context.touchpadYRange);
        float normalizedPressure = context.touchpadPressureRange != null ?
                normalizeRawValueWithRange(event.getPressure(pointerIndex), context.touchpadPressureRange)
                : 0;

        if (conn.sendControllerTouchEvent((byte)context.controllerNumber, touchType, finger,
                normalizedX, normalizedY, normalizedPressure) == MoonBridge.LI_ERR_UNSUPPORTED) {
            return false;
        }
        if (touchType == MoonBridge.LI_TOUCH_EVENT_UP || touchType == MoonBridge.LI_TOUCH_EVENT_CANCEL) {
            context.touches.remove(finger);
        } else {
            PointF at = context.touches.get(finger);
            if (at == null) context.touches.put(finger, at = new PointF());
            at.set(normalizedX, normalizedY);
        }
        return true;
    }

    public boolean tryHandleTouchpadEvent(MotionEvent event) {
        // Bail if this is not a touchpad or mouse event
        if (event.getSource() != InputDevice.SOURCE_TOUCHPAD &&
                event.getSource() != InputDevice.SOURCE_MOUSE) {
            return false;
        }

        // Only get a context if one already exists. We want to ensure we don't report non-gamepads.
        InputDeviceContext context = inputDeviceContexts.get(event.getDeviceId());
        if (context == null) {
            return false;
        }

        // When we're working with a mouse source instead of a touchpad, we're quite limited in
        // what useful input we can provide via the controller API. The ABS_X/ABS_Y values are
        // screen coordinates rather than touchpad coordinates. For now, we will just support
        // the clickpad button and nothing else.
        if (event.getSource() == InputDevice.SOURCE_MOUSE) {
            // Unlike the touchpad where down and up refer to individual touches on the touchpad,
            // down and up on a mouse indicates the state of the left mouse button.
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    context.inputMap |= ControllerPacket.TOUCHPAD_FLAG;
                    sendControllerInputPacket(context);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    context.inputMap &= ~ControllerPacket.TOUCHPAD_FLAG;
                    sendControllerInputPacket(context);
                    break;
                default:
                    break;
            }

            return !prefConfig.gamepadTouchpadAsMouse;
        }

        byte touchType;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                touchType = MoonBridge.LI_TOUCH_EVENT_DOWN;
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    touchType = MoonBridge.LI_TOUCH_EVENT_CANCEL;
                }
                else {
                    touchType = MoonBridge.LI_TOUCH_EVENT_UP;
                }
                break;

            case MotionEvent.ACTION_MOVE:
                touchType = MoonBridge.LI_TOUCH_EVENT_MOVE;
                break;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                touchType = MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;
                break;

            case MotionEvent.ACTION_BUTTON_PRESS:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && event.getActionButton() == MotionEvent.BUTTON_PRIMARY) {
                    context.inputMap |= ControllerPacket.TOUCHPAD_FLAG;
                    sendControllerInputPacket(context);
                    return !prefConfig.gamepadTouchpadAsMouse; // Report as unhandled event to trigger mouse handling
                }
                return false;

            case MotionEvent.ACTION_BUTTON_RELEASE:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && event.getActionButton() == MotionEvent.BUTTON_PRIMARY) {
                    context.inputMap &= ~ControllerPacket.TOUCHPAD_FLAG;
                    sendControllerInputPacket(context);
                    return !prefConfig.gamepadTouchpadAsMouse; // Report as unhandled event to trigger mouse handling
                }
                return false;

            default:
                return false;
        }

        // Bail if the user wants gamepad touchpads to control the mouse
        //
        // NB: We do this after processing ACTION_BUTTON_PRESS and ACTION_BUTTON_RELEASE
        // because we want to still send the touchpad button via the gamepad even when
        // configured to use the touchpad for mouse control.
        if (prefConfig.gamepadTouchpadAsMouse) {
            return false;
        }

        // If we don't have X and Y ranges, we can't process this event
        if (context.touchpadXRange == null || context.touchpadYRange == null) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (!sendTouchpadEventForPointer(context, event, touchType, i)) {
                    // Controller touch events are not supported by the host
                    return false;
                }
            }
            return true;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            context.touches.clear();
            context.touchesKept = 0;
            return conn.sendControllerTouchEvent((byte)context.controllerNumber, MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
                    0, 0, 0, 0) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Down and Up events impact the action index pointer
            return sendTouchpadEventForPointer(context, event, touchType, event.getActionIndex());
        }
    }

    public boolean handleMotionEvent(MotionEvent event) {
        if (inputAge != null) inputAge.add(event.getEventTime(), android.os.SystemClock.uptimeMillis());
        InputDeviceContext context = getContextForEvent(event);
        if (context == null) {
            return true;
        }

        // The focus goes with a stick pushed: Android's CANCEL repeats its last place, and where it goes from there nobody tells us
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            context.leftStickX = context.leftStickY = context.rightStickX = context.rightStickY = 0;
            context.leftTrigger = context.rightTrigger = 0;
            if (context.hatXAxis != -1 && context.hatYAxis != -1) {
                context.inputMap &= ~(ControllerPacket.LEFT_FLAG | ControllerPacket.RIGHT_FLAG | ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG);
            }
            sendControllerInputPacket(context);
            return true;
        }

        float lsX = 0, lsY = 0, rsX = 0, rsY = 0, rt = 0, lt = 0, hatX = 0, hatY = 0;

        // We purposefully ignore the historical values in the motion event as it makes
        // the controller feel sluggish for some users.

        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            lsX = event.getAxisValue(context.leftStickXAxis);
            lsY = event.getAxisValue(context.leftStickYAxis);
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            rsX = event.getAxisValue(context.rightStickXAxis);
            rsY = event.getAxisValue(context.rightStickYAxis);
        }

        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            lt = event.getAxisValue(context.leftTriggerAxis);
            rt = event.getAxisValue(context.rightTriggerAxis);
        }

        if (context.hatXAxis != -1 && context.hatYAxis != -1) {
            hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        }

        handleAxisSet(context, lsX, lsY, rsX, rsY, lt, rt, hatX, hatY);

        return true;
    }

    private Vector2d convertRawStickAxisToPixelMovement(short stickX, short stickY) {
        Vector2d vector = new Vector2d();
        vector.initialize(stickX, stickY);
        vector.scalarMultiply(1 / 32766.0f);
        vector.scalarMultiply(4);
        if (vector.getMagnitude() > 0) {
            // Move faster as the stick is pressed further from center
            vector.scalarMultiply(Math.pow(vector.getMagnitude(), 2));
        }
        return vector;
    }

    private void sendEmulatedMouseMove(short x, short y, boolean mouseEmulationXDown, int mouseEmulationPixelMultiplier) {
        Vector2d vector = convertRawStickAxisToPixelMovement(x, y);
        if (vector.getMagnitude() >= 1) {

            // Used a fixed amount of mouse movement while the X button is pressed
            if(mouseEmulationXDown == true )
            {
                // convert the vector number to -1 if negative and +1 if positive and then send the mouse movement in pixels
                conn.sendMouseMove((short)(Integer.signum((int)vector.getX()) * mouseEmulationPixelMultiplier) , (short)(Integer.signum((int)-vector.getY()) * mouseEmulationPixelMultiplier) );
            }
            else {
                // If X button is not pressed, base the movement on how much the stick is moved from the center
                conn.sendMouseMove((short) vector.getX(), (short) -vector.getY());
            }
        }
    }

    private void sendEmulatedMouseScroll(short x, short y) {
        Vector2d vector = convertRawStickAxisToPixelMovement(x, y);
        if (vector.getMagnitude() >= 1) {
            conn.sendMouseHighResScroll((short)vector.getY());
            conn.sendMouseHighResHScroll((short)vector.getX());
        }
    }

    @TargetApi(31)
    private boolean hasDualAmplitudeControlledRumbleVibrators(VibratorManager vm) {
        int[] vibratorIds = vm.getVibratorIds();

        // There must be exactly 2 vibrators on this device
        if (vibratorIds.length != 2) {
            return false;
        }

        // Both vibrators must have amplitude control
        for (int vid : vibratorIds) {
            if (!vm.getVibrator(vid).hasAmplitudeControl()) {
                return false;
            }
        }

        return true;
    }

    // This must only be called if hasDualAmplitudeControlledRumbleVibrators() is true!
    @TargetApi(31)
    private void rumbleDualVibrators(VibratorManager vm, short lowFreqMotor, short highFreqMotor) {
        com.limelight.utils.RumblePlayback playback = rumblePlayback();
        if (playback != null) {
            playback.dual(vm, lowFreqMotor, highFreqMotor);
        }
    }

    @TargetApi(31)
    private boolean hasQuadAmplitudeControlledRumbleVibrators(VibratorManager vm) {
        int[] vibratorIds = vm.getVibratorIds();

        // There must be exactly 4 vibrators on this device
        if (vibratorIds.length != 4) {
            return false;
        }

        // All vibrators must have amplitude control
        for (int vid : vibratorIds) {
            if (!vm.getVibrator(vid).hasAmplitudeControl()) {
                return false;
            }
        }

        return true;
    }

    // This must only be called if hasQuadAmplitudeControlledRumbleVibrators() is true!
    @TargetApi(31)
    private void rumbleQuadVibrators(VibratorManager vm, short lowFreqMotor, short highFreqMotor, short leftTrigger, short rightTrigger) {
        com.limelight.utils.RumblePlayback playback = rumblePlayback();
        if (playback != null) {
            playback.quad(vm, lowFreqMotor, highFreqMotor, leftTrigger, rightTrigger);
        }
    }

    private void rumbleSingleVibrator(Vibrator vibrator, short lowFreqMotor, short highFreqMotor) {
        com.limelight.utils.RumblePlayback playback = rumblePlayback();
        if (playback != null) {
            playback.single(vibrator, lowFreqMotor, highFreqMotor);
        }
    }

    public void handleRumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        boolean foundMatchingDevice = false;
        boolean vibrated = false;
        boolean fallbackVibrated = false;

        if (stopped) {
            return;
        }

        if (controllerNumber == 0) {
            synchronized (rumbleLock) {
                // A pad took over from the touch controls and may rumble with the same motor: theirs ends before its own begins, not after
                if (deviceRumbles && !playerOneHasPad && playerOneHasPad(false)) stopDeviceRumble();
            }
        }

        boolean joyConPair = isJoyConPair(controllerNumber);
        for (InputDeviceContext deviceContext : inputDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber && !deviceContext.keysOnly) {
                foundMatchingDevice = true;

                if ((joyConPair && JoyConRumble.isHalf(deviceContext.vendorId, deviceContext.productId))
                        || JoyConRumble.isCombined(deviceContext.vendorId, deviceContext.productId)) {
                    short both = JoyConRumble.stronger(lowFreqMotor, highFreqMotor);
                    deviceContext.lowFreqMotor = both;
                    deviceContext.highFreqMotor = both;
                } else {
                    deviceContext.lowFreqMotor = lowFreqMotor;
                    deviceContext.highFreqMotor = highFreqMotor;
                }

                // Prefer the documented Android 12 rumble API which can handle dual vibrators on PS/Xbox controllers
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && deviceContext.vibratorManager != null) {
                    vibrated = true;
                    if (deviceContext.quadVibrators) {
                        rumbleQuadVibrators(deviceContext.vibratorManager,
                                deviceContext.lowFreqMotor, deviceContext.highFreqMotor,
                                deviceContext.leftTriggerMotor, deviceContext.rightTriggerMotor);
                    }
                    else {
                        rumbleDualVibrators(deviceContext.vibratorManager,
                                deviceContext.lowFreqMotor, deviceContext.highFreqMotor);
                    }
                }
                // On Shield devices, we can use their special API to rumble Shield controllers
                else if (rumblePlayback() != null && rumblePlayback().motors(deviceContext.transportRumble,
                        deviceContext.lowFreqMotor, deviceContext.highFreqMotor, (short) 0, (short) 0)) {
                    vibrated = true;
                }
                // If all else fails, we have to try the old Vibrator API
                else if (deviceContext.vibrator != null) {
                    vibrated = true;
                    rumbleSingleVibrator(deviceContext.vibrator, deviceContext.lowFreqMotor, deviceContext.highFreqMotor);
                }
            }
        }

        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber) {
                foundMatchingDevice = vibrated = true;
                deviceContext.lowFreqMotor = lowFreqMotor;
                deviceContext.highFreqMotor = highFreqMotor;
                com.limelight.utils.RumblePlayback playback = rumblePlayback();
                if (playback != null) playback.motors(deviceContext.transportRumble,
                        lowFreqMotor, highFreqMotor, deviceContext.leftTriggerMotor, deviceContext.rightTriggerMotor);
            }
        }

        // We may decide to rumble the device for player 1
        if (controllerNumber == 0) {
            synchronized (rumbleLock) {
                playerOneLow = lowFreqMotor;
                playerOneHigh = highFreqMotor;
                playerOneHasPad = foundMatchingDevice;
                playerOnePadRumbles = vibrated;
                fallbackVibrated = rumbleDevice();
            }
        }

        if (!vibrated && !fallbackVibrated) {
            // The event reached no output at all, a host zero included: say so, it is what a stuck vibration looks like
            LimeLog.info("RumblePlayback host " + hex4(lowFreqMotor) + " " + hex4(highFreqMotor) + " for controller "
                    + controllerNumber + " drove no output: matching context " + foundMatchingDevice + ", input contexts "
                    + inputDeviceContexts.all().length + ", USB contexts " + usbDeviceContexts.all().length);
        }
    }

    /** A left and a right Joy-Con share this controller number, so they play as one controller ({@link JoyConRumble}). */
    private boolean isJoyConPair(short controllerNumber) {
        boolean left = false;
        boolean right = false;
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (!context.assignedControllerNumber || context.controllerNumber != controllerNumber) continue;
            left |= JoyConRumble.isLeft(context.vendorId, context.productId);
            right |= JoyConRumble.isRight(context.vendorId, context.productId);
        }
        return left && right;
    }

    // Player 1's rumble as the host sent it last, and what it reached: the device's own motor plays it in place of a gamepad's
    private short playerOneLow, playerOneHigh;
    private boolean playerOneHasPad, playerOnePadRumbles;
    private boolean deviceRumbles;

    /**
     * Plays player 1's rumble on this device where the settings ask for it: without a gamepad it belongs to the touch controls, and a
     * gamepad that cannot rumble may have it played here. Where they no longer do, the rumble that still plays ends. Holds rumbleLock.
     */
    private boolean rumbleDevice() {
        boolean plays = playerOneHasPad ? !playerOnePadRumbles && prefConfig.vibrateFallbackToDevice
                : touchControlsPlay() && prefConfig.geranosRumble;
        if (!plays && !deviceRumbles) return false;
        short low = plays ? deviceStrength(playerOneLow) : 0;
        short high = plays ? deviceStrength(playerOneHigh) : 0;
        deviceRumbles = low != 0 || high != 0;
        rumbleDeviceFallback(low, high);
        return true;
    }

    /** Ends what this device plays for player 1. Holds rumbleLock. */
    private void stopDeviceRumble() {
        deviceRumbles = false;
        rumbleDeviceFallback((short) 0, (short) 0);
    }

    /** Whether a gamepad is player 1; {@code known}: one the host knows as that, not merely one no number was given yet. */
    private boolean playerOneHasPad(boolean known) {
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (context.controllerNumber == 0 && !context.keysOnly && (!known || context.assignedControllerNumber)) return true;
        }
        for (UsbDeviceContext context : usbDeviceContexts.all()) {
            if (context.controllerNumber == 0 && (!known || context.assignedControllerNumber)) return true;
        }
        return false;
    }

    /** With player 1's last gamepad goes the rumble this device played in its place: the host may never send its end. */
    private void padRemoved(InputDeviceContext pad) {
        if (pad.controllerNumber != 0 || !pad.assignedControllerNumber || playerOneHasPad(true)) return;
        synchronized (rumbleLock) {
            playerOneLow = 0;
            playerOneHigh = 0;
            playerOneHasPad = false;
            playerOnePadRumbles = false;
            if (deviceRumbles) stopDeviceRumble();
        }
    }

    /** A motor's unsigned 16-bit strength at the chosen device strength; what goes above 100 % is cut off. */
    private short deviceStrength(short motor) {
        return (short) Math.min((motor & 0xffff) * prefConfig.vibrateFallbackToDeviceStrength / 100, Short.MAX_VALUE * 2);
    }

    /** The stream menu changed what this device vibrates for, or how strongly: a rumble the game holds follows at once. */
    public void refreshDeviceRumble() {
        synchronized (rumbleLock) {
            if (!stopped && (playerOneLow != 0 || playerOneHigh != 0)) rumbleDevice();
        }
    }

    private void rumbleDeviceFallback(short low, short high) {
        if (rumblePlayback() != null) {
            ActiveRumble active = activeRumble;
            if (active != null) active.devicePlayback.single(deviceVibrator, low, high);
        }
    }

    public void handleRumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        if (stopped) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (InputDeviceContext deviceContext : inputDeviceContexts.all()) {
                if (deviceContext.controllerNumber == controllerNumber) {
                    deviceContext.leftTriggerMotor = leftTrigger;
                    deviceContext.rightTriggerMotor = rightTrigger;

                    if (deviceContext.quadVibrators) {
                        rumbleQuadVibrators(deviceContext.vibratorManager,
                                deviceContext.lowFreqMotor, deviceContext.highFreqMotor,
                                deviceContext.leftTriggerMotor, deviceContext.rightTriggerMotor);
                    }
                }
            }
        }

        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber) {
                deviceContext.leftTriggerMotor = leftTrigger;
                deviceContext.rightTriggerMotor = rightTrigger;
                com.limelight.utils.RumblePlayback playback = rumblePlayback();
                if (playback != null) playback.motors(deviceContext.transportRumble,
                        deviceContext.lowFreqMotor, deviceContext.highFreqMotor, leftTrigger, rightTrigger);
            }
        }
    }

    /** DualSense trigger effects: only a DualSense DELOS drives over USB takes them (Android has no API for them). */
    public void handleSetAdaptiveTriggers(short controllerNumber, byte eventFlags, byte typeLeft, byte typeRight, byte[] left, byte[] right) {
        if (stopped) {
            return;
        }
        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber && deviceContext.device instanceof DualSenseController) {
                ((DualSenseController) deviceContext.device).setAdaptiveTriggers(eventFlags, typeLeft, typeRight, left, right);
            }
        }
    }

    // Vibepollo waveform haptics: the DualSense's voice coils, opened on the first packet and closed with the stream
    private final Object hapticsLock = new Object();
    private com.limelight.binding.audio.DualSenseHaptics waveformHaptics;
    private boolean waveformHapticsTried;
    private boolean nativeHapticsReceived;
    private com.limelight.binding.audio.RumbleVoiceCoils voiceCoils;
    private UsbDeviceContext voiceCoilsOwner;

    // Caller holds hapticsLock. Never acquire a RumblePlayback lock here: dispatch takes those in the opposite order.
    private void stopVoiceCoils() {
        if (voiceCoils != null) {
            voiceCoils.close();
            voiceCoils = null;
            voiceCoilsOwner = null;
            if (waveformHaptics != null) waveformHaptics.clearSynthesized();
        }
    }

    private boolean synthesizeRumble(UsbDeviceContext context, short low, short high) {
        synchronized (hapticsLock) {
            if (stopped) return false;
            boolean eligible = com.limelight.binding.audio.RumbleVoiceCoils.shouldSynthesize(
                    context.device instanceof DualSenseController,
                    !(conn instanceof ConsoleConnection),
                    prefConfig.rumbleTranslatorEnabled
                            && prefConfig.rumblePreset == com.limelight.utils.RumblePresets.HAPTIC,
                    prefConfig.dualSenseUsb, nativeHapticsReceived, true);
            if (eligible) {
                eligible = com.limelight.binding.audio.DualSenseHaptics.Companion.device(activityContext) != null;
            }
            if (!eligible) {
                if (voiceCoilsOwner == context) stopVoiceCoils();
                return false;
            }
            // One audio track drives the voice coils of one DualSense: while another controller has them, this one keeps
            // its motor rumble instead of taking the synthesis over at every event.
            if (voiceCoilsOwner != null && voiceCoilsOwner != context) return false;
            // Reuse the USB driver's permission/claim flow; an unavailable audio output keeps normal rumble.
            if (waveformHaptics == null && !waveformHapticsTried) {
                waveformHapticsTried = true;
                waveformHaptics = com.limelight.binding.audio.DualSenseHaptics.Companion.open(activityContext);
            }
            if (waveformHaptics == null) return false;
            if (voiceCoilsOwner != context) {
                stopVoiceCoils();
                voiceCoils = new com.limelight.binding.audio.RumbleVoiceCoils(waveformHaptics);
                voiceCoilsOwner = context;
                ((DualSenseController) context.device).selectAudioHaptics();
            }
            voiceCoils.setLevels(low, high);
            return true;
        }
    }

    /** Native DualSense haptics from the host (0x5601), for the wired DualSense DELOS drives as [controllerNumber]. */
    public void handleControllerHaptics(short controllerNumber, byte[] pcm, int frames) {
        boolean ours = false;
        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber && deviceContext.device instanceof DualSenseController) {
                ours = true;
                break;
            }
        }
        if (!ours) {
            // A Kishi V3 Pro or V3 Pro XL plays it as Sensa HD frames (Vibepollo's 48 kHz, ControllerHaptics.h)
            if (frames > 0) handleSensaHaptics(controllerNumber, pcm, frames * 4, 48000);
            return;
        }
        synchronized (hapticsLock) {
            if (stopped) {
                return;
            }
            if (frames <= 0) return;
            nativeHapticsReceived = true;
            stopVoiceCoils();
            if (waveformHaptics == null && !waveformHapticsTried) {
                waveformHapticsTried = true;
                waveformHaptics = com.limelight.binding.audio.DualSenseHaptics.Companion.open(activityContext);
                LimeLog.info("Waveform haptics for controller " + controllerNumber + ": "
                        + (waveformHaptics != null ? "playing on the DualSense" : "no DualSense audio output"));
            }
            if (waveformHaptics != null) {
                waveformHaptics.playNative(pcm, frames);
            }
        }
    }

    /**
     * One unit of DualSense haptics PCM (the first [bytes] of [pcm], signed 16-bit little-endian stereo at [sampleRate]: a
     * console's 6 kHz, a PC's 48 kHz) for [controllerNumber]: a Kishi V3 Pro or V3 Pro XL on that number plays it as Sensa HD frames
     * (RazerHapticsStream.playWaveform) at the controller rumble strength. True when one did, so the levels the waveform was
     * reduced to are not played on top of it.
     */
    public boolean handleSensaHaptics(short controllerNumber, byte[] pcm, int bytes, int sampleRate) {
        if (stopped || razerHaptics == null || !prefConfig.enableRumble || !razerHaptics.getPlaysWaveform()) return false;
        if (!hasSensaPad(controllerNumber)) return false;
        if (!sensaRouteLogged) {
            sensaRouteLogged = true;
            LimeLog.info("DualSense haptics (" + sampleRate + " Hz) for controller " + controllerNumber
                    + " play as Kishi Sensa HD frames, controller intensity " + prefConfig.controllerRumbleIntensity + " %");
        }
        return razerHaptics.waveform(pcm, bytes, sampleRate, prefConfig.controllerRumbleIntensity);
    }

    private volatile boolean sensaRouteLogged;

    /** Whether a Kishi V3 Pro or V3 Pro XL is [controllerNumber]. */
    private boolean hasSensaPad(short controllerNumber) {
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            if (context.controllerNumber == controllerNumber
                    && com.limelight.binding.input.razer.RazerHaptics.hasSensa(context.vendorId, context.productId)) return true;
        }
        for (UsbDeviceContext context : usbDeviceContexts.all()) {
            if (context.controllerNumber == controllerNumber
                    && com.limelight.binding.input.razer.RazerHaptics.hasSensa(context.vendorId, context.productId)) return true;
        }
        return false;
    }

    private SensorEventListener createSensorListener(final short controllerNumber, final byte motionType, final boolean needsDeviceOrientationCorrection) {
        return new SensorEventListener() {
            private float[] lastValues = new float[3];
            // Gyro smoothing (settings and stream menu: Gyro smoothing). Null for the accelerometer. One filter per
            // listener, so per controller and report rate. The strength is prefConfig.gyroSmoothing, a volatile the
            // stream menu changes live; at 0 the filter returns false and the original path below runs unchanged.
            private final GyroSmoother smoother = motionType == MoonBridge.LI_MOTION_TYPE_GYRO
                    ? new GyroSmoother(prefConfig.gyroSmoothing) : null;
            private boolean smoothing;
            private final float[] smoothed = new float[3];

            @Override
            public void onSensorChanged(SensorEvent sensorEvent) {
                motionRate.onSensorCallback(controllerNumber, motionType);
                float[] values = sensorEvent.values;
                smoothing = false;
                if (smoother != null) {
                    int strength = prefConfig.gyroSmoothing;
                    if (strength != smoother.strength()) {
                        smoother.setStrength(strength);
                    }
                    // Filter the raw reading in the host's units (deg/s) on the sensor's own axes, before the
                    // axis remapping below, so a display rotation never mixes filter state between axes.
                    if (smoother.filter(sensorEvent.timestamp,
                            values[0] * 57.2957795f, values[1] * 57.2957795f, values[2] * 57.2957795f, smoothed)) {
                        values = smoothed;
                        smoothing = true;
                    }
                }

                // Android will invoke our callback any time we get a new reading,
                // even if the values are the same as last time. Don't report a
                // duplicate set of values to save bandwidth.
                if (values[0] == lastValues[0] &&
                        values[1] == lastValues[1] &&
                        values[2] == lastValues[2]) {
                    return;
                }
                else {
                    lastValues[0] = values[0];
                    lastValues[1] = values[1];
                    lastValues[2] = values[2];
                }

                int x = 0;
                int y = 1;
                int z = 2;
                int xFactor = 1;
                int yFactor = 1;
                int zFactor = 1;

                if (needsDeviceOrientationCorrection) {
                    int deviceRotation = activityContext.getWindowManager().getDefaultDisplay().getRotation();
                    switch (deviceRotation) {
                        case Surface.ROTATION_0:
                        case Surface.ROTATION_180:
                            x = 0;
                            y = 2;
                            z = 1;
                            break;

                        case Surface.ROTATION_90:
                        case Surface.ROTATION_270:
                            x = 1;
                            y = 2;
                            z = 0;
                            break;
                    }

                    switch (deviceRotation) {
                        case Surface.ROTATION_0:
                            zFactor = -1;
                            break;
                        case Surface.ROTATION_90:
                            xFactor = -1;
                            zFactor = -1;
                            break;
                        case Surface.ROTATION_180:
                            xFactor = -1;
                            break;
                        case Surface.ROTATION_270:
                            break;
                    }
                }

                if (smoothing) {
                    // Already in deg/s
                    sendMotion(controllerNumber, motionType,
                            values[x] * xFactor,
                            values[y] * yFactor,
                            values[z] * zFactor);
                }
                else if (motionType == MoonBridge.LI_MOTION_TYPE_GYRO) {
                    // Convert from rad/s to deg/s
                    sendMotion(controllerNumber, motionType,
                            sensorEvent.values[x] * xFactor * 57.2957795f,
                            sensorEvent.values[y] * yFactor * 57.2957795f,
                            sensorEvent.values[z] * zFactor * 57.2957795f);
                }
                else {
                    // Pass m/s^2 directly without conversion
                    sendMotion(controllerNumber, motionType,
                            sensorEvent.values[x] * xFactor,
                            sensorEvent.values[y] * yFactor,
                            sensorEvent.values[z] * zFactor);
                }
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        };
    }

    private final InputAge inputAge = InputAge.create();

    static short motionReportRate(short asked) { return (short) (asked > 0 ? 200 : 0); }

    public void handleSetMotionEventState(final short controllerNumber, final byte motionType, short reportRateHz) {
        if (stopped) {
            return;
        }

        // Report rate is restricted to <= 200 Hz without the HIGH_SAMPLING_RATE_SENSORS permission
        // and always that when the PC wants motion at all: Sunshine asks for 100 Hz, whose samples are 5 ms old on average
        reportRateHz = motionReportRate(reportRateHz);

        final int bit = 1 << controllerNumber;
        final AtomicInteger players = motionType == MoonBridge.LI_MOTION_TYPE_GYRO ? gyroPlayers : accelPlayers;
        if (reportRateHz != 0) {
            players.updateAndGet(all -> all | bit);
            if ((nintendoPads & bit) == 0) playStationPads.updateAndGet(pads -> pads | bit);
        }
        else players.updateAndGet(all -> all & ~bit);
        applyMotion(controllerNumber, motionType, reportRateHz);
    }

    /** Whether the player has a gyroscope (or accelerometer) that plays, or would outside Picture-in-Picture. */
    private boolean applyMotion(short controllerNumber, byte motionType, short reportRateHz) {
        final boolean gyro = motionType == MoonBridge.LI_MOTION_TYPE_GYRO;
        boolean ownMotion = false;
        InputDeviceContext source;
        synchronized (sensorLock) {
            for (UsbDeviceContext context : usbDeviceContexts.all()) {
                ownMotion |= plays(context, controllerNumber)
                        && (context.device.getCapabilities() & (gyro ? MoonBridge.LI_CCAP_GYRO : MoonBridge.LI_CCAP_ACCEL)) != 0;
            }
            source = motionSource(controllerNumber, gyro, ownMotion);
            final boolean on = reportRateHz != 0 && !sensorsPaused && !stopped;
            stopMotion(inputDeviceContexts.all(), controllerNumber, gyro, on ? source : null);
            stopMotion(usbDeviceContexts.all(), controllerNumber, gyro, on ? source : null);
            if (on && source != null && (gyro ? source.gyroListener : source.accelListener) == null) {
                final SensorManager sm = source.sensorManager;
                SensorEventListener listener = createSensorListener(controllerNumber, motionType, sm == deviceSensorManager);
                if (gyro) source.gyroListener = listener;
                else source.accelListener = listener;
                sm.registerListener(listener, sm.getDefaultSensor(gyro ? Sensor.TYPE_GYROSCOPE : Sensor.TYPE_ACCELEROMETER), 1000000 / reportRateHz);
            }
        }

        // The MotionSend line follows the motion listeners of the controllers
        startMotionRateLogging();
        return source != null || ownMotion;
    }

    private static boolean plays(InputDeviceContext context, short controllerNumber) {
        return context.assignedControllerNumber && context.controllerNumber == controllerNumber && !context.gone;
    }

    /**
     * Whose sensors play for a player with several controllers, two would pull at the aim: a gamepad's own, the one that plays already, before this
     * device's; null where the USB driver reports a controller's own ({@code ownMotion}). Where the player wants this device's always, a gamepad
     * of player 1 has them as its own. Holds sensorLock.
     */
    private InputDeviceContext motionSource(short controllerNumber, boolean gyro, boolean ownMotion) {
        InputDeviceContext source = null;
        int best = 0;
        for (InputDeviceContext[] contexts : new InputDeviceContext[][] {inputDeviceContexts.all(), usbDeviceContexts.all()}) {
            for (InputDeviceContext context : contexts) {
                final SensorManager sm = context.sensorManager;
                if (sm == null || !plays(context, controllerNumber)) continue;
                final boolean ofDevice = sm == deviceSensorManager;
                if (ownMotion && !(ofDevice && prefConfig.forceMotionSensorsFallbackToDevice)) continue;
                if (sm.getDefaultSensor(gyro ? Sensor.TYPE_GYROSCOPE : Sensor.TYPE_ACCELEROMETER) == null) continue;
                final int rank = (ofDevice ? 1 : 3) + ((gyro ? context.gyroListener : context.accelListener) != null ? 1 : 0);
                if (rank <= best) continue;
                best = rank;
                source = context;
            }
        }
        return source;
    }

    /** Every listener of the player but the {@code source}'s. Holds sensorLock. */
    private static void stopMotion(InputDeviceContext[] contexts, short controllerNumber, boolean gyro, InputDeviceContext source) {
        for (InputDeviceContext context : contexts) {
            final SensorEventListener running = gyro ? context.gyroListener : context.accelListener;
            if (running == null || context == source || !plays(context, controllerNumber)) continue;
            context.sensorManager.unregisterListener(running);
            if (gyro) context.gyroListener = null;
            else context.accelListener = null;
        }
    }

    /** What the host asked for, from whatever the player has now. */
    private void refreshMotion(short controllerNumber) {
        final int bit = 1 << controllerNumber;
        if ((accelPlayers.get() & bit) != 0) applyMotion(controllerNumber, MoonBridge.LI_MOTION_TYPE_ACCEL, motionReportRate((short) 1));
        if ((gyroPlayers.get() & bit) != 0 && !applyMotion(controllerNumber, MoonBridge.LI_MOTION_TYPE_GYRO, motionReportRate((short) 1))) {
            // The last gyroscope has left, but the host keeps the pad: it would go on turning
            conn.sendControllerMotionEvent((byte) controllerNumber, MoonBridge.LI_MOTION_TYPE_GYRO, 0, 0, 0);
        }
    }

    public void handleSetControllerLED(short controllerNumber, byte r, byte g, byte b) {
        if (stopped) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (InputDeviceContext deviceContext : inputDeviceContexts.all()) {
                // Ignore input devices without an RGB LED
                if (deviceContext.controllerNumber == controllerNumber && deviceContext.hasRgbLed) {
                    // Convert the RGB components into the integer value that LightState uses
                    deviceContext.ledArgbValue = 0xFF000000 | ((r << 16) & 0xFF0000) | ((g << 8) & 0xFF00) | (b & 0xFF);

                    backgroundThreadHandler.removeCallbacks(deviceContext.setLedStateRunnable);
                    backgroundThreadHandler.post(deviceContext.setLedStateRunnable);
                }
            }
        }

        for (UsbDeviceContext deviceContext : usbDeviceContexts.all()) {
            if (deviceContext.controllerNumber == controllerNumber && deviceContext.device instanceof DualSenseController) {
                ((DualSenseController) deviceContext.device).setLed(r, g, b);
            }
        }
    }

    public boolean handleButtonUp(KeyEvent event) {
        InputDeviceContext context = getContextForEvent(event);
        if (context == null) {
            return true;
        }

        int keyCode = handleRemapping(context, event);
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME);
        }

        if (prefConfig.flipFaceButtons) {
            keyCode = handleFlipFaceButtons(keyCode);
        }

        // Delos: what is down on the host comes up with the button; on a PC stream Guide/Home and Back are a tap or a hold (handleButtonDown)
        TapHoldButton tapHold = context.tapHold(keyCode);
        if (tapHold != null) {
            tapHold.cancelTimer();
            if (event.isCanceled()) {
                tapHold.gesture.reset();
                refreshGuideState(context);
                return true;
            }
            GuideTapHold.Action upAction = tapHold.gesture.onUp();
            LimeLog.info("Tap/hold " + KeyEvent.keyCodeToString(keyCode) + " from " + context.name + " up: " + upAction);
            switch (upAction) {
            case GUIDE_UP:
                refreshGuideState(context);
                break;
            case GUIDE_TAP:
                tapHold.pulseGuide(context);
                break;
            default:
                break;
            }
            return true;
        }

        if (isScreenshotButton(context, keyCode)) return true;

        // If the button hasn't been down long enough, sleep for a bit before sending the up event
        // This allows "instant" button presses (like OUYA's virtual menu button) to work. This
        // path should not be triggered during normal usage.
        int buttonDownTime = (int)(event.getEventTime() - event.getDownTime());
        if (buttonDownTime < ControllerHandler.MINIMUM_BUTTON_DOWN_TIME_MS)
        {
            // Since our sleep time is so short (<= 25 ms), it shouldn't cause a problem doing this
            // in the UI thread.
            try {
                Thread.sleep(ControllerHandler.MINIMUM_BUTTON_DOWN_TIME_MS - buttonDownTime);
            } catch (InterruptedException e) {
                e.printStackTrace();

                // InterruptedException clears the thread's interrupt status. Since we can't
                // handle that here, we will re-interrupt the thread to set the interrupt
                // status back to true.
                Thread.currentThread().interrupt();
            }
        }

        switch (keyCode) {
        case KeyEvent.KEYCODE_BUTTON_START:
        case KeyEvent.KEYCODE_MENU:
            context.startUpTime = event.getEventTime();
            // Sometimes we'll get a spurious key up event on controller disconnect.
            // Make sure it's real by checking that the key is actually down before taking
            // any action.
            if ((context.inputMap & ControllerPacket.PLAY_FLAG) != 0 && !event.isCanceled() &&
                    context.startUpTime - context.startDownTime > ControllerHandler.START_DOWN_TIME_MOUSE_MODE_MS) {
                // Delos: a quick double Start (held the second time) opens the stream menu
                if (context.backMenuPending){
                    context.backMenuPending = false;
                    gestures.showGameMenu();
                } else if (prefConfig.mouseEmulation && !(conn instanceof ConsoleConnection)) {
                    // A console has no mouse: holding Start never turns mouse emulation on in its stream
                    context.toggleMouseEmulation();
                }
            }
            context.inputMap &= ~ControllerPacket.PLAY_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_SELECT:
            context.inputMap &= ~ControllerPacket.BACK_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_LEFT:
            if (context.hatXAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~ControllerPacket.LEFT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_RIGHT:
            if (context.hatXAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~ControllerPacket.RIGHT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_UP:
            if (context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~ControllerPacket.UP_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN:
            if (context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~ControllerPacket.DOWN_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_UP_LEFT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~(ControllerPacket.UP_FLAG | ControllerPacket.LEFT_FLAG);
            break;
        case KeyEvent.KEYCODE_DPAD_UP_RIGHT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~(ControllerPacket.UP_FLAG | ControllerPacket.RIGHT_FLAG);
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN_LEFT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~(ControllerPacket.DOWN_FLAG | ControllerPacket.LEFT_FLAG);
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN_RIGHT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap &= ~(ControllerPacket.DOWN_FLAG | ControllerPacket.RIGHT_FLAG);
            break;
        case KeyEvent.KEYCODE_BUTTON_B:
            context.inputMap &= ~ControllerPacket.B_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_CENTER:
        case KeyEvent.KEYCODE_BUTTON_A:
            context.inputMap &= ~ControllerPacket.A_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_X:
            context.inputMap &= ~ControllerPacket.X_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_Y:
            context.inputMap &= ~ControllerPacket.Y_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_L1:
            context.inputMap &= ~ControllerPacket.LB_FLAG;
            context.lastLbUpTime = event.getEventTime();
            break;
        case KeyEvent.KEYCODE_BUTTON_R1:
            context.inputMap &= ~ControllerPacket.RB_FLAG;
            context.lastRbUpTime = event.getEventTime();
            break;
        case KeyEvent.KEYCODE_BUTTON_THUMBL:
            context.inputMap &= ~ControllerPacket.LS_CLK_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_THUMBR:
            context.inputMap &= ~ControllerPacket.RS_CLK_FLAG;
            break;
        case KeyEvent.KEYCODE_MEDIA_RECORD: // Xbox Series X Share button
            context.inputMap &= ~ControllerPacket.MISC_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_1: // PS4/PS5 touchpad button (prior to 4.10)
            context.inputMap &= ~ControllerPacket.TOUCHPAD_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_L2:
            if (context.leftTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return true;
            }
            context.leftTrigger = 0;
            break;
        case KeyEvent.KEYCODE_BUTTON_R2:
            if (context.rightTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return true;
            }
            context.rightTrigger = 0;
            break;
        case KeyEvent.KEYCODE_UNKNOWN:
            // Paddles aren't mapped in any of the Android key layout files,
            // so we need to handle the evdev key codes directly.
            if (context.hasPaddles) {
                switch (event.getScanCode()) {
                    case 0x2c4: // BTN_TRIGGER_HAPPY5
                        context.inputMap &= ~ControllerPacket.PADDLE1_FLAG;
                        break;
                    case 0x2c5: // BTN_TRIGGER_HAPPY6
                        context.inputMap &= ~ControllerPacket.PADDLE2_FLAG;
                        break;
                    case 0x2c6: // BTN_TRIGGER_HAPPY7
                        context.inputMap &= ~ControllerPacket.PADDLE3_FLAG;
                        break;
                    case 0x2c7: // BTN_TRIGGER_HAPPY8
                        context.inputMap &= ~ControllerPacket.PADDLE4_FLAG;
                        break;
                    default:
                        return false;
                }
            }
            else {
                return false;
            }
            break;
        default:
            return false;
        }

        // Check if we're emulating the select button
        if ((context.emulatingButtonFlags & ControllerHandler.EMULATING_SELECT) != 0)
        {
            // If either start or LB is up, select comes up too
            if ((context.inputMap & ControllerPacket.PLAY_FLAG) == 0 ||
                (context.inputMap & ControllerPacket.LB_FLAG) == 0)
            {
                context.inputMap &= ~ControllerPacket.BACK_FLAG;

                context.emulatingButtonFlags &= ~ControllerHandler.EMULATING_SELECT;
            }
        }

        // Check if we're emulating the special button
        if ((context.emulatingButtonFlags & ControllerHandler.EMULATING_SPECIAL) != 0)
        {
            // If either start or select and RB is up, the special button comes up too
            if ((context.inputMap & ControllerPacket.PLAY_FLAG) == 0 ||
                ((context.inputMap & ControllerPacket.BACK_FLAG) == 0 &&
                 (context.inputMap & ControllerPacket.RB_FLAG) == 0))
            {
                context.inputMap &= ~ControllerPacket.SPECIAL_BUTTON_FLAG;

                context.emulatingButtonFlags &= ~ControllerHandler.EMULATING_SPECIAL;
            }
        }

        // Check if we're emulating the touchpad button
        if ((context.emulatingButtonFlags & ControllerHandler.EMULATING_TOUCHPAD) != 0)
        {
            // If either select or LB is up, touchpad comes up too
            if ((context.inputMap & ControllerPacket.BACK_FLAG) == 0 ||
                    (context.inputMap & ControllerPacket.LB_FLAG) == 0)
            {
                context.inputMap &= ~ControllerPacket.TOUCHPAD_FLAG;

                context.emulatingButtonFlags &= ~ControllerHandler.EMULATING_TOUCHPAD;
                diag(() -> "ClickpadEmu released the emulated TOUCHPAD on pad " + context.controllerNumber + " (BACK down "
                        + ((context.inputMap & ControllerPacket.BACK_FLAG) != 0) + ", LB down "
                        + ((context.inputMap & ControllerPacket.LB_FLAG) != 0) + ", buttons now 0x"
                        + String.format(java.util.Locale.ROOT, "%04x", context.inputMap) + ")");
            }
        }

        sendControllerInputPacket(context);

        return true;
    }

    public boolean handleButtonDown(KeyEvent event) {
        InputDeviceContext context = getContextForEvent(event);
        if (context == null) {
            return true;
        }

        int keyCode = handleRemapping(context, event);
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME);
        }

        if (prefConfig.flipFaceButtons) {
            keyCode = handleFlipFaceButtons(keyCode);
        }

        // Delos: on a console Guide/Home and Back are its own button from the press. On a PC stream both are decided on release (a tap: Guide) or
        // after the hold time (Task View)
        TapHoldButton tapHold = context.tapHold(keyCode);
        if (tapHold != null) {
            final boolean home = keyCode == KeyEvent.KEYCODE_BUTTON_MODE;
            if (home) {
                context.hasMode = true;
            }
            // Held over the end of a menu or a lost focus, it repeats: only a new press counts
            if (event.getRepeatCount() > 0) return true;
            if (home ? homeFromThePress : conn instanceof ConsoleConnection) {
                if (tapHold.gesture.pressGuide(event.getEventTime())) refreshGuideState(context);
                return true;
            }
            tapHold.press(event.getEventTime());
            return true;
        }

        if (isScreenshotButton(context, keyCode)) {
            if (event.getRepeatCount() == 0 && !inputSuspended) gestures.takeStreamScreenshot();
            return true;
        }

        switch (keyCode) {
        case KeyEvent.KEYCODE_BUTTON_START:
        case KeyEvent.KEYCODE_MENU:
            if (event.getRepeatCount() == 0) {
                context.startDownTime = event.getEventTime();
                if (context.startDownTime - context.startUpTime <= ControllerHandler.QUICK_MENU_FIRST_STAGE_MS) {
                    context.backMenuPending = true;
                } else {
                    context.backMenuPending = false;
                }
            }
            context.inputMap |= ControllerPacket.PLAY_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_SELECT:
            context.hasSelect = true;
            context.inputMap |= ControllerPacket.BACK_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_LEFT:
            if (context.hatXAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.LEFT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_RIGHT:
            if (context.hatXAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.RIGHT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_UP:
            if (context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.UP_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN:
            if (context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.DOWN_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_UP_LEFT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.UP_FLAG | ControllerPacket.LEFT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_UP_RIGHT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.UP_FLAG | ControllerPacket.RIGHT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN_LEFT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.DOWN_FLAG | ControllerPacket.LEFT_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_DOWN_RIGHT:
            if (context.hatXAxisUsed && context.hatYAxisUsed) {
                // Suppress this duplicate event if we have a hat
                return true;
            }
            context.inputMap |= ControllerPacket.DOWN_FLAG | ControllerPacket.RIGHT_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_B:
            context.inputMap |= ControllerPacket.B_FLAG;
            break;
        case KeyEvent.KEYCODE_DPAD_CENTER:
        case KeyEvent.KEYCODE_BUTTON_A:
            context.inputMap |= ControllerPacket.A_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_X:
            context.inputMap |= ControllerPacket.X_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_Y:
            context.inputMap |= ControllerPacket.Y_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_L1:
            context.inputMap |= ControllerPacket.LB_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_R1:
            context.inputMap |= ControllerPacket.RB_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_THUMBL:
            context.inputMap |= ControllerPacket.LS_CLK_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_THUMBR:
            context.inputMap |= ControllerPacket.RS_CLK_FLAG;
            break;
        case KeyEvent.KEYCODE_MEDIA_RECORD: // Xbox Series X Share button
            context.inputMap |= ControllerPacket.MISC_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_1: // PS4/PS5 touchpad button (prior to 4.10)
            context.inputMap |= ControllerPacket.TOUCHPAD_FLAG;
            break;
        case KeyEvent.KEYCODE_BUTTON_L2:
            if (context.leftTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return true;
            }
            context.leftTrigger = (byte)0xFF;
            break;
        case KeyEvent.KEYCODE_BUTTON_R2:
            if (context.rightTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return true;
            }
            context.rightTrigger = (byte)0xFF;
            break;
        case KeyEvent.KEYCODE_UNKNOWN:
            // Paddles aren't mapped in any of the Android key layout files,
            // so we need to handle the evdev key codes directly.
            if (context.hasPaddles) {
                switch (event.getScanCode()) {
                    case 0x2c4: // BTN_TRIGGER_HAPPY5
                        context.inputMap |= ControllerPacket.PADDLE1_FLAG;
                        break;
                    case 0x2c5: // BTN_TRIGGER_HAPPY6
                        context.inputMap |= ControllerPacket.PADDLE2_FLAG;
                        break;
                    case 0x2c6: // BTN_TRIGGER_HAPPY7
                        context.inputMap |= ControllerPacket.PADDLE3_FLAG;
                        break;
                    case 0x2c7: // BTN_TRIGGER_HAPPY8
                        context.inputMap |= ControllerPacket.PADDLE4_FLAG;
                        break;
                    default:
                        return false;
                }
            }
            else {
                return false;
            }
            break;
        default:
            return false;
        }

        // Delos: Start+Back+LB+RB no longer quits the stream; the Delos stream menu (a tap of Guide or Back)
        // has Disconnect and Quit game.

        // Start+LB acts like select for controllers with one button
        if (!context.hasSelect) {
            if (context.inputMap == (ControllerPacket.PLAY_FLAG | ControllerPacket.LB_FLAG) ||
                    (context.inputMap == ControllerPacket.PLAY_FLAG &&
                            event.getEventTime() - context.lastLbUpTime <= MAXIMUM_BUMPER_UP_DELAY_MS))
            {
                context.inputMap &= ~(ControllerPacket.PLAY_FLAG | ControllerPacket.LB_FLAG);
                context.inputMap |= ControllerPacket.BACK_FLAG;

                context.emulatingButtonFlags |= ControllerHandler.EMULATING_SELECT;
            }
        }
        else if (context.needsClickpadEmulation) {
            // Select+LB acts like the clickpad of a PlayStation console's controller; a PC gets it with Select alone (hostButtons)
            if (context.inputMap == (ControllerPacket.BACK_FLAG | ControllerPacket.LB_FLAG) ||
                    (context.inputMap == ControllerPacket.BACK_FLAG &&
                            event.getEventTime() - context.lastLbUpTime <= MAXIMUM_BUMPER_UP_DELAY_MS))
            {
                context.inputMap &= ~(ControllerPacket.BACK_FLAG | ControllerPacket.LB_FLAG);
                context.inputMap |= ControllerPacket.TOUCHPAD_FLAG;

                context.emulatingButtonFlags |= ControllerHandler.EMULATING_TOUCHPAD;
                diag(() -> "ClickpadEmu injected TOUCHPAD and swallowed BACK+LB on pad " + context.controllerNumber
                        + " (buttons now 0x" + String.format(java.util.Locale.ROOT, "%04x", context.inputMap) + ")");
            }
        }

        // If there is a physical select button, we'll use Start+Select as the special button combo
        // otherwise we'll use Start+RB.
        if (!context.hasMode) {
            if (context.hasSelect) {
                if (context.inputMap == (ControllerPacket.PLAY_FLAG | ControllerPacket.BACK_FLAG)) {
                    context.inputMap &= ~(ControllerPacket.PLAY_FLAG | ControllerPacket.BACK_FLAG);
                    context.inputMap |= ControllerPacket.SPECIAL_BUTTON_FLAG;

                    context.emulatingButtonFlags |= ControllerHandler.EMULATING_SPECIAL;
                }
            }
            else {
                if (context.inputMap == (ControllerPacket.PLAY_FLAG | ControllerPacket.RB_FLAG) ||
                        (context.inputMap == ControllerPacket.PLAY_FLAG &&
                                event.getEventTime() - context.lastRbUpTime <= MAXIMUM_BUMPER_UP_DELAY_MS))
                {
                    context.inputMap &= ~(ControllerPacket.PLAY_FLAG | ControllerPacket.RB_FLAG);
                    context.inputMap |= ControllerPacket.SPECIAL_BUTTON_FLAG;

                    context.emulatingButtonFlags |= ControllerHandler.EMULATING_SPECIAL;
                }
            }
        }

        // We don't need to send repeat key down events, but the platform
        // sends us events that claim to be repeats but they're from different
        // devices, so we just send them all and deal with some duplicates.
        sendControllerInputPacket(context);
        return true;
    }

    /** Whether the key is a Share that takes DELOS' screenshot; a PlayStation pad has none (its Create is Select). */
    private boolean isScreenshotButton(InputDeviceContext context, int keyCode) {
        return shareIsScreenshot && keyCode == KeyEvent.KEYCODE_MEDIA_RECORD
                && (context.inputDevice == null || controllerType(context.inputDevice) != MoonBridge.LI_CTYPE_PS);
    }

    public void reportOscState(int buttonFlags,
                               short leftStickX, short leftStickY,
                               short rightStickX, short rightStickY,
                               byte leftTrigger, byte rightTrigger) {
        defaultContext.leftStickX = leftStickX;
        defaultContext.leftStickY = leftStickY;

        defaultContext.rightStickX = rightStickX;
        defaultContext.rightStickY = rightStickY;

        defaultContext.leftTrigger = leftTrigger;
        defaultContext.rightTrigger = rightTrigger;

        defaultContext.inputMap = buttonFlags;

        sendControllerInputPacket(defaultContext);
    }

    @Override
    public void reportControllerState(int controllerId, int buttonFlags,
                                      float leftStickX, float leftStickY,
                                      float rightStickX, float rightStickY,
                                      float leftTrigger, float rightTrigger) {
        // The driver goes on until the activity is gone, the stream may be over
        if (stopped) return;
        synchronized (inputLock) {
            UsbDeviceContext context = usbDeviceContexts.get(controllerId);
            if (context == null) return;
            handleUsbReport(context, buttonFlags, leftStickX, leftStickY, rightStickX, rightStickY, leftTrigger, rightTrigger);
        }
    }

    private void handleUsbReport(UsbDeviceContext context, int buttonFlags, float leftStickX, float leftStickY, float rightStickX, float rightStickY,
                                 float leftTrigger, float rightTrigger) {
        // Delos: Android sees none of this controller's input. The open stream menu gets it as keys (below), the closed one its buttons, which
        // open it on every stream, over the Full keyboard too
        final boolean menuOpen = gestures.isStreamMenuOpen();
        // A DualSense's bit is its mute button, which is the host's
        if (shareIsScreenshot && context.device.getType() != MoonBridge.LI_CTYPE_PS) {
            final boolean share = (buttonFlags & ControllerPacket.MISC_FLAG) != 0;
            if (share && !context.usbShareDown && !menuOpen && !inputSuspended) mainThreadHandler.post(gestures::takeStreamScreenshot);
            context.usbShareDown = share;
            buttonFlags &= ~ControllerPacket.MISC_FLAG;
        }
        // The Guide/PS button of a controller DELOS drives over USB (a wired DualSense), like that of one Android drives (handleButtonDown): its flag
        // reaches the host only through that decision, made here so that a chord's Guide goes out before the other button. With the menu open it is
        // no press for the PC, and held over the menu's end no new one
        final boolean guide = (buttonFlags & ControllerPacket.SPECIAL_BUTTON_FLAG) != 0;
        if (guide != context.usbGuideDown) {
            context.usbGuideDown = guide;
            if (!guide) usbGuideUp(context);
            else if (!inputSuspended && (!menuOpen || conn instanceof ConsoleConnection)) usbGuideDown(context);
        }
        if (!menuOpen) {
            final int triggers = (leftTrigger > TRIGGER_PULLED ? L2_PULLED : 0) | (rightTrigger > TRIGGER_PULLED ? R2_PULLED : 0);
            final int all = buttonFlags | triggers & ownMenuButtons;
            final int passed = menuShortcut(context, all);
            if ((all & ~passed & L2_PULLED) != 0) leftTrigger = 0;
            if ((all & ~passed & R2_PULLED) != 0) rightTrigger = 0;
            buttonFlags = passed & ~(L2_PULLED | R2_PULLED);
            // Delos: the Full keyboard owns the physical controllers
            if (inputSuspended) {
                return;
            }
        }

        Vector2d leftStickVector = context.stick(leftStickX, leftStickY);

        handleDeadZone(leftStickVector, context.leftStickDeadzoneRadius);

        context.leftStickX = (short) (leftStickVector.getX() * 0x7FFE);
        context.leftStickY = (short) (-leftStickVector.getY() * 0x7FFE);

        Vector2d rightStickVector = context.stick(rightStickX, rightStickY);

        handleDeadZone(rightStickVector, context.rightStickDeadzoneRadius);

        context.rightStickX = (short) (rightStickVector.getX() * 0x7FFE);
        context.rightStickY = (short) (-rightStickVector.getY() * 0x7FFE);

        if (leftTrigger <= context.triggerDeadzone) {
            leftTrigger = 0;
        }
        if (rightTrigger <= context.triggerDeadzone) {
            rightTrigger = 0;
        }

        context.leftTrigger = (byte)(leftTrigger * 0xFF);
        context.rightTrigger = (byte)(rightTrigger * 0xFF);

        buttonFlags &= ~ControllerPacket.SPECIAL_BUTTON_FLAG;
        // While the stream menu is open, this controller drives it and the host sees it let go
        if (menuOpen) {
            // Held over the menu's end, the button that closed it is no press for the game
            context.menuKept = buttonFlags;
            int menuFlags = buttonFlags;
            if (leftStickY > MENU_STICK) menuFlags |= ControllerPacket.DOWN_FLAG;
            if (leftStickY < -MENU_STICK) menuFlags |= ControllerPacket.UP_FLAG;
            if (leftStickX > MENU_STICK) menuFlags |= ControllerPacket.RIGHT_FLAG;
            if (leftStickX < -MENU_STICK) menuFlags |= ControllerPacket.LEFT_FLAG;
            menuKeys(context, menuFlags);
            if (context.holdsAnything()) {
                clearControllerState(context);
                sendControllerInputPacket(context);
            }
            return;
        }
        if (context.guideHeld()) buttonFlags |= ControllerPacket.SPECIAL_BUTTON_FLAG;
        context.inputMap = buttonFlags;

        sendControllerInputPacket(context);
    }

    /** Delos: the stream menu hears which of a USB controller's buttons changed. */
    private void menuKeys(UsbDeviceContext context, int flags) { menuKeys(context, flags, 0); }

    private void menuKeys(UsbDeviceContext context, int flags, int eventFlags) {
        final int changed = flags ^ context.menuFlags;
        context.menuFlags = flags;
        if (changed != 0) mainThreadHandler.post(() -> sendMenuKeys(changed, flags, eventFlags));
    }

    /**
     * Delos: a USB controller's buttons for the closed stream menu, which opens with Select + Start and the player's own buttons. Returns those
     * the host gets: as with a controller Android drives, the one that completes them is kept back until it is let go (ButtonShortcut), so the
     * game opens no menu of its own; and so is the B that closes a first-use hint (StreamHints).
     */
    private int menuShortcut(UsbDeviceContext context, int flags) {
        // Guide is the menu's only when the player chose it
        final int buttons = flags & (~ControllerPacket.SPECIAL_BUTTON_FLAG | ownMenuButtons), pressed = buttons & ~context.menuFlags;
        final int both = ControllerPacket.PLAY_FLAG | ControllerPacket.BACK_FLAG;
        if ((buttons & both) == both) context.menuKept |= both & pressed;
        if ((buttons & ownMenuButtons) == ownMenuButtons) context.menuKept |= ownMenuButtons & pressed;
        if ((pressed & ControllerPacket.B_FLAG) != 0 && gestures.isStreamHintOpen()) context.menuKept |= ControllerPacket.B_FLAG;
        context.menuKept &= buttons;
        menuKeys(context, buttons);
        return flags & ~context.menuKept;
    }

    /** Delos: the stream menu's keys of a USB controller, from the buttons that changed and those down now. */
    private void sendMenuKeys(int changed, int down, int eventFlags) {
        long now = SystemClock.uptimeMillis();
        for (int[] pair : MENU_KEYS) {
            if ((changed & pair[0]) == 0) continue;
            int action = (down & pair[0]) != 0 ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP;
            gestures.streamMenuKey(new KeyEvent(now, now, action, pair[1], 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, eventFlags, InputDevice.SOURCE_GAMEPAD));
        }
    }

    /** A USB controller's triggers beside its buttons: no flags of a packet. */
    private static final int L2_PULLED = 1 << 30, R2_PULLED = 1 << 29;
    /** And its sticks. */
    private static final int LEFT_PUSHED = 1 << 28, RIGHT_PUSHED = 1 << 27;
    private static final int STICK_PUSHED = 0x7FFE / 2;
    /** How far a trigger moves (of 1) to be a press. */
    private static final float TRIGGER_PULLED = 0.5f;

    /** A USB controller's buttons as the keys the stream menu reads. */
    private static final int[][] MENU_KEYS = {
            {ControllerPacket.UP_FLAG, KeyEvent.KEYCODE_DPAD_UP}, {ControllerPacket.DOWN_FLAG, KeyEvent.KEYCODE_DPAD_DOWN},
            {ControllerPacket.LEFT_FLAG, KeyEvent.KEYCODE_DPAD_LEFT}, {ControllerPacket.RIGHT_FLAG, KeyEvent.KEYCODE_DPAD_RIGHT},
            {ControllerPacket.A_FLAG, KeyEvent.KEYCODE_BUTTON_A}, {ControllerPacket.B_FLAG, KeyEvent.KEYCODE_BUTTON_B},
            {ControllerPacket.X_FLAG, KeyEvent.KEYCODE_BUTTON_X}, {ControllerPacket.Y_FLAG, KeyEvent.KEYCODE_BUTTON_Y},
            {ControllerPacket.LB_FLAG, KeyEvent.KEYCODE_BUTTON_L1}, {ControllerPacket.RB_FLAG, KeyEvent.KEYCODE_BUTTON_R1},
            {ControllerPacket.LS_CLK_FLAG, KeyEvent.KEYCODE_BUTTON_THUMBL}, {ControllerPacket.RS_CLK_FLAG, KeyEvent.KEYCODE_BUTTON_THUMBR},
            {ControllerPacket.PLAY_FLAG, KeyEvent.KEYCODE_BUTTON_START}, {ControllerPacket.BACK_FLAG, KeyEvent.KEYCODE_BUTTON_SELECT},
            {ControllerPacket.SPECIAL_BUTTON_FLAG, KeyEvent.KEYCODE_BUTTON_MODE},
            {L2_PULLED, KeyEvent.KEYCODE_BUTTON_L2}, {R2_PULLED, KeyEvent.KEYCODE_BUTTON_R2},
    };

    /** The player's own buttons for the stream menu ([keyCodes]) as a USB controller's flags; 0 when it cannot press them all. */
    private static int menuFlags(java.util.Set<Integer> keyCodes) {
        int flags = 0, found = 0;
        for (int[] pair : MENU_KEYS) {
            if (keyCodes.contains(pair[1])) { flags |= pair[0]; found++; }
        }
        return found == keyCodes.size() ? flags : 0;
    }
    /** How far a stick moves (of 1) to be a menu direction. */
    private static final float MENU_STICK = 0.6f;

    /** Delos: a USB controller's Guide/PS button went down, as handleButtonDown. */
    private void usbGuideDown(InputDeviceContext context) {
        final long now = SystemClock.uptimeMillis();
        if (!homeFromThePress) context.guideTapHold.press(now);
        else if (context.guideTapHold.gesture.pressGuide(now)) refreshGuideState(context);
    }

    /** Delos: and up, as handleButtonUp. */
    private void usbGuideUp(InputDeviceContext context) {
        TapHoldButton tapHold = context.guideTapHold;
        tapHold.cancelTimer();
        GuideTapHold.Action action = tapHold.gesture.onUp();
        if (action == GuideTapHold.Action.GUIDE_UP) refreshGuideState(context);
        else if (action == GuideTapHold.Action.GUIDE_TAP) tapHold.pulseGuide(context);
    }

    @Override
    public void reportControllerMotion(int controllerId, byte motionType, float motionX, float motionY, float motionZ) {
        GenericControllerContext context = stopped ? null : usbDeviceContexts.get(controllerId);
        if (context == null) {
            return;
        }

        // This device's sensors play for the player instead ([motionSource])
        if ((motionMask(motionType == MoonBridge.LI_MOTION_TYPE_GYRO) & 1 << context.controllerNumber) != 0) return;
        motionRate.onSensorCallback(context.controllerNumber, motionType);
        sendMotion(context.controllerNumber, motionType, motionX, motionY, motionZ);
    }

    @Override
    public void deviceRemoved(AbstractController controller) {
        UsbDeviceContext context = usbDeviceContexts.get(controller.getControllerId());
        if (context != null) {
            LimeLog.info("Removed controller: "+controller.getControllerId());
            // As in onInputDeviceRemoved
            controllers = countControllers(-1) - 1;
            // The stream menu would take its buttons for held, and the next controller's Start for the end of the shortcut
            menuKeys(context, 0, KeyEvent.FLAG_CANCELED);
            release(context, usbDeviceContexts);
            context.destroy();
            if (context.assignedControllerNumber) refreshMotion(context.controllerNumber);
            padRemoved(context);
            mainThreadHandler.post(this::controllersMoved);
        }
    }

    @Override
    public void deviceAdded(AbstractController controller) {
        if (stopped) {
            return;
        }

        UsbDeviceContext context = createUsbDeviceContextForDevice(controller);
        usbDeviceContexts.put(context);
        mainThreadHandler.post(this::controllersMoved);
    }

    @Override
    public void deviceLeftToAndroid(String usbName) {
        LimeLog.info("The USB driver does not run " + usbName + ": Android's controller plays");
        leftToAndroid.add(usbName);
        for (InputDeviceContext context : inputDeviceContexts.all()) context.takenByUsbDriver = null;
    }

    class GenericControllerContext {
        public int id;
        public boolean external;

        public int vendorId;
        public int productId;

        public float leftStickDeadzoneRadius;
        public float rightStickDeadzoneRadius;
        public float triggerDeadzone;

        public boolean assignedControllerNumber;
        public boolean reservedControllerNumber;
        public short controllerNumber;

        public int inputMap = 0;
        public byte leftTrigger = 0x00;
        public byte rightTrigger = 0x00;
        public short rightStickX = 0x0000;
        public short rightStickY = 0x0000;
        public short leftStickX = 0x0000;
        public short leftStickY = 0x0000;

        // Of this controller alone: two USB controllers report at the same time
        private final Vector2d stick = new Vector2d();

        Vector2d stick(float x, float y) {
            stick.initialize(x, y);
            return stick;
        }

        boolean holdsAnything() {
            return (inputMap | leftTrigger | rightTrigger | leftStickX | leftStickY | rightStickX | rightStickY) != 0;
        }

        /** The buttons the host hears of: those that are down ({@link #inputMap}). */
        int hostButtons() { return inputMap; }

        public boolean mouseEmulationActive;
        public boolean mouseEmulationXDown = false;
        public int mouseEmulationPixelMultiplier = 1;

        public int mouseEmulationLastInputMap;
        public final int mouseEmulationReportPeriod = 50;

        public final Runnable mouseEmulationRunnable = new Runnable() {
            @Override
            public void run() {
                if (!mouseEmulationActive) {
                    return;
                }

                // Send mouse events from analog sticks
                if (prefConfig.analogStickForScrolling == PreferenceConfiguration.AnalogStickForScrolling.RIGHT) {

                    // Changed absolute value
                    sendEmulatedMouseMove(leftStickX, leftStickY, mouseEmulationXDown, mouseEmulationPixelMultiplier);
                    sendEmulatedMouseScroll(rightStickX, rightStickY);
                }
                else if (prefConfig.analogStickForScrolling == PreferenceConfiguration.AnalogStickForScrolling.LEFT) {
                    sendEmulatedMouseMove(rightStickX, rightStickY, mouseEmulationXDown, mouseEmulationPixelMultiplier);
                    sendEmulatedMouseScroll(leftStickX, leftStickY);
                }
                else {
                    sendEmulatedMouseMove(leftStickX, leftStickY, mouseEmulationXDown, mouseEmulationPixelMultiplier);
                    sendEmulatedMouseMove(rightStickX, rightStickY, mouseEmulationXDown, mouseEmulationPixelMultiplier);
                }

                // Requeue the callback
                mainThreadHandler.postDelayed(this, mouseEmulationReportPeriod);
            }
        };

        public void toggleMouseEmulation() {
            mainThreadHandler.removeCallbacks(mouseEmulationRunnable);
            mouseEmulationActive = !mouseEmulationActive;
            DelosToast.show(activityContext, activityContext.getString(mouseEmulationActive
                    ? R.string.stream_mouse_emulation_on : R.string.stream_mouse_emulation_off), DelosToast.SHORT);

            if (mouseEmulationActive) {
                mainThreadHandler.postDelayed(mouseEmulationRunnable, mouseEmulationReportPeriod);
            } else {
                releaseEmulatedMouseButtons();
            }
        }

        /**
         * Delos (DELOS-STREAM/DELOS-android#98): releases the left/right clicks that A/B are holding in
         * mouse emulation, as DELOS for Apple does, so a click never stays down on the PC when the pad
         * goes away or emulation is turned off mid-press.
         */
        void releaseEmulatedMouseButtons() {
            if ((mouseEmulationLastInputMap & ControllerPacket.A_FLAG) != 0) {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
            }
            if ((mouseEmulationLastInputMap & ControllerPacket.B_FLAG) != 0) {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
            }
            mouseEmulationLastInputMap = 0;
        }

        public void destroy() {
            if (mouseEmulationActive) {
                releaseEmulatedMouseButtons();
            }
            mouseEmulationActive = false;
            mainThreadHandler.removeCallbacks(mouseEmulationRunnable);
        }

        public void sendControllerArrival() {}

    }

    /** Delos: one short press of Guide, for a Back without a release of its own (the system's gesture) and for the menus. Main thread. */
    public void tapGuide() {
        defaultContext.backTapHold.pulseGuide(defaultContext);
    }

    /**
     * Delos: the input goes elsewhere (the stream menu, the Full keyboard, a lost focus), and releases with it: what the controllers Android drives
     * hold is let go on the host, and a Back or Home that is not decided yet does nothing any more. A tap's short pulse ends by itself. The
     * controllers DELOS drives over USB go on reporting: here only their Guide, the rest where the menu or the keyboard takes them
     * ([reportControllerState], [setInputSuspended]).
     */
    public void releaseHeld() {
        releaseGuide(defaultContext);
        for (UsbDeviceContext context : usbDeviceContexts.all()) releaseGuide(context);
        for (InputDeviceContext context : inputDeviceContexts.all()) {
            releaseGuide(context);
            releaseTouches(context);
            if (!context.holdsAnything()) continue;
            clearControllerState(context);
            if (context.guideHeld()) context.inputMap = ControllerPacket.SPECIAL_BUTTON_FLAG;
            sendNeutralPacket(context);
        }
    }

    private void releaseGuide(InputDeviceContext context) {
        context.backTapHold.cancelTimer();
        boolean back = context.backTapHold.gesture.reset(), guide = context.guideTapHold.gesture.reset();
        if (back || guide) refreshGuideState(context);
    }

    /** Preserve Guide while either physical button or a tap's short pulse still owns it. */
    private void refreshGuideState(InputDeviceContext context) {
        synchronized (inputLock) {
            if (context.guideHeld()) context.inputMap |= ControllerPacket.SPECIAL_BUTTON_FLAG;
            else context.inputMap &= ~ControllerPacket.SPECIAL_BUTTON_FLAG;
            sendControllerInputPacket(context);
        }
    }

    /** One Guide/Home or Back button: its tap/hold decision and the hold timer of the current press. */
    final class TapHoldButton {
        final GuideTapHold gesture = new GuideTapHold();
        // A USB controller's reports come on a thread of their own
        volatile Runnable timer;
        volatile Runnable pulseRelease;

        /** The button went down on a PC stream: the release or the hold time decides. */
        void press(long at) {
            if (!gesture.onDown(at)) return;
            timer = () -> {
                timer = null;
                if (gesture.onHoldTimeout(SystemClock.uptimeMillis()) == GuideTapHold.Action.TASK_VIEW) StreamKeyHandler.sendKeys(conn, TASK_VIEW_KEYS);
            };
            mainThreadHandler.postAtTime(timer, at + GuideTapHold.HOLD_MS);
        }

        boolean holdsGuide() { return gesture.isGuideDown() || pulseRelease != null; }

        void pulseGuide(InputDeviceContext context) {
            if (pulseRelease != null) mainThreadHandler.removeCallbacks(pulseRelease);
            pulseRelease = () -> {
                pulseRelease = null;
                refreshGuideState(context);
            };
            refreshGuideState(context);
            mainThreadHandler.postDelayed(pulseRelease, GUIDE_TAP_PULSE_MS);
        }

        void cancelTimer() {
            final Runnable waiting = timer;
            if (waiting != null) {
                mainThreadHandler.removeCallbacks(waiting);
                timer = null;
            }
        }

        void forget() {
            cancelTimer();
            if (pulseRelease != null) {
                mainThreadHandler.removeCallbacks(pulseRelease);
                pulseRelease = null;
            }
            gesture.reset();
        }
    }

    class InputDeviceContext extends GenericControllerContext {
        public String name;
        /** Android's device for a controller the USB driver claims ([isTakenByUsbDriver]); null until decided. */
        public Boolean takenByUsbDriver;
        public VibratorManager vibratorManager;
        public Vibrator vibrator;
        public boolean quadVibrators;
        public short lowFreqMotor, highFreqMotor;
        public short leftTriggerMotor, rightTriggerMotor;
        final com.limelight.utils.RumblePlayback.Motors transportRumble = this::rumbleTransport;

        boolean rumbleTransport(short low, short high, short left, short right) {
            // A Razer Kishi's motors are behind its haptics interface, not the gamepad Android sees
            if (razerHaptics != null && com.limelight.binding.input.razer.RazerHaptics.isKishi(vendorId, productId)
                    && razerHaptics.rumble(low, high)) {
                return true;
            }
            return sceManager.rumble(inputDevice, low, high);
        }

        public SensorManager sensorManager;
        public volatile SensorEventListener gyroListener;
        public volatile SensorEventListener accelListener;
        /** Destroyed: what still runs for it on another thread starts nothing any more. */
        volatile boolean gone;

        public InputDevice inputDevice;

        public boolean hasRgbLed;
        public LightsManager.LightsSession lightsSession;
        public int ledArgbValue;

        // These are BatteryState values, not Moonlight values
        public int lastReportedBatteryStatus;
        public float lastReportedBatteryCapacity;

        public int leftStickXAxis = -1;
        public int leftStickYAxis = -1;

        public int rightStickXAxis = -1;
        public int rightStickYAxis = -1;

        public int leftTriggerAxis = -1;
        public int rightTriggerAxis = -1;
        public boolean triggersIdleNegative;
        public boolean leftTriggerAxisUsed, rightTriggerAxisUsed;

        public int hatXAxis = -1;
        public int hatYAxis = -1;
        public boolean hatXAxisUsed, hatYAxisUsed;

        InputDevice.MotionRange touchpadXRange;
        InputDevice.MotionRange touchpadYRange;
        InputDevice.MotionRange touchpadPressureRange;
        /** The touchpad's fingers the host has down, by their pointer id, at their last place there. */
        SparseArray<PointF> touches = new SparseArray<>();
        /** The fingers kept from the host until they come down anew, a bit each ({@link #releaseTouches}). */
        int touchesKept;

        public boolean isNonStandardDualShock4;
        public boolean usesLinuxGamepadStandardFaceButtons;
        public boolean isNonStandardXboxBtController;
        public boolean isServal;
        public boolean backIsStart;
        public boolean modeIsSelect;
        public boolean searchIsMode;
        public boolean ignoreBack;
        public boolean hasJoystickAxes;
        public boolean isDualShockStandaloneTouchpad;
        /** Keys without a stick or a gamepad's buttons (volume keys, a remote, a handheld's Back): no controller to rumble. */
        public boolean keysOnly;

        public int emulatingButtonFlags = 0;
        public boolean hasSelect;
        // Delos: Guide/Home and Back, each a tap (the stream menu) or a hold (Guide), issue #102
        public final TapHoldButton guideTapHold = new TapHoldButton();
        public final TapHoldButton backTapHold = new TapHoldButton();

        /** The tap/hold state of [keyCode] when it is Guide/Home or Back, else null. */
        TapHoldButton tapHold(int keyCode) {
            if (keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return guideTapHold;
            if (keyCode == KeyEvent.KEYCODE_BACK) return backTapHold;
            return null;
        }
        public boolean hasMode;
        boolean guideHeld() { return guideTapHold.holdsGuide() || backTapHold.holdsGuide(); }

        /** What is pressed, pulled and pushed as it was sent last ([freshInput]). */
        private int inputBefore;

        /**
         * What was pressed, pulled or pushed past the middle since the last state sent, Guide aside: with Home down and undecided it makes a chord.
         * What was held before is none, and a release neither.
         */
        int freshInput() {
            int now = inputMap & ~ControllerPacket.SPECIAL_BUTTON_FLAG;
            if ((leftTrigger & 0xFF) > 0x7F) now |= L2_PULLED;
            if ((rightTrigger & 0xFF) > 0x7F) now |= R2_PULLED;
            if (pushed(leftStickX, leftStickY)) now |= LEFT_PUSHED;
            if (pushed(rightStickX, rightStickY)) now |= RIGHT_PUSHED;
            final int fresh = now & ~inputBefore;
            inputBefore = now;
            return fresh;
        }

        private boolean pushed(short x, short y) { return Math.hypot(x, y) > STICK_PUSHED; }

        /** Delos: the Guide/PS button of a USB controller (reportControllerState) is down. */
        public boolean usbGuideDown;
        /** Delos: its Share is down. */
        public boolean usbShareDown;
        /** Delos: a USB controller's buttons as the stream menu last heard them (menuKeys), and those kept from the host for it (menuShortcut). */
        public int menuFlags, menuKept;
        public boolean hasPaddles;
        public boolean hasShare;
        public boolean needsClickpadEmulation;
        /** It is a PlayStation pad itself, with a Create button and a touchpad of its own. */
        public boolean playStationPad;
        /** Select is down, and whether this press is the touchpad's ([hostButtons]). */
        private boolean selectDown, selectIsTouchpad;
        /** Select went down with L1: it is Create until it is let go, and L1 is kept from the PC until its own release ([hostButtons]). */
        private boolean selectIsCreate, bumperKept;

        /**
         * Where the PC runs a PlayStation controller for this player ([playStationPads]) and his controller is none, Select would arrive as Create,
         * which PC games ignore: their left menu (the map) is the touchpad's press. So Select is that, and Create moves to Select + L1 (owner,
         * 2026-12-30), for the touch controls too. Everywhere else, and as long as the PC has not said so, Select is Select; a press stays what it
         * began as. From the buttons that are down now alone, so whatever clears them (the menu, the Full keyboard) lets go of it too. Under inputLock.
         */
        @Override
        int hostButtons() {
            int buttons = inputMap;
            final boolean select = (buttons & ControllerPacket.BACK_FLAG) != 0;
            if (select != selectDown) {
                selectDown = select;
                selectIsTouchpad = select && !playStationPad && !(conn instanceof ConsoleConnection) && (playStationPads.get() & 1 << controllerNumber) != 0;
                selectIsCreate = false;
            }
            if (selectIsTouchpad && buttons == (ControllerPacket.BACK_FLAG | ControllerPacket.LB_FLAG)) selectIsCreate = bumperKept = true;
            if ((buttons & ControllerPacket.LB_FLAG) == 0) bumperKept = false;
            if (bumperKept) buttons &= ~ControllerPacket.LB_FLAG;
            if (selectIsTouchpad && !selectIsCreate) buttons = buttons & ~ControllerPacket.BACK_FLAG | ControllerPacket.TOUCHPAD_FLAG;
            return buttons;
        }

        // Used for OUYA bumper state tracking since they force all buttons
        // up when the OUYA button goes down. We watch the last time we get
        // a bumper up and compare that to our maximum delay when we receive
        // a Start button press to see if we should activate one of our
        // emulated button combos.
        public long lastLbUpTime = 0;
        public long lastRbUpTime = 0;

        public long startDownTime = 0;
        public long startUpTime = 0;
        public boolean backMenuPending = false;

        public final Runnable batteryStateUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                sendControllerBatteryPacket(InputDeviceContext.this);

                // Requeue the callback
                if (!gone) backgroundThreadHandler.postDelayed(this, BATTERY_RECHECK_INTERVAL_MS);
            }
        };

        public final Runnable enableSensorRunnable = new Runnable() {
            @Override
            public void run() {
                // Turn back on any sensors that should be reporting but are currently unregistered
                if (!gone && assignedControllerNumber) refreshMotion(controllerNumber);
            }
        };

        public final Runnable setLedStateRunnable = new Runnable() {
            @TargetApi(Build.VERSION_CODES.S)
            @Override
            public void run() {
                LightState lightState = new LightState.Builder().setColor(ledArgbValue).build();

                // Set the RGB value for each RGB-controllable LED on the device
                boolean hasRgbLight = false;
                LightsRequest.Builder lightsRequestBuilder = new LightsRequest.Builder();
                for (Light light : inputDevice.getLightsManager().getLights()) {
                    if (light.hasRgbControl()) {
                        lightsRequestBuilder.addLight(light, lightState);
                        hasRgbLight = true;
                    }
                }

                if (hasRgbLight) {
                    // Create a new light session if one doesn't already exist
                    if (lightsSession == null) {
                        lightsSession = inputDevice.getLightsManager().openSession();
                    }

                    // Apply the LED changes
                    lightsSession.requestLights(lightsRequestBuilder.build());
                }
            }
        };

        @Override
        public void destroy() {
            super.destroy();
            // Delos: a held Guide or Back must not leave a hold timer behind (issue #102)
            guideTapHold.forget();
            backTapHold.forget();
            if (vibratorManager != null || vibrator != null) {
                LimeLog.info("RumblePlayback teardown: controller context '" + name + "' is destroyed, its vibrator "
                        + (vibratorManager != null ? "manager#" + rumbleObject(vibratorManager) : "single#" + rumbleObject(vibrator))
                        + " is cancelled");
            }
            ActiveRumble active = activeRumble;
            if (active != null) {
                active.playback.cancel(transportRumble);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && vibratorManager != null) {
                    active.playback.cancel(vibratorManager);
                } else if (vibrator != null) {
                    active.playback.cancel(vibrator);
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && vibratorManager != null) {
                vibratorManager.cancel();
            }
            else if (vibrator != null) {
                vibrator.cancel();
            }

            backgroundThreadHandler.removeCallbacks(enableSensorRunnable);
            backgroundThreadHandler.removeCallbacks(setLedStateRunnable);

            synchronized (sensorLock) {
                gone = true;
                if (gyroListener != null) sensorManager.unregisterListener(gyroListener);
                if (accelListener != null) sensorManager.unregisterListener(accelListener);
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (lightsSession != null) {
                    try {
                        lightsSession.close();
                    } catch (RuntimeException e) {
                        LimeLog.warning("Error closing LightsSession: " + e.getMessage());
                    }
                }
            }

            backgroundThreadHandler.removeCallbacks(batteryStateUpdateRunnable);
        }

        @Override
        public void sendControllerArrival() {
            byte type = controllerType(inputDevice);

            int supportedButtonFlags = 0;
            for (Map.Entry<Integer, Integer> entry : ANDROID_TO_LI_BUTTON_MAP.entrySet()) {
                if (inputDevice.hasKeys(entry.getKey())[0]) {
                    supportedButtonFlags |= entry.getValue();
                }
            }

            // Add non-standard button flags that may not be mapped in the Android kl file
            if (hasPaddles) {
                supportedButtonFlags |=
                        ControllerPacket.PADDLE1_FLAG |
                        ControllerPacket.PADDLE2_FLAG |
                        ControllerPacket.PADDLE3_FLAG |
                        ControllerPacket.PADDLE4_FLAG;
            }
            if (hasShare) {
                supportedButtonFlags |= ControllerPacket.MISC_FLAG;
            }

            if (getMotionRangeForJoystickAxis(inputDevice, MotionEvent.AXIS_HAT_X) != null) {
                supportedButtonFlags |= ControllerPacket.LEFT_FLAG | ControllerPacket.RIGHT_FLAG;
            }
            if (getMotionRangeForJoystickAxis(inputDevice, MotionEvent.AXIS_HAT_Y) != null) {
                supportedButtonFlags |= ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG;
            }

            short capabilities = 0;

            // Most of the advanced InputDevice capabilities came in Android S
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (quadVibrators) {
                    capabilities |= MoonBridge.LI_CCAP_RUMBLE | MoonBridge.LI_CCAP_TRIGGER_RUMBLE;
                }
                else if (vibratorManager != null || vibrator != null) {
                    capabilities |= MoonBridge.LI_CCAP_RUMBLE;
                }

                // Calling InputDevice.getBatteryState() to see if a battery is present
                // performs a Binder transaction that can cause ANRs on some devices.
                // To avoid this, we will just claim we can report battery state for all
                // external gamepad devices on Android S. If it turns out that no battery
                // is actually present, we'll just report unknown battery state to the host.
                if (external) {
                    capabilities |= MoonBridge.LI_CCAP_BATTERY_STATE;
                }

                if (hasRgbLed) {
                    capabilities |= MoonBridge.LI_CCAP_RGB_LED;
                }
            }

            // A Razer Kishi rumbles through its haptics interface (RazerHapticsOutput), which Android does not list as a vibrator
            if (razerHaptics != null && com.limelight.binding.input.razer.RazerHaptics.isKishi(vendorId, productId)) {
                capabilities |= MoonBridge.LI_CCAP_RUMBLE;
                // A Kishi V3 Pro or V3 Pro XL plays a game's DualSense haptics as Sensa HD frames: a Vibepollo PC that emulates a
                // DualSense for it sends the waveform (0x5601) instead of reducing it to rumble
                if (com.limelight.binding.input.razer.RazerHaptics.hasSensa(vendorId, productId)
                        && !(conn instanceof ConsoleConnection)) {
                    capabilities |= MoonBridge.LI_CCAP_HAPTICS_PCM;
                }
            }

            // Report analog triggers if we have at least one trigger axis
            if (leftTriggerAxis != -1 || rightTriggerAxis != -1) {
                capabilities |= MoonBridge.LI_CCAP_ANALOG_TRIGGERS;
            }

            // Report sensors if the input device has them or we're using built-in sensors for a built-in controller
            if (sensorManager != null && sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
                capabilities |= MoonBridge.LI_CCAP_ACCEL;
            }
            if (sensorManager != null && sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
                capabilities |= MoonBridge.LI_CCAP_GYRO;
            }

            playStationPad = type == MoonBridge.LI_CTYPE_PS;
            byte reportedType;
            if (type != MoonBridge.LI_CTYPE_PS && sensorManager != null) {
                // Override the detected controller type if we're emulating motion sensors on an Xbox controller
                reportedType = MoonBridge.LI_CTYPE_UNKNOWN;

                // Remember that Select+LB stands in for the clickpad of a PlayStation console's controller; an XBOX has none, and on a PC it is
                // Select itself (hostButtons)
                needsClickpadEmulation = conn instanceof ConsoleConnection && ((ConsoleConnection) conn).getHasClickpad();
            }
            else {
                // Report the true type to the host PC if we're not emulating motion sensors
                reportedType = type;
            }

            // We can perform basic rumble with any vibrator
            if (vibrator != null) {
                capabilities |= MoonBridge.LI_CCAP_RUMBLE;
            }

            // Shield controllers use special APIs for rumble and battery state
            if (sceManager.isRecognizedDevice(inputDevice)) {
                capabilities |= MoonBridge.LI_CCAP_RUMBLE | MoonBridge.LI_CCAP_BATTERY_STATE;
            }

            if ((inputDevice.getSources() & InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD) {
                capabilities |= MoonBridge.LI_CCAP_TOUCHPAD;

                // Use the platform API or internal heuristics to determine if this has a clickpad
                if (hasButtonUnderTouchpad(inputDevice, type)) {
                    supportedButtonFlags |= ControllerPacket.TOUCHPAD_FLAG;
                }
            }

            final byte detectedType = type;
            final byte announcedType = reportedType;
            final short announcedCapabilities = capabilities;
            final int announcedButtons = supportedButtonFlags;
            diag(() -> "InputDeviceContext arrival pad " + controllerNumber + " '" + name + "' (device " + id + "): detected type "
                    + ControllerSendLog.controllerType(detectedType) + ", reported to the host as "
                    + ControllerSendLog.controllerType(announcedType) + ", capabilities 0x"
                    + String.format(java.util.Locale.ROOT, "%04x", announcedCapabilities) + " ("
                    + ControllerSendLog.capabilities(announcedCapabilities) + "), supported buttons "
                    + ControllerSendLog.describeButtons(announcedButtons) + ", motion sensors from "
                    + describeSensorSource(this) + ", clickpad emulation " + needsClickpadEmulation);

            announcing(controllerNumber, reportedType);
            conn.sendControllerArrivalEvent((byte)controllerNumber, getActiveControllerMask(),
                    reportedType, supportedButtonFlags, capabilities);

            // After reporting arrival to the host, send initial battery state and begin monitoring
            // Might result in stutter in pointer device input. The problem happens within Android framework,
            // Here we can only provide a workaround by disabling this option if user wishes.
            if (prefConfig.enableBatteryReport) {
                backgroundThreadHandler.post(batteryStateUpdateRunnable);
            }
        }

        public void migrateContext(InputDeviceContext oldContext) {
            // Take ownership of the sensor and light sessions
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                this.lightsSession = oldContext.lightsSession;
                oldContext.lightsSession = null;
            }
            this.ledArgbValue = oldContext.ledArgbValue;

            // Don't release the controller number, because we will carry it over if it is present.
            // We also want to make sure the change is invisible to the host PC to avoid an add/remove
            // cycle for the gamepad which may break some games.
            oldContext.destroy();

            // Copy over existing controller number state
            this.assignedControllerNumber = oldContext.assignedControllerNumber;
            this.reservedControllerNumber = oldContext.reservedControllerNumber;
            this.controllerNumber = oldContext.controllerNumber;

            // We may have set this device to use the built-in sensor manager. If so, do that again.
            if (oldContext.sensorManager == deviceSensorManager) {
                this.sensorManager = deviceSensorManager;
            }

            // Copy state initialized in reportControllerArrival()
            this.needsClickpadEmulation = oldContext.needsClickpadEmulation;
            this.playStationPad = oldContext.playStationPad;
            this.touches = oldContext.touches;
            this.touchesKept = oldContext.touchesKept;

            // Re-enable sensors on the new context
            enableSensors();

            // Refresh the LED state if it's set. We don't know if there was a pending LED state
            // callback when the context was migrated, so we'll reset it just to be safe.
            if (this.lightsSession != null) {
                backgroundThreadHandler.post(setLedStateRunnable);
            }

            // Refresh battery state and start the battery state polling again
            if (prefConfig.enableBatteryReport && assignedControllerNumber) {
                backgroundThreadHandler.post(batteryStateUpdateRunnable);
            }
        }

        /** Whether the gyroscope was running. Holds sensorLock. */
        boolean disableSensors() {
            // Stop any pending enablement
            backgroundThreadHandler.removeCallbacks(enableSensorRunnable);

            // Unregister all sensor listeners
            final boolean turning = gyroListener != null;
            if (turning) {
                sensorManager.unregisterListener(gyroListener);
                gyroListener = null;
            }
            if (accelListener != null) {
                sensorManager.unregisterListener(accelListener);
                accelListener = null;

                // We leave the acceleration as-is to preserve the attitude of the controller
            }
            return turning;
        }

        public void enableSensors() {
            // We allow 1 second for the input device to settle before re-enabling sensors.
            // Pointer capture can cause the input device to change, which can cause
            // InputDeviceSensorManager to crash due to missing null checks on the InputDevice.
            backgroundThreadHandler.postDelayed(enableSensorRunnable, 1000);
        }
    }

    class UsbDeviceContext extends InputDeviceContext {
        public AbstractController device;

        @Override
        boolean rumbleTransport(short low, short high, short left, short right) {
            // A Kishi the USB driver claims (Claim all USB devices) has its motors behind the haptics interface, not the XInput one
            boolean kishi = razerHaptics != null && com.limelight.binding.input.razer.RazerHaptics.isKishi(vendorId, productId)
                    && razerHaptics.rumble(low, high);
            if (!kishi && !synthesizeRumble(this, low, high)) device.rumble(low, high);
            device.rumbleTriggers(left, right);
            return true;
        }

        @Override
        public void destroy() {
            super.destroy();
            synchronized (hapticsLock) {
                if (voiceCoilsOwner == this) stopVoiceCoils();
                // The audio track belongs to the unplugged DualSense's USB audio device: reopen it for the next one
                // (plugged back in or another), instead of reusing a stale track that plays nowhere.
                if (device instanceof DualSenseController) {
                    if (waveformHaptics != null) waveformHaptics.close();
                    waveformHaptics = null;
                    waveformHapticsTried = false;
                }
            }
        }

        @Override
        public void sendControllerArrival() {
            byte type = device.getType();
            short capabilities = device.getCapabilities();
            // Vibepollo waveform haptics: only a DualSense whose voice coils DELOS can reach (its four-channel USB audio)
            if (device instanceof DualSenseController && !(conn instanceof ConsoleConnection)
                    && com.limelight.binding.audio.DualSenseHaptics.Companion.device(activityContext) != null) {
                capabilities |= MoonBridge.LI_CCAP_HAPTICS_PCM;
            }
            // A Kishi V3 Pro or V3 Pro XL the USB driver claims plays it as Sensa HD frames through its haptics interface
            if (razerHaptics != null && com.limelight.binding.input.razer.RazerHaptics.hasSensa(vendorId, productId)
                    && !(conn instanceof ConsoleConnection)) {
                capabilities |= MoonBridge.LI_CCAP_HAPTICS_PCM;
            }

            // Report sensors if the input device has them or we're using built-in sensors for a built-in controller
            if (type != MoonBridge.LI_CTYPE_PS && type != MoonBridge.LI_CTYPE_NINTENDO && sensorManager != null) {
                if (sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
                    capabilities |= MoonBridge.LI_CCAP_GYRO;
                }
                if (sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
                    capabilities |= MoonBridge.LI_CCAP_ACCEL;
                }

                type = MoonBridge.LI_CTYPE_UNKNOWN;
            }
            playStationPad = type == MoonBridge.LI_CTYPE_PS;

            final byte announcedType = type;
            final short announcedCapabilities = capabilities;
            diag(() -> "InputDeviceContext arrival pad " + controllerNumber + " (USB controller " + id + "): detected type "
                    + ControllerSendLog.controllerType(device.getType()) + ", reported to the host as "
                    + ControllerSendLog.controllerType(announcedType) + ", capabilities 0x"
                    + String.format(java.util.Locale.ROOT, "%04x", announcedCapabilities) + " ("
                    + ControllerSendLog.capabilities(announcedCapabilities) + "), motion sensors from "
                    + describeSensorSource(this));

            announcing(controllerNumber, type);
            conn.sendControllerArrivalEvent((byte)controllerNumber, getActiveControllerMask(),
                    type, device.getSupportedButtonFlags(), capabilities);
        }
    }
}
