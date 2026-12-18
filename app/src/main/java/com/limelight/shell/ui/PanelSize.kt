package com.limelight.shell.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * The physical size of a dp on the window's panel, for the stage's physical sizing ([StagePlanner], [StageSizing.mmPerDp]). Only a panel
 * held in the hands counts ([MIN_INCHES]–[MAX_INCHES] across: a handheld, a phone, a tablet); a TV or a monitor is looked at from further
 * away and keeps the stage of dp alone. A size that is not believable (a panel that reports no or a wrong size) counts as unknown.
 * The platforms read the facts ([panelMmPerDp]: Android's real dpi, Linux's EDID); this is the shared check.
 */
object PanelSize {
    /** The smallest and largest panel, inches across, that is held in the hands (a 13 in tablet measures up to 13.1 in). */
    const val MIN_INCHES = 2.5f
    const val MAX_INCHES = 13.5f

    /** How far the horizontal and vertical dpi may differ (square pixels; a larger gap is a wrong report). */
    private const val AXIS_TOLERANCE = 0.2f

    /** How far the real ppi may be from the density the system reports (a vendor rounds it; a factor of 2 is a wrong report). */
    private const val MIN_RATIO = 0.5f
    private const val MAX_RATIO = 2f

    private const val MM_PER_INCH = 25.4f

    /**
     * Millimetres per dp from the panel's pixels ([widthPx] × [heightPx]), its real dots per inch on each axis ([xdpi], [ydpi]) and the
     * [density] (px per dp) the window is drawn at, as Android reports them; null when the panel is no handheld's or the facts disagree.
     */
    fun fromDpi(widthPx: Int, heightPx: Int, xdpi: Float, ydpi: Float, density: Float): Float? {
        if (widthPx <= 0 || heightPx <= 0 || xdpi <= 0f || ydpi <= 0f || density <= 0f) return null
        if (abs(xdpi - ydpi) > AXIS_TOLERANCE * max(xdpi, ydpi)) return null
        val inches = hypot(widthPx / xdpi, heightPx / ydpi)
        if (inches !in MIN_INCHES..MAX_INCHES) return null
        val ppi = (xdpi + ydpi) / 2f
        if (ppi / (density * 160f) !in MIN_RATIO..MAX_RATIO) return null
        return MM_PER_INCH * density / ppi
    }

    /**
     * Millimetres per dp from the panel's pixels and its picture size in millimetres ([widthMm] × [heightMm], as an EDID tells them) at
     * [density] px per dp; null when the panel is no handheld's or tells no size. The diagonals keep it right for a rotated panel.
     */
    fun fromSize(widthPx: Int, heightPx: Int, widthMm: Float, heightMm: Float, density: Float): Float? {
        if (widthPx <= 0 || heightPx <= 0 || widthMm <= 0f || heightMm <= 0f || density <= 0f) return null
        val mm = hypot(widthMm, heightMm)
        if (mm / MM_PER_INCH !in MIN_INCHES..MAX_INCHES) return null
        // A desktop session's scale is set by hand, not from the panel, so it is no check of the size here
        return mm / hypot(widthPx.toFloat(), heightPx.toFloat()) * density
    }
}
