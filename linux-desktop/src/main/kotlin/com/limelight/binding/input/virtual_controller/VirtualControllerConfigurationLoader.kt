// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import com.limelight.nvstream.input.ControllerPacket
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.SharedPreferencesEditor
import com.limelight.shell.settings.ProfileLayouts
import com.limelight.shell.ui.Symbols
import org.json.JSONException
import org.json.JSONObject

/**
 * The on-screen controls' default layout and the profile's saved changes over it (Android:
 * binding/input/virtual_controller/VirtualControllerConfigurationLoader.java, the same elements, labels, flags and slots from
 * [OscDefaultLayout]; the saved layout in the same profile storage and format, [OscLayoutStore]).
 */
object VirtualControllerConfigurationLoader {
    const val OSC_PREFERENCE = "OSC"

    private fun createDigitalPad(controller: VirtualController): DigitalPad = DigitalPad(controller).apply {
        addDigitalPadListener { direction ->
            val inputContext = controller.getControllerInputContext()
            fun flag(bit: Int, on: Boolean) {
                inputContext.inputMap = if (on) inputContext.inputMap or bit else inputContext.inputMap and bit.inv()
            }
            flag(ControllerPacket.LEFT_FLAG, direction and DigitalPad.DIGITAL_PAD_DIRECTION_LEFT != 0)
            flag(ControllerPacket.RIGHT_FLAG, direction and DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT != 0)
            flag(ControllerPacket.UP_FLAG, direction and DigitalPad.DIGITAL_PAD_DIRECTION_UP != 0)
            flag(ControllerPacket.DOWN_FLAG, direction and DigitalPad.DIGITAL_PAD_DIRECTION_DOWN != 0)
            controller.sendControllerInputContext(10, 0x22)
        }
    }

    private fun createDigitalButton(elementId: Int, keyShort: Int, keyLong: Int, layer: Int, text: String,
                                    controller: VirtualController): DigitalButton =
        DigitalButton(controller, elementId, layer).apply {
            setText(text)
            addDigitalButtonListener(object : DigitalButton.DigitalButtonListener {
                override fun onClick() {
                    controller.getControllerInputContext().inputMap = controller.getControllerInputContext().inputMap or keyShort
                    controller.sendControllerInputContext()
                }

                override fun onLongClick() {
                    controller.getControllerInputContext().inputMap = controller.getControllerInputContext().inputMap or keyLong
                    controller.sendControllerInputContext()
                }

                override fun onRelease() {
                    val inputContext = controller.getControllerInputContext()
                    inputContext.inputMap = inputContext.inputMap and keyShort.inv() and keyLong.inv()
                    controller.sendControllerInputContext()
                }
            })
        }

    /**
     * The default layout on a screen of [width] × [height] pixels, for the settings [config] (Android: the launch's settings with the
     * stream's live opacity, layoutPreferences). The positions come from [OscDefaultLayout] (docs/GUI.md, "Screen shapes").
     */
    fun createDefaultLayout(controller: VirtualController, @Suppress("UNUSED_PARAMETER") context: Context, width: Int, height: Int,
                            config: PreferenceConfiguration) {
        val panel = OscGeometry.Panel(width, height)
        // A PlayStation stream (owner, 2026-11-24): the DualSense's own glyphs and names, ✕ always the south button, Create as the
        // pad's share button, the PS button always there and a touchpad fingers move on
        val ps = controller.isPlayStation()
        val flip = config.flipFaceButtons && !ps
        val guide = config.showGuideButton || ps
        val slots = OscDefaultLayout.compute(panel, config.onlyL3R3, guide)
        fun add(elementId: Int, element: VirtualControllerElement) {
            val slot = slots.getValue(elementId)
            controller.addElement(element, slot.left, slot.top, slot.width, slot.height)
        }
        val e = VirtualControllerElement
        if (!config.onlyL3R3) {
            add(e.EID_DPAD, createDigitalPad(controller))
            add(e.EID_A, createDigitalButton(e.EID_A, if (!flip) ControllerPacket.A_FLAG else ControllerPacket.B_FLAG, 0, 1,
                if (ps) Symbols.FACE_CROSS else if (!flip) "A" else "B", controller))
            add(e.EID_B, createDigitalButton(e.EID_B, if (flip) ControllerPacket.A_FLAG else ControllerPacket.B_FLAG, 0, 1,
                if (ps) Symbols.FACE_CIRCLE else if (flip) "A" else "B", controller))
            add(e.EID_X, createDigitalButton(e.EID_X, if (!flip) ControllerPacket.X_FLAG else ControllerPacket.Y_FLAG, 0, 1,
                if (ps) Symbols.FACE_SQUARE else if (!flip) "X" else "Y", controller))
            add(e.EID_Y, createDigitalButton(e.EID_Y, if (flip) ControllerPacket.X_FLAG else ControllerPacket.Y_FLAG, 0, 1,
                if (ps) Symbols.FACE_TRIANGLE else if (flip) "X" else "Y", controller))
            add(e.EID_LT, LeftTrigger(controller, 1).apply { setText(if (ps) "L2" else "LT") })
            add(e.EID_RT, RightTrigger(controller, 1).apply { setText(if (ps) "R2" else "RT") })
            add(e.EID_LB, createDigitalButton(e.EID_LB, ControllerPacket.LB_FLAG, 0, 1, if (ps) "L1" else "LB", controller))
            add(e.EID_RB, createDigitalButton(e.EID_RB, ControllerPacket.RB_FLAG, 0, 1, if (ps) "R1" else "RB", controller))
            if (config.enableNewAnalogStick) {
                add(e.EID_LS, AnalogStickFree.left(controller, config.enableNewAnalogStickOpacity))
                add(e.EID_RS, AnalogStickFree.right(controller, config.enableNewAnalogStickOpacity))
            } else {
                add(e.EID_LS, AnalogStick.left(controller))
                add(e.EID_RS, AnalogStick.right(controller))
            }
            add(e.EID_BACK, createDigitalButton(e.EID_BACK, if (ps) ControllerPacket.MISC_FLAG else ControllerPacket.BACK_FLAG, 0, 2,
                if (ps) Symbols.PAD_DUALSENSE_CREATE else "BACK", controller))
            add(e.EID_START, createDigitalButton(e.EID_START, ControllerPacket.PLAY_FLAG, 0, 3,
                if (ps) Symbols.PAD_DUALSENSE_OPTIONS else "START", controller))
            add(e.EID_LSB, createDigitalButton(e.EID_LSB, ControllerPacket.LS_CLK_FLAG, 0, 1, "L3", controller))
            add(e.EID_RSB, createDigitalButton(e.EID_RSB, ControllerPacket.RS_CLK_FLAG, 0, 1, "R3", controller))
            add(e.EID_TOUCHPAD, if (ps) OscTouchpad(controller)
                else createDigitalButton(e.EID_TOUCHPAD, ControllerPacket.TOUCHPAD_FLAG, 0, 1, "TRACKPAD", controller))
        } else {
            add(e.EID_LSB, createDigitalButton(e.EID_LSB, ControllerPacket.LS_CLK_FLAG, 0, 1, "L3", controller))
            add(e.EID_RSB, createDigitalButton(e.EID_RSB, ControllerPacket.RS_CLK_FLAG, 0, 1, "R3", controller))
        }
        if (guide) {
            add(e.EID_GDB, createDigitalButton(e.EID_GDB, ControllerPacket.SPECIAL_BUTTON_FLAG, 0, 1,
                if (ps) Symbols.PAD_DUALSENSE_PS else "GUIDE", controller))
        }
        controller.setOpacity(config.oscOpacity)
    }

    /**
     * Leaving the layout editor: the controls the user changed are stored against their anchor in layout units ([OscLayoutStore],
     * [OscPlacement]); one that is on and where the default layout puts it is not stored, it follows the default. Controls that are not
     * on screen now (settings that hide them) keep what was stored for them.
     */
    fun saveProfile(controller: VirtualController, context: Context) {
        val pref = ProfileLayouts.preferences(context, OSC_PREFERENCE)
        val panel = OscGeometry.Panel(controller.panelWidth, controller.panelHeight)
        val placements = OscLayoutStore.read(pref, OscLayoutStore.GLOBAL)
        for (element in controller.getElements()) {
            if (element.isDefaultPlacement()) placements.remove(element.elementId)
            else placements[element.elementId] = OscPlacement.fromRect(element.elementId, element.rect(), element.enabled, panel)
        }
        val editor = pref.edit()
        OscLayoutStore.write(editor, OscLayoutStore.GLOBAL, placements)
        editor.apply()
    }

    /** The stored changes over the default layout, on the panel the controls are laid out on. */
    fun loadFromPreferences(controller: VirtualController, context: Context) {
        val pref = ProfileLayouts.preferences(context, OSC_PREFERENCE)
        val panel = OscGeometry.Panel(controller.panelWidth, controller.panelHeight)
        val placements = OscLayoutStore.read(pref, OscLayoutStore.GLOBAL)
        for (element in controller.getElements()) {
            placements[element.elementId]?.let { element.place(it.toRect(panel), it.enabled) }
        }
    }
}

/**
 * The stored on-screen control layouts of a profile (Android: binding/input/virtual_controller/OscLayoutStore.java, the same keys and
 * JSON, version 2): one document per layout under `layout.<id>`, holding only the controls the user changed. DELOS for Linux never
 * stored Android's version 1 layouts, so it has no migration of them.
 */
object OscLayoutStore {
    const val VERSION = 2
    const val GLOBAL = "global"
    private const val KEY_PREFIX = "layout."

    private fun key(layoutId: String) = KEY_PREFIX + layoutId

    /** The changed controls of layout [layoutId], by element id; empty when there are none (or the document is unreadable). */
    fun read(pref: SharedPreferences, layoutId: String): MutableMap<Int, OscPlacement> {
        val placements = LinkedHashMap<Int, OscPlacement>()
        val json = pref.getString(key(layoutId), null) ?: return placements
        try {
            val document = JSONObject(json)
            if (document.optInt("version") != VERSION) return placements
            val elements = document.getJSONObject("elements")
            for (id in elements.keys()) {
                val e = elements.getJSONObject(id)
                placements[id.toInt()] = OscPlacement(
                    OscPlacement.AnchorX.valueOf(e.getString("anchorX")), OscPlacement.AnchorY.valueOf(e.getString("anchorY")),
                    e.getDouble("x").toFloat(), e.getDouble("y").toFloat(), e.getDouble("width").toFloat(), e.getDouble("height").toFloat(),
                    e.getBoolean("enabled"))
            }
        } catch (e: JSONException) {
            placements.clear()
        } catch (e: IllegalArgumentException) {
            // Unreadable: the default layout
            placements.clear()
        }
        return placements
    }

    /** Stores [placements] as layout [layoutId]; none removes the layout. */
    fun write(editor: SharedPreferencesEditor, layoutId: String, placements: Map<Int, OscPlacement>) {
        if (placements.isEmpty()) {
            editor.remove(key(layoutId))
            return
        }
        val elements = JSONObject()
        for ((id, p) in placements) {
            elements.put(id.toString(), JSONObject()
                .put("enabled", p.enabled)
                .put("anchorX", p.anchorX.name)
                .put("anchorY", p.anchorY.name)
                .put("x", p.x.toDouble())
                .put("y", p.y.toDouble())
                .put("width", p.width.toDouble())
                .put("height", p.height.toDouble()))
        }
        editor.putString(key(layoutId), JSONObject()
            .put("version", VERSION)
            .put("id", layoutId)
            .put("elements", elements)
            .toString())
    }
}
