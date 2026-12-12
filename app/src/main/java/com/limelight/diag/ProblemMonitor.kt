package com.limelight.diag

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Process

/**
 * Reads what the last run left and decides, once per problem, whether to offer a report (the state machine itself is
 * [ProblemDetector]). The ledger of what was already offered lives in the default preferences.
 */
object ProblemMonitor {
    private const val PREFS = "diag_problems"
    private var checked = false

    /** The problem to offer at this start of the shell, or null. Runs once per process; call it off the main thread. */
    @Synchronized
    fun detectAtStart(context: Context): Problem? {
        if (checked) return null
        checked = true
        val app = context.applicationContext
        val ledger = readLedger(app)
        val signals = StartSignals(
            nowMs = System.currentTimeMillis(), sdk = systemSdk(), currentPid = Process.myPid(),
            crash = CrashReporter.readCrash(), exits = exitRecords(app, ledger.exitMs), previousSession = CrashReporter.previousSession,
        )
        val detection = ProblemDetector.atStart(signals, ledger)
        writeLedger(app, detection.ledger)
        detection.problem?.let { DiagLog.i("Problem", "Offering a report: ${it.kind} ${it.summary}") }
        return detection.problem
    }

    /** A failed stream as a problem to offer (unless one was offered recently). */
    @Synchronized
    fun streamFailed(context: Context, title: String, details: String?): Problem? {
        val app = context.applicationContext
        val detection = ProblemDetector.streamFailed(readLedger(app), System.currentTimeMillis(), title, details)
        writeLedger(app, detection.ledger)
        return detection.problem
    }

    /** When a stream last started in this process (wall clock): a failed stream offered before it is out of date. */
    @Volatile private var streamStartedAtMs = 0L

    /** A stream started (the stream activity's connectionStarted). */
    @JvmStatic
    fun streamStarted() { streamStartedAtMs = System.currentTimeMillis() }

    /** Whether the offer for [problem] is out of date (ProblemDetector.outdated): the shell drops it instead of showing it. */
    fun outdated(problem: Problem): Boolean = ProblemDetector.outdated(problem, streamStartedAtMs).also {
        if (it) DiagLog.i("Problem", "Not offered: a stream started after ${problem.id}")
    }

    /** The user dismissed or reported [problem]: its crash files are not needed any more. */
    fun resolve(problem: Problem) {
        DiagLog.i("Problem", "Handled: ${problem.kind} ${problem.id}")
        if (problem.kind == ProblemKind.JAVA_CRASH) CrashReporter.clearCrash()
    }

    private fun readLedger(context: Context): ProblemLedger {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ProblemLedger(prefs.getLong("crash_ms", 0), prefs.getLong("exit_ms", 0), prefs.getLong("session_ms", 0), prefs.getLong("stream_offer_ms", 0))
    }

    private fun writeLedger(context: Context, ledger: ProblemLedger) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("crash_ms", ledger.crashMs).putLong("exit_ms", ledger.exitMs)
            .putLong("session_ms", ledger.sessionMs).putLong("stream_offer_ms", ledger.streamOfferMs).apply()
    }
}
