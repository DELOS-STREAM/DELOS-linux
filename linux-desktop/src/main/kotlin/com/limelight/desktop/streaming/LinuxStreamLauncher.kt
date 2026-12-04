// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.DelosStreamActivity
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.SelectedApplication
import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.storage.LinuxVideoCodec
import com.limelight.nvstream.http.NvHTTP
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Intent
import java.io.ByteArrayInputStream
import java.nio.file.Path
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import kotlin.math.roundToInt

/**
 * Starts a game on a paired PC and waits for the stream to end: the preflight (pinned HTTPS serverinfo, the app verified against the
 * host's list, a game already running quit or reported), then the Moonlight worker until the in-process engine replaces it
 * (DELOS-linux #2). The shared shell reaches it through the desktop Intent for DelosStreamActivity (Android's extras: [Target.from]),
 * which the window host routes here.
 */
class LinuxStreamLauncher(private val worker: MoonlightQtWorker = MoonlightQtWorker()) {
    sealed interface Outcome {
        /** The stream ran and ended; [error] is what the worker's log says went wrong, if anything. */
        data class Ended(val exitCode: Int, val error: String?, val logFile: Path) : Outcome
        /** Another game runs on the PC and [existing] was ASK: the shell asks the player first. */
        data class OtherGameRunning(val currentGameId: Int, val serverState: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** What to stream: the paired PC ([host], its pinned [certificate]) and the game. */
    data class Target(val host: LinuxDiscoveredHost, val certificate: X509Certificate, val appId: Int, val appUuid: String, val appName: String) {
        companion object {
            /** The target of the shell's stream request (ServerHelper.createStartIntent's extras); throws when a needed extra is missing. */
            fun from(intent: Intent): Target {
                val address = requireNotNull(intent.getStringExtra(DelosStreamActivity.EXTRA_HOST)) { "The stream request has no PC address" }
                val uuid = requireNotNull(intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)) { "The stream request has no PC id" }
                val name = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME)?.takeIf { it.isNotBlank() } ?: address
                val der = requireNotNull(intent.getByteArrayExtra(DelosStreamActivity.EXTRA_SERVER_CERT)) { "The PC is not paired (no pinned certificate)" }
                val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
                val port = intent.getIntExtra(DelosStreamActivity.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)
                // GameStream's default HTTPS port (NvHTTP keeps its constant private)
                val httpsPort = intent.getIntExtra(DelosStreamActivity.EXTRA_HTTPS_PORT, 0).takeIf { it > 0 } ?: 47984
                val host = LinuxDiscoveredHost(name, port, listOf(address), serverId = uuid, displayName = name, online = true, paired = true, httpsPort = httpsPort)
                return Target(host, certificate, intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0),
                    intent.getStringExtra(DelosStreamActivity.EXTRA_APP_UUID).orEmpty(), intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME).orEmpty())
            }
        }
    }

    /**
     * Starts [target] with [settings] as [identity] and blocks until the stream ends. [onStarted] runs once the worker window exists (the
     * shell hides its own window then). Call off the UI thread.
     */
    fun launch(
        target: Target, settings: LinuxDesktopSettings, identity: LinuxClientIdentity,
        existing: LinuxGameStreamTransport.ExistingGameAction, onStarted: (MoonlightQtWorker.Session) -> Unit,
    ): Outcome {
        var session: MoonlightQtWorker.Session? = null
        return try {
            val host = target.host
            val requested = LinuxGameStreamTransport.GameStreamApp(target.appId, 0, target.appName, target.appUuid, false)
            val verified = LinuxGameStreamTransport(
                host.addresses.first(), host.port, identity,
                pinnedServerCertificate = target.certificate, initialHttpsPort = host.httpsPort,
            ).use { transport ->
                val serverInfo = transport.serverInfo()
                check(transport.extractXmlString(serverInfo, "PairStatus", true) == "1") {
                    "The host did not verify the saved DELOS pairing identity over pinned HTTPS"
                }
                val apps = transport.appList()
                val app = SelectedApplication.verify(requested, apps, nameLookup = true)
                val state = transport.extractXmlString(serverInfo, "state", false).orEmpty()
                val currentId = transport.currentGameId(serverInfo)
                val currentUuid = transport.currentGameUuid(serverInfo)
                val selected = currentId == app.id || (currentUuid.isNotBlank() && app.uuid.isNotBlank() && currentUuid.equals(app.uuid, ignoreCase = true))
                if (state.endsWith("_SERVER_BUSY") && !selected) {
                    if (existing == LinuxGameStreamTransport.ExistingGameAction.ASK) return Outcome.OtherGameRunning(currentId, state)
                    transport.quitGame()
                }
                app
            }
            val started = worker.start(MoonlightQtWorker.Request(host, verified, target.certificate, identity, settings))
            session = started
            onStarted(started)
            val exit = started.waitFor()
            Outcome.Ended(exit, MoonlightQtWorker.failureMessage(started.logFile), started.logFile)
        } catch (failure: Exception) {
            Outcome.Failed(failure.message ?: failure.javaClass.simpleName)
        } finally {
            runCatching { session?.close() }
        }
    }

    companion object {
        /**
         * The worker's settings from the stream's own [prefs] (the profile with this game's values): resolution, frame rate, bitrate,
         * the codec (HEVC when forced, else H.264, the codecs the worker offers), the audio channels and frame pacing (off only for the
         * lowest latency). [fullscreen] is the window's state, which the stream keeps.
         */
        fun settings(prefs: PreferenceConfiguration, fullscreen: Boolean): LinuxDesktopSettings = LinuxDesktopSettings(
            width = prefs.width,
            height = prefs.height,
            framesPerSecond = prefs.fps.roundToInt(),
            bitrateKbps = prefs.bitrate,
            codec = if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC) LinuxVideoCodec.HEVC else LinuxVideoCodec.H264,
            audioChannels = prefs.audioConfiguration?.channelCount ?: 2,
            fullscreen = fullscreen,
            framePacing = prefs.framePacing != PreferenceConfiguration.FRAME_PACING_MIN_LATENCY,
        )
    }
}
