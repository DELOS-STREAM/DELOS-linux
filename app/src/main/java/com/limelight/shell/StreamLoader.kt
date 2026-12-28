package com.limelight.shell

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.SmallPictures
import com.limelight.shell.data.decodeImageFile
import com.limelight.shell.data.logoSize
import com.limelight.shell.data.imageBounds
import com.limelight.shell.platform.StreamActivity
import com.limelight.binding.video.LaunchArrival
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.HyperspaceConfig
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.LaunchScene
import com.limelight.shell.ui.LaunchStageQueue
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.consumeAllTouches
import com.limelight.shell.ui.Symbols
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.formatLaunchStreamParameters
import com.limelight.shell.ui.rememberLaunchClock
import com.limelight.shell.ui.systemAccentHue
import com.limelight.utils.CacheHelper
import com.limelight.utils.ConnectionProgress
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.random.Random

/**
 * Continues the shell's tunnel and real stage queue, revealing only a presented video frame. It is drawn over the stream by the
 * platform's [addStreamOverlay] (Android: a view of the stream activity; DELOS for Linux: an overlay of the host's StreamSession).
 */
class StreamLoader private constructor(
    private val activity: StreamActivity,
    private val pcName: String,
    initialParameters: String,
    val reducedMotion: Boolean,
    /**
     * Returning into a console session kept in the background (PsSessionPark): the stream is back within a moment, so the loader
     * shows a black screen instead of the tunnel and leaves on the first picture without the opening. Should the return take
     * longer than [QUIET_MS] (the kept session was lost and a new one opens), the normal scene appears.
     */
    private val quiet: Boolean = false,
    /** The stream takes input only ([com.limelight.nvstream.http.NvApp.isInputOnly]): the loader ends with the connection, no picture follows. */
    private val inputOnly: Boolean = false,
) : ConnectionProgress {
    private val stages = LaunchStageQueue(LaunchHandoff.line, LaunchHandoff.lineAt, LINE_MS)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val target = mutableFloatStateOf(LaunchHandoff.progress)
    private val streaming = mutableStateOf(false)
    /** The decoder side of the launch arrival. */
    private val arrival get() = activity.surfaceController
    private val parameters = mutableStateOf(initialParameters)
    private val origin = LaunchHandoff.startedAt
    private var removed = false
    private val cancel = LoaderCancel()
    /** Takes the loader's view off the stream; set once it is shown. */
    private var detach: () -> Unit = {}

    /** The loader view is still on screen (until the opening animation ends or the stream ends). */
    val showing: Boolean get() = !removed

    /** The player can still cancel: the view is on screen and nobody has cancelled yet. */
    val cancellable: Boolean get() = !removed && cancel.cancellable

    /** Marks the loader cancelled, once; the caller (the activity) then carries out [LoaderCancel.planFor]. */
    fun requestCancel(): Boolean = cancel.request()

    /** What cancelling does now, given the activity's connection flags. */
    fun cancelPlan(connecting: Boolean, connected: Boolean): CancelPlan = LoaderCancel.planFor(cancel.phase, connecting, connected)

    override fun setMessage(message: String) {
        activity.runOnUiThread {
            if (!removed) {
                stages.enqueue(lineFor(activity.resources, message, pcName))
                target.floatValue = (target.floatValue + .08f).coerceAtMost(.92f)
                changes.trySend(Unit)
            }
        }
    }

    /** Connection readiness is not presentation readiness; LoaderScene checks both independently. */
    override fun dismiss() {
        activity.runOnUiThread {
            if (!removed) {
                cancel.streaming()
                streaming.value = true
                changes.trySend(Unit)
            }
        }
    }

    private fun dispose() {
        if (removed) return
        removed = true
        cancel.gone()
        // The companion screen leaves its loader page for the stream tiles
        activity.onStreamLoaderGone()
        changes.close()
        arrival.setLaunchArrivalProgress(-1f)
        // One launch, one handoff: nothing of it may start the next launch (a shortcut launch has no shell overlay)
        if (LaunchHandoff.startedAt == origin) LaunchHandoff.reset()
    }

    private fun remove() {
        dispose()
        detach()
    }

    companion object {
        /**
         * Cancel from the shell once its launch has handed over to the stream window (`shell.diving`): the stream
         * activity cancels its own loader now, or, when it has not created the loader yet, at the end of its onCreate.
         */
        @JvmStatic fun cancelFromShell() {
            LaunchHandoff.cancelRequested = true
            val game = StreamActivity.instance ?: return
            if (game.isLoaderCancellable) {
                LaunchHandoff.takeCancelRequest()
                game.cancelLoader()
            }
        }

        /** The longest the reveal waits for the first presented frame after the stream runs. */
        private const val FRAME_WAIT_MS = 3000L
        /** A quiet loader (a return into a kept console session) turns into the normal scene after this long without a stream. */
        private const val QUIET_MS = 1500L

        const val LINE_MS = HyperspaceConfig.LINE_MS
        private val told = HashMap<String, Int>()

        @JvmStatic fun resetLines() {
            synchronized(told) { told.clear() }
            LaunchHandoff.line = null
            LaunchHandoff.lineAt = 0L
        }

        @JvmStatic fun firstLine(res: ShellText, pcName: String): String = lineFor(res, "platform", pcName).also {
            LaunchHandoff.line = it
            LaunchHandoff.lineAt = System.nanoTime()
        }

        internal fun lineFor(res: ShellText, message: String, pcName: String): String {
            val m = message.lowercase()
            val key = STAGE_LINES.keys.firstOrNull { it in m } ?: return message
            val options = res.getStringArray(STAGE_LINES.getValue(key))
            val n = synchronized(told) { (told[key] ?: Random.nextInt(options.size)).also { told[key] = it + 1 } }
            return String.format(res.configuration.locales[0], options[n % options.size], pcName)
        }

        /** The funny line told for each connection stage (matched against the native stage message): arrays of sentences with the PC name as %1$s. */
        private val STAGE_LINES = linkedMapOf(
            "platform" to R.array.stream_loader_lines_platform,
            "name resolution" to R.array.stream_loader_lines_name_resolution,
            "rtsp" to R.array.stream_loader_lines_rtsp,
            "control stream" to R.array.stream_loader_lines_control_stream,
            "video stream" to R.array.stream_loader_lines_video_stream,
            "audio stream" to R.array.stream_loader_lines_audio_stream,
            "input stream" to R.array.stream_loader_lines_input_stream,
            "unlocking" to R.array.stream_loader_lines_unlocking,
            // PlayStation streams (PsConnection's stage names)
            "playstation wake" to R.array.stream_loader_lines_ps_wake,
            "remote play session" to R.array.stream_loader_lines_ps_session,
            // XBOX streams (XboxConnection's stage names)
            "xbox session" to R.array.stream_loader_lines_xbox_session,
            "xbox wake" to R.array.stream_loader_lines_xbox_wake,
            "xbox connection" to R.array.stream_loader_lines_xbox_connection,
            "xbox cloud sign-in" to R.array.stream_loader_lines_xbox_cloud_sign_in,
            "xbox cloud queue" to R.array.stream_loader_lines_xbox_cloud_queue,
            "xbox cloud machine" to R.array.stream_loader_lines_xbox_cloud_machine,
            "xbox cloud connection" to R.array.stream_loader_lines_xbox_cloud_connection,
            // Internet play (PsRemoteStep.stage): one set per step, both holes share theirs
            "ps internet sign-in" to R.array.stream_loader_lines_ps_internet_sign_in,
            "ps internet find" to R.array.stream_loader_lines_ps_internet_find,
            "ps internet session" to R.array.stream_loader_lines_ps_internet_session,
            "ps internet nat" to R.array.stream_loader_lines_ps_internet_nat,
            "ps internet wake" to R.array.stream_loader_lines_ps_internet_wake,
            "ps internet hole" to R.array.stream_loader_lines_ps_internet_hole,
            "ps internet registration" to R.array.stream_loader_lines_ps_internet_register,
            "ps internet ctrl" to R.array.stream_loader_lines_ps_internet_ctrl,
            "ps internet switch" to R.array.stream_loader_lines_ps_internet_switch,
        )

        @JvmStatic fun greeting(res: ShellText, pcName: String): String = res.getString(R.string.stream_loader_greeting, pcName)

        /** Before negotiation show the selected policy honestly; after setup use the active codec and dynamic range. */
        @JvmStatic fun parameters(res: ShellText, config: PreferenceConfiguration, activeFormat: Int, width: Int, height: Int): String {
            val codec = when {
                activeFormat and MoonBridge.VIDEO_FORMAT_MASK_PYROWAVE != 0 -> "PyroWave"
                activeFormat and MoonBridge.VIDEO_FORMAT_MASK_AV1 != 0 -> "AV1"
                activeFormat and MoonBridge.VIDEO_FORMAT_MASK_H265 != 0 -> "HEVC"
                activeFormat and MoonBridge.VIDEO_FORMAT_MASK_H264 != 0 -> "H.264"
                else -> when (config.videoFormat) {
                    PreferenceConfiguration.FormatOption.FORCE_AV1 -> "AV1"
                    PreferenceConfiguration.FormatOption.FORCE_HEVC -> "HEVC"
                    PreferenceConfiguration.FormatOption.FORCE_H264 -> "H.264"
                    PreferenceConfiguration.FormatOption.PYROWAVE -> "PyroWave"
                    else -> res.getString(R.string.stream_loader_codec_auto)
                }
            }
            val hdr = if (activeFormat != 0) activeFormat and MoonBridge.VIDEO_FORMAT_MASK_10BIT != 0 else config.enableHdr
            return formatLaunchStreamParameters(width, height, codec, config.fps, hdr)
        }

        /** The shell uses the same profile and per-game overrides attached to its launch intent. */
        fun parametersFor(context: Context, pcUuid: String?, appId: Int): String {
            val base = ProfileStore.currentSettings(context)
            val game = if (pcUuid != null && appId >= 0) GameSettingsStore(base, pcUuid, appId) else null
            val prefs = launchParameterPreferences(base, game?.preferences ?: base, game?.overrides().orEmpty())
            val config = PreferenceConfiguration.readPreferences(context, prefs)
            // readPreferences' legacy codec reader reads the context; this shell context is not DelosStreamActivity.
            config.videoFormat = when (prefs.getString("video_format", "auto")) {
                "forceav1" -> PreferenceConfiguration.FormatOption.FORCE_AV1
                "forceh265" -> PreferenceConfiguration.FormatOption.FORCE_HEVC
                "neverh265" -> PreferenceConfiguration.FormatOption.FORCE_H264
                "pyrowave" -> PreferenceConfiguration.FormatOption.PYROWAVE
                else -> PreferenceConfiguration.FormatOption.AUTO
            }
            return parameters(context.resources, config, 0, config.width, config.height)
        }

        @JvmStatic fun show(activity: StreamActivity, config: PreferenceConfiguration): StreamLoader {
            val intent = activity.intent
            // A console's stream: the console's name as the title and the theme of its side
            val side = intent.streamSide()
            val console = side != com.limelight.shell.side.PlatformSide.PC
            val pcName = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME) ?: activity.getString(defaultHostName(side))
            val title = if (console) pcName else intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty()
            val pcUuid = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)
            val appId = intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0)
            // Only the scene without the hyperspace tunnel (no AGSL shader, below Android 13) shows the cover
            val cover = if (!com.limelight.shell.ui.shaderBackgroundsAvailable() && !console) pcUuid?.let { loadCover(activity, it, appId) } else null
            val logo = if (console) null else LaunchHandoff.logo
            val hue = ((title.hashCode() and 0x7fffffff) % 360).toFloat()
            val inputOnly = !console && com.limelight.nvstream.http.NvApp.isInputOnly(intent.getStringExtra(DelosStreamActivity.EXTRA_APP_UUID))
            val info = if (inputOnly) "" else parameters(activity.resources, config, 0, config.width, config.height)
            val card = LaunchCard(0, title, greeting(activity.resources, pcName),
                GameArt("$pcUuid/$appId", hue, (hue + 35f) % 360f, Symbols.SPORTS_ESPORTS, cover),
                if (console) null else LaunchHandoff.background, logo, info, side = side)
            val store = AppearanceStore { ProfileStore.currentSettings(activity) }
            val appearance = store.appearance.value
            val quiet = intent.getBooleanExtra(DelosStreamActivity.EXTRA_RESUMED, false)
            // A quiet loader has no opening, so the decoder prepares none (reduced motion's path). A TV takes the same calm path: the
            // hyperspace tunnel (an AGSL shader every frame) and the warped video arrival are beyond its GPU (docs/gui/PERFORMANCE.md)
            val still = appearance.reducedMotion || com.limelight.shell.ui.isTvDevice(activity)
            // So does an input-only stream: there is no picture to warp
            val calm = still || quiet || inputOnly
            val loader = StreamLoader(activity, pcName, info, calm, quiet, inputOnly)
            loader.detach = addStreamOverlay(activity) {
                val shown = store.current()
                val colors = remember(shown) { side.passageColors(shown, systemAccentHue(activity), tunnel = !still && com.limelight.shell.ui.supportsHyperspaceTunnel()) }
                CompositionLocalProvider(LocalDelosColors provides colors) {
                    // A return that turns into a new connection (the kept session was lost) shows the moving tunnel like any start
                    Stage(appearance.stageSize) { LoaderScene(loader, card, calm, animated = !still) }
                }
            }
            return loader
        }

        @Composable private fun LoaderScene(loader: StreamLoader, card: LaunchCard, reducedMotion: Boolean, animated: Boolean) {
            val progress = remember { Animatable(LaunchHandoff.progress) }
            val opening = remember { Animatable(0f) }
            val start = remember { LaunchHandoff.startedAt.takeIf { it != 0L } ?: System.nanoTime() }
            val clock = if (!animated) null else rememberLaunchClock(start)
            val target = loader.target.floatValue
            var line by remember { mutableStateOf(loader.stages.currentLine) }
            var drained by remember { mutableStateOf(false) }
            val logo by rememberLogo(loader.activity, loader.activity.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID),
                loader.activity.intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0), card.logo)
            var quiet by remember { mutableStateOf(loader.quiet) }
            if (loader.quiet) LaunchedEffect(loader) { delay(QUIET_MS); quiet = false }
            DisposableEffect(loader) { onDispose { loader.dispose() } }
            LaunchedEffect(target) { progress.animateTo(target, tween(600, easing = EaseOut)) }
            LaunchedEffect(loader) {
                while (isActive) {
                    val now = System.nanoTime()
                    loader.stages.advance(now)
                    line = loader.stages.currentLine
                    // The game opens as soon as it really runs: the lines queued behind the current one are simply not told
                    if (loader.streaming.value) {
                        drained = true
                        break
                    }
                    val remaining = loader.stages.remainingMillis(now)
                    val signal = if (remaining > 0L) withTimeoutOrNull(remaining) { loader.changes.receiveCatching() }
                        else loader.changes.receiveCatching()
                    if (signal?.isClosed == true) break
                }
            }
            val streaming = loader.streaming.value
            LaunchedEffect(streaming, drained) {
                if (!streaming || !drained) return@LaunchedEffect
                awaitFirstPicture(loader.inputOnly, FRAME_WAIT_MS, { loader.activity.isFinishing }, { loader.arrival.isLaunchFrameReady })
                if (loader.activity.isFinishing) return@LaunchedEffect
                if (quiet) { loader.remove(); return@LaunchedEffect }
                if (!loader.inputOnly) loader.parameters.value = loader.activity.launchStreamParameters
                progress.animateTo(1f, tween(250, easing = EaseOut))
                var effectAvailable = !reducedMotion
                val firstLegMs = (HyperspaceConfig.OPENING_MS * LaunchArrival.READY_CHECK_AT).toInt()
                opening.animateTo(LaunchArrival.READY_CHECK_AT,
                    tween(if (reducedMotion) (HyperspaceConfig.REDUCED_OPENING_MS * LaunchArrival.READY_CHECK_AT).toInt() else firstLegMs,
                        easing = LinearEasing)) {
                    if (effectAvailable && LaunchArrival.shouldActivate(value)) loader.arrival.setLaunchArrivalProgress(value)
                }
                if (effectAvailable) {
                    val ready = withTimeoutOrNull(LaunchArrival.READY_WAIT_MS) {
                        while (!loader.activity.isFinishing && !loader.arrival.isLaunchArrivalReady &&
                            loader.arrival.launchArrivalError == null) delay(16)
                        !loader.activity.isFinishing && loader.arrival.isLaunchArrivalReady
                    } == true
                    if (loader.activity.isFinishing) return@LaunchedEffect
                    if (!ready) {
                        loader.arrival.reportLaunchArrivalError(loader.arrival.launchArrivalError ?: "Arrival preparation timed out") // l10n-ignore
                        effectAvailable = false
                    }
                }
                opening.animateTo(1f,
                    tween(if (reducedMotion) HyperspaceConfig.REDUCED_OPENING_MS -
                        (HyperspaceConfig.REDUCED_OPENING_MS * LaunchArrival.READY_CHECK_AT).toInt()
                        else HyperspaceConfig.OPENING_MS - firstLegMs, easing = LinearEasing)) {
                    if (effectAvailable) loader.arrival.setLaunchArrivalProgress(value)
                }
                if (effectAvailable) {
                    loader.arrival.setLaunchArrivalProgress(1f)
                    val complete = withTimeoutOrNull(LaunchArrival.COMPLETE_WAIT_MS) {
                        while (!loader.activity.isFinishing && !loader.arrival.isLaunchArrivalComplete &&
                            loader.arrival.launchArrivalError == null) delay(16)
                        !loader.activity.isFinishing && loader.arrival.isLaunchArrivalComplete
                    } == true
                    if (!complete && !loader.activity.isFinishing) {
                        loader.arrival.reportLaunchArrivalError(loader.arrival.launchArrivalError ?: "Arrival handover timed out") // l10n-ignore
                    }
                }
                loader.remove()
            }
            if (quiet) androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).consumeAllTouches())
            else LaunchScene(card.copy(logo = logo, streamParameters = loader.parameters.value), line,
                progress = { progress.value }, opening = { opening.value }, clock = clock,
                modifier = Modifier.consumeAllTouches(), onCancel = { loader.activity.cancelLoader() })
        }

        /** Decode existing artwork off the UI/decoder initialization path; the title remains usable. */
        @Composable fun rememberLogo(context: Context, pcUuid: String?, appId: Int, initial: ImageBitmap?): State<ImageBitmap?> {
            val image = remember(context, pcUuid, appId) { mutableStateOf(initial) }
            LaunchedEffect(context, pcUuid, appId) {
                if (image.value == null && pcUuid != null && appId >= 0) {
                    image.value = withContext(Dispatchers.IO) { loadLogo(context, pcUuid, appId) }
                }
            }
            return image
        }

        /** Existing stored logo only; no downloader or network operation during launch. */
        fun loadLogo(context: Context, pcUuid: String, appId: Int): ImageBitmap? = runCatching {
            val file = File(artworkDir(context, pcUuid, appId), "logo")
            if (!file.isFile || file.length() == 0L) return@runCatching null
            val (width, height) = imageBounds(file.path)
            val image = decodeImageFile(file.path) ?: return@runCatching null
            // Halved, not subsampled: a PNG's subsampling leaves pixels out
            logoSize(width, height, 1000f, 1000f)?.let { (w, h) -> SmallPictures.halved(image, androidx.compose.ui.unit.IntSize(w, h)) } ?: image
        }.getOrNull()

        fun loadCover(context: Context, pcUuid: String, appId: Int): ImageBitmap? = runCatching {
            val sgdb = File(artworkDir(context, pcUuid, appId), "cover")
            val file = if (sgdb.exists() && sgdb.length() > 0) sgdb else CacheHelper.openPath(false, context.cacheDir, "boxart", pcUuid, "$appId.png")
            if (file.exists()) decodeImageFile(file.path) else null
        }.getOrNull()

        /** The ids arrive in an intent: an invalid one throws, and the callers then show no image. */
        private fun artworkDir(context: Context, pcUuid: String, appId: Int) =
            com.limelight.utils.HostIds.appDir(File(context.filesDir, "artwork"), pcUuid, appId)
    }
}
