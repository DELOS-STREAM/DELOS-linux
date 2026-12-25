package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys

/**
 * How fast a held direction steps (owner, 2026-12-24, on every device): the system repeats a held key every 50 ms, twenty covers a
 * second, faster than anybody reads them and than a TV's processor lays them out (docs/gui/PERFORMANCE.md, rule 25). A repeat that comes
 * sooner than [STEP_MS] after the last step is dropped, so a hold moves at one steady pace, still faster than pressing. A press of its
 * own is never dropped, nor a repeat that moves a slider: that one is a number, and its steps grow with the key's repeats.
 */
class HoldPace {
    private var lastStep = 0L

    /** Whether the shell leaves out this key event, which happened at [time] (ms). Main thread only, as it keeps [holding]. */
    fun drops(keyCode: Int, action: Int, repeatCount: Int, time: Long): Boolean {
        val horizontal = keyCode == ShellKeys.KEYCODE_DPAD_LEFT || keyCode == ShellKeys.KEYCODE_DPAD_RIGHT
        val vertical = keyCode == ShellKeys.KEYCODE_DPAD_UP || keyCode == ShellKeys.KEYCODE_DPAD_DOWN
        if (!horizontal && !vertical) return false
        EffectPace.shared.input(time)
        val repeats = action == KeyEvent.ACTION_DOWN && repeatCount > 0
        if (!repeats) ended = false
        holding = repeats && !ended
        if (action != KeyEvent.ACTION_DOWN || horizontal && sliders > 0) return false
        if (repeatCount > 0 && time - lastStep < STEP_MS) return true
        lastStep = time
        return false
    }

    companion object {
        /** The shortest time between two steps of a held direction. */
        const val STEP_MS = 150L

        /**
         * A direction is held and the focus runs: what follows the focus (Home's info block and game background) waits for the release
         * instead of being laid out at every step it passes.
         */
        var holding by mutableStateOf(false)
            private set

        /** The held direction has come to the end of its row: the button is still down, but nothing moves any more. */
        private var ended = false

        /** The run stops at the end of its row while the button stays down: what follows the focus catches up now, not at the release. */
        fun end() {
            ended = true
            holding = false
        }

        /** The hold is over without its key coming up here: the window lost the focus. */
        fun release() { holding = false }

        /** The focused sliders: a held Left or Right moves their value. */
        internal var sliders = 0
    }
}

/** While [active], a held Left or Right moves a slider's value and keeps the system's pace ([HoldPace]). */
@Composable
internal fun SliderHold(active: Boolean) {
    if (!active) return
    DisposableEffect(Unit) {
        HoldPace.sliders++
        onDispose { HoldPace.sliders-- }
    }
}
