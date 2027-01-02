package com.limelight.shell

import com.limelight.DelosStreamActivity
import com.limelight.shell.platform.Intent
import com.limelight.shell.side.streamConsole
import com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA

/** A start that reaches a running stream (in Picture-in-Picture, or on an external display): Android opens no second stream activity. */
object StreamSwitch {
    /** Whether [next] starts another stream than the [running] one; false for the same one, and for an intent that starts none. */
    @JvmStatic
    fun isOther(running: Intent, next: Intent): Boolean {
        val wanted = stream(next) ?: return false
        return wanted != stream(running)
    }

    /** What the intent streams: the console (and the cloud's game), or the PC and its app. */
    private fun stream(intent: Intent): List<Any?>? {
        intent.streamConsole()?.let { return listOf(it, intent.getStringExtra(XBOX_PRODUCT_EXTRA)) }
        val pc = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID) ?: return null
        return listOf(pc, intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0))
    }
}
