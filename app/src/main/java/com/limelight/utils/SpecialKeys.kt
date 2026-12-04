package com.limelight.utils

import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.settings.ProfileLayouts

/**
 * The key combinations the stream menu sends (Send keys): the default ones unless Settings cleared them, then the active user
 * profile's own shortcuts (Settings → Import shortcuts). Each is a name and the Windows virtual-key codes pressed together. The
 * Android stream (GameMenu) and DELOS for Linux's stream offer exactly this list.
 */
object SpecialKeys {
    /** The preferences of the imported shortcuts (per user profile, ProfileLayouts) and their key. */
    const val PREF_NAME = "specialPrefs"
    const val KEY_NAME = "special_key"

    class Combination(val label: String, val keys: ShortArray)

    /** The list for [context]'s stream; a shortcut file that does not parse keeps what was read before it and says so in a toast. */
    @JvmStatic
    fun combinations(context: Context): List<Combination> {
        val options = ArrayList<Combination>()
        if (!PreferenceConfiguration.readPreferences(context).disableDefaultExtraKeys) {
            for ((label, keys) in DEFAULTS) options += Combination(context.getString(label), keys)
        }
        val value = ProfileLayouts.preferences(context, PREF_NAME).getString(KEY_NAME, "")
        if (!value.isNullOrEmpty()) {
            try {
                imported(value, options)
            } catch (e: Exception) {
                e.printStackTrace()
                DelosToast.show(context, context.getString(R.string.wrong_import_format), DelosToast.SHORT, ToastKind.WARNING)
            }
        }
        return options
    }

    /** Adds the shortcuts of the imported file [value] to [options] in its order; throws at the first one it cannot read. */
    internal fun imported(value: String, options: MutableList<Combination>) {
        val data = KeyConfigHelper.parseShortcutFile(value)?.data ?: return
        for (shortcut in data) {
            val keys = ShortArray(shortcut.keys.size) { i ->
                val code = shortcut.keys[i]
                when {
                    code.startsWith("0x") -> code.substring(2).toInt(16) // literal hex value
                    code.startsWith("VK_") -> KeyMapper::class.java.getDeclaredField(code).getInt(null) // symbolic constant in KeyMapper
                    else -> throw IllegalArgumentException("Unknown key code: $code")
                }.toShort()
            }
            options += Combination(shortcut.name, keys)
        }
    }

    // Windows virtual-key codes (KeyboardTranslator's VK_*)
    private const val VK_TAB: Short = 9
    private const val VK_RETURN: Short = 13
    private const val VK_ESCAPE: Short = 27
    private const val VK_LEFT: Short = 37
    private const val VK_B: Short = 66
    private const val VK_D: Short = 68
    private const val VK_G: Short = 71
    private const val VK_V: Short = 86
    private const val VK_LWIN: Short = 91
    private const val VK_F1: Short = 112
    private const val VK_F4: Short = 115
    private const val VK_F11: Short = 122
    private const val VK_F12: Short = 123
    private const val VK_LSHIFT: Short = 160
    private const val VK_LCONTROL: Short = 162
    private const val VK_LMENU: Short = 164

    private val DEFAULTS: List<Pair<Int, ShortArray>> = listOf(
        R.string.game_menu_send_keys_esc to shortArrayOf(VK_ESCAPE),
        R.string.game_menu_send_keys_f11 to shortArrayOf(VK_F11),
        R.string.game_menu_send_keys_alt_f4 to shortArrayOf(VK_LMENU, VK_F4),
        R.string.game_menu_send_keys_alt_enter to shortArrayOf(VK_LMENU, VK_RETURN),
        R.string.game_menu_send_keys_ctrl_v to shortArrayOf(VK_LCONTROL, VK_V),
        R.string.game_menu_send_keys_win to shortArrayOf(VK_LWIN),
        R.string.game_menu_send_keys_win_d to shortArrayOf(VK_LWIN, VK_D),
        R.string.game_menu_send_keys_win_g to shortArrayOf(VK_LWIN, VK_G),
        R.string.game_menu_send_keys_ctrl_alt_tab to shortArrayOf(VK_LCONTROL, VK_LMENU, VK_TAB),
        R.string.game_menu_send_keys_shift_tab to shortArrayOf(VK_LSHIFT, VK_TAB),
        R.string.game_menu_send_keys_win_shift_left to shortArrayOf(VK_LWIN, VK_LSHIFT, VK_LEFT),
        R.string.game_menu_send_keys_ctrl_alt_shift_f1 to shortArrayOf(VK_LCONTROL, VK_LMENU, VK_LSHIFT, VK_F1),
        R.string.game_menu_send_keys_ctrl_alt_shift_f12 to shortArrayOf(VK_LCONTROL, VK_LMENU, VK_LSHIFT, VK_F12),
        R.string.game_menu_send_keys_alt_b to shortArrayOf(VK_LWIN, VK_LMENU, VK_B),
    )
}
