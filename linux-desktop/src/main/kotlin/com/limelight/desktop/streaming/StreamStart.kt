// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.desktop.protocol.StreamRefusedException
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.ResultText
import com.limelight.shell.describeStreamFailure
import com.limelight.shell.platform.ShellText
import com.limelight.utils.ServerHelper
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException

/** The PC did not answer the start: [errorCode] is Android's (0, or -408 once the attempts are used up), [portsBlocked] the port test's result. */
internal class HostUnreachableException(val errorCode: Int, val portsBlocked: Boolean, cause: Exception) : IOException(cause.message, cause)

/**
 * Asking the PC for the stream as Android does (NvConnection.java:443-490 with DelosStreamActivity.stageFailed): a PC that does not
 * answer, or answers with something that is no GameStream reply, may be waking, unlocking or starting, so it is asked again
 * [RETRY_DELAY_MS] later, [RETRIES] times; the next failure ends the start with -408 (a timeout). A PC that answers with a refusal
 * ends it at once, and so does a network that blocks the ports ([portsBlocked]).
 */
internal class StreamStart(
    /** The stream is still wanted; false once the player left it. */
    private val wanted: () -> Boolean,
    /** Tests whether this network blocks the ports ([MoonBridge] ML_PORT_FLAG_*); may take a few seconds. */
    private val portsBlocked: (Int) -> Boolean,
    /** The PC is asked again after this failure: the loader says that it is starting or unlocking. */
    private val waiting: (Exception) -> Unit,
    /** Waits this long, or until the player leaves the stream. */
    private val pause: (Long) -> Unit,
) {
    /** Runs [attempt] until it succeeds, fails for good or the stream is no longer wanted. */
    fun <T> run(attempt: () -> T): T {
        var tries = 0
        while (true) {
            val failure = try {
                return attempt()
            } catch (refusal: StreamRefusedException) {
                throw refusal
            } catch (refusal: HostHttpResponseException) {
                throw refusal
            } catch (unanswered: IOException) {
                unanswered
            } catch (malformed: XmlPullParserException) {
                malformed
            }
            if (!wanted()) throw failure
            val blocked = portsBlocked(PORT_FLAGS)
            if (blocked || tries >= RETRIES) throw HostUnreachableException(if (tries < RETRIES) 0 else TIMEOUT, blocked, failure)
            if (!wanted()) throw failure
            waiting(failure)
            tries++
            pause(RETRY_DELAY_MS)
        }
    }

    companion object {
        /** NvConnection.java:474: a third failure in a row is reported as a timeout. */
        const val RETRIES = 2
        const val RETRY_DELAY_MS = 2_000L
        const val TIMEOUT = -408

        /** The PC's HTTPS and HTTP ports, which the start needs. */
        const val PORT_FLAGS = MoonBridge.ML_PORT_FLAG_TCP_47984 or MoonBridge.ML_PORT_FLAG_TCP_47989

        /** DelosStreamActivity.stageFailed's connection test: whether this network blocks one of [portFlags]. */
        fun testPorts(portFlags: Int): Boolean {
            if (portFlags == 0) return false
            val result = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags)
            return result != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && result != 0
        }

        /**
         * What the player reads when starting [appName] ended with [failure]. Android shows a refusal's own sentence as a toast over a
         * general result; here the stream's window is gone with its result, so the sentence is the result's. What the PC or the
         * network said goes to the details. [ports] are the ports to check for a PC that did not answer.
         */
        fun describe(res: ShellText, appName: String, failure: Exception, ports: String?): ResultText {
            fun stage(errorCode: Int, ports: String? = null, blocked: Boolean = false) =
                describeStreamFailure(res, appName, errorCode, ports, blocked)
            fun ResultText.said(message: String?) = if (message.isNullOrBlank()) this else copy(details = "$details\n\n$message")
            return when (failure) {
                is StreamRefusedException -> stage(0).copy(sentence = res.getString(failure.text, *failure.args))
                is HostHttpResponseException -> stage(failure.errorCode).said(failure.message)
                is HostUnreachableException -> stage(failure.errorCode, ports, failure.portsBlocked).said(failure.message)
                else -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_connecting),
                    failure.message ?: failure.javaClass.simpleName)
            }
        }
    }
}
