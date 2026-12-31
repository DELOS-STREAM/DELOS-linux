package com.limelight.shell.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.ps.PsPrefs
import com.limelight.shell.LocalShell
import com.limelight.shell.ShellState
import com.limelight.shell.ToastAction
import com.limelight.shell.companion.HelpSource
import com.limelight.shell.companion.settingValue
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.ControlsPages
import com.limelight.shell.settings.ScopeCopy
import com.limelight.shell.settings.SettingScopes
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GlyphTextView
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.RowAction
import com.limelight.shell.ui.RowMore
import com.limelight.shell.ui.RowPlace
import com.limelight.shell.ui.ValueScope
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx

/** What the help says of whose value a row holds: its [scope]'s mark before the [text], and how to use it elsewhere ([hold], with a button's glyph). */
@Immutable
internal data class ScopeLine(val scope: ValueScope, val text: String, val hold: String? = null)

/** The platforms [sides] as one phrase. */
internal fun platformNames(res: ShellText, sides: List<PlatformSide>): String = joined(res, sides.map { res.getString(it.label) })

private fun joined(res: ShellText, names: List<String>): String = when (names.size) {
    2 -> res.getString(R.string.settings_scope_two, names[0], names[1])
    3 -> res.getString(R.string.settings_scope_three, names[0], names[1], names[2])
    else -> names.firstOrNull().orEmpty()
}

/**
 * Whose values the rows [all] of the settings of [side] hold: the badges behind their names, the sentence in their help and what holding a row
 * offers ([SettingScopes], [ScopeCopy]). [values]: what the rows are set to; [ps5]: the PlayStation model they are of. An app with one platform says nothing of it.
 */
internal class SettingsScopes(
    private val res: ShellText, private val shell: ShellState, private val side: PlatformSide, private val all: List<SettingsItem>, private val values: Map<String, *>,
    private val profiles: ProfileStore, private val copy: ScopeCopy?, private val shown: List<PlatformSide> = PlatformSide.shown, ps5: Boolean = true,
) {
    /** The place these settings are. */
    private val place = copy?.at(side, ps5)
    private val own = ValueScope(false, side)
    private val global = ValueScope(true, side)
    private val pages = ControlsPages.on(side)

    /** The badges of the row [key]: one, or of a subpage's entry those of the rows behind it. */
    fun badges(key: String): List<ValueScope> = when {
        shown.size < 2 -> emptyList()
        SettingsPage.isEntry(key) -> pages.firstOrNull { it.entry == key }?.let { page ->
            val held = all.filter { it.key in page.keys }.map { SettingScopes.global(it.key) }
            listOfNotNull(own.takeIf { false in held }, global.takeIf { true in held })
        }.orEmpty()
        SettingScopes.known(key) -> listOf(if (SettingScopes.global(key)) global else own)
        else -> emptyList()
    }

    /** What the help of [item] says of it; null: nothing. */
    fun line(item: SettingsItem?): ScopeLine? {
        val badges = badges(item?.key ?: return null)
        val name = res.getString(side.label)
        // A row that opens or only says something holds no value
        val fact = item.value is RowValue.Action || item.value is RowValue.Info
        return when {
            badges.isEmpty() -> null
            badges.size > 1 -> ScopeLine(own, res.getString(R.string.settings_scope_mixed, name))
            SettingsPage.isEntry(item.key) -> ScopeLine(badges[0], if (badges[0].global) res.getString(R.string.settings_scope_for, platformNames(res, shown)) else res.getString(R.string.settings_scope_only_for, name))
            badges[0].global -> ScopeLine(global, res.getString(if (fact) R.string.settings_scope_same_for else R.string.settings_scope_for, platformNames(res, shown)))
            else -> {
                val others = SettingScopes.others(setting(item.key), side).filter { it in shown && SettingScopes.keyOn(setting(item.key), it) !in copy?.hidden.orEmpty() }
                val only = res.getString(R.string.settings_scope_only_for, name)
                when {
                    others.isEmpty() -> ScopeLine(own, if (fact) res.getString(R.string.settings_scope_only_in, name) else "$only ${res.getString(R.string.settings_scope_nowhere_else)}")
                    fact -> ScopeLine(own, only)
                    else -> ScopeLine(own, only + " " + res.getString(if (others.size > 1) R.string.settings_scope_have_own else R.string.settings_scope_has_own, platformNames(res, others)),
                        if (!copyable(item) || lines(item).none { it.answer == ScopeCopy.Answer.TAKES }) null
                        else res.getString(if (ControllerGlyphs.kind == InputKind.TOUCH) R.string.settings_scope_hold_touch else R.string.settings_scope_hold))
                }
            }
        }
    }

    /** What holding [item] offers: every other place with a row of its own for it, and this value for those that take it; null: a row without a value of its own. */
    fun more(item: SettingsItem): (() -> RowMore?)? = if (!copyable(item)) null else ({
        val lines = lines(item)
        if (lines.isEmpty()) null else {
            val key = setting(item.key)
            val text = place?.let { copy?.text(res, it, key, stored(key), item.value) } ?: settingValue(res, item.value).orEmpty()
            fun give(to: List<ScopeCopy.Line>) {
                val undo = copy!!.copy(to)
                shell.showToast(res.getString(R.string.settings_scope_copied, item.label, text, joined(res, to.map { it.place.name })), Symbols.CHECK_CIRCLE,
                    ToastAction(res.getString(R.string.settings_game_undo), undo))
            }
            val takers = lines.filter { it.answer == ScopeCopy.Answer.TAKES }
            RowMore(res.getString(R.string.settings_scope_use_for, text), if (takers.size < 2) null else RowAction(Symbols.COPY_SUMMARY, res.getString(R.string.settings_scope_everywhere)) { give(takers) },
                lines.map { line ->
                    when (line.answer) {
                        ScopeCopy.Answer.TAKES -> RowPlace(line.place.name, res.getString(R.string.settings_scope_now, copy!!.text(res, line.place, line.key, line.held, item.value)), false) { give(listOf(line)) }
                        ScopeCopy.Answer.SAME -> RowPlace(line.place.name, text, true, null)
                        ScopeCopy.Answer.REFUSES -> RowPlace(res.getString(R.string.settings_scope_refuses, line.place.name, text), null, false, null)
                    }
                })
        }
    })

    private fun copyable(item: SettingsItem): Boolean = shown.size > 1 && item.enabled && SettingScopes.of(item.key, side) == SettingScopes.Scope.OWN &&
        (item.value is RowValue.Toggle || item.value is RowValue.Choice || item.value is RowValue.Slider)

    private fun lines(item: SettingsItem): List<ScopeCopy.Line> = setting(item.key).let { key -> stored(key)?.let { copy?.lines(key, place, it) }.orEmpty() }

    /** The setting behind a row in a second place. */
    private fun setting(key: String): String = GeranosPrefs.PLACES[key] ?: key

    private fun stored(key: String): Any? = values[key] ?: PsPrefs.DEFAULTS[key] ?: profiles.catalog.all.firstOrNull { it.key == key }?.default
}

/** The [SettingsScopes] of the screen's rows; the other platforms' settings are read once, and again for another profile. */
@Composable
internal fun rememberSettingsScopes(side: PlatformSide, all: List<SettingsItem>, values: Map<String, *>, profiles: ProfileStore, profile: String?, ps5: Boolean?): SettingsScopes {
    val context = LocalContext.current
    val res = textResources()
    val shell = LocalShell.current
    val caps = rememberCapabilities()
    val copy = remember(profiles, profile, caps, res, ps5) { if (PlatformSide.shown.size > 1) ScopeCopy.of(context, profiles, res, caps, ps5 = ps5) else null }
    DisposableEffect(copy) { onDispose { copy?.close() } }
    return SettingsScopes(res, shell, side, all, values, profiles, copy, ps5 = ps5 ?: true)
}

/** [line] under a row's name in its help. */
@Composable
internal fun ScopeSentence(line: ScopeLine, size: Int) {
    val colors = LocalDelosColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
        Symbol(line.scope.icon, (size + 6).tpx, if (line.scope.global) colors.accentText else colors.text2)
        GlyphTextView(listOfNotNull(line.text, line.hold).joinToString(" "),
            TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = size.tpx, lineHeight = 1.45.em))
    }
}

/** [line] on the companion screen, which has no button to hold. */
internal fun ScopeLine.source(res: ShellText): HelpSource = HelpSource(false, scope.icon, res.getString(scope.label), text, "", "")
