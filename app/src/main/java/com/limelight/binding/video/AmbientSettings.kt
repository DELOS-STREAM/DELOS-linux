package com.limelight.binding.video

/**
 * Ambient mode (#174; DELOS for Apple `AmbientSettings`, VideoOptions.swift): the black bars of a fitted picture filled with a
 * soft background made from the game itself. Settings → Appearance and the stream menu's More → Visuals change the same five
 * values ([KEY_ENABLED], [KEY_STYLE], [KEY_OPACITY], [KEY_BLUR], [KEY_REMOVE_LETTERBOX]); only Fit has bars, Fill and Stretch
 * draw nothing extra.
 * Values out of range are brought to the nearest end, an unknown style is [Style.BLUR].
 */
class AmbientSettings @JvmOverloads constructor(
    @JvmField val enabled: Boolean = false,
    @JvmField val style: Style = Style.BLUR,
    opacity: Int = DEFAULT_OPACITY,
    blur: Int = DEFAULT_BLUR,
    /**
     * Remove letterboxing (#289, DELOS for Apple first): black bars the game draws inside its own picture (a film-like
     * cutscene's, a 4:3 game's) are cut off and the fill takes their place ([LetterboxDetector]).
     */
    @JvmField val removeLetterbox: Boolean = false,
) {
    enum class Style(val value: String) {
        /** The live picture enlarged to fill the screen, blurred. */
        BLUR("blur"),

        /** Light where bright, colourful content touches the picture's edges ([AmbientGlow]). */
        GLOW("glow");

        companion object {
            /** The stored value's style; anything unknown is Blur, the default. */
            @JvmStatic fun of(value: String?): Style = entries.firstOrNull { it.value == value } ?: BLUR
        }
    }

    /** 5–100 %. */
    @JvmField val opacity: Int = opacity.coerceIn(OPACITY_MIN, OPACITY_MAX)

    /** 20–100 px of a 1920-pixel-wide screen (the prototype's stage): the fill's blur, or how soft Glow's beams are. */
    @JvmField val blur: Int = blur.coerceIn(BLUR_MIN, BLUR_MAX)

    fun copy(enabled: Boolean = this.enabled, style: Style = this.style, opacity: Int = this.opacity, blur: Int = this.blur,
             removeLetterbox: Boolean = this.removeLetterbox) = AmbientSettings(enabled, style, opacity, blur, removeLetterbox)

    /** The five stored values (StreamController.ambientValues of DELOS for Apple). */
    fun values(): Map<String, Any> = mapOf(KEY_ENABLED to enabled, KEY_STYLE to style.value, KEY_OPACITY to opacity,
        KEY_BLUR to blur, KEY_REMOVE_LETTERBOX to removeLetterbox)

    override fun equals(other: Any?) = other is AmbientSettings && other.enabled == enabled && other.style == style &&
        other.opacity == opacity && other.blur == blur && other.removeLetterbox == removeLetterbox

    override fun hashCode() = (((enabled.hashCode() * 31 + style.hashCode()) * 31 + opacity) * 31 + blur) * 31 +
        removeLetterbox.hashCode()

    override fun toString() =
        "AmbientSettings(enabled=$enabled, style=${style.value}, opacity=$opacity, blur=$blur, removeLetterbox=$removeLetterbox)"

    companion object {
        const val KEY_ENABLED = "checkbox_ambient_mode"
        const val KEY_STYLE = "list_ambient_style"
        const val KEY_OPACITY = "seekbar_ambient_opacity"
        const val KEY_BLUR = "seekbar_ambient_blur"
        const val KEY_REMOVE_LETTERBOX = "checkbox_ambient_remove_letterbox"

        /** The rows of Settings → Appearance and of the console's Appearance tab, in their order. */
        @JvmField val KEYS = listOf(KEY_ENABLED, KEY_STYLE, KEY_OPACITY, KEY_BLUR, KEY_REMOVE_LETTERBOX)

        const val DEFAULT_OPACITY = 60
        const val DEFAULT_BLUR = 40
        const val OPACITY_MIN = 5
        const val OPACITY_MAX = 100
        const val BLUR_MIN = 20
        const val BLUR_MAX = 100

        /** The sliders' step, in percent and in pixels. */
        const val STEP = 5

        /** Blur lifts the colour of its fill a little (the prototype's CSS `saturate(1.15)`). */
        const val BLUR_SATURATION = 1.15f

        /**
         * The fill copies the stream's picture with `PixelCopy` from its surface (Android 7.0). DELOS for Linux draws it in its own
         * stream window and reports it through DesktopDecoders.ambientFill (settings/SettingsDevice.kt), not by API level.
         */
        const val MIN_SDK = 24

        /** The settings from their stored [values] (a settings screen's or a store's); a missing value is its default. */
        @JvmStatic fun read(values: Map<String, *>): AmbientSettings = AmbientSettings(
            values[KEY_ENABLED] as? Boolean ?: false, Style.of(values[KEY_STYLE] as? String),
            (values[KEY_OPACITY] as? Number)?.toInt() ?: DEFAULT_OPACITY, (values[KEY_BLUR] as? Number)?.toInt() ?: DEFAULT_BLUR,
            values[KEY_REMOVE_LETTERBOX] as? Boolean ?: false)
    }
}
