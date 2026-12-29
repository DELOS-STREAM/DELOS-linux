package com.limelight.shell

import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.internal.MainDispatcherFactory

/**
 * The main thread of a test that draws a scene by hand: what is sent to it runs between the frames ([run]) on the test's own thread. Without it nothing
 * that collects with a lifecycle would ever get a second value there. While no scene is [open] the main thread is Swing's, as outside of tests.
 */
object SceneMain : MainCoroutineDispatcher() {
    private val waiting = ConcurrentLinkedQueue<Runnable>()
    @Volatile private var owner: Thread? = null

    fun open() { waiting.clear(); owner = Thread.currentThread() }
    fun close() { owner = null; waiting.clear() }
    fun run() { while (true) (waiting.poll() ?: return).run() }

    override val immediate: MainCoroutineDispatcher = object : MainCoroutineDispatcher() {
        override val immediate get() = this
        override fun isDispatchNeeded(context: CoroutineContext) = Thread.currentThread() !== owner
        override fun dispatch(context: CoroutineContext, block: Runnable) = SceneMain.dispatch(context, block)
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (owner != null) waiting += block else SwingUtilities.invokeLater(block)
    }
}

/** Found by the coroutines' service loader before Swing's. */
@OptIn(InternalCoroutinesApi::class)
class SceneMainFactory : MainDispatcherFactory {
    override val loadPriority get() = 10
    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher = SceneMain
}
