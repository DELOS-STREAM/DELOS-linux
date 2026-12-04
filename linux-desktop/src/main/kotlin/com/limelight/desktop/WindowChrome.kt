// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.foundation.window.WindowDraggableArea
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import java.awt.Cursor
import java.awt.Frame

/**
 * DELOS's own window frame on Linux, the counterpart of the Mac window (DELOS-apple App/Shared/DELOSApp.swift): one
 * window, 1920 x 1080 by default, any shape down to 960 x 540 (the Stage adapts), no system title bar. The frame has
 * rounded corners and a thin line, and its own controls in the top-right corner: minimise, full screen and close.
 * The top strip moves the window; the edges and corners resize it. In full screen the corners and controls go away.
 */
object WindowChrome {
    const val MIN_WIDTH = 960
    const val MIN_HEIGHT = 540
    const val DEFAULT_WIDTH = 1920
    const val DEFAULT_HEIGHT = 1080
    val CORNER = 14.dp
    private val EDGE = 6.dp
    private val DRAG_STRIP = 34.dp

    /**
     * Steam's Big Picture / Gamepad UI and the Steam Deck's Game Mode (gamescope) always show DELOS full screen:
     * there is no desktop to put a window on. Steam marks those launches (SteamGamepadUI, SteamTenfoot) and gamescope
     * sessions have GAMESCOPE_WAYLAND_DISPLAY or XDG_CURRENT_DESKTOP=gamescope.
     */
    /** The Mac's first size, 1920 x 1080, kept inside the screen's usable area. */
    fun initialSize(): Pair<Int, Int> {
        val screen = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
        val w = screen?.width?.let { minOf(DEFAULT_WIDTH, it) } ?: DEFAULT_WIDTH
        val h = screen?.height?.let { minOf(DEFAULT_HEIGHT, it) } ?: DEFAULT_HEIGHT
        return maxOf(w, MIN_WIDTH) to maxOf(h, MIN_HEIGHT)
    }

    fun forcedFullscreen(env: Map<String, String> = System.getenv()): Boolean =
        env["SteamGamepadUI"] == "1" || env["SteamTenfoot"] == "1" ||
            !env["GAMESCOPE_WAYLAND_DISPLAY"].isNullOrBlank() || env["XDG_CURRENT_DESKTOP"].equals("gamescope", ignoreCase = true)

    @Composable
    fun FrameWindowScope.Frame(
        fullscreen: Boolean,
        canLeaveFullscreen: Boolean,
        onToggleFullscreen: () -> Unit,
        onClose: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val colors = remember { delosColors(Appearance(), null) }
        val shape = if (fullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(CORNER)
        Box(
            Modifier.fillMaxSize().clip(shape).background(colors.bg)
                .then(if (fullscreen) Modifier else Modifier.border(1.dp, colors.line, shape)),
        ) {
            content()
            if (!fullscreen) {
                WindowDraggableArea(Modifier.fillMaxWidth().height(DRAG_STRIP).align(Alignment.TopStart)) { Box(Modifier.fillMaxSize()) }
                ResizeEdges(window)
            }
            if (!fullscreen || canLeaveFullscreen) {
                Controls(
                    fullscreen, canLeaveFullscreen,
                    onMinimize = { window.extendedState = window.extendedState or Frame.ICONIFIED },
                    onToggleFullscreen = onToggleFullscreen, onClose = onClose,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 12.dp),
                )
            }
        }
    }

    @Composable
    private fun Controls(
        fullscreen: Boolean,
        canLeaveFullscreen: Boolean,
        onMinimize: () -> Unit,
        onToggleFullscreen: () -> Unit,
        onClose: () -> Unit,
        modifier: Modifier,
    ) {
        Row(modifier) {
            if (!fullscreen) ControlButton(null, "Minimize", onMinimize)
            if (canLeaveFullscreen) ControlButton(if (fullscreen) Symbols.FIT_SCREEN else Symbols.FULLSCREEN, "Full screen", onToggleFullscreen)
            ControlButton(Symbols.CLOSE, "Close", onClose, danger = true)
        }
    }

    @Composable
    private fun ControlButton(glyph: String?, label: String, onClick: () -> Unit, danger: Boolean = false) {
        val colors = remember { delosColors(Appearance(), null) }
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        val fill = when {
            hovered && danger -> Color(0xFFE5484D)
            hovered -> colors.text.copy(alpha = .16f)
            else -> colors.text.copy(alpha = .06f)
        }
        Box(
            Modifier.padding(start = 8.dp).size(28.dp).clip(CircleShape).background(fill)
                .hoverable(hover).clickable(interactionSource = hover, indication = null, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            val ink = if (hovered && danger) Color.White else colors.text2
            // Phosphor's minus is not in the bundled subset: the minimise line is drawn.
            if (glyph == null) Box(Modifier.size(width = 11.dp, height = 2.dp).clip(CircleShape).background(ink))
            else Symbol(glyph, 16.sp, ink)
        }
    }

    /** Undecorated windows have no system resize border: the edges and corners resize the window here. */
    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.ResizeEdges(window: java.awt.Window) {
        fun Modifier.resize(cursor: Int, dx: Int, dy: Int, dw: Int, dh: Int) = this
            .pointerHoverIcon(PointerIcon(Cursor(cursor)))
            .pointerInput(cursor) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val b = window.bounds
                    val w = (b.width + (dw * drag.x).toInt()).coerceAtLeast(MIN_WIDTH)
                    val h = (b.height + (dh * drag.y).toInt()).coerceAtLeast(MIN_HEIGHT)
                    val x = if (dx != 0) b.x + b.width - w else b.x
                    val y = if (dy != 0) b.y + b.height - h else b.y
                    window.setBounds(x, y, w, h)
                }
            }
        Box(Modifier.align(Alignment.CenterStart).width(EDGE).fillMaxHeight().resize(Cursor.W_RESIZE_CURSOR, 1, 0, -1, 0))
        Box(Modifier.align(Alignment.CenterEnd).width(EDGE).fillMaxHeight().resize(Cursor.E_RESIZE_CURSOR, 0, 0, 1, 0))
        Box(Modifier.align(Alignment.BottomCenter).height(EDGE).fillMaxWidth().resize(Cursor.S_RESIZE_CURSOR, 0, 0, 0, 1))
        Box(Modifier.align(Alignment.TopCenter).height(EDGE).fillMaxWidth().resize(Cursor.N_RESIZE_CURSOR, 0, 1, 0, -1))
        Box(Modifier.align(Alignment.BottomEnd).size(EDGE * 3).resize(Cursor.SE_RESIZE_CURSOR, 0, 0, 1, 1))
        Box(Modifier.align(Alignment.BottomStart).size(EDGE * 3).resize(Cursor.SW_RESIZE_CURSOR, 1, 0, -1, 1))
        Box(Modifier.align(Alignment.TopEnd).size(EDGE * 2).resize(Cursor.NE_RESIZE_CURSOR, 0, 1, 1, -1))
        Box(Modifier.align(Alignment.TopStart).size(EDGE * 3).resize(Cursor.NW_RESIZE_CURSOR, 1, 1, -1, -1))
    }
}
