package com.limelight.shell.data

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Where artwork is decoded, blurred and analysed: at most half the cores, at background priority. Before, every cover entering
 * the row and every focused game's background decoded on its own IO or Default thread at normal priority, so a focus move on a
 * four-core TV ran four PNG decodes against the main and render threads and the interface dropped frames (docs/gui/PERFORMANCE.md).
 * Network transfers stay on Dispatchers.IO.
 */
object ArtDecode {
    private val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)

    val dispatcher: CoroutineDispatcher = Executors.newFixedThreadPool(threads) { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "delos-art").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /**
     * The focused game's background: one thread of its own at normal priority, so its decode and blur never queue behind the covers
     * entering the row (the background showed up late after every focus move on a TV).
     */
    val hero: CoroutineDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, "delos-hero").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}
