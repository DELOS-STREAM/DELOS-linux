package com.limelight.shell

/**
 * One step per pull of a trigger, whether its pad sends it as an axis, as a key or as both. A pull begins with the key's press or with the
 * axis past [PRESSED] and is over, and counts, once the key is up and the axis is back under [RELEASED]; like every button of the shell it
 * acts when it is let go.
 */
internal class TriggerPulls {
    private class Pull(var key: Boolean = false, var axis: Boolean = false, var begun: Boolean = false)

    private val pulls = HashMap<Long, Pull>()

    /** The [trigger]'s key of the pad [device] went [down] or up; true when that ends a pull. */
    fun key(device: Int, trigger: Int, down: Boolean): Boolean = pull(device, trigger).run {
        key = down
        // An up alone is a whole press (an event the shell makes itself)
        begun = true
        ended()
    }

    /** The [trigger]'s axis of the pad [device] is at [value]; true when that ends a pull. */
    fun axis(device: Int, trigger: Int, value: Float): Boolean = pull(device, trigger).run {
        if (value >= PRESSED) { axis = true; begun = true } else if (value <= RELEASED) axis = false
        ended()
    }

    private fun Pull.ended(): Boolean = (begun && !key && !axis).also { if (it) begun = false }

    private fun pull(device: Int, trigger: Int) = pulls.getOrPut(device.toLong() shl 32 or trigger.toLong()) { Pull() }

    companion object {
        const val PRESSED = .5f
        const val RELEASED = .25f
    }
}
