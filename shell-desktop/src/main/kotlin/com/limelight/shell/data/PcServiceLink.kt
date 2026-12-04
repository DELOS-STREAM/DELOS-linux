package com.limelight.shell.data

import com.limelight.computers.ComputerManagerService
import com.limelight.shell.platform.Context

/**
 * DELOS for Linux's link to [ComputerManagerService]: one service for the app, created on the first [bind] (as Android
 * creates its bound service once); [onConnected] hears its binder on a thread of its own, as on Android. [unbind] stops the
 * polling, as Android's onUnbind does. The service lives as long as the app, so [onDisconnected] is never called.
 */
internal class PcServiceLink(
    private val context: Context,
    private val onConnected: (ComputerManagerService.ComputerManagerBinder) -> Unit,
    @Suppress("unused") private val onDisconnected: () -> Unit,
) {
    fun bind() {
        val binder = service(context).binder
        Thread {
            binder.waitForReady()
            onConnected(binder)
        }.start()
    }

    fun unbind() {
        service(context).binder.stopPolling()
    }

    private companion object {
        private var service: ComputerManagerService? = null

        @Synchronized
        fun service(context: Context): ComputerManagerService = service ?: ComputerManagerService(context).also { service = it }
    }
}
