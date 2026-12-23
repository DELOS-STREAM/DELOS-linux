// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadMotion
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PadMotionTest {
    private data class Sent(val instance: Int, val type: Int, val x: Float, val y: Float, val z: Float)

    private val sent = mutableListOf<Sent>()
    private val motion = PadMotion { instance, type, x, y, z -> sent += Sent(instance, type, x, y, z) }

    private fun sample(instance: Int, type: Int, x: Float, y: Float, z: Float, ms: Int) =
        floatArrayOf(instance.toFloat(), type.toFloat(), x, y, z, ms.toFloat())

    @Test fun withoutSmoothingTheReadingsGoAsTheyAreAndRepeatsAreDropped() {
        motion.forward(sample(3, ACCEL, 0f, 9.8f, 0f, 0) + sample(3, ACCEL, 0f, 9.8f, 0f, 5) + sample(3, GYRO, 10f, 0f, -5f, 5), 0)
        assertEquals(listOf(Sent(3, ACCEL, 0f, 9.8f, 0f), Sent(3, GYRO, 10f, 0f, -5f)), sent)
    }

    @Test fun smoothingDampsAGyroSpikeButNotTheAccelerometer() {
        var samples = FloatArray(0)
        for (ms in 0 until 100 step 5) samples += sample(1, GYRO, 0f, 0f, 0f, ms)
        samples += sample(1, GYRO, 100f, 0f, 0f, 100)
        samples += sample(1, ACCEL, 100f, 0f, 0f, 100)
        motion.forward(samples, 100)
        val spike = sent.last { it.type == GYRO }
        assertTrue(abs(spike.x) < 50f, "a strong filter takes most of a single spike away: ${spike.x}")
        assertEquals(100f, sent.last().x)
    }

    @Test fun eachPadHasItsOwnFilter() {
        motion.forward(sample(1, GYRO, 50f, 0f, 0f, 0) + sample(2, GYRO, -50f, 0f, 0f, 0), 50)
        assertEquals(listOf(50f, -50f), sent.map { it.x })
    }

    @Test fun anExplicitZeroGyroIsForwardedForStopAndHold() {
        motion.forward(sample(3, GYRO, 10f, 0f, -5f, 0) + sample(3, GYRO, 0f, 0f, 0f, 5), 1)
        assertEquals(listOf(Sent(3, GYRO, 10f, 0f, -5f), Sent(3, GYRO, 0f, 0f, 0f)), sent)
    }

    private companion object {
        const val ACCEL = 1
        const val GYRO = 2
    }
}
