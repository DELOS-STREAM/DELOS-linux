package com.limelight.shell.settings

import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ps.ConsoleSettingsKind
import com.limelight.shell.ps.PsConsoleStore
import com.limelight.shell.ps.PsModel
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.SliderEdit
import com.limelight.shell.xbox.xboxKind
import com.limelight.xbox.XboxPrefs

/**
 * "Use 1080p also for": what every other place holds for an own row, and giving it this one's value. A place is one file of settings, so a PS5
 * and a PS4 are two; [places] has them in the order they are shown.
 */
internal class ScopeCopy(private val places: List<Place>, /** The rows this device shows nowhere. */ val hidden: Set<String> = emptySet()) {
    /** The settings of one kind of device: whether it has the row of a key ([has]) and can hold a value there ([offers]). */
    class Place(
        val side: PlatformSide, val name: String, val prefs: SharedPreferences, val stream: StreamSettingsStore, val kind: ConsoleSettingsKind? = null,
        val has: (key: String) -> Boolean, val offers: (key: String, value: Any) -> Boolean,
    )

    enum class Answer { /** It holds another value and offers this one. */ TAKES, SAME, REFUSES }

    /** What [place] says to a value: its row is [key] there, holds [held], and would hold [same]. */
    class Line(val place: Place, val key: String, val held: Any?, val same: Any?, val answer: Answer)

    /** The place the settings of [side] show; [ps5]: of a PlayStation's models. */
    fun at(side: PlatformSide, ps5: Boolean = true): Place? = places.filter { it.side == side }.let { of -> of.firstOrNull { it.kind?.ps5 == ps5 } ?: of.firstOrNull() }

    /** What every place but [from] with a row of its own for [key] says to [value]. */
    fun lines(key: String, from: Place?, value: Any): List<Line> = places.mapNotNull { place ->
        val there = SettingScopes.keyOn(key, place.side)
        if (place === from || there == null || !place.has(there)) return@mapNotNull null
        val same = translate(key, there, value)?.takeIf { place.offers(there, it) }
        val held = held(place, there)
        Line(place, there, held, same, if (same == null) Answer.REFUSES else if (held == same) Answer.SAME else Answer.TAKES)
    }

    /** Writes the value to the places of [lines] that take it; the result puts back what they held. */
    fun copy(lines: List<Line>): () -> Unit {
        val undo = lines.filter { it.answer == Answer.TAKES }.map { line ->
            val prefs = line.place.prefs
            val before = HashMap(prefs.all)
            val spec = spec(line.place, line.key)
            if (spec != null) line.place.stream.write(spec, line.same!!) else prefs.edit().putSetting(line.key, line.same).apply()
            val after = prefs.all
            val back = (before.keys + after.keys).filter { before[it] != after[it] }.associateWith { before[it] };
            { prefs.edit().apply { back.forEach { (at, was) -> putSetting(at, was) } }.apply() }
        }
        return { undo.forEach { it() } }
    }

    /** [value] of [key] at [place] in few words: "1080p", "60 FPS", "On"; [row]: what the shown row holds, whose slider says the unit. */
    fun text(res: ShellText, place: Place, key: String, value: Any?, row: RowValue): String = when {
        key == XboxPrefs.SIZE && value == XboxPrefs.AUTO -> res.getString(R.string.xbox_settings_resolution_auto)
        key == XboxPrefs.SIZE -> "${value}p" // l10n-ignore
        key == "list_resolution" && value is String -> AspectRatios.lines(value)
        key == "list_fps" -> "$value FPS" // l10n-ignore
        value is Boolean -> res.getString(if (value) R.string.common_on else R.string.common_off)
        value is Int && row is RowValue.Slider -> SliderEdit.label(row, value, res.configuration.locales[0])
        else -> place.kind?.choices?.get(key)?.get(value)?.let { res.getString(it) } ?: spec(place, key)?.storedLabel(value) ?: value?.toString().orEmpty()
    }

    fun close() = places.forEach { it.stream.close() }

    private fun spec(place: Place, key: String) = place.stream.catalog.all.firstOrNull { it.key == key }

    /** What the row of [place] shows: the stored value, else the default. */
    private fun held(place: Place, key: String): Any? =
        if (key == XBOX_FORMAT) H264 else place.stream.values.value[key] ?: PsPrefs.DEFAULTS[key] ?: spec(place, key)?.default

    companion object {
        /** An XBOX names a size by its lines, a PC and a PlayStation by both sides, and it sends one format; null: the other one has no such value. */
        fun translate(from: String, to: String, value: Any): Any? = when {
            to == XBOX_FORMAT -> value.takeIf { it == H264 }
            (from == XboxPrefs.SIZE) == (to == XboxPrefs.SIZE) -> value
            to == XboxPrefs.SIZE -> SIZES.entries.firstOrNull { it.value == value }?.key
            else -> SIZES[value]
        }

        /** The codec row's value for the only format an XBOX sends (owner, 2026-12-28): its own row says it and stores nothing. */
        private const val H264 = "neverh265"

        private val SIZES = mapOf("720" to "1280x720", "1080" to "1920x1080", "1440" to "2560x1440")

        /**
         * The PlayStation models the settings have a place for, PS5 first: the [paired] ones, those [used] before and the one whose settings are
         * [open] now; without any of them the PS5, whose settings a new PlayStation gets.
         */
        fun models(paired: Set<Boolean>, open: Boolean?, used: (ps5: Boolean) -> Boolean): List<Boolean> =
            listOf(true, false).filter { it in paired || it == open || used(it) }.ifEmpty { listOf(true) }

        /** Every platform's settings on this device, whose abilities are [caps]; [ps5]: the model whose settings are open. */
        fun of(context: Context, profiles: ProfileStore, res: ShellText, caps: SettingsCapabilities?, shown: List<PlatformSide> = PlatformSide.shown, ps5: Boolean? = null): ScopeCopy {
            val catalog = profiles.catalog
            val hidden = caps?.hidden.orEmpty()
            fun console(name: String, prefs: SharedPreferences, kind: ConsoleSettingsKind) = Place(kind.side, name, prefs, StreamSettingsStore(catalog) { prefs }, kind,
                { it !in kind.hidden && it !in hidden }) { key, value -> kind.offers(key, value, prefs) }
            return ScopeCopy(shown.flatMap { side ->
                when (side) {
                    PlatformSide.PC -> {
                        val pc = StreamSettingsStore(catalog, profiles::settings).apply { capabilities = caps }
                        listOf(Place(side, res.getString(side.label), profiles.settings(), pc, null, { key -> key !in hidden && catalog.all.any { it.key == key } }) { key, value ->
                            val spec = catalog.all.first { it.key == key }
                            when (spec.kind) {
                                SettingKind.CHOICE -> (caps?.choices(res, spec, pc.values.value) ?: spec.choices).any { it.value == value }
                                SettingKind.SLIDER -> value is Int && value in spec.min..spec.max
                                else -> true
                            }
                        })
                    }
                    PlatformSide.PLAYSTATION -> {
                        val paired = PsConsoleStore.get(context).consoles.value.mapNotNullTo(HashSet()) { it.console?.target?.ps5 }
                        val models = models(paired, ps5) { PsPrefs.used(context, it) }
                        models.map { console(if (models.size > 1) PsModel.of(it).fullName else res.getString(side.label), PsPrefs.prefs(context, it), ConsoleSettingsKind.playStation(it)) }
                    }
                    PlatformSide.XBOX -> listOf(console(res.getString(side.label), XboxPrefs.prefs(context), xboxKind()))
                }
            }, hidden)
        }
    }
}
