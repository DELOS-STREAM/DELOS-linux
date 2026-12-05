package com.limelight.ps

import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Log

/**
 * The PlayStation code's log: every line goes to logcat as before and to the diagnostic log (DiagLog), so a problem report
 * of a console stream contains it. Exported reports pass through the scrubber, which knows the consoles and the PSN account
 * (ScrubContextCollector). For lines that are not per frame or per packet (rule K5): the call sites log only bounded events.
 */
internal object PsLog {
    fun i(tag: String, message: String) {
        Log.i(tag, message)
        DiagLog.i(tag, message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        DiagLog.w(tag, message)
    }

    /** A warning with the exception's own message (no stack trace: these are expected network failures). */
    fun w(tag: String, message: String, error: Throwable) {
        Log.w(tag, message, error)
        DiagLog.w(tag, "$message: $error")
    }
}
