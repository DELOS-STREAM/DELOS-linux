// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.util.concurrent.TimeUnit

/** Read-only NetworkManager default-route state; Android uses ConnectivityManager.isActiveNetworkMetered at launch. */
internal object LinuxMeteredNetwork {
    enum class State(val metered: Boolean) { UNKNOWN(false), YES(true), NO(false), GUESS_YES(true), GUESS_NO(false) }
    private val reply = Regex("\\(\\s*<uint32 ([0-4])>\\s*,\\s*\\)")

    fun parse(value: String?): State = reply.matchEntire(value?.trim().orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        ?.let { State.entries[it] } ?: State.UNKNOWN

    /** Runs on the connection thread. Missing service, tool, permission or a timeout preserves the normal bitrate. */
    fun read(): State = runCatching {
        val process = ProcessBuilder("gdbus", "call", "--system", "--dest", "org.freedesktop.NetworkManager",
            "--object-path", "/org/freedesktop/NetworkManager", "--method", "org.freedesktop.DBus.Properties.Get",
            "org.freedesktop.NetworkManager", "Metered").redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            if (!process.waitFor(750, TimeUnit.MILLISECONDS)) State.UNKNOWN
            else if (process.exitValue() != 0) State.UNKNOWN
            else parse(process.inputStream.readNBytes(256).toString(Charsets.UTF_8))
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }.getOrDefault(State.UNKNOWN)
}
