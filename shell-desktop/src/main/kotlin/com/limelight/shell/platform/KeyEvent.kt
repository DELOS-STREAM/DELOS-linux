package com.limelight.shell.platform

/**
 * Android's KeyEvent on the desktop: what the shell reads of a key. DELOS for Linux's host makes one for each key and
 * pad button, with Android's key codes ([ShellKeys]) and sources, so the shell's key rules run unchanged.
 */
class KeyEvent(
    val downTime: Long,
    val eventTime: Long,
    val action: Int,
    val keyCode: Int,
    val repeatCount: Int,
    val metaState: Int = 0,
    val deviceId: Int = 0,
    val scanCode: Int = 0,
    val flags: Int = 0,
    val source: Int = 0,
) {
    val isCanceled: Boolean get() = flags and FLAG_CANCELED != 0
    val isCtrlPressed: Boolean get() = metaState and META_CTRL_ON != 0
    val isAltPressed: Boolean get() = metaState and META_ALT_ON != 0
    val isShiftPressed: Boolean get() = metaState and META_SHIFT_ON != 0
    val isMetaPressed: Boolean get() = metaState and META_META_ON != 0

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val FLAG_CANCELED = 0x20
        /** Android's mark on a key it made of an unused one (B's Back); DELOS for Linux's host makes none. */
        const val FLAG_FALLBACK = 0x400
        const val META_SHIFT_ON = 0x1
        const val META_ALT_ON = 0x2
        const val META_CTRL_ON = 0x1000
        const val META_META_ON = 0x10000

        private val names: Map<Int, String> by lazy {
            ShellKeys::class.java.declaredFields.filter { it.name.startsWith("KEYCODE_") && it.type == Int::class.javaPrimitiveType }
                .associate { it.getInt(null) to it.name }
        }

        /** Android's name of a key code ("KEYCODE_BUTTON_L1"), or the number as text when it has none. */
        @JvmStatic fun keyCodeToString(keyCode: Int): String = names[keyCode] ?: keyCode.toString()
    }
}
