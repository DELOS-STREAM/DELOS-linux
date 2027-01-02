package com.limelight;


import static com.limelight.utils.ExternalDisplayFocus.requestFocusToExternalDisplayControl;
import static com.limelight.utils.ExternalDisplayControlActivity.closeExternalDisplayControl;
import static com.limelight.utils.ServerHelper.getActiveDisplay;
import static com.limelight.utils.ServerHelper.getExternalDisplay;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.input.ActiveKeyboardInput;
import com.limelight.binding.input.CommitTextSender;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.MouseModeController;
import com.limelight.binding.input.StreamKeyHandler;
import com.limelight.binding.input.StreamPointerHandler;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.geranos.GeranosControls;
import com.limelight.binding.input.geranos.GeranosOnStream;
import com.limelight.binding.input.keyboard.KeyBoardLayoutController;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.DisplayVrr;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.StreamAb;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.binding.video.PyroWaveFormats;
import com.limelight.binding.video.PyroWaveRenderer;
import com.limelight.binding.video.StreamDisplayPlanner;
import com.limelight.binding.video.StreamSurfaceController;
import com.limelight.binding.video.VrrMode;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.StreamConnection;
import com.limelight.console.ConsoleConnection;
import com.limelight.ps.PsConnection;
import com.limelight.ps.PsPrefs;
import com.limelight.shell.xbox.XboxSupportKt;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.diag.DiagLog;
import com.limelight.diag.StreamEncryption;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.ExternalControllerView;
import com.limelight.ui.GameGestures;
import com.limelight.ui.StreamContainer;
import com.limelight.ui.StreamWindowController;
import com.limelight.utils.UnbufferedInput;
import com.limelight.utils.ExternalDisplayControlActivity;
import com.limelight.utils.PanZoomHandler;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.shell.side.PlatformSide;
import com.limelight.shell.side.PlatformSideKt;
import com.limelight.shell.ui.LaunchHandoff;
import com.limelight.shell.LoaderKey;
import com.limelight.shell.LoaderKeys;
import com.limelight.shell.StreamLoader;
import com.limelight.shell.ui.ControllerGlyphs;
import com.limelight.shell.data.PlaytimeKey;
import com.limelight.shell.data.PlaytimeStore;
import com.limelight.shell.data.PlaytimeTracker;
import com.limelight.shell.data.ProfileStore;
import com.limelight.shell.companion.CompanionHost;
import com.limelight.shell.StreamOutcome;
import com.limelight.shell.StreamResultKind;
import com.limelight.shell.StreamResultKt;
import com.limelight.utils.UiHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnTouchListener;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import com.limelight.utils.DelosToast;
import com.limelight.utils.StreamClipboardSync;
import com.limelight.utils.ToastKind;
import com.limelight.utils.WifiLockHolder;
import androidx.appcompat.app.AppCompatActivity;

import android.os.Looper;
import java.util.Objects;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import android.view.SurfaceView;


public class DelosStreamActivity extends AppCompatActivity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        GameGestures, StreamContainer.InputCallbacks,
        ExternalControllerView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, ActiveKeyboardInput.Target {
    public static DelosStreamActivity instance;

    private Handler timerHandler;

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private GeranosOnStream touchControls;
    private boolean reducedMotion;


    private KeyBoardLayoutController keyBoardLayoutController;

    private PreferenceConfiguration prefConfig;
    private SharedPreferences tombstonePrefs;

    private int displayWidth;
    private int displayHeight;

    public StreamConnection conn;
    // The PlayStation console this stream plays (PsConnection.EXTRA_CONSOLE), or null for a PC stream
    private String psConsoleId;
    // The XBOX console this stream plays (XboxSupport.XBOX_CONSOLE_EXTRA), or null
    private String xboxConsoleId;
    // The PC's Remote Input: the stream takes input only and never has a picture (NvApp.isInputOnly)
    private boolean inputOnly;
    private StreamLoader spinner;
    // The loader for its whole life: spinner is dropped once connected, but the loader shows through the opening animation
    private StreamLoader loader;
    // Volatile: the connecting thread reads it while it waits for an earlier stream's stop (stageStarting)
    private volatile boolean loaderCancelled = false;
    // The connecting thread has waited for earlier streams' stops (StreamStops) before its first stage
    private volatile boolean stopsAwaited = false;
    // stopConnection has started the stop thread, which ends Quit game's wait (StreamExit.quitEnded) when it is over. UI thread.
    private boolean stopStarted = false;
    private boolean endedWithResult = false;
    // True from the start of the connection until it is established or stopped. Written on the UI thread,
    // read by the connection callbacks.
    private volatile boolean connecting = false;
    public boolean connected = false;
    // The frame rate passed to Surface.setFrameRate() once the surface exists (StreamDisplayPlanner.Plan#surfaceFrameRate)
    private float surfaceFrameRate;

    private InputCaptureProvider inputCaptureProvider;
    private boolean grabbedInput = true;
    private boolean cursorVisible = false;
    private StreamContainer streamContainer;
    // Ambient mode: the fill of the bars around a fitted picture (#174)
    private com.limelight.ui.AmbientLayer ambientLayer;

    private boolean quitOnStop = false;
    private TextView notificationOverlayView;
    private View performanceOverlayView;

    private TextView performanceOverlayLite;

    private TextView performanceOverlayBig;
    // Delos: the statistics panel of streams started from the new UI (replaces the two texts above)
    private com.limelight.shell.StreamStatsPanel statsPanel;

    private MediaCodecDecoderRenderer decoderRenderer;
    // A video mode this device's decoder cannot run is lowered for this stream; null for a stream without a picture
    private com.limelight.binding.video.DecoderFallback decoderFallback;
    private boolean streamHdr;
    private int offeredVideoFormats;
    private boolean reportedCrash;

    private final WifiLockHolder wifiLocks = new WifiLockHolder();

    private com.limelight.shell.VolumeHud volumeHud;

    private boolean connectedToUsbDriverService = false;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            binder.setListener(controllerHandler);
            binder.setStateListener(DelosStreamActivity.this);
            binder.setClaimDualSense(claimsDualSense());
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
        }
    };

    /** The PlayStation settings of this stream's console model (#180). */
    private android.content.SharedPreferences psSettings() {
        return PsPrefs.INSTANCE.forConsole(this, getIntent().getStringExtra(PsConnection.EXTRA_CONSOLE));
    }

    /** Whether a console plays (PlayStation or XBOX): it has its own settings and no PC, game list or host-side options. */
    private boolean isConsole() {
        return psConsoleId != null || xboxConsoleId != null;
    }

    /** Whether this is a game of XBOX's cloud, where there is no console to speak of. */
    private boolean isCloud() {
        return conn instanceof com.limelight.console.ConsoleConnection && ((com.limelight.console.ConsoleConnection) conn).getLeavingQuits();
    }

    /** The settings of this stream's console. */
    private android.content.SharedPreferences consoleSettings() {
        return XboxSupportKt.getXBOX_BUILT() && xboxConsoleId != null ? com.limelight.xbox.XboxPrefs.INSTANCE.prefs(this) : psSettings();
    }

    /** Whether the sound stays on this device when a controller with a sound card is plugged in. */
    private boolean soundOnDevice() {
        if (!isConsole()) return prefConfig == null || prefConfig.soundOnDevice;
        return consoleSettings().getBoolean(PsPrefs.SOUND_ON_DEVICE, true);
    }

    /** Delos: a wired DualSense is DELOS's when this stream's settings ask for it (PlayStation or PC settings, #125). */
    private boolean claimsDualSense() {
        return psConsoleId != null
                ? psSettings().getBoolean(com.limelight.ps.PsPrefs.DUALSENSE_USB, true)
                : xboxConsoleId == null && prefConfig.dualSenseUsb;
    }

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_UUID = "AppUUID";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    /** The stream returns into a console session kept in the background: the loader stays black instead of the tunnel (StreamLoader). */
    public static final String EXTRA_RESUMED = "ResumedSession";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_VDISPLAY = "VirtualDisplay";
    public static final String EXTRA_SERVER_COMMANDS = "ServerCommands";
    public static final String EXTRA_DISPLAY_ID = "DisplayID";

    private StreamIntentParams launch;

    // Delos: streaming time of this app (docs/GUI.md, "Streaming time"): counts while connected, flushed every PLAYTIME_FLUSH_MS and when the stream ends
    private static final long PLAYTIME_FLUSH_MS = 30_000;
    /** How long after the first one Quit game still starts another try. */
    private static final long QUIT_TRIES_MS = 30_000;
    private PlaytimeTracker playtime;
    // The plan's hours while a game of XBOX's cloud is played; null for everything else
    public com.limelight.xbox.XboxHours cloudHours;
    private final Runnable playtimeFlush = new Runnable() {
        @Override
        public void run() {
            if (playtime != null) playtime.flush();
            timerHandler.postDelayed(this, PLAYTIME_FLUSH_MS);
        }
    };
    // The connection runs but no frame was shown NO_FRAME_MS after it started (a decoder that rejects every frame): the start
    // fails with the result of a video decoder that could not start, not a black stream until the player leaves (StreamResult.kt)
    private final Runnable firstFrameDeadline = new Runnable() {
        @Override
        public void run() {
            if (!StreamResultKt.noFrameEndsStream(inputOnly, connected, loader != null && loader.getShowing(), endedWithResult, isFinishing(), surfaceController.isLaunchFrameReady())) return;
            endedWithResult = true;
            DiagLog.e("Stream", "No video frame was shown " + (com.limelight.shell.StreamResultKt.NO_FRAME_MS / 1000) + " s after the connection started"); // l10n-ignore
            String stage = MoonBridge.getStageName(com.limelight.shell.StreamResultKt.STAGE_VIDEO_STREAM_START);
            stopConnection();
            StreamOutcome.failed(DelosStreamActivity.this, StreamResultKind.FAILED_TO_START,
                    conn instanceof ConsoleConnection
                            ? ((ConsoleConnection) conn).describeFailure(getResources(), stage, MoonBridge.ML_ERROR_NO_VIDEO_FRAME, launch.pcName, true)
                            : StreamResultKt.describeNoVideoFrame(getResources(), stage));
        }
    };
    private com.limelight.shell.NoFrameLimit noFrameLimit;
    // Debug builds: a measured A/B stream (StreamAb, ab_seconds) ends itself; the game on the PC keeps running
    private final Runnable abRunOver = new Runnable() {
        @Override
        public void run() {
            if (!connected || isFinishing()) return;
            DiagLog.i("Stream", "A/B run over: ending the stream"); // l10n-ignore
            disconnect();
        }
    };
    private ViewParent rootView;
    private StreamClipboardSync clipboardSync;
    private StreamWindowController windowController;
    private StreamSurfaceController surfaceController;
    private StreamKeyHandler keyHandler;
    private StreamPointerHandler pointerHandler;
    private MouseModeController mouseModeController;

    private NvHTTP httpConn;

    public GameMenu gameMenuCallbacks;
    // Delos: the stream menu of the new UI
    private com.limelight.shell.StreamMenu streamMenu;

    private boolean onExternalDisplay = false;

    // IME commit text, sent in UTF-8 chunks on the main thread
    private final CommitTextSender commitTextSender = new CommitTextSender(
            new Handler(Looper.getMainLooper()),
            text -> {
                if (conn != null) {
                    conn.sendUtf8Text(text);
                }
            },
            (keyCode, keyDirection) -> conn.sendKeyboardInput(keyCode, keyDirection, (byte) 0, (byte) 0));

    private final Runnable backgroundPing = () -> {
        if (connected) {
            timerHandler.postDelayed(DelosStreamActivity.this.backgroundPing, 20);
            conn.sendKeepAlive();
        }
    };

    // Android 10-12: puts the saved app language on this activity's resources (a no-op on Android 13+, where the system does it)
    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.limelight.shell.settings.AppLanguage.wrap(newBase));
    }

    @SuppressLint({"MissingInflatedId", "ClickableViewAccessibility"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ControllerGlyphs.INSTANCE.start(this);
        com.limelight.shell.DelosToastOverlay.attach(this, PlatformSideKt.streamSide(getIntent()));
        volumeHud = com.limelight.shell.VolumeHud.attach(this, this::soundOnDevice);

        // External-display DelosStreamActivity runs as a separate task. Android otherwise applies its default
        // side-slide even though the Delos loader is a continuation of the shell's launch scene.
        if (getIntent().getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY) != Display.DEFAULT_DISPLAY) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            // Keep the external window on Delos's near-black stage color until the first Compose
            // loader frame. A transparent stream window otherwise exposes the TV task background.
            getWindow().setBackgroundDrawableResource(R.color.shell_window_background);
            getWindow().getAttributes().windowAnimations = 0;
            overridePendingTransition(0, 0);
        }

        instance = this;
        // The GPU benchmark never runs beside a stream (GpuBenchmarkGate): it waits for this one to end
        com.limelight.shell.settings.GpuBenchmarkGate.stream(true);
        ActiveKeyboardInput.register(this);
        timerHandler = new Handler(Looper.getMainLooper());
        noFrameLimit = new com.limelight.shell.NoFrameLimit(timerHandler, firstFrameDeadline);

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Read the stream preferences: a console's stream has its own settings, apart from every PC profile
        psConsoleId = getIntent().getStringExtra(PsConnection.EXTRA_CONSOLE);
        if (XboxSupportKt.getXBOX_BUILT()) xboxConsoleId = getIntent().getStringExtra(XboxSupportKt.XBOX_CONSOLE_EXTRA);
        prefConfig = isConsole()
                ? PreferenceConfiguration.readPreferences(this, consoleSettings())
                : PreferenceConfiguration.readPreferences(this);
        // Debug builds: the A/B measurement may stream with another frame pacing mode, without touching the stored settings
        if (StreamAb.getFramePacing() >= 0) prefConfig.framePacing = StreamAb.getFramePacing();
        // An A/B mode a console does not offer streams as the one it stands for (PsPrefs.prefs already replaced a stored one)
        if (isConsole()) prefConfig.framePacing = PsPrefs.INSTANCE.framePacing(prefConfig.framePacing);
        // DELOS Pearl or DELOS Tide that Settings shows greyed out for this device's GPU does not run (GpuFitStore)
        new com.limelight.shell.settings.GpuFitStore(this).applyTo(prefConfig);
        inputOnly = !isConsole() && NvApp.isInputOnly(getIntent().getStringExtra(EXTRA_APP_UUID));
        String loweredVideoMode = null;
        if (inputOnly) com.limelight.shell.InputOnlyKt.withoutPicture(prefConfig);
        else {
            decoderFallback = new com.limelight.binding.video.DecoderFallback(this, prefConfig, psConsoleId != null
                    ? com.limelight.shell.ps.PsSettingsLogic.INSTANCE.codecs(PsPrefs.INSTANCE.isPs5(this, psConsoleId))
                    // An XBOX sends only H.264
                    : xboxConsoleId != null ? java.util.Collections.singleton(com.limelight.shell.settings.VideoCodec.H264)
                    : com.limelight.binding.video.DecoderFallback.PC);
            loweredVideoMode = decoderFallback.atStart();
        }
        tombstonePrefs = DelosStreamActivity.this.getSharedPreferences("DecoderTombstone", 0);
        windowController = new StreamWindowController(this, prefConfig, new WindowHost());
        surfaceController = new StreamSurfaceController(this::runOnUiThread, prefConfig, new SurfaceHost());
        keyHandler = new StreamKeyHandler(prefConfig, new KeyHost());

        // Delos: always full screen (immersive), the option is gone
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // If we're going to use immersive mode, we want to have
        // the entire screen
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(windowController);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        clipboardSync = new StreamClipboardSync(this, prefConfig, new StreamClipboardSync.Host() {
            @Override
            public NvHTTP httpConn() {
                return httpConn;
            }

            @Override
            public boolean isConnected() {
                return connected;
            }

            @Override
            public void showToast(String text, ToastKind kind) {
                runOnUiThread(() -> DelosToast.show(DelosStreamActivity.this, text, DelosToast.SHORT, kind));
            }
        });

        // The loader of the new UI (the stream's half of the launch scene), with the system bars hidden from
        // the first frame, as in the new UI
        windowController.hideSystemUiNow();
        spinner = loader = StreamLoader.show(this, prefConfig);
        // The second panel of a dual-screen device (docs/DUAL_SCREEN.md); shows nothing when there is none or this stream is on an external display
        companionHost = CompanionHost.forStream(this, getIntent().getStringExtra(EXTRA_PC_NAME), getIntent().getStringExtra(EXTRA_APP_NAME),
                getIntent().getStringExtra(EXTRA_PC_UUID),
                inputOnly ? null : StreamLoader.parameters(getResources(), prefConfig, 0, prefConfig.width, prefConfig.height));

        Display currentDisplay = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int displayId = getIntent().getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY);
            currentDisplay = getSystemService(DisplayManager.class).getDisplay(displayId);
        }

        if (currentDisplay == null) {
            currentDisplay = getWindowManager().getDefaultDisplay();
        }

        onExternalDisplay = currentDisplay.getDisplayId() != Display.DEFAULT_DISPLAY;

        boolean shouldInvertDecoderResolution = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && onExternalDisplay
        ) {
            // StreamConfiguration and the SurfaceView aspect ratio use these fields. They must stay
            // at the profile/per-game stream size; the Display object already carries the TV canvas.
            displayWidth = prefConfig.width;
            displayHeight = prefConfig.height;
            prefConfig.enablePip = false;
            windowController.lockLandscape();
        } else {
            boolean portraitMode = windowController.chooseOrientation() == Configuration.ORIENTATION_PORTRAIT;
            // A console sends the same picture whichever way the device is held
            shouldInvertDecoderResolution = portraitMode && prefConfig.autoInvertVideoResolution && !isConsole();

            displayWidth = shouldInvertDecoderResolution ? prefConfig.height : prefConfig.width;
            displayHeight = shouldInvertDecoderResolution ? prefConfig.width : prefConfig.height;

            // Enter landscape unless we're on a square screen
            windowController.applyPreferredOrientation();
        }

        // The window always lays out under a display cutout, so the picture is placed alike on every Android version (from
        // Android 15 an app that targets it is drawn edge to edge anyway). Camera cutout (#166) "Beside the cutout" then keeps
        // the stream out of the cutout's band below, which stays black
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        else {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        // Whether the local cursor is shown
        cursorVisible = prefConfig.enableMouseLocalCursor;

        // Listen for non-touch events on the game surface
        streamContainer = findViewById(R.id.streamContainer);
        streamContainer.init(this, prefConfig);
        streamContainer.setOnGenericMotionListener(this);
        streamContainer.setOnKeyListener(this);
        streamContainer.setInputCallbacks(this);
        streamContainer.setCommitTextEnabled(prefConfig.enableCommitText);
        // Reduced motion (Settings → Appearance) makes the letterbox trim jump (#289)
        reducedMotion = new com.limelight.shell.settings.AppearanceStore(() -> ProfileStore.Companion.currentSettings(this))
                .getAppearance().getValue().getReducedMotion();
        ambientLayer = new com.limelight.ui.AmbientLayer(findViewById(R.id.ambientView), streamContainer.getSurfaceView(), prefConfig.ambient,
                reducedMotion);

        rootView = streamContainer.getParent();

        // Show the stream at the top center of the screen
        if(prefConfig.alignDisplayTopCenter){
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) streamContainer.getLayoutParams();
            params.gravity = Gravity.CENTER_HORIZONTAL|Gravity.TOP;
        }
        // Camera cutout "Beside the cutout" (#166): the stream's room is the screen without the cutout's safe insets, on
        // whichever side the cutout is as the device turns; a second screen has no cutout of this one
        if (prefConfig.cutoutBeside && !onExternalDisplay) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(streamContainer, (view, insets) -> {
                androidx.core.graphics.Insets cutout = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
                if (params.leftMargin != cutout.left || params.topMargin != cutout.top ||
                        params.rightMargin != cutout.right || params.bottomMargin != cutout.bottom) {
                    params.setMargins(cutout.left, cutout.top, cutout.right, cutout.bottom);
                    view.setLayoutParams(params);
                }
                return insets;
            });
        }
        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        View backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);


        pointerHandler = new StreamPointerHandler(this, prefConfig, streamContainer,
                new PanZoomHandler(
                        getApplicationContext(),
                        windowController::updatePipAutoEnter,
                        streamContainer.getSurfaceView(),
                        streamContainer,
                        prefConfig
                ),
                new PointerHost());

        // Restore previous zoom & pan if enabled and saved
        pointerHandler.restoreZoomAndPan();
        mouseModeController = new MouseModeController(this, prefConfig, streamContainer, pointerHandler, new MouseModeHost());

        notificationOverlayView = findViewById(R.id.notificationOverlay);

        performanceOverlayView = findViewById(R.id.performanceOverlay);

        performanceOverlayLite = findViewById(R.id.performanceOverlayLite);

        performanceOverlayBig = findViewById(R.id.performanceOverlayBig);
        statsPanel = com.limelight.shell.StreamStatsPanel.attach(this, (android.view.ViewGroup) performanceOverlayView,
                prefConfig.enablePerfOverlayLite, prefConfig.enablePerfOverlay, prefConfig.statsSize);

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamContainer.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
//                    LimeLog.info("onCapturedPointer="+motionEvent.toString());
//                    LimeLog.info("onCapturedPointer-Device="+motionEvent.getDevice().toString());
                    ControllerGlyphs.INSTANCE.motion(motionEvent);
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection (a console stream says it itself, with its metered bitrate: PsConnection)
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean isMetered = connMgr.isActiveNetworkMetered();
        if (isMetered && !isConsole()) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        wifiLocks.acquire(this);

        launch = StreamIntentParams.fromIntent(getIntent());
        final boolean xbox = XboxSupportKt.getXBOX_BUILT() && xboxConsoleId != null;
        final PlaytimeStore playtimeStore = xbox ? com.limelight.xbox.XboxPlayed.INSTANCE.store(this) : new PlaytimeStore(getApplicationContext());
        playtime = new PlaytimeTracker(SystemClock::elapsedRealtime, playtimeStore::add);
        if (xbox) {
            // A game of the cloud counts from its first picture on, as an app of a PC does while it is connected
            PlaytimeKey played = com.limelight.xbox.XboxPlayed.INSTANCE.ofStream(this, xboxConsoleId, getIntent().getStringExtra(XboxSupportKt.XBOX_PRODUCT_EXTRA));
            if (played != null) {
                playtime.begin(played);
                cloudHours = com.limelight.xbox.XboxService.Companion.get(this).getLibrary().hours(playtime::getTotal);
            }
        }
        if (!isConsole()) {
            String playtimePc = getIntent().getStringExtra(EXTRA_PC_UUID);
            if (playtimePc != null && launch.hasValidApp()) {
                playtime.begin(new PlaytimeKey(ProfileStore.Companion.currentId(this), playtimePc, launch.appId));
            }
            httpConn = launch.createHttp(this);

            if (!launch.hasValidApp()) {
                finish();
                return;
            }
        }

        // Initialize the MediaCodec helper before creating the decoder
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        // Check if the user has enabled HDR
        boolean willStreamHdr = false;
        if (prefConfig.enableHdr) {
            if (onExternalDisplay) {
                // Enforce HDR on unsupported hardware can still enable 10bit streaming for better quality
                willStreamHdr = true;
            } else {
                // Start our HDR checklist
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    Display.HdrCapabilities hdrCaps = currentDisplay.getHdrCapabilities();

                    // We must now ensure our display is compatible with HDR10
                    if (hdrCaps != null) {
                        // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                        for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                            if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                                willStreamHdr = true;
                                break;
                            }
                        }
                    }

                    if (!willStreamHdr) {
                        // Nope, no HDR for us :(
                        DelosToast.show(this, getString(R.string.stream_warn_display_no_hdr10), DelosToast.LONG, ToastKind.WARNING);
                    }
                }
            }
        }

        // Delos: PyroWave when chosen and this device can decode it (Vulkan); the host falls back to the
        // usual codecs without it. With HDR on it is offered in 10-bit (HDR10).
        boolean offerPyroWave = false;
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.PYROWAVE) {
            if (PyroWaveRenderer.isAvailable()) {
                offerPyroWave = true;
            } else {
                DelosToast.show(this, getString(R.string.stream_warn_pyrowave_unavailable), DelosToast.LONG, ToastKind.WARNING);
            }
        }

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
            if (statsPanel != null) {
                // Delos: the statistics panel instead
            } else if (prefConfig.enablePerfOverlayLite) {
                performanceOverlayLite.setVisibility(View.VISIBLE);
            } else {
                performanceOverlayBig.setVisibility(View.VISIBLE);
            }
        }

        decoderRenderer = new MediaCodecDecoderRenderer(
                this,
                surfaceController,
                prefConfig,
                new CrashListener() {
                    @Override
                    public void notifyCrash(Exception e) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this function
                        tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).commit();
                        reportedCrash = true;
                        DiagLog.e("Decoder", "The video decoder crashed and takes the app down", e);
                        DiagLog.flush();
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                connMgr.isActiveNetworkMetered(),
                willStreamHdr,
                shouldInvertDecoderResolution,
                glPrefs.glRenderer,
                this);
        surfaceController.setDecoder(decoderRenderer);
        decoderRenderer.setAbSource(psConsoleId != null ? "ps" : xboxConsoleId != null ? "xbox" : "gamestream");
        // Warm arrival resources without taking the video surface away from the decoder yet.
        decoderRenderer.prepareLaunchArrival(spinner == null || spinner.getReducedMotion());

        // LFR (low latency frame balance) is a variant of Balanced frame pacing that presents
        // queued frames at the next vsync and polls the decoder more often
        // Fast V-Sync and Phase lock own pacing; LFR is a separate Balanced variant.
        boolean useLfr = prefConfig.preferLowerDelays &&
                prefConfig.framePacing != PreferenceConfiguration.FRAME_PACING_FAST_VSYNC &&
                prefConfig.framePacing != PreferenceConfiguration.FRAME_PACING_PHASE_LOCK;
        decoderRenderer.setPreferLowerDelays(useLfr);
        if (useLfr) {
            decoderRenderer.setPreferLowerDelaysTimeoutUs(500);
            prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
        } else {
            decoderRenderer.setPreferLowerDelaysTimeoutUs(2000);
        }
        LimeLog.info("Frame pacing: " + prefConfig.framePacing + ", LFR: " + useLfr);


        // Don't stream HDR if the decoder can't support it
        if (willStreamHdr && !offerPyroWave && !decoderRenderer.isHevcMain10Hdr10Supported() && !decoderRenderer.isAv1Main10Supported()) {
            willStreamHdr = false;
            DelosToast.show(this, getString(R.string.stream_warn_decoder_no_hdr10), DelosToast.LONG, ToastKind.WARNING);
        }
        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            DelosToast.show(this, getString(R.string.stream_warn_no_hevc_decoder), DelosToast.LONG, ToastKind.WARNING);
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            DelosToast.show(this, getString(R.string.stream_warn_no_av1_decoder), DelosToast.LONG, ToastKind.WARNING);
        }

        showLoweredVideoMode(loweredVideoMode);
        streamHdr = willStreamHdr;
        int supportedVideoFormats = com.limelight.binding.video.DecoderFallback.formats(decoderRenderer, willStreamHdr);
        if (offerPyroWave) {
            supportedVideoFormats |= PyroWaveFormats.offered(willStreamHdr, prefConfig.pyroWaveChroma444);
            if (willStreamHdr && prefConfig.pyroWaveChroma444) {
                DelosToast.show(this, getString(R.string.stream_warn_pyrowave_444_hdr), DelosToast.LONG, ToastKind.WARNING);
            }
        }

        offeredVideoFormats = supportedVideoFormats;

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.geranos) {
            // If we're using the touch controls, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming, and fit the frame pacing to the refresh rate
        StreamDisplayPlanner.Plan displayPlan = prepareDisplayForRendering(currentDisplay);
        float displayRefreshRate = displayPlan.displayRefreshRate;
        float chosenFrameRate = displayPlan.streamFrameRate;

        if (psConsoleId != null) {
            // A PlayStation stream: the console decides the stream from the PlayStation settings (PsConnection), the rest is the same.
            // HDR only when this display and decoder can show it (the checks above); otherwise the console sends SDR HEVC.
            prefConfig.enableHdr = willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported();
            if (prefConfig.videoFormat != PreferenceConfiguration.FormatOption.FORCE_H264 && !decoderRenderer.isHevcSupported()) {
                prefConfig.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264;
            }
            decoderRenderer.setStreamDiagnostics(prefConfig.bitrate, isMetered, false);
            conn = new PsConnection(getApplicationContext(), psConsoleId, prefConfig);
        } else if (XboxSupportKt.getXBOX_BUILT() && xboxConsoleId != null) {
            // An XBOX sends H.264 in SDR, in the size of its own choice; the decoder follows the stream (XboxVideo)
            PsConnection.closeParkedSession();
            prefConfig.enableHdr = false;
            prefConfig.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264;
            decoderRenderer.setStreamDiagnostics(prefConfig.bitrate, isMetered, false);
            conn = com.limelight.xbox.XboxConnection.open(getApplicationContext(), xboxConsoleId, prefConfig, decoderRenderer::getDecodedAndShown,
                    decoderRenderer::getAverageDecoderLatency);
        } else {
            // A console session parked in the background would compete with this stream for the network
            PsConnection.closeParkedSession();
            StreamConfiguration config = new StreamConfiguration.Builder()
                    .setResolution(
                            displayWidth,
                            displayHeight
                    )
                    .setLaunchRefreshRate(prefConfig.fps)
                    .setRefreshRate(chosenFrameRate)
                    .setVirtualDisplay(launch.vDisplay)
                    .setResolutionScaleFactor(prefConfig.resolutionScaleFactor)
                    .setApp(launch.app)
                    .setEnableUltraLowLatency(prefConfig.enableUltraLowLatency)
                    .setBitrate(isMetered ? prefConfig.meteredBitrate: prefConfig.bitrate)
                    .setEnableSops(false) // Delos: GFE only, Vibepollo / Apollo / Sunshine ignore it
                    .enableLocalAudioPlayback(prefConfig.playHostAudio)
                    .setMaxPacketSize(1392)
                    .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                    .setSupportedVideoFormats(supportedVideoFormats)
                    .setAttachedGamepadMask(gamepadMask)
                    .setClientRefreshRateX100((int)(displayRefreshRate * 100))
                    .setAudioConfiguration(prefConfig.audioConfigAuto
                            ? com.limelight.binding.audio.SurroundAuto.configuration(DelosStreamActivity.this) : prefConfig.audioConfiguration)
                    .setColorSpace(decoderRenderer.getPreferredColorSpace())
                    .setColorRange(decoderRenderer.getPreferredColorRange())
                    .setPersistGamepadsAfterDisconnect(!prefConfig.multiController)
                    .build();

            decoderRenderer.setStreamDiagnostics(config.getBitrate(), isMetered, prefConfig.pyroWaveChroma444);

            // Initialize the connection
            conn = new NvConnection(getApplicationContext(),
                    new ComputerDetails.AddressTuple(launch.host, launch.port),
                    launch.httpsPort, launch.uniqueId, config,
                    PlatformBinding.getCryptoProvider(this), launch.serverCert);
        }
        // The stats take the round trip from the stream's own connection
        decoderRenderer.setRttInfoSupplier(conn::getEstimatedRttInfo);
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        // Known before the USB driver service connects: a DualSense pressed during the loader is already the driver's
        controllerHandler.setUsbClaimsDualSense(claimsDualSense());
        keyboardTranslator = new KeyboardTranslator(prefConfig);

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);

        // Initialize trackpad contexts
        pointerHandler.createTrackpadContexts();

        if (inputOnly) {
            // Force trackpad mode since we won't see anything on the screen
            mouseModeController.forceTrackpad();
        } else {
            if (prefConfig.enableFullExDisplay && onExternalDisplay) {
                LimeLog.info("External display stream started: window=stream, display="
                        + getIntent().getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY)
                        + ", focused=" + hasWindowFocus());
                requestFocusToExternalDisplayControl(this);
                listenForExternalDisplayRemoval();
            }

            // Initialize touch contexts based on preferences
            // The mouse mode preference is also read in PreferenceConfiguration to set the boolean flags
            mouseModeController.initMouseMode();
        }

        touchControls = new GeranosOnStream(prefConfig, controllerHandler, this::createTouchControls, reducedMotion, this::onTouchControlsMoved);
        touchControls.start(controllerHandler.awaitsUsbController());

        if (!decoderRenderer.isAvcSupported()) {
            // If we can't find an AVC decoder, we can't proceed
            StreamOutcome.failed(this, StreamResultKind.FAILED_TO_START, StreamResultKt.describeNoH264Decoder(getResources()));
            return;
        }

        // The connection will be started when the surface gets created
        //streamContainer.getHolder().addCallback(this);

        streamContainer.setOnSurfaceAvailable(surfaceController::onSurfaceAvailable);

        gameMenuCallbacks = new GameMenu(this);
        streamMenu = new com.limelight.shell.StreamMenu(this);
        // The companion screen's tiles run the stream menu's own handlers, its touchpad plays into the connection
        if (companionHost != null) {
            companionHost.bindStream(streamMenu, conn, controllerHandler);
            companionHost.watchWindow(decoderRenderer::setCompanionStats);
        }

        surfaceController.configureStreamSurface(findViewById(android.R.id.content));

        // The player cancelled in the gap between the shell requesting this window and its loader existing
        if (LaunchHandoff.INSTANCE.takeCancelRequest()) cancelLoader();
    }

    private DisplayManager.DisplayListener externalDisplayListener;
    private CompanionHost companionHost;

    private void listenForExternalDisplayRemoval() {
        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        externalDisplayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                if (getExternalDisplay(getBaseContext()) == null) {
                    if (streamMenu != null) {
                        streamMenu.closeForDisplayRemoval();
                    }
                    closeExternalDisplayControl();
                    finish();
                }
            }

            @Override
            public void onDisplayChanged(int displayId) {
            }
        };
        displayManager.registerDisplayListener(externalDisplayListener, null);
    }


    public Boolean isKeyboardLayoutVisible() {
        return keyBoardLayoutController != null && keyBoardLayoutController.shown;
    }

    private GeranosControls createTouchControls(){
        GeranosControls controls = new GeranosControls(controllerHandler, (FrameLayout)rootView, this, prefConfig.geranosSettings, prefConfig.geranosHaptics,
                PlatformSideKt.streamSide(getIntent()), prefConfig.geranosOpacity, conn::sendMouseMove,
                conn instanceof PsConnection ? ((PsConnection) conn)::touchpadContact : null);
        // The full statistics keep clear of the controls, which make room for the compact ones
        if (statsPanel != null) {
            controls.watch(statsPanel::setControls);
            statsPanel.setRoomMaker(controls::makeRoom);
        }
        return controls;
    }

    private void onTouchControlsMoved() {
        if (streamMenu != null) streamMenu.touchControlsMoved(inputOnly);
    }

    /** Delos: the Full keyboard that is up, on this display or on the external control display; null when there is none. */
    private KeyBoardLayoutController visibleFullKeyboard() {
        KeyBoardLayoutController keyboard = isOnExternalDisplay() ? ExternalDisplayControlActivity.getFullKeyboard() : keyBoardLayoutController;
        return keyboard != null && keyboard.isKeyboardVisible() ? keyboard : null;
    }

    /** Delos: the Full keyboard went up or down: it takes the controller (everything held is let go) or gives it back. */
    public void onFullKeyboardVisibilityChanged() {
        if (controllerHandler != null) {
            controllerHandler.setInputSuspended(visibleFullKeyboard() != null);
        }
    }

    private void initkeyBoardLayoutController(){
        keyBoardLayoutController = new KeyBoardLayoutController((FrameLayout)rootView, this, PlatformSideKt.streamSide(getIntent()), prefConfig);
        keyBoardLayoutController.setViewCallbacks(visible -> onFullKeyboardVisibilityChanged());
        keyBoardLayoutController.refreshLayout();
        keyBoardLayoutController.show();
    }

    public void toggleFullKeyboard() {
        if (isOnExternalDisplay()) {
            ExternalDisplayControlActivity.toggleFullKeyboard();
            return;
        }
        if (keyBoardLayoutController == null) {
            initkeyBoardLayoutController();
            return;
        }
        keyBoardLayoutController.toggleVisibility();
    }

    /** Whether the full keyboard overlay is up, on this display or on the external control display. */
    public boolean isFullKeyboardShown() {
        return isOnExternalDisplay() ? ExternalDisplayControlActivity.isFullKeyboardShown() : isKeyboardLayoutVisible();
    }

    /** Whether the touch controls are really up (not the stored preference). */
    public boolean areTouchControlsShown() {
        return touchControls != null && touchControls.isShown();
    }

    /** Whether a finger that lands beside the touch controls begins the stream menu's swipe ({@link GeranosControls#beginsMenuSwipe}); null without them. */
    public Boolean touchControlsBeginMenuSwipe(float x, float y, float dead) {
        return touchControls == null ? null : touchControls.beginsMenuSwipe(x, y, dead);
    }

    /** Whether a swipe up opens the stream menu (Settings), for the hints that name it. */
    public boolean isMenuSwipeOn() {
        return streamMenu == null || streamMenu.getSwipe();
    }

    /**
     * The stream menu's page of DELOS Geranos: a row's new {@code value}, at once ({@link GeranosOnStream#set}). False where the settings stay as
     * they were.
     */
    public boolean setTouchControl(String key, Object value) {
        if (key.equals(com.limelight.binding.input.geranos.GeranosPrefs.STRENGTH)) {
            prefConfig.vibrateFallbackToDeviceStrength = (Integer) value;
            controllerHandler.refreshDeviceRumble();
            return true;
        }
        boolean stored = touchControls.set(key, value);
        onTouchControlsMoved();
        return stored;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        windowController.onConfigurationChanged();
    }

    /** What StreamWindowController needs from the stream: sizes, views, and the controls to hide in PiP. */
    private final class WindowHost implements StreamWindowController.Host {
        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public boolean isOnExternalDisplay() {
            return DelosStreamActivity.this.isOnExternalDisplay();
        }

        @Override
        public int videoWidth() {
            return displayWidth;
        }

        @Override
        public int videoHeight() {
            return displayHeight;
        }

        @Override
        public StreamContainer streamContainer() {
            return streamContainer;
        }

        @Override
        public View streamRoot() {
            return (View) rootView;
        }

        @Override
        public View performanceOverlay() {
            return performanceOverlayView;
        }

        @Override
        public View notificationOverlay() {
            return notificationOverlayView;
        }

        @Override
        public String appName() {
            return launch.appName;
        }

        @Override
        public String pcName() {
            return launch.pcName;
        }

        @Override
        public void refreshControlLayouts() {
            if (touchControls != null) {
                // Lay the touch controls out for a possibly new screen size
                touchControls.refreshLayout();
            }

            if(keyBoardLayoutController != null){
                keyBoardLayoutController.refreshLayout();
            }
        }

        @Override
        public void hideControlsForPip() {
            if (touchControls != null) touchControls.pictureInPicture(true);

            if (keyBoardLayoutController!=null && keyBoardLayoutController.shown) {
                keyBoardLayoutController.hide(true);
            }

            hideGameMenu();
        }

        @Override
        public void restoreControlsAfterPip() {
            if (touchControls != null) touchControls.pictureInPicture(false);

            if(keyBoardLayoutController!=null && keyBoardLayoutController.shown){
                keyBoardLayoutController.show();
            }
        }

        @Override
        public void setControllerSensorsEnabled(boolean enabled) {
            if (enabled) {
                controllerHandler.enableSensors();
            } else {
                controllerHandler.disableSensors();
            }
        }

        @Override
        public void setVideoBackground(boolean background) {
            if (background) {
                decoderRenderer.notifyVideoBackground();
            } else {
                decoderRenderer.notifyVideoForeground();
            }
        }
    }

    /** What StreamSurfaceController needs from the stream: the surface, the display size and the connection. */
    private final class SurfaceHost implements StreamSurfaceController.Host {
        @Override
        public SurfaceView streamSurfaceView() {
            return streamContainer != null ? streamContainer.getSurfaceView() : null;
        }

        @Override
        public Surface activeSurface() {
            return streamContainer.getSurface();
        }

        @Override
        public int displayWidth() {
            return displayWidth;
        }

        @Override
        public int displayHeight() {
            return displayHeight;
        }

        @Override
        public boolean isConnected() {
            // A connection that is still being set up has to be stopped as well when the surface goes away
            return connecting || connected;
        }

        @Override
        public void startConnection() {
            // A surface that appears after a cancel must not start a connection
            if (loaderCancelled || isFinishing()) return;
            connecting = true;
            // An XBOX may wake for minutes and a game of the cloud wait in a queue: a display that went to sleep would end the start
            if (xboxConsoleId != null) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            conn.start(new AndroidAudioRenderer(DelosStreamActivity.this, prefConfig.enableAudioFx, conn::getPendingAudioDurationMs,
                    soundOnDevice(), !isConsole() && prefConfig.lowLatencyAudio),
                    inputOnly ? new com.limelight.binding.video.NoPictureRenderer() : decoderRenderer, DelosStreamActivity.this);
        }

        @Override
        public void stopConnection() {
            boolean wasConnecting = connecting;
            DelosStreamActivity.this.stopConnection();
            noFrameLimit.surfaceLost(wasConnecting);
        }
    }

    /** What StreamKeyHandler needs from the stream: the connection, the grab state, the menu and the Full keyboard. */
    private final class KeyHost implements StreamKeyHandler.Host {
        @Override
        public StreamConnection conn() {
            return conn;
        }

        @Override
        public KeyboardTranslator keyboardTranslator() {
            return keyboardTranslator;
        }

        @Override
        public ControllerHandler controllerHandler() {
            return controllerHandler;
        }

        @Override
        public boolean isInputGrabbed() {
            return grabbedInput;
        }

        @Override
        public boolean streamMenuTakesKey(KeyEvent event) {
            return DelosStreamActivity.this.streamMenuTakesKey(event);
        }

        @Override
        public boolean loaderTakesKey(KeyEvent event) {
            return cancelLoaderOnKey(event);
        }

        @Override
        public KeyBoardLayoutController visibleFullKeyboard() {
            return DelosStreamActivity.this.visibleFullKeyboard();
        }

        @Override
        public void toggleInputGrabLater() {
            Handler h = getWindow().getDecorView().getHandler();
            if (h != null) {
                h.postDelayed(toggleGrab, 250);
            }
        }

        @Override
        public void quit() {
            finish();
        }

        @Override
        public void toggleLocalCursor() {
            toggleMouseLocalCursor();
        }
    }

    /** What StreamPointerHandler needs from the stream: the connection, the mouse capture and the gesture actions. */
    private final class PointerHost implements StreamPointerHandler.Host {
        @Override
        public StreamConnection conn() {
            return conn;
        }

        @Override
        public InputCaptureProvider inputCaptureProvider() {
            return inputCaptureProvider;
        }

        @Override
        public void toggleKeyboard() {
            DelosStreamActivity.this.toggleKeyboard();
        }

        @Override
        public void toggleFullKeyboard() {
            DelosStreamActivity.this.toggleFullKeyboard();
        }

        @Override
        public void showGameMenu() {
            DelosStreamActivity.this.showGameMenu();
        }
    }

    /** What MouseModeController needs from the stream: the connection the touch contexts send to. */
    private final class MouseModeHost implements MouseModeController.Host {
        @Override
        public StreamConnection conn() {
            return conn;
        }

        @Override
        public boolean isOnExternalDisplay() {
            return DelosStreamActivity.this.isOnExternalDisplay();
        }
    }

    /** The stream surface and the live upscaler controls (the stream menu's and the launch arrival's facade). */
    public StreamSurfaceController getSurfaceController() {
        return surfaceController;
    }

    /** Ambient mode as it is now (More → Visuals reads it). */
    public com.limelight.binding.video.AmbientSettings getAmbient() {
        return prefConfig.ambient;
    }

    /** Ambient mode as More → Visuals changes it: drawn from the next copy of the picture on (the caller keeps it). */
    public void setAmbient(com.limelight.binding.video.AmbientSettings settings) {
        prefConfig.ambient = settings;
        ambientLayer.setSettings(settings);
    }

    /** Changes only the local picture geometry, without restarting the console stream or its decoder. */
    public void setConsoleVideoScaleMode(PreferenceConfiguration.ScaleMode mode) {
        if (!isConsole()) return;
        prefConfig.videoScaleMode = mode;
        streamContainer.setDesiredAspectRatio(mode == PreferenceConfiguration.ScaleMode.STRETCH
                ? 0 : (double) displayWidth / displayHeight);
        streamContainer.setFillDisplay(mode == PreferenceConfiguration.ScaleMode.FILL);
        consoleSettings().edit()
                .putString("list_video_scale_mode", mode.name().toLowerCase(Locale.ROOT)).apply();
    }

    /** The keyboard input: key routing, modifiers and the special-key combinations sent by the menus. */
    public StreamKeyHandler getKeyHandler() {
        return keyHandler;
    }

    /** The pointer input: mouse, stylus, touchpad and touchscreen, the touch sensitivity and the pan and zoom mode. */
    public StreamPointerHandler getPointerHandler() {
        return pointerHandler;
    }

    /** The touchscreen's mouse mode, which the stream menu reads and switches. */
    public MouseModeController getMouseModeController() {
        return mouseModeController;
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // Android has native keyboard capture support starting in API 36.1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
            windowLayoutParams.setKeyboardCaptureEnabled(enabled);
            getWindow().setAttributes(windowLayoutParams);
        }
        else {
            // This uses custom APIs present on some Samsung devices to allow capture of
            // meta key events while streaming.
            try {
                Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
                Method getInstanceMethod = semWindowManager.getMethod("getInstance");
                Object manager = getInstanceMethod.invoke(null);

                if (manager != null) {
                    Class<?>[] parameterTypes = new Class<?>[2];
                    parameterTypes[0] = ComponentName.class;
                    parameterTypes[1] = boolean.class;
                    Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                    requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);
                }
                else {
                    LimeLog.warning("SemWindowManager.getInstance() returned null");
                }
            } catch (ClassNotFoundException ignored) {
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        windowController.onUserLeaveHint();
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        windowController.onPictureInPictureRequested();
        return true;
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        UnbufferedInput.request(streamContainer, findViewById(R.id.backgroundTouchView));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (onExternalDisplay) {
            LimeLog.info("External display focus: window=stream, display="
                    + getIntent().getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY)
                    + ", focused=" + hasFocus);
        }

        if (hasFocus) {
            // We can't guarantee the state of modifiers keys which may have
            // lifted while focus was not on us. Clear the modifier state.
            keyHandler.clearModifierState();
        }
        else {
            // Keys lifted from now on never reach us: release what is down on the host
            keyHandler.releaseHeldKeys();
            if (controllerHandler != null) controllerHandler.releaseHeld();
        }

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);
    }

    public boolean isOnExternalDisplay() {
        return onExternalDisplay;
    }

    // The highest refresh rate the system is expected to grant this app right now
    private float refreshRateCeiling(Display display) {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean powerSaveMode = powerManager != null && powerManager.isPowerSaveMode();
        // From critical on, Android holds the display at its low refresh rate
        boolean thermalThrottling = powerManager != null &&
                powerManager.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_CRITICAL;
        float peakSetting = 0;
        float minSetting = 0;
        try {
            // Settings.System.PEAK_REFRESH_RATE and MIN_REFRESH_RATE: hidden constants, readable values. Unset
            // on devices that do not use them; a vendor may also refuse to let an app read them.
            peakSetting = Settings.System.getFloat(getContentResolver(), "peak_refresh_rate", 0);
            minSetting = Settings.System.getFloat(getContentResolver(), "min_refresh_rate", 0);
        } catch (RuntimeException e) {
            LimeLog.info("Refresh rate settings are not readable: " + e);
        }
        return StreamDisplayPlanner.refreshRateCeiling(powerSaveMode, thermalThrottling, display.getRefreshRate(),
                peakSetting, minSetting);
    }

    // Applies the display plan: the display mode, the stream container's aspect ratio and the frame pacing.
    private StreamDisplayPlanner.Plan prepareDisplayForRendering(Display currentDisplay) {
        List<StreamDisplayPlanner.Mode> supportedModes = StreamDisplayPlanner.Mode.of(currentDisplay.getSupportedModes());
        float refreshRateCeiling = refreshRateCeiling(currentDisplay);
        // Variable refresh rate: Surface.setFrameRate() needs Android 11, so the setting is inert below it
        DisplayVrr.Result vrrReport = DisplayVrr.detect(currentDisplay, Build.VERSION.SDK_INT);
        boolean vrrActive = Build.VERSION.SDK_INT >= VrrMode.MIN_SDK &&
                VrrMode.resolve(prefConfig.vrrSetting, vrrReport.reported);
        StreamDisplayPlanner.Plan plan = StreamDisplayPlanner.plan(new StreamDisplayPlanner.Input()
                .display(StreamDisplayPlanner.Mode.of(currentDisplay.getMode()), supportedModes, currentDisplay.getRefreshRate())
                .stream(prefConfig.width, prefConfig.height, prefConfig.fps)
                .video(displayWidth, displayHeight, prefConfig.videoScaleMode)
                .pacing(prefConfig.framePacing, prefConfig.reduceRefreshRate, prefConfig.framePacingWarpFactor)
                .enforceDisplayMode(prefConfig.enforceDisplayMode)
                .sdkInt(Build.VERSION.SDK_INT)
                .television(getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                        getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK))
                .externalDisplay(isOnExternalDisplay())
                .refreshRateCeiling(refreshRateCeiling)
                .vrr(vrrActive));

        LimeLog.info("Current display mode: "+plan.currentMode);
        for (StreamDisplayPlanner.Mode candidate : supportedModes) {
            LimeLog.info("Examining display mode: "+candidate);
        }
        LimeLog.info("Best display mode: "+plan.bestMode);

        switch (plan.modeSwitch) {
            case PREFERRED_MODE_ID:
                // Apply the display mode change
                WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
                windowLayoutParams.preferredDisplayModeId = plan.bestMode.id;
                getWindow().setAttributes(windowLayoutParams);
                break;
            case SET_FRAME_RATE:
                LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                break;
            case NONE:
                LimeLog.info("Current display mode is already the best display mode");
                break;
        }

        if (plan.applyAspectRatio) {
            // Set the surface to scale based on the aspect ratio of the stream
            streamContainer.setDesiredAspectRatio(plan.aspectRatio);
            streamContainer.setFillDisplay(plan.fillDisplay);
            LimeLog.info("surfaceChanged-->"+plan.aspectRatio);
            LimeLog.info("scaleMode-->"+prefConfig.videoScaleMode);
        }

        // Set the frame rate that will get passed into setFrameRate() later
        surfaceFrameRate = plan.surfaceFrameRate;
        decoderRenderer.setVrrActive(plan.vrr);
        decoderRenderer.setPlannedSurfaceRate(plan.surfaceFrameRate);
        LimeLog.info("VRR: setting=" + prefConfig.vrrSetting + ", reported=" + vrrReport.reported +
                ", active=" + plan.vrr + ", surface frame rate=" + plan.surfaceFrameRate +
                ", planning rate=" + plan.displayRefreshRate);

        LimeLog.info("Display refresh rate: "+plan.displayRefreshRate+" (running "+currentDisplay.getRefreshRate()+
                ", ceiling "+refreshRateCeiling+")");

        prefConfig.framePacing = plan.framePacing;
        switch (plan.pacingChange) {
            case DROP_FRAMES_ABOVE_REFRESH_RATE:
                LimeLog.info("Using drop mode for FPS > Hz");
                break;
            case BOGUS_REFRESH_RATE:
                LimeLog.info("Bogus refresh rate: " + plan.roundedRefreshRate);
                break;
            case CAPPED_BELOW_REFRESH_RATE:
                LimeLog.info("Adjusting FPS target for screen to " + plan.pacedFrameRate);
                break;
            case NONE:
                break;
        }
        return plan;
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        windowController.onMultiWindowModeChanged(isInMultiWindowMode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (companionHost != null) companionHost.start();
        // Back in front: leaving now (the stream menu, Back) ends the console session again
        if (conn instanceof ConsoleConnection) {
            ((ConsoleConnection) conn).setParkOnStop(false);
            ((ConsoleConnection) conn).setInFront(true);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (com.limelight.shell.StreamSwitch.isOther(getIntent(), intent)) switchTo(intent);
    }

    /** The stream to start once this one is destroyed ([switchTo]). */
    private Intent nextStream;

    /**
     * The player started another game while this stream ran (Picture-in-Picture, an external display): ends this one, as Disconnect
     * does, and starts [next]. The new stream waits for this one's stop (StreamStops).
     */
    public void switchTo(Intent next) {
        DiagLog.i("Stream", "Another stream is started: this one ends");
        playerLeaves(false);
        endedWithResult = true;
        stopConnection();
        finish();
        // The control screen of an external display starts its stream only while none is there
        if (onExternalDisplay) nextStream = next;
        else startActivity(next);
    }

    @Override
    protected void onDestroy() {
        endPlaytime();
        if (ambientLayer != null) ambientLayer.release();
        // No stop thread ran (the connection had already ended): nothing is left to wait for after Quit game
        if (!stopStarted) com.limelight.shell.StreamExit.INSTANCE.quitEnded(this);
        if (companionHost != null) companionHost.stop();
        if (statsPanel != null) statsPanel.close();
        if (externalDisplayListener != null) {
            ((DisplayManager) getSystemService(Context.DISPLAY_SERVICE)).unregisterDisplayListener(externalDisplayListener);
            externalDisplayListener = null;
        }
        if (streamMenu != null) {
            streamMenu.closeForDisplayRemoval();
            streamMenu.flushAutoSave();
            streamMenu.release();
        }
        super.onDestroy();

        // A stream started before this one was destroyed is the instance now: leave it alone
        if (instance == this) {
            instance = null;
            com.limelight.shell.settings.GpuBenchmarkGate.stream(false);
        }
        ActiveKeyboardInput.unregister(this);
        timerHandler.removeCallbacksAndMessages(null);

        if (prefConfig.enableFullExDisplay) closeExternalDisplayControl();

        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
        }

        wifiLocks.release();

        // Save zoom/pan before other cleanup
        if (prefConfig != null && pointerHandler != null) {
            pointerHandler.saveZoomAndPan(isConsole() ? consoleSettings() : androidx.preference.PreferenceManager.getDefaultSharedPreferences(this));
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy();

        if (nextStream != null) getApplicationContext().startActivity(nextStream.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override
    protected void onPause() {
        if (isFinishing()) {
            // Stop any further input device notifications before we lose focus (and pointer capture)
            if (controllerHandler != null) {
                controllerHandler.stop();
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false);
        }

        // Going to the background without the user leaving the stream: a console session is kept for a while (PsSessionPark, #121)
        if (conn instanceof ConsoleConnection) {
            ((ConsoleConnection) conn).setParkOnStop(!isFinishing() && !playerLeaving);
            ((ConsoleConnection) conn).setInFront(false);
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (companionHost != null) companionHost.stop();

        if (touchControls != null) {
            touchControls.end();
        }
        if(keyBoardLayoutController!=null){
            keyBoardLayoutController.hide();
        }

        if (conn != null) {
            endedWithResult = true;
            stopConnection();

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }

        }

        finish();
    }

    private void setInputGrabState(boolean grab) {
        // Grab/ungrab the mouse cursor
        if (grab) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        }
        else {
            inputCaptureProvider.disableCapture();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Delos: the stream menu shortcut, or the open stream menu, on this display
    private boolean streamMenuTakesKey(KeyEvent event) {
        return streamMenu != null && !isOnExternalDisplay() && menuTook(streamMenu.onKey(event));
    }

    /** Tells the open Full keyboard when the stream menu [took] a button: Start held with it is the menu's shortcut, not the keyboard's Close. */
    private boolean menuTook(boolean took) {
        KeyBoardLayoutController fullKeyboard = took ? visibleFullKeyboard() : null;
        if (fullKeyboard != null) {
            fullKeyboard.menuTookKey();
        }
        return took;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return keyHandler.handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        return keyHandler.handleKeyDown(event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return keyHandler.handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        return keyHandler.handleKeyUp(event);
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return keyHandler.handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    // The window the stream's input comes from (this one, or the external display's control) lost or gained focus
    public boolean handleFocusChange(boolean hasFocus) {
        if (!hasFocus) {
            keyHandler.releaseHeldKeys();
        }
        return clipboardSync.handleFocusChange(hasFocus);
    }

    public boolean sendClipboard(boolean force) {
        return clipboardSync.sendClipboard(force);
    }

    public boolean getClipboard(int delay) {
        return clipboardSync.getClipboard(delay);
    }

    @Override
    public void toggleKeyboard() {
        if (isOnExternalDisplay()) {
            ExternalDisplayControlActivity.toggleKeyboard();
        } else {
            LimeLog.info("Toggling keyboard overlay");
            InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            inputManager.toggleSoftInput(0, 0);
        }
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    public boolean handleMotionEvent(View view, MotionEvent event) {
        // Pass through mouse/touch/joystick input if we're not grabbing
        if (!grabbedInput) {
            return false;
        }

        int deviceId = event.getDeviceId();
        if (prefConfig.ignoreSynthEvents && deviceId <= 0) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) {
            return handleControllerMotionEvent(event);
        }
        else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        }

        // Mice, styluses, touchpads and the touchscreen; false for an unknown class
        return pointerHandler.handlePointerEvent(view, event);
    }

    // Gamepad sticks and triggers: the Full keyboard while it is up, otherwise the controller handler
    private boolean handleControllerMotionEvent(MotionEvent event) {
        // Delos: while the Full keyboard is up it owns the controller (see StreamKeyHandler.handleKeyDown())
        KeyBoardLayoutController fullKeyboard = visibleFullKeyboard();
        if (fullKeyboard != null) {
            return fullKeyboard.onControllerMotion(event);
        }
        return controllerHandler.handleMotionEvent(event);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        return handleMotionEvent(view, event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event);
        }

        return handleMotionEvent(view, event);
    }

    @Override
    public void stageStarting(final String stage) {
        DiagLog.i("Stream", "Connection stage: " + stage);
        // The first stage comes from the connecting thread before it contacts the PC: an earlier stream's stop and Quit game
        // must be over first, or a late quit of that stream would quit the game launched now (StreamStops)
        if (!stopsAwaited) {
            stopsAwaited = true;
            if (com.limelight.shell.StreamStops.INSTANCE.getBusy()) {
                DiagLog.i("Stream", "Waiting for the previous stream to stop");
                com.limelight.shell.StreamStops.INSTANCE.awaitIdle(() -> !loaderCancelled && !isFinishing());
            }
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.setMessage(getResources().getString(R.string.conn_starting) + " " + stage);
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
        // Delos: the first stage NvConnection completes is the HTTP launch request (it is reported under the game's name), every later one is native
        if (companionHost != null) companionHost.onLaunchAccepted();
    }

    /**
     * The loader scene is gone (the arrival has handed over to the stream's picture): the companion screen switches from its loader page
     * to the stream tiles, and the statistics overlay appears.
     */
    public void onStreamLoaderGone() {
        if (companionHost != null) companionHost.onLoaderDone();
        if (statsPanel != null) statsPanel.onStreamArrived();
        if (inputOnly && connected && streamMenu != null) streamMenu.showInputOnly();
    }

    /** The PC's Remote Input: this stream takes input only and never has a picture. */
    public boolean isInputOnly() {
        return inputOnly;
    }

    /** The room the on-screen controls take on the stream, in px of its window: what stands between them keeps clear (rule L19). */
    public List<android.graphics.RectF> onScreenControlBounds() {
        List<android.graphics.RectF> bounds = new ArrayList<>();
        if (touchControls != null) touchControls.addBounds(bounds);
        return bounds;
    }

    /** The loader is on screen and can be cancelled (by B, Back or its Cancel pill). */
    public boolean isLoaderCancellable() {
        return loader != null && loader.getCancellable() && !loaderCancelled;
    }

    /**
     * Ends only this client's attempt, in any phase of the loader: the connection is stopped (never the game on the PC:
     * quitOnStop stays false, so the stop thread only calls conn.stop()) and the shell opens without a result.
     */
    public void cancelLoader() {
        if (!isLoaderCancellable() || !loader.requestCancel()) return;
        loaderCancelled = true;
        // The failure callback of the interrupted attempt must not show a result overlay
        endedWithResult = true;
        blockInput();
        if (loader.cancelPlan(connecting, connected).getStopConnection()) stopConnection();
        StreamOutcome.cancelled(this);
    }

    /** The streaming time is over; both ways out of a stream come here. */
    private void endPlaytime() {
        if (playtime != null) playtime.end();
        if (XboxSupportKt.getXBOX_BUILT() && cloudHours != null) cloudHours.end();
    }

    private void stopConnection() {
        if (connecting || connected) {
            DiagLog.i("Stream", "Stream stopped");
            endPlaytime();
            timerHandler.removeCallbacks(playtimeFlush);
            connecting = connected = false;
            windowController.updatePipAutoEnter();

            controllerHandler.stop();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            // A new stream connects only once this stop (and Quit game's retries) is over (StreamStops)
            final com.limelight.shell.StreamStops.Stop stop = com.limelight.shell.StreamStops.INSTANCE.begin();
            stopStarted = true;
            new Thread() {
                public void run() {
                    try {
                        stopAndQuit();
                    } finally {
                        com.limelight.shell.StreamExit.INSTANCE.quitEnded(DelosStreamActivity.this);
                        stop.end();
                    }
                }

                private void stopAndQuit() {
                    // A stop that hangs holds the next stream (StreamStops): the log says so while it hangs
                    com.limelight.shell.StreamStopsKt.slowStopWarning(com.limelight.shell.StreamStopsKt.STOP_WARN_MS,
                            message -> { DiagLog.w("Stream", message); return kotlin.Unit.INSTANCE; },
                            () -> { conn.stop(); return kotlin.Unit.INSTANCE; });
                    if (httpConn != null && quitOnStop) {
                        // Delos: the host is still tearing the stream down for a while and then refuses the quit request
                        // ("Another stream operation is still running", cancel = 0), so it is repeated until it is accepted.
                        // The toasts use the application context: this activity is already gone.
                        final android.content.Context app = getApplicationContext();
                        final String quitName = AppLaunchTitle.known(launch.appName);
                        String failure = null;
                        boolean quit = false;
                        DiagLog.i(com.limelight.diag.QuitLog.TAG, "Quit from the stream menu");
                        // A PC that went to sleep answers none of the tries, and a new stream waits until they are over
                        final long lastTry = SystemClock.elapsedRealtime() + QUIT_TRIES_MS;
                        for (int attempt = 0; attempt < 12 && !quit && SystemClock.elapsedRealtime() < lastTry; attempt++) {
                            try {
                                sleep(attempt == 0 ? 1000 : 1500);
                                quit = httpConn.quitApp(NvHTTP.QUIT_READ_TIMEOUT_STREAM_END);
                                failure = null;
                            } catch (Exception e) {
                                failure = AppLaunchTitle.quitRefusal(e);
                            }
                        }
                        final ToastKind messageKind = quit ? ToastKind.SUCCESS : ToastKind.ERROR;
                        final String message = quit
                                ? AppLaunchTitle.quitSuccess(quitName, app.getString(R.string.applist_quit_success),
                                        app.getString(R.string.stream_quit_success_generic))
                                : (failure != null ? failure
                                        : quitName == null ? app.getString(R.string.applist_quit_fail)
                                        : app.getString(R.string.stream_quit_failed, quitName));
                        new Handler(Looper.getMainLooper()).post(() -> DelosToast.show(app, message, DelosToast.LONG, messageKind));
                    }
                }
            }.start();
        }
    }

    private void showLoweredVideoMode(String text) {
        if (text != null) DelosToast.show(this, text, DelosToast.LONG, ToastKind.WARNING);
    }

    /** The decoder refused this start's video mode: takes the next lower one, or returns false when there is none (DecoderFallback). */
    private boolean stepVideoModeDown() {
        Surface surface = streamContainer.getSurface();
        if (decoderFallback == null || !decoderRenderer.wasDecoderRefused() || surface == null || !surface.isValid()) return false;
        String lowered = decoderFallback.afterRefusal(decoderRenderer.getActiveVideoFormat(), offeredVideoFormats, streamHdr);
        if (lowered == null) return false;
        streamHdr = prefConfig.enableHdr;
        decoderRenderer.chooseDecoders(false, streamHdr);
        offeredVideoFormats = com.limelight.binding.video.DecoderFallback.formats(decoderRenderer, streamHdr);
        runOnUiThread(() -> showLoweredVideoMode(lowered));
        return true;
    }

    // The display keeps the mode it was set to: another switch in the middle of the start would take the surface away
    @Override
    public boolean lowerVideoMode(StreamConfiguration config) {
        if (decoderFallback == null || !decoderFallback.takeRestart() || loaderCancelled || isFinishing()) return false;
        boolean inverted = displayWidth > displayHeight != prefConfig.width > prefConfig.height;
        displayWidth = inverted ? prefConfig.height : prefConfig.width;
        displayHeight = inverted ? prefConfig.width : prefConfig.height;
        // The refused start may have been switched to HDR already
        if (!streamHdr) setHdrMode(false, null);
        if (config != null) config.setVideoMode(displayWidth, displayHeight, prefConfig.fps, offeredVideoFormats);
        return true;
    }

    @Override
    public boolean stageFailed(final String stage, final int portFlags, final int errorCode) {
        // The same start goes on in a lower video mode (lowerVideoMode), so nothing failed for the player
        if (stepVideoModeDown()) return false;

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portTestResult = conn.reportsMoonlightPortFailures()
                ? MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags)
                : MoonBridge.ML_TEST_RESULT_INCONCLUSIVE;

        if (errorCode == 0 && portFlags != 0 && (portTestResult == MoonBridge.ML_TEST_RESULT_INCONCLUSIVE || portTestResult == 0)) {
            spinner.setMessage(getResources().getString(R.string.unlocking_or_starting));
            return true;
        }

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!endedWithResult) {
                    endedWithResult = true;
                    LimeLog.severe(stage + " failed: " + errorCode);

                    // If video initialization failed while the surface is still valid, the decoder is to blame
                    Surface currentSurface = streamContainer.getSurface();
                    boolean decoderFailed = stage.contains("video") && currentSurface != null && currentSurface.isValid();
                    String ports = portFlags != 0 ? MoonBridge.stringifyPortFlags(portFlags, "\n") : null;
                    boolean portsBlocked = portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0;

                    // Delos: the shell shows what happened (docs/GUI.md, "Stream exits")
                    StreamOutcome.failed(DelosStreamActivity.this, StreamResultKind.FAILED_TO_START,
                            conn instanceof ConsoleConnection
                                    ? ((ConsoleConnection) conn).describeFailure(getResources(), stage, errorCode, launch.pcName, decoderFailed)
                                    : StreamResultKt.describeStreamFailure(getResources(), stage, errorCode, ports, portsBlocked, decoderFailed));
                }
            }
        });

        return false;
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = conn.reportsMoonlightPortFailures() ? MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode) : 0;
        final int portTestResult = conn.reportsMoonlightPortFailures()
                ? MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags)
                : MoonBridge.ML_TEST_RESULT_INCONCLUSIVE;

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                controllerHandler.stop();
                timerHandler.removeCallbacksAndMessages(null);

                // Ungrab input
                setInputGrabState(false);

                if (!endedWithResult) {
                    endedWithResult = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    stopConnection();

                    // The player is on his way out: what a console's stream says in that moment is no news
                    if (playerLeaving && isConsole()) return;

                    // Delos: the shell shows what happened (docs/GUI.md, "Stream exits"): an unexpected
                    // termination as the result overlay, the host ending the session normally as a toast.
                    if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                        String ports = portFlags != 0 ? MoonBridge.stringifyPortFlags(portFlags, "\n") : null;
                        boolean portsBlocked = portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0;
                        StreamOutcome.failed(DelosStreamActivity.this, StreamResultKind.CONNECTION_LOST,
                                conn instanceof ConsoleConnection
                                        ? ((ConsoleConnection) conn).describeEnd(getResources(), errorCode)
                                        : StreamResultKt.describeStreamFailure(getResources(), null, errorCode, ports, portsBlocked, false));
                    }
                    else {
                        StreamOutcome.hostClosed(DelosStreamActivity.this);
                    }
                }
            }
        });
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        DiagLog.i("Stream", "Connection quality: " + (connectionStatus == MoonBridge.CONN_STATUS_POOR ? "poor" : "okay"));
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Without a picture there is no bitrate to lower
                if (prefConfig.disableWarnings || inputOnly) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    if (prefConfig.bitrate > 5000) {
                        notificationOverlayView.setText(getResources().getString(isCloud() ? R.string.xbox_cloud_slow_connection : isConsole() ? R.string.slow_connection_console_msg : R.string.slow_connection_msg));
                    }
                    else {
                        notificationOverlayView.setText(getResources().getString(isCloud() ? R.string.xbox_cloud_poor_connection : isConsole() ? R.string.poor_connection_console_msg : R.string.poor_connection_msg));
                    }

                    windowController.requestNotificationOverlayVisibility(View.VISIBLE);
                }
                else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    windowController.requestNotificationOverlayVisibility(View.GONE);
                }

                windowController.applyNotificationOverlayVisibility();
            }
        });
    }

    @Override
    public void connectionStarted() {
        if (!connecting) {
            // The stream was left while it was being set up; NvConnection.stop() ends this connection
            LimeLog.info("Connection started after the stream was left");
            return;
        }
        DiagLog.i("Stream", "Stream started");
        if (decoderFallback != null) {
            decoderFallback.onStarted(decoderRenderer.getActiveVideoFormat(), decoderRenderer.getStreamWidth(), decoderRenderer.getStreamHeight());
        }
        // A failed stream's report offer still pending in the shell is out of date now
        com.limelight.diag.ProblemMonitor.streamStarted();
        if (conn.getServerAppVersion() != null) {
            DiagLog.i("Stream", StreamEncryption.read(conn.getServerAppVersion()).logLine());
        }
        playtime.setConnected(true);
        timerHandler.removeCallbacks(playtimeFlush);
        timerHandler.postDelayed(playtimeFlush, PLAYTIME_FLUSH_MS);
        if (companionHost != null) companionHost.onConnectionStarted();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!connecting) {
                    // Stopped between the callback and this turn of the UI thread
                    return;
                }
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                connected = true;
                connecting = false;
                noFrameLimit.connected();
                // Delos: the stream's first-use hints, once the first picture shows
                if (streamMenu != null && !isOnExternalDisplay() && !inputOnly) streamMenu.streamStarted();
                if (StreamAb.getArmed() && StreamAb.getSeconds() > 0) {
                    timerHandler.postDelayed(abRunOver, StreamAb.getSeconds() * 1000L);
                }
                windowController.updatePipAutoEnter();

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                timerHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(DelosStreamActivity.this);

                // Sync local clipboard to host
                handleFocusChange(true);

                windowController.hideSystemUi(1000);

                if (prefConfig.preventPacketLoss) {
                    timerHandler.postDelayed(backgroundPing, 1000);
                }
            }
        });

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        // Add the launched game to the Android TV channel (PC streams: a console has no game list here)
        if (!isConsole() && launch.appName != null) {
            // The app name may be null if launched from the "Resume Session" PC context menu item
            ComputerDetails computer = new ComputerDetails();
            computer.name = launch.pcName;
            computer.uuid = DelosStreamActivity.this.getIntent().getStringExtra(EXTRA_PC_UUID);
            new ShortcutHelper(this).reportGameLaunched(computer, launch.app);
        }
    }

    @Override
    public void displayMessage(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                DelosToast.show(DelosStreamActivity.this, message, DelosToast.LONG);
            }
        });
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    DelosToast.show(DelosStreamActivity.this, message, DelosToast.LONG, ToastKind.WARNING);
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        if (prefConfig.enableRumble) {
            logRumble(controllerNumber & 0xF, "Rumble on gamepad ", controllerNumber, lowFreqMotor, highFreqMotor);
            controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
        }
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        logRumble(16 + (controllerNumber & 0xF), "Rumble on gamepad triggers ", controllerNumber, leftTrigger, rightTrigger);

        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    // One gate per gamepad and per gamepad's triggers: a rumble's start and end, and a summary every 5 s, reach the diagnostic
    // log; every value goes to logcat in a debug build only (docs/RUMBLE.md, "Rumble diagnostics")
    private final com.limelight.utils.RumbleLogGate[] rumbleLog = new com.limelight.utils.RumbleLogGate[32];

    private void logRumble(int slot, String what, short controllerNumber, short first, short second) {
        long now = SystemClock.uptimeMillis();
        synchronized (rumbleLog) {
            com.limelight.utils.RumbleLogGate gate = rumbleLog[slot];
            if (gate == null) gate = rumbleLog[slot] = new com.limelight.utils.RumbleLogGate();
            boolean own = gate.record(now, Math.max(first & 0xFFFF, second & 0xFFFF));
            String summary = gate.summary(now, own);
            if (summary != null) LimeLog.info(what + controllerNumber + ": " + summary);
            if (own || BuildConfig.DEBUG) {
                String line = String.format((Locale)null, "%s%d: %04x %04x", what, controllerNumber, first, second);
                if (own) LimeLog.info(line);
                else android.util.Log.d("Rumble", line);
            }
        }
    }

    /** Whether the stream is in HDR now (the screenshot tone-maps its PQ picture). */
    private volatile boolean hdrActive;

    /** Whether the stream is in HDR now: no window may blur the picture then ([CompactStatsGlass], the volume dial). */
    public boolean isHdrActive() {
        return hdrActive;
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        if (inputOnly) return;
        hdrActive = enabled;
        surfaceController.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void setAdaptiveTriggers(short controllerNumber, byte eventFlags, byte typeLeft, byte typeRight, byte[] left, byte[] right) {
        controllerHandler.handleSetAdaptiveTriggers(controllerNumber, eventFlags, typeLeft, typeRight, left, right);
    }

    @Override
    public void controllerHaptics(short controllerNumber, byte[] pcm, int frames) {
        controllerHandler.handleControllerHaptics(controllerNumber, pcm, frames);
    }

    @Override
    public boolean consoleHaptics(short controllerNumber, byte[] pcm) {
        return controllerHandler.handleSensaHaptics(controllerNumber, pcm, pcm.length, 6000);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        surfaceController.onSurfaceChanged(width, height);
        if (ambientLayer != null) ambientLayer.setSource(holder.getSurface());

        pointerHandler.onSurfaceChanged();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!isInPictureInPictureMode()) {
                windowController.updatePipAutoEnter();
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceController.onSurfaceCreated(holder, surfaceFrameRate);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (ambientLayer != null) ambientLayer.setSource(null);
        surfaceController.onSurfaceDestroyed();
    }

    @Override
    public boolean isKeyboardInputConnected() {
        return connected;
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        conn.sendMouseMove((short) deltaX, (short) deltaY);
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId)
        {
            case EvdevListener.BUTTON_LEFT:
                buttonIndex = MouseButtonPacket.BUTTON_LEFT;
                break;
            case EvdevListener.BUTTON_MIDDLE:
                buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
                break;
            case EvdevListener.BUTTON_RIGHT:
                buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
                break;
            case EvdevListener.BUTTON_X1:
                buttonIndex = MouseButtonPacket.BUTTON_X1;
                break;
            case EvdevListener.BUTTON_X2:
                buttonIndex = MouseButtonPacket.BUTTON_X2;
                break;
            default:
                LimeLog.warning("Unhandled button: "+buttonId);
                return;
        }

        if (down) {
            conn.sendMouseButtonDown(buttonIndex);
        }
        else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void mouseVScroll(byte amount) {
        conn.sendMouseScroll(amount);
    }

    @Override
    public void mouseHScroll(byte amount) {
        conn.sendMouseHScroll(amount);
    }

    @Override
    public void keyboardEvent(boolean buttonDown, short keyCode) {
        keyHandler.keyboardEvent(buttonDown, keyCode);
    }

    private long statsLastConsoleMs;
    private long statsLastRepaired;

    @Override
    public void onPerfStats(com.limelight.shell.StreamStats stats) {
        if (conn instanceof ConsoleConnection) {
            com.limelight.shell.ConsoleStats console = ((ConsoleConnection) conn).consoleStats();
            long nowMs = SystemClock.elapsedRealtime();
            long repaired = console.getRepairedFrames();
            long elapsed = nowMs - statsLastConsoleMs;
            if (statsLastConsoleMs != 0 && elapsed > 0 && repaired >= statsLastRepaired) {
                stats.setConsoleRepairedPerSecond((repaired - statsLastRepaired) * 1000f / elapsed);
            }
            statsLastConsoleMs = nowMs;
            statsLastRepaired = repaired;
            stats.setConsole(console);
        }
        if (statsPanel != null) {
            statsPanel.update(stats);
        }
        if (companionHost != null) {
            companionHost.onStats(stats);
        }
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if(prefConfig.enablePerfOverlayLite){
                    performanceOverlayLite.setText(text);
                }else{
                    performanceOverlayBig.setText(text);
                }
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        windowController.beginPipSuppression();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        windowController.endPipSuppression();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        return keyHandler.handleKeyEvent(keyEvent);
    }

    @Override
    @SuppressLint("MissingSuperCall") // Delos: consume Back; the superclass would finish the stream.
    public void onBackPressed() {
        // Delos: Back cancels the loader while it shows, else it opens the stream menu
        if (isLoaderCancellable()) {
            cancelLoader();
            return;
        }
        LimeLog.info("System Back: opens the stream menu");
        showGameMenu();
    }

    public void sendExecServerCmd(int cmdId) {
        conn.sendExecServerCmd(cmdId);
    }

    public ArrayList<String> getServerCmds() {
        return launch.serverCommands;
    }

    // Toggle the local mouse cursor
    public void toggleMouseLocalCursor(){
        if (!grabbedInput) {
            inputCaptureProvider.enableCapture();
            grabbedInput = true;
        }
        cursorVisible = !cursorVisible;
        if (cursorVisible) {
            inputCaptureProvider.showCursor();
        } else {
            inputCaptureProvider.hideCursor();
        }
    }

    public boolean isLocalMouseCursorVisible() { return cursorVisible; }

    /** Presses and releases Guide on the host (the stream menu's XBOX button). */
    public void tapGuide() {
        if (controllerHandler != null) controllerHandler.tapGuide();
    }

    /** Why the running rumble preset could not use its technique, or null. */
    public com.limelight.utils.RumbleProblem getRumbleProblem() { return controllerHandler == null ? null : controllerHandler.getRumbleProblem(); }

    public void setControllerRumbleIntensity(int percent) {
        prefConfig.controllerRumbleIntensity = percent;
        if (controllerHandler != null) controllerHandler.refreshRumbleIntensity();
    }

    /** Delos: the statistics panel, which the stream menu keeps in front of its blurred backdrop while it is open; null without the new UI. */
    public com.limelight.shell.StreamStatsPanel getStatsPanel() {
        return statsPanel;
    }

    public void toggleHUD() {
        if (statsPanel != null) {
            // Delos: the stream menu's Overlay goes round full → compact → off
            if (!prefConfig.enablePerfOverlay) {
                prefConfig.enablePerfOverlay = true;
                prefConfig.enablePerfOverlayLite = false;
            } else if (!prefConfig.enablePerfOverlayLite) {
                prefConfig.enablePerfOverlayLite = true;
            } else {
                prefConfig.enablePerfOverlay = false;
            }
            statsPanel.setCompact(prefConfig.enablePerfOverlayLite);
            statsPanel.setEnabled(prefConfig.enablePerfOverlay);
            if (decoderRenderer != null) decoderRenderer.updateLiveStats();
            performanceOverlayView.setVisibility(prefConfig.enablePerfOverlay ? View.VISIBLE : View.GONE);
            // Kept for the next streams: a console stream in its console's settings, which its next stream reads; a PC
            // stream as this game's own value, the profile only without a game (MenuSaveRule)
            if (isConsole()) {
                consoleSettings().edit()
                        .putBoolean("checkbox_enable_perf_overlay", prefConfig.enablePerfOverlay)
                        .putBoolean("checkbox_enable_perf_overlay_lite", prefConfig.enablePerfOverlayLite)
                        .apply();
            } else {
                java.util.Map<String, Object> overlay = new java.util.LinkedHashMap<>();
                overlay.put("checkbox_enable_perf_overlay", prefConfig.enablePerfOverlay);
                overlay.put("checkbox_enable_perf_overlay_lite", prefConfig.enablePerfOverlayLite);
                com.limelight.shell.settings.MenuSaveRule.save(this, overlay);
            }
            return;
        }
        prefConfig.enablePerfOverlay = !prefConfig.enablePerfOverlay;
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
            if (statsPanel != null) {
                // Delos: the statistics panel instead
            } else if(prefConfig.enablePerfOverlayLite){
                performanceOverlayLite.setVisibility(View.VISIBLE);
            }else{
                performanceOverlayBig.setVisibility(View.VISIBLE);
            }
        } else {
            performanceOverlayView.setVisibility(View.GONE);
        }
    }

    public void disconnect() {
        if (prefConfig.smartClipboardSync) {
            getClipboard(-1);
        }
        finish();
    }


    // Delos: every way into the menu opens the Delos stream menu.
    // The buttons chosen in Delos (none by default) and the swipe up are checked before the stream; a tap of Guide/Home or
    // Back is decided in ControllerHandler (issue #102).
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (onExternalDisplay) return handleExternalDisplayKeyEvent(event);
        if (volumeHud != null && volumeHud.handle(event)) return true;
        ControllerGlyphs.INSTANCE.key(event);
        if (cancelLoaderOnKey(event)) {
            return true;
        }
        if (inputBlocked) {
            return true;
        }
        if (streamMenuTakesKey(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }


    /** B, Back and Escape cancel a cancellable loader on release; both edges are consumed so the game never sees them. */
    private boolean cancelLoaderOnKey(KeyEvent event) {
        if (!isLoaderCancellable()) {
            return false;
        }
        LoaderKey key = LoaderKeys.decide(event);
        if (key == LoaderKey.CANCEL) {
            cancelLoader();
        }
        return key != LoaderKey.NONE;
    }

    /** The stream's picture view, null before the stream has one: the stream menu's glass copies it (StreamPictureCopy). */
    public android.view.SurfaceView streamPictureView() {
        return streamContainer == null ? null : streamContainer.getSurfaceView();
    }

    /** Saves the stream picture; [onPicture] gets the copy and the video's place in the window (the capture effect). */
    public void captureScreenshot(java.util.function.BiConsumer<android.graphics.Bitmap, android.graphics.Rect> onPicture,
                                  java.util.function.Consumer<Boolean> onResult) {
        android.view.SurfaceView view = streamContainer == null ? null : streamContainer.getSurfaceView();
        java.util.function.Consumer<android.graphics.Bitmap> picture = bitmap -> {
            int[] at = new int[2];
            view.getLocationInWindow(at);
            onPicture.accept(bitmap, new android.graphics.Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight()));
        };
        // An HDR stream through the upscaler or sharpen stage (a PS5's) shows on that stage's own layer: its frame, not the window
        if (view != null && decoderRenderer != null && decoderRenderer.screenshotFromStage()) {
            com.limelight.utils.StreamScreenshot.captureStage(this, decoderRenderer::readScreenshot, hdrActive, picture, onResult);
            return;
        }
        com.limelight.utils.StreamScreenshot.capture(this, view, hdrActive, picture, onResult);
    }

    /** A recognized menu swipe takes over the gesture from its current Android touch targets. */
    public void cancelStreamTouch(MotionEvent event) {
        int action = event.getAction();
        event.setAction(MotionEvent.ACTION_CANCEL);
        try {
            super.dispatchTouchEvent(event);
        } finally {
            event.setAction(action);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        ControllerGlyphs.INSTANCE.touch(event);
        if (inputBlocked) {
            return true;
        }
        // No swipe-up menu gesture while the loader shows: its view consumes the touches
        boolean loaderShowing = loader != null && loader.getShowing();
        if (!loaderShowing && streamMenu != null && !isOnExternalDisplay() && streamMenu.onTouch(event)) {
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (onExternalDisplay) return handleExternalDisplayMotionEvent(event);
        ControllerGlyphs.INSTANCE.motion(event);
        return inputBlocked || super.dispatchGenericMotionEvent(event);
    }

    // Delos: while the portal back into the new UI plays, the game gets no more input
    private boolean inputBlocked = false;

    public void blockInput() {
        inputBlocked = true;
    }

    // Delos: the player chose to leave; the portal plays before the stream is stopped
    private boolean playerLeaving = false;

    /**
     * [quit]: the game is quit on the PC too, and the choice in the stream menu is the confirmation (no dialog). It counts from now on:
     * the screen going off or Home ends the stream before the portal has played.
     */
    public void playerLeaves(boolean quit) {
        playerLeaving = true;
        if (quit) {
            quitOnStop = true;
            com.limelight.shell.StreamExit.INSTANCE.quitStarted(this);
        }
        blockInput();
    }

    // Delos: the stream menu shows which of its toggles are on
    public PreferenceConfiguration getPrefConfig() {
        return prefConfig;
    }

    public String getLaunchStreamParameters() {
        int format = decoderRenderer != null ? decoderRenderer.getActiveVideoFormat() : 0;
        int width = decoderRenderer != null && decoderRenderer.getStreamWidth() > 0
                ? decoderRenderer.getStreamWidth() : prefConfig.width;
        int height = decoderRenderer != null && decoderRenderer.getStreamHeight() > 0
                ? decoderRenderer.getStreamHeight() : prefConfig.height;
        return StreamLoader.parameters(getResources(), prefConfig, format, width, height);
    }

    public boolean isStreamMenuOpen() {
        return streamMenu != null && streamMenu.isOpen();
    }

    /** Delos: the stream's first picture is on the screen and the loader gone (the stream's first-use hints wait for it). */
    public boolean firstPictureShown() {
        return connected && surfaceController.isLaunchFrameReady() && (loader == null || !loader.getShowing());
    }

    /**
     * The stream menu takes the input: every key and mouse button down on the PC is let go, as when the window loses the focus
     * (their releases would reach the menu, not the PC). Its window takes the focus too, but not on an external display, and a
     * lost focus lets go of keys only. DELOS for Linux StreamInput.menuChanged; Lee's (@waspsoton) GUI/GAMEPLAY input handoff.
     */
    public void releaseHeldInput() {
        keyHandler.releaseHeldKeys();
        pointerHandler.releaseHeldMouseButtons();
        if (controllerHandler != null) controllerHandler.releaseHeld();
    }

    public void showStreamMenu() {
        if (streamMenu != null) streamMenu.show();
    }

    /** One input route for the controller Activity, including keys delivered before the IME. */
    public boolean handleExternalDisplayKeyEvent(KeyEvent event) {
        if (volumeHud != null && volumeHud.handle(event)) return true;
        ControllerGlyphs.INSTANCE.key(event);
        if (cancelLoaderOnKey(event)) return true;
        if (inputBlocked) return true;
        if (streamMenu != null && menuTook(streamMenu.onExternalKey(event))) return true;
        return keyHandler.handleKeyEvent(event);
    }

    /** Keeps raw stick input on the normal streaming path unless the external menu owns it. */
    public boolean handleExternalDisplayMotionEvent(MotionEvent event) {
        ControllerGlyphs.INSTANCE.motion(event);
        if (inputBlocked) return true;
        return (streamMenu != null && streamMenu.onExternalMotion(event)) || onGenericMotionEvent(event);
    }

    @Override
    public void showGameMenu() {
        if (streamMenu != null) {
            streamMenu.show();
        }
    }

    /** What the key means on the controller it comes from (ControllerHandler.button). */
    public int controllerButton(KeyEvent event) {
        return controllerHandler == null ? event.getKeyCode() : controllerHandler.button(event);
    }

    @Override
    public boolean streamMenuKey(KeyEvent event) {
        return !inputBlocked && streamMenu != null && menuTook(streamMenu.onExternalKey(event));
    }

    @Override
    public void takeStreamScreenshot() {
        // Before the first picture there is none to save, and an input-only stream has none at all
        if (inputBlocked || inputOnly || isStreamMenuOpen() || !firstPictureShown() || visibleFullKeyboard() != null) return;
        streamMenu.takeScreenshot();
    }

    @Override
    public boolean isStreamHintOpen() {
        return streamMenu != null && streamMenu.getHintOpen();
    }

    public void hideGameMenu() {
        // Delos
        if (streamMenu != null) {
            streamMenu.hide();
        }
    }

    @Override
    public boolean handleCommitText(CharSequence text) {
        if (!prefConfig.enableCommitText || conn == null) {
            return false;
        }
        commitTextSender.enqueue(text.toString());
        return true;
    }

    @Override
    public boolean handleDeleteSurroundingText(int beforeLength, int afterLength) {
        if (!prefConfig.enableCommitText || conn == null) {
            return false;
        }
        // Send backspace events for deleted preceding characters
        if (beforeLength > 0) {
            commitTextSender.sendBackspaces(keyboardTranslator.translate(KeyEvent.KEYCODE_DEL, 0, -1), beforeLength);
        }
        return true;
    }

}
