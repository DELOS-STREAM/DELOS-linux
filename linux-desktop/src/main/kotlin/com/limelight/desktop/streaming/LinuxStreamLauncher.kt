// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.SelectedApplication
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import java.nio.file.Path

/**
 * Starts a game on a paired PC and waits for the stream to end: the same preflight the look-alike library did
 * (pinned HTTPS serverinfo, the app verified against the host's list, the running game quit or reported), then the
 * Moonlight worker until the in-process engine replaces it (DELOS-linux #2). The shared shell reaches it through the
 * desktop Intent for DelosStreamActivity (same extras as Android), routed by the window host.
 */
class LinuxStreamLauncher(
    private val certificates: LinuxHostCertificateStore = LinuxHostCertificateStore(),
    private val worker: MoonlightQtWorker = MoonlightQtWorker(),
) {
    sealed interface Outcome {
        /** The stream ran and ended; [error] is what the worker's log says went wrong, if anything. */
        data class Ended(val exitCode: Int, val error: String?, val logFile: Path) : Outcome
        /** Another game runs on the PC and [existing] was ASK: the shell asks the player first. */
        data class OtherGameRunning(val currentGameId: Int, val serverState: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /**
     * Starts [appId] ([appUuid], [appName]) on [host] and blocks until the stream ends. [onStarted] runs once the worker
     * window exists (the shell hides its own window then). Call off the UI thread.
     */
    fun launch(
        host: LinuxDiscoveredHost, appId: Int, appUuid: String, appName: String, settings: LinuxDesktopSettings,
        existing: LinuxGameStreamTransport.ExistingGameAction, onStarted: (MoonlightQtWorker.Session) -> Unit,
    ): Outcome {
        var session: MoonlightQtWorker.Session? = null
        return try {
            val certificate = certificates.load(host) ?: return Outcome.Failed("The paired host certificate is unavailable")
            val requested = LinuxGameStreamTransport.GameStreamApp(appId, 0, appName, appUuid, false)
            val verified = LinuxGameStreamTransport(
                host.addresses.first(), host.port, LinuxClientIdentity(),
                pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort,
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
            val started = worker.start(MoonlightQtWorker.Request(host, verified, certificate, LinuxClientIdentity(), settings))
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
}
