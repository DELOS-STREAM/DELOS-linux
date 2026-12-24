package com.limelight.shell.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.limelight.R
import com.limelight.shell.data.Avatar
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.AvatarBadge
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px

/*
 * The companion pages of the screens that show a summary of the main display (docs/DUAL_SCREEN.md): the two filter sheets, the profile, the profile
 * being created and the first-run welcome. Everything here is immutable data the owning screen published; the touch button of the filter pages runs
 * the owner's own reset path. The artwork page is in CompanionArtworkPage.kt.
 */

/** What a filter sheet leaves: [Of] so many of all, [All] while no filter is set, [Some] when the total was never loaded (an artwork list). */
internal sealed interface FilterCount {
    data class Of(val shown: Int, val total: Int) : FilterCount
    data class All(val total: Int) : FilterCount
    data class Some(val shown: Int) : FilterCount
}

/** Which [FilterCount] tells [shown] of [total] while the filters are [active]; [total] null means it is not known (then only [shown] is said). */
internal fun filterCount(shown: Int, total: Int?, active: Boolean): FilterCount = when {
    !active -> FilterCount.All(total ?: shown)
    total != null -> FilterCount.Of(shown, total)
    else -> FilterCount.Some(shown)
}

/**
 * The summary of a filter sheet that is open on the main display: how many items match as one large number, and the [chips], the labels of the filters that
 * are set (the library's or the artwork tab's own, never both). [onReset] runs what the sheet's X runs, for THIS list only, and leaves the sheet open.
 */
@Immutable
internal data class FilterPage(
    val library: Boolean,
    val chips: List<String>,
    val count: FilterCount?,
    val unit: FilterUnit,
    val onReset: () -> Unit,
) : CompanionPage {
    override val key: String get() = if (library) "filter/library" else "filter/artwork"

    /** Wins over the screen under the sheet (the library, the artwork page): the sheet is what the user is changing. */
    override val priority: Int get() = PagePriority.MODAL

    @Composable
    override fun Content() = CompanionFullPage {
        val none = stringResource(R.string.companion_filter_none)
        val rows = messageChips(chips.ifEmpty { listOf(none) }, CHIP_ROWS, stringResource(R.string.companion_filter_more))
        val told = count?.let { filterCountText(it, unit) }
        if (told == null) MessageBox(
            stringResource(if (library) R.string.companion_filter_library_title else R.string.companion_filter_art_title), null, Symbols.FILTER, extraHeight = chipsHeight(rows.size),
        ) { MessageChips(rows) }
        else CompanionBox(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().padding(horizontal = MessageFit.PAD_X.px, vertical = MessageFit.PAD_Y.px), Arrangement.spacedBy(MessageFit.GAP.px, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                CompanionText(told.first.toString(), 230, lineHeight = 1f, display = true)
                CompanionText(told.second, MessageFit.TEXT, color = LocalDelosColors.current.text2, weight = FontWeight.Normal, maxLines = 2, align = TextAlign.Center, lineHeight = MessageFit.TEXT_LINE)
                MessageChips(rows)
            }
        }
        CompanionActions(listOf(CompanionAction(stringResource(R.string.filters_art_reset), Symbols.CLOSE, onReset, primary = chips.isNotEmpty(), enabled = chips.isNotEmpty())))
    }

    private companion object {
        /** The rows of chips; what does not fit them is counted ("+2"). */
        const val CHIP_ROWS = 2
    }
}

/** What the sheet counts: the games of the library or the images of an artwork tab. */
internal enum class FilterUnit { GAMES, IMAGES }

/** The number that is shown large and the words that follow it. */
@Composable
private fun filterCountText(count: FilterCount, unit: FilterUnit): Pair<Int, String> {
    val apps = unit == FilterUnit.GAMES
    return when (count) {
        is FilterCount.Of -> count.shown to pluralStringResource(if (apps) R.plurals.companion_shell_match_apps else R.plurals.companion_shell_match_images, count.shown, count.total)
        is FilterCount.All -> count.total to pluralStringResource(if (apps) R.plurals.companion_shell_all_apps else R.plurals.companion_shell_all_images, count.total)
        is FilterCount.Some -> count.shown to pluralStringResource(R.plurals.companion_shell_some_images, count.shown)
    }
}

/** The number of settings that differ from the catalog's defaults in [all] (a profile's stored preferences); [defaults] maps a setting's key to its default. */
internal fun customSettingCount(all: Map<String, *>, defaults: Map<String, Any?>): Int =
    defaults.count { (key, default) -> all.containsKey(key) && all[key].toString() != default.toString() }

/**
 * The current profile (docs/DUAL_SCREEN.md): the avatar and name, how many settings and per-game overrides it holds (null while they are being counted,
 * or unknown) and the default PC if one is set. Read-only: edits stay on the main display.
 */
@Immutable
internal data class ProfilePage(val name: String, val look: Avatar, val settings: Int?, val overrides: Int?, val defaultPc: String?) : CompanionPage {
    override val key: String get() = "profile"

    @Composable
    override fun Content() = CompanionFullPage {
        ProfileHead(name, look, stringResource(R.string.companion_profile_current))
        val numbers = listOfNotNull(
            settings?.let { CompanionFact(stringResource(R.string.companion_shell_fact_settings), it.toString(), big = true) },
            overrides?.let { CompanionFact(stringResource(R.string.companion_shell_fact_apps), it.toString(), big = true) },
        )
        if (numbers.isNotEmpty()) CompanionFacts(numbers, Modifier.weight(1f), columns = 2)
        if (defaultPc != null) CompanionFacts(listOf(CompanionFact(stringResource(R.string.pc_flags_default), defaultPc)), Modifier.weight(1f), columns = 1)
    }
}

@Composable
private fun ProfileHead(name: String, look: Avatar, line: String) =
    PageHead(name, stringResource(R.string.companion_screen_profile), line) { AvatarBadge(look, ROUND.toFloat(), ROUND / 2f) }

/** The profile being created or edited, as it is typed on the main display (a draft: nothing is saved). */
@Immutable
internal data class CreateProfilePage(val name: String, val look: Avatar) : CompanionPage {
    override val key: String get() = "create-profile"

    @Composable
    override fun Content() = CompanionFullPage {
        ProfileHead(name.trim().ifEmpty { stringResource(R.string.firstrun_create_name_placeholder) }, look, stringResource(R.string.companion_create_draft))
        MessageBox(
            stringResource(R.string.companion_screen_create_profile), stringResource(R.string.companion_create_choose) + "\n" + stringResource(R.string.companion_create_no_account), Symbols.ACCOUNT_CIRCLE,
        )
    }
}

/** The first run's welcome: what the second display is for, and the one step to take on the main display. */
@Immutable
internal data object BootPage : CompanionPage {
    override val key: String get() = "boot"

    @Composable
    override fun Content() = CompanionFullPage {
        MessageBox(stringResource(R.string.companion_screen_boot), stringResource(R.string.companion_boot_text), Symbols.WAVING_HAND, short = stringResource(R.string.companion_purpose_boot))
    }
}
