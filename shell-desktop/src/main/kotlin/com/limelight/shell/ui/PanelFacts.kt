package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import java.io.File

/**
 * Millimetres per dp on the screen at [density] px per dp ([PanelSize.fromSize]): DELOS for Linux reads the size from the screen's EDID
 * ([DesktopPanel]); null on a TV, with more than one screen connected, or where the screen tells no believable size.
 */
fun panelMmPerDp(density: Float): Float? = if (DesktopTv.on) null else DesktopPanel.panel?.let {
    PanelSize.fromSize(it.widthPx, it.heightPx, it.widthMm, it.heightMm, density)
}

/** [panelMmPerDp] at the composition's density. */
@Composable
fun rememberPanelMmPerDp(): Float? {
    val density = LocalDensity.current.density
    return remember(density) { panelMmPerDp(density) }
}

internal object DesktopPanel {
    /** The one connected screen's preferred mode and picture size: pixels and millimetres. */
    class Panel(val widthPx: Int, val heightPx: Int, val widthMm: Float, val heightMm: Float)

    /** Read once: the screens do not change while DELOS runs. */
    val panel: Panel? by lazy { read(File("/sys/class/drm")) }

    /**
     * The only connected screen under [drm] (Linux: /sys/class/drm/card*-<output>/edid); null with none or several (a handheld docked to a
     * monitor: which one the window is on is not known) or where the EDID tells no size.
     */
    fun read(drm: File): Panel? {
        val edids = drm.listFiles { file -> CONNECTOR.matches(file.name) }.orEmpty().filter { output ->
            runCatching { File(output, "status").readText().trim() == "connected" }.getOrDefault(false)
        }.map { runCatching { File(it, "edid").readBytes() }.getOrNull() }
        return edids.singleOrNull()?.let(::parse)
    }

    /**
     * The first detailed timing descriptor of an [edid] (bytes 54–71): its active pixels and its picture size in millimetres, the
     * preferred mode's; null when it has none.
     */
    fun parse(edid: ByteArray): Panel? {
        if (edid.size < 72) return null
        fun b(i: Int) = edid[i].toInt() and 0xFF
        // A pixel clock of 0 marks a display descriptor, not a timing
        if (b(54) == 0 && b(55) == 0) return null
        val widthPx = b(56) or (b(58) and 0xF0 shl 4)
        val heightPx = b(59) or (b(61) and 0xF0 shl 4)
        val widthMm = b(66) or (b(68) and 0xF0 shl 4)
        val heightMm = b(67) or (b(68) and 0x0F shl 8)
        if (widthPx == 0 || heightPx == 0 || widthMm == 0 || heightMm == 0) return null
        return Panel(widthPx, heightPx, widthMm.toFloat(), heightMm.toFloat())
    }

    private val CONNECTOR = Regex("card\\d+-.+")
}
