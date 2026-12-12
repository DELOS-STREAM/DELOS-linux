// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/**
 * A DELOS native library the dynamic linker refused (DELOS-STREAM/DELOS-linux#18): [library] is DELOS's library, [missing] the
 * dependency the linker could not find (what `ldd` lists as "not found"), [detail] the linker's message with the home folder as `~`.
 */
data class NativeLoadFailure(val library: String, val missing: String?, val detail: String) {
    /** One line for the log and the stream's result details. */
    val summary: String get() = if (missing != null) "$library needs $missing, which this system does not have" else "$library: $detail" // l10n-ignore

    /**
     * The error toast's text, or null for an optional library (trailers, the volume dial, HDR) whose feature simply stays off. The
     * stream core says streams cannot start, the controller adapter that no controller is connected; the missing file follows.
     */
    fun noticeText(getString: (Int) -> String): String? {
        val text = when (library) {
            "libmoonlight-common-c.so", "libdelos-core-bridge.so" -> getString(com.limelight.R.string.stream_result_start_title)
            "libdelos-sdl-controller.so" -> getString(com.limelight.R.string.debug_no_pads_label)
            else -> return null
        }
        return "$text · ${missing ?: library}"
    }

    companion object {
        fun of(library: String, error: Throwable, home: String? = System.getProperty("user.home")): NativeLoadFailure {
            val message = error.message.orEmpty()
                .let { if (!home.isNullOrEmpty()) it.replace(home, "~") else it }
                .ifEmpty { error.javaClass.simpleName }
            return NativeLoadFailure(library, MISSING.find(message)?.groupValues?.get(1), message)
        }

        /** glibc's dlopen error: "<library path>: libcrypto.so.4: cannot open shared object file: No such file or directory". */
        private val MISSING = Regex("""([^\s:/]+\.so[.\d]*): cannot open shared object file""")
    }
}

/**
 * The native libraries that failed to load in this process. The window's shell shows each one ([observe]); the core's failure ends a
 * stream start with its details instead of a missing JNI method ([NativeMoonlightCore.failure]).
 */
object NativeLoadFailures {
    private val failures = ArrayList<NativeLoadFailure>()
    private val observers = ArrayList<(NativeLoadFailure) -> Unit>()

    /** Records [error] for [library]. The diagnostic log may not exist yet (the core loads before the window), so stderr gets it. */
    fun record(library: String, error: Throwable): NativeLoadFailure {
        val failure = NativeLoadFailure.of(library, error)
        System.err.println("[DELOS native] ${failure.summary} (${failure.detail})") // l10n-ignore
        val notify = synchronized(this) {
            failures += failure
            observers.toList()
        }
        notify.forEach { it(failure) }
        return failure
    }

    /** The first recorded failure of one of [libraries], or null. */
    fun firstOf(libraries: Set<String>): NativeLoadFailure? = synchronized(this) { failures.firstOrNull { it.library in libraries } }

    /** Calls [observer] for every failure so far and every later one, on the recording thread, until the result is closed. */
    fun observe(observer: (NativeLoadFailure) -> Unit): AutoCloseable {
        val earlier = synchronized(this) {
            observers += observer
            failures.toList()
        }
        earlier.forEach(observer)
        return AutoCloseable { synchronized(this) { observers -= observer } }
    }
}
