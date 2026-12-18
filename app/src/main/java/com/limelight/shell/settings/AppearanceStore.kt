package com.limelight.shell.settings

import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import androidx.annotation.StringRes
import com.limelight.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BackgroundKind(@StringRes val labelRes: Int) {
    AURORA(R.string.settings_option_background_aurora),
    TIDE(R.string.settings_option_background_tide),
    SILK(R.string.settings_option_background_silk),
    CONTOUR(R.string.settings_option_background_contour),
    // Shaders, Android 13 and later (Aurora below)
    NEBULA(R.string.settings_option_background_nebula),
    PLASMA(R.string.settings_option_background_plasma),
    LAVA(R.string.settings_option_background_lava),
    CAUSTICS(R.string.settings_option_background_caustics),
    BOKEH(R.string.settings_option_background_bokeh),
    ORBIT(R.string.settings_option_background_orbit),
    STILL(R.string.settings_option_background_still);

    fun label(res: ShellText): String = res.getString(labelRes)
}

/**
 * Color palettes used while Material You is off (with it on, the system's wallpaper colors are used):
 * the background's hue ([base]) and saturation ([baseSat]: the background is dark and muted, never the main
 * color) and the three colors, main ([accent]: buttons, focus, selection), secondary ([accent2]: rings,
 * pulses, gradients) and accent ([accent3]: small highlights and a third light in the animated backgrounds).
 * [soft] palettes use pastel accents (lower saturation, lighter) instead of the vivid ones. Names that no
 * longer exist fall back to Delos when read from storage.
 */
enum class Palette(
    @StringRes val labelRes: Int,
    val base: Float,
    val baseSat: Float,
    val accent: Float,
    val accent2: Float,
    val accent3: Float,
    val soft: Boolean = false,
) {
    DELOS(R.string.settings_option_palette_delos, 222f, 38f, 40f, 190f, 335f),
    EMBER(R.string.settings_option_palette_ember, 195f, 28f, 12f, 40f, 330f),
    ROSE(R.string.settings_option_palette_rose, 285f, 30f, 345f, 15f, 205f),
    ORCHID(R.string.settings_option_palette_orchid, 258f, 36f, 305f, 270f, 48f),
    DUSK(R.string.settings_option_palette_dusk, 232f, 12f, 268f, 205f, 330f, soft = true),
    IRIS(R.string.settings_option_palette_iris, 25f, 22f, 232f, 190f, 40f),
    GRAPHITE(R.string.settings_option_palette_graphite, 220f, 7f, 205f, 175f, 45f, soft = true),
    MINT(R.string.settings_option_palette_mint, 190f, 22f, 150f, 190f, 330f, soft = true);

    fun label(res: ShellText): String = res.getString(labelRes)
}

/**
 * Settings → Appearance → Edge blur (owner, 2026-12-15): how strongly a scrolling edge's content blurs as it fades out
 * ([com.limelight.shell.ui.EdgeDissolve]). [sigma] is the blur at the fade's outer end in stage px (Gaussian σ); [OFF] draws the
 * plain fade. The row shows the words only, never the numbers (owner).
 */
enum class EdgeBlur(@StringRes val labelRes: Int, val sigma: Float) {
    OFF(R.string.settings_option_edge_blur_off, 0f),
    SOFT(R.string.settings_option_edge_blur_soft, 8f),
    STRONG(R.string.settings_option_edge_blur_strong, 16f);

    fun label(res: ShellText): String = res.getString(labelRes)
}

/** How the status bar shows the time. */
enum class ClockFormat(@StringRes val labelRes: Int) {
    SYSTEM(R.string.settings_option_clock_system), H12(R.string.settings_option_clock_12), H24(R.string.settings_option_clock_24);

    fun label(res: ShellText): String = res.getString(labelRes)
}

/**
 * Settings → Appearance of the native UI (docs/GUI.md). The defaults are the first-run look the owner chose on 2026-11-16: Delos palette,
 * dark theme, Contour background, game colors and game backgrounds on (blur 5, opacity 80 %), interface scale 100 %.
 */
data class Appearance(
    val dark: Boolean = true,
    /** The system's wallpaper colors; off, [palette] applies. */
    val materialYou: Boolean = false,
    val palette: Palette = Palette.DELOS,
    val clock: ClockFormat = ClockFormat.SYSTEM,
    /** The animated background takes on the main color of the focused game's background image (palettes only). */
    val matchGameColors: Boolean = true,
    val background: BackgroundKind = BackgroundKind.CONTOUR,
    val heroBackground: Boolean = true,
    /** Game background blur in stage pixels (0–40). */
    val heroBlur: Int = 5,
    /** Game background opacity in percent. */
    val heroOpacity: Int = 80,
    /** Interface size in percent ([InterfaceSize]): 100 is Automatic, 80–120 a smaller or larger interface. */
    val interfaceSize: Int = InterfaceSize.AUTOMATIC,
    val reducedMotion: Boolean = false,
    /** The blur of scrolling edges (Soft for a new profile; owner, 2026-12-15). */
    val edgeBlur: EdgeBlur = EdgeBlur.SOFT,
    val sounds: Boolean = true,
    val haptics: Boolean = true,
) {
    /** The stage's size factor of [interfaceSize] ([com.limelight.shell.ui.StageSizing.size]). */
    val stageSize: Float get() = InterfaceSize.factor(interfaceSize)
}

/**
 * Stores [Appearance] under `ui_*` keys in the current profile's [settings] (ProfileStore.settings), so
 * every profile has its own and the classic UI and the stream are not affected.
 */
class AppearanceStore(private val settings: () -> SharedPreferences) {
    private val prefs: SharedPreferences get() = settings()
    private val state = MutableStateFlow(read())

    val appearance: StateFlow<Appearance> = state.asStateFlow()

    /** Reads the settings again (after switching profiles). */
    fun reload() {
        state.value = read()
    }

    fun update(transform: (Appearance) -> Appearance) {
        val next = transform(state.value)
        if (next != state.value) {
            write(next)
            state.value = next
        }
    }

    private fun read(): Appearance {
        val defaults = Appearance()
        return Appearance(
            dark = prefs.getBoolean(KEY_DARK, defaults.dark),
            materialYou = prefs.getBoolean(KEY_MATERIAL_YOU, defaults.materialYou),
            palette = enumOr(prefs.getString(KEY_PALETTE, null), defaults.palette),
            clock = enumOr(prefs.getString(KEY_CLOCK, null), defaults.clock),
            matchGameColors = prefs.getBoolean(KEY_MATCH_GAME, defaults.matchGameColors),
            background = enumOr(prefs.getString(KEY_BACKGROUND, null), defaults.background),
            heroBackground = prefs.getBoolean(KEY_HERO, defaults.heroBackground),
            heroBlur = prefs.getInt(KEY_HERO_BLUR, defaults.heroBlur).coerceIn(0, 40),
            heroOpacity = prefs.getInt(KEY_HERO_OPACITY, defaults.heroOpacity).coerceIn(0, 100),
            interfaceSize = InterfaceSize.read(if (prefs.contains(KEY_INTERFACE_SIZE)) prefs.getInt(KEY_INTERFACE_SIZE, defaults.interfaceSize) else null),
            reducedMotion = prefs.getBoolean(KEY_REDUCED_MOTION, defaults.reducedMotion),
            edgeBlur = enumOr(prefs.getString(KEY_EDGE_BLUR, null), defaults.edgeBlur),
            sounds = prefs.getBoolean(KEY_SOUNDS, defaults.sounds),
            haptics = prefs.getBoolean(KEY_HAPTICS, defaults.haptics),
        )
    }

    private fun write(a: Appearance) {
        prefs.edit()
            .putBoolean(KEY_DARK, a.dark)
            .putBoolean(KEY_MATERIAL_YOU, a.materialYou)
            .putString(KEY_PALETTE, a.palette.name)
            .putString(KEY_CLOCK, a.clock.name)
            .putBoolean(KEY_MATCH_GAME, a.matchGameColors)
            .putString(KEY_BACKGROUND, a.background.name)
            .putBoolean(KEY_HERO, a.heroBackground)
            .putInt(KEY_HERO_BLUR, a.heroBlur)
            .putInt(KEY_HERO_OPACITY, a.heroOpacity)
            .putInt(KEY_INTERFACE_SIZE, a.interfaceSize)
            .remove(KEY_UI_SCALE)
            .putBoolean(KEY_REDUCED_MOTION, a.reducedMotion)
            .putString(KEY_EDGE_BLUR, a.edgeBlur.name)
            .putBoolean(KEY_SOUNDS, a.sounds)
            .putBoolean(KEY_HAPTICS, a.haptics)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    companion object {
        /**
         * The lighter look a profile starts with on an Android TV (TV hardware is usually slower than a handheld): the still
         * background and reduced motion, written into the new profile's [prefs]. A value already stored there (a look chosen
         * before the profile existed) is kept. Existing profiles are never touched. The hero blur is fixed on a TV (TV_HERO_BLUR).
         */
        fun applyTvDefaults(prefs: SharedPreferences) {
            val editor = prefs.edit()
            if (!prefs.contains(KEY_BACKGROUND)) editor.putString(KEY_BACKGROUND, BackgroundKind.STILL.name)
            if (!prefs.contains(KEY_REDUCED_MOTION)) editor.putBoolean(KEY_REDUCED_MOTION, true)
            editor.apply()
        }

        private const val KEY_DARK = "ui_dark"
        private const val KEY_MATERIAL_YOU = "ui_material_you"
        private const val KEY_PALETTE = "ui_palette"
        private const val KEY_CLOCK = "ui_clock"
        private const val KEY_MATCH_GAME = "ui_match_game_colors"
        private const val KEY_BACKGROUND = "ui_background"
        private const val KEY_HERO = "ui_hero_background"
        private const val KEY_HERO_BLUR = "ui_hero_blur"
        private const val KEY_HERO_OPACITY = "ui_hero_opacity"
        private const val KEY_INTERFACE_SIZE = "ui_interface_size"

        /** The text-only interface scale (100–130 %) the interface size replaced: removed with the next save, never read. */
        private const val KEY_UI_SCALE = "ui_scale"
        private const val KEY_REDUCED_MOTION = "ui_reduced_motion"
        private const val KEY_EDGE_BLUR = "ui_edge_blur"
        private const val KEY_SOUNDS = "ui_sounds"
        private const val KEY_HAPTICS = "ui_haptics"
    }
}
