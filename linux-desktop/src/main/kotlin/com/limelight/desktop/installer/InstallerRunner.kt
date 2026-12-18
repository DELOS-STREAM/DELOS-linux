// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.installer

import com.limelight.diag.DiagLog
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the installer script for the window: its status, then the chosen work with one [InstallerEvent] per line. */
class InstallerRunner {
    enum class Result { DONE, FAILED, CANCELLED }

    @Volatile private var process: Process? = null
    @Volatile private var cancelled = false

    /** Runs `bash [script] [args]`, hands every event to [onEvent] and returns how it ended. Blocking. */
    fun work(script: File, args: List<String>, onEvent: (InstallerEvent) -> Unit): Result {
        cancelled = false
        var done = false
        var failed = false
        val started = runCatching {
            ProcessBuilder(listOf("bash", script.path) + args).redirectErrorStream(false)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
        }.getOrElse {
            DiagLog.e("Installer", "the installer script did not start: ${it.javaClass.simpleName}") // l10n-ignore
            return Result.FAILED
        }
        process = started
        // The script logs to its own file; its error stream is drained so it never blocks
        Thread({ started.errorStream.bufferedReader().useLines { lines -> lines.forEach { DiagLog.i("Installer", it.take(300)) } } }, "DELOS installer stderr")
            .apply { isDaemon = true }.start()
        started.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val event = InstallerEvent.parse(line) ?: return@forEach
                if (event is InstallerEvent.Done) done = true
                if (event is InstallerEvent.Error) failed = true
                onEvent(event)
            }
        }
        val exit = started.waitFor()
        process = null
        return when {
            cancelled -> Result.CANCELLED
            done && !failed && exit == 0 -> Result.DONE
            else -> Result.FAILED
        }
    }

    /** Stops the running script; the window shows the error page. */
    fun cancel() {
        cancelled = true
        process?.destroy()
    }

    companion object {
        /** The script's `--status`; an empty status (only the standard package offered) when it cannot run. Blocking. */
        fun status(script: File): InstallerStatus = InstallerStatus.parse(runCatching {
            val process = ProcessBuilder("bash", script.path, "--status", "--ui", "machine").redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor(60, TimeUnit.SECONDS)
            out
        }.getOrDefault(""))

        /** The command that starts the DELOS the flow installed. */
        fun launchCommand(flow: InstallerFlow): List<String> {
            val kind = if (flow.existing) flow.status.primary ?: InstallKind.STANDARD else flow.kind
            return when (kind) {
                InstallKind.STANDARD -> listOf("setsid", "-f", File(System.getProperty("user.home"), ".local/opt/delos-linux/bin/delos-linux").path)
                InstallKind.ARCH -> listOf("setsid", "-f", "/usr/bin/delos-linux")
                InstallKind.FLATPAK -> listOf("setsid", "-f", "flatpak", "run", "io.github.delos_stream.Delos")
            }
        }

        /** Starts the installed DELOS (Open DELOS on the last page). */
        fun openDelos(flow: InstallerFlow) {
            runCatching { ProcessBuilder(launchCommand(flow)).start() }
        }
    }
}
