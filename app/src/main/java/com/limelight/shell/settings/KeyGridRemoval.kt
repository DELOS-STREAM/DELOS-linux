package com.limelight.shell.settings

import com.limelight.shell.data.deletePreferences
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager

/**
 * Deletes what versions until 1.7 stored for the key grid, the special keys that lay over the stream (removed in 1.8.0; owner, 2026-12-30): its
 * settings in every place of [StoredSettings] and the layouts of its keys. The Full keyboard and Send keys took its place.
 */
object KeyGridRemoval {
    private val KEYS = listOf("checkbox_enable_keyboard", "keyboard_axi_list", "checkbox_enable_keyboard_square", "seekbar_key_grid_opacity", "checkbox_key_grid_free_stick")

    /** The preferences files of the five layouts, a profile's own with its prefix. */
    private val LAYOUTS = listOf("OSC_Keyboard", "OSC_Keyboard_2", "OSC_Keyboard_3", "OSC_Keyboard_4", "OSC_Keyboard_5")

    @JvmStatic
    fun run(context: Context) {
        StoredSettings.rewrite(context, ::changes)
        val owners = listOf("") + StoredSettings.profileIds(PreferenceManager.getDefaultSharedPreferences(context)).map { "ui_layout_${it}_" }
        for (owner in owners) for (layout in LAYOUTS) deletePreferences(context, owner + layout)
    }

    /** The [stored] keys to delete, each with null. */
    internal fun changes(stored: Map<String, *>): Map<String, Any?> =
        StoredSettings.scopes(stored, KEYS).flatMap { scope -> KEYS.map { scope + it } }.filter { it in stored }.associateWith { null }
}
