package com.limelight.shell.platform

/**
 * Android's MotionEvent on the desktop: what the shell reads of a touch, a pointer or a stick. DELOS for Linux's host makes one
 * per event with Android's actions, tool types, sources and axes, so the shell's input rules run unchanged.
 */
class MotionEvent(
    val actionMasked: Int,
    val source: Int,
    val deviceId: Int = 0,
    val actionIndex: Int = 0,
    private val toolTypes: IntArray = intArrayOf(TOOL_TYPE_UNKNOWN),
    private val axes: Map<Int, Float> = emptyMap(),
    val eventTime: Long = SystemClock.uptimeMillis(),
) {
    val action: Int get() = actionMasked or (actionIndex shl 8)
    val pointerCount: Int get() = toolTypes.size

    fun getToolType(pointerIndex: Int): Int = toolTypes.getOrElse(pointerIndex) { TOOL_TYPE_UNKNOWN }
    fun getAxisValue(axis: Int): Float = axes[axis] ?: 0f

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_OUTSIDE = 4
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
        const val ACTION_HOVER_MOVE = 7
        const val ACTION_SCROLL = 8
        const val ACTION_HOVER_ENTER = 9
        const val ACTION_HOVER_EXIT = 10
        const val ACTION_BUTTON_PRESS = 11
        const val ACTION_BUTTON_RELEASE = 12

        const val TOOL_TYPE_UNKNOWN = 0
        const val TOOL_TYPE_FINGER = 1
        const val TOOL_TYPE_STYLUS = 2
        const val TOOL_TYPE_MOUSE = 3
        const val TOOL_TYPE_ERASER = 4

        const val AXIS_X = 0
        const val AXIS_Y = 1
        const val AXIS_VSCROLL = 9
        const val AXIS_HSCROLL = 10
        const val AXIS_Z = 11
        const val AXIS_RZ = 14
        const val AXIS_HAT_X = 15
        const val AXIS_HAT_Y = 16
        const val AXIS_LTRIGGER = 17
        const val AXIS_RTRIGGER = 18
    }
}

/**
 * Android's InputDevice on the desktop: a keyboard, a mouse, a touch screen or a pad (from SDL) as the shell reads it. DELOS for
 * Linux's host adds each device when it appears ([add]) and removes it when it goes ([remove]); [getDevice] and [getDeviceIds]
 * read that list, and the listeners ([addListener]) hear every change, like Android's InputManager.
 */
class InputDevice(
    val id: Int,
    val name: String,
    val sources: Int,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val keyboardType: Int = KEYBOARD_TYPE_NONE,
    val isVirtual: Boolean = false,
    val isExternal: Boolean = true,
    /** The axes the device reports with the source of each (Android's motion ranges). */
    private val axes: Map<Int, Int> = emptyMap(),
    /** The key codes the device has ([ShellKeys]). */
    private val keys: Set<Int> = emptySet(),
) {
    /** One axis of the device; the shell only asks whether it is there. */
    class MotionRange(val axis: Int, val source: Int)

    fun supportsSource(source: Int): Boolean = sources and source == source

    fun getMotionRange(axis: Int, source: Int): MotionRange? =
        axes[axis]?.takeIf { it and source == source }?.let { MotionRange(axis, source) }

    fun hasKeys(vararg keyCodes: Int): BooleanArray = BooleanArray(keyCodes.size) { keyCodes[it] in keys }

    companion object {
        const val SOURCE_CLASS_BUTTON = 0x1
        const val SOURCE_CLASS_POINTER = 0x2
        const val SOURCE_CLASS_TRACKBALL = 0x4
        const val SOURCE_CLASS_POSITION = 0x8
        const val SOURCE_CLASS_JOYSTICK = 0x10
        const val SOURCE_UNKNOWN = 0
        const val SOURCE_KEYBOARD = 0x101
        const val SOURCE_DPAD = 0x201
        const val SOURCE_GAMEPAD = 0x401
        const val SOURCE_TOUCHSCREEN = 0x1002
        const val SOURCE_MOUSE = 0x2002
        const val SOURCE_STYLUS = 0x4002
        const val SOURCE_MOUSE_RELATIVE = 0x20004
        const val SOURCE_TOUCHPAD = 0x100008
        const val SOURCE_JOYSTICK = 0x1000010

        const val KEYBOARD_TYPE_NONE = 0
        const val KEYBOARD_TYPE_NON_ALPHABETIC = 1
        const val KEYBOARD_TYPE_ALPHABETIC = 2

        private val devices = LinkedHashMap<Int, InputDevice>()
        private val listeners = ArrayList<(Int) -> Unit>()

        @JvmStatic
        fun getDevice(id: Int): InputDevice? = synchronized(devices) { devices[id] }

        @JvmStatic
        fun getDeviceIds(): IntArray = synchronized(devices) { devices.keys.toIntArray() }

        /** The host: [device] appeared (or changed); the listeners hear it on the UI thread. */
        fun add(device: InputDevice) {
            synchronized(devices) { devices[device.id] = device }
            notifyChanged(device.id)
        }

        /** The host: the device [id] went away. */
        fun remove(id: Int) {
            if (synchronized(devices) { devices.remove(id) } != null) notifyChanged(id)
        }

        /**
         * [listener] hears the id of every device that appears, changes or goes, on the UI thread. A listener already registered is
         * not added again (Android's InputManager.registerInputDeviceListener): the shell registers it at every resume.
         */
        fun addListener(listener: (Int) -> Unit) { synchronized(listeners) { if (listener !in listeners) listeners += listener } }

        fun removeListener(listener: (Int) -> Unit) { synchronized(listeners) { listeners -= listener } }

        private fun notifyChanged(id: Int) {
            val all = synchronized(listeners) { listeners.toList() }
            Handler(Looper.getMainLooper()).post { all.forEach { it(id) } }
        }
    }
}

internal fun controllerBuiltIn(device: InputDevice): Boolean = !device.isExternal

internal fun aynHandheld(): Boolean = false
