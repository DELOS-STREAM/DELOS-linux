package com.limelight.shell.settings

import com.limelight.binding.video.FrameBudget
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.platform.Context

/** A combination whose last measured stream on this device missed its frame budget ([FrameBudget]). */
enum class FrameBudgetMiss {
    /** Without supersampling. */
    PLAIN,
    /** While supersampling ran. */
    SUPERSAMPLED,
}

/** What the device's streams measured per combination: the miss recorded for [combination], or null (kept, or never measured). */
fun interface FrameBudgetHistory {
    fun miss(combination: String): FrameBudgetMiss?

    companion object {
        val NONE = FrameBudgetHistory { null }
    }
}

/**
 * The frame budget results of this device (all profiles and hosts share them: the budget is the device's), one entry per combination
 * that missed it; a later stream that kept the budget with it removes the entry. Written at the end of a stream, read by the Settings
 * notes ([frameBudgetNote]).
 */
class FrameBudgetStore(context: Context) : FrameBudgetHistory {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** One stream's verdicts: a miss is stored (with whether supersampling ran), a kept budget clears the combination. */
    fun record(verdicts: Map<String, FrameBudget.Verdict>) {
        if (verdicts.isEmpty()) return
        val edit = prefs.edit()
        verdicts.forEach { (combination, verdict) ->
            if (verdict.kept) edit.remove(combination) else edit.putBoolean(combination, verdict.supersampled)
        }
        edit.apply()
    }

    override fun miss(combination: String): FrameBudgetMiss? = when {
        !prefs.contains(combination) -> null
        prefs.getBoolean(combination, false) -> FrameBudgetMiss.SUPERSAMPLED
        else -> FrameBudgetMiss.PLAIN
    }

    companion object {
        const val FILE = "delos_frame_budget"
    }
}

/** The rows that carry the note: the upscaler, its supersampling and DELOS Tide. */
private val BUDGET_NOTE_KEYS = setOf("checkbox_sgsr", "list_sgsr_supersampling_level", "list_frame_generation")

/** The combination the settings [values] stream with, as [FrameBudget.combination] keys it. */
fun frameBudgetCombination(values: Map<String, *>): String = FrameBudget.combination(
    (values["list_fps"] as? String)?.toFloatOrNull() ?: 60f,
    values["checkbox_sgsr"] as? Boolean ?: false,
    UpscalerMode.fromValue(values["list_sgsr_quality"] as? String ?: UpscalerMode.PEARL.value()),
    PreferenceConfiguration.parseSupersamplingLevel(values["list_sgsr_supersampling_level"] as? String ?: "1"),
    PreferenceConfiguration.parseFrameGenMultiplier(values["list_frame_generation"] as? String ?: "1"),
)

/**
 * The miss behind the note of row [key] for the settings [values], or null: only the upscaler, supersampling and DELOS Tide rows
 * carry it, and only while the device's last measured stream with exactly this combination dropped frames.
 */
fun frameBudgetNote(key: String, values: Map<String, *>, history: FrameBudgetHistory): FrameBudgetMiss? =
    if (key in BUDGET_NOTE_KEYS) history.miss(frameBudgetCombination(values)) else null
