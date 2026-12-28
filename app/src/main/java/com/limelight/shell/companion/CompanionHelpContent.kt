package com.limelight.shell.companion

import com.limelight.shell.side.PlatformSide
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.settings.ImpactLevel
import com.limelight.shell.settings.SettingImpact
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.IMPACT_AXES
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LowRed
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.levels
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/**
 * The settings help on the second panel (docs/DUAL_SCREEN.md, "Settings help"): the description of the focused row. It follows the focus live (the update of
 * one row, like a value that changed, keeps its key and does not turn the page) and tells [CompanionSession] that a real window shows it, which is what makes
 * the main screen give its description's room to the list.
 *
 * Top to bottom: a box with the row's icon and title, where a per-game value comes from, the description and, for the rows that have one, the palette, the
 * background preview or the debug details; a box with what the row is set to; the three facts of what that costs.
 */
internal data class SettingsHelpPage(val help: CompanionHelp) : CompanionPage {
    override val key: String get() = "help/${help.identity}"
    override val side: PlatformSide get() = help.side

    @Composable
    override fun Content() = CompanionFullPage {
        CompanionBox(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().padding(horizontal = PAD.px, vertical = 30.px), verticalArrangement = Arrangement.spacedBy(24.px)) {
                HelpHeading(help.icon, help.title)
                help.source?.let { SourceLine(it) }
                val lines = HelpFit.bodyLines(help)
                // The description has the box to itself, or shares it with what the row shows of itself
                CompanionProse(
                    HelpFit.prepare(help.body), help.short.orEmpty(), if (lines == Int.MAX_VALUE) Modifier.weight(1f) else Modifier,
                    sizes = HelpFit.BODY_SIZES, maxLines = lines, color = if (help.notice) LowRed else LocalDelosColors.current.text2,
                )
                if (help.swatches.isNotEmpty()) {
                    Swatches(help.swatches)
                    Box(Modifier.weight(1f))
                }
                help.backdrop?.let { BackdropPreview(it, Modifier.weight(1f)) }
                help.details?.let { Details(it, Modifier.weight(1f)) }
                // The description needs the lowest panels' height more than the word that nothing has to be saved
                val note = when {
                    help.unavailable -> R.string.settings_screen_unavailable
                    help.savedNote && LocalStage.current.stageHeight >= ROOMY -> R.string.settings_game_saved_note
                    else -> null
                }
                if (note != null) CompanionText(stringResource(note), 33, color = LocalDelosColors.current.text3, weight = FontWeight.Normal, maxLines = 2, lineHeight = 1.4f)
            }
        }
        help.value?.let { ValueBox(it) }
        help.impact?.let { ImpactFacts(it) }
    }
}

/** The side padding of the help's boxes. */
private const val PAD = 40

/** The sizes of "Now set to" and of the value. */
private const val VALUE_LABEL = 36
private const val VALUE = 40

/** A canvas this high has room for the note under the description. */
private const val ROOMY = 1000f

/** The icon and the row's title in one or two lines (`.h`). */
@Composable
private fun HelpHeading(icon: String, title: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 104.px), horizontalArrangement = Arrangement.spacedBy(24.px), verticalAlignment = Alignment.CenterVertically) {
        Symbol(icon, 62.tpx, LocalDelosColors.current.accentText, filled = true)
        CompanionText(title, 44, Modifier.weight(1f), maxLines = 2, lineHeight = 1.15f, display = true)
    }
}

/** What the row is set to (`.now`): the value at the end in the accent, no larger than the title above it (owner, 2026-12-23); a longer name or path keeps its end. */
@Composable
private fun ValueBox(value: String) {
    val colors = LocalDelosColors.current
    CompanionBox(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 112.px).padding(horizontal = PAD.px, vertical = 18.px), horizontalArrangement = Arrangement.spacedBy(32.px), verticalAlignment = Alignment.CenterVertically) {
            val fit = rememberTextFit()
            val label = stringResource(R.string.companion_shell_now_set)
            val width = pageWidth() - 2 * PAD - 32 - fit.at(VALUE_LABEL, weight = FontWeight.SemiBold).width(label) - 4
            val shown = remember(value, width, fit) { HelpFit.value(value, 2, width, fit.at(VALUE, weight = FontWeight.SemiBold)) }
            CompanionText(label, VALUE_LABEL, color = colors.text2)
            CompanionText(shown, VALUE, Modifier.weight(1f), color = colors.accent2Text, maxLines = 2, align = TextAlign.End)
        }
    }
}

/** What the current value costs, one fact per axis: an estimate in words, never a measurement. */
@Composable
private fun ImpactFacts(impact: SettingImpact) {
    CompanionFacts(IMPACT_AXES.zip(impact.levels()) { (axis, _), level -> CompanionFact(stringResource(axis), stringResource(loadWord(level))) }, Modifier.height(170.px))
}

private fun loadWord(level: ImpactLevel): Int = when (level) {
    ImpactLevel.NONE -> R.string.companion_shell_load_none
    ImpactLevel.LOW -> R.string.companion_shell_load_low
    ImpactLevel.MEDIUM -> R.string.companion_shell_load_medium
    ImpactLevel.HIGH -> R.string.companion_shell_load_high
}

/**
 * Where the value of a per-game row comes from: the bold title, violet while the value is custom for this game, and the sentence behind it, cut to two lines
 * at a sentence ([HelpFit.source]).
 */
@Composable
private fun SourceLine(source: HelpSource) {
    val colors = LocalDelosColors.current
    val fit = rememberTextFit()
    val width = pageWidth() - 2 * PAD - 44 - 18
    val view = remember(source, width, fit) { HelpFit.source(source, 2, width, fit.at(33, weight = FontWeight.SemiBold)) }
    val tint = if (source.custom) colors.accent3Text else colors.text
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.px), verticalAlignment = Alignment.CenterVertically) {
        Symbol(source.icon, 44.tpx, tint, filled = true)
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = tint, fontWeight = FontWeight.SemiBold)) { append(view.title) }
                append("  ")
                append(view.before)
                if (view.strong.isNotEmpty()) withStyle(SpanStyle(color = colors.text, fontWeight = FontWeight.SemiBold)) { append(view.strong) }
                append(view.after)
            },
            Modifier.weight(1f), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 33.tpx, lineHeight = 1.3.em), maxLines = 2,
        )
    }
}

/** The palette's colors side by side, each with its name. */
@Composable
private fun Swatches(swatches: List<HelpSwatch>) {
    Row(Modifier.fillMaxWidth().height(132.px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        swatches.forEach { swatch ->
            CompanionBox(Modifier.weight(1f).height(132.px), corner = 40, fill = LocalCompanionFills.current.tile) {
                Row(Modifier.align(Alignment.CenterStart).padding(horizontal = 28.px), horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.px).clip(CircleShape).background(swatch.color))
                    CompanionText(swatch.label, 34, maxLines = 2)
                }
            }
        }
    }
}

/**
 * The preview of the game background: the lens image (or the placeholder hues) at the opacity the setting has, in the 16:9 of a screen, as large as the
 * other blocks leave it.
 */
@Composable
private fun BackdropPreview(backdrop: HelpBackdrop, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * 16f / 9f)
        Box(Modifier.width(width).height(width * 9f / 16f).clip(RoundedCornerShape(34.px)).background(Color.Black), contentAlignment = Alignment.Center) {
            if (backdrop.active) Box(Modifier.fillMaxSize().graphicsLayer { alpha = backdrop.opacity }) {
                val image = backdrop.image
                if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else PlaceholderArt(backdrop.hue, backdrop.hue2, backdrop.icon, Modifier.fillMaxSize(), glyphSize = 160f)
            }
            CompanionText(backdrop.title, 34, Modifier.padding(horizontal = 24.px), maxLines = 2, align = TextAlign.Center)
        }
    }
}

/** The debug details in the monospace face, whole lines, and the count of those that did not fit. */
@Composable
private fun Details(text: String, modifier: Modifier) {
    val colors = LocalDelosColors.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val rows = ProseFit.capacity(maxHeight.units(), DETAIL_TEXT, DETAIL_LINE)
        val chars = HelpFit.charsPerRow(maxWidth.units(), DETAIL_TEXT)
        val view = remember(text, rows, chars) { HelpFit.details(text, rows, chars) }
        Column {
            if (view.text.isNotEmpty()) BasicText(view.text, style = TextStyle(color = colors.text2, fontFamily = FontFamily.Monospace, fontSize = DETAIL_TEXT.tpx, lineHeight = DETAIL_LINE.em))
            if (view.hidden > 0) CompanionText(pluralStringResource(R.plurals.companion_details_more, view.hidden, view.hidden), DETAIL_TEXT, color = colors.text3, weight = FontWeight.Normal, lineHeight = DETAIL_LINE)
        }
    }
}

private const val DETAIL_TEXT = 28
private const val DETAIL_LINE = 1.35f
