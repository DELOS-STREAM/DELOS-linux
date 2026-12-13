package com.limelight.shell.settings

import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import java.util.Locale

/** Reads the same effective values as the settings rows, without depending on the chosen bitrate. */
internal fun pyroWaveRecommendedBitrateKbps(values: Map<String, *>): Int? {
    if (values["video_format"] != "pyrowave") return null
    return PreferenceConfiguration.getDefaultBitrate(
        values["list_resolution"] as? String ?: "1280x720",
        values["list_fps"] as? String ?: "60",
        "pyrowave",
        values["checkbox_enable_hdr"] as? Boolean ?: false,
        values["list_pyrowave_chroma"] == "444",
    )
}

/**
 * Help for the shell. Keys and stored values still come from the preference catalog; the texts are string resources
 * (`strings_settings_help.xml`): `help_<setting key>` describes a setting and `help_<setting key>_<value>` explains one
 * choice, found by name through [lookup] (`res/raw/keep.xml` keeps them from lint). A setting without a text of its own
 * falls back to the summary of the XML catalog. See docs/LOCALIZATION.md.
 *
 * Texts are factual: what the setting does, what the selected value means, when to pick it and the limits that
 * matter. Settings apply on the next stream unless a text says otherwise.
 *
 * Every selectable value has its own complete text (owner, 2026-12-01): the help of a selected value is that text alone, with
 * the dynamic notes, never followed by the setting's shared description, so a value's text repeats whatever it needs from
 * it. A setting without values (a switch, a slider) shows its description. The help box scrolls when a text is longer than it.
 */
object SettingsHelp {

    fun description(res: ShellText, key: String, fallback: String): String = lookup(res, "help_$key") ?: fallback

    /**
     * The selected value's own help: its label, its text and the notes and dynamic hints. A setting without values, or a value without a
     * text of its own, shows the setting's description instead; a stored value the device cannot offer adds the notice. The upscaler,
     * supersampling and DELOS Tide rows add the frame budget note while [budget] holds a miss for these settings ([frameBudgetNote]),
     * and DELOS Pearl's and DELOS Tide's rows the reason [gpu] greys them out ([gpuNote]).
     */
    fun details(res: ShellText, spec: SettingSpec, values: Map<String, *>, choices: List<SettingChoice> = spec.choices,
                budget: FrameBudgetHistory = FrameBudgetHistory.NONE, gpu: GpuVerdict? = null): String {
        val value = values[spec.key] ?: spec.default
        val selected = choices.firstOrNull { it.value == value }
            ?: spec.choices.firstOrNull { it.value == value }?.let { it.copy(label = spec.storedLabel(value)) }
        val explanation = selected?.let { choice(res, spec.key, it.value) }.orEmpty()
        val head = if (selected != null && explanation.isNotBlank()) "${selected.label}\n$explanation" else spec.description
        return listOfNotNull(
            head.takeIf { it.isNotBlank() },
            res.getString(R.string.help_note_unavailable).takeIf { selected != null && selected !in choices },
            context(res, spec.key, values).takeIf { it.isNotBlank() },
            gpuNote(res, spec.key, values, gpu),
            frameBudgetNote(spec.key, values, budget)?.let {
                res.getString(if (it == FrameBudgetMiss.SUPERSAMPLED) R.string.help_note_frame_budget_supersampling else R.string.help_note_frame_budget)
            },
        ).joinToString("\n")
    }

    /**
     * Why DELOS Pearl's or DELOS Tide's row is greyed out for [values] ([StreamSettingsStore.enabled] with the same [gpu]): this
     * device's GPU cannot keep up at the stream's resolution, or Tide has no refresh to fill at this frame rate; null otherwise.
     */
    fun gpuNote(res: ShellText, key: String, values: Map<String, *>, gpu: GpuVerdict?): String? {
        if (gpu == null || values["video_format"] == "pyrowave") return null
        val pearlMode = UpscalerMode.fromValue(values["list_sgsr_quality"] as? String) == UpscalerMode.PEARL
        return when {
            key in setOf("checkbox_sgsr", "list_sgsr_quality", "list_pearl_net") && pearlMode && !gpu.pearlFits ->
                res.getString(R.string.help_note_gpu_pearl, "${gpu.lines}p")
            key == "list_frame_generation" && !gpu.tideRoom -> res.getString(R.string.help_note_tide_no_room, gpu.fps, gpu.refreshHz)
            key == "list_frame_generation" && !gpu.tideFits -> res.getString(R.string.help_note_gpu_tide, "${gpu.lines}p")
            else -> null
        }
    }

    /** Explanations follow the selected value, including resolutions and rates added by the device. */
    fun choice(res: ShellText, key: String, value: String): String = lookup(res, "help_${key}_${slug(value)}") ?: when (key) {
        "list_resolution" -> res.getString(R.string.help_dynamic_resolution, value.replace("x", " × "))
        "list_fps" -> res.getString(R.string.help_dynamic_fps, value)
        "list_languages" -> res.getString(R.string.help_dynamic_language)
        "keyboard_axi_list" -> res.getString(R.string.help_dynamic_keyboard_layout)
        else -> ""
    }

    private fun context(res: ShellText, key: String, values: Map<String, *>): String {
        val pyro = values["video_format"] == "pyrowave"
        return when {
            key == "seekbar_bitrate_kbps" -> pyroWaveRecommendedBitrateKbps(values)?.let {
                res.getString(R.string.help_note_pyrowave_recommends, it / 1000)
            }.orEmpty()
            key == "frame_pacing" && values["pref_low_latency_frame_balance"] == true && values[key] == "phase-lock" ->
                res.getString(R.string.help_note_phase_lock_lfr)
            key == "frame_pacing" && values["pref_low_latency_frame_balance"] == true && values[key] != "fast-vsync" ->
                res.getString(R.string.help_note_lfr_balanced)
            key == "frame_pacing" && values["pref_low_latency_frame_balance"] == true && values[key] == "fast-vsync" ->
                res.getString(R.string.help_note_fast_vsync_lfr)
            key == "list_pearl_net" && pyro -> res.getString(R.string.help_note_not_with_pyrowave)
            key in setOf("checkbox_async_decode", "checkbox_ultra_low_latency", "pref_low_latency_frame_balance") && pyro ->
                res.getString(R.string.help_note_not_with_pyrowave)
            key == "list_pyrowave_chroma" && !pyro -> res.getString(R.string.help_note_needs_pyrowave)
            key == "list_pyrowave_chroma" && values["checkbox_enable_hdr"] == true -> res.getString(R.string.help_note_hdr_420)
            key == "list_sgsr_quality" && pyro -> res.getString(R.string.help_note_pyrowave_modes)
            key in setOf("list_sgsr_supersampling_level", "list_pearl_net") && values["list_sgsr_quality"] == UpscalerMode.SHARPEN_ONLY.value() ->
                res.getString(R.string.help_note_sharpen_only)
            key == "checkbox_enable_hdr" && platformHdrEdrNote -> res.getString(R.string.help_note_hdr_edr)
            else -> ""
        }
    }
}

/** The part of a resource name that stands for [value]: lower case, anything but letters and digits becomes `_`. */
internal fun slug(value: String): String = value.lowercase(Locale.ROOT).replace(NOT_ALPHANUMERIC, "_").trim('_')

private val NOT_ALPHANUMERIC = Regex("[^a-z0-9]+")

/**
 * The text of the string resource [name] (a `help_*` or `stream_help_*` key), or null when there is none. It goes through
 * the formatter, so a literal percent sign is written `%%` in the XML. The resource ids are kept ([helpIds]): the settings
 * list asks for every row's help on each recomposition, and a lookup by name searches the resource table.
 */
internal fun lookup(res: ShellText, name: String, vararg args: Any): String? {
    val id = helpIds.getOrPut(name) { stringId(res, name) }
    return if (id == 0) null else res.getString(id, *args)
}

/** Resource ids by name (0: none), the same in every language and configuration of the app. */
private val helpIds = java.util.concurrent.ConcurrentHashMap<String, Int>()
