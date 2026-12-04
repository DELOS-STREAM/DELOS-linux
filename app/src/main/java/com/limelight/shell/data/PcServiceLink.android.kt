package com.limelight.shell.data

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.limelight.computers.ComputerManagerService
import com.limelight.shell.platform.Context

/**
 * The app's binding to [ComputerManagerService]: [onConnected] hears its binder once it is ready (on a thread of its own),
 * [onDisconnected] that it went away.
 */
internal class PcServiceLink(
    private val context: Context,
    private val onConnected: (ComputerManagerService.ComputerManagerBinder) -> Unit,
    private val onDisconnected: () -> Unit,
) {
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val b = service as ComputerManagerService.ComputerManagerBinder
            Thread {
                b.waitForReady()
                onConnected(b)
            }.start()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            onDisconnected()
        }
    }

    fun bind() {
        context.bindService(Intent(context, ComputerManagerService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun unbind() {
        context.unbindService(connection)
    }
}
