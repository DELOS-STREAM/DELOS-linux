// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertNotNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** gamescope's focus watch failing on the way (an X error): the pads must not stay ignored for the rest of the session (DELOS-linux#49). */
class GamescopeFocusTest {
    /** One gamescope root: the app it focuses, Steam's touch mode, and what DELOS writes to it. */
    private class FakeRoot : GamescopeFocus.Xlib {
        @Volatile var focusedApp = DELOS
        @Volatile var failing = false
        @Volatile var mode = STEAM_LEFT_CLICK.toLong()
        @Volatile var focusReads = 0
        /** Whether the root has GAMESCOPE_FOCUSED_APP, and whether it holds an app. */
        var tellsFocus = true
        var anyApp = true
        val writes = CopyOnWriteArrayList<Long>()
        val closed = CountDownLatch(1)
        /** Kept: the watch reads a property's value after the call that handed it out. */
        private val values = CopyOnWriteArrayList<Memory>()

        override fun XOpenDisplay(name: String?): Pointer? = null
        override fun XCloseDisplay(display: Pointer): Int = 0.also { closed.countDown() }
        override fun XDefaultRootWindow(display: Pointer) = NativeLong(ROOT)
        override fun XInternAtom(display: Pointer, name: String, onlyIfExists: Boolean) =
            NativeLong(if (name == "GAMESCOPE_FOCUSED_APP") FOCUS_ATOM else MODE_ATOM)

        override fun XGetWindowProperty(display: Pointer, window: NativeLong, property: NativeLong, offset: NativeLong, length: NativeLong,
            delete: Boolean, type: NativeLong, actualType: NativeLongByReference, actualFormat: IntByReference, items: NativeLongByReference,
            bytesAfter: NativeLongByReference, data: PointerByReference): Int {
            if (property.toLong() == FOCUS_ATOM && !tellsFocus) return 0
            actualType.value = type
            if (property.toLong() == FOCUS_ATOM && !anyApp) {
                actualFormat.value = 32
                return 0
            }
            val value = if (property.toLong() == FOCUS_ATOM) {
                check(!failing) { "the X connection went away" }
                focusReads++
                focusedApp
            } else mode
            actualFormat.value = 32
            items.value = NativeLong(1)
            data.value = Memory(Native.LONG_SIZE.toLong()).apply { setNativeLong(0, NativeLong(value)) }.also(values::add)
            return 0
        }

        override fun XChangeProperty(display: Pointer, window: NativeLong, property: NativeLong, type: NativeLong, format: Int, mode: Int,
            data: Pointer, count: Int): Int {
            val written = data.getNativeLong(0).toLong()
            writes += written
            this.mode = written
            return 0
        }

        override fun XFree(data: Pointer) = 0
        override fun XFlush(display: Pointer) = 0
        /** No Steam overlay window: Steam's keyboard stays closed. */
        override fun XQueryTree(display: Pointer, window: NativeLong, root: NativeLongByReference, parent: NativeLongByReference,
            children: PointerByReference, count: IntByReference) = 0
    }

    private val changes = CopyOnWriteArrayList<Boolean>()

    @Before fun jnaWorksHere() {
        // JNA's native part (this JNA has none for every platform, Apple Silicon's among them)
        assumeTrue("JNA has no native library here", runCatching { Memory(8) }.isSuccess)
    }

    @Test fun aWatchThatFailsWhileSteamsMenuIsOverDelosLetsThePadsCountAgain() {
        val root = FakeRoot()
        val watch = GamescopeFocus(root, listOf(Pointer(1)), DELOS, changes::add).watch()
        waitFor { root.writes.size == 1 }
        root.focusedApp = STEAM
        waitFor { root.writes.size == 2 }
        assertEquals(listOf(false), changes)
        root.failing = true
        assertTrue(root.closed.await(5, TimeUnit.SECONDS))
        watch.close()
        assertTrue("The pads count again", GamescopeFocus.focused)
        assertEquals(listOf(false, true), changes)
        assertEquals("Passthrough while DELOS had the focus, Steam's mode back since", listOf(PASSTHROUGH, STEAM_LEFT_CLICK), root.writes)
    }

    @Test fun aWatchThatFailsWhileDelosHasTheFocusGivesTheTouchModeBackAndKeepsThePads() {
        val root = FakeRoot()
        val watch = GamescopeFocus(root, listOf(Pointer(1)), DELOS, changes::add).watch()
        waitFor { root.writes.size == 1 && root.focusReads >= 1 }
        root.failing = true
        assertTrue(root.closed.await(5, TimeUnit.SECONDS))
        watch.close()
        assertTrue("The pads keep counting", GamescopeFocus.focused)
        assertTrue("No change of focus was heard: $changes", changes.isEmpty())
        assertEquals(listOf(PASSTHROUGH, STEAM_LEFT_CLICK), root.writes)
    }

    /** The Flatpak in Game Mode sees only the games' X server, which does not tell the focused app: every button was ignored. */
    @Test fun withoutARootThatTellsTheFocusedAppThePadsCount() {
        val root = FakeRoot().apply { tellsFocus = false }
        assertNull(GamescopeFocus.of(root, listOf(Pointer(1)), DELOS, changes::add))
        assertTrue("its display is closed", root.closed.await(0, TimeUnit.SECONDS))
        assertTrue(GamescopeFocus.focused)
        assertTrue("$changes", changes.isEmpty())
        assertTrue("its touch mode stays Steam's", root.writes.isEmpty())
    }

    @Test fun aRootThatTellsNoFocusedAppYetIsWatched() {
        val root = FakeRoot().apply { anyApp = false }
        val watch = assertNotNull(GamescopeFocus.of(root, listOf(Pointer(1)), DELOS, changes::add))
        watch.watch()
        waitFor { changes.isNotEmpty() }
        watch.close()
        assertEquals(listOf(false), changes)
        // The next test starts with the pads counting, as a new DELOS does
        val next = FakeRoot()
        val again = GamescopeFocus(next, listOf(Pointer(1)), DELOS, changes::add).watch()
        waitFor { GamescopeFocus.focused }
        next.failing = true
        assertTrue(next.closed.await(5, TimeUnit.SECONDS))
        again.close()
    }

    @Test fun gamescopesFirstServerIsAskedAlsoWhereTheSandboxDoesNotListIt() {
        assertEquals(listOf(":0", ":1"), GamescopeFocus.displayNames(listOf("X1")))
        assertEquals(listOf(":0", ":1", ":99"), GamescopeFocus.displayNames(listOf("X1", "X0", "X99", "other")))
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            check(System.nanoTime() < end) { "timed out" }
            Thread.sleep(10)
        }
    }

    private companion object {
        const val DELOS = 3_000_000_001L
        const val STEAM = 769L
        const val ROOT = 10L
        const val FOCUS_ATOM = 1L
        const val MODE_ATOM = 2L
        const val STEAM_LEFT_CLICK = 1L
        const val PASSTHROUGH = TouchModeClaim.PASSTHROUGH.toLong()
    }
}
