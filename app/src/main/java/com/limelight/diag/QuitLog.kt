package com.limelight.diag

import com.limelight.nvstream.http.HostHttpResponseException
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import org.xmlpull.v1.XmlPullParserException

/** Diagnostic lines about Quit (docs/DIAGNOSTICS.md): never the PC's address or pin. */
object QuitLog {
    const val TAG = "Quit"

    /**
     * One line about the PC's answer to `cancel`: its `cancel` value, the failure and the time in milliseconds.
     * A cancel value of 0 is a refusal. A connection failure is named without its detail, which can hold the address.
     */
    @JvmStatic
    fun cancelLine(value: String?, error: Throwable?, elapsedMs: Long): String {
        val answer = value?.let { "cancel=$it" } ?: "no cancel value"
        val failure = when {
            error == null && value == "0" -> "refused"
            error == null -> return "PC answered $answer in $elapsedMs ms"
            error is HostHttpResponseException && error.errorCode == 599 -> "another device's stream is running"
            error is HostHttpResponseException -> "status ${error.errorCode}" +
                (error.errorMessage?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
            error is SocketTimeoutException -> "timed out"
            error is SSLException -> "secure connection failed"
            error is XmlPullParserException -> "malformed answer"
            error is IOException -> "unreachable"
            else -> error.javaClass.simpleName
        }
        return "Quit failed: $failure, $answer after $elapsedMs ms"
    }
}
