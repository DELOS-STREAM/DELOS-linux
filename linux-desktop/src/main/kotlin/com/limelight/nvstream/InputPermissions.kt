// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.nvstream

import com.limelight.nvstream.input.HostInput

/** The shared [InputPermissionWatch] for DELOS for Linux's own connection to a PC, which is no [NvConnection]. */
internal class InputPermissions(denied: (HostInput) -> Unit) {
    private val watch = InputPermissionWatch(denied)

    /** The stream runs; [permission] is what this start's serverinfo said, -1 for a host without permissions. */
    fun streamStarted(permission: Int) = watch.streamStarted(permission)

    /** The player used [input]; any thread. */
    fun used(input: HostInput) = watch.used(input)
}
