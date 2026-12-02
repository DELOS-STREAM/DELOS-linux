// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.*
import com.limelight.desktop.storage.LinuxDesktopSettings
import org.delos.backend.Backend
import java.security.cert.X509Certificate
/** Linux adapter only: no Compose, AWT or presentation state. */
class WorkerBackendCoordinator {
    fun start(host: LinuxDiscoveredHost, app: LinuxGameStreamTransport.GameStreamApp,
              certificate: X509Certificate, settings: LinuxDesktopSettings,
              existingGameAction: LinuxGameStreamTransport.ExistingGameAction): Backend.Session {
        val driver = object : Backend.Driver {
            override fun capabilities() = Backend.legacyCapabilities()
            override fun launch(request: Backend.Request, cancelled: java.util.concurrent.atomic.AtomicBoolean): Backend.Running {
                check(!cancelled.get()) { "Session cancelled before host validation" }
                val identity = LinuxClientIdentity()
                val verifiedApp = run {
                    LinuxGameStreamTransport(
                        host.addresses.first(), host.port, identity,
                        pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort,
                    ).use { transport ->
                        val serverInfo = transport.serverInfo()
                        check(transport.extractXmlString(serverInfo, "PairStatus", true) == "1") {
                            "The host did not verify the saved DELOS pairing identity over pinned HTTPS"
                        }
                        val authenticatedApps = transport.appList()
                        val verified = SelectedApplication.verify(app, authenticatedApps, nameLookup = true)
                        System.err.println("[DELOS selection] " + SelectedApplication.diagnostic(app, verified, authenticatedApps))
                        val serverState = transport.extractXmlString(serverInfo, "state", false).orEmpty()
                        val currentGameId = transport.currentGameId(serverInfo)
                        val currentGameUuid = transport.currentGameUuid(serverInfo)
                        val alreadySelected = currentGameId == app.id ||
                            (currentGameUuid.isNotBlank() && app.uuid.isNotBlank() && currentGameUuid.equals(app.uuid, ignoreCase = true))
                        System.err.println("[DELOS stream] worker session preflight: host state=$serverState currentgame=$currentGameId currentgameuuid=${currentGameUuid.ifBlank { "<missing>" }} selected appId=${app.id} selected appuuid=${app.uuid.ifBlank { "<missing>" }}")
                        if (serverState.endsWith("_SERVER_BUSY") && !alreadySelected) {
                            if (existingGameAction == LinuxGameStreamTransport.ExistingGameAction.ASK) {
                                throw LinuxGameStreamTransport.ExistingGameConflictException(currentGameId, currentGameUuid, serverState)
                            }
                            check(!cancelled.get()) { "Session cancelled before remote application termination" }
                            transport.quitGame()
                        }
                        verified
                    }
                }
                check(!cancelled.get()) { "Session cancelled before worker launch" }
                val worker = MoonlightQtWorker().start(MoonlightQtWorker.Request(host, verifiedApp, certificate, identity, settings))
                return object : Backend.Running {
                    override fun waitFor() = worker.waitFor()
                    override fun logFile() = worker.logFile
                    override fun failureMessage() = org.delos.backend.WorkerLog.failure(worker.logFile)
                    override fun close() = worker.close()
                }
            }
        }
        return Backend(driver).start(Backend.Request(1, host.addresses.first(), host.port, app.id, app.name,
            Backend.Configuration(settings.width, settings.height, settings.framesPerSecond, settings.bitrateKbps,
                settings.codec.name, settings.decoder.name == "SOFTWARE", settings.fullscreen, settings.framePacing, settings.audioChannels)))
    }
}
