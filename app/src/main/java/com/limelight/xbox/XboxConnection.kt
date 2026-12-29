package com.limelight.xbox

import com.limelight.R
import com.limelight.console.ConsoleConnection
import com.limelight.console.GyroAim
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsMicrophone
import com.limelight.ps.PsPrefs
import com.limelight.ps.PsRoutes
import com.limelight.ps.microphonePermitted
import com.limelight.shell.ConsoleStats
import com.limelight.shell.ResultText
import com.limelight.shell.describeConsoleStreamFailure
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.xbox.XboxProblem
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.function.IntSupplier
import java.util.function.Supplier
import kotlin.concurrent.thread

/**
 * A stream from an XBOX console, or of a title of XBOX's cloud, behind DELOS's stream activity: the same decoder, upscalers, pacing, overlay, stream menu and controller
 * handling as a PC or PlayStation stream. It starts a session of the account ([XboxSession]), connects ([XboxRun]) and turns the
 * transport's pictures, sound and rumble into the renderers' and the listener's calls. The session ends with [stop], whatever happened.
 */
internal class XboxConnection(
    private val target: XboxTarget, private val prefs: PreferenceConfiguration, override val settings: SharedPreferences,
    private val http: XboxHttp, private val tokens: () -> XboxTokens, private val store: XboxStore, private val clock: XboxClock,
    private val log: XboxLog, private val transports: XboxTransportFactory?,
    /** What the player reads about a stream of that many kbit/s at most; null on a network that is not metered. */
    private val meteredNotice: ((Int) -> String)? = null,
    /** What the player reads about a queue of the cloud that takes that many minutes. */
    private val queueNotice: (Long) -> String,
    /** What the player reads when the service is about to end the stream because nobody plays. */
    private val idleNotice: () -> String,
    /** The service did not confirm the end of the session ([XboxLeftSessions.endLater]). */
    private val sessionLeft: () -> Unit = {},
    /** What the player reads when the server he chose refused and the service's own plays. */
    private val serverNotice: (String) -> String = { "" },
    /** What the player reads when the console did not take the game it was to open. */
    private val openNotice: () -> String = { "" },
    /** What the player reads when the service did not take the microphone. */
    private val microphoneNotice: () -> String = { "" },
    /** Opens the device's microphone, whose Opus packets go to what it is given; null when DELOS may not record. */
    private val openMicrophone: ((send: (ByteArray) -> Unit, failed: () -> Unit) -> AutoCloseable)? = null,
    /** Runs something beside the stream until it is closed. */
    private val beside: (() -> Unit) -> AutoCloseable = { work -> thread(name = "xbox-microphone", isDaemon = true) { work() }.let { AutoCloseable { it.interrupt() } } },
    /** How many pictures the decoder gave back and how many were shown since the start. */
    private val decodedAndShown: Supplier<IntArray>,
    /** The decoder's average time per picture, in ms. */
    private val decodeTime: IntSupplier,
) : ConsoleConnection {
    @Volatile private var running = false
    @Volatile private var run: XboxRun? = null
    private var worker: Thread? = null
    private var video: XboxVideo? = null
    @Volatile private var sound: XboxSound? = null
    private lateinit var listener: NvConnectionListener
    @Volatile private var started = false
    @Volatile private var last: XboxSecond? = null
    @Volatile private var failure: XboxException? = null
    @Volatile private var controllers = 1

    override fun start(audioRenderer: AudioRenderer, videoDecoderRenderer: VideoDecoderRenderer, connectionListener: NvConnectionListener) {
        listener = connectionListener
        running = true
        worker = thread(name = "xbox-stream") { stream(audioRenderer, videoDecoderRenderer) }
    }

    private fun stream(audioRenderer: AudioRenderer, videoRenderer: VideoDecoderRenderer) {
        XboxQuality.trialLines?.let {
            prefs.width = it * 16 / 9
            prefs.height = it
        }
        // [prefs] may ask for less than the player's settings: what this device's decoder runs (DecoderFallback)
        val size = XboxPrefs.sizeWithin(settings, prefs.height)
        val lowered = XboxQuality.trial == null && size != XboxPrefs.size(settings)
        val metered = meteredNotice != null
        val streamSettings = XboxQuality.tried(XboxStreamSettings.of(settings, metered, size, framesPerSecond()), metered)
        wanted = streamSettings.picture
        meteredNotice?.let { listener.displayMessage(it(streamSettings.bitsPerSecond / 1000)) }
        val report = XboxReport(if (target.cloud) "cloud ${target.offering.id}" else "stream", streamSettings)
        stage = if (target.cloud) STAGE_CLOUD_SIGN_IN else STAGE_SESSION
        try {
            // Waits for the stop of an earlier stream (StreamStops), which the player may not want to
            listener.stageStarting(stage)
            val factory = transports ?: throw XboxException(XboxFailure.TRANSPORT, "transport")
            val rumbles = XboxRumblePlayer(clock, ::play)
            val pictures = XboxVideo(videoRenderer, ::framesPerSecond, log, ::refused, { wanted }) { _, _ -> pictureStarted() }.also { video = it }
            if (lowered) pictures.most = most()
            val sounds = XboxSound(audioRenderer, settings, log, internet = target.cloud).also { sound = it }
            val media = object : XboxMedia {
                override fun picture(frame: XboxVideoFrame): Boolean = try {
                    running && pictures.picture(frame)
                } catch (e: Throwable) {
                    // The video thread cannot end the stream; its own thread does. A decoder that gave up throws its own exceptions
                    if (running) {
                        failure = e as? XboxException ?: XboxException(XboxFailure.DECODER, XboxVideo.STAGE, code = e.javaClass.simpleName)
                        interrupt()
                    }
                    false
                }

                override fun audio(packet: ByteArray, sequence: Int) = sounds.offer(packet, sequence)
            }
            val progress = object : XboxRun.Listener {
                override fun stage(stage: XboxStage) { if (stage == XboxStage.STREAMING) openGame() }
                override fun second(second: XboxSecond) = everySecond(second)
                override fun rumble(rumble: XboxRumble) = rumbles.rumble(rumble)
                override fun idle() = listener.displayMessage(idleNotice())
            }
            val api = XboxApi(http, tokens(), streamSettings.identity, log, target.offering)
            XboxSession(api, tokens(), store, clock, log, sessionLeft, { listener.displayMessage(serverNotice(it)) }, ::queued).use { session ->
                try {
                    // The region that knows the console is the one that starts it. Starting a session wakes a sleeping console, which takes a while
                    val asleep = !target.cloud && api.consoles().any { it.id == target.id && XboxStatus.of(it.power) == XboxStatus.ASLEEP }
                    if (asleep) {
                        next(STAGE_WAKE)
                    }
                    session.start(target, Locale.getDefault().toLanguageTag(), TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000, asleep)
                    api.region?.let { log.line("server: ${it.name}${if (it.default) ", Microsoft's choice" else ", the player's"}") }
                    next(if (target.cloud) STAGE_CLOUD_CONNECTION else STAGE_CONNECTION)
                    val stream = XboxRun(session, streamSettings, factory, media, store, clock, log, { UUID.randomUUID().toString() }, report, progress)
                    run = stream
                    microphone = microphoneOf(stream)
                    // Again: it may have changed before there was a microphone to tell
                    microphone?.inFront = inFront
                    stream.controllers(controllers)
                    stream.run()
                } finally {
                    // From here on nothing cuts a wait short: the decoders may go only once the threads that use them are gone
                    synchronized(interrupting) { cleaning = true; Thread.interrupted() }
                    microphone?.close()
                    report.states = session.states.toList()
                    report.region = api.region
                    report.startMs = session.startMs
                    report.queueMs = session.queueMs
                    run = null
                    // The player's stop takes the surface away; the decoder goes before the service is told, which can take seconds
                    if (!running) pictures.close()
                    rumbles.close()
                    sounds.close()
                }
            }
        } catch (e: XboxException) {
            ended(failure ?: e, stage)
        } catch (_: InterruptedException) {
            ended(failure ?: XboxException(XboxFailure.CANCELLED, "wait"), stage)
        } finally {
            // The player's own end is none, wherever he chose it
            report.failure = failure?.takeUnless { it.quitByPlayer || started && it.failure == XboxFailure.CANCELLED }
            val lines = report.lines() + flow.lines()
            lines.forEach { log.line("result: $it") }
            if (target.cloud) XboxCloud.lastRun = lines
        }
    }

    private val interrupting = Any()
    private var cleaning = false

    /** Ends the stream's waits, unless it is already ending. */
    private fun interrupt() = synchronized(interrupting) { if (!cleaning) worker?.interrupt() }

    /** Where the start is, in the names the loader tells its lines for; on the stream's thread, but for the first picture's. */
    @Volatile private var stage = STAGE_SESSION

    private fun next(stage: String) {
        listener.stageComplete(this.stage)
        this.stage = stage
        listener.stageStarting(stage)
    }

    private var toldMinutes = -1L

    /** The cloud's start: a place in the queue, then a machine. A long queue says so again now and then, and the loader has another line. */
    private fun queued(queue: XboxQueue) {
        val now = when (queue.state) {
            XboxSession.QUEUE -> STAGE_CLOUD_QUEUE
            XboxSession.MACHINE -> STAGE_CLOUD_MACHINE
            else -> return
        }
        if (now != stage) next(now) else if (now == STAGE_CLOUD_QUEUE) listener.stageStarting(now)
        val minutes = queue.waitSeconds?.let { (it + 59) / 60 } ?: return
        if (minutes == toldMinutes) return
        toldMinutes = minutes
        listener.displayMessage(queueNotice(minutes))
    }

    private fun ended(e: XboxException, stage: String) {
        // Clears the interrupt that brought the decoder's failure here
        Thread.interrupted()
        failure = e
        if (!running || e.failure == XboxFailure.CANCELLED) return
        log.line(if (e.quitByPlayer) "ended: the game was quit in XBOX's own menu" else "ended: ${e.message}")
        when {
            // The decoder's refusal was told when it happened
            !started && refusalTold -> {}
            !started -> listener.stageFailed(if (e.failure == XboxFailure.DECODER) XboxVideo.STAGE else stage, 0, -1)
            resting -> listener.connectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
            e.quitByPlayer -> listener.connectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
            else -> listener.connectionTerminated(-1)
        }
    }

    // The picture asked for, null for the console's own choice
    @Volatile private var wanted: XboxWantedPicture? = null
    @Volatile private var refusalTold = false

    private fun framesPerSecond() = Math.round(prefs.fps)
    private fun most() = prefs.width.toLong() * prefs.height

    /**
     * The decoder refused a picture of this size, on the thread of the pictures. The console changes its size while it streams, so the same
     * session goes on: it is asked for less, and the decoder waits for that picture. Returns the most pixels it is to get; null at the end.
     */
    private fun refused(width: Int, height: Int): Long? {
        // The console starts larger than what was asked: that says nothing of the size that will come
        if (width.toLong() * height > most()) return most()
        prefs.width = width
        prefs.height = height
        waited = 0
        listener.stageFailed(XboxVideo.STAGE, 0, -1)
        if (!listener.lowerVideoMode(null)) {
            refusalTold = true
            return null
        }
        val picture = XboxWantedPicture.of(XboxPrefs.sizeWithin(settings, prefs.height), framesPerSecond())
        if (picture != null && picture != wanted) run?.ask(picture)
        wanted = picture
        return most()
    }

    private fun pictureStarted() {
        started = true
        listener.stageComplete(stage)
        listener.connectionStarted()
        if (aim.on) askForMotion()
    }

    private val flow = XboxFlow()
    private var poor = false
    private var quiet = 0
    /** Seconds since the connection stands without a first picture. */
    @Volatile private var waited = 0
    private val still = XboxStandstill()
    /** Seconds with a picture. */
    private var streamed = 0

    private fun everySecond(second: XboxSecond) {
        val before = last?.let { it.packetsTotal + it.audioPacketsTotal }
        quiet = if (before == second.packetsTotal + second.audioPacketsTotal) quiet + 1 else 0
        last = second
        val ms = decodeTime.asInt
        run?.decodeTime(ms)
        val (decoded, shown) = decodedAndShown.get()
        flow.add(second, decoded, shown, ms)?.let(log::line)
        if (!started) {
            // Sound alone is no stream, and the cloud's hours run
            if (++waited >= FIRST_PICTURE_SECONDS) throw XboxException(XboxFailure.TIMED_OUT, "first picture")
        } else {
            still.second(second.frames, video?.given ?: 0, video?.busy == true, decoded)?.let { failure ->
                // The picture's thread may still wait for the decoder, and the transport for that thread
                video?.giveUp()
                throw XboxException(failure, XboxVideo.STAGE, code = "stands_still")
            }
        }
        if (started && ++streamed == MICROPHONE_AFTER_SECONDS) microphone?.start()
        if (started && quiet >= POOR_SECONDS != poor) {
            poor = !poor
            listener.connectionStatusUpdate(if (poor) MoonBridge.CONN_STATUS_POOR else MoonBridge.CONN_STATUS_OKAY)
        }
    }

    private fun play(pad: Int, left: Int, right: Int, leftTrigger: Int, rightTrigger: Int) {
        listener.rumble(pad.toShort(), left.toShort(), right.toShort())
        listener.rumbleTriggers(pad.toShort(), leftTrigger.toShort(), rightTrigger.toShort())
    }

    // ---- The microphone (protocol 11) ----

    @Volatile private var microphone: XboxMicrophone? = null

    /** Null while the setting is off: then no offer, no thread and no permission has anything to do with the stream. */
    private fun microphoneOf(stream: XboxRun): XboxMicrophone? {
        if (!settings.getBoolean(PsPrefs.MICROPHONE, false)) return null
        val open = openMicrophone ?: return null.also { log.line("microphone: on in the settings but not permitted") }
        val source = kotlin.random.Random.nextInt(1, Int.MAX_VALUE)
        return XboxMicrophone({ stream.offerMicrophone(source) }, { failed -> open({ stream.microphone(it, MICROPHONE_SAMPLES) }, failed) },
            { if (running) listener.displayMessage(microphoneNotice()) }, log, beside)
    }

    @Volatile private var inFront = true
    override fun setInFront(inFront: Boolean) {
        this.inFront = inFront
        microphone?.inFront = inFront
    }

    override val microphoneAvailable: Boolean get() = microphone?.state == XboxMicrophone.State.ON
    override val microphoneRefused: Boolean get() = microphone?.state == XboxMicrophone.State.UNAVAILABLE
    override val microphoneMuted: Boolean get() = microphone?.muted != false
    override fun setMicrophoneMuted(muted: Boolean) { microphone?.muted = muted }

    /** The command to open the game went out, or may have. */
    @Volatile private var opened = false

    /** After a stream that ran the game is there, and what the command does to a running one is not known: Try again only connects. */
    override val again: String? get() = if (opened || started) target.copy(open = null).text else null

    /**
     * Has the console open the game it was started for: now that the connection stands, and before its first picture. The stream's own start has woken
     * the console by then, the loader still covers the change, and a start that failed or was cancelled before has sent nothing. The stream goes on whatever
     * comes of it.
     */
    private fun openGame() {
        val product = target.open ?: return
        thread(name = "xbox-open", isDaemon = true) {
            try {
                XboxCommands(http, tokens(), log) { UUID.randomUUID().toString() }.open(target.id, product) { running.also { if (it) opened = true } }
            } catch (e: XboxException) {
                log.line("the game was not opened: ${e.message}")
                if (running && e.failure != XboxFailure.CANCELLED) listener.displayMessage(openNotice())
            }
        }
    }

    /** Set from the command to sleep until its refusal: a stream that ends meanwhile ends because of it. */
    @Volatile private var resting = false

    /** The cloud has no console that goes on, nor one to put to sleep. */
    override val leavingQuits: Boolean get() = target.cloud

    override fun rest(answer: (leave: Boolean) -> Unit) {
        if (resting || target.cloud) return
        resting = true
        // The command goes out while the session is still there; a console that will not sleep keeps playing
        thread(name = "xbox-rest", isDaemon = true) {
            val accepted = try {
                XboxCommands(http, tokens(), log) { UUID.randomUUID().toString() }.turnOff(target.id)
                true
            } catch (e: XboxException) {
                log.line("the console stays on: ${e.message}")
                false
            }
            resting = accepted
            answer(accepted)
        }
    }

    override fun stop() {
        running = false
        interrupt()
        video?.giveUp()
        // Until the session is ended on the service, which takes XboxLeftSessions.LIMIT_MS at most; it goes on without us after that
        runCatching { worker?.join(STOP_LIMIT_MS) }
        video?.close()
    }

    override val problem: String?
        get() = failure?.let { e ->
            val page = problemOf(e, started)
            // A cloud game that did not start has no console to look at, whatever the reason; only the decoder's is this device's
            if (!target.cloud) page?.takeUnless { it.cloud }
            else page?.takeUnless { it == XboxProblem.UNREACHABLE } ?: XboxProblem.CLOUD.takeUnless { started || e.failure == XboxFailure.DECODER || e.failure == XboxFailure.CANCELLED }
        }?.name

    override fun describeFailure(res: ShellText, stage: String, errorCode: Int, name: String, decoderFailed: Boolean): ResultText =
        withReason(describeConsoleStreamFailure(res, stage, errorCode, decoderFailed).run { if (target.cloud && !decoderFailed) copy(sentence = res.getString(R.string.xbox_problem_cloud)) else this })

    override fun describeEnd(res: ShellText, errorCode: Int): ResultText =
        withReason(describeConsoleStreamFailure(res, null, errorCode).run { if (target.cloud) copy(sentence = res.getString(R.string.xbox_cloud_ended)) else this })

    private fun withReason(text: ResultText) = failure?.let { text.copy(details = "${text.details}\n${it.message}") } ?: text

    override fun consoleStats(): ConsoleStats {
        val s = last
        return ConsoleStats(((s?.bitsAsked ?: 0) / 1000).toInt(), s?.packetsRecoveredTotal ?: 0, s?.framesDamagedTotal ?: 0, s?.waitsTotal ?: 0, roundTripNeeded = true)
    }

    override fun getEstimatedRttInfo(): Long = last?.rttMs?.takeIf { it >= 0 }?.let { it.toLong() shl 32 } ?: -1

    override fun sendKeepAlive() { run?.keepAwake() }

    // ---- Controllers ----

    override fun sendControllerInput(controllerNumber: Short, activeGamepadMask: Short, buttonFlags: Int, leftTrigger: Byte, rightTrigger: Byte,
                                     leftStickX: Short, leftStickY: Short, rightStickX: Short, rightStickY: Short) {
        known(activeGamepadMask.toInt())
        if (controllerNumber.toInt() != 0) {
            run?.controller(controllerNumber.toInt(), XboxPads.of(buttonFlags, leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY))
            return
        }
        synchronized(aim) {
            aim.pad(rightStickX, flip(rightStickY), leftTrigger.toInt() and 0xFF)
            first = XboxPads.of(buttonFlags, leftTrigger, rightTrigger, leftStickX, leftStickY, 0, 0)
            sendFirst()
        }
    }

    // Gyro aiming plays on the first controller, whose sensor (or the device's) it asks for. Guarded by [aim]
    private val aim = GyroAim(settings)
    private var first = XboxPad()

    private fun sendFirst() {
        run?.controller(0, first.copy(rightX = XboxPads.stick(aim.x), rightY = XboxPads.stick(flip(aim.y))))
    }

    /** Up is positive on an XBOX and in the app, down in [GyroAim]. */
    private fun flip(value: Short): Short = (-value.toInt()).coerceIn(-32768, 32767).toShort()

    private fun askForMotion() = listener.setMotionEventState(0, MoonBridge.LI_MOTION_TYPE_GYRO, GyroAim.RATE_HZ)

    override val gyroAimAvailable: Boolean get() = aim.on
    override val gyroAimMode: String get() = aim.mode

    override fun setGyroAimMode(mode: String) = synchronized(aim) {
        if (!aim.change(mode)) return
        if (aim.on) askForMotion()
        if (!aim.aiming) sendFirst()
    }

    override fun gyroAimSensitivity(horizontal: Boolean): Int = aim.sensitivity(horizontal)
    override fun setGyroAimSensitivity(horizontal: Boolean, percent: Int) = aim.setSensitivity(horizontal, percent)

    override fun sendControllerMotionEvent(controllerNumber: Byte, motionType: Byte, x: Float, y: Float, z: Float): Int {
        if (motionType != MoonBridge.LI_MOTION_TYPE_GYRO || !aim.on) return MoonBridge.LI_ERR_UNSUPPORTED
        if (controllerNumber.toInt() == 0) synchronized(aim) {
            aim.turn(x, y, z)
            if (aim.aiming) sendFirst()
        }
        return 0
    }

    override fun sendControllerArrivalEvent(controllerNumber: Byte, activeGamepadMask: Short, type: Byte, supportedButtonFlags: Int, capabilities: Short): Int {
        known(activeGamepadMask.toInt() or (1 shl controllerNumber.toInt()))
        return 0
    }

    private fun known(mask: Int) {
        val now = mask or 1
        if (now == controllers) return
        controllers = now
        run?.controllers(now)
    }

    override fun sendTouchEvent(eventType: Byte, pointerId: Int, x: Float, y: Float, pressureOrDistance: Float, contactAreaMajor: Float, contactAreaMinor: Float,
                                rotation: Short) = MoonBridge.LI_ERR_UNSUPPORTED
    override fun sendControllerTouchEvent(controllerNumber: Byte, eventType: Byte, pointerId: Int, x: Float, y: Float, pressure: Float) = MoonBridge.LI_ERR_UNSUPPORTED

    companion object {
        // The stage names the loader tells a line for (StreamLoader.STAGE_LINES)
        const val STAGE_SESSION = "XBOX session"
        const val STAGE_WAKE = "XBOX wake"
        const val STAGE_CONNECTION = "XBOX connection"
        const val STAGE_CLOUD_SIGN_IN = "XBOX cloud sign-in"
        const val STAGE_CLOUD_QUEUE = "XBOX cloud queue"
        const val STAGE_CLOUD_MACHINE = "XBOX cloud machine"
        const val STAGE_CLOUD_CONNECTION = "XBOX cloud connection"
        /** Seconds without a packet that show the poor-connection notice. */
        private const val POOR_SECONDS = 3
        /** Protocol, 10. */
        private const val FIRST_PICTURE_SECONDS = 15
        /** The picture runs by then, and the channels' start is over. */
        private const val MICROPHONE_AFTER_SECONDS = 3
        /** 20 ms at 48 kHz, the length of the sound pieces the offer names (5.3). */
        const val MICROPHONE_SAMPLES = 960
        private const val STOP_LIMIT_MS = XboxLeftSessions.LIMIT_MS + 2_000

        /** The stream activity's connection to [target] ([XboxTarget.text]) with the signed-in account. */
        @JvmStatic
        fun open(context: Context, target: String, prefs: PreferenceConfiguration, decodedAndShown: Supplier<IntArray>, decodeTime: IntSupplier): XboxConnection {
            val service = XboxService.get(context)
            return XboxConnection(XboxTarget.read(target), prefs, XboxPrefs.prefs(context), service.http, { service.tokens }, service.store, SystemXboxClock, service.log,
                XboxTransports.factory,
                if (PsRoutes.metered?.invoke(context) == true) { kbps -> context.getString(R.string.ps_metered_notice, kbps / 1000,
                    String.format(Locale.getDefault(), "%.1f", PsPrefs.gigabytesPerHour(kbps))) } else null,
                { minutes -> context.getString(R.string.xbox_cloud_wait, minutes) }, { context.getString(R.string.xbox_idle_warning) }, { XboxLeftSessions.endLater(service) }, { name -> context.getString(R.string.xbox_server_refused, com.limelight.shell.xbox.serverName(context.resources::getString, Locale.getDefault(), name)) }, { context.getString(R.string.xbox_open_refused) },
                { context.getString(R.string.xbox_microphone_refused) },
                if (microphonePermitted(context)) { send, failed -> PsMicrophone(MICROPHONE_SAMPLES, failed = failed, send = send).also { it.start() } } else null,
                decodedAndShown = decodedAndShown, decodeTime = decodeTime)
        }

        /** The page of the XBOX side that explains [e]; null: the general one of a stream that failed. */
        internal fun problemOf(e: XboxException, started: Boolean): XboxProblem? = when (e.failure) {
            XboxFailure.SIGNED_OUT -> XboxProblem.SIGN_IN
            XboxFailure.CONSOLE_OFFLINE, XboxFailure.REMOTE_FEATURES_OFF, XboxFailure.CONSOLE_BUSY -> XboxProblem.UNREACHABLE
            XboxFailure.NO_NETWORK, XboxFailure.SERVICE_DOWN -> if (started) null else XboxProblem.SERVICE
            XboxFailure.REFUSED, XboxFailure.CANNOT_START -> if (started) null else if (e.code == "other_session") XboxProblem.RUNNING else XboxProblem.CLOUD
            XboxFailure.ENDED_BY_SERVICE -> when (e.code) {
                "KickByNewSession" -> XboxProblem.OTHER_DEVICE
                "KickForBeingIdle" -> XboxProblem.IDLE
                "KickForOutOfStreamingTime" -> XboxProblem.PLAYTIME
                else -> null
            }
            else -> null
        }
    }
}
