package com.limelight.shell.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.companion.HelpSource
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.ControlsPages
import com.limelight.shell.settings.SettingScopes
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.ValueScope
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx

/** What the help says of whose value a row holds: its [scope]'s mark before the [text]. */
@Immutable
internal data class ScopeLine(val scope: ValueScope, val text: String)

/** The platforms [sides] as one phrase. */
internal fun platformNames(res: ShellText, sides: List<PlatformSide>): String = joined(res, sides.map { res.getString(it.label) })

private fun joined(res: ShellText, names: List<String>): String = when (names.size) {
    2 -> res.getString(R.string.settings_scope_two, names[0], names[1])
    3 -> res.getString(R.string.settings_scope_three, names[0], names[1], names[2])
    else -> names.firstOrNull().orEmpty()
}

/**
 * Whose values the rows [all] of the settings of [side] hold: the badges behind their names and the sentence in their help ([SettingScopes]).
 * [hidden]: the rows this device shows nowhere. An app with one platform says nothing of it.
 */
internal class SettingsScopes(
    private val res: ShellText, private val side: PlatformSide, private val all: List<SettingsItem>, private val shown: List<PlatformSide> = PlatformSide.shown,
    private val hidden: Set<String> = emptySet(),
) {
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
                val others = SettingScopes.others(setting(item.key), side).filter { it in shown && SettingScopes.keyOn(setting(item.key), it) !in hidden }
                val only = res.getString(R.string.settings_scope_only_for, name)
                when {
                    others.isEmpty() -> ScopeLine(own, if (fact) res.getString(R.string.settings_scope_only_in, name) else "$only ${res.getString(R.string.settings_scope_nowhere_else)}")
                    fact -> ScopeLine(own, only)
                    else -> ScopeLine(own, only + " " + res.getString(if (others.size > 1) R.string.settings_scope_have_own else R.string.settings_scope_has_own, platformNames(res, others)))
                }
            }
        }
    }

    /** The setting behind a row in a second place. */
    private fun setting(key: String): String = GeranosPrefs.PLACES[key] ?: key
}

/** The [SettingsScopes] of the screen's rows. */
@Composable
internal fun rememberSettingsScopes(side: PlatformSide, all: List<SettingsItem>): SettingsScopes =
    SettingsScopes(textResources(), side, all, hidden = rememberCapabilities()?.hidden.orEmpty())

/** [line] under a row's name in its help. */
@Composable
internal fun ScopeSentence(line: ScopeLine, size: Int) {
    val colors = LocalDelosColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
        Symbol(line.scope.icon, (size + 6).tpx, if (line.scope.global) colors.accentText else colors.text2)
        BasicText(line.text,
            style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = size.tpx, lineHeight = 1.45.em))
    }
}

/** [line] on the companion screen. */
internal fun ScopeLine.source(res: ShellText): HelpSource = HelpSource(false, scope.icon, res.getString(scope.label), text, "", "")
