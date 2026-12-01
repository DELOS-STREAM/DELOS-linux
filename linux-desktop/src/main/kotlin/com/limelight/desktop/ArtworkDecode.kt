// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/** Linux adaptation of Android 1.6.0 ArtDecode (b0037eb16): keep cover decoding off the UI and network pools. */
object ArtworkDecode {
    val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
    val dispatcher = Executors.newFixedThreadPool(threads) { task ->
        Thread(task, "DELOS artwork decode").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.asCoroutineDispatcher()
}
