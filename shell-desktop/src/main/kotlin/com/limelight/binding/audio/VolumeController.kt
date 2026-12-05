package com.limelight.binding.audio

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The volume scale of DELOS for Linux (Android: VolumeController.kt): the system's output volume as the same 0–15 steps
 * ([VolumeLevels]), changed by the volume keys ([key]) and followed whenever anything else changes it ([changed]).
 * DELOS for Linux's host connects the system's output ([attach]): PulseAudio's default sink, also PipeWire's.
 *
 * What Android does for a wired DualSense (software gain on DELOS's own sound, the controller's media index at the maximum, the
 * `delos_volume` references per output) has no counterpart here: Linux plays a DualSense's speaker as an output of its own,
 * so every route is the system's volume, as Android's path without a DualSense.
 */
class VolumeController internal constructor() {
    data class State(val level: Int, val route: VolumeRoute, val previousLevel: Float, val press: Long = 0)

    /** A reading of the system's output: its volume in percent (100 = full; PulseAudio may go above), muted, and where it plays. */
    data class Output(val percent: Int, val muted: Boolean, val route: VolumeRoute)

    /** What the host does to the system's output. */
    fun interface Control {
        /** Sets the output to [percent] of full and unmutes it; 0 mutes it and keeps its volume. Any thread. */
        fun set(percent: Int)
    }

    @Volatile private var control: Control? = null
    private var lastAudible = VolumeLevels.UNKNOWN_LEVEL
    private val mutable = MutableStateFlow(State(VolumeLevels.UNKNOWN_LEVEL, VolumeRoute.SPEAKER, VolumeLevels.UNKNOWN_LEVEL.toFloat()))
    val state = mutable.asStateFlow()

    /** The host's system output ([control]), or none ([control] null): without one the volume keys stay the desktop's. */
    fun attach(control: Control?) {
        this.control = control
    }

    /** A reading of the system's output (the host's, any thread): the dial shows it, also while it is on screen. */
    fun changed(output: Output) {
        mutable.update { it.copy(level = levelOf(output), route = output.route) }
    }

    /** Both edges are consumed. Repeat-down events are real volume steps; the mute key toggles once per press. UI thread. */
    fun key(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != ShellKeys.KEYCODE_VOLUME_UP && code != ShellKeys.KEYCODE_VOLUME_DOWN && code != ShellKeys.KEYCODE_VOLUME_MUTE) return false
        val control = control ?: return false
        if (event.action != KeyEvent.ACTION_DOWN || event.isCanceled) return true
        if (code == ShellKeys.KEYCODE_VOLUME_MUTE && event.repeatCount > 0) return true
        val old = mutable.value
        val level = when (code) {
            ShellKeys.KEYCODE_VOLUME_UP -> VolumeLevels.clamp(old.level + 1)
            ShellKeys.KEYCODE_VOLUME_DOWN -> VolumeLevels.clamp(old.level - 1)
            else -> if (old.level == 0) lastAudible else 0
        }
        if (old.level > 0) lastAudible = old.level
        // At the top step a volume above 100 % (PulseAudio's boost) is left as it is, not pulled down to 100 %
        if (level != old.level) control.set(VolumeLevels.toIndex(level, PERCENT))
        mutable.value = State(level, old.route, old.level.toFloat(), old.press + 1)
        return true
    }

    companion object {
        /** The system's volume range as VolumeLevels' index: percent of full. */
        const val PERCENT = 100

        private val instance = VolumeController()

        /** The one scale of the app, as Android's process-wide controller. */
        @JvmStatic fun get(): VolumeController = instance

        /** The step a reading shows: a muted output is 0, as Android's muted media stream reads index 0. */
        internal fun levelOf(output: Output): Int = if (output.muted) 0 else VolumeLevels.fromIndex(output.percent, PERCENT)
    }
}
