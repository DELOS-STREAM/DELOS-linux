package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import java.io.File
import kotlin.math.hypot

/**
 * DELOS for Linux on a TV: Steam's Big Picture mode (SteamTenfoot) on a TV-sized screen, the desktop's counterpart of an Android TV,
 * turns on the TV look and TV defaults as Android's leanback check does. Big Picture on a handheld's or a monitor's screen is no TV.
 */
@Suppress("UNUSED_PARAMETER")
fun isTvDevice(context: Context): Boolean = DesktopTv.on

internal object DesktopTv {
    /** Read once: the session and its screen do not change while DELOS runs. */
    val on: Boolean by lazy { tvLook(System.getenv(), screenDiagonalInches(File("/sys/class/drm"))) }

    /** The smallest screen, in inches across, that counts as a TV. */
    const val TV_INCHES = 32.0

    fun tvLook(env: Map<String, String>, diagonalInches: Double?): Boolean =
        env["SteamTenfoot"] == "1" && diagonalInches != null && diagonalInches >= TV_INCHES

    /**
     * The largest connected screen's size across in inches, from its EDID under [drm] (Linux: /sys/class/drm/card*-<output>/edid,
     * bytes 21 and 22: the picture's width and height in cm); null where no screen tells its size.
     */
    fun screenDiagonalInches(drm: File): Double? =
        drm.listFiles { file -> CONNECTOR.matches(file.name) }.orEmpty().mapNotNull { output ->
            val connected = runCatching { File(output, "status").readText().trim() == "connected" }.getOrDefault(false)
            if (!connected) return@mapNotNull null
            val edid = runCatching { File(output, "edid").readBytes() }.getOrNull()?.takeIf { it.size > 22 } ?: return@mapNotNull null
            val width = edid[21].toInt() and 0xFF
            val height = edid[22].toInt() and 0xFF
            if (width == 0 || height == 0) null else hypot(width.toDouble(), height.toDouble()) / CM_PER_INCH
        }.maxOrNull()

    private val CONNECTOR = Regex("card\\d+-.+")
    private const val CM_PER_INCH = 2.54
}
