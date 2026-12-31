package com.limelight.shell

import com.limelight.shell.platform.ShellKeys
import android.content.Intent
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKinds
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.companion.CompanionHost
import com.limelight.shell.companion.CompanionState
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.LocalIgdbImages
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.LocalBoxArt
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.AppLanguage
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.animateDelosColors
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.systemAccentHue
import com.limelight.shell.ui.rowFirstNavigation
import kotlinx.coroutines.flow.MutableStateFlow
import com.limelight.utils.DelosToast

/**
 * Entry point of the Delos UI (see docs/GUI.md): the launcher activity on phones, TVs and
 * in multi-window, and the target of art:// links and PC shortcuts.
 */
class ShellActivity : ComponentActivity() {
    private lateinit var feedback: Feedback
    private lateinit var appearance: AppearanceStore
    private var volumeHud: VolumeHud? = null
    private lateinit var repo: PcRepository
    private lateinit var boxArt: BoxArtCache
    private lateinit var artwork: ArtworkStore
    private lateinit var metadata: GameMetadataStore
    private lateinit var igdbImages: IgdbImageCache
    private lateinit var profiles: ProfileStore
    private val keys = GlobalKeys()
    /** The shell, for the input hooks that must see an event before anything consumes it (null until created). */
    private var shellState: ShellState? = null

    /** The second panel of a dual-screen device (docs/DUAL_SCREEN.md): shown from `onResume` to `onStop` while a companion display exists. */
    private var companion: CompanionHost? = null
    private var placement: ShellPlacement? = null
    private var inputBoost: com.limelight.shell.ui.InputBoost? = null
    private var shellFrames: com.limelight.shell.ui.ShellFrames? = null

    /** This instance ends at once (the shell moved to the main panel, or runs already): nothing in `onCreate` after its first lines was set up. */
    private var leaving = false

    /** The Language row's preference (the current profile's). The app locale is the truth; the row mirrors it ([AppLanguage]). */
    private var languageSettings: SharedPreferences? = null
    private val languageListener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { prefs, key ->
        AppLanguage.onPreferenceChanged(this, prefs, key)
    }

    /** A link or shortcut the shell still has to handle (from the intent that started or reached it). */
    private val links = MutableStateFlow<ShellLink?>(null)

    /** The result of a stream that ended on its own, which the shell still has to show (once). */
    private val results = MutableStateFlow<StreamResult?>(null)

    /** The game controllers present while the shell is in front, so a removed one (no longer readable) is known as one. */
    private val pads = mutableSetOf<Int>()
    private val padListener = object : android.hardware.input.InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) {
            if (isPad(id) && pads.add(id)) feedback.play(com.limelight.shell.ui.Cue.PAD_CONNECT)
        }
        override fun onInputDeviceRemoved(id: Int) {
            if (pads.remove(id)) feedback.play(com.limelight.shell.ui.Cue.PAD_DISCONNECT)
        }
        override fun onInputDeviceChanged(id: Int) = Unit
    }

    /** A real game controller: its gamepad part only (a DualSense also brings a touchpad and motion sensors), not a virtual one. */
    private fun isPad(id: Int): Boolean {
        val device = android.view.InputDevice.getDevice(id) ?: return false
        return !device.isVirtual && device.supportsSource(android.view.InputDevice.SOURCE_GAMEPAD)
    }

    private fun watchPads(on: Boolean) {
        val input = getSystemService(android.hardware.input.InputManager::class.java) ?: return
        if (on) {
            // Controllers that came or went while the shell was away (in a stream) are taken as they are now, silently
            pads.clear()
            android.view.InputDevice.getDeviceIds().filterTo(pads, ::isPad)
            input.registerInputDeviceListener(padListener, null)
        } else {
            input.unregisterInputDeviceListener(padListener)
        }
    }

    // Android 10-12: puts the saved app language on this activity's resources (a no-op on Android 13+, where the system does it)
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // DELOS runs already: Android put a second copy over it, or over its stream. What was open comes back instead
        if (savedInstanceState == null && overDelos() && bringsNothing(this, intent)) {
            leaving = true
            finish()
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            return
        }
        // Debug builds: the A/B measurement's extras (StreamAb), also on an art://launch link
        if (savedInstanceState == null) com.limelight.binding.video.StreamAb.configure(intent)
        if (savedInstanceState == null) com.limelight.binding.video.TideMotionSwitch.configure(intent)
        // Debug builds only: `--ez preview_tv true` shows the light look of a TV on any device or emulator (docs/gui/PERFORMANCE.md)
        if (com.limelight.BuildConfig.DEBUG) com.limelight.shell.ui.TvLook.preview = intent.getBooleanExtra("preview_tv", false)
        com.limelight.shell.ui.TvLook.on = com.limelight.shell.ui.isTvDevice(this)
        // The preview's TV has no dark / light mode either
        if (com.limelight.BuildConfig.DEBUG) com.limelight.shell.platform.SystemTheme.update(this, applicationContext.resources.configuration)
        // After the preview, which makes this device a TV: a remote's keys count on a TV alone
        ControllerGlyphs.start(this)
        placement = ShellPlacement(this)
        if (savedInstanceState == null && placement?.moveOnCreate() == true) {
            leaving = true
            return
        }
        hideSystemBars()
        // No system snapshot of this window (Android 13+): coming back from a stream it would show the last frame from before, the launch
        // tunnel, for a moment
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        feedback = Feedback(this)
        // Everything below reads the current profile's settings
        profiles = ProfileStore(this)
        bindLanguage()
        appearance = AppearanceStore(profiles::settings)
        // Debug builds only: `--es debug_edge_blur OFF|SOFT|STRONG` sets Appearance → Edge blur of the current profile, as its row does,
        // and `--ez debug_edge_blur_cost true` shows the cost line (an adb repro and screenshot without navigating to the rows)
        if (com.limelight.BuildConfig.DEBUG) {
            intent.getStringExtra("debug_edge_blur")?.let { name ->
                com.limelight.shell.settings.EdgeBlur.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?.let { blur -> appearance.update { it.copy(edgeBlur = blur) } }
            }
            if (intent.getBooleanExtra("debug_edge_blur_cost", false)) com.limelight.shell.ui.EdgeDissolve.costLine = true
        }
        volumeHud = VolumeHud(this, { appearance.appearance.value }, {
            profiles.settings().getBoolean(com.limelight.preferences.PreferenceConfiguration.SOUND_ON_DEVICE_STRING, true)
        })
        repo = PcRepository(this, profiles::settings)
        val settingsAgain = intent.getBooleanExtra(ShellPlacement.EXTRA_RESTORE_SETTINGS, false) && profiles.profiles.value.all.isNotEmpty()
        if (savedInstanceState == null) {
            links.value = ShellLink.from(this, intent)
            results.value = StreamResult.take(intent)
        }
        // A returning player's tutorial (with its intro) is the first screen: opening on Start and moving on showed the animated
        // background before the intro's film (owner, 2026-12-15)
        val returningTutorial = savedInstanceState == null && intent.getStringExtra("preview_screen") == null &&
            com.limelight.shell.settings.TutorialStart.shouldShow(com.limelight.shell.settings.TutorialStore(this).seen,
                profiles.profiles.value.all.isNotEmpty(), links.value is ShellLink.Launch || results.value != null)
        // A start that has not run this benchmark revision opens on the device benchmark, before the start screen (owner, 2026-12-14)
        val shell = ShellState(when {
            profiles.profiles.value.all.isEmpty() -> Screen.Boot()
            settingsAgain -> Screen.Settings
            deviceBenchmarkDue(this) -> Screen.DeviceBenchmark(back = Screen.Start)
            returningTutorial -> Screen.Tutorial(back = Screen.Start, run = com.limelight.shell.screens.TutorialRun.RETURNING)
            else -> Screen.Start
        })
        shellState = shell
        prepareTextEntry(shell.textEntry)
        if (settingsAgain) shell.settings(com.limelight.shell.side.PlatformSide.PC).tab = SettingsTab.DISPLAY
        DelosToast.register(this, show = { text, durationMs, kind -> shell.showToast(text, durationMs = durationMs, kind = kind) })
        shell.onToast = { kind ->
            feedback.play(when (kind) {
                com.limelight.utils.ToastKind.SUCCESS -> com.limelight.shell.ui.Cue.TOAST_SUCCESS
                com.limelight.utils.ToastKind.WARNING -> com.limelight.shell.ui.Cue.TOAST_WARNING
                com.limelight.utils.ToastKind.ERROR -> com.limelight.shell.ui.Cue.ERROR
                com.limelight.utils.ToastKind.INFO, com.limelight.utils.ToastKind.ACTION -> com.limelight.shell.ui.Cue.TOAST_INFO
            })
        }
        metadata = GameMetadataStore(this, profiles::settings)
        igdbImages = IgdbImageCache(this)
        val startup = StartupStore(profiles::settings)
        profiles.onSettingsChanged {
            appearance.reload()
            bindLanguage()
            startup.reload()
            metadata.reloadFilters()
            repo.profileChanged()
        }
        lifecycle.addObserver(repo)
        repo.bind()
        boxArt = BoxArtCache(this) { repo.binder?.uniqueId }
        artwork = ArtworkStore(this)
        if (com.limelight.BuildConfig.DEBUG && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            com.limelight.shell.ui.BackgroundShaders.verify()
        }
        val launcher = GameLauncher(this, repo)
        val setup = PcSetup(this, repo, profiles)
        // Debug builds only: the stream menu, the Full keyboard, a toast or a screen with fake state instead of the shell (docs/GUI.md, "Stream menu preview", "Full keyboard", "Toasts", "Screen shapes")
        val preview = StreamMenuPreview.from(intent) ?: FullKeyboardPreview.from(intent) ?: ToastPreview.from(intent, shell) ?: SettingsTabsPreview.from(intent) ?: SettingsListPreview.from(intent) ?: GameSettingsPreview.from(intent) ?: TopMenuPreview.from(intent) ?: ContextMenuPreview.from(intent) ?: CompanionPreview.from(intent) ?: ScreenPreviews.from(intent, shell)
        if (com.limelight.shell.xbox.XBOX_BUILT && preview == null) com.limelight.xbox.XboxLeftSessions.endAtStart(com.limelight.xbox.XboxService.get(this))
        // Debug builds only: draws all of it in a box of another panel's size and density (Debug info menu, or `preview_shape`)
        val simulator = ShapeSimulator.from(this, intent)
        // Debug builds only: `--ef preview_bar_zoom <f>` tries another zoom of the status and hint bars for this launch (BarZoom)
        if (com.limelight.BuildConfig.DEBUG) intent.getFloatExtra("preview_bar_zoom", 0f).takeIf { it in .8f..1.6f }?.let { com.limelight.shell.ui.BarZoom.factor = it }
        setContent {
            com.limelight.shell.ui.QuietAccessibility()
            val screen: @Composable () -> Unit = {
                if (preview != null) ShellTheme(appearance, feedback) {
                    // Debug builds only: `preview_interface_size` and `preview_locale` draw the preview at another interface size and language
                    ScreenPreviews.Variant(intent) {
                        preview()
                        com.limelight.shell.ui.ToastHost(shell.toast, shell::hideToast, shell::runToastAction, shell.toastPress)
                    }
                }
                else ShellRoot(appearance, feedback, keys, repo, boxArt, artwork, metadata, igdbImages, launcher, profiles, startup, setup, links, results, shell)
            }
            if (simulator != null) simulator.Host(shell, appearance.appearance, screen) else screen()
        }
        feedback.view = window.decorView
        // After the first frame, when the render thread exists: higher clocks for the frames a key press causes (docs/gui/PERFORMANCE.md)
        window.decorView.post {
            inputBoost = com.limelight.shell.ui.InputBoost.attach(this)
            if (tv && !isDestroyed) shellFrames = com.limelight.shell.ui.ShellFrames.attach(this)
            // Compose paints the whole window from here on: the window's own background would be one more full-screen pass under
            // every frame. It stays until the first frame, so the start never flashes (docs/gui/PERFORMANCE.md)
            window.setBackgroundDrawable(null)
        }
        val fakeCompanion = CompanionPreview.fakeState(intent) // debug builds only: made-up state for the real second display
        // The window follows the appearance of the screen it shows (a screen preview runs its own: debug builds only)
        companion = CompanionHost(this, { CompanionPreview.liveAppearance ?: appearance.appearance }) {
            // A screen preview (debug builds) runs its own shell state: the window shows what that one publishes
            fakeCompanion ?: (CompanionPreview.liveShell ?: shell).companionState()
        }
    }

    /** Whether this shell lies over another screen of DELOS; an app that starts DELOS inside its own task has its own screens under it. */
    private fun overDelos(): Boolean = !isTaskRoot && getSystemService(android.app.ActivityManager::class.java).appTasks.any {
        it.taskInfo?.run { taskId == this@ShellActivity.taskId && baseActivity?.packageName == packageName } == true
    }

    // Diagnostics (owner, 2026-11-27: after a stream on a TV the library came back laid out wrongly): what changed and where
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // A shell coming back hears of the system's mode here before its first frame; the application may only hear of it later
        com.limelight.shell.platform.SystemTheme.update(this, newConfig)
        com.limelight.diag.DiagLog.i("Shell", "Configuration changed: display ${com.limelight.display.DualScreen.displayIdOf(this)}, " + // l10n-ignore
            "${newConfig.screenWidthDp}x${newConfig.screenHeightDp} dp, ${newConfig.densityDpi} dpi, colorMode 0x" + // l10n-ignore
            Integer.toHexString(newConfig.colorMode))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.limelight.binding.video.StreamAb.configure(intent)
        com.limelight.binding.video.TideMotionSwitch.configure(intent)
        ShellLink.from(this, intent)?.let { links.value = it }
        StreamResult.take(intent)?.let { results.value = it }
    }

    // Activity's public key dispatcher must still run after the shell's global controller keys. Every event first tells the input kind
    // what was used (ControllerGlyphs: the hints follow the last input); a hardware keyboard's keys then act as the pad's buttons
    // (GlobalKeys.keyboardButton), except while a button is being recorded. On an Android TV a remote's keys act as pad buttons too
    // (GlobalKeys.remoteButton) and holding its OK key is X (RemoteHold); on every other device those keys pass through untouched
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(rawEvent: KeyEvent): Boolean {
        val event = if (InputKinds.fromPad(rawEvent.source)) padKey(rawEvent) else rawEvent
        if (event.action == KeyEvent.ACTION_DOWN) inputBoost?.onInput()
        if (volumeHud?.handle(event) == true) return true
        ControllerGlyphs.key(event)
        // Any key shows the fullscreen viewer's overlay again, before a global shortcut may consume it
        shellState?.overviewViewerInput?.invoke()
        // Recording a button wants the raw key; the tutorial wants the keys as the shell sees them (a remote's keys as pad buttons)
        if (keys.capture != null && !keys.captureMapped) return keys.dispatch(event) || super.dispatchKeyEvent(event)
        if (typeInField(event)) return true
        if (event.keyCode == ShellKeys.KEYCODE_DPAD_CENTER && tvRemote(event)) {
            when (remoteHold.step(event.action, event.repeatCount)) {
                RemoteHold.Step.FIRE -> {
                    // GlobalKeys acts on a button's release, so the release alone is the whole press of X
                    keys.dispatch(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_UP, ShellKeys.KEYCODE_BUTTON_X, 0, 0, event.deviceId, event.scanCode, event.flags, event.source))
                    return true
                }
                RemoteHold.Step.CONSUME -> return true
                RemoteHold.Step.PASS -> Unit
            }
        }
        val shellEvent = when {
            InputKinds.fromPad(event.source) -> event
            InputKinds.isKeyboard(event.device) -> keyboardAsPad(event)
            tvRemote(event) -> remoteAsPad(event)
            else -> event
        }
        // Holding A on a settings row is its Options, which the row's help names (RemoteHold: the release then does nothing more)
        if (shellEvent.keyCode == ShellKeys.KEYCODE_BUTTON_A || shellEvent.keyCode == ShellKeys.KEYCODE_ENTER) when (
            if (shellState?.holdsRow != true && !rowHold.on) RemoteHold.Step.PASS else rowHold.step(shellEvent.action, shellEvent.repeatCount)) {
            RemoteHold.Step.FIRE -> {
                keys.dispatch(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_UP, ShellKeys.KEYCODE_BUTTON_START, 0, 0, event.deviceId, event.scanCode, event.flags, event.source))
                return true
            }
            RemoteHold.Step.CONSUME -> return true
            RemoteHold.Step.PASS -> Unit
        }
        // A held direction steps at one steady pace; the cursor of a text field keeps the system's
        val typing = shellEvent.repeatCount > 0 && currentFocus?.onCheckIsTextEditor() == true
        if (!typing && holdPace.drops(shellEvent.keyCode, shellEvent.action, shellEvent.repeatCount, shellEvent.eventTime)) return true
        return keys.dispatch(shellEvent) || super.dispatchKeyEvent(shellEvent)
    }

    /** Gives the shell's text fields the DELOS keyboard: this activity routes the keys to it. */
    internal fun prepareTextEntry(entry: com.limelight.shell.keyboard.TextEntry) {
        entry.available = true
        entry.systemKeyboard = { profiles.settings().getBoolean(com.limelight.preferences.PreferenceConfiguration.SYSTEM_TEXT_KEYBOARD, false) }
        entry.clipboard = { getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() }
    }

    /** The keyboard that is typed on now (a screen preview of a debug build runs its own shell). */
    private fun openTextEntry() = (CompanionPreview.liveShell ?: shellState)?.textEntry?.takeIf { it.isOpen }

    /**
     * The DELOS keyboard is open over a text field: a pad's or a remote's keys are its keys. A hardware keyboard types into the field under
     * it by itself (that field keeps the focus); its Enter finishes and its Escape closes.
     */
    @SuppressLint("RestrictedApi")
    private fun typeInField(event: KeyEvent): Boolean {
        val entry = openTextEntry() ?: return false
        if (!InputKinds.fromPad(event.source) && InputKinds.isKeyboard(event.device)) {
            when (event.keyCode) {
                ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_NUMPAD_ENTER -> if (event.action == KeyEvent.ACTION_UP) entry.finish()
                ShellKeys.KEYCODE_ESCAPE -> if (event.action == KeyEvent.ACTION_UP) entry.cancel()
                else -> super.dispatchKeyEvent(event)
            }
            return true
        }
        val key = if (tvRemote(event)) remoteAsPad(event) else event
        return entry.state.onKey(key.keyCode, key.action == KeyEvent.ACTION_DOWN, key.repeatCount, key.isCanceled, android.os.SystemClock.uptimeMillis())
    }

    /** The sticks, the hat and the triggers of a pad while the DELOS keyboard is open. */
    private fun moveInField(event: MotionEvent): Boolean {
        val entry = openTextEntry() ?: return false
        if (!event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) || event.action != MotionEvent.ACTION_MOVE) return false
        return entry.state.onMotion(
            event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y),
            maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)), android.os.SystemClock.uptimeMillis(),
        )
    }

    private val holdPace = com.limelight.shell.ui.HoldPace()
    private val tv by lazy { isTvDevice(this) }
    private val remoteHold = RemoteHold()
    private val rowHold = RemoteHold()

    /** A key of a TV remote on an Android TV ([InputKinds.isTvRemote]): the only keys the remote map and the OK hold apply to. */
    private fun tvRemote(event: KeyEvent): Boolean = tv && InputKinds.isTvRemote(event.device)

    private val shieldTv = com.limelight.binding.input.ControllerHandler.isShieldTv(android.os.Build.MODEL)
    private val loggedPadKeys = HashSet<Long>()

    /**
     * Every pad key goes to the diagnostic log once per pad, key and scan code, with the pad's ids, so a shared log tells which
     * code each button sends (issue #153: an 8BitDo pad's View button did nothing on an NVIDIA Shield, and a log with only the keys the
     * shell has no use for showed nothing when the button sends one it knows, such as Back). The scan code counts because two buttons
     * can send one key: B's fallback is Back too, and hid the View button's.
     */
    private fun logPadKey(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        if (!loggedPadKeys.add(event.deviceId.toLong() shl 32 or (event.scanCode.toLong() and 0xffff shl 16) or event.keyCode.toLong())) return
        val device = event.device
        com.limelight.diag.DiagLog.i("Shell", "Pad key ${KeyEvent.keyCodeToString(event.keyCode)} scan ${event.scanCode} from " + // l10n-ignore
            "${device?.name} (${device?.vendorId?.let { "%04x".format(it) }}:${device?.productId?.let { "%04x".format(it) }})") // l10n-ignore
    }

    /** A pad's key as the button it is ([GlobalKeys.padButton]), also while a button is recorded; the log keeps what the pad sent. */
    private fun padKey(event: KeyEvent): KeyEvent {
        logPadKey(event)
        val button = GlobalKeys.padButton(event.keyCode, event.scanCode, shieldTv) ?: return event
        return KeyEvent(event.downTime, event.eventTime, event.action, button, event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source)
    }

    /** A TV remote's key as the pad button it stands for ([GlobalKeys.remoteButton]); any other key as it is. */
    private fun remoteAsPad(event: KeyEvent): KeyEvent {
        val button = GlobalKeys.remoteButton(event.keyCode) ?: return event
        return KeyEvent(event.downTime, event.eventTime, event.action, button, event.repeatCount, 0, event.deviceId, event.scanCode, event.flags, event.source)
    }

    /** A hardware keyboard's key as the pad button it stands for ([GlobalKeys.keyboardButton]); any other event as it is. */
    private fun keyboardAsPad(event: KeyEvent): KeyEvent {
        if (InputKinds.fromPad(event.source) || !InputKinds.isKeyboard(event.device)) return event
        // In the filter, Return applies (FilterChip's own Return handler) where A toggles a chip: it must reach Compose as Return
        if (shellState?.layer == Layer.Filters && (event.keyCode == ShellKeys.KEYCODE_ENTER || event.keyCode == ShellKeys.KEYCODE_NUMPAD_ENTER)) return event
        val typing = currentFocus?.onCheckIsTextEditor() == true
        val modified = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
        val button = GlobalKeys.keyboardButton(event.keyCode, typing, modified) ?: return event
        return KeyEvent(event.downTime, event.eventTime, event.action, button, event.repeatCount, 0, event.deviceId, event.scanCode, event.flags, event.source)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        com.limelight.shell.ui.EffectPace.shared.input(event.eventTime)
        ControllerGlyphs.touch(event)
        shellState?.overviewViewerInput?.invoke()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        ControllerGlyphs.motion(event)
        shellState?.overviewViewerInput?.invoke()
        if (moveInField(event)) return true
        if (event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) keys.triggers(event.deviceId,
            maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
            maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)))
        return super.dispatchGenericMotionEvent(event)
    }

    /** Follows the current profile's settings for the Language row: it shows the app language, and choosing there sets it. */
    private fun bindLanguage() {
        languageSettings?.unregisterOnSharedPreferenceChangeListener(languageListener)
        val settings = profiles.settings()
        languageSettings = settings
        AppLanguage.mirror(this, settings)
        settings.registerOnSharedPreferenceChangeListener(languageListener)
    }

    override fun onDestroy() {
        shellFrames?.close()
        companion?.stop()
        if (leaving) {
            super.onDestroy()
            return
        }
        languageSettings?.unregisterOnSharedPreferenceChangeListener(languageListener)
        profiles.streamProfiles.close()
        repo.unbind()
        feedback.release()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (leaving) return
        com.limelight.binding.audio.VolumeController.get(this).keepSoundOnDevice(
            profiles.settings().getBoolean(com.limelight.preferences.PreferenceConfiguration.SOUND_ON_DEVICE_STRING, true))
        feedback.reroute()
        feedback.keepTracks(true)
        feedback.holdOutput(true)
        feedback.watchKishi(true)
        watchPads(true)
        languageSettings?.let { AppLanguage.mirror(this, it) }
        profiles.streamProfiles.resume()
        placement?.start()
        companion?.start()
        resumeParkedConsole()
    }

    /**
     * Coming back to DELOS after leaving a PlayStation stream for another app (the home screen, the screen off): the session was kept
     * (PsSessionPark), so its stream opens again at once. A stream the user left himself is never parked, so nothing opens then. Only
     * with the screen on and unlocked, once per park: the shell also resumes while the screen is off, and the keyguard's dismissal
     * brings the window focus (onWindowFocusChanged) rather than another resume.
     */
    private fun resumeParkedConsole() {
        val interactive = getSystemService(android.os.PowerManager::class.java)?.isInteractive == true
        val locked = getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
        val id = com.limelight.ps.PsConnection.resumableConsole(interactive, locked) ?: return
        val console = com.limelight.shell.ps.PsConsoleStore.get(this).consoles.value.firstOrNull { it.id == id } ?: return
        com.limelight.shell.ps.startPsStream(this, console.id, console.name, null, resumed = true)
    }

    override fun onStop() {
        shellFrames?.log()
        if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.XboxCloudPictures.release()
        placement?.stop()
        companion?.stop()
        if (::feedback.isInitialized) {
            feedback.stopIntro()
            feedback.holdOutput(false)
            feedback.keepTracks(false)
            feedback.watchKishi(false)
            watchPads(false)
        }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) com.limelight.shell.ui.HoldPace.release()
        // The system shows the bars again after the notification shade or a dialog
        if (hasFocus) hideSystemBars()
        if (hasFocus && !leaving) resumeParkedConsole()
    }

    // Delos draws its own status bar; the system bars only appear temporarily after an edge swipe
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

