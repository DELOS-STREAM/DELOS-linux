package com.limelight.update

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs one command and gives its exit code; [log] gets its output. The real one is [ProcessRunner.SYSTEM]. */
internal fun interface ProcessRunner {
    @Throws(IOException::class)
    fun run(command: List<String>, log: (String) -> Unit): Int

    companion object {
        /** A process with its output in the log; one that runs longer than 10 minutes is stopped and counts as failed. */
        val SYSTEM = ProcessRunner { command, log ->
            val process = ProcessBuilder(command).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
            process.inputStream.bufferedReader().useLines { lines -> lines.forEach { log(it.take(300)) } }
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly()
                throw IOException("${command.first()} did not finish")
            }
            process.exitValue()
        }
    }
}

/**
 * DELOS for Linux's [ApkInstaller]: installs a verified release file of [install] with that install's own tool and reports the outcome
 * through [onResult]; after a success [restart] starts the new DELOS and ends this one. Nothing needs a permission first.
 */
internal class LinuxPackageInstaller(
    private val install: LinuxInstall,
    private val work: () -> File,
    private val runner: ProcessRunner,
    private val log: (String) -> Unit,
) : ApkInstaller {
    var onResult: (InstallOutcome) -> Unit = {}
    var restart: (List<String>) -> Unit = {}

    override fun canInstall(): Boolean = true

    override fun openPermissionSettings() = Unit

    /** Blocking; the controller calls it off the main thread. A failed command that the user cancelled (pkexec) is [InstallOutcome.ABORTED]. */
    override fun install(apk: File) {
        val dir = work().apply { deleteRecursively(); mkdirs() }
        try {
            for (command in install.installCommands(apk, dir)) {
                log("running ${command.take(3).joinToString(" ")}")
                val exit = runner.run(command, log)
                if (exit != 0) {
                    log("${command.first()} exited with $exit")
                    onResult(if (command.first() == "pkexec" && exit in LinuxInstall.ABORTED_EXITS) InstallOutcome.ABORTED else InstallOutcome.FAILED)
                    return
                }
            }
        } finally {
            dir.deleteRecursively()
        }
        onResult(InstallOutcome.SUCCESS)
        restart(install.relaunch)
    }
}
