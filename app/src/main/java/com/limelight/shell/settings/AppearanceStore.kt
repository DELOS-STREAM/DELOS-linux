package com.limelight.shell.settings

import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.SystemTheme
import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.shell.ui.systemColorsOffered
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

/** Settings → Appearance → Theme, in the row's order (owner, 2026-12-27). [AUTO] follows the system's dark / light mode ([SystemTheme]). */
enum class ThemeChoice(@StringRes val labelRes: Int) {
    AUTO(R.string.settings_native_theme_auto),
    LIGHT(R.string.settings_native_theme_light),
    DARK(R.string.settings_native_theme_dark);

    fun label(res: ShellText): String = res.getString(labelRes)

    /** The next of the [offered] choices in direction [dir], round the ends. */
    fun step(dir: Int): ThemeChoice = offered.let { it[Math.floorMod(it.indexOf(this) + dir, it.size)] }

    companion object {
        /** The choices of this device: [AUTO] only where the system has a mode to follow. */
        val offered: List<ThemeChoice> get() = if (SystemTheme.available) entries else listOf(LIGHT, DARK)
    }
}

/** How the status bar shows the time. */
enum class ClockFormat(@StringRes val labelRes: Int) {
    SYSTEM(R.string.settings_option_clock_system), H12(R.string.settings_option_clock_12), H24(R.string.settings_option_clock_24);

    fun label(res: ShellText): String = res.getString(labelRes)
}

/**
 * Settings → Appearance of the native UI (docs/GUI.md). The defaults are the first-run look the owner chose on 2026-11-16: Delos palette,
 * Contour background, game colors and game backgrounds on (blur 5, opacity 80 %), interface scale 100 %. The theme of a first run is Auto
 * (owner, 2026-12-28), which [AppearanceStore] reads where no theme is stored.
 */
data class Appearance(
    /** Whether the dark theme shows: what every reader of the theme takes. With [followSystem] the store sets it ([AppearanceStore]). */
    val dark: Boolean = true,
    /** The theme is Auto. */
    val followSystem: Boolean = false,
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

    /** The chosen theme among [ThemeChoice.offered]: a stored Auto on a device without a system mode is the theme it shows. */
    val theme: ThemeChoice get() = when {
        followSystem && SystemTheme.available -> ThemeChoice.AUTO
        dark -> ThemeChoice.DARK
        else -> ThemeChoice.LIGHT
    }

    fun withTheme(choice: ThemeChoice): Appearance = copy(followSystem = choice == ThemeChoice.AUTO, dark = choice != ThemeChoice.LIGHT)
}

/**
 * Stores [Appearance] under `ui_*` keys in the current profile's [settings] (ProfileStore.settings), so
 * every profile has its own and the classic UI and the stream are not affected.
 *
 * The Auto theme becomes dark or light here and nowhere else ([resolved]): every [Appearance] of a store holds the theme that shows.
 * [com.limelight.shell.current] keeps a composition's store up with the system.
 */
class AppearanceStore(private val settings: () -> SharedPreferences) {
    private val prefs: SharedPreferences get() = settings()
    private val state = MutableStateFlow(read())

    val appearance: StateFlow<Appearance> = state.asStateFlow()

    /** Reads the settings again (after switching profiles or when the system's mode changed). */
    fun reload() {
        state.value = read()
    }

    fun update(transform: (Appearance) -> Appearance) {
        val next = resolved(transform(state.value))
        if (next != state.value) {
            write(next)
            state.value = next
        }
    }

    /** Auto as the system's mode now; dark, DELOS's own look, where the system has none. */
    private fun resolved(a: Appearance): Appearance = if (a.followSystem) a.copy(dark = SystemTheme.dark.value ?: true) else a

    private fun read(): Appearance {
        val defaults = Appearance()
        return resolved(Appearance(
            dark = prefs.getBoolean(KEY_DARK, defaults.dark),
            // Auto is the default (owner, 2026-12-28): a profile that holds a fixed theme keeps it
            followSystem = prefs.getString(KEY_THEME, null) == THEME_AUTO || !prefs.contains(KEY_DARK),
            materialYou = systemColorsOffered && prefs.getBoolean(KEY_MATERIAL_YOU, defaults.materialYou),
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
        ))
    }

    private fun write(a: Appearance) {
        val editor = prefs.edit()
        if (a.followSystem) editor.putString(KEY_THEME, THEME_AUTO) else editor.remove(KEY_THEME).putBoolean(KEY_DARK, a.dark)
        editor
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
         * Until 1.7.2 a TV drew one fixed look (dark, Contour, the game background at its defaults, full animations) whatever the profile
         * held, without rows to change it. The rows are there now, so what a profile still holds of them, which nobody saw, is dropped
         * once: the TV keeps the look it had until somebody changes it.
         */
        fun dropUnseenTvLook(prefs: SharedPreferences) {
            val editor = prefs.edit()
            for (key in listOf(KEY_DARK, KEY_THEME, KEY_MATERIAL_YOU, KEY_MATCH_GAME, KEY_BACKGROUND, KEY_HERO, KEY_HERO_BLUR, KEY_HERO_OPACITY, KEY_REDUCED_MOTION)) editor.remove(key)
            editor.apply()
        }

        private const val KEY_DARK = "ui_dark"

        /**
         * [THEME_AUTO] while the theme is Auto, absent for Dark and Light, which [KEY_DARK] alone tells as it always did. It keeps the last of
         * the two under Auto: that is what a version without Auto shows, and what a value this version does not know falls back to.
         */
        private const val KEY_THEME = "ui_theme"
        private const val THEME_AUTO = "AUTO"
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
