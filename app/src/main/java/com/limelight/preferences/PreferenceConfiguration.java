package com.limelight.preferences;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.Display;

import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.profiles.ProfilesManager;
import com.limelight.utils.RumblePreferences;
import com.limelight.utils.RumbleTranslator;

public class PreferenceConfiguration {

    public enum ScaleMode {
        FIT,
        FILL,
        STRETCH
    }

    public enum FormatOption {
        AUTO,
        FORCE_AV1,
        FORCE_HEVC,
        FORCE_H264,
        // Delos: PyroWave when the host and this device support it, the usual codecs otherwise
        PYROWAVE,
    };

    public enum AnalogStickForScrolling {
        NONE,
        RIGHT,
        LEFT
    }

    public static final String CUSTOM_BITRATE_PREF_STRING = "edit_diy_bitrate";
    public static final String CUSTOM_REFRESH_RATE_PREF_STRING = "custom_refresh_rate";
    public static final String CUSTOM_RESOLUTION_PREF_STRING = "edit_diy_w_h";

    private static final String LEGACY_RES_FPS_PREF_STRING = "list_resolution_fps";
    private static final String LEGACY_ENABLE_51_SURROUND_PREF_STRING = "checkbox_51_surround";
    private static final String LEGACY_STRETCH_PREF_STRING = "checkbox_stretch_video";
    private static final String LEGACY_ENFORCE_REFRESH_RATE_STRING = "checkbox_enforce_refresh_rate";

    static final String RESOLUTION_PREF_STRING = "list_resolution";
    static final String FPS_PREF_STRING = "list_fps";
    static final String BITRATE_PREF_STRING = "seekbar_bitrate_kbps";
    private static final String BITRATE_PREF_OLD_STRING = "seekbar_bitrate";
    private static final String METERED_BITRATE_PREF_STRING = "seekbar_metered_bitrate_kbps";
    private static final String ENABLE_ULTRA_LOW_LATENCY_PREF_STRING = "checkbox_ultra_low_latency";
    private static final String ENFORCE_DISPLAY_MODE_PREF_STRING = "checkbox_enforce_display_mode";
    private static final String USE_VIRTUAL_DISPLAY_PREF_STRING = "checkbox_use_virtual_display";
    private static final String AUTO_INVERT_VIDEO_RESOLUTION_PREF_STRING = "checkbox_auto_invert_video_resolution";
    private static final String RESOLUTION_SCALE_FACTOR_PREF_STRING = "seekbar_resolution_scale_factor";
    private static final String VIDEO_SCALE_MODE_PREF_STRING = "list_video_scale_mode";
    private static final String DISABLE_TOASTS_PREF_STRING = "checkbox_disable_warnings";
    private static final String HOST_AUDIO_PREF_STRING = "checkbox_host_audio";
    private static final String DEADZONE_PREF_STRING = "seekbar_deadzone";
    private static final String OSC_OPACITY_PREF_STRING = "seekbar_osc_opacity";
    private static final String MULTI_CONTROLLER_PREF_STRING = "checkbox_multi_controller";
    static final String AUDIO_CONFIG_PREF_STRING = "list_audio_config";
    private static final String USB_DRIVER_PREF_SRING = "checkbox_usb_driver";
    private static final String VIDEO_FORMAT_PREF_STRING = "video_format";
    private static final String ONSCREEN_CONTROLLER_PREF_STRING = "checkbox_show_onscreen_controls";
    private static final String CHECKBOX_HIDE_OSC_WHEN_HAS_GAMEPAD = "checkbox_hide_osc_when_has_gamepad";
    private static final String ONLY_L3_R3_PREF_STRING = "checkbox_only_show_L3R3";
    private static final String SHOW_GUIDE_BUTTON_PREF_STRING = "checkbox_show_guide_button";
    private static final String LEGACY_DISABLE_FRAME_DROP_PREF_STRING = "checkbox_disable_frame_drop";
    private static final String ENABLE_HDR_PREF_STRING = "checkbox_enable_hdr";
    private static final String ENABLE_PIP_PREF_STRING = "checkbox_enable_pip";
    private static final String ENABLE_PERF_OVERLAY_STRING = "checkbox_enable_perf_overlay";
    private static final String BIND_ALL_USB_STRING = "checkbox_usb_bind_all";
    /** Delos: PC streams take a wired DualSense from Android for its adaptive triggers and light bar (#125). */
    public static final String DUALSENSE_USB_STRING = "checkbox_dualsense_usb";
    /** Delos: the stream's sound stays on the device when a DualSense is plugged in by USB, not on the controller. */
    public static final String SOUND_ON_DEVICE_STRING = "checkbox_sound_on_device";
    private static final String MOUSE_EMULATION_STRING = "checkbox_mouse_emulation";
    private static final String ANALOG_SCROLLING_PREF_STRING = "analog_scrolling";
    private static final String MOUSE_NAV_BUTTONS_STRING = "checkbox_mouse_nav_buttons";
    static final String UNLOCK_FPS_STRING = "checkbox_unlock_fps";
    private static final String VIBRATE_OSC_PREF_STRING = "checkbox_vibrate_osc";
    private static final String VIBRATE_FALLBACK_PREF_STRING = "checkbox_vibrate_fallback";
    private static final String VIBRATE_FALLBACK_STRENGTH_PREF_STRING = "seekbar_vibrate_fallback_strength";
    private static final String FLIP_FACE_BUTTONS_PREF_STRING = "checkbox_flip_face_buttons";
    public static final String BACK_GAME_BAR_PREF_STRING = "checkbox_back_game_bar";
    /** Back is Guide on a PC stream unless the player chose the menu for it (owner, 2026-12-28; off until 1.8). */
    public static final boolean DEFAULT_BACK_GAME_BAR = true;
//    static final String TOUCHSCREEN_TRACKPAD_PREF_STRING = "checkbox_touchscreen_trackpad";
    private static final String FRAME_PACING_PREF_STRING = "frame_pacing";
    private static final String LOW_LATENCY_FRAME_BALANCE_PREF_STRING = "pref_low_latency_frame_balance";
    private static final String ABSOLUTE_MOUSE_MODE_PREF_STRING = "checkbox_absolute_mouse_mode";
    private static final String ENABLE_AUDIO_FX_PREF_STRING = "checkbox_enable_audiofx";
    private static final String REDUCE_REFRESH_RATE_PREF_STRING = "checkbox_reduce_refresh_rate";
    private static final String FULL_RANGE_PREF_STRING = "checkbox_full_range";
    private static final String GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING = "checkbox_gamepad_touchpad_as_mouse";
    private static final String GAMEPAD_MOTION_SENSORS_PREF_STRING = "checkbox_gamepad_motion_sensors";
    private static final String GAMEPAD_MOTION_OTHER_PADS_PREF_STRING = "checkbox_gamepad_motion_other_pads";
    private static final String GAMEPAD_MOTION_FALLBACK_PREF_STRING = "checkbox_gamepad_motion_fallback";
    private static final String FORCE_MOTION_SENSORS_FALLBACK_PREF_STRING = "checkbox_force_device_motion";
    public static final String GYRO_SMOOTHING_PREF_STRING = "seekbar_gyro_smoothing";

    private static final String ENABLE_RUMBLE_PREF_STRING = "checkbox_enable_rumble";
    private static final String PREVENT_PACKET_LOSS_PREF_STRING = "checkbox_prevent_packet_loss";

    private static final String LIST_ONSCREEN_KEYBOARD_ALIGN_MODE = "list_onscreen_keyboard_align_mode";

    private static final String CHECKBOX_ENABLE_BATTERY_REPORT = "checkbox_gamepad_enable_battery_report";
    private static final String CHECKBOX_FORCE_QWERTY = "checkbox_force_qwerty";
    private static final String CHECKBOX_RIGHT_ALT_AS_META = "checkbox_right_alt_as_meta";
    private static final String CHECKBOX_IGNORE_SYNTH_EVENTS = "checkbox_ignore_synth_events";
    private static final String CHECKBOX_SMART_CLIPBOARD_SYNC = "checkbox_smart_clipboard_sync";
    private static final String CHECKBOX_SMART_CLIPBOARD_SYNC_TOAST = "checkbox_smart_clipboard_sync_toast";
    private static final String CHECKBOX_HIDE_CLIPBOARD_CONTENT = "checkbox_hide_clipboard_content";

    /** The shell's text fields always open the system keyboard, also with a controller ({@code TextEntry}). */
    public static final String SYSTEM_TEXT_KEYBOARD = "checkbox_system_text_keyboard";
    private static final String CHECKBOX_ENABLE_STICKY_MODIFIER_KEY_VIRTUAL_KEYBOARD = "checkbox_enable_sticky_modifier_key_virtual_keyboard";


    // Portrait mode
    private static final String CHECKBOX_AUTO_ORIENTATION = "checkbox_auto_orientation";
    // On-screen special keys
    private static final String CHECKBOX_ENABLE_KEYBOARD = "checkbox_enable_keyboard";

    // On-screen special keys: vibration
    private static final String CHECKBOX_ENABLE_KEYBOARD_VIBRATE = "checkbox_vibrate_keyboard";

    // Automatic stick
    private static final String CHECKBOX_CHECKBOX_ENABLE_ANALOG_STICK_NEW = "checkbox_enable_analog_stick_new";

    // Touchscreen sensitivity
    private static final String SEEKBAR_TOUCH_SENSITIVITY = "seekbar_touch_sensitivity_opacity_x";
    private static final String SEEKBAR_TRACKPAD_SENSITIVITY_X = "seekbar_trackpad_sensitivity_x";
    private static final String SEEKBAR_TRACKPAD_SENSITIVITY_Y = "seekbar_trackpad_sensitivity_y";
    private static final String CHECKBOX_TRACKPAD_DRAG_DROP_VIBRATION = "checkbox_trackpad_drag_drop_vibration";
    private static final String SEEKBAR_TRACKPAD_DRAG_DROP_THRESHOLD = "seekbar_trackpad_drag_drop_threshold";
    private static final String CHECKBOX_TRACKPAD_SWAP_AXIS = "checkbox_trackpad_swap_axis";

    private static final String CHECKBOX_ENABLE_COMMIT_TEXT = "checkbox_enable_commit_text";

    static final String DEFAULT_RESOLUTION = "1280x720";
    static final String DEFAULT_FPS = "60";
    private static final boolean DEFAULT_ENABLE_ULTRA_LOW_LATENCY = false;
    private static final boolean DEFAULT_ENFORCE_DISPLAY_MODE = false;
    private static final boolean DEFAULT_USE_VIRTUAL_DISPLAY = false;
    private static final String DEFAULT_VIDEO_SCALE_MODE = "fit";
    private static final String VRR_PREF_STRING = "list_vrr";
    private static final String DEFAULT_VRR = "auto";
    private static final boolean DEFAULT_AUTO_INVERT_VIDEO_RESOLUTION = true;
    private static final int DEFAULT_RESOLUTION_SCALE_FACTOR = 100;
    private static final boolean DEFAULT_DISABLE_TOASTS = false;
    private static final boolean DEFAULT_HOST_AUDIO = false;
    private static final int DEFAULT_DEADZONE = 5;
    private static final int DEFAULT_OPACITY = 90;
    private static final boolean DEFAULT_MULTI_CONTROLLER = true;
    private static final boolean DEFAULT_USB_DRIVER = true;
    private static final String DEFAULT_VIDEO_FORMAT = "auto";

    private static final boolean DEFAULT_ONSCREEN_CONTROLLER = false;
    private static final boolean DEFAULT_HIDE_OSC_WHEN_HAS_GAMEPAD = true;
    private static final boolean ONLY_L3_R3_DEFAULT = false;
    private static final boolean SHOW_GUIDE_BUTTON_DEFAULT = true;
    private static final boolean DEFAULT_ENABLE_HDR = false;
    private static final boolean DEFAULT_ENABLE_PIP = false;
    private static final boolean DEFAULT_ENABLE_PERF_OVERLAY = false;
    private static final boolean DEFAULT_BIND_ALL_USB = false;
    private static final boolean DEFAULT_MOUSE_EMULATION = true;
    private static final String DEFAULT_ANALOG_STICK_FOR_SCROLLING = "right";
    private static final boolean DEFAULT_MOUSE_NAV_BUTTONS = false;
    private static final boolean DEFAULT_UNLOCK_FPS = false;
    private static final boolean DEFAULT_VIBRATE_OSC = true;
    private static final boolean DEFAULT_VIBRATE_FALLBACK = false;
    private static final int DEFAULT_VIBRATE_FALLBACK_STRENGTH = 100;
    private static final boolean DEFAULT_FLIP_FACE_BUTTONS = false;
    private static final boolean DEFAULT_TOUCHSCREEN_TRACKPAD = true;
    private static final String DEFAULT_AUDIO_CONFIG = "2"; // Stereo
    private static final String DEFAULT_FRAME_PACING = "latency";
    private static final boolean DEFAULT_ABSOLUTE_MOUSE_MODE = false;
    private static final boolean DEFAULT_ENABLE_AUDIO_FX = false;
    private static final boolean DEFAULT_REDUCE_REFRESH_RATE = false;
    private static final boolean DEFAULT_FULL_RANGE = false;
    private static final boolean DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE = false;
    private static final boolean DEFAULT_GAMEPAD_MOTION_SENSORS = true;
    // Off: a pad that is not a PlayStation pad and announced motion would be shown by the PC as a PlayStation pad (PadArrival)
    private static final boolean DEFAULT_GAMEPAD_MOTION_OTHER_PADS = false;
    private static final boolean DEFAULT_GAMEPAD_MOTION_FALLBACK = false;
    private static final boolean DEFAULT_FORCE_MOTION_SENSORS_FALLBACK = false;
    public static final int DEFAULT_GYRO_SMOOTHING = 0;
    private static final boolean DEFAULT_ENABLE_RUMBLE = true;
    private static final boolean DEFAULT_PREVENT_PACKET_LOSS = false;
    private static final boolean DEFAULT_GAMEPAD_ENABLE_BATTERY_REPORT = true;
    private static final boolean DEFAULT_FORCE_QWERTY = true;
    private static final boolean DEFAULT_RIGHT_ALT_AS_META = false;
    private static final boolean DEFAULT_IGNORE_SYNTH_EVENTS = false;
    private static final boolean DEFAULT_SMART_CLIPBOARD_SYNC = false;
    private static final boolean DEFAULT_SMART_CLIPBOARD_SYNC_TOAST = true;
    private static final boolean DEFAULT_HIDE_CLIPBOARD_CONTENT = true;
    private static final boolean DEFAULT_ENABLE_STICKY_MODIFIER_KEY_VIRTUAL_KEYBOARD = true;
    private static final int DEFAULT_TRACKPAD_SENSITIVITY_X = 100;
    private static final int DEFAULT_TRACKPAD_SENSITIVITY_Y = 100;
    private static final boolean DEFAULT_TRACKPAD_DRAG_DROP_VIBRATION = false;
    private static final int DEFAULT_TRACKPAD_DRAG_DROP_THRESHOLD = 250;
    private static final boolean DEFAULT_TRACKPAD_SWAP_AXIS = false;
    private static final boolean DEFAULT_ENABLE_COMMIT_TEXT = false;
    private static final String DEFAULT_ONSCREEN_KEYBOARD_ALIGN_MODE = "center";

    private static final boolean DEFAULT_REMEMBER_ZOOM_PAN = false;
    private static final float DEFAULT_ZOOM_SCALE = 1.0f;
    private static final float DEFAULT_PAN_OFFSET = 0.0f;

    public static final int FRAME_PACING_MIN_LATENCY = 0;
    public static final int FRAME_PACING_BALANCED = 1;
    public static final int FRAME_PACING_CAP_FPS = 2;
    public static final int FRAME_PACING_MAX_SMOOTHNESS = 3;
    public static final int FRAME_PACING_FAST_VSYNC = 4;
    public static final int FRAME_PACING_PHASE_LOCK = 5;
    /** {@link #parseFramePacing} of a value no mode is stored as. */
    public static final int FRAME_PACING_UNKNOWN = -1;

    public static final String RES_360P = "640x360";
    public static final String RES_480P = "854x480";
    public static final String RES_720P = "1280x720";
    public static final String RES_1080P = "1920x1080";
    public static final String RES_1440P = "2560x1440";
    public static final String RES_4K = "3840x2160";
    public static final String RES_NATIVE = "Native";

    public int width, height, bitrate;
    public float fps;
//    public String customBitrate;
    public boolean enableUltraLowLatency;
    public String customResolution;
    public String customRefreshRate;
    public int meteredBitrate;
    public FormatOption videoFormat;
    // Delos: PyroWave chroma setting (list_pyrowave_chroma = 444); only an offer, the host decides
    public boolean pyroWaveChroma444;
    public int framePacingWarpFactor = 0;
    public int deadzonePercentage;
    public int oscOpacity;
    public int oscKeyboardOpacity;
    public int onscreenKeyboardHeight;
    public boolean onscreenKeyboardAutoFitDisabled;
    public int onscreenKeyboardWidth;
    public String onscreenKeyboardAlignMode;
    public boolean enforceDisplayMode, useVirtualDisplay, playHostAudio, disableWarnings;
    public ScaleMode videoScaleMode;
    /** The Variable refresh rate setting: {@code auto}, {@code on} or {@code off} ({@link com.limelight.binding.video.VrrMode}). */
    public String vrrSetting = DEFAULT_VRR;
    public boolean multiController, usbDriver, flipFaceButtons;
    public boolean backGameBar;
    public boolean onscreenController;
    /** DELOS Geranos instead of the free on-screen layout; on, it counts as the on-screen controls being on. */
    public boolean geranos;
    public com.limelight.binding.input.geranos.GeranosSettings geranosSettings;
    public boolean geranosHaptics;
    /** The stored rows of DELOS Geranos ({@link com.limelight.binding.input.geranos.GeranosPrefs#DEFAULTS}), as this stream has them now. */
    public java.util.Map<String, Object> geranosValues;

    /** Takes the rows of DELOS Geranos: at the start of a stream, and live from its menu. On, its own opacity is the controls'. */
    public void setGeranos(java.util.Map<String, Object> values) {
        geranosValues = values;
        geranos = Boolean.TRUE.equals(values.get(com.limelight.binding.input.geranos.GeranosPrefs.ENABLED));
        geranosSettings = com.limelight.binding.input.geranos.GeranosPrefs.read(values);
        geranosHaptics = Boolean.TRUE.equals(values.get(com.limelight.binding.input.geranos.GeranosPrefs.HAPTICS));
        if (geranos) oscOpacity = (Integer) values.get(com.limelight.binding.input.geranos.GeranosPrefs.OPACITY);
    }
    public boolean hideOSCWhenHasGamepad;
    public boolean enableBatteryReport;
    public boolean forceQwerty;
    public boolean rightAltAsMeta;
    public boolean ignoreSynthEvents;
    public boolean smartClipboardSync;
    public boolean smartClipboardSyncToast;
    public boolean hideClipboardContent;
    public boolean stickyModifierKey;
    public boolean onlyL3R3;
    public boolean showGuideButton;
    public boolean enableHdr;
    public boolean enablePip;

    public boolean enablePerfOverlay;
    // Lite performance overlay
    public boolean enablePerfOverlayLite;
    // Delos: the statistics overlay's size in percent (StatsSize), changed live by the stream menu's Overlay page
    public int statsSize;



    //Invert video width/height
    public boolean autoInvertVideoResolution;
    public int resolutionScaleFactor;
    // Portrait mode
    public boolean autoOrientation;
    // Virtual on-screen keyboard keys
    public boolean enableKeyboard;
    // Fix Joy-Con D-pad
    public boolean enableJoyConFix;

    // Free analog stick
    public boolean enableNewAnalogStick;

    public boolean enableFullExDisplay;

    // Show the stream at the top center of the screen
    public boolean alignDisplayTopCenter;

    // Camera cutout (#166): keep the picture beside the display cutout instead of under it (CameraCutout.BESIDE)
    public boolean cutoutBeside;

    // Touchscreen sensitivity
    public int touchSensitivityX;
    public int touchSensitivityY;
    // Re-center automatically when leaving the bounds
    public boolean touchSensitivityRotationAuto;

    // Touch sensitivity range
    public boolean touchSensitivityGlobal;

    // Multi-touch sensitivity
    public boolean enableTouchSensitivity;

    // Trackpad mode sensitivity
    public int touchPadSensitivity;

    public int touchPadYSensitity;

    // Multi-touch mode
    public boolean enableMultiTouchScreen;

    // Physical cursor capture
    public boolean enableMouseLocalCursor;

    public boolean enableMultiTouchGestures;

    // Disable built-in special commands
    public boolean disableDefaultExtraKeys;

    // Force the device vibration motor
    public boolean enableDeviceRumble;

    // Enable forwarding of commitText from soft keyboard
    public boolean enableCommitText;

    public boolean enableKeyboardVibrate;

    public boolean enableKeyboardSquare;

    // Official virtual button style

    // Free analog stick background opacity
    public int enableNewAnalogStickOpacity;

    public int trackpadSensitivityX;
    public int trackpadSensitivityY;
    public boolean trackpadDragDropVibration;
    public int trackpadDragDropThreshold;
    public boolean trackpadSwapAxis;

    public boolean bindAllUsb;
    public boolean dualSenseUsb;
    public boolean soundOnDevice;
    public boolean mouseEmulation;
    public AnalogStickForScrolling analogStickForScrolling;
    public boolean mouseNavButtons;
    public boolean unlockFps;
    public boolean preferLowerDelays;

    public boolean vibrateOsc;
    public boolean vibrateFallbackToDevice;
    public int vibrateFallbackToDeviceStrength;
    public boolean touchscreenTrackpad;
    public MoonBridge.AudioConfiguration audioConfiguration;
    /** Surround is "Auto": the stream start picks the channels from the device's output (SurroundAuto). */
    public boolean audioConfigAuto;
    public int framePacing;
    // Delos: opt-in stream-quality controls, stored in the regular profile overlay.
    public boolean asyncDecode;
    public boolean upscalerEnabled;
    /** The upscaler's mode; the stream menu changes it per session. Unknown stored values read as Standard. */
    public UpscalerMode upscalerMode = UpscalerMode.PEARL;
    /** The Sharpness of the current [upscalerMode]; each mode keeps its own (owner, 2026-12-14). */
    public int upscalerSharpness;
    /**
     * The Sharpness each mode had when it was left, by {@link UpscalerMode#index()}; -1 when that mode was never left, so it
     * takes over the current value (the one shared Sharpness of earlier builds).
     */
    public final int[] parkedSharpness = {-1, -1};

    /** Switches to [mode]: the current Sharpness is parked as the old mode's and the new mode's parked one becomes current. */
    public void switchUpscalerMode(UpscalerMode mode) {
        if (mode == upscalerMode) return;
        parkedSharpness[upscalerMode.index()] = upscalerSharpness;
        int parked = parkedSharpness[mode.index()];
        if (parked >= 0) upscalerSharpness = parked;
        upscalerMode = mode;
    }
    /** DELOS Pearl's neural model (Neural model); a stored model this build no longer has reads as the default. */
    public PearlNet pearlNet = PearlNet.DEFAULT;
    /** Native-resolution supersampling level: 1 = 1.33x (1440p), 2 = 2x (2160p) from 1080p. The stored choice; the stream menu changes it per session. */
    public int supersamplingLevel;
    /** Frame generation: frames shown per decoded frame (1 = off, 2 to 4); docs/VIDEO_FRAME_GENERATION_RESEARCH.md. */
    public int frameGenMultiplier = 1;
    /** DELOS Pearl and DELOS Tide run even where the device benchmark found them too slow (owner, 2026-12-14). */
    public boolean ignoreGpuFitLimits;
    public boolean absoluteMouseMode;
    public boolean enableAudioFx;
    public boolean lowLatencyAudio;
    public boolean reduceRefreshRate;
    public boolean fullRange;
    public boolean gamepadMotionSensors;
    /** "Gyroscope on other gamepads": a pad that is not a PlayStation pad uses its own sensors too (PadArrival.ownMotion). */
    public boolean gamepadMotionOtherPads;
    public boolean gamepadTouchpadAsMouse;
    public boolean gamepadMotionSensorsFallbackToDevice;
    public boolean forceMotionSensorsFallbackToDevice;
    /** Gyro smoothing strength 0..100; 0 = off (the gyro values are sent untouched). Volatile: the stream menu changes it live, the sensor threads read it. */
    public volatile int gyroSmoothing;
    /** Ambient mode (Settings → Appearance); the stream menu's More → Visuals replaces it live. */
    public volatile com.limelight.binding.video.AmbientSettings ambient;
    public boolean enableRumble;
    // Volatile because the stream menu switches the rumble preset while ControllerHandler
    // reads these on the native rumble thread. Remove with the live preset page once a preset is chosen.
    public volatile boolean rumbleTranslatorEnabled;
    public volatile RumbleTranslator.Profile rumbleProfile;
    /** Named feel identity; null for Custom, even if its technique was copied from Haptic. */
    public volatile com.limelight.utils.RumblePresets rumblePreset;
    public volatile int controllerRumbleIntensity = RumblePreferences.INTENSITY_DEFAULT;
    public boolean preventPacketLoss;

    public boolean rememberZoomPan;
    public float zoomScale;
    public float panOffsetX;
    public float panOffsetY;

    private static final String CHECKBOX_REMEMBER_ZOOM_PAN = "checkbox_remember_zoom_pan";
    private static final String NUMBER_ZOOM_SCALE = "number_zoom_scale";

    private static final String NUMBER_PAN_OFFSET_X = "number_pan_offset_x";
    private static final String NUMBER_PAN_OFFSET_Y = "number_pan_offset_y";

    public static boolean isNativeResolution(int width, int height) {
        // It's not a native resolution if it matches an existing resolution option
        if (width == 640 && height == 360) {
            return false;
        }
        else if (width == 854 && height == 480) {
            return false;
        }
        else if (width == 1280 && height == 720) {
            return false;
        }
        else if (width == 1920 && height == 1080) {
            return false;
        }
        else if (width == 2560 && height == 1440) {
            return false;
        }
        else if (width == 3840 && height == 2160) {
            return false;
        }

        return true;
    }

    // If we have a screen that has semi-square dimensions, we may want to change our behavior
    // to allow any orientation and vertical+horizontal resolutions.
    public static boolean isSquarishScreen(int width, int height) {
        float longDim = Math.max(width, height);
        float shortDim = Math.min(width, height);

        // We just put the arbitrary cutoff for a square-ish screen at 1.3
        return longDim / shortDim < 1.3f;
    }

    public static boolean isSquarishScreen(Display display) {
        int width, height;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            width = display.getMode().getPhysicalWidth();
            height = display.getMode().getPhysicalHeight();
        }
        else {
            width = display.getWidth();
            height = display.getHeight();
        }

        return isSquarishScreen(width, height);
    }

    private static String convertFromLegacyResolutionString(String resString) {
        if (resString.equalsIgnoreCase("360p")) {
            return RES_360P;
        }
        else if (resString.equalsIgnoreCase("480p")) {
            return RES_480P;
        }
        else if (resString.equalsIgnoreCase("720p")) {
            return RES_720P;
        }
        else if (resString.equalsIgnoreCase("1080p")) {
            return RES_1080P;
        }
        else if (resString.equalsIgnoreCase("1440p")) {
            return RES_1440P;
        }
        else if (resString.equalsIgnoreCase("4K")) {
            return RES_4K;
        }
        else {
            // Should be unreachable
            return RES_720P;
        }
    }

    /** A stream's side in pixels, rounded down to an even number: a PC's encoder and PyroWave take no odd size (4:2:0 colour). */
    public static int evenSide(int side) {
        return Math.max(side & ~1, 2);
    }

    private static int getWidthFromResolutionString(String resString) {
        return Integer.parseInt(resString.split("x")[0]);
    }

    private static int getHeightFromResolutionString(String resString) {
        return Integer.parseInt(resString.split("x")[1]);
    }

    private static String getResolutionString(int width, int height) {
        switch (height) {
            case 360:
                return RES_360P;
            case 480:
                return RES_480P;
            default:
            case 720:
                return RES_720P;
            case 1080:
                return RES_1080P;
            case 1440:
                return RES_1440P;
            case 2160:
                return RES_4K;
        }
    }

    public static int getDefaultBitrate(String resString, String fpsString) {
        int width = getWidthFromResolutionString(resString);
        int height = getHeightFromResolutionString(resString);
        int fps = Math.round(Float.parseFloat(fpsString));

        // This logic is shamelessly stolen from Moonlight Qt:
        // https://github.com/moonlight-stream/moonlight-qt/blob/master/app/settings/streamingpreferences.cpp

        // Don't scale bitrate linearly beyond 60 FPS. It's definitely not a linear
        // bitrate increase for frame rate once we get to values that high.
        double frameRateFactor = (fps <= 60 ? fps : (Math.sqrt(fps / 60.f) * 60.f)) / 30.f;

        // TODO: Collect some empirical data to see if these defaults make sense.
        // We're just using the values that the Shield used, as we have for years.
        int[] pixelVals = {
            640 * 360,
            854 * 480,
            1280 * 720,
            1920 * 1080,
            2560 * 1440,
            3840 * 2160,
            -1,
        };
        int[] factorVals = {
            1,
            2,
            5,
            10,
            20,
            40,
            -1
        };

        // Calculate the resolution factor by linear interpolation of the resolution table
        float resolutionFactor;
        int pixels = width * height;
        for (int i = 0; ; i++) {
            if (pixels == pixelVals[i]) {
                // We can bail immediately for exact matches
                resolutionFactor = factorVals[i];
                break;
            }
            else if (pixels < pixelVals[i]) {
                if (i == 0) {
                    // Never go below the lowest resolution entry
                    resolutionFactor = factorVals[i];
                }
                else {
                    // Interpolate between the entry greater than the chosen resolution (i) and the entry less than the chosen resolution (i-1)
                    resolutionFactor = ((float)(pixels - pixelVals[i-1]) / (pixelVals[i] - pixelVals[i-1])) * (factorVals[i] - factorVals[i-1]) + factorVals[i-1];
                }
                break;
            }
            else if (pixelVals[i] == -1) {
                // Never go above the highest resolution entry
                resolutionFactor = factorVals[i-1];
                break;
            }
        }

        return (int)Math.round(resolutionFactor * frameRateFactor) * 1000;
    }

    // Delos: the bitrate slider's maximum (preferences.xml), high enough for PyroWave at 1080p HDR 120 FPS
    public static final int MAX_BITRATE_KBPS = 1000000;

    // Delos: PyroWave's default follows effective chroma; HDR uses the 4:2:0 P010 bridge.
    public static int getDefaultBitrate(String resString, String fpsString, String videoFormat, boolean hdr, boolean chroma444) {
        if ("pyrowave".equals(videoFormat)) {
            int kbps = PyroWaveBitrate.recommendedKbps(getWidthFromResolutionString(resString),
                    getHeightFromResolutionString(resString), Math.round(Float.parseFloat(fpsString)), chroma444 && !hdr, hdr);
            return Math.min(kbps, MAX_BITRATE_KBPS);
        }
        return getDefaultBitrate(resString, fpsString);
    }

    public static int getDefaultBitrate(Context context) {
        return getDefaultBitrate(ProfilesManager.getInstance().getOverlayingSharedPreferences(context));
    }

    /** The default bitrate for the resolution, frame rate, codec, HDR and chroma stored in [prefs]. */
    public static int getDefaultBitrate(SharedPreferences prefs) {
        return getDefaultBitrate(
                prefs.getString(RESOLUTION_PREF_STRING, DEFAULT_RESOLUTION),
                prefs.getString(FPS_PREF_STRING, DEFAULT_FPS),
                prefs.getString(VIDEO_FORMAT_PREF_STRING, DEFAULT_VIDEO_FORMAT),
                prefs.getBoolean(ENABLE_HDR_PREF_STRING, false),
                "444".equals(prefs.getString("list_pyrowave_chroma", "420")));
    }

    private static FormatOption getVideoFormatValue(SharedPreferences prefs) {
        String str = prefs.getString(VIDEO_FORMAT_PREF_STRING, DEFAULT_VIDEO_FORMAT);
        if (str.equals("auto")) {
            return FormatOption.AUTO;
        }
        else if (str.equals("forceav1")) {
            return FormatOption.FORCE_AV1;
        }
        else if (str.equals("forceh265")) {
            return FormatOption.FORCE_HEVC;
        }
        else if (str.equals("neverh265")) {
            return FormatOption.FORCE_H264;
        }
        else if (str.equals("pyrowave")) {
            return FormatOption.PYROWAVE;
        }
        else {
            // Should never get here
            return FormatOption.AUTO;
        }
    }

    private static ScaleMode getVideoScaleMode(SharedPreferences prefs) {
        String str = prefs.getString(VIDEO_SCALE_MODE_PREF_STRING, DEFAULT_VIDEO_SCALE_MODE);
        if (str.equals("fit")) {
            return ScaleMode.FIT;
        }
        else if (str.equals("fill")) {
            return ScaleMode.FILL;
        }
        else if (str.equals("stretch")) {
            return ScaleMode.STRETCH;
        }
        else {
            // Should never get here
            return ScaleMode.FIT;
        }
    }

    public static boolean getPreferLowerDelays(Context context) {
        return getPreferLowerDelays(ProfilesManager.getInstance().getOverlayingSharedPreferences(context));
    }

    public static boolean getPreferLowerDelays(SharedPreferences prefs) {
        return prefs.getBoolean(LOW_LATENCY_FRAME_BALANCE_PREF_STRING, false);
    }

    private static int getFramePacingValue(SharedPreferences prefs) {

        // Migrate legacy never drop frames option to the new location
        if (prefs.contains(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)) {
            boolean legacyNeverDropFrames = prefs.getBoolean(LEGACY_DISABLE_FRAME_DROP_PREF_STRING, false);
            prefs.edit()
                    .remove(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)
                    .putString(FRAME_PACING_PREF_STRING, legacyNeverDropFrames ? "balanced" : "latency")
                    .apply();
        }

        int mode = parseFramePacing(prefs.getString(FRAME_PACING_PREF_STRING, DEFAULT_FRAME_PACING));
        // An unknown stored value should never happen
        return mode == FRAME_PACING_UNKNOWN ? FRAME_PACING_MIN_LATENCY : mode;
    }

    /** The FRAME_PACING_* id of a mode as the settings store it, {@link #FRAME_PACING_UNKNOWN} for another value. */
    public static int parseFramePacing(String str) {
        switch (str) {
            case "latency": return FRAME_PACING_MIN_LATENCY;
            case "balanced": return FRAME_PACING_BALANCED;
            case "cap-fps": return FRAME_PACING_CAP_FPS;
            case "fast-vsync": return FRAME_PACING_FAST_VSYNC;
            case "phase-lock": return FRAME_PACING_PHASE_LOCK;
            case "smoothness": return FRAME_PACING_MAX_SMOOTHNESS;
            default: return FRAME_PACING_UNKNOWN;
        }
    }

    private static AnalogStickForScrolling getAnalogStickForScrollingValue(SharedPreferences prefs) {
        String str = prefs.getString(ANALOG_SCROLLING_PREF_STRING, DEFAULT_ANALOG_STICK_FOR_SCROLLING);
        if (str.equals("right")) {
            return AnalogStickForScrolling.RIGHT;
        }
        else if (str.equals("left")) {
            return AnalogStickForScrolling.LEFT;
        }
        else {
            return AnalogStickForScrolling.NONE;
        }
    }

    public static void resetStreamingSettings(Context context) {
        // We consider resolution, FPS, bitrate, HDR, and video format as "streaming settings" here
        SharedPreferences prefs = ProfilesManager.getInstance().getOverlayingSharedPreferences(context);
        prefs.edit()
                .remove(BITRATE_PREF_STRING)
                .remove(BITRATE_PREF_OLD_STRING)
                .remove(LEGACY_RES_FPS_PREF_STRING)
                .remove(RESOLUTION_PREF_STRING)
                .remove(FPS_PREF_STRING)
                .remove(VIDEO_FORMAT_PREF_STRING)
                .remove(ENABLE_HDR_PREF_STRING)
                .remove(UNLOCK_FPS_STRING)
                .remove(FULL_RANGE_PREF_STRING)
                .apply();
    }

    public static boolean isShieldAtvFirmwareWithBrokenHdr() {
        // This particular Shield TV firmware crashes when using HDR
        // https://www.nvidia.com/en-us/geforce/forums/notifications/comment/155192/
        return Build.MANUFACTURER.equalsIgnoreCase("NVIDIA") &&
                Build.FINGERPRINT.contains("PPR1.180610.011/4079208_2235.1395");
    }

    public static PreferenceConfiguration readPreferences(Context context) {
        return readPreferences(context, null);
    }

    public static PreferenceConfiguration readPreferences(Context context, SharedPreferences prefs) {
        if (prefs == null) {
            prefs = ProfilesManager.getInstance().getOverlayingSharedPreferences(context);
        }
        PreferenceConfiguration config = new PreferenceConfiguration();

        // Migrate legacy preferences to the new locations
        if (prefs.contains(LEGACY_ENABLE_51_SURROUND_PREF_STRING)) {
            if (prefs.getBoolean(LEGACY_ENABLE_51_SURROUND_PREF_STRING, false)) {
                prefs.edit()
                        .remove(LEGACY_ENABLE_51_SURROUND_PREF_STRING)
                        .putString(AUDIO_CONFIG_PREF_STRING, "51")
                        .apply();
            }
        }

        String str = prefs.getString(LEGACY_RES_FPS_PREF_STRING, null);
        if (str != null) {
            if (str.equals("360p30")) {
                config.width = 640;
                config.height = 360;
                config.fps = 30;
            }
            else if (str.equals("360p60")) {
                config.width = 640;
                config.height = 360;
                config.fps = 60;
            }
            else if (str.equals("720p30")) {
                config.width = 1280;
                config.height = 720;
                config.fps = 30;
            }
            else if (str.equals("720p60")) {
                config.width = 1280;
                config.height = 720;
                config.fps = 60;
            }
            else if (str.equals("1080p30")) {
                config.width = 1920;
                config.height = 1080;
                config.fps = 30;
            }
            else if (str.equals("1080p60")) {
                config.width = 1920;
                config.height = 1080;
                config.fps = 60;
            }
            else if (str.equals("4K30")) {
                config.width = 3840;
                config.height = 2160;
                config.fps = 30;
            }
            else if (str.equals("4K60")) {
                config.width = 3840;
                config.height = 2160;
                config.fps = 60;
            }
            else {
                // Should never get here
                config.width = 1280;
                config.height = 720;
                config.fps = 60;
            }

            prefs.edit()
                    .remove(LEGACY_RES_FPS_PREF_STRING)
                    .putString(RESOLUTION_PREF_STRING, getResolutionString(config.width, config.height))
                    .putString(FPS_PREF_STRING, ""+config.fps)
                    .apply();
        }
        else {
            // Use the new preference location
            String resStr = prefs.getString(RESOLUTION_PREF_STRING, PreferenceConfiguration.DEFAULT_RESOLUTION);

            // Convert legacy resolution strings to the new style
            if (!resStr.contains("x")) {
                resStr = PreferenceConfiguration.convertFromLegacyResolutionString(resStr);
                prefs.edit().putString(RESOLUTION_PREF_STRING, resStr).apply();
            }

            config.width = evenSide(PreferenceConfiguration.getWidthFromResolutionString(resStr));
            config.height = evenSide(PreferenceConfiguration.getHeightFromResolutionString(resStr));
            config.fps = Float.parseFloat(prefs.getString(FPS_PREF_STRING, PreferenceConfiguration.DEFAULT_FPS));
        }

        if (prefs.contains(LEGACY_STRETCH_PREF_STRING)) {
            boolean stretch = prefs.getBoolean(LEGACY_STRETCH_PREF_STRING, false);
            prefs.edit()
                    .remove(LEGACY_STRETCH_PREF_STRING)
                    .putString(VIDEO_SCALE_MODE_PREF_STRING, stretch ? "stretch" : "fit")
                    .apply();
        }

        if (prefs.contains(LEGACY_ENFORCE_REFRESH_RATE_STRING)) {
            boolean enforce = prefs.getBoolean(LEGACY_ENFORCE_REFRESH_RATE_STRING, false);
            prefs.edit()
                    .remove(LEGACY_ENFORCE_REFRESH_RATE_STRING)
                    .putBoolean(ENFORCE_DISPLAY_MODE_PREF_STRING, enforce)
                    .apply();
        }

        if (!prefs.contains(GAMEPAD_MOTION_SENSORS_PREF_STRING) && Build.VERSION.SDK_INT == Build.VERSION_CODES.S) {
            // Android 12 has a nasty bug that causes crashes when the app touches the InputDevice's
            // associated InputDeviceSensorManager (just calling getSensorManager() is enough).
            // As a workaround, we will override the default value for the gamepad motion sensor
            // option to disabled on Android 12 to reduce the impact of this bug.
            // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
            prefs.edit().putBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, false).apply();
        }

        // This must happen after the preferences migration to ensure the preferences are populated
        config.bitrate = prefs.getInt(BITRATE_PREF_STRING, prefs.getInt(BITRATE_PREF_OLD_STRING, 0) * 1000);
        if (config.bitrate == 0) {
            config.bitrate = getDefaultBitrate(prefs);
        }

        config.meteredBitrate = prefs.getInt((METERED_BITRATE_PREF_STRING), 0);
        if (config.meteredBitrate == 0) {
            config.meteredBitrate = config.bitrate / 4;
            prefs.edit().putInt(METERED_BITRATE_PREF_STRING, 0).apply();
        }

        String audioConfig = prefs.getString(AUDIO_CONFIG_PREF_STRING, DEFAULT_AUDIO_CONFIG);
        config.audioConfigAuto = audioConfig.equals("auto");
        if (audioConfig.equals("71")) {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_71_SURROUND;
        }
        else if (audioConfig.equals("51")) {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_51_SURROUND;
        }
        else /* if (audioConfig.equals("2")) */ {
            config.audioConfiguration = MoonBridge.AUDIO_CONFIGURATION_STEREO;
        }

        config.videoScaleMode = getVideoScaleMode(prefs);
        config.vrrSetting = prefs.getString(VRR_PREF_STRING, DEFAULT_VRR);

        config.videoFormat = getVideoFormatValue(prefs);
        config.pyroWaveChroma444 = "444".equals(prefs.getString("list_pyrowave_chroma", "420"));
        config.framePacing = getFramePacingValue(prefs);
        config.asyncDecode = prefs.getBoolean("checkbox_async_decode", false);
        config.upscalerEnabled = prefs.getBoolean("checkbox_sgsr", false);
        config.upscalerMode = UpscalerMode.fromValue(prefs.getString("list_sgsr_quality", UpscalerMode.PEARL.value()));
        config.upscalerSharpness = Math.max(0, Math.min(100, prefs.getInt("seekbar_sgsr_sharpness", 0)));
        for (UpscalerMode mode : UpscalerMode.values()) {
            int parked = prefs.getInt(mode.parkedSharpnessKey(), -1);
            config.parkedSharpness[mode.index()] = parked < 0 ? -1 : Math.min(100, parked);
        }
        config.pearlNet = PearlNet.fromValue(prefs.getString("list_pearl_net", PearlNet.DEFAULT.value()));
        config.supersamplingLevel = parseSupersamplingLevel(prefs.getString("list_sgsr_supersampling_level", "1"));
        config.frameGenMultiplier = parseFrameGenMultiplier(prefs.getString("list_frame_generation", "1"));
        config.ignoreGpuFitLimits = prefs.getBoolean("checkbox_ignore_gpu_fit", false);
        config.preferLowerDelays = getPreferLowerDelays(prefs);


        String warpFactorStr = prefs.getString(FRAME_PACING_PREF_STRING, "");
        if (warpFactorStr.equals("warp")) {
            config.framePacingWarpFactor = 2;
        } else if (warpFactorStr.equals("warp2")) {
            config.framePacingWarpFactor = 4;
        }

        config.analogStickForScrolling = getAnalogStickForScrollingValue(prefs);

        config.deadzonePercentage = prefs.getInt(DEADZONE_PREF_STRING, DEFAULT_DEADZONE);


        // Checkbox preferences
        config.disableWarnings = prefs.getBoolean(DISABLE_TOASTS_PREF_STRING, DEFAULT_DISABLE_TOASTS);
        config.enforceDisplayMode = prefs.getBoolean(ENFORCE_DISPLAY_MODE_PREF_STRING, DEFAULT_ENFORCE_DISPLAY_MODE);
        config.useVirtualDisplay = prefs.getBoolean(USE_VIRTUAL_DISPLAY_PREF_STRING, DEFAULT_USE_VIRTUAL_DISPLAY);
        config.enableUltraLowLatency = MediaCodecHelper.alwaysUltraLowLatency() ||
                prefs.getBoolean(ENABLE_ULTRA_LOW_LATENCY_PREF_STRING, DEFAULT_ENABLE_ULTRA_LOW_LATENCY);
        config.playHostAudio = prefs.getBoolean(HOST_AUDIO_PREF_STRING, DEFAULT_HOST_AUDIO);
        config.multiController = prefs.getBoolean(MULTI_CONTROLLER_PREF_STRING, DEFAULT_MULTI_CONTROLLER);
        config.usbDriver = prefs.getBoolean(USB_DRIVER_PREF_SRING, DEFAULT_USB_DRIVER);

        // Read mouse mode and set touch settings accordingly
        String mouseMode = prefs.getString("mouse_mode_list", "0");
        int mouseModeInt = Integer.parseInt(mouseMode);
        switch (mouseModeInt) {
            case 0: // Multi-touch
                config.enableMultiTouchScreen = true;
                config.touchscreenTrackpad = false;
                break;
            case 1: // Normal mouse
            case 5: // Normal mouse with swapped buttons
                config.enableMultiTouchScreen = false;
                config.touchscreenTrackpad = false;
                break;
            case 2: // Trackpad (natural)
            case 3: // Trackpad (gaming)
                config.enableMultiTouchScreen = false;
                config.touchscreenTrackpad = true;
                break;
            case 4: // Touch mouse disabled
                config.enableMultiTouchScreen = false;
                config.touchscreenTrackpad = false;
                break;
        }
        config.onscreenController = prefs.getBoolean(ONSCREEN_CONTROLLER_PREF_STRING, DEFAULT_ONSCREEN_CONTROLLER);
        config.oscOpacity = prefs.getInt(OSC_OPACITY_PREF_STRING, DEFAULT_OPACITY);
        config.setGeranos(com.limelight.binding.input.geranos.GeranosPrefs.values(prefs));
        if (config.geranos) config.onscreenController = true;
        config.hideOSCWhenHasGamepad = prefs.getBoolean(CHECKBOX_HIDE_OSC_WHEN_HAS_GAMEPAD, DEFAULT_HIDE_OSC_WHEN_HAS_GAMEPAD);
        config.onlyL3R3 = prefs.getBoolean(ONLY_L3_R3_PREF_STRING, ONLY_L3_R3_DEFAULT);
        config.showGuideButton = prefs.getBoolean(SHOW_GUIDE_BUTTON_PREF_STRING, SHOW_GUIDE_BUTTON_DEFAULT);
        config.enableHdr = prefs.getBoolean(ENABLE_HDR_PREF_STRING, DEFAULT_ENABLE_HDR) && !isShieldAtvFirmwareWithBrokenHdr();
        config.enablePip = prefs.getBoolean(ENABLE_PIP_PREF_STRING, DEFAULT_ENABLE_PIP);
        config.enablePerfOverlay = prefs.getBoolean(ENABLE_PERF_OVERLAY_STRING, DEFAULT_ENABLE_PERF_OVERLAY);
        config.enablePerfOverlayLite = prefs.getBoolean("checkbox_enable_perf_overlay_lite",DEFAULT_ENABLE_PERF_OVERLAY);
        config.statsSize = com.limelight.shell.StatsSize.clamp(prefs.getInt(com.limelight.shell.StatsSize.KEY, com.limelight.shell.StatsSize.DEFAULT));
        config.bindAllUsb = prefs.getBoolean(BIND_ALL_USB_STRING, DEFAULT_BIND_ALL_USB);
        config.dualSenseUsb = prefs.getBoolean(DUALSENSE_USB_STRING, true);
        config.soundOnDevice = prefs.getBoolean(SOUND_ON_DEVICE_STRING, true);
        config.mouseEmulation = prefs.getBoolean(MOUSE_EMULATION_STRING, DEFAULT_MOUSE_EMULATION);
        config.mouseNavButtons = prefs.getBoolean(MOUSE_NAV_BUTTONS_STRING, DEFAULT_MOUSE_NAV_BUTTONS);
        config.unlockFps = prefs.getBoolean(UNLOCK_FPS_STRING, DEFAULT_UNLOCK_FPS);
        config.vibrateOsc = prefs.getBoolean(VIBRATE_OSC_PREF_STRING, DEFAULT_VIBRATE_OSC);
        config.vibrateFallbackToDevice = prefs.getBoolean(VIBRATE_FALLBACK_PREF_STRING, DEFAULT_VIBRATE_FALLBACK);
        config.vibrateFallbackToDeviceStrength = prefs.getInt(VIBRATE_FALLBACK_STRENGTH_PREF_STRING, DEFAULT_VIBRATE_FALLBACK_STRENGTH);
        config.flipFaceButtons = prefs.getBoolean(FLIP_FACE_BUTTONS_PREF_STRING, DEFAULT_FLIP_FACE_BUTTONS);
        // Delos: kept in the user profile's own settings (like the stream menu buttons), not in the projected stream profile
        config.backGameBar = com.limelight.shell.data.ProfileStore.Companion.currentSettings(context)
                .getBoolean(BACK_GAME_BAR_PREF_STRING, DEFAULT_BACK_GAME_BAR);
//        config.touchscreenTrackpad = prefs.getBoolean(TOUCHSCREEN_TRACKPAD_PREF_STRING, DEFAULT_TOUCHSCREEN_TRACKPAD);
        config.autoOrientation = prefs.getBoolean(CHECKBOX_AUTO_ORIENTATION,false);
        config.autoInvertVideoResolution = prefs.getBoolean(AUTO_INVERT_VIDEO_RESOLUTION_PREF_STRING, DEFAULT_AUTO_INVERT_VIDEO_RESOLUTION);
        config.resolutionScaleFactor = prefs.getInt(RESOLUTION_SCALE_FACTOR_PREF_STRING, DEFAULT_RESOLUTION_SCALE_FACTOR);


        config.enableKeyboard = prefs.getBoolean(CHECKBOX_ENABLE_KEYBOARD,false);

        config.enableKeyboardVibrate = prefs.getBoolean(CHECKBOX_ENABLE_KEYBOARD_VIBRATE,false);
        // Joy-Con compatibility (the key of the Settings row; an older reader asked for "checkbox_joycon_fix", which nothing writes)
        config.enableJoyConFix = prefs.getBoolean("checkbox_enable_joyconfix",false);
        // Full keyboard opacity
        config.oscKeyboardOpacity = prefs.getInt("seekbar_keyboard_axi_opacity",DEFAULT_OPACITY);


        config.enableNewAnalogStickOpacity = prefs.getInt("seekbar_osc_free_analog_stick_opacity",20);

        config.onscreenKeyboardHeight = prefs.getInt("seekbar_onscreen_keyboard_height",200);
        config.onscreenKeyboardAutoFitDisabled = prefs.getBoolean("onscreen_keyboard_autofit",false);
        config.onscreenKeyboardWidth = prefs.getInt("seekbar_onscreen_keyboard_width",1000);
        config.onscreenKeyboardAlignMode = prefs.getString(LIST_ONSCREEN_KEYBOARD_ALIGN_MODE, DEFAULT_ONSCREEN_KEYBOARD_ALIGN_MODE);

        config.enableNewAnalogStick=prefs.getBoolean(CHECKBOX_CHECKBOX_ENABLE_ANALOG_STICK_NEW,false);

        config.enableFullExDisplay=prefs.getBoolean("checkbox_enable_fullexdisplay",false);

        config.alignDisplayTopCenter =prefs.getBoolean("checkbox_enable_view_top_center",false);

        config.cutoutBeside = com.limelight.shell.settings.CameraCutout.BESIDE.equals(
                prefs.getString(com.limelight.shell.settings.CameraCutout.KEY, com.limelight.shell.settings.CameraCutout.WHOLE));

        config.touchSensitivityX =prefs.getInt(SEEKBAR_TOUCH_SENSITIVITY,100);

        config.touchSensitivityY=prefs.getInt("seekbar_touch_sensitivity_opacity_y",100);

        config.touchSensitivityRotationAuto=prefs.getBoolean("checkbox_enable_touch_sensitivity_rotation_auto",true);

        config.touchSensitivityGlobal=prefs.getBoolean("checkbox_enable_global_touch_sensitivity",false);

        config.enableTouchSensitivity=prefs.getBoolean("checkbox_enable_touch_sensitivity",false);

        config.enableMouseLocalCursor=prefs.getBoolean("checkbox_mouse_local_cursor",false);

        config.enableMultiTouchGestures = prefs.getBoolean("checkbox_multi_touch_gestures", false);


        config.disableDefaultExtraKeys =prefs.getBoolean("checkbox_enable_clear_default_special_button", false);

        config.enableDeviceRumble=prefs.getBoolean("checkbox_enable_device_rumble", false);

        config.enableCommitText = prefs.getBoolean(CHECKBOX_ENABLE_COMMIT_TEXT, DEFAULT_ENABLE_COMMIT_TEXT);

        config.enableKeyboardSquare=prefs.getBoolean("checkbox_enable_keyboard_square",false);

        config.touchPadSensitivity=prefs.getInt("seekbar_touchpad_sensitivity_opacity",100);

        config.touchPadYSensitity=prefs.getInt("seekbar_touchpad_sensitivity_y_opacity",100);

        config.trackpadSensitivityX = prefs.getInt(SEEKBAR_TRACKPAD_SENSITIVITY_X, DEFAULT_TRACKPAD_SENSITIVITY_X);
        config.trackpadSensitivityY = prefs.getInt(SEEKBAR_TRACKPAD_SENSITIVITY_Y, DEFAULT_TRACKPAD_SENSITIVITY_Y);
        config.trackpadDragDropVibration = prefs.getBoolean(CHECKBOX_TRACKPAD_DRAG_DROP_VIBRATION, DEFAULT_TRACKPAD_DRAG_DROP_VIBRATION);
        config.trackpadDragDropThreshold = prefs.getInt(SEEKBAR_TRACKPAD_DRAG_DROP_THRESHOLD, DEFAULT_TRACKPAD_DRAG_DROP_THRESHOLD);
        config.trackpadSwapAxis = prefs.getBoolean(CHECKBOX_TRACKPAD_SWAP_AXIS, DEFAULT_TRACKPAD_SWAP_AXIS);

        config.absoluteMouseMode = prefs.getBoolean(ABSOLUTE_MOUSE_MODE_PREF_STRING, DEFAULT_ABSOLUTE_MOUSE_MODE);
        config.enableBatteryReport = prefs.getBoolean(CHECKBOX_ENABLE_BATTERY_REPORT, DEFAULT_GAMEPAD_ENABLE_BATTERY_REPORT);
        config.forceQwerty = prefs.getBoolean(CHECKBOX_FORCE_QWERTY, DEFAULT_FORCE_QWERTY);
        config.rightAltAsMeta = prefs.getBoolean(CHECKBOX_RIGHT_ALT_AS_META, DEFAULT_RIGHT_ALT_AS_META);
        config.ignoreSynthEvents = prefs.getBoolean(CHECKBOX_IGNORE_SYNTH_EVENTS, DEFAULT_IGNORE_SYNTH_EVENTS);
        config.smartClipboardSync = prefs.getBoolean(CHECKBOX_SMART_CLIPBOARD_SYNC, DEFAULT_SMART_CLIPBOARD_SYNC);
        config.smartClipboardSyncToast = prefs.getBoolean(CHECKBOX_SMART_CLIPBOARD_SYNC_TOAST, DEFAULT_SMART_CLIPBOARD_SYNC_TOAST);
        config.hideClipboardContent = prefs.getBoolean(CHECKBOX_HIDE_CLIPBOARD_CONTENT, DEFAULT_HIDE_CLIPBOARD_CONTENT);
        config.stickyModifierKey = prefs.getBoolean(CHECKBOX_ENABLE_STICKY_MODIFIER_KEY_VIRTUAL_KEYBOARD, DEFAULT_ENABLE_STICKY_MODIFIER_KEY_VIRTUAL_KEYBOARD);
        config.enableAudioFx = prefs.getBoolean(ENABLE_AUDIO_FX_PREF_STRING, DEFAULT_ENABLE_AUDIO_FX);
        config.lowLatencyAudio = prefs.getBoolean("checkbox_low_latency_audio", false);
        config.reduceRefreshRate = prefs.getBoolean(REDUCE_REFRESH_RATE_PREF_STRING, DEFAULT_REDUCE_REFRESH_RATE);
        config.fullRange = prefs.getBoolean(FULL_RANGE_PREF_STRING, DEFAULT_FULL_RANGE);
        config.gamepadTouchpadAsMouse = prefs.getBoolean(GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING, DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE);
        config.gamepadMotionSensors = prefs.getBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, DEFAULT_GAMEPAD_MOTION_SENSORS);
        config.gamepadMotionOtherPads = prefs.getBoolean(GAMEPAD_MOTION_OTHER_PADS_PREF_STRING, DEFAULT_GAMEPAD_MOTION_OTHER_PADS);
        config.gamepadMotionSensorsFallbackToDevice = prefs.getBoolean(GAMEPAD_MOTION_FALLBACK_PREF_STRING, DEFAULT_GAMEPAD_MOTION_FALLBACK);
        config.forceMotionSensorsFallbackToDevice = prefs.getBoolean(FORCE_MOTION_SENSORS_FALLBACK_PREF_STRING, DEFAULT_FORCE_MOTION_SENSORS_FALLBACK);
        config.gyroSmoothing = Math.max(0, Math.min(100, prefs.getInt(GYRO_SMOOTHING_PREF_STRING, DEFAULT_GYRO_SMOOTHING)));
        config.ambient = new com.limelight.binding.video.AmbientSettings(
                prefs.getBoolean(com.limelight.binding.video.AmbientSettings.KEY_ENABLED, false),
                com.limelight.binding.video.AmbientSettings.Style.of(prefs.getString(com.limelight.binding.video.AmbientSettings.KEY_STYLE, null)),
                prefs.getInt(com.limelight.binding.video.AmbientSettings.KEY_OPACITY, com.limelight.binding.video.AmbientSettings.DEFAULT_OPACITY),
                prefs.getInt(com.limelight.binding.video.AmbientSettings.KEY_BLUR, com.limelight.binding.video.AmbientSettings.DEFAULT_BLUR),
                prefs.getBoolean(com.limelight.binding.video.AmbientSettings.KEY_REMOVE_LETTERBOX, false));
        config.enableRumble = prefs.getBoolean(ENABLE_RUMBLE_PREF_STRING, DEFAULT_ENABLE_RUMBLE);
        config.rumbleTranslatorEnabled = RumblePreferences.isEnabled(prefs);
        config.rumbleProfile = RumblePreferences.readProfile(prefs);
        config.rumblePreset = RumblePreferences.activePreset(prefs);
        // The user profile's own settings with this game's launch values over them (a PlayStation stream has none)
        config.controllerRumbleIntensity = RumblePreferences.intensity(com.limelight.shell.settings.GameSettingsStore.overlay(
                context, com.limelight.shell.data.ProfileStore.Companion.currentSettings(context)));
        config.preventPacketLoss = prefs.getBoolean(PREVENT_PACKET_LOSS_PREF_STRING, DEFAULT_PREVENT_PACKET_LOSS);

        // Read custom values
        config.customResolution = prefs.getString(CUSTOM_RESOLUTION_PREF_STRING, null);
        config.customRefreshRate = prefs.getString(CUSTOM_REFRESH_RATE_PREF_STRING, null);
//        config.customBitrate = prefs.getString(CUSTOM_BITRATE_PREF_STRING, null);

        config.rememberZoomPan = prefs.getBoolean(CHECKBOX_REMEMBER_ZOOM_PAN, DEFAULT_REMEMBER_ZOOM_PAN);
        config.zoomScale = prefs.getFloat(NUMBER_ZOOM_SCALE, DEFAULT_ZOOM_SCALE);
        config.panOffsetX = prefs.getFloat(NUMBER_PAN_OFFSET_X, DEFAULT_PAN_OFFSET);
        config.panOffsetY = prefs.getFloat(NUMBER_PAN_OFFSET_Y, DEFAULT_PAN_OFFSET);


        return config;
    }

    /** The supersampling level behind a stored choice: only "2" selects 2x; anything else is the default 1x. */
    public static int parseSupersamplingLevel(String stored) {
        return "2".equals(stored) ? 2 : 1;
    }

    /** The stored frame generation choice ("1" off, "2" to "4"); anything else reads as off. */
    public static int parseFrameGenMultiplier(String stored) {
        try {
            int value = Integer.parseInt(stored);
            return value >= 2 && value <= 4 ? value : 1;
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
