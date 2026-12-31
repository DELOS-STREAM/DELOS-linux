// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The one thread that calls SDL in DELOS for Linux: the controllers' thread (LinuxInput), which pumps SDL's events. SDL wants its
 * video and its events on one thread (its windows' events are pumped there, and its window calls touch the same state), so every
 * other part that needs SDL, the HDR stream window (NativeHdrPresentation) above all, hands its SDL work to that thread ([call],
 * [post]); the thread runs the work between its polls ([drain]). With no such thread (tests, a program without the controllers'
 * loop) the caller's own thread runs the work. The one exception: the stream's rumble and its controller forwarding (SdlController)
 * call SDL's game controller functions from the stream's threads, which SDL2 guards with its joystick lock (SDL_LockJoysticks); they
 * touch no window or event state, and the controllers' native state has its own mutex.
 */
object SdlThread {
    private val tasks = LinkedBlockingQueue<FutureTask<*>>()
    @Volatile private var owner: Thread? = null

    /** The calling thread owns SDL from now on; it runs the handed-over work in [drain]. */
    fun claim() {
        owner = Thread.currentThread()
    }

    /** The owner stops: work still queued runs now, on the way out. */
    fun release() {
        owner = null
        drain()
    }

    /** Runs the work handed over since the last call. Owner thread. */
    fun drain() {
        while (true) (tasks.poll() ?: return).run()
    }

    /** Waits [ms] for the next turn, or until work is handed over, which it runs. Owner thread. */
    fun rest(ms: Long) {
        tasks.poll(ms, TimeUnit.MILLISECONDS)?.run()
    }

    /** Runs [work] on SDL's thread and returns its result; at once when the caller is that thread or there is none. */
    fun <T> call(work: () -> T): T {
        val current = owner
        if (current == null || current === Thread.currentThread()) return work()
        val task = FutureTask(work)
        tasks.add(task)
        while (true) {
            try {
                return task.get(WAIT_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // The owner stopped between the check and the hand-over: the work runs here instead of never
                if (owner == null && tasks.remove(task)) task.run()
            } catch (failure: ExecutionException) {
                throw failure.cause ?: failure
            }
        }
    }

    /** Hands [work] to SDL's thread without waiting for it. */
    fun post(work: () -> Unit) {
        if (owner == null || owner === Thread.currentThread()) work() else tasks.add(FutureTask(work, Unit))
    }

    /** Waits up to [timeoutMs] for SDL's thread to start (work at the app's start must not race its SDL setup); whether it runs. */
    fun awaitOwner(timeoutMs: Long): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (owner == null && System.nanoTime() < end) Thread.sleep(20)
        return owner != null
    }

    private const val WAIT_MS = 50L
}
