package com.limelight.shell.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.limelight.R
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.data.Playtime
import com.limelight.shell.data.PlaytimeFormat
import com.limelight.shell.data.PlaytimeStore
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.MarqueeContent
import com.limelight.shell.ui.fixedTpx
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx

/** How much of the stat block fits the width it is given, in the order it gives up text; [SCROLL] is the last resort. */
internal enum class PlaytimeFit {
    /** Streaming time, divider and last streamed. */
    FULL,

    /** Streaming time with the full unit ("20.4 hours") alone. */
    STAT_ONLY,

    /** Streaming time with the short unit ("20.4 h") alone. */
    SHORT,

    /** Not even that fits: the short form scrolls with a fade at its end. */
    SCROLL;

    companion object {
        /**
         * The first form whose [width] (pixels) is at most [available]; the block never shrinks. A shorter form's width is asked for only
         * when the longer one does not fit: each is a composed row of texts, and Home picks one at every focus move.
         */
        inline fun pick(available: Int, width: (PlaytimeFit) -> Int): PlaytimeFit = when {
            width(FULL) <= available -> FULL
            width(STAT_ONLY) <= available -> STAT_ONLY
            width(SHORT) <= available -> SHORT
            else -> SCROLL
        }
    }
}

/** The texts of one stat block in the current language. */
internal class PlaytimeTexts(
    val eyebrowTime: String,
    val eyebrowLast: String,
    val full: PlaytimeFormat.Parts,
    val short: PlaytimeFormat.Parts,
    val last: String,
)

/** Reads the focused app's streaming time (docs/GUI.md): again whenever time is added, the profile changes or the shell resumes after a stream. */
@Composable
internal fun rememberPlaytime(profiles: ProfileStore, pcUuid: String, appId: Int, resumes: Int): Playtime {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { PlaytimeStore(context) }
    val changes by store.changes.collectAsState()
    // The same profile the stream window files its time under (ProfileStore.currentId)
    val current by profiles.profiles.collectAsState()
    return remember(store, current, pcUuid, appId, changes, resumes) {
        store.playtime(ProfileStore.currentId(context), pcUuid, appId)
    }
}

/** Counts the shell's resumes: the stat block's relative day is worked out again (a stream ended, or a new day began). */
@Composable
internal fun rememberResumes(): Int {
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    return resumes
}

/** The texts of the stat block for [playtime] in the current language; worked out again when it changes, on a resume and on a language change. */
@Composable
internal fun rememberPlaytimeTexts(playtime: Playtime, resumes: Int): PlaytimeTexts {
    // textResources() reads the configuration, so a language change recomposes this; the locale is that of the same resources the strings come from
    val config = LocalConfiguration.current
    val res = textResources()
    return remember(playtime, resumes, config) {
        val locale = PlaytimeFormat.localeOf(res)
        PlaytimeTexts(
            // Upper-cased in the locale (a Turkish i becomes İ)
            res.getString(R.string.playtime_eyebrow_time).uppercase(locale),
            res.getString(R.string.playtime_eyebrow_last).uppercase(locale),
            PlaytimeFormat.parts(res, playtime.totalMillis),
            PlaytimeFormat.parts(res, playtime.totalMillis, short = true),
            LastStreamed.format(res, playtime.lastStreamedMillis),
        )
    }
}

/**
 * The streaming-time stat block (prototype B of issue #85): the small caps eyebrow STREAMING TIME in the accent color over the
 * amount (big number, smaller unit), a thin divider, then LAST STREAMED over its relative day. Not focusable, no action. Always shown,
 * also for an app never streamed ("0 hours", "Never"). Its height is [HomeCompact.blockHeight] whatever is shown. This standalone form (the
 * block above the badges on a very narrow stage; the info row, [InfoBar], places the block itself) never shrinks: it gives up the
 * last-streamed column, then the unit's long form ([PlaytimeFit]), and only then scrolls ([MarqueeContent]).
 */
@Composable
internal fun StreamingTimeBlock(playtime: Playtime, resumes: Int, modifier: Modifier = Modifier) {
    val texts = rememberPlaytimeTexts(playtime, resumes)
    val height = HomeCompact.blockHeight.px
    val scrollKey = texts.full.number + texts.short.unit + texts.last
    SubcomposeLayout(modifier) { constraints ->
        val available = constraints.maxWidth
        lateinit var form: Placeable
        val fit = PlaytimeFit.pick(available) { fit ->
            form = subcompose(fit) { StatRow(texts, fit, height) }.first().measure(Constraints())
            form.width
        }
        val shown = if (fit == PlaytimeFit.SCROLL) {
            subcompose(fit) { MarqueeContent(scrollKey, Modifier.height(height)) { StatRow(texts, PlaytimeFit.SHORT, height) } }
                .first().measure(Constraints(maxWidth = available))
        } else form
        layout(shown.width, shown.height) { shown.place(0, 0) }
    }
}

@Composable
internal fun StatRow(texts: PlaytimeTexts, fit: PlaytimeFit, height: Dp) {
    val colors = LocalDelosColors.current
    Row(
        Modifier.height(height),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP.px),
    ) {
        val parts = if (fit == PlaytimeFit.SHORT) texts.short else texts.full
        Column(Modifier.height(height), verticalArrangement = Arrangement.Center) {
            Eyebrow(texts.eyebrowTime, colors.accentText)
            Row(Modifier.height(StatLines.value.px), horizontalArrangement = Arrangement.spacedBy(8.px)) {
                BasicText(
                    parts.number, Modifier.alignByBaseline(),
                    style = valueStyle(colors.text, 31, FontWeight.Bold),
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                )
                BasicText(
                    parts.unit, Modifier.alignByBaseline(),
                    style = valueStyle(colors.text2, 21, FontWeight.SemiBold),
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                )
            }
        }
        if (fit == PlaytimeFit.FULL) {
            StatDivider()
            Column(Modifier.height(height), verticalArrangement = Arrangement.Center) {
                Eyebrow(texts.eyebrowLast, colors.text3)
                Box(Modifier.height(StatLines.value.px), contentAlignment = Alignment.CenterStart) {
                    BasicText(texts.last, style = valueStyle(colors.text2, 24, FontWeight.SemiBold), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                }
            }
        }
    }
}

/** The eyebrows' size; raised to the device's smallest text, except where that does not fit ([sideMenuEyebrow] gives the size then). */
internal const val EYEBROW_SIZE = 14f

/** Half the height of Figtree's capitals, a share of the text's size. */
private const val CAP_HALF = .35f

/** The small caps label over a stat; [shadow] is the block's own over the art (none on a card, the side menu's). */
@Composable
internal fun Eyebrow(text: String, color: Color, shadow: Shadow? = headerShadow(), size: Float? = null) {
    BasicText(
        text,
        style = eyebrowStyle(color, shadow, size),
        // The line keeps its height, the block's, also where the device's smallest text raises the capitals: they fill it
        // and rise over it by what their lower half gains, so the air to the value stays the design's
        modifier = Modifier.padding(end = eyebrowTrail().px).offset(y = ((EYEBROW_SIZE - (size ?: LocalStage.current.textPx(EYEBROW_SIZE))) * CAP_HALF).px)
            .height(StatLines.eyebrow.px).wrapContentHeight(unbounded = true),
        maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
    )
}

@Composable
internal fun eyebrowStyle(color: Color, shadow: Shadow? = headerShadow(), size: Float? = null) = TextStyle(
    color = color, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = size?.fixedTpx ?: EYEBROW_SIZE.tpx, letterSpacing = .16.em, shadow = shadow,
)

/** The room after an eyebrow, stage pixels: its letter spacing trails the last letter. */
@Composable
internal fun eyebrowTrail(): Float = EYEBROW_TRAIL

@Composable
internal fun valueStyle(color: Color, size: Int, weight: FontWeight, shadow: Shadow? = headerShadow()) = TextStyle(
    color = color, fontFamily = Figtree, fontWeight = weight, fontSize = size.tpx, fontFeatureSettings = "tnum", shadow = shadow,
    lineHeight = StatLines.value.fixedTpx,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * The thin bar between the block's two columns: 2 px wide, [StatLines.bar] high, the accent at 70 % in the middle and fading to
 * transparent over [BAR_FADE] of its length at the top and at the bottom. It is centred on the block's content by its row.
 */
@Composable
internal fun StatDivider() {
    val solid = LocalDelosColors.current.accent.copy(alpha = .7f)
    val brush = Brush.verticalGradient(0f to Color.Transparent, BAR_FADE to solid, 1f - BAR_FADE to solid, 1f to Color.Transparent)
    Box(Modifier.width(2.px).height(StatLines.bar.px).clip(CircleShape).background(brush))
}

private const val BAR_FADE = .22f

/** The air between the block's columns and their divider. */
internal const val COLUMN_GAP = 22f

/** The letter spacing (0.16 em of 13) that Compose leaves out after the last letter of an eyebrow: the column's width includes it, so the air to the next element is the full gap. */
private const val EYEBROW_TRAIL = 2.1f
