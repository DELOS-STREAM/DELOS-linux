// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.utils.DelosToast

/**
 * The on-screen controls of a stream (Android: binding/input/virtual_controller/VirtualController.java), for DELOS for Linux's touch
 * screens (the Steam Deck's): the same elements, default layout, saved layout, layout editor and input, drawn and touched in the
 * stream window's Compose overlay ([com.limelight.desktop.streaming.VirtualControllerOverlay]) instead of Android views. The overlay
 * lays them out on its size ([layOut], Android's refreshLayout on the frame's size). The input goes to [sink] as Android's goes to
 * ControllerHandler.reportOscState and reportOscTouch. UI thread.
 */
class VirtualController(private val sink: Sink?, private val context: Context, private val playStation: Boolean = false,
                        private val config: () -> PreferenceConfiguration) {
    /** Android: ControllerHandler's reportOscState and reportOscTouch. */
    interface Sink {
        fun reportOscState(buttonFlags: Int, leftStickX: Int, leftStickY: Int, rightStickX: Int, rightStickY: Int, leftTrigger: Int,
                           rightTrigger: Int)
        fun reportOscTouch(eventType: Int, pointerId: Int, x: Float, y: Float)
    }

    class ControllerInputContext {
        var inputMap = 0
        /** 0 to 255 (Android's byte 0x00 to 0xFF). */
        var leftTrigger = 0
        var rightTrigger = 0
        var rightStickX = 0
        var rightStickY = 0
        var leftStickX = 0
        var leftStickY = 0
    }

    enum class ControllerMode { Active, MoveButtons, ResizeButtons, DisableEnableButtons }

    private val handler = Handler(Looper.getMainLooper())

    /** The size the controls are laid out on (the overlay's); a saved layout is stored against it. */
    var panelWidth = 0
        private set
    var panelHeight = 0
        private set

    private val delayedRetransmitRunnable = Runnable { sendControllerInputContextInternal() }

    private var currentMode by mutableStateOf(ControllerMode.Active)
    private val inputContext = ControllerInputContext()

    /** The elements in the order they were added: a later one is drawn and touched on top of an earlier one. */
    val elements = mutableStateListOf<VirtualControllerElement>()

    /** Android's buttonConfigure: the gear that steps through the layout editor's modes. */
    val configureButton = ConfigureButton()

    /** Whether the user wants the overlay visible (unaffected by temporary hides). */
    var shown by mutableStateOf(false)
        private set

    /** The profile's main color for pressed controls and its contrasting color (OscStyle.refresh). */
    val style = OscStyle.refresh(context)

    fun getHandler(): Handler = handler

    fun isPlayStation(): Boolean = playStation

    /** A finger on the on-screen touchpad ([OscTouchpad]), sent as the controller's touchpad contact. */
    fun sendTouchpad(eventType: Int, pointerId: Int, x: Float, y: Float) {
        sink?.reportOscTouch(eventType, pointerId, x, y)
    }

    fun hide() {
        elements.forEach { it.visible = false }
        configureButton.visible = false
        shown = false
        // Player 1's on-screen state lets go of what it held (Android keeps sending nothing more once the views are gone)
        sendControllerInputContextInternal()
    }

    fun show() {
        showEnabledElements()
        configureButton.visible = true
        shown = true
        sendControllerInputContextInternal()
    }

    fun switchShowHide(): Int = if (shown) {
        hide()
        0
    } else {
        show()
        1
    }

    fun showElements() {
        elements.forEach { it.visible = true }
    }

    fun showEnabledElements() {
        elements.forEach { it.visible = it.enabled }
    }

    private fun removeElements() {
        elements.clear()
    }

    fun setOpacity(opacity: Int) {
        elements.forEach { it.setOpacity(opacity) }
    }

    fun addElement(element: VirtualControllerElement, x: Int, y: Int, width: Int, height: Int) {
        element.left = x
        element.top = y
        element.width = width
        element.height = height
        elements += element
    }

    fun getElements(): List<VirtualControllerElement> = elements

    /**
     * Lays the controls out on the overlay of [width] × [height] pixels: the default layout, then the profile's saved changes over it
     * (Android: refreshLayout, layOut). Nothing happens for the size they are already laid out on.
     */
    fun layOut(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || (width == panelWidth && height == panelHeight)) return
        removeElements()
        panelWidth = width
        panelHeight = height
        val buttonSize = (height * 0.06f).toInt()
        configureButton.place(15, 15, buttonSize)
        VirtualControllerConfigurationLoader.createDefaultLayout(this, context, width, height, config())
        VirtualControllerConfigurationLoader.loadFromPreferences(this, context)
        // Rebuilding adds the elements visible; keep the state the user chose
        if (shown) showEnabledElements() else elements.forEach { it.visible = false }
    }

    fun getControllerMode(): ControllerMode = currentMode

    fun getControllerInputContext(): ControllerInputContext = inputContext

    private fun sendControllerInputContextInternal() {
        val c = inputContext
        if (shown) sink?.reportOscState(c.inputMap, c.leftStickX, c.leftStickY, c.rightStickX, c.rightStickY, c.leftTrigger, c.rightTrigger)
        else sink?.reportOscState(0, 0, 0, 0, 0, 0, 0)
    }

    /**
     * Sends the controls' state. Android also vibrates the device here (the keyboard vibration setting); a desktop has no vibrator,
     * so [vibrationDuration] and [vibrationAmplitude] only keep Android's calls.
     */
    @Suppress("UNUSED_PARAMETER")
    fun sendControllerInputContext(vibrationDuration: Long = 0, vibrationAmplitude: Int = 0) {
        // Cancel retransmissions of prior gamepad inputs
        handler.removeCallbacks(delayedRetransmitRunnable)
        sendControllerInputContextInternal()
        // HACK: GFE sometimes discards gamepad packets when they are received very shortly after another. This can be critical if an
        // axis zeroing packet is lost and causes an analog stick to get stuck. To avoid this, we retransmit the gamepad state a few
        // times unless another input event happens before then.
        handler.postDelayed(delayedRetransmitRunnable, 25)
        handler.postDelayed(delayedRetransmitRunnable, 50)
        handler.postDelayed(delayedRetransmitRunnable, 75)
    }

    /** The stream ends: nothing pending (retransmissions, long clicks, a touchpad click's release) is sent any more. */
    fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * The gear (Android's buttonConfigure, R.drawable.ic_settings at a quarter opacity, 15 px from the corner, 6 % of the height): each
     * tap steps the layout editor on (turn buttons on or off, move, resize) and back to playing, which saves the layout.
     */
    inner class ConfigureButton {
        var left = 0
            private set
        var top = 0
            private set
        var size = 0
            private set
        var visible by mutableStateOf(false)

        fun place(left: Int, top: Int, size: Int) {
            this.left = left
            this.top = top
            this.size = size
        }

        fun onClick() {
            val message = when (currentMode) {
                ControllerMode.Active -> {
                    currentMode = ControllerMode.DisableEnableButtons
                    showElements()
                    context.getString(R.string.configuration_mode_disable_enable_buttons)
                }
                ControllerMode.DisableEnableButtons -> {
                    currentMode = ControllerMode.MoveButtons
                    showEnabledElements()
                    context.getString(R.string.configuration_mode_move_buttons)
                }
                ControllerMode.MoveButtons -> {
                    currentMode = ControllerMode.ResizeButtons
                    context.getString(R.string.configuration_mode_resize_buttons)
                }
                else -> {
                    currentMode = ControllerMode.Active
                    VirtualControllerConfigurationLoader.saveProfile(this@VirtualController, context)
                    context.getString(R.string.configuration_mode_exiting)
                }
            }
            DelosToast.show(context, message, DelosToast.SHORT)
            elements.forEach { it.invalidate() }
        }
    }
}
