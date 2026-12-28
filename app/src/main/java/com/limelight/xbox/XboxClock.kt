package com.limelight.xbox

import java.util.concurrent.BlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Time as the Xbox code sees it, so tests run a minute's session in no time. The waits end with [XboxFailure.CANCELLED] on an interrupt. */
internal interface XboxClock {
    /** Milliseconds that only go forward. */
    fun now(): Long

    /** The next item of [queue], waiting at most [ms]; null when none came. */
    fun <T : Any> take(queue: BlockingQueue<T>, ms: Long): T?

    fun sleep(ms: Long)

    /** Runs [action] every [ms] on a thread of its own until closed. */
    fun every(ms: Long, action: () -> Unit): AutoCloseable
}

internal object SystemXboxClock : XboxClock {
    override fun now(): Long = System.nanoTime() / 1_000_000

    override fun <T : Any> take(queue: BlockingQueue<T>, ms: Long): T? = interruptible { queue.poll(ms, TimeUnit.MILLISECONDS) }

    override fun sleep(ms: Long) = interruptible { Thread.sleep(ms) }

    private inline fun <T> interruptible(wait: () -> T): T = try {
        wait()
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        throw XboxException(XboxFailure.CANCELLED, "wait")
    }

    override fun every(ms: Long, action: () -> Unit): AutoCloseable {
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "XboxTimer").apply { isDaemon = true } }
        timer.scheduleWithFixedDelay(action, ms, ms, TimeUnit.MILLISECONDS)
        return AutoCloseable { timer.shutdownNow() }
    }
}
