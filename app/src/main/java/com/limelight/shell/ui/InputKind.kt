package com.limelight.shell.ui


/** The kind of input the player used last: what the hints are drawn for (`InputKind` of DELOS for Apple). */
enum class InputKind {
    CONTROLLER, KEYBOARD, POINTER, TOUCH;

    companion object {
        /**
         * The kind the hints are drawn for. [last]: the kind of the last input (null: none yet); [lastOther]: the kind of the last input that
         * was not a controller's (what comes back when the controller goes away); [hasController]: a gamepad is connected; [fallback]: the
         * device's default (touch with a touchscreen, else the controller). The last input wins, except that a controller that is gone
         * cannot be the answer.
         */
        fun resolve(last: InputKind?, lastOther: InputKind?, hasController: Boolean, fallback: InputKind): InputKind = when (last) {
            CONTROLLER, null -> if (hasController) CONTROLLER else lastOther ?: fallback
            else -> last
        }
    }
}

/**
 * What the input kind is made of: the last deliberate input and whether a gamepad is connected. Only a deliberate input changes the last
 * one ([used]: a touch begins, a pad button is pressed, the stick passes [StickPress.PRESS], a key is pressed, the mouse moves or
 * clicks). A controller connecting or disconnecting is no input ([controllersChanged]): the system reports those on its own (a pad that
 * wakes up), and a touch followed by one of them must still be a touch.
 */
class InputKindState {
    /** The kind of the last deliberate input; null: none yet. */
    var last: InputKind? = null
        private set

    /** The kind of the last deliberate input that was not a controller's. */
    var lastOther: InputKind? = null
        private set

    /** A gamepad is connected. */
    var hasController = false
        private set

    /** The player used [input] on purpose. */
    fun used(input: InputKind) {
        last = input
        if (input != InputKind.CONTROLLER) lastOther = input
    }

    /** The gamepads that are connected changed. */
    fun controllersChanged(hasGamepad: Boolean) {
        hasController = hasGamepad
    }

    fun kind(fallback: InputKind): InputKind = InputKind.resolve(last, lastOther, hasController, fallback)
}

/**
 * A stick or hat pushed on purpose: past [PRESS] of its travel (half, the threshold at which Android turns a stick into d-pad keys), then
 * held until it is back inside [RELEASE]. Wobbling above the release point is the same push, so stick noise is no input.
 */
class StickPress {
    private var held = false

    /** [magnitude]: the largest axis of the stick (or hat), 0..1. True once for each push. */
    fun update(magnitude: Float): Boolean {
        if (held) {
            if (magnitude <= RELEASE) held = false
            return false
        }
        if (magnitude < PRESS) return false
        held = true
        return true
    }

    companion object {
        const val PRESS = .5f
        const val RELEASE = .3f
    }
}

/** [isTvDevice] for the current window, once per composition: what gates the TV optimisations (docs/gui/PERFORMANCE.md). */
@androidx.compose.runtime.Composable
fun rememberTv(): Boolean {
    val context = com.limelight.shell.platform.LocalContext.current
    return androidx.compose.runtime.remember(context) { isTvDevice(context) }
}

/** The game background's blur in effect: the setting, or [TV_HERO_BLUR] on a TV, which has no setting for it. */
@androidx.compose.runtime.Composable
fun heroBlur(setting: Int): Int {
    val context = com.limelight.shell.platform.LocalContext.current
    return if (androidx.compose.runtime.remember(context) { isTvDevice(context) }) TV_HERO_BLUR else setting
}
