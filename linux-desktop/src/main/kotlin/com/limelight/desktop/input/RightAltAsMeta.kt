// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

/**
 * "Right Alt as Meta" (StreamKeyHandler, for a Mac PC): the right Alt (AltGr) key reaches the PC as the left Windows/Command key, and
 * while it is held every key carries the Meta modifier instead of Alt. [enabled] is read at each key (the setting).
 */
internal class RightAltAsMeta(private val enabled: () -> Boolean) {
    private var held = false

    /** The Windows virtual key [vk] going [down] with Moonlight's [modifiers]: the key and the modifiers the PC gets. */
    fun map(vk: Int, down: Boolean, modifiers: Int): Pair<Int, Int> {
        var key = vk
        if (vk == VK_RMENU && enabled()) {
            held = down
            key = VK_LWIN
        }
        if (!held) return key to modifiers
        return key to (modifiers and MODIFIER_ALT.inv() or MODIFIER_META)
    }

    /** What the PC holds was let go (the stream lost the focus, its menu opened): the right Alt's own release goes elsewhere. */
    fun release() {
        held = false
    }

    companion object {
        const val VK_RMENU = 0xA5
        const val VK_LWIN = 0x5B
        private const val MODIFIER_ALT = 0x04
        private const val MODIFIER_META = 0x08
    }
}
