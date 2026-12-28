// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.GioSettingsPortal
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.settings.AppearanceStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The desktop's settings portal as [LinuxSystemTheme] needs it: replies and signal arguments as GVariant text. One thread uses it;
 * [cancel] alone may come from another.
 */
internal interface SettingsPortal : AutoCloseable {
    /** A [value] or the [error] that came instead. */
    class Reply(val value: String?, val error: String?)

    class Signal(val name: String, val arguments: String)

    /** Connects and listens to the portal's SettingChanged and the bus's NameOwnerChanged for the portal; the error, or null. */
    fun connect(): String?

    /** Asks for the colour scheme; starts the portal where the bus can. Bounded by a timeout. */
    fun read(): Reply

    /** Waits for signals and returns all that came, in order; none once it is cancelled. */
    fun signals(): List<Signal>

    /** Ends a wait, now and from now on. */
    fun cancel()
}

/**
 * The desktop's dark / light mode for the Auto theme ([SystemTheme]): `color-scheme` of the
 * [XDG Desktop Portal's settings](https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.Settings.html), read at the
 * start and followed by its signal, all on a daemon thread. Only the first frame of the Auto theme waits for the first answer, and never past
 * [firstAnswerMs] from the start ([settle]), so a light desktop does not see DELOS dark first. Without an answer there is no mode ([start]);
 * one that comes later fades in as any change does.
 *
 * The values are 1 (dark), 2 (light) and 0 (no preference), which is light: GNOME's Settings store `default` for their Light style and the
 * portals of GNOME and GTK report that as 0, so taking it for "no mode" would leave GNOME without Auto in its light style. KDE Plasma
 * reports 1 or 2 by the lightness of its colours and never 0. A value the portal does not define counts as 0, as it asks for.
 *
 * A mode once known stays while the portal is away (it restarts with an update or after a crash): the interface must not turn dark for a
 * moment. Only the portal's own word that it has no such setting takes it back.
 */
internal class LinuxSystemTheme(
    private val restartPauseMs: Long = RESTART_PAUSE_MS,
    private val firstAnswerMs: Long = FIRST_ANSWER_MS,
    private val update: (Boolean?) -> Unit = SystemTheme::update,
    private val open: () -> SettingsPortal,
) : AutoCloseable {
    private val closed = CountDownLatch(1)
    private val lock = Any()
    private var portal: SettingsPortal? = null
    private val startedAt = System.nanoTime()

    /** The first question is over: with a mode, without one, or failed. */
    private val answered = CountDownLatch(1)

    /** What is known now, for the diagnostic log. */
    @Volatile private var status = "asking the desktop"
        set(value) {
            if (value == field) return
            field = value
            log()
        }

    private val thread = Thread(::run, "DELOS system theme").apply { isDaemon = true; start() }

    /** Writes what is known to the diagnostic log, which opens later than this starts. */
    fun log() = DiagLog.i("Theme", "System theme: $status") // l10n-ignore

    /** Waits until the first question is over, at most for what is left of [firstAnswerMs] since the start; the rest of the start has run meanwhile. */
    fun awaitFirstAnswer() {
        answered.await(startedAt + TimeUnit.MILLISECONDS.toNanos(firstAnswerMs) - System.nanoTime(), TimeUnit.NANOSECONDS)
    }

    private fun run() {
        try {
            val opened = open()
            synchronized(lock) { portal = opened }
            try {
                if (closed.count > 0) follow(opened)
            } finally {
                synchronized(lock) { portal = null }
                opened.close()
            }
        } catch (failure: Throwable) {
            // Also a system without GIO (UnsatisfiedLinkError): the interface goes on with what is known
            status = "not followed: $failure"
        } finally {
            answered.countDown()
        }
    }

    private fun follow(portal: SettingsPortal) {
        portal.connect()?.let {
            status = "no session bus: $it"
            return
        }
        read(portal)
        answered.countDown()
        var pause = restartPauseMs
        var lostAt: Long? = null
        while (closed.count > 0) {
            val signals = portal.signals()
            for (signal in signals) if (signal.name == SETTING_CHANGED) changed(signal.arguments)?.let(::show)
            val owner = signals.lastOrNull { it.name == NAME_OWNER_CHANGED } ?: continue
            if (gone(owner.arguments)) {
                // Its signals come only from a running portal, and the bus starts it when it is asked. One that ends at every question
                // is asked ever less often
                val now = System.nanoTime()
                val calm = lostAt.let { it == null || now - it > TimeUnit.MILLISECONDS.toNanos(MAX_RESTART_PAUSE_MS * 2) }
                pause = if (calm) restartPauseMs else minOf(pause * 2, MAX_RESTART_PAUSE_MS)
                lostAt = now
                if (closed.await(pause, TimeUnit.MILLISECONDS)) return
            }
            read(portal)
        }
    }

    private fun read(portal: SettingsPortal) {
        repeat(ATTEMPTS) {
            val reply = portal.read()
            if (closed.count == 0L) return
            if (reply.value != null) return show(scheme(reply.value))
            val error = reply.error.orEmpty()
            val name = REMOTE_ERROR.find(error)?.groupValues?.get(1)
            if (name in NO_SETTING) return show(null)
            status = "no answer: $error"
            // A bus that names no portal says so at once; NameOwnerChanged tells when one comes. Only silence is worth asking again
            if (name != null && name != NO_REPLY) return
        }
    }

    private fun show(scheme: Int?) {
        update(scheme?.let { it == DARK })
        status = if (scheme == null) "the portal has no colour scheme" else "colour scheme $scheme, ${if (scheme == DARK) "dark" else "light"}"
    }

    /** Ends the thread and its bus connection. */
    override fun close() {
        synchronized(lock) {
            closed.countDown()
            portal?.cancel()
        }
        thread.join(CLOSE_MS)
    }

    companion object {
        const val PORTAL = "org.freedesktop.portal.Desktop"
        const val NAMESPACE = "org.freedesktop.appearance"
        const val KEY = "color-scheme"
        const val SETTING_CHANGED = "SettingChanged"
        const val NAME_OWNER_CHANGED = "NameOwnerChanged"
        private const val DARK = 1
        private const val ATTEMPTS = 3
        private const val RESTART_PAUSE_MS = 1_000L
        private const val MAX_RESTART_PAUSE_MS = 60_000L
        private const val CLOSE_MS = 1_000L

        /** How long after the start the first frame may still wait for the desktop's answer. */
        private const val FIRST_ANSWER_MS = 300L

        // Read wraps the value in two variants, ReadOne and the signal in one
        private val REPLY = Regex("""\(<+uint32 (\d+)>+,\)""")
        private val CHANGED = Regex("""\('$NAMESPACE', '$KEY', <+uint32 (\d+)>+\)""")
        private val REMOTE_ERROR = Regex("""GDBus\.Error:([\w.]+):""")
        private const val NO_REPLY = "org.freedesktop.DBus.Error.NoReply"

        /** The answers of a running portal without the setting: it does not know the key, or no backend of the desktop has settings. */
        private val NO_SETTING = setOf("org.freedesktop.portal.Error.NotFound", "org.freedesktop.DBus.Error.UnknownMethod",
            "org.freedesktop.DBus.Error.UnknownInterface", "org.freedesktop.DBus.Error.UnknownObject")

        internal fun scheme(reply: String): Int? = REPLY.matchEntire(reply)?.groupValues?.get(1)?.toIntOrNull()

        internal fun changed(arguments: String): Int? = CHANGED.matchEntire(arguments)?.groupValues?.get(1)?.toIntOrNull()

        /** NameOwnerChanged's (name, old owner, new owner): whether nobody has the name now. */
        internal fun gone(arguments: String): Boolean = arguments.endsWith(", '')")

        /**
         * Starts following the desktop. Null in Steam's Game Mode, which has no light mode to follow (the portal there would answer for the
         * desktop session's settings), and without a session bus. GIO is never asked for the address: it would start a bus of its own.
         */
        fun start(env: Map<String, String> = System.getenv()): LinuxSystemTheme? {
            if (WindowChrome.gamescope(env)) return null
            val address = busAddress(env) ?: return null
            return LinuxSystemTheme { GioSettingsPortal(address) }
        }

        internal fun busAddress(env: Map<String, String>): String? =
            env["DBUS_SESSION_BUS_ADDRESS"]?.takeIf { it.isNotBlank() }
                ?: env["XDG_RUNTIME_DIR"]?.let { File(it, "bus") }?.takeIf { it.exists() }?.let { "unix:path=$it" }
    }
}

/**
 * Before the first frame, on the window's thread: a profile on Auto takes the desktop's mode [theme] has found, waiting for it no longer than
 * [LinuxSystemTheme.awaitFirstAnswer] does. A fixed theme waits for nothing, nor does Auto where nothing is followed (null).
 */
internal fun AppearanceStore.settle(theme: LinuxSystemTheme?) {
    if (theme == null || !appearance.value.followSystem) return
    theme.awaitFirstAnswer()
    // The composition reads the store before it follows the system: without this its first frame would hold the mode of the store's making
    reload()
}
