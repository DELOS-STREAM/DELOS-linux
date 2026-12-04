// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.GyroSmoother

/**
 * The pads' gyroscope and accelerometer on their way to the PC (ControllerHandler's sensor listener): the gyroscope through the shared
 * [GyroSmoother] at the live "Gyro smoothing" strength, one filter per pad; a reading equal to the last one of its pad and sensor is
 * not sent again. Pad thread only (the smoother is not thread safe).
 */
internal class PadMotion(private val send: (instance: Int, type: Int, x: Float, y: Float, z: Float) -> Unit) {
    private val smoothers = HashMap<Int, GyroSmoother>()
    private val last = HashMap<Long, FloatArray>()
    private val smoothed = FloatArray(3)

    /** The native samples (six floats each: instance, type, x, y, z, time in ms) at the smoothing [strength] (0: off). */
    fun forward(samples: FloatArray, strength: Int) {
        var i = 0
        while (i + RECORD <= samples.size) {
            val instance = samples[i].toInt()
            val type = samples[i + 1].toInt()
            var x = samples[i + 2]
            var y = samples[i + 3]
            var z = samples[i + 4]
            val timeNs = samples[i + 5].toLong() * 1_000_000L
            i += RECORD
            if (type == GYRO) {
                val smoother = smoothers.getOrPut(instance) { GyroSmoother(strength) }
                if (strength != smoother.strength()) smoother.setStrength(strength)
                if (smoother.filter(timeNs, x, y, z, smoothed)) {
                    x = smoothed[0]; y = smoothed[1]; z = smoothed[2]
                }
            }
            val previous = last.getOrPut(instance.toLong() shl 8 or type.toLong()) { floatArrayOf(Float.NaN, Float.NaN, Float.NaN) }
            if (previous[0] == x && previous[1] == y && previous[2] == z) continue
            previous[0] = x; previous[1] = y; previous[2] = z
            send(instance, type, x, y, z)
        }
    }

    /** The pad [instance] went away: its filter and last reading go too. */
    fun forget(instance: Int) {
        smoothers.remove(instance)
        last.keys.removeAll { (it shr 8).toInt() == instance }
    }

    companion object {
        const val RECORD = 6
        /** MoonBridge.LI_MOTION_TYPE_GYRO. */
        const val GYRO = 2
    }
}
