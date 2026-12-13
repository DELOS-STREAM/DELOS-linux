package com.limelight.shell.settings

import com.limelight.preferences.PearlNet
import com.limelight.preferences.UpscalerMode

/**
 * The upscaler's settings. They follow the upscaler's availability (OpenGL ES 3.1 for MediaCodec codecs,
 * or PyroWave's own Vulkan decoder), and the stream menu keeps exactly these as they are changed (MenuAutoSave, MenuSaveRule).
 */
val UPSCALER_KEYS = listOf("checkbox_sgsr", "list_sgsr_quality", "list_pearl_net", "seekbar_sgsr_sharpness", "list_sgsr_supersampling_level")

/**
 * The settings that save the live upscaler state: [enabled], the [mode] the stream menu shows
 * (its position in [UpscalerMode]: 0 = DELOS Pearl, 1 = Sharpen only), the neural model [net] (its position in [PearlNet]), the [sharpness] in percent and the supersampling [level]. Values outside the supported
 * ranges are clamped, so what is stored is always something a later launch reads back unchanged.
 */
fun upscalerSaveValues(enabled: Boolean, mode: Int, net: Int, sharpness: Int, level: Int): Map<String, Any> = mapOf(
    "checkbox_sgsr" to enabled,
    "list_sgsr_quality" to UpscalerMode.fromIndex(mode).value(),
    "list_pearl_net" to PearlNet.fromIndex(net).value(),
    "seekbar_sgsr_sharpness" to sharpness.coerceIn(0, 100),
    "list_sgsr_supersampling_level" to if (level >= 2) "2" else "1",
)

/** The setting that keeps the live gyro smoothing strength (kept by the stream menu): only this key, clamped to 0..100. */
fun gyroSmoothingSaveValues(percent: Int): Map<String, Any> = mapOf("seekbar_gyro_smoothing" to percent.coerceIn(0, 100))

/** The stored frame generation setting for a live [multiplier] (kept by the stream menu): "1" is off, "2" to "4" the multiplier. */
fun frameGenSaveValues(multiplier: Int): Map<String, Any> = mapOf("list_frame_generation" to (if (multiplier in 2..4) multiplier else 1).toString())
