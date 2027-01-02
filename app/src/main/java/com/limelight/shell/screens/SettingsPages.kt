package com.limelight.shell.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.companion.settingValue
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.ControlsPages
import com.limelight.shell.settings.SettingsLayout as Layout
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.settings.SettingsPlace
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.ui.InsetGroup
import com.limelight.shell.ui.InsetGroupState
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.StagedRow
import com.limelight.shell.ui.insetRow
import com.limelight.shell.ui.px

/** The tab and the subpage whose rows a settings screen shows: what [TabTurn] turns. */
internal data class SettingsView<T>(val tab: T, val page: SettingsPage?)

/** The [TabTurn] of a settings screen to the [view] it is asked for: the tabs by their [place] in the row of [count], a subpage further on than its tab's entries. */
@Composable
internal fun <T> rememberSettingsTurn(place: (T) -> Int, count: Int, view: () -> SettingsView<T>): TabTurn<SettingsView<T>> =
    rememberTabTurn(view, { place(it.tab) }, count, depth = { if (it.page == null) 0 else 1 })

/** B while a subpage is open at [place]: [close] it instead of leaving the screen. */
@Composable
internal fun PageBack(place: SettingsPlace, close: () -> Unit) {
    val shell = LocalShell.current
    val now by rememberUpdatedState(close)
    if (place.page != null) DisposableEffect(shell) {
        val handler = { now() }
        shell.onPageBack = handler
        onDispose { if (shell.onPageBack === handler) shell.onPageBack = null }
    }
}

/**
 * What a settings screen lists of a tab's rows [all] ([key]): all of them for a tab without [pages]; else the entries ([entry]) of the pages
 * with a row, or the rows of the open [page], its advanced ones apart under their switch ([more]).
 */
internal class PagedRows<R>(
    all: List<R>, key: (R) -> String, pages: List<SettingsPage>, val page: SettingsPage?, open: Boolean, entry: (SettingsPage, List<R>) -> R, more: (List<R>) -> R,
) {
    /** The rows under the switch, whether they show or not. */
    val advanced: List<R> = if (page == null) emptyList() else all.filter { key(it) in page.advanced }

    /** The list's rows with its switch. */
    val list: List<R> = when {
        pages.isEmpty() -> all
        page == null -> pages.mapNotNull { one -> all.filter { key(it) in one.keys }.takeIf { it.isNotEmpty() }?.let { entry(one, it) } }
        else -> page.groups.flatMap { it.keys }.mapNotNull { row -> all.firstOrNull { key(it) == row } } + if (advanced.isEmpty()) emptyList() else listOf(more(advanced))
    }

    /** Every row of the place, for a help dock as high as the longest help. */
    val whole: List<R> = list + advanced

    /** The rows the focus walks. */
    val shown: List<R> = if (open) whole else list
}

/**
 * The rows of a settings list ([laidOut] of [rows]' list so far, [stagedRows]), each section under its [heading], the advanced ones in an inset group that
 * opens under their switch ([open]); [row] draws one. [focused]: the key of the row with the focus.
 */
@Composable
internal fun <R> ColumnScope.SettingsRows(
    rows: PagedRows<R>, key: (R) -> String, heading: (R) -> RowHeading?, open: Boolean, laidOut: IntState, focused: () -> String?, row: @Composable (R, Modifier) -> Unit,
) {
    var previous: RowHeading? = null
    var headings = 0
    // The section the focus is in is alive
    val alive = remember(rows) { derivedStateOf { focused()?.let { now -> rows.list.firstOrNull { key(it) == now } }?.let(heading) } }
    rows.list.forEachIndexed { at, item ->
        val id = key(item)
        val title = heading(item)
        if (title != null && title != previous) headings++.let { index ->
            key("section-${title.label}") { StagedRow(at, laidOut) { SettingsHeading(title, index) { alive.value == title } } }
        }
        previous = title
        key(id) {
            StagedRow(at, laidOut) {
                if (SettingsPage.isEntry(id)) row(item, Modifier.namesOpen(id))
                else if (id != SettingsPage.ADVANCED) row(item, Modifier)
                else Column {
                    row(item, Modifier)
                    val group = remember { InsetGroupState(open) }
                    val reduced = LocalReducedMotion.current
                    LaunchedEffect(group, open) { group.show(open, reduced) }
                    InsetGroup(group, Modifier.padding(top = ADVANCED_GAP.px)) {
                        rows.advanced.forEachIndexed { i, one -> key(key(one)) { row(one, Modifier.insetRow(group, i)) } }
                    }
                }
            }
        }
    }
}

/** While the entry [id] has the focus, the hint bar says that A opens it. */
@Composable
private fun Modifier.namesOpen(id: String): Modifier {
    val shell = LocalShell.current
    fun leave() { if (shell.pageEntry == id) shell.pageEntry = null }
    DisposableEffect(shell) { onDispose { leave() } }
    return onFocusChanged { if (it.hasFocus) shell.pageEntry = id else leave() }
}

/** From the switch to its group. */
private const val ADVANCED_GAP = 8f

/** The rows of [keys] that stand right under a heading ([heading]: a row's). */
internal fun firstOfSections(keys: List<String>, heading: (String) -> RowHeading?): Set<String> =
    keys.filterIndexedTo(HashSet()) { i, key -> heading(key).let { it != null && (i == 0 || it != heading(keys[i - 1])) } }

/** The heading of the row [key] in a tab: its section's. */
internal fun sectionHeading(res: ShellText, key: String): RowHeading? = Layout.section(key)?.let { RowHeading(res.getString(it.title), Layout.icon(it.title)) }

/** The heading of the row [key] on [page]. */
internal fun pageHeading(res: ShellText, page: SettingsPage, key: String): RowHeading? = page.heading(key)?.let { RowHeading(res.getString(it), Layout.icon(it)) }

/** Where the row [key] stands inside its tab, for the search: its page and whether it is one of the advanced rows; null outside [pages]. */
internal fun pageWay(res: ShellText, pages: List<SettingsPage>, key: String): String? = pages.firstOrNull { key in it.keys }?.let { page ->
    dotJoin(res, res.getString(page.label), if (key in page.advanced) res.getString(R.string.debug_advanced_label) else null)
}

/** An entry's help: what its page holds and its [line]. */
internal fun pageHelp(res: ShellText, page: SettingsPage, line: String): String =
    listOfNotNull(res.getString(page.help), line.takeIf { it.isNotEmpty() }?.let { res.getString(R.string.settings_page_now, it) }).joinToString("\n\n")

/** The help of the switch over the advanced rows [names]. */
internal fun advancedHelp(res: ShellText, names: List<String>): String = (listOf(res.getString(R.string.settings_page_advanced_help)) + names).joinToString("\n")

/** What the switch says under its name. */
internal fun advancedLine(names: List<String>): String = names.joinToString(", ")

/** The one or two values a player asks for first on [page], for its entry's second line; [value]: a row's, null where the device has no such row. */
internal fun pageLine(res: ShellText, page: SettingsPage, value: (key: String) -> RowValue?): String {
    // German keeps its capitals; elsewhere a value inside a sentence starts small
    val small = res.configuration.locales[0].let { locale -> { text: String -> if (locale.language == "de") text else text.replaceFirstChar { it.lowercase(locale) } } }
    fun text(key: String): String? = settingValue(res, value(key))
    fun on(key: String): Boolean? = (value(key) as? RowValue.Toggle)?.on
    fun part(name: Int, key: String): String? = text(key)?.let { res.getString(name, small(it)) }
    val device = { key: String -> part(R.string.settings_page_line_device, key) }
    val parts: List<String?> = when (page.id) {
        ControlsPages.GAMEPAD -> listOf(part(R.string.settings_page_line_dead_zone, "seekbar_deadzone"),
            on("checkbox_flip_face_buttons")?.let { res.getString(if (it) R.string.settings_page_line_buttons_swapped else R.string.settings_page_line_buttons) })
        ControlsPages.RUMBLE -> listOf(
            if (on("checkbox_enable_rumble") == false) part(R.string.settings_page_line_gamepad, "checkbox_enable_rumble")
            else listOfNotNull(text("controller_rumble_intensity"), text("list_rumble_feel")?.let(small)).takeIf { it.isNotEmpty() }
                ?.let { res.getString(R.string.settings_page_line_gamepad, it.joinToString(", ")) },
            device(PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING))
        ControlsPages.GYROSCOPE -> listOf(part(R.string.settings_page_line_gamepad, "checkbox_gamepad_motion_sensors"),
            part(R.string.settings_page_line_aiming, com.limelight.ps.PsPrefs.GYRO_AIM), device(PreferenceConfiguration.DEVICE_MOTION_PREF_STRING))
        ControlsPages.GERANOS -> listOf(text("checkbox_geranos"), text("list_geranos_layout")?.let(small), part(R.string.settings_page_line_size, "seekbar_geranos_scale"))
        ControlsPages.MOUSE -> listOf(part(R.string.settings_page_line_touch, "mouse_mode_list"), part(R.string.settings_page_line_trackpad, "seekbar_trackpad_sensitivity_x"))
            .takeIf { it.any { part -> part != null } } ?: listOf(part(R.string.settings_page_line_mouse, "checkbox_mouse_emulation"))
        ControlsPages.KEYBOARD -> listOf(
            on("checkbox_system_text_keyboard")?.let { res.getString(if (it) R.string.settings_page_line_keyboard_system else R.string.settings_page_line_keyboard_own) },
            on("checkbox_smart_clipboard_sync")?.let { res.getString(if (it) R.string.settings_page_line_clipboard_on else R.string.settings_page_line_clipboard_off) })
        ControlsPages.MENU -> return listOfNotNull("Select + Start", // l10n-ignore: the buttons' names
            (value("ui_stream_menu_buttons") as? RowValue.Choice)?.takeIf { it.selected != 0 }?.let { res.getString(R.string.settings_page_line_menu_buttons, it.label) },
            if (on("ui_stream_menu_swipe") == true) res.getString(R.string.settings_page_line_menu_swipe) else null).joinToString(" ")
        else -> emptyList()
    }
    return dotJoin(res, *parts.toTypedArray())
}
