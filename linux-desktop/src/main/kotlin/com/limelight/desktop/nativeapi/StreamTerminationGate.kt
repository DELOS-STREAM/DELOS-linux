// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.util.concurrent.atomic.AtomicBoolean

/** Accepts one native termination notification per stream session. */
class StreamTerminationGate {
    private val claimed = AtomicBoolean(false)
    fun claim(): Boolean = claimed.compareAndSet(false, true)
}
