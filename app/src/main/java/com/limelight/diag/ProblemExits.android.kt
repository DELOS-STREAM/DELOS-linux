package com.limelight.diag

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import java.io.IOException

/** The Android version, for [ProblemDetector]: the exit reasons exist from [ProblemDetector.EXIT_REASONS_SDK] on. */
internal fun systemSdk(): Int = Build.VERSION.SDK_INT

/**
 * How the app's earlier processes ended, as the system recorded it (Android 11 and later; empty before). An ANR newer than
 * [newerThanMs] (one not offered yet) also brings the main thread's stack from the system's thread dump ([AnrTrace]).
 */
internal fun exitRecords(context: Context, newerThanMs: Long): List<ExitRecord> {
    if (Build.VERSION.SDK_INT < ProblemDetector.EXIT_REASONS_SDK) return emptyList()
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
    return runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, 16) }.getOrDefault(emptyList())
        .filter { it.processName == context.packageName }
        .map { info ->
            val stack = if (info.reason == ApplicationExitInfo.REASON_ANR && info.timestamp > newerThanMs) anrStack(info) else ""
            ExitRecord(info.timestamp, info.pid, exitKind(info.reason), describe(info), stack)
        }
}

/** The main thread's stack of an ANR, from the dump the system kept; blank when it kept none or it cannot be read. */
@RequiresApi(ProblemDetector.EXIT_REASONS_SDK)
private fun anrStack(info: ApplicationExitInfo): String = try {
    info.traceInputStream?.bufferedReader()?.use { AnrTrace.mainThread(it.lineSequence()) }.orEmpty()
} catch (e: IOException) {
    DiagLog.w("Problem", "ANR thread dump unreadable: $e")
    ""
}

private fun exitKind(reason: Int) = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> ExitKind.CRASH
    ApplicationExitInfo.REASON_CRASH_NATIVE -> ExitKind.NATIVE_CRASH
    ApplicationExitInfo.REASON_ANR -> ExitKind.ANR
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> ExitKind.INITIALIZATION_FAILURE
    else -> ExitKind.OTHER
}

/** The system's own words for the exit ("signal 11 (SIGSEGV)", "user request after error: Input dispatching timed out"). */
@RequiresApi(ProblemDetector.EXIT_REASONS_SDK)
private fun describe(info: ApplicationExitInfo): String {
    val text = info.description?.toString().orEmpty()
    return if (info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && !text.contains("signal")) "signal ${info.status} $text".trim() else text
}

/** Calls [onActivity] with true when an activity of the app starts and false when one stops ([CrashReporter]'s session marker). */
internal fun watchActivities(app: Context, onActivity: (started: Boolean) -> Unit) {
    (app as? Application ?: app.applicationContext as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = onActivity(true)
        override fun onActivityStopped(activity: Activity) = onActivity(false)
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}
