package com.limelight.shell.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.limelight.shell.data.Playtime
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.MarqueeContent
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.px
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/**
 * A length a layout measures (the badges' x after the stat block, the title box's width beside the info row) that glides to each new value
 * on the geometry spring ([Motion.GEO_STIFFNESS], [Motion.GEO_DAMPING]) when the game changes, from wherever it is; without [animate]
 * (reduced motion, or a layout that does not move) it is simply the measured value. Home prototype `build/home-info-proto`.
 */
@Stable
internal class InfoGlide(private val animate: Boolean) {
    /** The last measured value (plain: only [run] observes [target]). */
    var measured = Float.NaN
        private set
    private val target = mutableFloatStateOf(Float.NaN)
    private val value = Animatable(0f)
    private var started = false

    /** The value to lay out with now for a layout that measured [to]; it becomes the new target. */
    fun follow(to: Float): Float {
        if (to != measured) {
            measured = to
            target.floatValue = to
        }
        return now(to)
    }

    /** The value to lay out with now; [fallback] before the first target has arrived. A layout that is leaving reads it without driving it. */
    fun now(fallback: Float): Float = if (!animate || !started) fallback else value.value

    suspend fun run() {
        if (!animate) return
        snapshotFlow { target.floatValue }.collectLatest { to ->
            if (to.isNaN()) return@collectLatest
            if (!started) {
                value.snapTo(to)
                started = true
            } else value.animateTo(to, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .5f))
        }
    }
}

@Composable
internal fun rememberInfoGlide(animate: Boolean): InfoGlide {
    val glide = remember(animate) { InfoGlide(animate) }
    LaunchedEffect(glide) { glide.run() }
    return glide
}

/**
 * The element is as wide as [glide] says (it glides to its measured width), so what follows it in a row moves with it; while it is narrower
 * than its content (growing) the content is cut at its right edge, never at the others, so it never runs under what follows.
 */
internal fun Modifier.glideWidth(glide: InfoGlide): Modifier = this
    .drawWithContent {
        if (size.width < glide.measured - .5f) clipRect(left = -CLIP_FREE, top = -CLIP_FREE, right = size.width, bottom = size.height + CLIP_FREE) { this@drawWithContent.drawContent() }
        else drawContent()
    }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val width = glide.follow(placeable.width.toFloat()).roundToInt().coerceIn(0, constraints.maxWidth)
        layout(width, placeable.height) { placeable.place(0, 0) }
    }

private const val CLIP_FREE = 10_000f

/** What [InfoBar] does with the badges next to the block: they keep their natural width, or scroll in the room the block and its gap leave. */
internal enum class BadgesFit {
    NATURAL, SCROLL;

    companion object {
        /** The badges [natural] wide stay as they are when they fit in [room] (the width right of the block and its gap), else they scroll. */
        fun pick(natural: Int, room: Int): BadgesFit = if (natural <= room) NATURAL else SCROLL
    }
}

/**
 * The info row under the title: the streaming-time block at its start, in its full form, its left edge on the logo's; then
 * [HomeCompact.BLOCK_GAP_X] of air (no divider) and the badges (the [facts], then a divider and the [tags]). The block is fixed; the badges are
 * the flexible part: they never wrap and take the width right of that gap up to the row's right edge, and when they do not fit there they
 * scroll in it with the edge fade of [MarqueeContent], which works against the gap. Only when the whole row is too
 * narrow for that ([above], decided by [HomeCompact.blockAbove] together with the layout's height) the block stands above the badges. If
 * the block would still leave the badges less than [HomeCompact.MIN_BADGES_WIDTH] (a longer text than the layout allows for), the block
 * shortens ([PlaytimeFit]) as a safety net. The badges are centred on the block as a whole; the row's height ([HomeCompact.infoHeight]) is the block's.
 * [badgesX] glides the badges to their new x when the block's width changes with the game; the row that [drives] it sets where it goes, a
 * row that is fading out follows it. [badgesAlpha], read while placing: the badges' opacity while they fade in (metadata that arrived late).
 */
@Composable
internal fun InfoBar(
    playtime: Playtime,
    resumes: Int,
    above: Boolean,
    hasFacts: Boolean,
    hasTags: Boolean,
    tags: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    badgesX: InfoGlide? = null,
    drives: Boolean = true,
    badgesAlpha: (() -> Float)? = null,
    facts: @Composable () -> Unit,
) {
    val texts = rememberPlaytimeTexts(playtime, resumes)
    val height = HomeCompact.infoHeight(above).px
    val blockHeight = HomeCompact.blockHeight.px
    val gap = HomeCompact.BLOCK_GAP_X.px
    val minBadges = HomeCompact.MIN_BADGES_WIDTH.px
    val aboveGap = HomeCompact.BLOCK_ABOVE_GAP.px
    val hasBadges = hasFacts || hasTags
    val badges: @Composable () -> Unit = { Badges(hasFacts, hasTags, tags, facts) }
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val rowHeight = height.roundToPx()
        val natural = if (hasBadges) subcompose("badges", badges).first().measure(Constraints()) else null
        if (above) {
            val block = subcompose("block") { StreamingTimeBlock(playtime, resumes) }.first().measure(Constraints(maxWidth = width))
            val shown = natural?.let { placed ->
                if (BadgesFit.pick(placed.width, width) == BadgesFit.NATURAL) placed
                else subcompose("scroll") { MarqueeContent(Unit, Modifier, true, bounce = true, badges) }.first().measure(Constraints(minWidth = width, maxWidth = width))
            }
            layout(width, rowHeight) {
                block.place(0, 0)
                shown?.let { placeBadges(it, 0, rowHeight - it.height, badgesAlpha) }
            }
        } else {
            val forms = listOf(PlaytimeFit.FULL, PlaytimeFit.STAT_ONLY, PlaytimeFit.SHORT).associateWith { fit ->
                subcompose(fit) { StatRow(texts, fit, blockHeight) }.first().measure(Constraints())
            }
            // The air between the block and the first pill
            val between = if (hasBadges) gap.roundToPx() else 0
            val leastBadges = if (hasBadges) minBadges.roundToPx() else 0
            // The block is full; it shortens only when even then the badges would keep less than their least room
            val fit = PlaytimeFit.pick(
                forms.getValue(PlaytimeFit.FULL).width, forms.getValue(PlaytimeFit.STAT_ONLY).width,
                forms.getValue(PlaytimeFit.SHORT).width, width - between - leastBadges,
            ).let { if (it == PlaytimeFit.SCROLL) PlaytimeFit.SHORT else it }
            val block = forms.getValue(fit)
            val room = (width - block.width - between).coerceAtLeast(0)
            val shown = natural?.let { placed ->
                if (BadgesFit.pick(placed.width, room) == BadgesFit.NATURAL) placed
                else subcompose("scroll") { MarqueeContent(Unit, Modifier, true, bounce = true, badges) }.first().measure(Constraints(minWidth = room, maxWidth = room))
            }
            layout(width, rowHeight) {
                block.place(0, (rowHeight - block.height) / 2)
                val x = (block.width + between).toFloat()
                val shownX = badgesX?.let { if (drives) it.follow(x) else it.now(x) } ?: x
                shown?.let { placeBadges(it, shownX.roundToInt(), (rowHeight - it.height) / 2, badgesAlpha) }
            }
        }
    }
}

/** The [badges] at [x], [y]; in a layer of their own only while [alpha] fades them. */
private fun androidx.compose.ui.layout.Placeable.PlacementScope.placeBadges(
    badges: androidx.compose.ui.layout.Placeable, x: Int, y: Int, alpha: (() -> Float)?,
) {
    if (alpha == null) badges.place(x, y) else badges.placeWithLayer(x, y) { this.alpha = alpha() }
}

/** The pills in one line: the facts, a thin divider and the tag pills, 12 px apart; the divider has 16 px each side. */
@Composable
private fun Badges(hasFacts: Boolean, hasTags: Boolean, tags: @Composable () -> Unit, facts: @Composable () -> Unit) {
    val colors = LocalDelosColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
        facts()
        if (hasTags) {
            // Clearly visible but light: a short rounded bar in the dim text color
            if (hasFacts) Box(Modifier.padding(horizontal = 4.px).width(2.px).height(28.px).clip(CircleShape).background(colors.text3.copy(alpha = .55f)))
            Row(horizontalArrangement = Arrangement.spacedBy(12.px)) { tags() }
        }
    }
}
