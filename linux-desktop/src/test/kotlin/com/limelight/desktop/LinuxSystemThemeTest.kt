// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.SettingsPortal.Reply
import com.limelight.desktop.SettingsPortal.Signal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** How the desktop's colour scheme becomes the Auto theme's mode, with a portal made up here (GioSettingsPortalTest has a real bus). */
class LinuxSystemThemeTest {
    /** Answers what [answer] gives and hands on what [signal] sends; a read of a [silent] one ends only with [cancel]. */
    private class Portal(@Volatile var answer: Reply) : SettingsPortal {
        val reads = LinkedBlockingQueue<Reply>()
        val closed = CountDownLatch(1)
        @Volatile var silent = false
        private val cancelled = CountDownLatch(1)
        private val sent = LinkedBlockingQueue<List<Signal>>()

        fun signal(vararg signals: Signal) = sent.put(signals.toList())
        override fun connect(): String? = null
        override fun read(): Reply {
            reads.put(answer)
            if (silent) cancelled.await()
            return answer
        }
        override fun signals(): List<Signal> = sent.take()
        override fun cancel() {
            cancelled.countDown()
            sent.put(emptyList())
        }
        override fun close() = closed.countDown()
    }

    private val modes = LinkedBlockingQueue<Any>()
    private var theme: LinuxSystemTheme? = null

    @After fun close() { theme?.close() }

    private fun follow(portal: SettingsPortal) = LinuxSystemTheme(restartPauseMs = 1, update = { modes.put(it ?: NONE) }) { portal }.also { theme = it }
    private fun mode(): Any? = modes.poll(5, TimeUnit.SECONDS)
    private fun Portal.awaitRead() = assertTrue("The portal was not asked", reads.poll(5, TimeUnit.SECONDS) != null)

    /** Nothing more is told: a scheme sent after everything else is the next one heard. */
    private fun Portal.assertNothingElse() {
        signal(changed(1))
        assertEquals(true, mode())
    }

    @Test fun darkIsDarkAndNoPreferenceIsLight() {
        for ((scheme, dark) in listOf(0 to false, 1 to true, 2 to false, 7 to false)) {
            follow(Portal(value(scheme))).use { assertEquals("$scheme", dark, mode()) }
        }
    }

    @Test fun repliesAndSignalsOfOtherShapesAreNoScheme() {
        assertEquals(1, LinuxSystemTheme.scheme("(<<uint32 1>>,)"))
        assertEquals(2, LinuxSystemTheme.scheme("(<uint32 2>,)"))
        for (text in listOf("", "()", "(<<'dark'>>,)", "(<<int32 1>>,)", "(uint32 1,)", "(<<uint32 99999999999>>,)", "x(<<uint32 1>>,)")) assertNull(text, LinuxSystemTheme.scheme(text))
        assertEquals(1, LinuxSystemTheme.changed("('org.freedesktop.appearance', 'color-scheme', <uint32 1>)"))
        assertEquals(0, LinuxSystemTheme.changed("('org.freedesktop.appearance', 'color-scheme', <<uint32 0>>)"))
        for (text in listOf("('org.freedesktop.appearance', 'contrast', <uint32 1>)", "('org.gnome.desktop.interface', 'color-scheme', <'prefer-dark'>)")) assertNull(text, LinuxSystemTheme.changed(text))
    }

    @Test fun everyChangeIsHeardInOrder() {
        val portal = Portal(value(2))
        follow(portal)
        assertEquals(false, mode())
        portal.signal(Signal("SettingChanged", "('org.freedesktop.appearance', 'contrast', <uint32 1>)"), changed(1))
        assertEquals(true, mode())
        portal.signal(changed(0), changed(1))
        assertEquals(false, mode())
        assertEquals(true, mode())
        assertEquals("A signal needs no question", 1, portal.reads.size)
    }

    @Test fun aDesktopWithoutAPortalHasNoModeUntilOneComes() {
        val portal = Portal(Reply(null, "GDBus.Error:org.freedesktop.DBus.Error.ServiceUnknown: The name is not activatable"))
        follow(portal)
        portal.awaitRead()
        portal.answer = value(2)
        portal.signal(owner("'', ':1.9'"))
        assertEquals(false, mode())
        assertEquals("A bus that knows no portal is asked once", 1, portal.reads.size)
    }

    @Test fun aPortalWithoutTheSettingTakesTheModeBack() {
        for (error in listOf("portal.Error.NotFound", "DBus.Error.UnknownMethod", "DBus.Error.UnknownInterface")) {
            val portal = Portal(value(1))
            follow(portal).use {
                assertEquals(true, mode())
                portal.answer = Reply(null, "GDBus.Error:org.freedesktop.$error: no")
                portal.signal(owner("':1.2', ':1.9'"))
                assertEquals(error, NONE, mode())
            }
        }
    }

    @Test fun aRestartKeepsTheModeAndAsksAgain() {
        val portal = Portal(value(2))
        follow(portal)
        assertEquals(false, mode())
        portal.awaitRead()
        // It ends and does not come back by itself: the question starts it, and one that fails takes nothing back
        portal.answer = Reply(null, "GDBus.Error:org.freedesktop.systemd1.UnitFailed: no")
        portal.signal(owner("':1.2', ''"))
        portal.awaitRead()
        portal.answer = value(1)
        portal.signal(owner("'', ':1.9'"))
        assertEquals(true, mode())
    }

    @Test fun aSilentPortalIsAskedThriceAndHeardLater() {
        val portal = Portal(Reply(null, "Timeout was reached"))
        follow(portal)
        repeat(3) { portal.awaitRead() }
        portal.assertNothingElse()
        assertEquals(0, portal.reads.size)
    }

    @Test fun theEndCancelsAQuestionAndClosesTheBus() {
        val portal = Portal(value(1)).apply { silent = true }
        val following = follow(portal)
        portal.awaitRead()
        following.close()
        assertEquals("The bus connection stays open", 0, portal.closed.count)
        assertTrue("A mode was told after the end", modes.isEmpty())
        assertFalse(Thread.getAllStackTraces().keys.any { it.name == "DELOS system theme" && it.isAlive })
    }

    @Test fun aSystemWithoutGioHasNoMode() {
        LinuxSystemTheme(update = { modes.put(it ?: NONE) }) { throw UnsatisfiedLinkError("libgio-2.0.so.0") }.close()
        assertTrue(modes.isEmpty())
    }

    @Test fun gameModeAndASessionWithoutABusAreNotFollowed() {
        val bus = mapOf("DBUS_SESSION_BUS_ADDRESS" to "unix:path=/nowhere/bus")
        assertNull(LinuxSystemTheme.start(bus + ("XDG_CURRENT_DESKTOP" to "gamescope")))
        assertNull(LinuxSystemTheme.start(bus + ("GAMESCOPE_WAYLAND_DISPLAY" to "gamescope-0")))
        assertNull(LinuxSystemTheme.start(mapOf("XDG_CURRENT_DESKTOP" to "KDE")))
    }

    @Test fun theBusIsTheSessionsOwn() {
        val dir = Files.createTempDirectory("runtime").toFile()
        try {
            assertNull(LinuxSystemTheme.busAddress(mapOf("XDG_RUNTIME_DIR" to dir.path)))
            dir.resolve("bus").createNewFile()
            assertEquals("unix:path=$dir/bus", LinuxSystemTheme.busAddress(mapOf("XDG_RUNTIME_DIR" to dir.path, "DBUS_SESSION_BUS_ADDRESS" to "")))
            assertEquals("unix:abstract=x", LinuxSystemTheme.busAddress(mapOf("XDG_RUNTIME_DIR" to dir.path, "DBUS_SESSION_BUS_ADDRESS" to "unix:abstract=x")))
        } finally {
            dir.deleteRecursively()
        }
    }

    private companion object {
        const val NONE = "none"
        fun value(scheme: Int) = Reply("(<<uint32 $scheme>>,)", null)
        fun changed(scheme: Int) = Signal("SettingChanged", "('org.freedesktop.appearance', 'color-scheme', <uint32 $scheme>)")
        fun owner(owners: String) = Signal("NameOwnerChanged", "('org.freedesktop.portal.Desktop', $owners)")
    }
}
