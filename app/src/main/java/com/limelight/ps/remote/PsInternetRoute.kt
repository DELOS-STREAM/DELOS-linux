package com.limelight.ps.remote

import com.limelight.R
import com.limelight.ps.PsCodec
import com.limelight.ps.PsCtrl
import com.limelight.ps.PsException
import com.limelight.ps.PsLog
import com.limelight.ps.PsRoute
import com.limelight.ps.PsRoutes
import com.limelight.ps.PsTarget
import com.limelight.shell.platform.Context
import com.limelight.shell.ps.PsConsole
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Internet play as a [PsRoute] (docs/research/ps-remote-play-internet.md): the PSN session, the holes and the registration are made
 * when it opens; ctrl, the data hole and the switch follow PsConnection's steps. Each step gives the loader its stage name (a funny
 * line of its own), and a failure names the step it stopped at and the reason in the player's language. [close] works at any time,
 * also while [open] runs.
 */
class PsInternetRoute internal constructor(
    private val context: Context,
    private val console: PsConsole,
    private val stage: (String) -> Unit,
) : PsRoute {
    @Volatile private var session: PsRemoteSession? = null
    @Volatile private var closed = false
    /** The failure screen's name of the step running now. */
    @Volatile private var step: String? = null
    private var logged = 0

    private val opened: PsRemoteSession get() = session ?: throw PsException("internet play: not open")
    override val address: InetAddress get() = opened.consoleAddress.address
    override val target: PsTarget get() = opened.registered.target
    override val ctrlTries: Int get() = 1
    override val lateSessionId: Boolean get() = true

    private fun progress(s: PsRemoteStep) {
        step = context.getString(s.text)
        PsLog.i(TAG, "internet step: $s")
        stage(s.stage)
    }

    override fun open() {
        val s = PsRemotePlay.prepare(context, console.id, listOfNotNull(console.name, console.console.nickname), ::progress) { closed }
        session = s
        // close() may have come between: it saw no session, so this one closes here
        if (closed) { s.close(); throw PsException("internet play: closed") }
        try { s.open(::progress) }
        catch (e: PsRemoteException) {
            // The console did not join: a stale match (another console of that name, another account) is looked up again next time
            if (e.failure == PsRemoteFailure.CONSOLE_SILENT) PsnTokenStore.get(context).forgetConsoleDuid(console.id)
            throw e
        }
    }

    override fun ctrl(codec: PsCodec): PsCtrl { progress(PsRemoteStep.CTRL); return opened.ctrl(codec) }
    override fun ctrlFailed() = Unit

    override fun onCtrlMessage(type: Int, payload: ByteArray) {
        if (logged++ < LOG_LINES) PsLog.i(TAG, "internet ctrl message 0x%04x, %d bytes".format(type, payload.size))
        if (type == PsCtrl.LOGIN) PsLog.i(TAG, "internet login result ${payload.firstOrNull()?.let { it.toInt() and 0xFF }}")
        opened.onCtrlMessage(type)
    }

    override fun openData(): DatagramSocket { progress(PsRemoteStep.DATA_HOLE); return opened.openData() }
    override fun beforeStream() { progress(PsRemoteStep.SWITCH); opened.switchToStream() }
    override fun failedStage(e: Exception): String? =
        step?.let { context.getString(R.string.ps_remote_failed, it, context.getString(PsRemoteFailure.of(e).text)) }

    override fun close() {
        closed = true
        session?.close()
    }

    companion object {
        private const val TAG = "PsRemote"
        private const val LOG_LINES = 20

        /** Makes internet play PsConnection's route off this network and PsRoutes.metered Android's check (call once at start). */
        fun register() {
            PsRoutes.internet = PsRemotePlay
            PsRoutes.metered = PsRemotePlay::metered
        }
    }
}
