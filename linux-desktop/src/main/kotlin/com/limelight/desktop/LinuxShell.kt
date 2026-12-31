// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.side.streamSide
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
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
import com.limelight.shell.VolumeHud
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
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
import com.limelight.shell.platform.SystemClock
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
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * DELOS for Linux's app and its one window: what DelosApplication.onCreate and ShellActivity do on Android, around the same ShellRoot.
 * Only the platform differs: the XDG folders as the app's [Context], the window's keys and pads ([dispatchKey], fed by
 * input/LinuxKeyInput), and [Context.startActivity], which reaches [startActivity] here: a stream request starts the stream
 * ([LinuxStreams]), the shell's own request (a stream's result) comes back to the shell.
 */
class LinuxShell(
    dataDir: File,
    cacheDir: File,
    /** The language tags "System default" follows, best first ([SteamLanguage.systemLanguages]). */
    private val systemLanguages: List<String> = listOf(Locale.getDefault().toLanguageTag()),
) {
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

    /** Whether the player's theme shows dark now (Auto: as the desktop is). */
    val dark: Boolean get() = appearance.appearance.value.dark

    /** Before the first frame: Auto has the desktop's mode where it is known in time ([settle]). Window thread. */
    internal fun settleTheme(theme: LinuxSystemTheme?) = appearance.settle(theme)

    /** The volume dial over the shell (ShellActivity's VolumeHud); a stream has its own ([VolumeHud.attach]). */
    val volumeHud: VolumeHud
    private val repo: PcRepository
    val shell: ShellState
    private val metadata: GameMetadataStore
    private val igdbImages: IgdbImageCache
    private val startup: StartupStore
    private val nativeFailures: AutoCloseable
    private val boxArt: BoxArtCache
    private val artwork: ArtworkStore
    private val launcher: GameLauncher
    private val setup: PcSetup
    private val links = MutableStateFlow<ShellLink?>(null)
    private val results = MutableStateFlow<StreamResult?>(null)

    /** Discord's Rich Presence of DELOS (DELOS-private#8): the library or the game streamed, while the row allows it. */
    private val presence = com.limelight.desktop.discord.DiscordPresence(DISCORD_APP_ID, {
        com.limelight.desktop.discord.PresenceTexts(com.limelight.shell.settings.DiscordPlace.entries.associateWith { app.getString(it.text) },
            app.getString(com.limelight.R.string.discord_presence_via))
    })

    /** Streams the shell starts; the host sets [LinuxStreams.window] once the window exists. */
    val streams = LinuxStreams(app)

    /** Brings the window to the front (the shell's own request, a stream's result). */
    var toFront: () -> Unit = {}

    /** Closes the app (the window's exit): Back that nothing in the shell takes, as Android finishes the activity then. */
    var exitApp: () -> Unit = {}

    /** For the work an art://launch link waits for (the PC's games), on the window's thread. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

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

    /** The shell's focus while none of its elements has it: the screen's element, else its first one, takes it back. */
    private val focus = ShellFocus { shell.restoreScreenFocus }

    private val keyPath = ShellKeyPath(keys, focus::takesKey)

    /** The launch tunnels in this window's OpenGL. A start that may move to an HDR stream's window, which has none, gets the classic one. */
    private val tunnels = com.limelight.desktop.nativeapi.LinuxTunnelRenderer(hdrMayOpen = {
        com.limelight.desktop.nativeapi.NativeHdrPresentation.mayOpen &&
            (listOf(settingsToLaunch()) + listOf(true, false).map { com.limelight.ps.PsPrefs.prefs(app, it) }).any { it.getBoolean("checkbox_enable_hdr", false) }
    }, inFront = { streams.window?.isInFront != false }, refreshHz = { com.limelight.desktop.nativeapi.WindowPacingMode.displayRefreshHz(streams.window) })

    /** The settings of the game being started, which may have its own; else the profile's. */
    private fun settingsToLaunch() = shell.launch?.let { com.limelight.shell.settings.GameSettingsStore(profiles.settings(), it.pc.uuid, it.app.id).preferences } ?: profiles.settings()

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
        // What was set for the on-screen gamepad until 1.7 goes over to DELOS Geranos (DelosApplication)
        com.limelight.binding.input.geranos.GeranosMigration.base = com.limelight.binding.input.geranos.GeranosControls.base()
        com.limelight.binding.input.geranos.GeranosMigration.run(app)
        com.limelight.shell.settings.ControlsMigration.run(app)
        com.limelight.shell.settings.KeyGridRemoval.run(app)
        app.activityStarter = ::startActivity
        // PlayStation Remote Play: the console's stream through the same in-process stream window (shell/ps/PsPlatform.kt)
        com.limelight.desktop.streaming.PsStreams.install(app)
        com.limelight.desktop.streaming.XboxStreams.install(app)
        com.limelight.shell.ui.TunnelHosts.host = tunnels

        // ShellActivity.onCreate; the window's devices are listed first, as Android lists them before the activity starts
        LinuxInput.registerDevices()
        ControllerGlyphs.start(app)
        TvLook.on = isTvDevice(app)
        profiles = ProfileStore(app)
        bindLanguage()
        appearance = AppearanceStore(profiles::settings)
        volumeHud = VolumeHud.attach(app) { appearance.appearance.value }
        repo = PcRepository(app, profiles::settings)
        shell = ShellState(if (profiles.profiles.value.all.isEmpty()) Screen.Boot() else Screen.Start)
        prepareTextEntry()
        DelosToast.register(app, show = { message, durationMs, kind -> shell.showToast(message, durationMs = durationMs, kind = kind) })
        shell.onToast = { kind ->
            feedback.play(when (kind) {
                ToastKind.SUCCESS -> Cue.TOAST_SUCCESS
                ToastKind.WARNING -> Cue.TOAST_WARNING
                ToastKind.ERROR -> Cue.ERROR
                ToastKind.INFO, ToastKind.ACTION -> Cue.TOAST_INFO
            })
        }
        // A native library the linker refused (DELOS-STREAM/DELOS-linux#18): logged with the missing file, and an error toast for the
        // stream core and the controllers; an optional one (trailers, the volume dial, HDR) only leaves its feature off
        nativeFailures = com.limelight.desktop.nativeapi.NativeLoadFailures.observe { failure ->
            DiagLog.e("Native", "${failure.summary} (${failure.detail})") // l10n-ignore
            failure.noticeText { app.getString(it) }?.let { DelosToast.show(app, it, DelosToast.LONG, ToastKind.ERROR) }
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
        followPresence()
    }

    /** Every [PRESENCE_POLL_MS] on the window's thread: what Discord should show now ([presenceState]); the presence sends changes only. */
    private fun followPresence() {
        var stream: com.limelight.shell.StreamSession? = null
        var startedAt = 0L
        scope.launch {
            while (true) {
                val active = streams.active
                if (active !== stream) {
                    stream = active
                    startedAt = System.currentTimeMillis()
                }
                presence.update(presenceState(active, startedAt))
                kotlinx.coroutines.delay(PRESENCE_POLL_MS)
            }
        }
    }

    private fun presenceState(active: com.limelight.shell.StreamSession?, startedAt: Long): com.limelight.desktop.discord.PresenceState {
        if (!profiles.settings().getBoolean(com.limelight.shell.settings.DISCORD_PRESENCE_KEY, true)) {
            return com.limelight.desktop.discord.PresenceState.Off
        }
        active ?: return com.limelight.desktop.discord.PresenceState.Menu(com.limelight.shell.settings.discordPlace(shell.screen))
        // What only a debug build has is not announced, and Discord shows this to the player's friends
        val announced = active.intent.streamSide() != com.limelight.shell.side.PlatformSide.XBOX
        val game = active.intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_APP_NAME)?.takeIf { announced && it.isNotBlank() } ?: "DELOS" // l10n-ignore
        val pcUuid = active.intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_PC_UUID)
        val library = repo.library.value as? com.limelight.shell.data.Library.Ready
        val steamAppId = library?.takeIf { it.pc.uuid == pcUuid }?.let { ready ->
            ready.apps.firstOrNull { it.name == game }?.let { metadata.entry(ready.pc, it).data?.candidate?.steamAppIds?.firstOrNull() }
        }
        return com.limelight.desktop.discord.PresenceState.Streaming(game, startedAt, steamAppId)
    }

    /** What Context.startActivity asks for, routed by the Android activity it names. */
    private fun startActivity(intent: Intent) {
        when (intent.className) {
            STREAM_ACTIVITY -> streams.start(intent)
            SHELL_ACTIVITY -> onNewIntent(intent)
            com.limelight.shell.LaunchLink.CLASS_NAME -> startLaunchLink(intent)
            else -> DiagLog.w("Shell", "DELOS for Linux has no ${intent.className ?: intent.action}") // l10n-ignore
        }
    }

    /** ShellActivity.onNewIntent: a link or a stream's result for the shell, which comes to the front. */
    private fun onNewIntent(intent: Intent) {
        ShellLink.from(app, intent)?.let { links.value = it }
        StreamResult.take(intent)?.let { results.value = it }
        toFront()
    }

    /**
     * What a start of DELOS gave the running window ([SingleInstance]): an art:// link opens as Android's ShellActivity opens a VIEW
     * intent (the shell asks first); an empty one only brings the window to the front.
     */
    fun openLink(text: String) {
        if (text.isEmpty()) toFront()
        else onNewIntent(Intent(Intent.ACTION_VIEW, com.limelight.shell.platform.Uri.parse(text)))
    }

    /** The system's Back (a pad's B, Escape, the mouse's back button) that no element took: the shell's, else the app closes. */
    fun systemBack() = backOrExit(back, exitApp)

    /**
     * An art://launch link the user agreed to start (Android: ShortcutTrampoline): the paired PC it names, then its game once the
     * PC's games are known; a link without a game, or a PC that cannot be reached, opens the PC (which wakes it, as a shortcut does).
     */
    private fun startLaunchLink(intent: Intent) {
        val pc = launchLinkPc(repo.pcs.value, intent.getStringExtra(com.limelight.shell.LaunchLink.UUID_EXTRA),
            intent.getStringExtra(com.limelight.shell.LaunchLink.NAME_EXTRA))
        if (pc == null) {
            DelosToast.show(app, com.limelight.R.string.scut_pc_not_found, DelosToast.LONG, ToastKind.ERROR)
            return
        }
        val appUuid = intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_APP_UUID)?.takeIf { it.isNotEmpty() }
        val appId = intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_APP_ID)?.takeIf { it.isNotEmpty() }
        val appName = intent.getStringExtra(com.limelight.DelosStreamActivity.EXTRA_APP_NAME)?.takeIf { it.isNotEmpty() }
        if (appUuid == null && appId == null && appName == null) {
            links.value = ShellLink.OpenPc(pc.uuid)
            return
        }
        if (appId != null && appId.toIntOrNull() == null) {
            DelosToast.show(app, com.limelight.R.string.scut_invalid_app_id, DelosToast.LONG, ToastKind.ERROR)
            return
        }
        scope.launch {
            repo.selectPc(pc.uuid)
            val ready = kotlinx.coroutines.withTimeoutOrNull(LINK_WAIT_MS) {
                repo.library.first { it is com.limelight.shell.data.Library.Ready && it.pc.uuid == pc.uuid }
            } as? com.limelight.shell.data.Library.Ready
            if (ready == null) {
                links.value = ShellLink.OpenPc(pc.uuid)
                return@launch
            }
            val target = launchLinkApp(ready.apps, appUuid, appId?.toInt(), appName)
            val start = target?.let { launcher.prepare(ready.pc, it) }
            if (start == null) DelosToast.show(app, com.limelight.R.string.scut_invalid_app_id, DelosToast.LONG, ToastKind.ERROR)
            else app.startActivity(start.intent)
        }
    }

    /** The texts of the app language ([AppLanguage.selected]), or of the system's language when it follows the system. */
    private fun applyLanguage() {
        val language = appLanguage(AppLanguage.selected(app), systemLanguages)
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
     * act as the pad's buttons ([GlobalKeys.keyboardButton]) except while a button is being recorded, a held direction steps at one
     * pace ([ShellKeyPath]), and the global buttons ([GlobalKeys]) come first. Returns the event the window's focus gets, or null when
     * the global keys took it or the pace left it out. [typing] says a text field has the focus.
     */
    fun dispatchKey(event: KeyEvent, typing: Boolean): KeyEvent? {
        ControllerGlyphs.key(event)
        // Any key shows the fullscreen viewer's overlay again, before a global shortcut may consume it
        shell.overviewViewerInput?.invoke()
        // Recording a button wants the raw key; the tutorial wants the keys as the shell sees them
        if (keys.capture != null && !keys.captureMapped) return if (keys.dispatch(event)) null else event
        if (shell.textEntry.isOpen) return typeInField(event)
        // Holding A on a settings row is its Options, which the row's help names (RemoteHold: the release then does nothing more)
        if (event.keyCode == ShellKeys.KEYCODE_BUTTON_A || event.keyCode == ShellKeys.KEYCODE_ENTER) when (
            if (!shell.holdsRow && !rowHold.on) com.limelight.shell.RemoteHold.Step.PASS else rowHold.step(event.action, event.repeatCount)) {
            com.limelight.shell.RemoteHold.Step.FIRE -> {
                keys.dispatch(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_UP, ShellKeys.KEYCODE_BUTTON_START, 0, deviceId = event.deviceId, source = event.source))
                return null
            }
            com.limelight.shell.RemoteHold.Step.CONSUME -> return null
            com.limelight.shell.RemoteHold.Step.PASS -> Unit
        }
        return keyPath.forward(event, typing) {
            when {
                InputKinds.fromPad(it.source) -> it.also(::logUnknownPadKey)
                InputKinds.isKeyboard(InputDevice.getDevice(it.deviceId)) -> keyboardAsPad(it, typing)
                else -> it
            }
        }
    }

    private val rowHold = com.limelight.shell.RemoteHold()

    /**
     * ShellActivity.typeInField: the DELOS keyboard is open over a text field, so a pad's keys are its keys. A hardware keyboard types into
     * the field under it (that field keeps the focus); its Enter finishes and its Escape closes. Returns the event for the focused field.
     */
    private fun typeInField(event: KeyEvent): KeyEvent? {
        val entry = shell.textEntry
        if (InputKinds.fromPad(event.source)) {
            entry.state.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, event.isCanceled, SystemClock.uptimeMillis())
            return null
        }
        when (event.keyCode) {
            ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_NUMPAD_ENTER -> if (event.action == KeyEvent.ACTION_UP) entry.finish()
            ShellKeys.KEYCODE_ESCAPE -> if (event.action == KeyEvent.ACTION_UP) entry.cancel()
            else -> return event
        }
        return null
    }

    /** Gives the shell's text fields the DELOS keyboard (ShellActivity.prepareTextEntry): a desktop has no other one on the screen. */
    private fun prepareTextEntry() = with(shell.textEntry) {
        available = true
        onlyKeyboard = true
        clipboard = {
            runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String }.getOrNull()
        }
    }

    /** A touch, a click or a pointer move reached the window ([touch]: a press, else a move or the wheel). */
    fun pointer(event: MotionEvent, touch: Boolean) {
        // ShellActivity.dispatchTouchEvent; here also a mouse's moves and wheel, which move the focus and scroll as a finger does
        com.limelight.shell.ui.EffectPace.shared.input(event.eventTime)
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
        resumeParkedConsole()
    }

    /**
     * Back in DELOS after it went to the background during a PlayStation stream (ShellActivity.resumeParkedConsole): the kept session
     * (PsSessionPark) opens its stream again at once. Not while a stream runs, the window is minimised or Steam's menus are over DELOS
     * (gamescope's focus); a stream the player left himself is never parked. Once per park (PsSessionPark.offerResume): DELOS in
     * focus and not minimised is the desktop's screen on and unlocked. UI thread.
     */
    fun resumeParkedConsole() {
        if (streams.active != null || !com.limelight.desktop.input.GamescopeFocus.focused) return
        if (streams.window?.isMinimised == true) return
        val id = com.limelight.ps.PsConnection.resumableConsole(interactive = true, locked = false) ?: return
        val console = com.limelight.shell.ps.PsConsoleStore.get(app).consoles.value.firstOrNull { it.id == id } ?: return
        com.limelight.shell.ps.startPsStream(app, console.id, console.name, null, resumed = true)
    }

    /** ShellActivity.onStop: the window is hidden (minimised, a stream in front). */
    private fun onStop() {
        feedback.stopIntro()
        feedback.holdOutput(false)
        InputDevice.removeListener(padListener)
        volumeHud.dismiss()
        if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.XboxCloudPictures.release()
    }

    /** ShellActivity.onDestroy: the window closes. */
    fun close() {
        presence.close()
        appLanguage.unregisterOnSharedPreferenceChangeListener(appLanguageListener)
        languageSettings?.unregisterOnSharedPreferenceChangeListener(languageListener)
        profiles.streamProfiles.close()
        repo.unbind()
        feedback.release()
        DelosToast.unregister(app)
        nativeFailures.close()
        VolumeHud.detach(app)
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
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
        DiagLog.i("Stream", "$tag ${run.app} on ${ready.pc.name} for ${run.seconds} s" + if (run.pacing >= 0) ", frame pacing ${run.pacing}" else "") // l10n-ignore
        com.limelight.desktop.streaming.NativeStream.abFramePacing = run.pacing
        app.startActivity(GameLauncher.startIntent(app, binder, ready.pc.details, target.nvApp).intent)
        val connected = kotlinx.coroutines.withTimeoutOrNull(AB_WAIT_MS) {
            while (com.limelight.shell.StreamSession.instance?.connected != true) kotlinx.coroutines.delay(200)
            true
        } == true
        if (connected) {
            if (run.menu) {
                // The second half opens and closes the stream menu every AB_MENU_MS, so the interface's counters cover its animations
                kotlinx.coroutines.delay(run.seconds * 500L)
                val end = System.currentTimeMillis() + run.seconds * 500L
                while (System.currentTimeMillis() < end) {
                    (com.limelight.shell.StreamSession.instance as? com.limelight.desktop.streaming.NativeStream)?.menu?.toggle()
                    kotlinx.coroutines.delay(AB_MENU_MS)
                }
                (com.limelight.shell.StreamSession.instance as? com.limelight.desktop.streaming.NativeStream)?.menu?.let { menu ->
                    if (menu.isOpen) menu.toggle()
                }
            } else kotlinx.coroutines.delay(run.seconds * 1000L)
        } else DiagLog.e("Stream", "$tag the stream did not connect") // l10n-ignore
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
        // A stream takes the keys from here on, a held direction's release too: Android's shell window loses the focus to it
        androidx.compose.runtime.LaunchedEffect(stream) { com.limelight.shell.ui.HoldPace.release() }
        // The stream covers the shell once it shows its own launch (an HDR stream's window: once it shows its content)
        val covered = stream != null && !stream.holdsShell
        DisposableEffect(window) {
            val follow = LifecycleEventObserver { _, _ ->
                shellLifecycle.follow(window.currentState, streams.active?.holdsShell == false, streams.active != null)
            }
            window.addObserver(follow)
            onDispose { window.removeObserver(follow) }
        }
        androidx.compose.runtime.SideEffect { shellLifecycle.follow(window.currentState, covered, stream != null) }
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
        // The window has the focus but no element of the shell has it, for a moment longer than any hand-over: the screen's element is
        // focused again, silently, else the shell's first element ([ShellFocus]), as Android gives a key with nothing focused to the
        // screen. In gamescope the DELOS window is hidden during an HDR stream and its element's focus goes with it, and after a stream
        // the exit portal that held the focus goes away: a pad then moved nothing until a touch focused something. A D-pad press that
        // still finds nothing focused does the same ([dispatchKey]).
        val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        androidx.compose.runtime.LaunchedEffect(windowFocused, stream == null, focus.held) {
            if (!windowFocused || stream != null || focus.held) return@LaunchedEffect
            // The shell's own hand-overs (a layer closing, the return from a stream) put the focus back first
            kotlinx.coroutines.delay(FOCUS_RETURN_MS)
            feedback.silenceNextFocus()
            DiagLog.i("Window", "No element had the focus: ${focus.restore().line}") // l10n-ignore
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
                Box(with(focus) { Modifier.shellFocus() }) {
                    CompositionLocalProvider(LocalLifecycleOwner provides shellLifecycle) {
                        // Behind a stream the shell keeps its state but is not drawn (Android's stopped activity)
                        Box(Modifier.arrowFocus().drawWithContent { if (!covered) drawContent() }) {
                            ShellRoot(appearance, feedback, keys, repo, boxArt, artwork, metadata, igdbImages, launcher, profiles, startup, setup, links, results, shell)
                        }
                    }
                    // Sony's sign-in page on its way (LinuxPsSignIn): the PlayStation background and DELOS's spinner over the shell
                    if (stream == null) LinuxPsSignIn.LoadingScreen(appearance, feedback)
                    // Reduced motion reaches the stream window too (the letterbox trim of Ambient mode, the stream menu)
                    if (stream != null) CompositionLocalProvider(
                        com.limelight.shell.ui.LocalReducedMotion provides appearance.appearance.collectAsState().value.reducedMotion,
                    ) { com.limelight.desktop.streaming.StreamScreen(stream) }
                    // Above everything the shell shows; a stream draws its own as its top overlay
                    if (stream == null) volumeHud.Content()
                    if (stream == null) tunnels.Ahead()
                }
            }
        }
    }

    companion object {
        const val STREAM_ACTIVITY = "com.limelight.DelosStreamActivity"
        /** The "DELOS" application in Discord's developer portal (owner, 2026-12-20): the name Discord shows, not a secret. */
        private const val DISCORD_APP_ID = "1584240062541996126"
        /** How often the Discord presence is checked against the window (a stream's start, the row). */
        private const val PRESENCE_POLL_MS = 2_000L
        private const val AB_WAIT_MS = 60_000L
        /** How long an art://launch link waits for its PC's games before it opens the PC instead. */
        private const val LINK_WAIT_MS = 15_000L
        private const val AB_QUIT_MS = 30_000L
        /** How long after the window got the focus back its shell must hold a focused element before one is focused again. */
        private const val FOCUS_RETURN_MS = 300L
        /** An A/B run with --ab-menu opens or closes the stream menu this often: its animations, then a moment open or closed. */
        private const val AB_MENU_MS = 1_500L
        const val AB_LOG_MS = 1_000L
        const val SHELL_ACTIVITY = "com.limelight.shell.ShellActivity"
        private const val APP_LANGUAGE_FILE = "app_language"

        /**
         * The language of the app for the player's [choice]: the first of [systemLanguages] DELOS has (Steam's under Steam, then the
         * session's) only while it follows the system ([AppLanguage.SYSTEM]); a language the player chose always wins.
         */
        internal fun appLanguage(choice: String, systemLanguages: List<String>): String =
            if (choice == AppLanguage.SYSTEM) AppLanguage.effectiveTag(systemLanguages) else choice

        /** Android's KeyEvent.META_META_ON (the platform KeyEvent names only Ctrl, Alt and Shift). */
        const val META_META_ON = 0x10000

        /** The pad keys the shell uses: any other key a pad sends is logged once. */
        private val SHELL_PAD_KEYS = setOf(
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BUTTON_X, ShellKeys.KEYCODE_BUTTON_Y,
            ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1, ShellKeys.KEYCODE_BUTTON_L2, ShellKeys.KEYCODE_BUTTON_R2,
            ShellKeys.KEYCODE_BUTTON_THUMBL, ShellKeys.KEYCODE_BUTTON_THUMBR, ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_SELECT,
            ShellKeys.KEYCODE_BUTTON_MODE, ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT,
            ShellKeys.KEYCODE_DPAD_RIGHT, ShellKeys.KEYCODE_DPAD_CENTER, ShellKeys.KEYCODE_DECK_R4,
        )
    }
}

/** Android's system Back: the innermost enabled back handler, else the app closes ([exit]), as Android finishes the activity. */
internal fun backOrExit(back: com.limelight.shell.platform.BackDispatcher, exit: () -> Unit) {
    if (!back.back()) exit()
}

/** The paired PC an art://launch link names: by its unique id, else (without one) by its name, as ShortcutTrampoline looks it up. */
internal fun launchLinkPc(pcs: List<com.limelight.shell.data.Pc>, uuid: String?, name: String?): com.limelight.shell.data.Pc? {
    val id = uuid?.takeIf { it.isNotEmpty() }
    val byName = name?.takeIf { it.isNotEmpty() }
    return pcs.filter { it.paired }.firstOrNull {
        if (id != null) it.uuid.equals(id, ignoreCase = true) else byName != null && (it.name.equals(byName, true) || it.serverName.equals(byName, true))
    }
}

/** The game an art://launch link names: by the app's UUID, else its id, else its name (ShortcutTrampoline's order). */
internal fun launchLinkApp(apps: List<com.limelight.shell.data.App>, uuid: String?, id: Int?, name: String?): com.limelight.shell.data.App? =
    uuid?.let { u -> apps.firstOrNull { it.nvApp.appUUID.equals(u, ignoreCase = true) } }
        ?: id?.let { i -> apps.firstOrNull { it.id == i } }
        ?: name?.let { n -> apps.firstOrNull { it.name.equals(n, ignoreCase = true) } }

/**
 * A lifecycle that follows another (the window's) up to a cap: CREATED while a stream is in front (stopped, as an activity behind
 * another), else the window's own state.
 */
internal class ShellLifecycle : androidx.lifecycle.LifecycleOwner {
    private val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry

    /** A stream runs while the shell stays resumed in front of it (its launch scene, while an HDR stream decides its window). */
    private var heldByStream = false

    /**
     * Takes the state of [window], at most CREATED while a stream [covered] the shell. Never DESTROYED: the window's end is the app's
     * end. A stream ([streaming]) that ends while the shell still showed its launch, never stopped, pauses and resumes the shell, as
     * Android's shell activity is paused under the stream's and resumed when that finishes: the shell's return from the stream runs
     * then (its launch scene ends, the focus goes back to the game).
     */
    fun follow(window: Lifecycle.State, covered: Boolean, streaming: Boolean) {
        val target = if (covered && window.isAtLeast(Lifecycle.State.STARTED)) Lifecycle.State.CREATED else window
        if (target != Lifecycle.State.RESUMED) heldByStream = false
        else if (streaming) heldByStream = true
        else if (heldByStream) {
            heldByStream = false
            if (registry.currentState == Lifecycle.State.RESUMED) registry.currentState = Lifecycle.State.STARTED
        }
        if (target == Lifecycle.State.DESTROYED || target == registry.currentState) return
        registry.currentState = if (target == Lifecycle.State.INITIALIZED) Lifecycle.State.CREATED else target
    }
}
