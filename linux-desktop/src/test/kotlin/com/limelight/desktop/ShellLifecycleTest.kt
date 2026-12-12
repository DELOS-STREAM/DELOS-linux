// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.junit.Assert.assertEquals
import org.junit.Test

/** The shell's lifecycle under a stream in the same window, as Android's shell activity under the stream activity. */
class ShellLifecycleTest {
    private fun resumedShell(): Pair<ShellLifecycle, MutableList<Lifecycle.Event>> {
        val shell = ShellLifecycle()
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = false)
        val events = mutableListOf<Lifecycle.Event>()
        shell.lifecycle.addObserver(LifecycleEventObserver { _, event -> events += event })
        events.clear()
        return shell to events
    }

    /**
     * B while an HDR stream still decides its window, so the shell's launch is still in front (DELOS-STREAM/DELOS-linux#20): the stream
     * ends, and the shell is paused and resumed, so its return from the stream ends the launch scene and gives the focus back.
     */
    @Test fun aStreamEndedWhileTheShellShowedItsLaunchReturnsToTheShell() {
        val (shell, events) = resumedShell()
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = true)
        assertEquals(emptyList<Lifecycle.Event>(), events)
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = false)
        assertEquals(listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_RESUME), events)
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = false)
        assertEquals("the return runs once", 2, events.size)
    }

    /** A stream that covered the shell stops it, and its end starts and resumes it once. */
    @Test fun aStreamThatCoveredTheShellReturnsOnce() {
        val (shell, events) = resumedShell()
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = true)
        shell.follow(Lifecycle.State.RESUMED, covered = true, streaming = true)
        shell.follow(Lifecycle.State.RESUMED, covered = false, streaming = false)
        assertEquals(listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME), events)
    }
}
