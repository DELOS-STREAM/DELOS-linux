// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.WindowControls
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.focus.focusProperties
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
        env["SteamGamepadUI"] == "1" || env["SteamTenfoot"] == "1" || gamescope(env)

    /** A gamescope session (the Steam Deck's Game Mode): no desktop at all, unlike Big Picture on one. */
    internal fun gamescope(env: Map<String, String>): Boolean =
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
        // Android shows no pointer: over the window it shows only while the mouse or a trackpad is the input, over every element
        val pointerShown = pointerShown(com.limelight.shell.ui.ControllerGlyphs.kind)
        Box(
            Modifier.fillMaxSize()
                .pointerHoverIcon(if (pointerShown) PointerIcon.Default else hiddenPointer, overrideDescendants = !pointerShown)
                .clip(shape).background(colors.bg)
                .then(if (fullscreen) Modifier else Modifier.border(1.dp, colors.line, shape)),
        ) {
            val actions = actions(fullscreen, canLeaveFullscreen, onToggleFullscreen, onClose)
            val layout = remember { buttonLayout() }
            // Without buttons to show (always full screen: gamescope, Big Picture) the status bar keeps Android's margins
            // The status bar draws the drag area under its own elements (WindowControls.dragArea): its empty parts move the window
            // while the back button, the navigation, the window buttons and what a screen places on the bar's line (the start screen's
            // PC | PlayStation switch, StatusBarEdges.onBar) keep every click (inventory G-01)
            val dragArea: (@Composable (Modifier) -> Unit)? = if (fullscreen) null else { m -> WindowDraggableArea(m) { Box(Modifier.fillMaxSize()) } }
            val controls = if (!fullscreen || canLeaveFullscreen) {
                com.limelight.shell.ui.WindowControls(layout.atStart, dragArea) { StatusBarButtons(actions) }
            } else null
            androidx.compose.runtime.CompositionLocalProvider(com.limelight.shell.ui.LocalWindowControls provides controls) { content() }
            if (!fullscreen) {
                // A screen without a status bar (the welcome film, the tutorial, the benchmark, the media viewer) keeps the top strip
                if (inStatusBar.intValue == 0) {
                    WindowDraggableArea(Modifier.fillMaxWidth().height(DRAG_STRIP).align(Alignment.TopStart)) { Box(Modifier.fillMaxSize()) }
                }
                ResizeEdges(window)
            }
            // In the status bar (LocalWindowControls) where the screen has one; in the corner on screens without it (the welcome film)
            if ((!fullscreen || canLeaveFullscreen) && inStatusBar.intValue == 0) {
                Row(Modifier.align(if (layout.atStart) Alignment.TopStart else Alignment.TopEnd).padding(top = 14.dp, start = 16.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Buttons(actions, colors, 40.dp, 20.sp)
                }
            }
            // gamescope draws no pointer for the window: the Steam Deck trackpads' pointer is drawn here, above everything
            com.limelight.desktop.input.TrackpadCursor.Overlay()
        }
    }

    /** Whether the mouse pointer shows over the window for input kind [kind]: only the mouse's (a controller, a touch or the keyboard hide it). */
    fun pointerShown(kind: com.limelight.shell.ui.InputKind): Boolean = kind == com.limelight.shell.ui.InputKind.POINTER

    /** A blank pointer: the pointer hidden over the window. */
    private val hiddenPointer by lazy {
        PointerIcon(java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
            java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "DELOS hidden pointer")) // l10n-ignore
    }

    /** How many status bars show the window's buttons now (the overlay in the corner shows when none does). */
    internal val inStatusBar = mutableIntStateOf(0)

    class Actions(val fullscreen: Boolean, val canLeaveFullscreen: Boolean, val minimize: () -> Unit, val toggleFullscreen: () -> Unit, val close: () -> Unit)

    private fun FrameWindowScope.actions(fullscreen: Boolean, canLeaveFullscreen: Boolean, onToggleFullscreen: () -> Unit, onClose: () -> Unit) =
        Actions(fullscreen, canLeaveFullscreen, { window.extendedState = window.extendedState or Frame.ICONIFIED }, onToggleFullscreen, onClose)

    /**
     * The window's buttons for the shell's status bar (LocalWindowControls): the shared size ([WindowControls.BUTTON]) and the back
     * button's glass, its arrow's share of the button for the icon. The bar's own gaps separate them from the clock or the back button.
     */
    @Composable
    fun StatusBarButtons(actions: Actions) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            inStatusBar.intValue++
            onDispose { inStatusBar.intValue-- }
        }
        val colors = com.limelight.shell.ui.LocalDelosColors.current
        val bar = com.limelight.shell.ui.StatusBarLayout
        Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
            Buttons(actions, colors, WindowControls.BUTTON.px, (bar.BACK_ARROW * WindowControls.BUTTON / bar.BACK_SIZE).tpx)
        }
    }

    /** Minimise, full screen / window, close: round glass buttons with Phosphor icons, in the system's order ([buttonLayout]). */
    @Composable
    private fun Buttons(actions: Actions, colors: com.limelight.shell.ui.DelosColors, size: Dp, icon: TextUnit) {
        val layout = remember { buttonLayout() }
        for (button in layout.order) when (button) {
            Button.MINIMIZE -> RoundButton(Symbols.WINDOW_MINIMIZE, "Minimize", colors, size, icon, onClick = actions.minimize)
            Button.FULLSCREEN -> if (actions.canLeaveFullscreen) RoundButton(if (actions.fullscreen) Symbols.FIT_SCREEN else Symbols.FULLSCREEN,
                "Full screen", colors, size, icon, onClick = actions.toggleFullscreen)
            Button.CLOSE -> RoundButton(Symbols.CLOSE, "Close", colors, size, icon, danger = true, onClick = actions.close)
        }
    }

    enum class Button { MINIMIZE, FULLSCREEN, CLOSE }

    /** Where the system puts window buttons and in which order: DELOS's own buttons follow it. */
    data class ButtonLayout(val atStart: Boolean, val order: List<Button>)

    private val RIGHT = ButtonLayout(false, listOf(Button.MINIMIZE, Button.FULLSCREEN, Button.CLOSE))

    private val layoutOnce by lazy { readButtonLayout(System.getenv(), System.getProperty("os.name").orEmpty()) }

    fun buttonLayout(): ButtonLayout = layoutOnce

    /**
     * macOS: on the left, close first (the traffic lights). KDE Plasma: kwinrc's ButtonsOnLeft / ButtonsOnRight (X close,
     * I minimise, A maximise). GNOME and the desktops that follow it: org.gnome.desktop.wm.preferences button-layout
     * ("close,minimize,maximize:" is on the left). Else, and when a value cannot be read: on the right.
     */
    internal fun readButtonLayout(env: Map<String, String>, os: String, kwinrc: String? = null, gnomeLayout: String? = null): ButtonLayout {
        if (os.startsWith("Mac")) return ButtonLayout(true, listOf(Button.CLOSE, Button.MINIMIZE, Button.FULLSCREEN))
        val desktop = env["XDG_CURRENT_DESKTOP"].orEmpty().uppercase()
        if ("KDE" in desktop) {
            val text = kwinrc ?: runCatching {
                java.io.File(env["XDG_CONFIG_HOME"] ?: (System.getProperty("user.home") + "/.config"), "kwinrc").readText()
            }.getOrNull()
            val section = text?.substringAfter("[org.kde.kdecoration2]", "")?.substringBefore("\n[").orEmpty()
            fun value(key: String) = Regex("(?m)^$key=(.*)$").find(section)?.groupValues?.get(1)?.trim()
            val left = value("ButtonsOnLeft") ?: "MS"
            val right = value("ButtonsOnRight") ?: "HIAX"
            fun kde(letters: String) = letters.mapNotNull { when (it) { 'X' -> Button.CLOSE; 'I' -> Button.MINIMIZE; 'A' -> Button.FULLSCREEN; else -> null } }
            return if (kde(left).isNotEmpty() && kde(right).isEmpty()) complete(ButtonLayout(true, kde(left))) else complete(ButtonLayout(false, kde(right)))
        }
        if ("XFCE" in desktop) {
            // xfwm4's letters: H hide (minimise), M maximise, C close, | the title
            val value = gnomeLayout ?: command("xfconf-query", "-c", "xfwm4", "-p", "/general/button_layout")
            if (value != null && '|' in value) {
                fun xfce(part: String) = part.mapNotNull { when (it) { 'C' -> Button.CLOSE; 'H' -> Button.MINIMIZE; 'M' -> Button.FULLSCREEN; else -> null } }
                val (left, right) = value.trim().split('|', limit = 2)
                return if (xfce(left).isNotEmpty() && xfce(right).isEmpty()) complete(ButtonLayout(true, xfce(left))) else complete(ButtonLayout(false, xfce(right)))
            }
            return RIGHT
        }
        // GNOME and the desktops built on it keep it as "close,minimize,maximize:" (left) or ":minimize,maximize,close" (right)
        val (schema, key) = when {
            "CINNAMON" in desktop -> "org.cinnamon.desktop.wm.preferences" to "button-layout"
            "MATE" in desktop -> "org.mate.Marco.general" to "button-layout"
            else -> "org.gnome.desktop.wm.preferences" to "button-layout"
        }
        val gnome = gnomeLayout ?: command("gsettings", "get", schema, key)
        if (gnome != null && ':' in gnome) {
            fun parse(part: String) = part.split(',').mapNotNull { when (it.trim().trim('\'')) { "close" -> Button.CLOSE; "minimize" -> Button.MINIMIZE; "maximize" -> Button.FULLSCREEN; else -> null } }
            val (left, right) = gnome.trim().trim('\'').split(':', limit = 2)
            return if (parse(left).isNotEmpty() && parse(right).isEmpty()) complete(ButtonLayout(true, parse(left))) else complete(ButtonLayout(false, parse(right)))
        }
        return RIGHT
    }

    private fun command(vararg args: String): String? = runCatching {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { process.destroyForcibly(); return null }
        process.inputStream.bufferedReader().readText().takeIf { process.exitValue() == 0 }
    }.getOrNull()

    /** Every button shows, in the system's order; a button the system leaves out goes next to its neighbours (close stays at the outer edge). */
    private fun complete(layout: ButtonLayout): ButtonLayout {
        if (layout.order.isEmpty()) return RIGHT
        val missing = Button.entries.filter { it !in layout.order }
        val order = if (layout.atStart) {
            val close = layout.order.indexOf(Button.CLOSE)
            if (close == 0) listOf(Button.CLOSE) + layout.order.drop(1) + missing else missing + layout.order
        } else {
            val close = layout.order.indexOf(Button.CLOSE)
            if (close == layout.order.lastIndex) missing + layout.order else layout.order + missing
        }
        return ButtonLayout(layout.atStart, order)
    }

    @Composable
    internal fun RoundButton(glyph: String, label: String, colors: com.limelight.shell.ui.DelosColors, size: Dp, icon: TextUnit,
                            danger: Boolean = false, onClick: () -> Unit) {
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        val fill = when {
            hovered && danger -> Color(0xFFE5484D)
            hovered -> colors.text.copy(alpha = .18f)
            else -> colors.surface.copy(alpha = .72f)
        }
        Box(
            // For the pointer only, as the status bar's back button: a controller never lands on them (they draw no focus ring; Up from the
            // start screen's circles went to one and the focus seemed lost)
            Modifier.size(size).clip(CircleShape).background(fill).border(1.dp, colors.line, CircleShape)
                .focusProperties { canFocus = false }
                .hoverable(hover).clickable(interactionSource = hover, indication = null, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            // Centred at sub-pixel precision: Alignment.Center rounds the odd leftover of a glyph box to whole pixels, which put the
            // icon half a pixel right of the circle's centre at scale 1 (the Steam Deck)
            androidx.compose.ui.layout.Layout({ Symbol(glyph, icon, if (hovered && danger) Color.White else colors.text) }, Modifier.fillMaxSize()) { items, constraints ->
                val glyphBox = items.first().measure(androidx.compose.ui.unit.Constraints())
                layout(constraints.maxWidth, constraints.maxHeight) {
                    glyphBox.placeWithLayer(0, 0) {
                        translationX = (constraints.maxWidth - glyphBox.width) / 2f
                        translationY = (constraints.maxHeight - glyphBox.height) / 2f
                    }
                }
            }
        }
    }

    /** Undecorated windows have no system resize border: the edges and corners resize the window here, down to [minWidth] × [minHeight]. */
    @Composable
    internal fun androidx.compose.foundation.layout.BoxScope.ResizeEdges(window: java.awt.Window, minWidth: Int = MIN_WIDTH, minHeight: Int = MIN_HEIGHT) {
        fun Modifier.resize(cursor: Int, dx: Int, dy: Int, dw: Int, dh: Int) = this
            .pointerHoverIcon(PointerIcon(Cursor(cursor)))
            .pointerInput(cursor) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val b = window.bounds
                    val w = (b.width + (dw * drag.x).toInt()).coerceAtLeast(minWidth)
                    val h = (b.height + (dh * drag.y).toInt()).coerceAtLeast(minHeight)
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
