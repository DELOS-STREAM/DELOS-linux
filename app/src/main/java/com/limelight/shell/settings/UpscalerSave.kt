package com.limelight.shell.settings

import com.limelight.preferences.PearlNet
import com.limelight.preferences.UpscalerMode

/**
 * The upscaler's settings. They follow the upscaler's availability (the DELOS output stage, OpenGL ES 3.1, for every codec),
 * and the stream menu keeps exactly these as they are changed (MenuAutoSave, MenuSaveRule).
 */
val UPSCALER_KEYS = listOf("checkbox_sgsr", "list_sgsr_quality", "list_pearl_net", "seekbar_sgsr_sharpness", "list_sgsr_supersampling_level")

/** The Sharpness setting: always the current mode's value; the other mode's waits in its [UpscalerMode.parkedSharpnessKey]. */
const val SHARPNESS_KEY = "seekbar_sgsr_sharpness"

/** What the Sharpness row stores: the current value and each mode's parked one (owner, 2026-12-14: each mode keeps its own). */
val SHARPNESS_KEYS: List<String> = listOf(SHARPNESS_KEY) + UpscalerMode.values().map { it.parkedSharpnessKey() }

/**
 * The Sharpness writes of a switch of the upscaler mode from [from] to [to] in [stored] settings: the current Sharpness is parked
 * as [from]'s and [to]'s parked one becomes current. A mode never left before keeps the current value. Empty when nothing changes.
 */
fun sharpnessSwapValues(from: UpscalerMode, to: UpscalerMode, stored: (String) -> Int?): Map<String, Int> {
    if (from == to) return emptyMap()
    val current = stored(SHARPNESS_KEY) ?: 0
    val next = stored(to.parkedSharpnessKey())?.coerceIn(0, 100) ?: current
    return mapOf(from.parkedSharpnessKey() to current, SHARPNESS_KEY to next)
}

/**
 * Whether a settings row shows for these [values] (owner, 2026-12-14): DELOS Pearl's neural model and supersampling quality only
 * in its DELOS Pearl mode (Sharpen only runs neither), PyroWave color detail only with the PyroWave codec.
 */
fun rowShownFor(key: String, values: Map<String, *>): Boolean = when (key) {
    "list_pearl_net", "list_sgsr_supersampling_level" -> UpscalerMode.fromValue(values["list_sgsr_quality"] as? String) == UpscalerMode.PEARL
    "list_pyrowave_chroma" -> values["video_format"] == "pyrowave"
    else -> com.limelight.binding.input.geranos.GeranosPrefs.shows(key, values)
}

/**
 * The settings that save the live upscaler state: [enabled], the [mode] the stream menu shows
 * (its position in [UpscalerMode]: 0 = DELOS Pearl, 1 = Sharpen only), the neural model [net] (its position in [PearlNet]), the [sharpness] in percent and the supersampling [level]. Values outside the supported
 * ranges are clamped, so what is stored is always something a later launch reads back unchanged.
 */
fun upscalerSaveValues(enabled: Boolean, mode: Int, net: Int, sharpness: Int, level: Int, parked: IntArray = IntArray(0)): Map<String, Any> = mapOf(
    "checkbox_sgsr" to enabled,
    "list_sgsr_quality" to UpscalerMode.fromIndex(mode).value(),
    "list_pearl_net" to PearlNet.fromIndex(net).value(),
    SHARPNESS_KEY to sharpness.coerceIn(0, 100),
    "list_sgsr_supersampling_level" to if (level >= 2) "2" else "1",
) + parked.withIndex().filter { (i, value) -> value >= 0 && i != UpscalerMode.fromIndex(mode).index() }
    .associate { (i, value) -> UpscalerMode.fromIndex(i).parkedSharpnessKey() to value.coerceIn(0, 100) }

/** The setting that keeps the live gyro smoothing strength (kept by the stream menu): only this key, clamped to 0..100. */
fun gyroSmoothingSaveValues(percent: Int): Map<String, Any> = mapOf("seekbar_gyro_smoothing" to percent.coerceIn(0, 100))

/** The stored frame generation setting for a live [multiplier] (kept by the stream menu): "1" is off, "2" to "4" the multiplier. */
fun frameGenSaveValues(multiplier: Int): Map<String, Any> = mapOf("list_frame_generation" to (if (multiplier in 2..4) multiplier else 1).toString())
