package com.limelight.shell.platform

import java.awt.EventQueue
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** DELOS for Linux's Log: Android's calls, written to standard error with the tag (the app log captures it). */
object Log {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    fun d(tag: String, msg: String): Int = write('D', tag, msg, null)
    fun i(tag: String, msg: String): Int = write('I', tag, msg, null)
    fun w(tag: String, msg: String): Int = write('W', tag, msg, null)
    fun w(tag: String, msg: String, tr: Throwable?): Int = write('W', tag, msg, tr)
    fun e(tag: String, msg: String): Int = write('E', tag, msg, null)
    fun e(tag: String, msg: String, tr: Throwable?): Int = write('E', tag, msg, tr)

    private fun write(level: Char, tag: String, msg: String, tr: Throwable?): Int {
        System.err.println("$level/$tag: $msg")
        tr?.printStackTrace()
        return 0
    }
}

/** Android's Process: this process's id, and a thread's priority. */
object Process {
    const val THREAD_PRIORITY_URGENT_DISPLAY = -8
    const val THREAD_PRIORITY_URGENT_AUDIO = -19

    fun myPid(): Int = ProcessHandle.current().pid().toInt()

    /** The calling thread's priority: an urgent one (below 0, Android's nice values) is the JVM's highest. */
    fun setThreadPriority(priority: Int) {
        Thread.currentThread().priority = if (priority < 0) Thread.MAX_PRIORITY else Thread.NORM_PRIORITY
    }
}

/**
 * Android's SystemClock on the JVM's monotonic clock: System.nanoTime itself, the base Compose for Desktop's frame times use, so a
 * time from here and a frame time can be compared (nothing in the shell needs boot time).
 */
object SystemClock {
    fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
    fun elapsedRealtime(): Long = uptimeMillis()
    fun elapsedRealtimeNanos(): Long = System.nanoTime()
}

/** The UI thread: on the desktop, AWT's event thread, which Compose for Desktop draws on. */
class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = if (EventQueue.isDispatchThread()) main else null
    }
}

/** Android's Handler on the UI thread: [post] and [postDelayed] run there, [removeCallbacks] drops what has not run yet. */
class Handler(@Suppress("UNUSED_PARAMETER") looper: Looper) {
    /** One post of a runnable; registered before it is scheduled, so a post from any thread runs exactly once. */
    private class Post(val r: Runnable) {
        @Volatile var future: ScheduledFuture<*>? = null
    }

    private val pending = HashMap<Runnable, MutableList<Post>>()

    fun post(r: Runnable): Boolean = postDelayed(r, 0)

    fun postDelayed(r: Runnable, delayMillis: Long): Boolean {
        val post = Post(r)
        synchronized(pending) { pending.getOrPut(r) { ArrayList() } += post }
        val run = Runnable { if (take(post)) r.run() }
        // Without a delay straight onto the UI thread's queue, as Android's post: in order, and already queued when post returns
        if (delayMillis <= 0) EventQueue.invokeLater(run)
        else post.future = timer.schedule({ EventQueue.invokeLater(run) }, delayMillis, TimeUnit.MILLISECONDS)
        return true
    }

    /** [uptimeMillis] on [SystemClock]'s clock. */
    fun postAtTime(r: Runnable, uptimeMillis: Long): Boolean = postDelayed(r, uptimeMillis - SystemClock.uptimeMillis())

    fun removeCallbacks(r: Runnable) {
        synchronized(pending) { pending.remove(r) }?.forEach { it.future?.cancel(false) }
    }

    fun removeCallbacksAndMessages(@Suppress("UNUSED_PARAMETER") token: Any?) {
        val all = synchronized(pending) { pending.values.flatten().also { pending.clear() } }
        all.forEach { it.future?.cancel(false) }
    }

    /** Whether [post] was still pending (not removed): it is taken off the list either way. */
    private fun take(post: Post): Boolean = synchronized(pending) {
        val list = pending[post.r] ?: return false
        val live = list.remove(post)
        if (list.isEmpty()) pending.remove(post.r)
        live
    }

    private companion object {
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "delos-handler").apply { isDaemon = true } }
    }
}
