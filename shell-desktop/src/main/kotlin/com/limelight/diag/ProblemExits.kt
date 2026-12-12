package com.limelight.diag

import com.limelight.shell.platform.Context

/**
 * Linux has no API level: 0 is below [ProblemDetector.EXIT_REASONS_SDK], so the session marker is the signal for an
 * unclean exit, as on Android 10.
 */
internal fun systemSdk(): Int = 0

/** Linux keeps no history of how the app's earlier processes ended: the crash file and the session marker are the signals. */
@Suppress("UNUSED_PARAMETER")
internal fun exitRecords(context: Context, newerThanMs: Long): List<ExitRecord> = emptyList()

/**
 * DELOS for Linux has one window for the whole run: the app is in front from [CrashReporter.install] until the process ends
 * normally, when a shutdown hook marks the session as ended and waits for that write. A process that is killed or crashes
 * natively leaves the marker in front, which the next start reports as an unclean exit.
 */
internal fun watchActivities(@Suppress("UNUSED_PARAMETER") app: Context, onActivity: (started: Boolean) -> Unit) {
    onActivity(true)
    Runtime.getRuntime().addShutdownHook(Thread({
        onActivity(false)
        CrashReporter.awaitSessionWrite()
    }, "DiagSessionEnd"))
}
