// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import com.limelight.DelosStreamActivity
import com.limelight.R
import com.limelight.binding.audio.SurroundAuto
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.input.geranos.GeranosTouchpad
import com.limelight.binding.video.LatencyStages
import com.limelight.binding.video.LaunchSource
import com.limelight.binding.video.LaunchVideo
import com.limelight.binding.video.LinuxPresentTimes
import com.limelight.binding.video.PyroWaveFormats
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.X11Opacity
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.HdrSupport
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.WindowFrames
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.desktop.protocol.SelectedApplication
import com.limelight.diag.DiagLog
import com.limelight.diag.QuitLog
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.nvstream.NvConnectionListener
import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.desktop.nativeapi.SystemVolume
import com.limelight.desktop.nativeapi.WindowPacingMode
import com.limelight.ps.PsConnection
import com.limelight.ps.PsPrefs
import com.limelight.console.ConsoleConnection
import com.limelight.shell.xbox.XBOX_BUILT
import com.limelight.shell.xbox.XBOX_CONSOLE_EXTRA
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.DelosToastOverlay
import com.limelight.shell.ResultText
import com.limelight.shell.StreamExit
import com.limelight.shell.StreamLoader
import com.limelight.shell.StreamMenu
import com.limelight.shell.StreamOutcome
import com.limelight.shell.StreamResultKind
import com.limelight.shell.StreamSession
import com.limelight.shell.StreamMeasurements
import com.limelight.shell.StreamStats
import com.limelight.shell.StreamStatsPanel
import com.limelight.shell.NO_FRAME_MS
import com.limelight.shell.STOP_WARN_MS
import com.limelight.shell.StreamStops
import com.limelight.shell.slowStopWarning
import com.limelight.shell.StreamSurface
import com.limelight.shell.SystemKeyboard
import com.limelight.shell.VolumeHud
import com.limelight.shell.platform.SteamClient
import com.limelight.shell.defaultHostName
import com.limelight.shell.describeStreamFailure
import com.limelight.shell.side.streamSide
import com.limelight.shell.noFrameEndsStream
import com.limelight.desktop.isInFront
import com.limelight.shell.withoutPicture
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import com.limelight.utils.DelosToast
import com.limelight.utils.ToastKind
import com.limelight.utils.SpecialKeys
import kotlin.math.roundToInt

/**
 * A stream through the in-process engine: DELOS for Linux's DelosStreamActivity. The shell's window shows
 * it ([StreamScreen]): the decoded video and, over it, the shell's own stream interface (the loader, the stream menu, the statistics,
 * the toasts and the exit portal). It starts the game over pinned HTTPS (pairing, app list, a running game), connects through the shared
 * MoonBridge core ([NativeMoonlightConnection]) and ends once, through [StreamOutcome], as Android's activity does: a failed start or
 * a lost connection with the result overlay, the PC closing the game with a toast, the player's Disconnect, Quit game or Cancel
 * without one. Every end stops the connection ([NativeMoonlightConnection.close] always runs LiStopConnection after a start).
 *
 * [onEnded] runs on the UI thread once the stream is over: the host takes the stream off the window and shows the shell.
 */
internal class NativeStream(
    /** The app (the shell's context): the toasts that outlive the stream are its. */
    private val app: Context,
    intent: Intent,
    /** How long the first decoded frame may take once the connection runs ([NO_FRAME_MS]; tests shorten it). */
    private val noFrameMs: Long = NO_FRAME_MS,
    /** The DELOS window (its display, the HDR stream window's keys: LinuxStreams); null in tests. */
    private val host: StreamWindowHost? = null,
    /** Whether the network is metered ([LinuxMeteredNetwork.read]); tests give their own. Stream thread. */
    private val meteredNetwork: () -> LinuxMeteredNetwork.State = LinuxMeteredNetwork::read,
    /** Whether this network blocks these ports ([StreamStart.testPorts]); tests give their own. Never the UI thread. */
    private val portsBlocked: (Int) -> Boolean = StreamStart::testPorts,
    /** Whether the DELOS window is in front and draws; for tests, which have none. */
    private val windowSeen: (() -> Boolean)? = null,
    private val onEnded: (NativeStream) -> Unit,
) : StreamSession(app, intent), NativeConnectionListener {
    /** The console this stream plays (PsConnection.EXTRA_CONSOLE), or null for a PC stream (DelosStreamActivity.psConsoleId). */
    private val psConsoleId: String? = intent.getStringExtra(PsConnection.EXTRA_CONSOLE)

    /** The XBOX console (or cloud title) this stream plays (XBOX_CONSOLE_EXTRA), or null (DelosStreamActivity.xboxConsoleId). */
    private val xboxConsoleId: String? = if (XBOX_BUILT) intent.getStringExtra(XBOX_CONSOLE_EXTRA) else null

    /** Whether a console plays (PlayStation or XBOX): it has its own settings and no PC, game list or host-side options. */
    private val isConsole: Boolean get() = psConsoleId != null || xboxConsoleId != null

    /** The settings of this stream's console. */
    private fun consoleSettings() = if (xboxConsoleId != null) XboxStreams.settings(this) else PsPrefs.forConsole(this, psConsoleId)

    // A console stream reads its console's settings (DelosStreamActivity), a PC stream the profile with this game's own values
    override val prefConfig: PreferenceConfiguration by lazy {
        // An A/B run may stream with another Frame pacing mode (DelosStreamActivity's StreamAb.getFramePacing); a console's settings then
        // take Phase lock back to the default (consolePreferences)
        fun PreferenceConfiguration.ab() = apply { if (abFramePacing >= 0) framePacing = abFramePacing }
        if (isConsole) consolePreferences(PreferenceConfiguration.readPreferences(this, consoleSettings()).ab()).also {
            if (xboxConsoleId != null) {
                // An XBOX sends H.264 in SDR, in the size of its own choice; the decoder follows the stream (XboxVideo)
                it.enableHdr = false
                it.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264
            }
        }
        else PreferenceConfiguration.readPreferences(this).ab().also {
            if (isInputOnly) {
                withoutPicture(it)
                // Android's launch leaves it out of the intent (GameLauncher); here the request reads the setting
                it.useVirtualDisplay = false
            }
        }
    }

    /** The decoder's frames; the window draws them ([StreamVideo]). */
    val renderer = FfmpegVideoRenderer(selectedPresentation = PRESENTATION).also {
        it.requestKeyframe = { liveConnection?.requestKeyframe() }
        // Its pictures go through the DELOS output (DELOS Pearl, Sharpen only, DELOS Tide) as the upscaler settings say, in the DELOS
        // window and in an HDR stream's window (HdrDelosOutput); the menu changes it live. An input-only stream has none
        if (!isInputOnly) it.useDelosOutput(prefConfig)
    }

    /** The window's keys, pointer and pads while the stream runs. */
    val input = StreamInput(this)

    /** An input-only stream runs and its loader is gone: its message stands in place of the picture ([InputOnlyLayer]). UI thread state. */
    var showsInputOnly by mutableStateOf(false)
        private set

    @Volatile private var requestedBitrateKbps: Int? = null

    /** The HDR stream window while this stream is HDR ([HdrStreamWindow]); null for an SDR stream. */
    @Volatile private var hdrWindow: HdrStreamWindow? = null

    /** The HDR stream window of this stream once it is open, for its interface ([StreamScreen]); null for an SDR stream. UI thread state. */
    var hdrStreamWindow by mutableStateOf<HdrStreamWindow?>(null)
        private set

    /** How the stream enters the screen: where it shows ([StreamScreen]) and when its loader opens onto it ([HdrEntrance]). UI thread. */
    val entrance = HdrEntrance()

    /**
     * The shell's own launch stays in front (LinuxShell keeps the shell resumed and drawn, [StreamScreen] draws nothing of the
     * stream): while an HDR stream may still open its window, and until that window shows its content. The stream's launch (its
     * loader and tunnel, which go on from the shell's) is then composed only once, in the HDR window: the DELOS window never shows
     * the game. UI thread.
     */
    val holdsShell: Boolean get() = entrance.holdsShell

    /**
     * The stream was launched from the shell's own launch screen (its tunnel stays in front while [holdsShell]); false for a launch
     * without one (a PlayStation's, a shortcut's), whose stand-in scene the DELOS window shows meanwhile ([StreamScreen]). Set by [start].
     */
    var shellLaunch = false
        private set

    // The scene's clock this stream started itself (a launch without the shell's), 0 otherwise: the next launch must not inherit it
    private var launchClock = 0L

    /** The panel's backlight for the stream menu's brightness ([LinuxBacklight]); null until the stream starts and without one. */
    @Volatile private var backlight: LinuxBacklight? = null
    override val screenBrightness: com.limelight.shell.StreamBrightness? get() = backlight

    /** The picture's pan and zoom (StreamPointerHandler's pan and zoom mode); [StreamScreen] draws and drives it. */
    val panZoom = PanZoom(prefConfig.alignDisplayTopCenter).also {
        if (prefConfig.rememberZoomPan) it.restore(prefConfig.zoomScale, prefConfig.panOffsetX, prefConfig.panOffsetY)
    }
    private var zoomMode by mutableStateOf(false)

    /** The HDR stream window draws the picture itself, unzoomed: the mode is offered in SDR streams only. */
    override val zoomAvailable: Boolean get() = hdrStreamWindow == null
    override val zoomOn: Boolean get() = zoomMode

    /** StreamPointerHandler.toggleZoomMode: the fingers zoom and pan the picture instead of reaching the PC, and back. */
    override fun toggleZoom() {
        zoomMode = !zoomMode
        input.touchScreen.cancel()
        DelosToast.show(this, if (zoomMode) R.string.pan_zoom_mode_enabled else R.string.pan_zoom_mode_disabled, DelosToast.SHORT)
    }

    /** The stream menu; null until the stream has started its interface ([start]). */
    var menu: StreamMenu? = null
        private set

    /** DELOS Geranos over the picture of a computer with a touch screen (DelosStreamActivity.touchControls). UI thread. */
    private val touchControlsHere by lazy {
        TouchControlsOnStream(prefConfig, ::createTouchControls, up = { up ->
            tellTouchControls()
            reportTouchControls(up, 0, 0, 0, 0, 0, 0, 0)
        },
            still = com.limelight.shell.settings.AppearanceStore { com.limelight.shell.data.ProfileStore.currentSettings(this) }.appearance.value.reducedMotion,
            moved = { menu?.touchControlsMoved() })
    }

    /** Its controls for the layers ([StreamLayer]), also while they are on their way out; null until they first came. UI thread state. */
    val touchControls: GeranosControls? get() = touchControlsHere.controls

    /** Player 1 through the pads' forwarding, while the stream runs (ControllerHandler.reportOscState). */
    private fun reportTouchControls(on: Boolean, buttons: Int, leftX: Int, leftY: Int, rightX: Int, rightY: Int, leftTrigger: Int, rightTrigger: Int) {
        if (streaming && !input.inputBlocked) SdlController.setOscState(on, buttons, leftTrigger, rightTrigger, leftX, leftY, rightX, rightY)
    }

    /** The pads' forwarding learns whether the touch controls stand in for a controller, which keeps player 1 while the two change places. */
    private fun tellTouchControls() =
        SdlController.setTouchControls(prefConfig.geranos && com.limelight.shell.ui.hasTouchscreen(this), prefConfig.geranosOnlyWithout)

    /** DelosStreamActivity.createTouchControls. */
    private fun createTouchControls(): GeranosControls =
        GeranosControls(
            { buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger -> reportTouchControls(true, buttons, leftX, leftY, rightX, rightY, leftTrigger, rightTrigger) },
            this, prefConfig.geranosSettings, intent.streamSide(), prefConfig.geranosOpacity,
            { dx, dy -> if (streaming && !input.inputBlocked) liveConnection?.sendMouseMove(dx.toInt(), dy.toInt()) },
            if (psConsoleId == null) null else GeranosTouchpad { event, id, x, y -> if (streaming && !input.inputBlocked) playStation?.touchpadContact(event, id, x, y) },
        ).also { controls ->
            // The full statistics keep clear of the controls, which make room for the compact ones
            stats?.let { panel ->
                controls.watch(panel::setControls)
                panel.setRoomMaker(controls::makeRoom)
            }
        }

    override val touchControlsSupported get() = true

    override fun areTouchControlsShown(): Boolean = touchControls?.isShown == true

    override fun setTouchControl(key: String, value: Any): Boolean = touchControlsHere.set(key, value)

    /** The swipe up opens the stream menu, for the hints that name it. */
    override val menuSwipeOn: Boolean get() = input.swipeOpensMenu()

    private val lock = Any()
    private var connection: NativeMoonlightConnection? = null
    private var transport: LinuxGameStreamTransport? = null
    private val idleInhibitor = StreamIdleInhibitor()
    @Volatile private var finishing = false
    @Volatile private var connecting = false
    @Volatile private var connectedFlag = false
    // Same cadence as DelosStreamActivity.backgroundPing; the first tick waits for startup to settle.
    private val packetLossKeepAlive = javax.swing.Timer(20) {
        synchronized(lock) {
            if (streaming) {
                if (isConsole) console?.sendKeepAlive() else connection?.sendKeepAlive()
            }
        }
    }.apply { initialDelay = 1_000 }
    @Volatile private var quitOnStop = false
    /** Disconnect with smart clipboard sync: the PC's clipboard is taken before the connection stops. */
    @Volatile private var clipboardOnStop = false
    /** A result (or a cancel) has been decided: later failures of the same stream show nothing (Android's endedWithResult). UI thread. */
    private var endedWithResult = false
    @Volatile private var loader: StreamLoader? = null
    private var stats: StreamStatsPanel? = null
    override val statsPanel: StreamStatsPanel? get() = stats
    /** The PC's app version of this stream's session, for what the connection encrypts (StreamEncryption). */
    @Volatile private var serverAppVersion: String? = null
    private val connectionWarning = ConnectionWarning()
    private val statsWindow = StatsWindow()

    override val isFinishing: Boolean get() = finishing
    override val connected: Boolean get() = connectedFlag

    /** The connection while it runs, for the input paths. */
    val liveConnection: NativeMoonlightConnection? get() = if (connectedFlag && !finishing) connection else null

    /** The stream runs and is not being left: its input reaches the PC or the console. */
    val streaming: Boolean get() = connectedFlag && !finishing

    /** The console stream, once it started ([connectPlayStation], [connectXbox]); null for a PC stream. */
    @Volatile override var console: ConsoleConnection? = null
        private set

    /** The console stream's sound output while it plays (the statistics overlay's Audio reading). */
    @Volatile private var consoleAudio: ConsoleAudioOutput? = null

    /** What this stream adds to the time played: a game of the cloud, from its first picture on; null for every other stream. */
    @Volatile private var playtime: com.limelight.shell.data.PlaytimeTracker? = null

    /** How the picture fills the window; a console stream's menu changes it live ([setConsoleVideoScaleMode]). UI thread state. */
    var scaleMode by mutableStateOf(prefConfig.videoScaleMode ?: PreferenceConfiguration.ScaleMode.FIT)
        private set

    /** Shows the stream's interface and starts the stream (DelosStreamActivity.onCreate). UI thread. */
    fun start() {
        // HDR switched off for this process (DELOS_HDR=off): an SDR stream, with no warning about the display
        if (NativeHdrPresentation.disabled) prefConfig.enableHdr = false
        // With HDR on, the stream may open its own window for the launch: the shell's launch stays in front until that is decided
        entrance.start(prefConfig.enableHdr)
        DelosToastOverlay.attach(this)
        VolumeHud.attach(this)
        connectionWarning.attach(this)
        // A launch without the shell's own starts the scene's clock here, as the shell's launch does: the loader (in the HDR window or
        // this one) and the DELOS window's stand-in while the HDR window opens then share it, and the loader's end resets it
        shellLaunch = com.limelight.shell.ui.LaunchHandoff.startedAt != 0L
        if (!shellLaunch) com.limelight.shell.ui.LaunchHandoff.startedAt = System.nanoTime().also { launchClock = it }
        loader = StreamLoader.show(this, prefConfig)
        stats = StreamStatsPanel.attach(this, prefConfig.enablePerfOverlayLite, prefConfig.enablePerfOverlay)
        menu = StreamMenu(this)
        // With a gamepad connected the touch controls stay away until the stream menu calls them (DelosStreamActivity.onCreate)
        if (com.limelight.shell.ui.hasTouchscreen(this)) touchControlsHere.start()
        Thread(::connect, "DELOS stream").apply { isDaemon = true }.start()
    }

    /** The DELOS window's display width in AWT units (the HDR interface's layout width); 0 when unknown. */
    fun displayWidth(): Int = host?.window?.graphicsConfiguration?.bounds?.width ?: 0

    /**
     * Prepares the session over pinned HTTPS and runs the native connection's handshake. Stream thread. A stream that is left while it
     * starts (the player's Cancel, DELOS closing) goes no further than the step it is in ([goOn]): no HDR window, frame pacing, toast,
     * request to the PC, game launch or connection follows the cancel, and a request the closed transport broke ends quietly.
     */
    private fun connect() {
        // An earlier stream's stop and Quit game retries must be over first: a late quit of that stream would quit the game
        // launched now, and its connection still holds the native core (StreamStops). Cancelling the loader ends the wait.
        if (StreamStops.busy) {
            DiagLog.i("Stream", "Waiting for the previous stream to stop") // l10n-ignore
            if (!StreamStops.awaitIdle { !finishing }) return
        }
        com.limelight.desktop.input.SdlController.forgetPlayers()
        // Without the stream core nothing can connect: the result names the missing library (DELOS-STREAM/DELOS-linux#18)
        NativeMoonlightCore.failure?.let { failure ->
            DiagLog.e("Stream", "The stream cannot start: ${failure.summary}") // l10n-ignore
            runOnUiThread { failToStart(null, 0, failure.summary) }
            return
        }
        // The panel's backlight, looked up off the UI thread (logind answers within a second)
        backlight = LinuxBacklight.open()
        psConsoleId?.let { connectPlayStation(it); return }
        // A console session parked in the background would compete with this stream for the network (DelosStreamActivity)
        PsConnection.closeParkedSession()
        xboxConsoleId?.let { connectXbox(it); return }
        try {
            val target = StreamTarget.from(intent)
            unsupportedSize(prefConfig)?.let { reason ->
                DiagLog.e("Stream", "The stream cannot start: ${prefConfig.width}x${prefConfig.height} with ${prefConfig.videoFormat}") // l10n-ignore
                runOnUiThread { failToStart(null, 0, getString(reason)) }
                return
            }
            goOn("the HDR check")
            // HDR as DelosStreamActivity decides it: the display (here the presenter's window surface) shows HDR10 and the decoder
            // has a Main10 profile; the stream window then opens, and takes over the launch, before the launch asks the PC for HDR. A
            // window that does not open counts as a display without HDR10.
            val probed = if (prefConfig.enableHdr) NativeHdrPresentation.probe() else HdrSupport.NONE
            goOn("the HDR stream window")
            // PyroWave when chosen and this computer decodes it (Vulkan); the PC falls back to the usual codecs without it. Its HDR10
            // (DelosStreamActivity: a PyroWave stream offers HDR whenever the display shows it) is shown in the HDR stream window too
            val pyroWave = prefConfig.videoFormat == PreferenceConfiguration.FormatOption.PYROWAVE &&
                NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE)
            val pyroWaveHdr = pyroWave && NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE_HDR10)
            val hdr = if (hdrWindowWanted(prefConfig, probed, pyroWaveHdr)) openHdrWindow(probed) else probed
            goOn("the frame pacing")
            val hdrStream = hdrWindow != null
            hdrWindow.let { window -> runOnUiThread { hdrStreamWindow = window; entrance.decided(window != null) } }
            configureWindowPacing(hdrStream, pyroWave)
            val metered = meteredNetwork()
            goOn("the PC's pairing check")
            val request = streamRequest(prefConfig, hdr = hdrStream, metered = metered.metered)
            requestedBitrateKbps = request.bitrateKbps
            DiagLog.i("Stream", "Network meteredState=$metered launchBitrateKbps=${request.bitrateKbps}")
            if (metered.metered) runOnUiThread { DelosToast.show(this, getString(R.string.conn_metered), DelosToast.LONG) }
            loader?.setMessage(target.appName)
            val host = target.host
            val transport = LinuxGameStreamTransport(
                host.addresses.first(), host.port, LinuxClientIdentity(filesDir.toPath()),
                pinnedServerCertificate = target.certificate, initialHttpsPort = host.httpsPort,
            )
            synchronized(lock) {
                if (finishing) {
                    transport.close()
                    throw StartLeft("the PC's pairing check")
                }
                this.transport = transport
            }
            val session = streamStart.run {
                goOn("the PC's pairing check")
                serverCommands = transport.serverCommands(transport.pairedServerInfo())
                goOn("the app list")
                val requested = LinuxGameStreamTransport.GameStreamApp(target.appId, 0, target.appName, target.appUuid, false)
                // A PC may list both of its Remote Input entries under one title: their UUID tells them apart
                val app = SelectedApplication.verify(requested, transport.appList(), nameLookup = !isInputOnly)
                // The game is launched (and a running one quit, below) only for a stream the player still wants
                goOn("the game's launch")
                // The shell asked the player before a game that replaces a running one (GameLauncher): the running game is quit, but
                // never for Remote Input, which starts beside it
                transport.prepareSession(app, request, NativeMoonlightCore.launchQueryParameters(),
                    LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH)
            }
            serverAppVersion = session.serverAppVersion
            val permission = transport.permission
            goOn("the connection")
            // The HDR stream window stays the stream's and shows the PC's SDR picture
            if (request.hdr && !session.request.hdr) {
                DiagLog.i("Stream", "The PC cannot encode HDR (codec modes 0x${session.serverCodecModeSupport.toString(16)}): the stream is SDR") // l10n-ignore
                if (!prefConfig.disableWarnings) runOnUiThread {
                    DelosToast.show(this, getString(R.string.conn_hdr_unsupported_host), DelosToast.LONG)
                }
            }
            val address = host.addresses.first()
            val streamingLocation = LinuxRemoteRoute.location(address, host.port)
            DiagLog.i("Stream", "Starting ${session.app.name} on ${host.displayName}, engine: native (DELOS window): " + // l10n-ignore
                "${request.width}x${request.height} ${request.framesPerSecond} FPS (stream ${request.streamFramesPerSecond}) " + // l10n-ignore
                "${request.bitrateKbps} kbps") // l10n-ignore
            val av1Decodable = prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 &&
                NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_AV1_MAIN8)
            startWarnings(prefConfig, av1Decodable, hdr, pyroWave).forEach { warning ->
                runOnUiThread { DelosToast.show(this, getString(warning), DelosToast.LONG, ToastKind.WARNING) }
            }
            val started = NativeMoonlightConnection(
                session, request, supportedVideoFormats(prefConfig, av1Decodable, if (hdrStream) hdr else HdrSupport.NONE, pyroWave), preferHardwareDecoder = true,
                selectedPresentation = when {
                    isInputOnly -> NativeMoonlightConnection.NO_PICTURE
                    hdrStream -> HDR_PRESENTATION
                    else -> PRESENTATION
                }, listener = this, renderer = renderer,
                streamingLocation = streamingLocation,
            )
            synchronized(lock) {
                if (finishing) {
                    started.close("the stream ended before it connected")
                    throw StartLeft("the connection")
                }
                connection = started
                connecting = true
            }
            started.inputUsed = inputPermission::used
            val result = try { started.startBlocking(address) } finally { connecting = false }
            if (result != 0) runOnUiThread { failToStart(null, result, null) } else inputPermission.streamStarted(permission)
        } catch (failure: Exception) {
            startEnded(failure, "The stream did not start", intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty()) // l10n-ignore
        }
    }

    /** Opens once the stream is left, so a start that waits for the PC ends at once. */
    private val left = java.util.concurrent.CountDownLatch(1)

    private val streamStart = StreamStart(
        wanted = { !finishing },
        portsBlocked = portsBlocked,
        waiting = { failure ->
            DiagLog.i("Stream", "The PC does not answer yet (${failure.javaClass.simpleName}); asking it again in ${StreamStart.RETRY_DELAY_MS / 1000} s") // l10n-ignore
            loader?.setMessage(getString(R.string.unlocking_or_starting))
        },
        pause = { left.await(it, java.util.concurrent.TimeUnit.MILLISECONDS) },
    )

    /** The stream was left (the player's Cancel, DELOS closing) while it started: its start stops before [step]. */
    private class StartLeft(val step: String) : Exception(step)

    /** Stream thread: the start goes on to [step] only while the stream is wanted. */
    private fun goOn(step: String) {
        if (finishing) throw StartLeft(step)
    }

    /**
     * The start ended with [failure] (stream thread): a stream that was left stops quietly, the start's step or the request its
     * closed transport broke in the log; any other failure of [name]'s start is logged as [what] and shows the result overlay.
     */
    private fun startEnded(failure: Exception, what: String, name: String) {
        if (failure is StartLeft || finishing) {
            val where = if (failure is StartLeft) "before ${failure.step}" else "in ${failure.message ?: failure.javaClass.simpleName}"
            DiagLog.i("Stream", "The stream start stopped $where: the stream was left") // l10n-ignore
            return
        }
        DiagLog.e("Stream", what, failure)
        val ports = if (failure is HostUnreachableException) MoonBridge.stringifyPortFlags(StreamStart.PORT_FLAGS, "\n") else null
        val text = StreamStart.describe(resources, name, failure, ports)
        runOnUiThread { failToStart(text) }
    }

    /**
     * The stream's frame pacing (the Frame pacing setting, Android's StreamDisplayPlanner): one implementation ([StreamPacing]) for
     * both windows, the DELOS window of an SDR stream and the HDR stream window ([hdr]), so an HDR stream paces as an SDR one does.
     * A console stream never runs Phase lock ([consolePreferences]).
     */
    private fun configureWindowPacing(hdr: Boolean, pyroWave: Boolean = false) {
        if (!hdr && (System.getenv("DELOS_VIDEO_PRESENTATION")?.let { it != PRESENTATION } == true ||
            (System.getenv("DELOS_VIDEO_PACING") ?: System.getProperty("delos.video.pacing")) == "skiko")) return
        val window = hdrWindow
        val refresh = window?.refreshHz(0f)?.roundToInt()?.takeIf { it > 0 } ?: WindowPacingMode.displayRefreshHz(host?.window)
        val preference = com.limelight.desktop.nativeapi.WindowPacingMode.forCodec(prefConfig.framePacing, pyroWave)
        val (mode, fps) = com.limelight.desktop.nativeapi.WindowPacingMode.select(preference, prefConfig.fps, refresh)
        // Android caps the PC request, but the PlayStation request still uses its discrete 30/60 FPS setting.
        if (!isConsole) prefConfig.fps = fps
        val streamFps = prefConfig.fps.roundToInt().coerceAtLeast(1)
        if (hdr && window != null) window.pace(com.limelight.desktop.nativeapi.HdrFramePacer(mode, refresh, streamFps))
        else renderer.configureWindowPacing(mode, refresh, streamFps)
        DiagLog.i("Stream", "Frame pacing: $mode at $refresh Hz, $streamFps FPS, in the ${if (hdr) "HDR stream" else "DELOS"} window") // l10n-ignore
    }

    /**
     * A PlayStation stream (DelosStreamActivity with PsConnection): the console decides the stream from the PlayStation settings, the
     * rest is the same. HDR only when this display and decoder can show it (the HDR stream window opens and takes over the launch,
     * as for a PC); otherwise the console sends SDR HEVC, or H.264 where HEVC cannot be decoded. The shared
     * PsConnection wakes the console, opens the session and hands its frames, sound and feedback to the engine ([ConsoleVideoDecoder],
     * [ConsoleAudioOutput]) and to [consoleListener]. Stream thread; a stream left meanwhile goes no further, as [connect]'s.
     */
    private fun connectPlayStation(consoleId: String) {
        try {
            goOn("the HDR check")
            val probed = if (prefConfig.enableHdr) NativeHdrPresentation.probe() else HdrSupport.NONE
            goOn("the HDR stream window")
            val offered = prefConfig.videoFormat != PreferenceConfiguration.FormatOption.FORCE_H264 && probed.main10Hevc
            val hdr = if (probed.streamable && offered) openHdrWindow(probed) else probed
            goOn("the frame pacing")
            val hdrStream = hdrWindow != null
            hdrWindow.let { window -> runOnUiThread { hdrStreamWindow = window; entrance.decided(window != null) } }
            configureWindowPacing(hdrStream)
            prefConfig.enableHdr = hdrStream
            if (prefConfig.videoFormat != PreferenceConfiguration.FormatOption.FORCE_H264 && !NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_H265)) {
                prefConfig.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264
            }
            goOn("the console's session")
            startWarnings(prefConfig, av1Decodable = false, hdr = hdr).forEach { warning ->
                runOnUiThread { DelosToast.show(this, getString(warning), DelosToast.LONG, ToastKind.WARNING) }
            }
            val started = PsConnection(applicationContext, consoleId, prefConfig)
            synchronized(lock) {
                if (finishing) throw StartLeft("the console's session")
                console = started
            }
            front.take(started)
            DiagLog.i("Stream", "Starting a PlayStation stream, engine: native (DELOS window)" + if (hdrStream) ", HDR" else "") // l10n-ignore
            val presentation = if (hdrStream) HDR_PRESENTATION else PRESENTATION
            val audio = ConsoleAudioOutput().also { consoleAudio = it }
            started.start(audio, consoleDecoder(presentation), consoleListener)
        } catch (failure: Exception) {
            startEnded(failure, "The PlayStation stream did not start", consoleName) // l10n-ignore
        }
    }

    /**
     * An XBOX stream, from a console or the cloud (DelosStreamActivity with XboxConnection): H.264 in SDR, always in the DELOS window.
     * Stream thread; a stream left meanwhile goes no further, as [connect]'s.
     */
    private fun connectXbox(target: String) {
        try {
            goOn("the frame pacing")
            runOnUiThread { entrance.decided(false) }
            configureWindowPacing(hdr = false)
            goOn("the console's session")
            // An XBOX may wake for minutes and a game of the cloud wait in a queue: a display that went to sleep would end the start
            idleInhibitor.start()
            val started = XboxStreams.connection(this, target, prefConfig, renderer)
            synchronized(lock) {
                if (finishing) throw StartLeft("the console's session")
                console = started
                playtime = XboxStreams.playtime(this, target, intent)
                cloudHours = playtime?.let { XboxStreams.hours(this, it) }
            }
            front.take(started)
            DiagLog.i("Stream", "Starting an XBOX stream, engine: native (DELOS window)") // l10n-ignore
            val audio = ConsoleAudioOutput().also { consoleAudio = it }
            started.start(audio, consoleDecoder(PRESENTATION), consoleListener)
        } catch (failure: Exception) {
            startEnded(failure, "The XBOX stream did not start", consoleName) // l10n-ignore
        }
    }

    @Volatile internal override var cloudHours: com.limelight.xbox.XboxHours? = null
        private set

    private val front = ConsoleFront()

    /** Says once for each kind of input that the PC does not allow it (NvConnection.showInputDenied). */
    private val inputPermission = com.limelight.nvstream.InputPermissions { denied -> displayTransientMessage(getString(denied.denied)) }

    private fun displayTransientMessage(message: String) {
        if (!prefConfig.disableWarnings) runOnUiThread { DelosToast.show(this, message, DelosToast.LONG) }
    }

    /** The console's decoder; null for a PC stream. */
    @Volatile private var consoleVideo: ConsoleVideoDecoder? = null

    /** A console's decoder renderer, whose arriving frame rate the stream's pacing follows. */
    private fun consoleDecoder(presentation: String) = ConsoleVideoDecoder(this, renderer) { presentation }.also { decoder ->
        consoleVideo = decoder
        renderer.pacing.arrivalFps = decoder::arrivalFps
        renderer.hdrPacer?.followArrival(decoder::arrivalFps)
    }

    /** The console's name, as the shell's launch named the stream (DelosStreamActivity's launch.pcName). */
    private val consoleName: String get() = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) ?: getString(defaultHostName(intent.streamSide()))

    /** The console connection's listener (DelosStreamActivity's NvConnectionListener for a console stream). The connection's threads. */
    private val consoleListener = object : NvConnectionListener {
        override fun stageStarting(stage: String) {
            DiagLog.i("Stream", "Connection stage: $stage") // l10n-ignore
            runOnUiThread { loader?.setMessage(getString(R.string.conn_starting) + " " + stage) }
        }

        override fun stageComplete(stage: String) = Unit

        override fun stageFailed(stage: String, portFlags: Int, errorCode: Int): Boolean {
            DiagLog.e("Stream", "$stage failed: $errorCode") // l10n-ignore
            runOnUiThread { failToStart(stage, errorCode, null) }
            return false
        }

        override fun connectionStarted() = onConnectionStarted()
        override fun connectionTerminated(errorCode: Int) = onConnectionTerminated(errorCode)
        override fun connectionStatusUpdate(connectionStatus: Int) = onStatusUpdate(connectionStatus)

        override fun displayMessage(message: String) {
            runOnUiThread { DelosToast.show(this@NativeStream, message, DelosToast.LONG) }
        }

        override fun displayTransientMessage(message: String) = this@NativeStream.displayTransientMessage(message)

        // The console's 16-bit motor strengths and triggers, its light bar, motion requests and DualSense trigger effects: the same
        // pad paths as a PC's (SDL)
        override fun rumble(controllerNumber: Short, lowFreqMotor: Short, highFreqMotor: Short) =
            onRumble(controllerNumber.toInt(), lowFreqMotor.toInt() and 0xFFFF, highFreqMotor.toInt() and 0xFFFF)
        override fun rumbleTriggers(controllerNumber: Short, leftTrigger: Short, rightTrigger: Short) =
            onRumbleTriggers(controllerNumber.toInt(), leftTrigger.toInt() and 0xFFFF, rightTrigger.toInt() and 0xFFFF)
        // A Kishi V3 Pro or V3 Pro XL plays the console's DualSense haptics as Sensa HD frames; true keeps their levels from the motors
        override fun consoleHaptics(controllerNumber: Short, pcm: ByteArray): Boolean =
            sensaWaveform(controllerNumber.toInt(), pcm, pcm.size, PS_HAPTICS_RATE)
        override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {
            DiagLog.i("Stream", "Console HDR mode " + if (enabled) "on" else "off") // l10n-ignore
        }
        override fun setMotionEventState(controllerNumber: Short, motionType: Byte, reportRateHz: Short) =
            onSetMotionEventState(controllerNumber.toInt(), motionType.toInt(), reportRateHz.toInt())
        override fun setControllerLED(controllerNumber: Short, r: Byte, g: Byte, b: Byte) =
            onSetControllerLED(controllerNumber.toInt(), r.toInt() and 0xFF, g.toInt() and 0xFF, b.toInt() and 0xFF)
        override fun setAdaptiveTriggers(controllerNumber: Short, eventFlags: Byte, typeLeft: Byte, typeRight: Byte, left: ByteArray, right: ByteArray) =
            onSetAdaptiveTriggers(controllerNumber.toInt(), eventFlags.toInt() and 0xFF, typeLeft.toInt() and 0xFF, typeRight.toInt() and 0xFF, left, right)
    }

    /**
     * Opens the HDR stream window for this stream on a computer with [support]; it shows at once and runs the whole launch
     * ([hdrWindowOnScreen]). [HdrSupport.NONE] (an SDR stream) when it cannot open. Stream thread, before the launch: the PC is asked
     * for HDR only once the window is there.
     */
    private fun openHdrWindow(support: HdrSupport): HdrSupport {
        val window = HdrStreamWindow(this, prefConfig.width, prefConfig.height,
            prefConfig.videoScaleMode ?: PreferenceConfiguration.ScaleMode.FIT, host)
        if (!window.open(prefConfig.fps.roundToInt())) {
            DiagLog.w("Stream", "The HDR stream window did not open; the stream is SDR") // l10n-ignore
            return HdrSupport.NONE
        }
        synchronized(lock) {
            if (finishing) {
                Thread(window::close, "DELOS HDR close").apply { isDaemon = true }.start()
                return HdrSupport.NONE
            }
            hdrWindow = window
        }
        DiagLog.i("Stream", "HDR: the stream window is open and takes over the launch (${support.report})") // l10n-ignore
        // A desktop: while the HDR window is still clear (its reveal), the DELOS window under it shows the launch. Losing the
        // activation to the HDR window would drop that full-screen window under the desktop's panel, which then showed through;
        // kept above it for the stream (keepAboveForHdr)
        runOnUiThread { keepAboveForHdr(true) }
        watchHdr(window)
        return support
    }

    /** When the connection started (System.currentTimeMillis), 0 before: the HDR watchdog's clock for the first frame. */
    @Volatile private var connectedAtMs = 0L

    /** The UI thread's last turn for the HDR watchdog (System.currentTimeMillis). */
    @Volatile private var uiTurnAtMs = 0L

    /**
     * The HDR stream's watchdog ([HdrWatchdog]) on its own thread while [window] is the stream's: the entrance's limits, the window
     * taking and showing the frames, and the UI thread itself (a UI thread that stops turning is logged with where it stands). A
     * stream that cannot go on ends with a result instead of a tunnel or a frozen picture for ever.
     */
    private fun watchHdr(window: HdrStreamWindow) {
        val watchdog = HdrWatchdog(noFrameMs)
        Thread({
            var shownAsked = false
            var failed = false
            var uiStallLogged = false
            uiTurnAtMs = System.currentTimeMillis()
            while (!finishing && hdrWindow === window && !failed) {
                runOnUiThread { uiTurnAtMs = System.currentTimeMillis() }
                Thread.sleep(HdrWatchdog.PERIOD_MS)
                // The stream ended while this slept: its window closes and its counters read 0, which is no missing frame
                if (finishing || hdrWindow !== window) break
                val now = System.currentTimeMillis()
                if (now - uiTurnAtMs > HdrWatchdog.UI_STALL_MS && !uiStallLogged) {
                    uiStallLogged = true
                    val awt = Thread.getAllStackTraces().entries.firstOrNull { it.key.name.startsWith("AWT-EventQueue") }
                    DiagLog.e("Stream", "HDR: the UI thread has not turned for ${(now - uiTurnAtMs) / 1000} s; it stands at " + // l10n-ignore
                        (awt?.value?.take(UI_STACK_FRAMES)?.joinToString(" < ") ?: "unknown")) // l10n-ignore
                } else if (now - uiTurnAtMs <= HdrWatchdog.UI_STALL_MS) {
                    uiStallLogged = false
                }
                val verdict = watchdog.check(HdrWatchdog.Numbers(now, entrance.overdue(now), entrance.phase, connectedAtMs,
                    window.received, window.presented, NativeHdrPresentation.refusedFrames(), window.revealed))
                when (verdict) {
                    HdrWatchdog.Verdict.Fine -> Unit
                    HdrWatchdog.Verdict.TakeAsShown -> if (!shownAsked) {
                        shownAsked = true
                        DiagLog.w("Stream", "HDR: the stream window did not show its content in time; the stream goes on in it") // l10n-ignore
                        runOnUiThread { hdrWindowOnScreen() }
                    }
                    is HdrWatchdog.Verdict.Fail -> {
                        failed = true
                        DiagLog.e("Stream", "HDR: ${verdict.reason}") // l10n-ignore
                        runOnUiThread {
                            failToStart(NativeMoonlightCore.stageName(STAGE_VIDEO_STREAM_START),
                                if (verdict.noVideo) MoonBridge.ML_ERROR_NO_VIDEO_FRAME else 0, if (verdict.noVideo) null else verdict.reason)
                        }
                    }
                }
            }
        }, "DELOS HDR watchdog").apply { isDaemon = true }.start()
    }

    /** The start failed with no result shown yet: the result overlay says so. UI thread. */
    private fun failToStart(stage: String?, errorCode: Int, details: String?) {
        val res = resources
        val failed = console
        failToStart(when {
            details != null -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_connecting), details)
            failed != null && stage != null -> failed.describeFailure(res, stage, errorCode, consoleName,
                stage.contains("video", ignoreCase = true) || errorCode == MoonBridge.ML_ERROR_NO_VIDEO_FRAME)
            else -> describeStreamFailure(res, stage, errorCode, null, false, stage?.contains("video", ignoreCase = true) == true)
        })
    }

    /** The start failed: the result overlay shows [text], unless the stream ended with a result before. UI thread. */
    private fun failToStart(text: ResultText) {
        entrance.failed()
        if (endedWithResult || finishing) return
        endedWithResult = true
        StreamOutcome.failed(this, StreamResultKind.FAILED_TO_START, text)
    }

    // NativeConnectionListener: common-c's threads

    override fun onStageStarting(stage: Int) {
        loader?.setMessage(getString(R.string.conn_starting) + " " + NativeMoonlightCore.stageName(stage))
    }

    override fun onStageComplete(stage: Int) = Unit

    override fun onStageFailed(stage: Int, errorCode: Int) {
        val name = NativeMoonlightCore.stageName(stage)
        val portFlags = MoonBridge.getPortFlagsFromStage(stage)
        val ports = if (portFlags != 0) MoonBridge.stringifyPortFlags(portFlags, "\n") else null
        DiagLog.e("Stream", "$name failed: $errorCode") // l10n-ignore
        val blocked = !finishing && portsBlocked(portFlags)
        runOnUiThread {
            if (endedWithResult || finishing) return@runOnUiThread
            endedWithResult = true
            StreamOutcome.failed(this, StreamResultKind.FAILED_TO_START,
                describeStreamFailure(resources, name, errorCode, ports, blocked, name.contains("video", ignoreCase = true)))
        }
    }

    override fun onConnectionStarted() {
        connectedFlag = true
        connectedAtMs = System.currentTimeMillis()
        idleInhibitor.start()
        DiagLog.i("Stream", "Connection started") // l10n-ignore
        // What the connection encrypts, for the log and the statistics overlay (DelosStreamActivity.connectionStarted)
        if (console == null) serverAppVersion?.let { DiagLog.i("Stream", com.limelight.diag.StreamEncryption.read(it).logLine()) }
        runOnUiThread {
            if (finishing) return@runOnUiThread
            if (entrance.connectionStarted()) loader?.dismiss()
            tellTouchControls()
            val playing = console
            if (playing != null) {
                // The pads play the console; the fingers on the stream are a PlayStation's touchpad when its settings say so, nothing on an XBOX
                val session = if (playing is PsConnection) "playstation" else "xbox" // l10n-ignore
                input.connectionStarted(session, ConsolePadSink(playing), if ((playing as? PsConnection)?.touchscreenIsTouchpad == true) TOUCH_MULTI else TOUCH_OFF)
                playtime?.let {
                    it.setConnected(true)
                    playtimeFlush.start()
                }
            } else {
                // Without a picture to point at, the touch screen is a trackpad (MouseModeController.forceTrackpad)
                input.connectionStarted(connection?.sessionId.orEmpty(), touchMode = if (isInputOnly) TOUCH_TRACKPAD else null)
                // Sync the local clipboard to the PC (DelosStreamActivity.connectionStarted)
                clipboardSync.handleFocusChange(true)
            }
            // Player 1 is the touch controls' too from now on (ControllerHandler's active mask)
            touchControls?.takeIf { it.isShown }?.show()
        }
        // An HDR stream's first frame is the HDR watchdog's (watchHdr): its frames never reach the DELOS window's renderer
        if (hdrWindow == null) watchFirstFrame()
        synchronized(lock) {
            if (streaming && prefConfig.preventPacketLoss && !packetLossKeepAlive.isRunning) packetLossKeepAlive.start()
        }
    }

    /**
     * The connection runs, but a decoder that rejects every frame, or a window that cannot draw them, would leave the player in front of a black stream: with no
     * frame on screen [noFrameMs] after the connection started, the start fails with Android's result for a video decoder that
     * could not start (a failed video stage, describeStreamFailure's decoder sentence). The connection's own watchdog only covers
     * the network (ML_ERROR_NO_VIDEO_TRAFFIC, ML_ERROR_NO_VIDEO_FRAME). After Lee's (@waspsoton) NO_VIDEO readiness rule. An
     * input-only stream has no picture and stays ([noFrameEndsStream]). The time a window cannot draw in does not count ([FirstFrameLimit]).
     */
    private fun watchFirstFrame() {
        val limit = FirstFrameLimit(noFrameMs, nowMs())
        javax.swing.Timer(minOf(FirstFrameLimit.PERIOD_MS, noFrameMs / 4).toInt()) { tick ->
            val decoded = renderer.renderCounters().delivered
            if (!noFrameEndsStream(isInputOnly, connectedFlag, loaderShowing, endedWithResult, finishing, renderer.hasDrawnFrame)) {
                (tick.source as javax.swing.Timer).stop()
            } else if (limit.over(nowMs(), decoded > 0, windowDraws())) {
                (tick.source as javax.swing.Timer).stop()
                DiagLog.e("Stream", "No video frame was shown ${noFrameMs / 1000} s after the connection started ($decoded decoded)") // l10n-ignore
                failToStart(NativeMoonlightCore.stageName(STAGE_VIDEO_STREAM_START), MoonBridge.ML_ERROR_NO_VIDEO_FRAME, null)
            }
        }.start()
    }

    private fun nowMs() = System.nanoTime() / 1_000_000

    @Volatile private var windowDrewAtMs = 0L

    /** The DELOS window drew a frame of the stream's layer ([StreamLayer]). */
    fun windowDrew() { windowDrewAtMs = nowMs() }

    /** Whether the window is in front and draws: only then can a picture get on the screen. UI thread. */
    private fun windowDraws(): Boolean = windowSeen?.invoke() ?: (host?.window?.let { it.isInFront && nowMs() - windowDrewAtMs < WINDOW_DRAWS_MS } != false)

    override fun onConnectionTerminated(errorCode: Int) {
        idleInhibitor.close()
        playtime?.setConnected(false)
        val ended = console
        val portFlags = if (ended == null) MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode) else 0
        val blocked = ended == null && !finishing && portsBlocked(portFlags)
        runOnUiThread {
            if (endedWithResult || finishing) return@runOnUiThread
            // The player is on his way out: what a console's stream says in that moment is no news
            if (playerLeaving && isConsole) return@runOnUiThread
            endedWithResult = true
            DiagLog.e("Stream", "Connection terminated: $errorCode") // l10n-ignore
            // An unexpected end shows the result overlay, the PC ending the session normally a toast (docs/GUI.md, "Stream exits")
            if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                val ports = if (portFlags != 0) MoonBridge.stringifyPortFlags(portFlags, "\n") else null
                StreamOutcome.failed(this, StreamResultKind.CONNECTION_LOST, ended?.describeEnd(resources, errorCode)
                    ?: describeStreamFailure(resources, null, errorCode, ports, blocked, false))
            } else {
                StreamOutcome.hostClosed(this)
            }
        }
    }

    override fun onStatusUpdate(status: Int) {
        DiagLog.i("Stream", "Connection quality: " + if (status == MoonBridge.CONN_STATUS_POOR) "poor" else "okay") // l10n-ignore
        runOnUiThread {
            // Without a picture there is no bitrate to lower
            if (!finishing) connectionWarning.statusChanged(status, prefConfig.bitrate, prefConfig.disableWarnings || isInputOnly, isConsole, cloud = console?.leavingQuits == true)
        }
    }

    /** The PC's rumble through the rumble feel and intensity, as Android's RumblePlayback ([PadRumble]). */
    private val rumble = com.limelight.desktop.input.PadRumble(
        profile = { if (prefConfig.rumbleTranslatorEnabled) prefConfig.rumbleProfile else com.limelight.utils.RumbleTranslator.ORIGINAL },
        intensity = { prefConfig.controllerRumbleIntensity },
        clock = com.limelight.shell.platform.SystemClock::uptimeMillis,
        schedule = { delay, action -> RUMBLE_TIMER.schedule(action, delay, java.util.concurrent.TimeUnit.MILLISECONDS) },
        motors = { number, low, high, left, right ->
            // A Razer Kishi's motors are behind its own haptics interface, not SDL's rumble (Android: ControllerHandler.rumbleTransport)
            // and a wired DualSense with the Haptic feel plays it on its voice coils (ControllerHandler.synthesizeRumble)
            if (!kishi.rumble(SdlController.padIds(number), low, high) && !voiceCoils.rumble(number, low, high)) {
                SdlController.rumble(number, low, high, RUMBLE_MS)
            }
            SdlController.rumbleTriggers(number, left, right, RUMBLE_MS)
        },
    )

    /** A wired Razer Kishi V3 Pro (XL): its haptics interface through hidraw (Android's RazerHapticsOutput). */
    private val kishi = com.limelight.desktop.input.RazerHapticsHidraw(onDead = {
        com.limelight.utils.DelosToast.show(app, R.string.razer_haptics_dead_toast, com.limelight.utils.DelosToast.LONG,
            com.limelight.utils.ToastKind.WARNING)
    })

    /** A wired DualSense's voice coils: the PC's waveform haptics and the Haptic rumble feel (Android: ControllerHandler). */
    private val voiceCoils = com.limelight.desktop.input.PadVoiceCoils(
        pcStream = { !isConsole },
        hapticFeel = { prefConfig.rumbleTranslatorEnabled && prefConfig.rumblePreset == com.limelight.utils.RumblePresets.HAPTIC },
        usbEnabled = { prefConfig.dualSenseUsb },
        voiceCoilPad = SdlController::voiceCoilPad,
        present = SdlController::voiceCoilPadPresent,
        open = { LinuxDualSenseHaptics.open() },
        // DualSenseController.selectAudioHaptics: a motor stop hands the actuators back to the audio (SDL's PS5 driver)
        motorStop = { number -> SdlController.rumble(number, 0, 0, RUMBLE_MS) },
    )

    override fun onControllerHaptics(controllerNumber: Int, pcm: ByteArray, frames: Int) {
        // Not a wired DualSense: a Kishi V3 Pro or V3 Pro XL plays it as Sensa HD frames (Android: handleControllerHaptics, handleSensaHaptics)
        if (!voiceCoils.native(controllerNumber, pcm, frames) && frames > 0) {
            sensaWaveform(controllerNumber, pcm, frames * 4, VIBEPOLLO_HAPTICS_RATE)
        }
    }

    /** How much of the PC stream's sound waits; a console's is PsConnection's own. The core's audio thread uses it once the sound opened. */
    @Volatile private var audioCatchUp: StreamAudioCatchUp? = null

    override fun onAudioSetup(sampleRate: Int, channels: Int) {
        audioCatchUp = StreamAudioCatchUp(sampleRate, channels)
    }

    override fun onAudioArrived(pendingMs: Int): Boolean = audioCatchUp?.takes(pendingMs) ?: true

    override fun onAudioPacket(pcm: ShortArray, backlogMs: Float, blockMs: Float, ranDry: Boolean): ShortArray =
        audioCatchUp?.play(pcm, backlogMs, blockMs, ranDry) ?: pcm

    override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) {
        if (!prefConfig.enableRumble) return
        rumble.rumble(controllerNumber, lowFrequency, highFrequency)
    }

    override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) {
        if (!prefConfig.enableRumble) return
        rumble.triggers(controllerNumber, left, right)
    }

    /**
     * DualSense haptics PCM for pad [controllerNumber] as a Kishi V3 Pro or V3 Pro XL's Sensa HD frames at the controller rumble strength
     * (Android: ControllerHandler.handleSensaHaptics); false when rumble is off or the pad is not an open XL.
     */
    internal fun sensaWaveform(controllerNumber: Int, pcm: ByteArray, bytes: Int, sampleRate: Int): Boolean {
        if (!prefConfig.enableRumble) return false
        val played = kishi.waveform(SdlController.padIds(controllerNumber), pcm, bytes, sampleRate, prefConfig.controllerRumbleIntensity)
        if (played && !sensaRouteLogged) {
            sensaRouteLogged = true
            DiagLog.i("Rumble", "DualSense haptics ($sampleRate Hz) for controller $controllerNumber play as Kishi Sensa HD frames, " + // l10n-ignore
                "controller intensity ${prefConfig.controllerRumbleIntensity} %") // l10n-ignore
        }
        return played
    }

    @Volatile private var sensaRouteLogged = false

    // The host asks for a pad's motion (DelosStreamActivity.setMotionEventState → ControllerHandler.handleSetMotionEventState)
    override fun onSetMotionEventState(controllerNumber: Int, motionType: Int, reportRateHz: Int) {
        SdlController.setMotionEventState(controllerNumber, motionType, reportRateHz)
    }

    // The host's DualSense light bar and adaptive triggers (DelosStreamActivity.setControllerLED / setAdaptiveTriggers), through SDL
    override fun onSetControllerLED(controllerNumber: Int, r: Int, g: Int, b: Int) = SdlController.setLed(controllerNumber, r, g, b)

    override fun onSetAdaptiveTriggers(controllerNumber: Int, eventFlags: Int, typeLeft: Int, typeRight: Int, left: ByteArray, right: ByteArray) =
        SdlController.setAdaptiveTriggers(controllerNumber, eventFlags, typeLeft, typeRight, left, right)

    // The end of the stream

    /**
     * Ends the stream's part of the window (Activity.finish): input stops, the connection stops on its own thread and the host shows
     * the shell. Every way out comes here once.
     */
    override fun finish() {
        val stopping: NativeMoonlightConnection?
        val stoppingConsole: ConsoleConnection?
        val openTransport: LinuxGameStreamTransport?
        synchronized(lock) {
            if (finishing) return
            finishing = true
            left.countDown()
            stopping = connection
            stoppingConsole = console
            openTransport = transport
            connection = null
            transport = null
        }
        connectedFlag = false
        idleInhibitor.close()
        packetLossKeepAlive.stop()
        playtimeFlush.stop()
        playtime?.end()
        cloudHours?.end()
        logAbSummary()
        // The frame budget measured by the DELOS output becomes the device's result for the Settings notes (FrameBudget); nothing
        // was shown during the stream
        renderer.delosOutput?.recordFrameBudget(app)
        // What the HDR window took per shown frame is the base cost Settings counts for HDR streams (GpuFit)
        hdrWindow?.meanRenderMs?.let { com.limelight.shell.settings.GpuFitStore(app).recordBase(true, it) }
        // The HDR stream window keeps its last picture until the DELOS window under it shows what follows the stream, then goes clear
        // and leaves (the reverse of its opening); it closes on the stop thread, after the connection (its frames stop)
        val closingHdrWindow = synchronized(lock) { hdrWindow.also { hdrWindow = null } }
        closingHdrWindow?.hold()
        // An HDR stream's game shows only in its HDR window: the DELOS window draws none of its pictures (DELOS-linux#7)
        if (closingHdrWindow != null) {
            DiagLog.i("Stream", "HDR: the DELOS window drew ${renderer.renderCounters().composeDrawCallbacks} stream pictures") // l10n-ignore
        }
        touchControlsHere.end()
        input.stop()
        rumble.stop()
        voiceCoils.stop()
        kishi.close()
        // The panel's own brightness again (Android's window brightness ends with the stream window), and the zoom kept for the next
        // stream when the user keeps it (StreamPointerHandler.saveZoomAndPan)
        backlight?.let { light -> Thread({ light.restore() }, "DELOS backlight").apply { isDaemon = true }.start() }
        if (prefConfig.rememberZoomPan) {
            (if (isConsole) consoleSettings() else com.limelight.shell.platform.PreferenceManager.getDefaultSharedPreferences(this)).edit()
                .putFloat("number_zoom_scale", panZoom.scale)
                .putFloat("number_pan_offset_x", panZoom.x)
                .putFloat("number_pan_offset_y", panZoom.y)
                .apply()
        }
        val quit = quitOnStop
        val fetchClipboard = clipboardOnStop
        val appName = intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty()
        val session = this
        // Stop does network I/O for a few hundred ms (NvConnection.stop on Android's stop thread): off the UI thread. A new stream
        // connects only once it is over, Quit game's retries included (StreamStops).
        val stop = StreamStops.begin()
        Thread({
            try {
                if (fetchClipboard && openTransport != null) clipboardSync.getClipboardNow(clipboardHttp(openTransport))
                if (stopping != null) slowStopWarning(STOP_WARN_MS, { DiagLog.w("Stream", it) }) { stopping.close("the stream ended") }
                // A console session ends (in rest mode after the menu's Quit: PsConnection.restOnStop); the console keeps no game to quit
                if (stoppingConsole != null) slowStopWarning(STOP_WARN_MS, { DiagLog.w("Stream", it) }) { stoppingConsole.stop() }
                closingHdrWindow?.close()
                if (quit && openTransport != null) quitGame(openTransport, appName)
            } finally {
                StreamExit.quitEnded(session)
                runCatching { openTransport?.close() }
                stop.end()
            }
        }, "DELOS stream stop").apply { isDaemon = true }.start()
        runOnUiThread {
            menu?.release()
            menu = null
            loader = null
            // A loader that was never drawn did not reset the handoff: a later PlayStation launch would take it for the shell's
            if (launchClock != 0L && com.limelight.shell.ui.LaunchHandoff.startedAt == launchClock) com.limelight.shell.ui.LaunchHandoff.reset()
            stats = null
            DelosToastOverlay.detach(session)
            VolumeHud.detach(session)
            onEnded(session)
            if (closingHdrWindow != null) {
                val handOver: () -> Unit = {
                    closingHdrWindow.hide()
                    keepAboveForHdr(false)
                    // The HDR window had the focus: the DELOS window takes it back, or its keys, pads and volume dial stay dead
                    host?.window?.let { it.toFront(); it.requestFocus() }
                }
                if (!showDelosWindow(handOver)) javax.swing.Timer(HDR_EXIT_HANDOVER_MS) { handOver() }.apply { isRepeats = false }.start()
            }
        }
    }

    /** Quit game after the stop ([QuitTries]); the result is a toast of the app, as DelosStreamActivity's stop thread shows it. */
    private fun quitGame(transport: LinuxGameStreamTransport, appName: String) {
        DiagLog.i(QuitLog.TAG, "Quit from the stream menu") // l10n-ignore
        val result = QuitTries.run { transport.quitApp(NvHTTP.QUIT_READ_TIMEOUT_STREAM_END) }
        val message = if (result.quit) getString(R.string.applist_quit_success) + " " + appName
            else result.refusal ?: getString(R.string.stream_quit_failed, appName)
        java.awt.EventQueue.invokeLater { DelosToast.show(app, message, DelosToast.LONG, if (result.quit) ToastKind.SUCCESS else ToastKind.ERROR) }
    }

    /**
     * The menu's Disconnect, after its exit portal has brought the shell back: the game keeps running on the PC. With smart clipboard
     * sync the PC's clipboard comes over first (DelosStreamActivity.disconnect), before the connection closes.
     */
    override fun disconnect() {
        if (prefConfig.smartClipboardSync) clipboardOnStop = true
        finish()
    }

    /**
     * The stream's window lost or gained the focus (DelosStreamActivity.handleFocusChange). During an HDR stream two windows are the
     * stream: the HDR stream window has the focus while it shows, and the focus moving between it and the DELOS window is no leaving
     * of the stream. The stream has the focus while either window has it ([hdrFocusChanged]): smart clipboard sync follows that, a
     * moment after the last change, so a focus handed from one window to the other changes nothing. A console hears the microphone only
     * while the stream has it ([ConsoleFront]). UI thread.
     */
    fun handleFocusChange(hasFocus: Boolean): Boolean {
        if (hdrWindow != null) {
            hdrFocusCheck.restart()
            return false
        }
        input.focusChanged(hasFocus)
        front.changed(hasFocus)
        return clipboardSync.handleFocusChange(hasFocus)
    }

    /** The HDR stream window's focus changed ([HdrStreamWindow.focused]); what the PC holds is let go when it is lost. UI thread. */
    fun hdrFocusChanged(focused: Boolean) {
        if (!focused) input.focusLost()
        hdrFocusCheck.restart()
    }

    /** Whether the stream had the focus when it was last looked at during an HDR stream. UI thread. */
    private var hdrStreamFocused = true

    private val hdrFocusCheck by lazy {
        javax.swing.Timer(FOCUS_SETTLE_MS) {
            // gamescope sends input only to the app it focuses, whatever AWT or SDL report: its own focus decides there (LinuxInput)
            val focused = if (NativeHdrPresentation.gamescope) com.limelight.desktop.input.GamescopeFocus.focused
            else hdrWindow?.focused == true || host?.window?.isFocused == true
            if (focused == hdrStreamFocused || hdrWindow == null) return@Timer
            hdrStreamFocused = focused
            DiagLog.i("Window", if (focused) "HDR stream: focus back in DELOS" else "HDR stream: focus left DELOS") // l10n-ignore
            input.focusChanged(focused)
            front.changed(focused)
            clipboardSync.handleFocusChange(focused)
        }.apply { isRepeats = false }
    }

    /**
     * DELOS went to the background without the player leaving a console stream (DelosStreamActivity.onPause and onStop): its session
     * is kept for a while (PsConnection.parkOnStop, PsSessionPark, #121) and the stream ends; starting the console again, or DELOS
     * coming back ([com.limelight.desktop.LinuxShell.resumeParkedConsole]), takes it back. A PC stream is not parked. UI thread.
     */
    fun park() {
        // An XBOX session cannot be kept (ConsoleConnection.parkOnStop): it goes on like a PC stream, or Steam's menu would end a game of the cloud
        if (psConsoleId == null || finishing) return
        // The player's choice to leave counts while its portal still plays: that session ends, or DELOS would open it again by itself
        DiagLog.i("Stream", "DELOS went to the background: the console session ${if (playerLeaving) "ends, as chosen" else "is kept"}") // l10n-ignore
        console?.parkOnStop = !playerLeaving
        finish()
    }

    /** The menu's Quit game, after its exit portal: the game is quit once the stream has stopped. */
    override fun quitWithoutAsking() {
        quitOnStop = true
        StreamExit.quitStarted(this)
        finish()
    }

    /** Ctrl+Alt+Shift+Q (StreamKeyHandler's quit, Activity.finish on Android): back to the shell at once, the game keeps running. */
    fun quitShortcut() {
        if (finishing) return
        startActivity(StreamOutcome.homeIntent(this))
        finish()
    }

    override fun blockInput() = input.block()

    /** The player chose to leave; the portal plays before the stream is stopped. UI thread. */
    private var playerLeaving = false

    override fun playerLeaves(quit: Boolean) {
        playerLeaving = true
        if (quit) {
            quitOnStop = true
            StreamExit.quitStarted(this)
        }
        blockInput()
    }

    override fun tapGuide() = input.tapGuide()

    /** Writes the time played so far (DelosStreamActivity's flush): a crash loses no more than this. */
    private val playtimeFlush = javax.swing.Timer(PLAYTIME_FLUSH_MS) { playtime?.flush() }

    override fun setRuntimeBitrate(kbps: Int): Int {
        // A console keeps its bitrate (PsConnection throws FileNotFoundException: the menu says the host does not support it)
        console?.let { return it.setRuntimeBitrate(kbps) }
        val open = synchronized(lock) { transport } ?: throw IllegalStateException("The stream is not connected")
        return open.setRuntimeBitrate(kbps).also { requestedBitrateKbps = it }
    }

    /**
     * Changes only the console picture's local geometry, without restarting the console stream or its decoder, and keeps it in the
     * console's settings (DelosStreamActivity.setConsoleVideoScaleMode). UI thread.
     */
    override fun setConsoleVideoScaleMode(mode: PreferenceConfiguration.ScaleMode) {
        if (!isConsole) return
        prefConfig.videoScaleMode = mode
        scaleMode = mode
        consoleSettings().edit().putString("list_video_scale_mode", mode.name.lowercase(java.util.Locale.ROOT)).apply()
    }

    // The loader

    // The launch runs where the stream is shown: an HDR stream's loader, tunnel and arrival are in its HDR window, over the HDR picture
    override val surfaceController: StreamSurface = object : StreamSurface {
        override val isLaunchFrameReady: Boolean get() = hdrWindow?.let { it.presented > 0 } ?: renderer.hasDrawnFrame
        // MediaCodecDecoderRenderer.getLaunchVideo. This engine's decoder never starts again: it follows a new size by itself, which the
        // drawn picture tells, and the HDR metadata goes to the window
        override val launchVideo: LaunchVideo
            get() {
                val window = hdrWindow
                val frame = if (window == null) renderer.frame.value else null
                val console = consoleVideo
                return LaunchVideo(isLaunchFrameReady, (window?.presented ?: renderer.drawnFrames).toInt(), console?.source ?: LaunchSource.PC,
                    frame?.width ?: 0, frame?.height ?: 0, console?.askedWidth ?: 0, console?.askedHeight ?: 0)
            }
        // The end of the tunnel: Android's arrival pass over the video ([FfmpegVideoRenderer.arrival], or the HDR window's [HdrArrival])
        override val isLaunchArrivalReady: Boolean
            get() = hdrWindow?.arrival?.ready ?: (renderer.arrival.ready && renderer.arrival.error == null)
        override val isLaunchArrivalComplete: Boolean
            get() = hdrWindow?.arrival?.complete ?: (renderer.arrival.complete && renderer.arrival.error == null)
        override val launchArrivalError: String? get() = if (hdrWindow != null) null else renderer.arrival.error
        override fun setLaunchArrivalProgress(progress: Float) {
            hdrWindow?.arrival?.setProgress(progress) ?: renderer.arrival.setProgress(progress)
        }
        override fun reportLaunchArrivalError(error: String) {
            hdrWindow?.arrival?.reportError(error) ?: renderer.arrival.reportError(error)
        }

        // The upscaler (MediaCodecDecoderRenderer's live controls): the DELOS output runs on the DELOS window's SDR pictures and on an
        // HDR stream's window's PQ pictures (HdrDelosOutput; docs: GRAPHICS_ARCHITECTURE.md, DELOS output)
        private val output get() = renderer.delosOutput
        override val isUpscalerAvailable: Boolean get() = output != null
        override val isUpscalingRequested: Boolean get() = output?.upscalerRequested == true
        override val upscalingStatus: com.limelight.binding.video.UpscalerStatus
            get() = output?.upscalingStatus
                ?: if (isUpscalingRequested) com.limelight.binding.video.UpscalerStatus.UNAVAILABLE else com.limelight.binding.video.UpscalerStatus.OFF
        override val isSupersamplingMode: Boolean get() = output?.isSupersamplingMode() == true
        override val supersamplingLevel: Int get() = output?.supersamplingLevel ?: 1
        override fun setUpscalingEnabled(enabled: Boolean) { output?.setUpscalingEnabled(enabled) }
        override fun setUpscalingMode(mode: Int) { output?.setUpscalingMode(mode) }
        override fun setUpscalingSharpness(percent: Int) { output?.setUpscalingSharpness(percent) }
        override fun setSupersamplingLevel(level: Int) { output?.setSupersamplingLevel(level) }
        // The Neural model setting, live in SDR and HDR (MediaCodecDecoderRenderer.setPearlNet)
        override fun setPearlNet(net: Int) { output?.setPearlNet(com.limelight.preferences.PearlNet.fromIndex(net)) }
        // DELOS Tide (MediaCodecDecoderRenderer's isFrameGenAvailable, setFrameGenMultiplier): after the DELOS output, SDR and HDR
        override val isFrameGenAvailable: Boolean get() = output != null
        override val frameGenMultiplier: Int get() = output?.frameGenMultiplier ?: 1
        override fun setFrameGenMultiplier(multiplier: Int) { output?.setFrameGenMultiplier(multiplier) }
    }

    override val launchStreamParameters: String
        get() {
            val size = hdrWindow?.pictureSize() ?: renderer.frame.value?.let { IntSize(it.width, it.height) }
            return StreamLoader.parameters(resources, prefConfig, renderer.videoFormat, size?.width ?: prefConfig.width, size?.height ?: prefConfig.height)
        }

    override val isLoaderCancellable: Boolean get() = loader?.cancellable == true && !endedWithResult

    /** The loader is on screen: its view takes the touches, so no swipe opens the menu (DelosStreamActivity.dispatchTouchEvent). */
    val loaderShowing: Boolean get() = loader != null

    /** Ends only this client's attempt in any phase of the loader; the game on the PC keeps running. UI thread. */
    override fun cancelLoader() {
        val current = loader ?: return
        if (!isLoaderCancellable || !current.requestCancel()) return
        endedWithResult = true
        blockInput()
        StreamOutcome.cancelled(this)
    }

    override fun onStreamLoaderGone() {
        loader = null
        // The arrival has handed over to the stream's picture: the statistics overlay appears (DelosStreamActivity.onStreamLoaderGone)
        stats?.onStreamArrived()
        entrance.arrived()
        showsInputOnly = isInputOnly && connectedFlag
    }

    /**
     * The HDR stream window shows its content ([HdrStreamWindow.onScreen]): the DELOS window under it shows nothing of the stream from
     * now on, and a waiting loader opens onto the stream there ([HdrEntrance]). UI thread.
     */
    fun hdrWindowOnScreen() {
        if (hdrWindow == null || finishing) return
        if (!entrance.onScreen) DiagLog.i("Stream", "HDR: the stream window shows the launch (${hdrWindow?.received ?: 0} frames taken)") // l10n-ignore
        if (entrance.shown()) loader?.dismiss()
        hideDelosWindow()
    }

    /**
     * gamescope shows one window of an app, the focused one: while the HDR stream window shows, the DELOS window is taken off the screen
     * so it never competes for that (and draws nothing meanwhile); [showDelosWindow] brings it back before the HDR window leaves. A
     * desktop keeps it, under the HDR window: hiding and showing it would be animated there. UI thread.
     */
    private fun hideDelosWindow() {
        if (delosWindowHidden || !NativeHdrPresentation.gamescope) return
        val window = host?.window ?: return
        delosWindowHidden = true
        window.isVisible = false
        DiagLog.i("Window", "HDR stream: the DELOS window is hidden while the HDR stream window shows (gamescope)") // l10n-ignore
    }

    /**
     * Brings the hidden DELOS window back at the stream's end and runs [then] (the HDR window leaves) once it has drawn: shown again,
     * it still has the picture of the moment it was hidden (the launch tunnel), and gamescope shows the newest mapped window of the
     * app at once. Fully transparent, it is no window gamescope shows or focuses ([X11Opacity]), so the HDR window's last picture
     * stays until the DELOS window has drawn [EXIT_FRESH_FRAMES] pictures; then it turns opaque. False when the window was not
     * hidden (a desktop). UI thread.
     */
    private fun showDelosWindow(then: () -> Unit): Boolean {
        if (!delosWindowHidden) return false
        delosWindowHidden = false
        val window = host?.window ?: return false
        val veiled = X11Opacity.set(window, transparent = true)
        window.isVisible = true
        WindowFrames.after(window, EXIT_FRESH_FRAMES, EXIT_DRAW_WAIT_MS) {
            if (veiled) X11Opacity.set(window, transparent = false)
            then()
        }
        return true
    }

    /** The DELOS window above the desktop's panels while an HDR stream window is open (a desktop only; gamescope hides it). UI thread. */
    private fun keepAboveForHdr(above: Boolean) {
        if (NativeHdrPresentation.gamescope) return
        val window = host?.window ?: return
        if (window.isAlwaysOnTop != above) window.isAlwaysOnTop = above
    }

    /** The DELOS window is off the screen for the HDR stream window ([hideDelosWindow]). UI thread. */
    private var delosWindowHidden = false

    // The stream menu

    override fun toggleHUD() {
        val panel = stats ?: return
        // The stream menu's Overlay goes round full → compact → off (DelosStreamActivity.toggleHUD)
        if (!prefConfig.enablePerfOverlay) {
            prefConfig.enablePerfOverlay = true
            prefConfig.enablePerfOverlayLite = false
        } else if (!prefConfig.enablePerfOverlayLite) {
            prefConfig.enablePerfOverlayLite = true
        } else {
            prefConfig.enablePerfOverlay = false
        }
        panel.setCompact(prefConfig.enablePerfOverlayLite)
        panel.setEnabled(prefConfig.enablePerfOverlay)
        // Kept for the next streams: a console stream in its console's settings, which its next stream reads; a PC stream as this
        // game's own value, the profile only without a game (MenuSaveRule)
        if (isConsole) {
            consoleSettings().edit()
                .putBoolean("checkbox_enable_perf_overlay", prefConfig.enablePerfOverlay)
                .putBoolean("checkbox_enable_perf_overlay_lite", prefConfig.enablePerfOverlayLite)
                .apply()
        } else com.limelight.shell.settings.MenuSaveRule.save(this, linkedMapOf<String, Any>(
            "checkbox_enable_perf_overlay" to prefConfig.enablePerfOverlay,
            "checkbox_enable_perf_overlay_lite" to prefConfig.enablePerfOverlayLite,
        ))
    }

    /**
     * The More row's keyboard (DelosStreamActivity.toggleKeyboard opens Android's system one): a desktop has none, so under Steam it is
     * Steam's on-screen keyboard (steam://open/keyboard, the one Steam+X opens), else the Delos keyboard.
     */
    override val systemKeyboard: SystemKeyboard = if (SteamClient.running()) SystemKeyboard.STEAM else SystemKeyboard.DELOS

    override fun toggleKeyboard() {
        if (systemKeyboard == SystemKeyboard.STEAM && SteamClient.open(STEAM_KEYBOARD)) return
        toggleFullKeyboard()
    }

    override val isFullKeyboardShown: Boolean get() = input.keyboard.shown

    /** The menu's Keyboard tile (DelosStreamActivity.toggleFullKeyboard): the Delos keyboard over the stream. */
    override fun toggleFullKeyboard() = input.keyboard.toggle()

    /** Saves the stream picture (DelosStreamActivity.captureScreenshot): the video only, into Pictures/DELOS ([StreamScreenshot]). */
    override fun captureScreenshot(onPicture: (StreamBitmap, StreamRect) -> Unit, onResult: (Boolean) -> Unit) {
        val hdr = hdrWindow ?: return StreamScreenshot.capture(renderer, onPicture, onResult)
        StreamScreenshot.captureHdr({ hdr.pictureRect(prefConfig.videoScaleMode ?: PreferenceConfiguration.ScaleMode.FIT) }, onPicture, onResult)
    }

    override fun sendClipboard(force: Boolean): Boolean = clipboardSync.sendClipboard(force)
    override fun getClipboard(delay: Int): Boolean = clipboardSync.getClipboard(delay)

    private val clipboardSync by lazy {
        StreamClipboardSync(prefConfig, object : StreamClipboardSync.Host {
            override fun httpConn(): StreamClipboardSync.ClipboardHttp? =
                synchronized(lock) { transport?.takeIf { !finishing } }?.let(::clipboardHttp)
            override fun isConnected() = connectedFlag && !finishing
            override fun getString(id: Int) = this@NativeStream.getString(id)
            // After the stream's end its toast host is gone: the app's shows it
            override fun showToast(text: String, kind: ToastKind) =
                runOnUiThread { DelosToast.show(if (finishing) app else this@NativeStream, text, DelosToast.SHORT, kind) }
        })
    }

    private fun clipboardHttp(transport: LinuxGameStreamTransport) = object : StreamClipboardSync.ClipboardHttp {
        override fun getClipboard() = transport.getClipboard()
        override fun sendClipboard(content: String) = transport.sendClipboard(content)
    }

    /**
     * Presses [keys] together on the PC, each after the ones before it with their modifiers held, and lets them go in reverse order
     * [KEY_UP_DELAY_MS] later (StreamKeyHandler.sendKeys).
     */
    override fun sendKeys(keys: ShortArray) {
        val live = liveConnection ?: return
        var modifiers = 0
        for (key in keys) {
            live.sendKey(key.toInt() and 0xFFFF, true, modifiers)
            modifiers = modifiers or keyModifier(key)
        }
        keyRelease.schedule({
            val open = liveConnection ?: return@schedule
            var held = modifiers
            for (key in keys.reversedArray()) {
                held = held and keyModifier(key).inv()
                open.sendKey(key.toInt() and 0xFFFF, false, held)
            }
        }, KEY_UP_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** The menu's key combinations (GameMenu.specialKeyOptions), read once for this stream. */
    private val specialKeyCombinations by lazy { SpecialKeys.combinations(this) }
    override val specialKeys: List<String> get() = specialKeyCombinations.map { it.label }
    override fun sendSpecialKey(index: Int) {
        specialKeyCombinations.getOrNull(index)?.let { sendKeys(it.keys) }
    }

    /** The PC's commands from its serverinfo at the launch (Apollo's ServerCommand; the launch's serverCommands on Android). */
    @Volatile private var serverCommands: List<String>? = null
    override val serverCmds: List<String>? get() = serverCommands

    /** Runs the PC's command [cmdId] over the running connection (NvConnection.sendExecServerCmd). */
    override fun sendExecServerCmd(cmdId: Int) {
        if (liveConnection != null) MoonBridge.sendExecServerCmd(cmdId)
    }

    override val isLocalMouseCursorVisible: Boolean get() = input.localCursorVisible
    override fun toggleMouseLocalCursor() = input.toggleLocalCursor()

    /** The touchscreen mode is offered where the computer has a touch screen (the one LinuxInput registered); an input-only stream's is fixed. */
    override val mouseModeAvailable: Boolean get() = !isInputOnly && com.limelight.shell.ui.hasTouchscreen(this)
    override val activeMouseMode: Int get() = input.touchScreen.mouseMode

    /** MouseModeController.setStreamMouseMode: applies at once and is kept as this game's own value (the profile without a game). */
    override fun setStreamMouseMode(mode: Int) {
        if (!StreamTouch.isKnownMode(mode)) return
        // A new touchscreen mode leaves the pan and zoom mode (StreamPointerHandler.exitZoomMode)
        zoomMode = false
        input.setMouseMode(mode)
        com.limelight.shell.settings.MenuSaveRule.save(this, mapOf<String, Any>("mouse_mode_list" to mode.toString()))
    }

    override fun setControllerRumbleIntensity(percent: Int) {
        prefConfig.controllerRumbleIntensity = percent
    }

    /** The statistics panel's numbers of the last second (the decoder's, the drawing's and the network's). UI thread, once a second. */
    fun updateStats() {
        val live = liveConnection
        val playing = console?.takeIf { streaming }
        if (live == null && playing == null) return
        // What the pads sent the PC goes past the connection here
        SdlController.takeInputUsed().let { used ->
            if (live != null && used and SdlController.INPUT_CONTROLLER != 0) inputPermission.used(com.limelight.nvstream.input.HostInput.CONTROLLER)
            if (live != null && used and SdlController.INPUT_MOUSE != 0) inputPermission.used(com.limelight.nvstream.input.HostInput.MOUSE)
        }
        // An HDR stream's frames are drawn by the HDR stream window: its counters and timings stand for the DELOS window's
        val hdr = hdrWindow
        hdr?.counterLine()?.let { DiagLog.i("Stream", it) }
        val width: Int
        val height: Int
        val delivered: Long
        val drawn: Long
        if (hdr != null) {
            val presenter = hdr.feedStats(renderer) ?: return
            width = presenter.width
            height = presenter.height
            delivered = presenter.received
            drawn = presenter.presented
        } else {
            val frame = renderer.frame.value ?: return
            val counters = renderer.renderCounters()
            width = frame.width
            height = frame.height
            delivered = counters.delivered
            drawn = counters.composeDrawCallbacks
        }
        // A console stream: its frames' decoder numbers (NativePsMedia) and the round trip PsConnection measures on its acks
        val video = live?.videoStats() ?: NativePsMedia.videoStats()
        val rtt = if (playing != null) playing.estimatedRttInfo else runCatching { MoonBridge.getEstimatedRttInfo() }.getOrDefault(-1L)
        // A PyroWave stream's backlog window, taken with the other counters so both cover the same second
        // (MediaCodecDecoderRenderer.java:1659); it also shows the PyroWave reading
        val pyroWaveStats = live?.takeIf { renderer.videoFormat and MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE != 0 }?.takePyroWaveStats()
        // The first call only sets the window's start: there is no rate yet (unavailable, not zero)
        val window = statsWindow.next(System.nanoTime(), delivered, drawn, video) ?: return
        val stages = renderer.latency.summarize()
        val latency = stages.stage(LatencyStages.AVAILABLE_TO_DRAW)
        val onePercentLow = renderer.drawnFrameTimes.onePercentLowFps()
        val rttMs = if (rtt < 0) 0 else (rtt shr 32).toInt()
        val rttVarianceMs = if (rtt < 0) 0 else (rtt and 0xFFFFFFFFL).toInt()
        recordAb(window, latency, stages.stage(LatencyStages.DRAW), onePercentLow, rttMs, rttVarianceMs,
            video.lostFrames + (delivered - drawn))
        // The window's estimated presents (LinuxPresentTimes): the DELOS window's, or in an HDR stream its HDR window's (feedStats)
        val presents = renderer.presents.take()
        val refreshHz = renderer.presents.refreshHz.takeIf { it > 0f } ?: WindowPacingMode.displayRefreshHz(host?.window).toFloat()
        // The DELOS output's line and GPU time (DelosOutput.getScaleDescription, gpuTimeMs: the Upscaling row), SDR and HDR streams
        val output = renderer.delosOutput?.takeIf { it.active }
        // DELOS Tide's game and shown rates (MediaCodecDecoderRenderer.java:3261), null while it does not run
        val frameGenRates = output?.takeFrameGenRates()
        stats?.update(StreamStats(
            width, height, prefConfig.fps,
            window.receivedFps, window.renderingFps, codecName(renderer.videoFormat), renderer.videoFormat and MoonBridge.VIDEO_FORMAT_MASK_10BIT != 0, com.limelight.desktop.nativeapi.linuxDecoderLabel(renderer.decoderStatus.value), output?.scaleDescription,
            window.lossPercent ?: -1f, rttMs, rttVarianceMs,
            window.decodeMs ?: 0f, output?.gpuTimeMs ?: 0f, -1f, -1f, window.hostMs ?: -1f, -1f,
            onePercentLow,
            backlog = pyroWaveStats?.let { com.limelight.binding.video.PyroWaveBacklog(it, window.seconds) },
            renderLatency = latency,
            gameFps = frameGenRates?.get(0) ?: -1f, shownFps = frameGenRates?.get(1) ?: -1f,
        ).also {
            it.console = playing?.consoleStats()
            // The sound's channels while it plays (MediaCodecDecoderRenderer.java:3274 snapshot.setAudio)
            it.audio = SurroundAuto.reading(if (playing != null) consoleAudio?.playingChannels ?: 0 else live?.audioChannels() ?: 0)
            // The overlay's readings as MediaCodecDecoderRenderer.java:3243 fills them: Moonlight Qt's decode time, its frame queue delay
            // (decoded and handed over until the window began drawing it), the engine's hand-off, and from the presents the trace,
            // the presented 1 % low, judder and Render + sync; what Linux does not measure stays unavailable
            it.measurements = StreamMeasurements(
                window.incomingFps, window.decodeMs ?: -1f, -1f, window.handOffMs ?: -1f, presents?.completeToSwapMs ?: -1f, presents?.lowFps ?: -1f,
                window.receiveMbps ?: -1f, window.jitterMs ?: -1f, refreshHz, presents?.intervalsMs,
                LinuxPresentTimes.judderPerSecond(presents?.intervalsMs, frameGenRates?.get(0)?.takeIf { r -> r > 0f }?.let { r -> Math.round(r) } ?: consoleVideo?.arrivalFps ?: Math.round(prefConfig.fps)), latency?.avgMs,
                presents?.renderMs?.takeIf { r -> r >= 0f }, null, null, requestedBitrateKbps ?: prefConfig.bitrate, null,
            )
        })
    }

    // The engine A/B's log (AbStats): a sample every 5 s and a summary at the end, whether the statistics panel shows or not
    private val abWindows by lazy { AbWindows(prefConfig.fps.toDouble()) }
    private val abSummary = AbSummary()
    private val abCpu = ProcessCpu(ProcessHandle.current().pid())
    @Volatile private var abStartedNanos = 0L
    @Volatile private var abDrops = 0L
    /** The audio line next to each A/B sample: the format, packets, samples written and the peak (a silent PC shows as peak 0). */
    private val audioLog = AudioLog()

    private fun recordAb(window: StatsWindow.Window, latency: com.limelight.binding.video.StageSummary?,
                         draw: com.limelight.binding.video.StageSummary?, onePercentLow: Float,
                         rttMs: Int, rttVarianceMs: Int, drops: Long) {
        if (abStartedNanos == 0L) {
            abStartedNanos = System.nanoTime()
            abCpu.sample()
        }
        abDrops = drops
        val values = LinkedHashMap<String, Double>()
        values["receivedFps"] = window.receivedFps.toDouble()
        values["decodedFps"] = window.incomingFps.toDouble()
        values["drawnFps"] = window.renderingFps.toDouble()
        if (onePercentLow >= 0f) values["onePercentLowFps"] = onePercentLow.toDouble()
        // A metric the window could not measure is left out, never recorded as 0 (it would pull the averages down)
        window.decodeMs?.let { values["decodeMs"] = it.toDouble() }
        window.decodeQueueMs?.let { values["decodeQueueMs"] = it.toDouble() }
        window.decodeWorkMs?.let { values["decodeWorkMs"] = it.toDouble() }
        // The engine's own step after decoding (GPU conversion or CPU plane copy), which Moonlight Qt's decoding time has no part of
        window.handOffMs?.let { values["handOffMs"] = it.toDouble() }
        // The engine's frame wait: a decoded frame until the window began drawing it (avail->draw), Moonlight Qt's frame queue delay
        if (latency != null) {
            values["frameWaitMs"] = latency.avgMs.toDouble()
            values["frameWaitP95Ms"] = latency.p95Ms.toDouble()
        }
        // The draw until the window's swap returned, Moonlight Qt's rendering time (its GPU wait for the frame is in it, as is ours)
        if (draw != null) values["renderMs"] = draw.avgMs.toDouble()
        window.lossPercent?.let { values["lossPct"] = it.toDouble() }
        if (rttMs > 0) {
            values["rttMs"] = rttMs.toDouble()
            values["rttVarMs"] = rttVarianceMs.toDouble()
        }
        val sample = abWindows.add(values) ?: return
        liveConnection?.audioStats()?.let { DiagLog.i("Stream", audioLog.line(it)) }
        DiagLog.i("Stream", "Video configuration: width=${prefConfig.width} height=${prefConfig.height} fps=${prefConfig.fps} bitrateKbps=${requestedBitrateKbps ?: prefConfig.bitrate} scalePercent=${prefConfig.resolutionScaleFactor} framePacing=${prefConfig.framePacing} hdrRequested=${prefConfig.enableHdr} overlayRequested=${prefConfig.enablePerfOverlay} activeFormat=0x${renderer.videoFormat.toString(16)}")
        val counts = renderer.renderCounters()
        liveConnection?.videoStats()?.let { raw ->
            DiagLog.i("Stream", "Video counters: submitted=${raw.receivedUnits} timed=${raw.decodedUnits} decoded=${raw.outputFrames} sequenceGaps=${raw.lostFrames} composeDelivered=${counts.delivered} composeGpuDelivered=${counts.gpuDelivered} composeDrawn=${counts.composeDrawCallbacks} skipped=${counts.skippedComposeFrames}")
        }
        val cpu = abCpu.sample()
        val full = if (cpu != null) sample + ("cpuPct" to cpu) else sample
        abSummary.add(full)
        AbMetrics.log(AB_ENGINE, "sample " + AbMetrics.format(full))
    }

    /** The A/B summary of this stream, once it ran. */
    private fun logAbSummary() {
        val started = abStartedNanos
        if (started == 0L) return
        AbMetrics.log(AB_ENGINE, abSummary.line((System.nanoTime() - started) / 1e9, abDrops, abWindows.stalls))
    }

    companion object {
        /** The touchscreen modes a console stream uses (mouse_mode_list): multi-touch, its touchpad's touches, or touch disabled. */
        const val TOUCH_MULTI = 0
        const val TOUCH_OFF = 4

        /** The touchscreen mode of an input-only stream (mouse_mode_list): trackpad natural. */
        const val TOUCH_TRACKPAD = 2

        /** The engine draws into the shell's window (Compose); DELOS_VIDEO_PRESENTATION still overrides it for diagnostics. */
        const val PRESENTATION = "compose"

        /** An HDR stream's video goes to the HDR stream window ([HdrStreamWindow]), not into the shell's window. */
        const val HDR_PRESENTATION = "hdr"

        /** An A/B run's Frame pacing mode (WindowOptions.AbStreamOptions.pacing), -1 for the profile's. */
        @Volatile var abFramePacing = -1

        /** How long the focus must stay put between the DELOS and the HDR stream window before the stream counts it as moved. */
        private const val FOCUS_SETTLE_MS = 150

        /**
         * On a desktop, how long the HDR stream window keeps its last picture after the stream ended, so the DELOS window under it has
         * drawn what follows before the HDR window goes.
         */
        private const val HDR_EXIT_HANDOVER_MS = 100

        /**
         * In gamescope, the DELOS window's pictures drawn after it came back before it turns opaque ([showDelosWindow]). The first
         * one still composes the dashboard (the shell resumes as it is composed), the next ones the exit's cover and portal
         * (Shell's resume), so it turns opaque as the fourth starts, the third already on the window.
         */
        private const val EXIT_FRESH_FRAMES = 4

        /** The longest the HDR window's last picture waits for them (about 150 ms on the Steam Deck). */
        private const val EXIT_DRAW_WAIT_MS = 500

        /** A window that drew this short ago is drawing ([StreamLayer] tells every [WINDOW_DREW_MS]). */
        private const val WINDOW_DRAWS_MS = 1_000L
        const val WINDOW_DREW_MS = 250L

        /** The UI thread's stack frames the HDR watchdog logs when the UI thread stops turning. */
        private const val UI_STACK_FRAMES = 12

        /**
         * A console stream's settings as DelosStreamActivity adjusts them: a console has no host-side frame timing for Phase lock,
         * so that mode streams with the default, Lowest latency ([PsPrefs.framePacing]).
         */
        internal fun consolePreferences(prefs: PreferenceConfiguration): PreferenceConfiguration =
            prefs.apply { framePacing = PsPrefs.framePacing(framePacing) }

        /** How often the time played is written during a stream (DelosStreamActivity.PLAYTIME_FLUSH_MS). */
        private const val PLAYTIME_FLUSH_MS = 30_000

        /** How long a rumble lasts unless the PC changes it (Moonlight Qt's SDL rumble duration). */
        const val RUMBLE_MS = 30_000

        /** A console's DualSense haptics units (PsStream) and Vibepollo's (ControllerHaptics.h), in Hz. */
        private const val PS_HAPTICS_RATE = 6_000
        internal const val VIBEPOLLO_HAPTICS_RATE = 48_000

        /** Times the rumble feel's kick, slew and pulse steps ([PadRumble]). */
        private val RUMBLE_TIMER = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "DELOS rumble").apply { isDaemon = true }
        }

        /** Steam's on-screen keyboard (what Steam+X opens). */
        const val STEAM_KEYBOARD = "steam://open/keyboard"

        /** How long a combination's keys stay down (StreamKeyHandler's KEY_UP_DELAY). */
        const val KEY_UP_DELAY_MS = 25L

        /** Releases the menu's key combinations after [KEY_UP_DELAY_MS] (Android posts them to its main looper). */
        private val keyRelease = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "DELOS key release").apply { isDaemon = true }
        }

        /** The modifier flag that [key] (a Windows virtual-key code) holds for the keys after it (KeyboardTranslator.getModifier). */
        fun keyModifier(key: Short): Int = when (key.toInt()) {
            0xA0 -> 0x01 // VK_LSHIFT: MODIFIER_SHIFT
            0xA2 -> 0x02 // VK_LCONTROL: MODIFIER_CTRL
            0xA4 -> 0x04 // VK_LMENU: MODIFIER_ALT
            0x5B -> 0x08 // VK_LWIN: MODIFIER_META
            else -> 0
        }

        /** common-c's STAGE_VIDEO_STREAM_START: the stage a decoder that never shows a frame is reported under. */
        const val STAGE_VIDEO_STREAM_START = 9

        /** This engine's name in the A/B log lines. */
        const val AB_ENGINE = "native"

        /**
         * The request the PC gets (the profile's video settings, plus the audio channels, the virtual display and the gamepad mask
         * Android sends): [attachedPads] are the controllers attached now; [hdr] asks for an HDR stream (the HDR stream window is open).
         * Surround on Auto asks for what the default sink's [outputChannels] play (DelosStreamActivity.java:754, SurroundAuto).
         */
        fun streamRequest(prefs: PreferenceConfiguration, attachedPads: Int = SdlController.connectedControllers(), hdr: Boolean = false, metered: Boolean = false,
                          outputChannels: Int = SystemVolume.outputChannels): LinuxStreamRequest {
            val audio = if (prefs.audioConfigAuto) SurroundAuto.configuration(outputChannels) else prefs.audioConfiguration
            val channels = audio?.channelCount ?: 2
            return LinuxStreamRequest(
                width = prefs.width,
                height = prefs.height,
                framesPerSecond = prefs.fps.roundToInt().coerceAtLeast(1),
                bitrateKbps = if (metered) prefs.meteredBitrate else prefs.bitrate,
                resolutionScalePercent = prefs.resolutionScaleFactor,
                localAudio = prefs.playHostAudio,
                audioChannels = channels,
                audioChannelMask = audio?.channelMask ?: 0x3,
                // With the touch controls on, player 1 is always there (DelosStreamActivity's gamepad mask)
                controllerMask = SdlController.attachedGamepadMask(attachedPads, prefs.multiController) or (if (prefs.geranos) 1 else 0),
                persistController = !prefs.multiController, // DelosStreamActivity.java:775
                virtualDisplay = prefs.useVirtualDisplay,
                hdr = hdr,
                fullRange = prefs.fullRange,
                // Warp Drive and Warp 2 (StreamDisplayPlanner.java:313-315): the PC renders at twice or four times the frame rate,
                // the window shows the newest frame (their Frame pacing is minimum latency, PreferenceConfiguration.getFramePacingValue)
                streamFramesPerSecond = (prefs.fps * prefs.framePacingWarpFactor.coerceAtLeast(1)).roundToInt().coerceAtLeast(1),
            )
        }

        /**
         * Why this computer cannot decode the chosen resolution, null when it can: above 4096 pixels PC encoders and hardware
         * decoders offer no H.264, so HEVC or AV1 must be allowed (NvConnection.java:316-319), and above the decoder's own limit nothing decodes it.
         * Asked before the PC starts the game.
         */
        fun unsupportedSize(prefs: PreferenceConfiguration): Int? = when {
            prefs.width !in LinuxStreamRequest.SIZE || prefs.height !in LinuxStreamRequest.SIZE -> R.string.stream_result_decoder
            (prefs.width > 4096 || prefs.height > 4096) &&
                supportedVideoFormats(prefs) and MoonBridge.VIDEO_FORMAT_MASK_H264.inv() == 0 -> R.string.conn_above_4k_device
            else -> null
        }

        /**
         * The formats offered to the PC (DelosStreamActivity): H.264 always, HEVC unless H.264 is forced, AV1 only when it is forced
         * and this machine decodes it ([av1Decodable]). The 10-bit formats (HEVC Main10, AV1 Main10) go with HDR only: HDR on, a
         * display that shows HDR10 and a decoder with the Main10 profile ([hdr], the HDR stream window open), as on Android. PyroWave
         * when it is chosen and this computer decodes it ([pyroWave]) as PyroWaveFormats offers it: 4:2:0 always, as the fallback;
         * HDR10 with HDR on and the HDR stream window open ([hdr]'s HDR10, whatever the Main10 decoders), else 4:4:4 when chosen, as
         * Android never offers 4:4:4 with HDR.
         */
        fun supportedVideoFormats(prefs: PreferenceConfiguration, av1Decodable: Boolean = false, hdr: HdrSupport = HdrSupport.NONE,
                                  pyroWave: Boolean = false): Int {
            val willStreamHdr = prefs.enableHdr && hdr.streamable
            var formats = MoonBridge.VIDEO_FORMAT_H264
            if (prefs.videoFormat != PreferenceConfiguration.FormatOption.FORCE_H264) {
                formats = formats or MoonBridge.VIDEO_FORMAT_H265
                if (willStreamHdr && hdr.main10Hevc) formats = formats or MoonBridge.VIDEO_FORMAT_H265_MAIN10
            }
            if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && av1Decodable) {
                formats = formats or MoonBridge.VIDEO_FORMAT_AV1_MAIN8
                if (willStreamHdr && hdr.main10Av1) formats = formats or MoonBridge.VIDEO_FORMAT_AV1_MAIN10
            }
            if (pyroWave) formats = formats or PyroWaveFormats.offered(prefs.enableHdr && hdr.hdr10, prefs.pyroWaveChroma444)
            return formats
        }

        /**
         * Whether the stream opens the HDR stream window: HDR on, a display that shows HDR10 ([hdr]), and a 10-bit format offered that
         * this computer decodes: PyroWave's HDR10 when PyroWave is chosen and decodes it ([pyroWaveHdr], DelosStreamActivity keeps HDR
         * for PyroWave whatever the Main10 decoders), else HEVC or AV1 Main10 ([hdrCodecOffered]).
         */
        fun hdrWindowWanted(prefs: PreferenceConfiguration, hdr: HdrSupport, pyroWaveHdr: Boolean): Boolean =
            prefs.enableHdr && hdr.hdr10 && (pyroWaveHdr || hdr.streamable && hdrCodecOffered(prefs, hdr))

        /**
         * Whether the stream's codec choice offers a 10-bit format this computer decodes in hardware ([hdr]): HEVC Main10 unless
         * H.264 is forced, AV1 Main10 when AV1 is forced. Without one the stream is 8-bit SDR and needs no HDR stream window.
         */
        fun hdrCodecOffered(prefs: PreferenceConfiguration, hdr: HdrSupport): Boolean =
            (prefs.videoFormat != PreferenceConfiguration.FormatOption.FORCE_H264 && hdr.main10Hevc) ||
                (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && hdr.main10Av1)

        /**
         * The warnings at a stream's start, as DelosStreamActivity shows them: HDR is on but the display cannot show HDR10 (no HDR
         * stream window here: no HDR10 colour space for it, an X11 session, no presenter), or it can but the decoder has no Main10
         * profile ([hdr]) and the stream is not PyroWave's ([pyroWave], whose HDR10 its own decoder makes); AV1 is forced without a
         * decoder for it; PyroWave is chosen but this computer cannot decode it, or is chosen in 4:4:4 for an HDR stream (4:2:0 then).
         */
        fun startWarnings(prefs: PreferenceConfiguration, av1Decodable: Boolean, hdr: HdrSupport = HdrSupport.NONE,
                          pyroWave: Boolean = false): List<Int> = buildList {
            if (prefs.enableHdr && !hdr.hdr10) add(R.string.stream_warn_display_no_hdr10)
            else if (prefs.enableHdr && !pyroWave && !hdr.main10Hevc && !hdr.main10Av1) add(R.string.stream_warn_decoder_no_hdr10)
            if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !av1Decodable) add(R.string.stream_warn_no_av1_decoder)
            if (prefs.videoFormat == PreferenceConfiguration.FormatOption.PYROWAVE && !pyroWave) add(R.string.stream_warn_pyrowave_unavailable)
            if (pyroWave && prefs.enableHdr && hdr.hdr10 && prefs.pyroWaveChroma444) add(R.string.stream_warn_pyrowave_444_hdr)
        }

        fun codecName(format: Int): String = when {
            format and MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE != 0 -> "PyroWave"
            format and MoonBridge.VIDEO_FORMAT_MASK_AV1 != 0 -> "AV1"
            format and MoonBridge.VIDEO_FORMAT_MASK_H265 != 0 -> "HEVC"
            format and MoonBridge.VIDEO_FORMAT_MASK_H264 != 0 -> "H.264"
            else -> "—"
        }
    }
}

/**
 * The per-second rates of the statistics panel, from the running counters. A value the window cannot measure is null, not 0: the
 * decoding times of a window without decoded frames, the loss of a window without video traffic (the statistics rule of Lee's
 * (@waspsoton) DELOS for Linux backend).
 */
internal class StatsWindow {
    class Window(val seconds: Float, val incomingFps: Float, val renderingFps: Float, val decodeMs: Float?, val lossPercent: Float?, val receivedFps: Float,
                 val handOffMs: Float?, val receiveMbps: Float? = null, val jitterMs: Float? = null, val hostMs: Float? = null,
                 val decodeQueueMs: Float? = null, val decodeWorkMs: Float? = null)

    private var atNanos = Long.MIN_VALUE
    private var delivered = 0L
    private var drawn = 0L
    private var video = NativeMoonlightConnection.VideoStats(0, 0, 0, 0)

    /** The window since the last call; null on the first call (it only starts the window) and for a window of no time. */
    fun next(nowNanos: Long, delivered: Long, drawn: Long, video: NativeMoonlightConnection.VideoStats): Window? {
        val seconds = if (atNanos == Long.MIN_VALUE) 0f else (nowNanos - atNanos) / 1e9f
        val decodedUnits = video.decodedUnits - this.video.decodedUnits
        val received = video.receivedUnits - this.video.receivedUnits
        val lost = video.lostFrames - this.video.lostFrames
        val gaps = video.arrivalGaps - this.video.arrivalGaps
        val hostFrames = video.hostLatencyFrames - this.video.hostLatencyFrames
        val window = if (seconds <= 0f) null else Window(
            seconds = seconds,
            incomingFps = if (video.outputFrames >= 0 && this.video.outputFrames >= 0)
                (video.outputFrames - this.video.outputFrames) / seconds else (delivered - this.delivered) / seconds,
            receivedFps = received / seconds,
            renderingFps = (drawn - this.drawn) / seconds,
            decodeMs = if (decodedUnits > 0) (video.decodeNanos - this.video.decodeNanos) / decodedUnits / 1e6f else null,
            handOffMs = if (decodedUnits > 0) (video.handOffNanos - this.video.handOffNanos) / decodedUnits / 1e6f else null,
            lossPercent = if (received + lost > 0) lost * 100f / (received + lost) else null,
            // StreamReceiveWindow.drain: the video bytes as Mb/s over a window with frames, the population deviation of the gaps
            receiveMbps = if (received > 0) (video.receivedBytes - this.video.receivedBytes) * 8f / 1e6f / seconds else null,
            jitterMs = if (gaps >= 2) arrivalDeviationMs(gaps, video.arrivalGapMicros - this.video.arrivalGapMicros,
                video.arrivalGapSquares - this.video.arrivalGapSquares) else null,
            decodeQueueMs = if (decodedUnits > 0 && video.decodeQueueNanos >= 0 && this.video.decodeQueueNanos >= 0)
                (video.decodeQueueNanos - this.video.decodeQueueNanos) / decodedUnits / 1e6f else null,
            decodeWorkMs = if (decodedUnits > 0 && video.decodeWorkNanos >= 0 && this.video.decodeWorkNanos >= 0)
                (video.decodeWorkNanos - this.video.decodeWorkNanos) / decodedUnits / 1e6f else null,
            // The PC's processing time in its tenths of a millisecond (MediaCodecDecoderRenderer's host latency)
            hostMs = if (hostFrames > 0) (video.hostLatencyTenthsMs - this.video.hostLatencyTenthsMs) / 10f / hostFrames else null,
        )
        if (seconds < 0f) return null
        atNanos = nowNanos
        this.delivered = delivered
        this.drawn = drawn
        this.video = video
        return window
    }

    /** The standard deviation in ms of [count] gaps whose sum and sum of squares in µs are [total] and [squares]. */
    private fun arrivalDeviationMs(count: Long, total: Long, squares: Long): Float {
        val mean = total.toDouble() / count
        return (kotlin.math.sqrt((squares.toDouble() / count - mean * mean).coerceAtLeast(0.0)) / 1000.0).toFloat()
    }
}
