// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.desktop.input.LinuxInput
import com.limelight.diag.CrashReporter
import com.limelight.diag.DiagLog
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.GlobalKeys
import com.limelight.shell.Layer
import com.limelight.shell.Screen
import com.limelight.shell.ShellLink
import com.limelight.shell.ShellRoot
import com.limelight.shell.ShellState
import com.limelight.shell.StreamResult
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.keyboard.FullKeyboardOverlay
import com.limelight.shell.keyboard.TextKeyboard
import com.limelight.shell.keyboard.TextKeyboardHost
import com.limelight.shell.platform.BackDispatcher
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.LocalShellText
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.OnSharedPreferenceChangeListener
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.AppLanguage
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.InputKinds
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.isTvDevice
import com.limelight.utils.DelosToast
import com.limelight.utils.ToastKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.Locale

/**
 * DELOS for Linux's app and its one window: what DelosApplication.onCreate and ShellActivity do on Android, around the same ShellRoot.
 * Only the platform differs: the XDG folders as the app's [Context], the window's keys and pads ([dispatchKey], fed by
 * input/LinuxKeyInput), and [Context.startActivity], which reaches [startActivity] here: a stream request starts the stream
 * ([LinuxStreams]), the shell's own request (a stream's result) comes back to the shell.
 */
class LinuxShell(dataDir: File, cacheDir: File, private val systemLocale: Locale = Locale.getDefault()) {
    /** The app's [Context]; its texts follow the app language ([AppLanguage]), which Linux keeps in the app's own preferences. */
    private class AppContext(dataDir: File, cacheDir: File, text: ShellText) : Context(dataDir, cacheDir, text) {
        override var resources: ShellText = text
    }

    private val app = AppContext(dataDir, cacheDir, ShellText("en"))
    val context: Context get() = app

    /** The window's texts: a new language composes the shell again with them (Android recreates the activity). */
    private var text by mutableStateOf(app.resources)

    val feedback: Feedback
    val keys = GlobalKeys()
    val back = BackDispatcher()
    val profiles: ProfileStore
    private val appearance: AppearanceStore
    private val repo: PcRepository
    val shell: ShellState
    private val metadata: GameMetadataStore
    private val igdbImages: IgdbImageCache
    private val startup: StartupStore
    private val boxArt: BoxArtCache
    private val artwork: ArtworkStore
    private val launcher: GameLauncher
    private val setup: PcSetup
    private val links = MutableStateFlow<ShellLink?>(null)
    private val results = MutableStateFlow<StreamResult?>(null)

    /** Streams the shell starts; the host sets [LinuxStreams.window] once the window exists. */
    val streams = LinuxStreams(app)

    /** The Delos keyboard of the shell's text fields: a desktop has no system on-screen keyboard (Controls.kt opens Android's). */
    val textKeyboard = TextKeyboard()

    /** Brings the window to the front (the shell's own request, a stream's result). */
    var toFront: () -> Unit = {}

    /** The Language row's preference (the current profile's); the app language is the truth, the row mirrors it ([AppLanguage]). */
    private var languageSettings: SharedPreferences? = null
    private val languageListener = OnSharedPreferenceChangeListener { prefs, key -> AppLanguage.onPreferenceChanged(app, prefs, key) }

    /** The app language's own preferences: a new choice there gives the window its texts. */
    private val appLanguage = app.getSharedPreferences(APP_LANGUAGE_FILE, Context.MODE_PRIVATE)
    private val appLanguageListener = OnSharedPreferenceChangeListener { _, _ -> applyLanguage() }

    /** The game controllers present, so a removed one (no longer readable) is known as one. */
    private val pads = mutableSetOf<Int>()
    private val padListener: (Int) -> Unit = { id ->
        if (isPad(id)) {
            if (pads.add(id)) feedback.play(Cue.PAD_CONNECT)
        } else if (InputDevice.getDevice(id) == null && pads.remove(id)) {
            feedback.play(Cue.PAD_DISCONNECT)
        }
    }
    private val loggedPadKeys = HashSet<Long>()

    init {
        // DelosApplication.onCreate
        DiagLog.init(app)
        feedback = Feedback()
        CrashReporter.install(app)
        AppLanguage.initApplication(app)
        applyLanguage()
        appLanguage.registerOnSharedPreferenceChangeListener(appLanguageListener)
        if (!ProfilesManager.getInstance().load(app)) {
            DelosToast.show(app, com.limelight.R.string.profile_manager_failed_to_load, DelosToast.LONG, ToastKind.ERROR)
        }
        app.activityStarter = ::startActivity

        // ShellActivity.onCreate; the window's devices are listed first, as Android lists them before the activity starts
        LinuxInput.registerDevices()
        ControllerGlyphs.start(app)
        TvLook.on = isTvDevice(app)
        profiles = ProfileStore(app)
        bindLanguage()
        appearance = AppearanceStore(profiles::settings)
        repo = PcRepository(app, profiles::settings)
        shell = ShellState(if (profiles.profiles.value.all.isEmpty()) Screen.Boot() else Screen.Start)
        DelosToast.register(app, show = { message, durationMs, kind -> shell.showToast(message, durationMs = durationMs, kind = kind) })
        shell.onToast = { kind ->
            feedback.play(when (kind) {
                ToastKind.SUCCESS -> Cue.TOAST_SUCCESS
                ToastKind.WARNING -> Cue.TOAST_WARNING
                ToastKind.ERROR -> Cue.ERROR
                ToastKind.INFO, ToastKind.ACTION -> Cue.TOAST_INFO
            })
        }
        metadata = GameMetadataStore(app, profiles::settings)
        igdbImages = IgdbImageCache(app)
        startup = StartupStore(profiles::settings)
        profiles.onSettingsChanged {
            appearance.reload()
            bindLanguage()
            startup.reload()
            metadata.reloadFilters()
            repo.profileChanged()
        }
        repo.bind()
        boxArt = BoxArtCache(app) { repo.binder?.uniqueId }
        artwork = ArtworkStore(app)
        launcher = GameLauncher(app, repo)
        setup = PcSetup(app, repo, profiles)
    }

    /** What Context.startActivity asks for, routed by the Android activity it names. */
    private fun startActivity(intent: Intent) {
        when (intent.className) {
            STREAM_ACTIVITY -> streams.start(intent)
            SHELL_ACTIVITY -> onNewIntent(intent)
            else -> DiagLog.w("Shell", "DELOS for Linux has no ${intent.className ?: intent.action}") // l10n-ignore
        }
    }

    /** ShellActivity.onNewIntent: a link or a stream's result for the shell, which comes to the front. */
    private fun onNewIntent(intent: Intent) {
        ShellLink.from(app, intent)?.let { links.value = it }
        StreamResult.take(intent)?.let { results.value = it }
        toFront()
    }

    /** The texts of the app language ([AppLanguage.selected]), or of the system's language when it follows the system. */
    private fun applyLanguage() {
        val choice = AppLanguage.selected(app)
        val language = if (choice == AppLanguage.SYSTEM) AppLanguage.effectiveTag(listOf(systemLocale.toLanguageTag())) else choice
        if (language == app.resources.language) return
        app.resources = ShellText(language)
        text = app.resources
    }

    /** Follows the current profile's settings for the Language row: it shows the app language, and choosing there sets it. */
    private fun bindLanguage() {
        languageSettings?.unregisterOnSharedPreferenceChangeListener(languageListener)
        val settings = profiles.settings()
        languageSettings = settings
        AppLanguage.mirror(app, settings)
        settings.registerOnSharedPreferenceChangeListener(languageListener)
    }

    /**
     * ShellActivity.dispatchKeyEvent for a key or pad button of the window: it tells the input kind what was used, a keyboard's keys
     * act as the pad's buttons ([GlobalKeys.keyboardButton]) except while a button is being recorded, and the global buttons
     * ([GlobalKeys]) come first. Returns the event the window's focus gets, or null when the global keys took it. [typing] says a
     * text field has the focus.
     */
    fun dispatchKey(event: KeyEvent, typing: Boolean): KeyEvent? {
        ControllerGlyphs.key(event)
        // The text fields' keyboard owns the pad while it is up, as Android's system keyboard owns its window's keys
        if (InputKinds.fromPad(event.source) && textKeyboard.onControllerKey(event)) return null
        // Any key shows the fullscreen viewer's overlay again, before a global shortcut may consume it
        shell.overviewViewerInput?.invoke()
        // Recording a button wants the raw key; the tutorial wants the keys as the shell sees them
        if (keys.capture != null && !keys.captureMapped) return if (keys.dispatch(event)) null else event
        val shellEvent = when {
            InputKinds.fromPad(event.source) -> event.also(::logUnknownPadKey)
            InputKinds.isKeyboard(InputDevice.getDevice(event.deviceId)) -> keyboardAsPad(event, typing)
            else -> event
        }
        return if (keys.dispatch(shellEvent)) null else shellEvent
    }

    /** A touch, a click or a pointer move reached the window ([touch]: a press, else a move or the wheel). */
    fun pointer(event: MotionEvent, touch: Boolean) {
        if (touch) ControllerGlyphs.touch(event) else ControllerGlyphs.motion(event)
        shell.overviewViewerInput?.invoke()
    }

    /** A pad's stick moved (for the input kind). */
    fun padMotion(event: MotionEvent) {
        ControllerGlyphs.motion(event)
        shell.overviewViewerInput?.invoke()
    }

    /** A hardware keyboard's key as the pad button it stands for ([GlobalKeys.keyboardButton]); any other event as it is. */
    private fun keyboardAsPad(event: KeyEvent, typing: Boolean): KeyEvent {
        // In the filter, Return applies (FilterChip's own Return handler) where A toggles a chip: it must reach Compose as Return
        if (shell.layer == Layer.Filters && (event.keyCode == ShellKeys.KEYCODE_ENTER || event.keyCode == ShellKeys.KEYCODE_NUMPAD_ENTER)) return event
        val modified = event.isCtrlPressed || event.isAltPressed || event.metaState and META_META_ON != 0
        val button = GlobalKeys.keyboardButton(event.keyCode, typing, modified) ?: return event
        return KeyEvent(event.downTime, event.eventTime, event.action, button, event.repeatCount, 0, event.deviceId, event.scanCode, event.flags, event.source)
    }

    /** A pad key the shell has no use for goes to the diagnostic log once per pad and key, with the pad's ids. */
    private fun logUnknownPadKey(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN || event.keyCode in SHELL_PAD_KEYS) return
        if (!loggedPadKeys.add(event.deviceId.toLong() shl 32 or event.keyCode.toLong())) return
        val device = InputDevice.getDevice(event.deviceId)
        DiagLog.i("Shell", "Pad key ${KeyEvent.keyCodeToString(event.keyCode)} scan ${event.scanCode} from " + // l10n-ignore
            "${device?.name} (${device?.vendorId?.let { "%04x".format(it) }}:${device?.productId?.let { "%04x".format(it) }})") // l10n-ignore
    }

    /** A real game controller: its gamepad part, not a virtual one. */
    private fun isPad(id: Int): Boolean {
        val device = InputDevice.getDevice(id) ?: return false
        return !device.isVirtual && device.supportsSource(InputDevice.SOURCE_GAMEPAD)
    }

    /** ShellActivity.onResume: the window shows. */
    private fun onResume() {
        feedback.reroute()
        feedback.holdOutput(true)
        // Controllers that came or went while the window was away (in a stream) are taken as they are now, silently
        pads.clear()
        InputDevice.getDeviceIds().filterTo(pads, ::isPad)
        InputDevice.addListener(padListener)
        languageSettings?.let { AppLanguage.mirror(app, it) }
        profiles.streamProfiles.resume()
    }

    /** ShellActivity.onStop: the window is hidden (minimised, a stream in front). */
    private fun onStop() {
        feedback.stopIntro()
        feedback.holdOutput(false)
        InputDevice.removeListener(padListener)
    }

    /** ShellActivity.onDestroy: the window closes. */
    fun close() {
        appLanguage.unregisterOnSharedPreferenceChangeListener(appLanguageListener)
        languageSettings?.unregisterOnSharedPreferenceChangeListener(languageListener)
        profiles.streamProfiles.close()
        repo.unbind()
        feedback.release()
        DelosToast.unregister(app)
    }

    /**
     * The engine A/B's measured run ([WindowOptions.AbStreamOptions]): the run's app on the paired default PC (the one Home shows),
     * started exactly as the shell starts it (GameLauncher.startIntent: the current profile with that app's own values), streamed for
     * its seconds, then ended with Quit game, as a stream test must end (the stream-test rule): a Desktop left running keeps the PC on
     * its virtual display with the monitor off. The engine writes its `[A/B native]` lines on the way.
     * Returns whether the stream ran.
     */
    internal suspend fun abStream(run: WindowOptions.AbStreamOptions): Boolean {
        val tag = "[A/B ${com.limelight.desktop.streaming.NativeStream.AB_ENGINE}] run:" // l10n-ignore
        val ready = kotlinx.coroutines.withTimeoutOrNull(AB_WAIT_MS) {
            repo.library.first { it is com.limelight.shell.data.Library.Ready && it.pc.online && it.apps.any { app -> app.name == run.app } }
        } as? com.limelight.shell.data.Library.Ready
        val binder = repo.binder
        if (ready == null || binder == null) {
            DiagLog.e("Stream", "$tag no paired online default PC with the app ${run.app}") // l10n-ignore
            return false
        }
        val target = ready.apps.first { it.name == run.app }
        DiagLog.i("Stream", "$tag ${run.app} on ${ready.pc.name} for ${run.seconds} s") // l10n-ignore
        app.startActivity(GameLauncher.startIntent(app, binder, ready.pc.details, target.nvApp).intent)
        val connected = kotlinx.coroutines.withTimeoutOrNull(AB_WAIT_MS) {
            while (com.limelight.shell.StreamSession.instance?.connected != true) kotlinx.coroutines.delay(200)
            true
        } == true
        if (connected) kotlinx.coroutines.delay(run.seconds * 1000L)
        else DiagLog.e("Stream", "$tag the stream did not connect") // l10n-ignore
        when (val stream = com.limelight.shell.StreamSession.instance) {
            null -> Unit
            else -> stream.quitWithoutAsking()
        }
        kotlinx.coroutines.withTimeoutOrNull(AB_WAIT_MS) {
            while (com.limelight.shell.StreamSession.instance != null) kotlinx.coroutines.delay(200)
        }
        // Quit game is asked of the PC after the stream stopped, up to 12 times (NativeStream.quitGame): the app exits once that stop
        // is over (StreamStops), at most AB_QUIT_MS later.
        kotlinx.coroutines.withTimeoutOrNull(AB_QUIT_MS) {
            while (com.limelight.shell.StreamStops.busy) kotlinx.coroutines.delay(200)
        }
        DiagLog.i("Stream", "$tag done") // l10n-ignore
        kotlinx.coroutines.delay(AB_LOG_MS)
        return connected
    }

    /**
     * The shell's own lifecycle (ShellActivity's): the window's, except that an in-process stream in front of it stops it, as Android's
     * stream activity stops the shell's. The shell's lifecycle effects run as there (the launch hands over to the stream, the
     * animated backgrounds and trailers pause, the exit portal's arrival plays on resume), and it is not drawn while it is stopped.
     */
    private val shellLifecycle = ShellLifecycle()

    @Composable
    fun Content() {
        val window = LocalLifecycleOwner.current.lifecycle
        val stream = streams.active
        DisposableEffect(window) {
            val follow = LifecycleEventObserver { _, _ -> shellLifecycle.follow(window.currentState, streams.active != null) }
            window.addObserver(follow)
            onDispose { window.removeObserver(follow) }
        }
        androidx.compose.runtime.SideEffect { shellLifecycle.follow(window.currentState, stream != null) }
        val lifecycle = shellLifecycle.lifecycle
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> onResume()
                    Lifecycle.Event.ON_STOP -> onStop()
                    else -> Unit
                }
            }
            lifecycle.addObserver(repo)
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                lifecycle.removeObserver(repo)
            }
        }
        val shown = text
        // A finger taps, drags, flings and long-presses at Android's thresholds, not Compose for Desktop's
        val viewConfiguration = androidx.compose.ui.platform.LocalViewConfiguration.current
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val touchConfiguration = androidx.compose.runtime.remember(viewConfiguration, density) {
            com.limelight.desktop.input.AndroidTouchConfiguration(viewConfiguration, density)
        }
        key(shown) {
            CompositionLocalProvider(
                LocalContext provides app, LocalActivity provides app, LocalShellText provides shown,
                LocalBackDispatcher provides back, LocalConfiguration provides shown.configuration,
                androidx.compose.ui.platform.LocalViewConfiguration provides touchConfiguration,
            ) {
                TextKeyboardHost(textKeyboard) {
                Box {
                    CompositionLocalProvider(LocalLifecycleOwner provides shellLifecycle) {
                        // Behind a stream the shell keeps its state but is not drawn (Android's stopped activity)
                        Box(Modifier.arrowFocus().drawWithContent { if (streams.active == null) drawContent() }) {
                            ShellRoot(appearance, feedback, keys, repo, boxArt, artwork, metadata, igdbImages, launcher, profiles, startup, setup, links, results, shell)
                        }
                    }
                    // The text fields' keyboard, over the shell at the bottom of the window (ImeAvoidance moves the field above it)
                    if (stream == null) FullKeyboardOverlay(app, textKeyboard.state) { textKeyboard.heightPx = it }
                    if (stream != null) com.limelight.desktop.streaming.StreamScreen(stream)
                }
                }
            }
        }
    }

    companion object {
        const val STREAM_ACTIVITY = "com.limelight.DelosStreamActivity"
        private const val AB_WAIT_MS = 60_000L
        private const val AB_QUIT_MS = 30_000L
        const val AB_LOG_MS = 1_000L
        const val SHELL_ACTIVITY = "com.limelight.shell.ShellActivity"
        private const val APP_LANGUAGE_FILE = "app_language"

        /** Android's KeyEvent.META_META_ON (the platform KeyEvent names only Ctrl, Alt and Shift). */
        const val META_META_ON = 0x10000

        /** The pad keys the shell uses: any other key a pad sends is logged once. */
        private val SHELL_PAD_KEYS = setOf(
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BUTTON_X, ShellKeys.KEYCODE_BUTTON_Y,
            ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1, ShellKeys.KEYCODE_BUTTON_L2, ShellKeys.KEYCODE_BUTTON_R2,
            ShellKeys.KEYCODE_BUTTON_THUMBL, ShellKeys.KEYCODE_BUTTON_THUMBR, ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_SELECT,
            ShellKeys.KEYCODE_BUTTON_MODE, ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT,
            ShellKeys.KEYCODE_DPAD_RIGHT, ShellKeys.KEYCODE_DPAD_CENTER,
        )
    }
}

/**
 * A lifecycle that follows another (the window's) up to a cap: CREATED while a stream is in front (stopped, as an activity behind
 * another), else the window's own state.
 */
internal class ShellLifecycle : androidx.lifecycle.LifecycleOwner {
    private val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry

    /** Takes the state of [window], at most CREATED while [covered]. Never DESTROYED: the window's end is the app's end. */
    fun follow(window: Lifecycle.State, covered: Boolean) {
        val target = if (covered && window.isAtLeast(Lifecycle.State.STARTED)) Lifecycle.State.CREATED else window
        if (target == Lifecycle.State.DESTROYED || target == registry.currentState) return
        registry.currentState = if (target == Lifecycle.State.INITIALIZED) Lifecycle.State.CREATED else target
    }
}
