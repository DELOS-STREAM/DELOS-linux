// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.R
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.streaming.LinuxStreamLauncher
import com.limelight.desktop.streaming.MoonlightQtWorker
import com.limelight.diag.DiagLog
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.streaming.NativeStream
import com.limelight.desktop.streaming.StreamEngine
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.ResultText
import com.limelight.shell.StreamOutcome
import com.limelight.shell.StreamResultKind
import com.limelight.shell.StreamSession
import com.limelight.shell.StreamSurface
import com.limelight.shell.describeStreamFailure
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import java.awt.EventQueue

/**
 * The shell's stream requests (Context.startActivity of DelosStreamActivity). The engine ([StreamEngine]) decides how a stream runs:
 * - the in-process engine (the default): a [NativeStream] in the shell's own window ([active]), with the shell's own stream
 *   interface over the video;
 * - the Moonlight worker (DELOS_STREAM_ENGINE=worker, the reference to measure against): a [WorkerStream] through
 *   [LinuxStreamLauncher], drawn in the worker's own window while the shell's window steps aside ([window]).
 * Either way the shell comes back with the result, through the shared [StreamOutcome] as on Android.
 */
class LinuxStreams(
    private val app: Context,
    newLauncher: () -> LinuxStreamLauncher = ::LinuxStreamLauncher,
    private val engine: () -> StreamEngine = { StreamEngine.selected() },
) {
    /** Made at the first stream: it finds the worker executable then, and a missing one fails that stream, not the app. */
    private val launcher by lazy(newLauncher)

    /** The shell's window: false hands the screen to the stream's window, true takes it back. */
    var window: (shown: Boolean) -> Unit = {}

    /** Whether the window is full screen now (the stream's window follows it). */
    var fullscreen: () -> Boolean = { true }

    /** The in-process stream the window shows instead of the shell, null when none runs. */
    internal var active by mutableStateOf<NativeStream?>(null)
        private set

    /** Starts the stream [intent] asks for; a request while one runs is ignored (Android's stream activity is single-top). */
    fun start(intent: Intent) {
        if (StreamSession.instance != null) {
            DiagLog.w("Stream", "A stream request arrived while a stream runs; ignored") // l10n-ignore
            return
        }
        // The stream's settings name MoonBridge's audio configurations: its class needs the core bridge loaded (both engines)
        val core = NativeMoonlightCore.load()
        if (engine() == StreamEngine.NATIVE) {
            if (core) return startNative(intent)
            DiagLog.w("Stream", "The in-process engine was chosen but its native bridge did not load; using the Moonlight worker") // l10n-ignore
        }
        val stream = WorkerStream(app, intent)
        StreamSession.instance = stream
        val fullscreen = fullscreen()
        Thread({ run(stream, fullscreen) }, "DELOS stream").apply { isDaemon = true }.start()
    }

    private fun startNative(intent: Intent) {
        val stream = NativeStream(app, intent) { ended ->
            if (StreamSession.instance === ended) StreamSession.instance = null
            if (active === ended) active = null
        }
        StreamSession.instance = stream
        stream.start()
        active = stream
    }

    private fun run(stream: WorkerStream, fullscreen: Boolean) {
        var ab: com.limelight.desktop.streaming.WorkerAbRecorder? = null
        val outcome = try {
            val target = LinuxStreamLauncher.Target.from(stream.intent)
            val settings = LinuxStreamLauncher.settings(stream.prefConfig, fullscreen)
            DiagLog.i("Stream", "Starting ${target.appName} on ${target.host.displayName}, engine: worker (Moonlight Qt window): " + // l10n-ignore
                "${settings.width}x${settings.height} ${settings.framesPerSecond} FPS ${settings.bitrateKbps} kbps ${settings.codec}") // l10n-ignore
            // The shell asked the player before a game that replaces a running one (GameLauncher): the running game is quit
            launcher.launch(target, settings, LinuxClientIdentity(app.filesDir.toPath()), LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH) { session ->
                stream.worker = session
                ab = com.limelight.desktop.streaming.WorkerAbRecorder(session.process.pid(), session.logFile).also { it.start(session::isAlive) }
                EventQueue.invokeLater { window(false) }
            }
        } catch (failure: Exception) {
            LinuxStreamLauncher.Outcome.Failed(failure.message ?: failure.javaClass.simpleName)
        }
        ab?.finish()
        EventQueue.invokeLater {
            StreamSession.instance = null
            window(true)
            finish(stream, outcome)
        }
    }

    /** The shell comes back: with the result of a failure, else as it was (the player left the stream). */
    private fun finish(stream: WorkerStream, outcome: LinuxStreamLauncher.Outcome) {
        val res = stream.resources
        when (outcome) {
            is LinuxStreamLauncher.Outcome.Failed -> {
                DiagLog.e("Stream", "The stream did not start: ${outcome.message}") // l10n-ignore
                StreamOutcome.failed(stream, StreamResultKind.FAILED_TO_START, ResultText(
                    res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_connecting), outcome.message))
            }
            is LinuxStreamLauncher.Outcome.OtherGameRunning -> {
                DiagLog.e("Stream", "Another game runs on the PC (${outcome.serverState})") // l10n-ignore
                StreamOutcome.failed(stream, StreamResultKind.FAILED_TO_START, ResultText(
                    res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_connecting), outcome.serverState))
            }
            is LinuxStreamLauncher.Outcome.Ended -> if (outcome.error != null) {
                val text = describeStreamFailure(res, null, outcome.exitCode, null, false)
                StreamOutcome.failed(stream, StreamResultKind.CONNECTION_LOST,
                    text.copy(details = text.details + "\n\n" + outcome.error + "\n" + outcome.logFile))
            } else {
                DiagLog.i("Stream", "The stream ended (worker exit ${outcome.exitCode})") // l10n-ignore
                stream.startActivity(StreamOutcome.homeIntent(stream))
                stream.finish()
            }
        }
    }
}

/**
 * A stream as the shell sees it ([StreamSession], Android's DelosStreamActivity): its request ([intent]) and its settings with the
 * game's own values ([prefConfig]). The Moonlight worker draws the stream, its menu and its statistics in its own window, so the
 * shell's in-stream interface (loader, stream menu, overlay, exit portal) never shows over it: those parts of the session are the
 * in-process engine's (DELOS-linux #2) and refuse here.
 */
internal class WorkerStream(app: Context, intent: Intent) : StreamSession(app, intent) {
    @Volatile var worker: MoonlightQtWorker.Session? = null
    @Volatile private var finished = false

    override val isFinishing: Boolean get() = finished
    override fun finish() { finished = true }
    override val prefConfig: PreferenceConfiguration by lazy { PreferenceConfiguration.readPreferences(this) }
    override val connected: Boolean get() = worker?.isAlive() == true

    /** Ends the worker (the stream's window closes); the game keeps running on the PC. */
    override fun disconnect() {
        val session = worker ?: return
        Thread({ session.close() }, "DELOS stream stop").apply { isDaemon = true }.start()
    }

    override fun quitWithoutAsking() = unsupported()
    override fun blockInput() = Unit
    override fun setRuntimeBitrate(kbps: Int): Int = unsupported()
    override val surfaceController: StreamSurface get() = unsupported()
    override val launchStreamParameters: String get() = ""
    override val isLoaderCancellable: Boolean get() = false
    override fun cancelLoader() = unsupported()
    override fun onStreamLoaderGone() = Unit
    override fun toggleHUD() = unsupported()
    override fun toggleKeyboard() = unsupported()
    override fun captureScreenshot(onPicture: (StreamBitmap, StreamRect) -> Unit, onResult: (Boolean) -> Unit) = unsupported()
    override fun sendClipboard(force: Boolean): Boolean = unsupported()
    override fun getClipboard(delay: Int): Boolean = unsupported()
    override fun sendKeys(keys: ShortArray) = unsupported()
    override val specialKeys: List<String> get() = emptyList()
    override fun sendSpecialKey(index: Int) = unsupported()
    override val serverCmds: List<String>? get() = null
    override fun sendExecServerCmd(cmdId: Int) = unsupported()
    override val isLocalMouseCursorVisible: Boolean get() = false
    override fun toggleMouseLocalCursor() = unsupported()
    override fun setControllerRumbleIntensity(percent: Int) = unsupported()

    private fun unsupported(): Nothing =
        throw UnsupportedOperationException("The Moonlight worker draws the stream and its menu in its own window")
}
