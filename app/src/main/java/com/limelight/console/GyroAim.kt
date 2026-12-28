package com.limelight.console

import com.limelight.ps.PsPrefs
import com.limelight.shell.platform.SharedPreferences
import kotlin.math.hypot

/**
 * Gyro aiming (F5, owner 2026-11-23): the device's turn added to the right stick, always or while the left trigger is held, for any game.
 * A console's connection gives it the pad's own stick ([pad]) and the turns ([turn]) and sends [x] and [y]. Stick units, down positive.
 * The values are the console's own ([PsPrefs.GYRO_AIM] and its axes in [settings]); the stream menu changes them live.
 */
internal class GyroAim(private val settings: SharedPreferences) {
    @Volatile private var baseX: Short = 0
    @Volatile private var baseY: Short = 0
    @Volatile private var held = false
    @Volatile private var aimX = 0f
    @Volatile private var aimY = 0f

    /** "off", "aim" (while the left trigger is held) or "always". */
    @Volatile var mode = settings.getString(PsPrefs.GYRO_AIM, "off") ?: "off"
        private set

    // Stick units per deg/s past the game's dead zone at 100 %: full deflection at 40 deg/s (owner, 2026-11-23: 120 deg/s was too slow)
    @Volatile private var horizontal = 1f
    @Volatile private var vertical = 1f

    init {
        val (h, v) = PsPrefs.gyroAim(settings)
        horizontal = h / 100f
        vertical = v / 100f
    }

    val on: Boolean get() = mode != "off"
    val aiming: Boolean get() = mode == "always" || (mode == "aim" && held)
    val x: Short get() = aimed(baseX, aimX)
    val y: Short get() = aimed(baseY, aimY)

    private fun aimed(base: Short, offset: Float) = (base + (if (aiming) offset else 0f)).coerceIn(-32768f, 32767f).toInt().toShort()

    /** Changes the mode at once and stores it; false for one there is not. */
    fun change(mode: String): Boolean {
        if (mode != "off" && mode != "aim" && mode != "always") return false
        this.mode = mode
        settings.edit().putString(PsPrefs.GYRO_AIM, mode).apply()
        return true
    }

    /** The sensitivity in use (percent), [sideways] or up and down. */
    fun sensitivity(sideways: Boolean): Int = Math.round((if (sideways) horizontal else vertical) * 100f)

    /** Changes one axis' sensitivity at once and stores it. */
    fun setSensitivity(sideways: Boolean, percent: Int) {
        val value = percent.coerceIn(PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX)
        if (sideways) horizontal = value / 100f else vertical = value / 100f
        PsPrefs.setGyroAim(settings, sideways, value)
    }

    /** The pad's own right stick, and its left trigger (0..255), which aims once it is past a quarter. */
    fun pad(x: Short, y: Short, leftTrigger: Int) {
        baseX = x
        baseY = y
        held = leftTrigger > TRIGGER
    }

    /**
     * The device turns, in deg/s, on the axes the controller handler sends a handheld's sensor: [x] is up tilt, [z] is negative turning left
     * (yaw about the device's own vertical axis), [y] is positive rolling left; turning and rolling both aim sideways. Below 1.5 deg/s (sensor
     * noise) nothing moves; past it the stick starts at the games' usual dead zone, so a slow turn already aims.
     */
    fun turn(x: Float, y: Float, z: Float) {
        val turn = z - y
        val tilt = -x
        if (hypot(turn, tilt) < NOISE) { aimX = 0f; aimY = 0f; return }
        // Each axis by its own sensitivity (the vertical default is higher: tilting up and down is a smaller wrist movement than turning,
        // and sideways also takes the roll; owner, 2026-11-23)
        val vx = turn * horizontal
        val vy = tilt * vertical
        val speed = hypot(vx, vy).coerceAtLeast(1e-3f)
        val stick = (DEAD_ZONE + (speed - NOISE).coerceAtLeast(0f) * SCALE).coerceAtMost(32767f)
        aimX = vx / speed * stick
        aimY = vy / speed * stick
    }

    companion object {
        private const val TRIGGER = 64
        private const val NOISE = 1.5f
        private const val DEAD_ZONE = 6000f
        private const val SCALE = 32767f / 40f

        /** How often the motion sensor is asked to report. */
        const val RATE_HZ: Short = 200
    }
}
