package com.limelight.shell

import android.os.Handler

/** Calls [end] [NO_FRAME_MS] after a start could not bring a picture any more by itself; [end] looks whether one came ([noFrameEndsStream]). Main thread. */
class NoFrameLimit(private val handler: Handler, private val end: Runnable) {
    /** The connection stands: its first picture may take so long. */
    fun connected() = begin()

    /**
     * The surface is gone and with it the connection, which starts only once. Still [connecting] nobody else tells the loader's end: a console
     * that wakes or a queue would be waited for without a limit. Once connected the limit runs already.
     */
    fun surfaceLost(connecting: Boolean) { if (connecting) begin() }

    private fun begin() {
        handler.removeCallbacks(end)
        handler.postDelayed(end, NO_FRAME_MS)
    }
}
