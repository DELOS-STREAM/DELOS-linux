package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.StreamActivity
import com.limelight.shell.data.ProfileStore

/** The stream menu's settings that are kept as the user sets them (their last value wins). */
enum class MenuSavedSetting { UPSCALER, GYRO_SMOOTHING, FRAME_GEN, AMBIENT, OVERLAY_SIZE }

/**
 * Where the stream menu keeps a change (owner, 2026-11-29, variant A): the stream menu tunes the running game, so every
 * per-game key it changes is written as this game's override and shows as custom in the game's settings; the profile
 * (main Settings) is left as it was. A key that is not per-game (app-wide) and a stream without its launch identity
 * (no [GameSettingsStore]) write the profile.
 */
object MenuSaveRule {
    /** Writes each of [values] where the rule says, in at most one write per store. */
    @JvmStatic fun save(profile: SharedPreferences, game: GameSettingsStore?, values: Map<String, Any>) {
        val own = if (game == null) emptyMap() else values.filterKeys { it in GameSettingsStore.KEYS }
        if (own.isNotEmpty()) game?.save(own)
        val rest = values - own.keys
        if (rest.isNotEmpty()) profile.edit().apply { rest.forEach { (key, value) -> putSetting(key, value) } }.apply()
    }

    /**
     * The preferences a change of [key] goes to, for writers that save several keys in one edit (a rumble preset). [key] is a
     * stored key or a row: a row is resolved to its stored keys (Rumble feel to the rumble preset keys), so it goes where they go.
     */
    @JvmStatic fun target(profile: SharedPreferences, game: GameSettingsStore?, key: String): SharedPreferences =
        if (game != null && GameSettingsStore.storedKeys(key).all { it in GameSettingsStore.KEYS }) game.preferences else profile

    /** [save] for the running stream [context] (the stream Activity): its user's profile and its game's store. */
    @JvmStatic fun save(context: Context, values: Map<String, Any>) =
        save(ProfileStore.currentSettings(context), (context as? StreamActivity)?.let(GameSettingsStore::forLaunch), values)
}

/**
 * Keeps what the stream menu sets: a change only marks the setting, and its live value is written once, [delayMs]
 * after the last change (a slider drag or a held D-pad writes once, when it settles), or at once by [flush] (menu
 * closed, stream ended). Nothing is written without a change, so merely opening the menu writes nothing. [write]
 * decides where the values go ([MenuSaveRule] on a PC, the PlayStation settings on a console).
 * Time comes from [clock] so the logic is testable; the host calls [tick] when [nextDelay] has passed.
 */
class MenuAutoSave(
    private val delayMs: Long,
    private val clock: () -> Long,
    private val values: (MenuSavedSetting) -> Map<String, Any>,
    private val write: (Map<String, Any>) -> Unit,
) {
    private val changedAt = LinkedHashMap<MenuSavedSetting, Long>()

    fun changed(setting: MenuSavedSetting) { changedAt[setting] = clock() }

    /** Milliseconds until the first pending setting is due (0 when it already is), or null when nothing is pending. */
    fun nextDelay(): Long? = changedAt.values.minOrNull()?.let { (it + delayMs - clock()).coerceAtLeast(0) }

    /** Writes the settings whose last change is at least [delayMs] old, in one write. */
    fun tick() = writeOnly(changedAt.filterValues { clock() - it >= delayMs }.keys)

    /** Writes every pending setting now. */
    fun flush() = writeOnly(changedAt.keys.toList())

    private fun writeOnly(due: Collection<MenuSavedSetting>) {
        if (due.isEmpty()) return
        val merged = LinkedHashMap<String, Any>()
        due.forEach { merged += values(it) }
        due.forEach { changedAt.remove(it) }
        write(merged)
    }

    companion object { const val DELAY_MS = 500L }
}
