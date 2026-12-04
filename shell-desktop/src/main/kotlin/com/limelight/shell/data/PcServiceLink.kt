package com.limelight.shell.data

import com.limelight.shell.platform.Context

/**
 * DELOS for Linux has no ComputerManagerService to bind to yet: nothing connects, so the library shows no PC. [onConnected]
 * takes Nothing because no binder exists here.
 */
@Suppress("UNUSED_PARAMETER")
internal class PcServiceLink(context: Context, onConnected: (Nothing) -> Unit, onDisconnected: () -> Unit) {
    fun bind() {}
    fun unbind() {}
}
