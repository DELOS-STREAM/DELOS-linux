package com.limelight.shell

import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.KeyEvent

/**
 * DELOS for Linux has no volume dial of its own (Android: VolumeHud.android.kt): the volume keys belong to the desktop, which changes
 * the system volume and shows its own display for it, so the keys are never taken here.
 */
class VolumeHud private constructor() {
    fun handle(@Suppress("UNUSED_PARAMETER") event: KeyEvent): Boolean = false

    companion object {
        /** Windows that own input forward their volume keys here on Android; the desktop leaves them to the system. */
        @JvmStatic
        fun dispatch(@Suppress("UNUSED_PARAMETER") activity: Activity, @Suppress("UNUSED_PARAMETER") event: KeyEvent): Boolean = false
    }
}
