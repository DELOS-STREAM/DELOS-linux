package com.limelight.shell.platform

/**
 * Android's Display constants as the display classification uses them, with Android's values. DELOS for Linux makes no
 * Display objects: its screens are AWT's (DisplayInventory), described with these ids, states and flags.
 */
class Display private constructor() {
    companion object {
        const val DEFAULT_DISPLAY = 0

        const val STATE_UNKNOWN = 0
        const val STATE_OFF = 1
        const val STATE_ON = 2
        const val STATE_DOZE = 3
        const val STATE_DOZE_SUSPEND = 4
        const val STATE_VR = 5
        const val STATE_ON_SUSPEND = 6

        const val FLAG_SUPPORTS_PROTECTED_BUFFERS = 1
        const val FLAG_SECURE = 2
        const val FLAG_PRIVATE = 4
        const val FLAG_PRESENTATION = 8
        const val FLAG_ROUND = 16
    }
}
