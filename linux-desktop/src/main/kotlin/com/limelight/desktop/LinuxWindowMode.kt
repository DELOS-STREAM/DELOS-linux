// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.ui.awt.ComposeWindow
import java.awt.Frame
import java.awt.Toolkit
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.Timer

internal interface WindowModePeer {
    fun requestFullscreen(enabled: Boolean)
}

/** Compositor observations never overwrite the user's preference. */
internal class WindowModeController(private val peer: WindowModePeer, initialFullscreen: Boolean) {
    private var fullscreen = initialFullscreen

    fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
        onWindowShown()
    }

    /** Reissued even when the preference did not change: the compositor may have withdrawn fullscreen while the window was away. */
    fun onWindowShown() = peer.requestFullscreen(fullscreen)
}

/** The bundled JDK uses XWayland on KDE Wayland. Let KWin own fullscreen geometry. */
class LinuxWindowMode(private val window: ComposeWindow, initialFullscreen: Boolean) : AutoCloseable {
    private var requestedFullscreen = initialFullscreen
    private var attempts = 0
    private val retry = Timer(50) { applyWhenMapped() }
    private val usesX11 = Toolkit.getDefaultToolkit().javaClass.name == "sun.awt.X11.XToolkit"
    private val controller = WindowModeController(object : WindowModePeer {
        override fun requestFullscreen(enabled: Boolean) {
            requestedFullscreen = enabled
            attempts = 0
            retry.restart()
            applyWhenMapped()
        }
    }, initialFullscreen)
    private val componentListener = object : ComponentAdapter() {
        override fun componentShown(event: ComponentEvent) = controller.onWindowShown()
    }
    private val windowListener = object : WindowAdapter() {
        override fun windowDeiconified(event: WindowEvent) = controller.onWindowShown()
        // Activation can happen long after AWT's show event (a hidden desktop or display sleep).
        override fun windowActivated(event: WindowEvent) = controller.onWindowShown()
    }

    init {
        window.addComponentListener(componentListener)
        window.addWindowListener(windowListener)
        controller.onWindowShown()
    }

    fun setFullscreen(enabled: Boolean) = controller.setFullscreen(enabled)

    /** The window's bounds before it filled the screen, to go back to. */
    private var windowedBounds: java.awt.Rectangle? = null

    /**
     * Without an X11 window manager to ask (macOS, a Wayland-native toolkit), full screen is the undecorated window covering its
     * screen: AWT's own full-screen placement left this transparent window at its old size inside a black full-screen space, so the
     * shell did not fill the screen.
     */
    private fun fillScreen(enabled: Boolean) {
        if (enabled) {
            val screen = window.graphicsConfiguration.bounds
            if (window.bounds == screen) return
            if (windowedBounds == null) windowedBounds = window.bounds
            window.bounds = screen
        } else {
            windowedBounds?.let { window.bounds = it }
            windowedBounds = null
        }
    }

    private fun applyWhenMapped() {
        if (window.isShowing && window.extendedState and Frame.ICONIFIED == 0) {
            val sent = runCatching {
                if (usesX11) X11Fullscreen.request(window, requestedFullscreen) else {
                    fillScreen(requestedFullscreen)
                    true
                }
            }.onFailure {
                retry.stop()
                System.err.println("[DELOS window] fullscreen request failed: ${it.message}")
            }.getOrNull() ?: return
            if (sent) {
                retry.stop()
                System.err.println("[DELOS window] requested ${if (requestedFullscreen) "fullscreen" else "windowed"} via ${if (usesX11) "EWMH" else "AWT"}")
                return
            }
        }
        if (++attempts >= 40) {
            retry.stop()
            System.err.println("[DELOS window] window did not map for fullscreen request within 2 seconds")
        }
    }

    override fun close() {
        retry.stop()
        window.removeComponentListener(componentListener)
        window.removeWindowListener(windowListener)
    }
}

/** Whether this window is minimised: nothing of it is drawn then. */
internal val java.awt.Window.isMinimised: Boolean get() = (this as? java.awt.Frame)?.let { it.extendedState and java.awt.Frame.ICONIFIED != 0 } == true

/** Whether the player has this window in front: it has the focus, in Game Mode gamescope's (Steam's menu takes that, not AWT's). */
internal val java.awt.Window.isInFront: Boolean
    get() = !isMinimised && if (com.limelight.desktop.nativeapi.NativeHdrPresentation.gamescope) com.limelight.desktop.input.GamescopeFocus.focused else isFocused
