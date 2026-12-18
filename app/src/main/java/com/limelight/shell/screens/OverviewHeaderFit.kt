package com.limelight.shell.screens

import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import kotlin.math.max
import kotlin.math.min

/**
 * The game overview's header (audit P1 #9, owner 2026-12-15: prototype `build/audit-protos/overview` variant C "essentials first").
 * [TODAY]: the cover beside the eyebrow, title, tags, ratings, Play + App settings and the stat row, 150 px from the sides. [C]: sides
 * 72; the cover (scaled, L7) beside eyebrow, title, tags and Play + App settings, the whole header and the cue in the first screen; the
 * ratings and the stat row open the page as the glance strip. [C2]: the shortest stages; the tags move to the glance strip too, no cue.
 * [TABLET] (owner, 2026-12-18, #306; prototype `build/tablet-proto/gameinfo.html`, B "Header and gallery"): today's header with the cover
 * grown by the room share, then About and the media gallery side by side on the first page ([OverviewBand]).
 */
internal enum class OverviewHeaderLayout { TABLET, TODAY, C, C2 }

/**
 * What the header needs (stage px, as Compose measures it): [buttons] Play + App settings with their gap, [ratings] the ratings row,
 * [titleWord] the title's longest word, [header] today's column height at a column width, [columnC] / [columnC2] C's and C2's column
 * height at a column width, [buttonsRoundSettings] Play + the round App settings, [cue] the cue's room under the header (its gaps included).
 */
internal data class OverviewHeaderNeed(
    val buttons: Float,
    val ratings: Float,
    val titleWord: Float,
    val header: (Float) -> Float,
    val columnC: (Float) -> Float,
    val columnC2: (Float) -> Float,
    val buttonsRoundSettings: Float,
    val cue: Float,
)

/**
 * The tablet's band under the header (layout [OverviewHeaderLayout.TABLET]): About [about] wide at the start, [OverviewSize.BAND_COLUMNS_GAP]
 * from the gallery at the end: a [still] × [stillHeight] 16:9 picture and, [stillGap] under it, [thumbs] thumbnails [thumb] × [thumbHeight]
 * [thumbGap] apart (0: the still alone, where the room is short). The band starts [OverviewSize.BAND_GAP] under the header. Stage px.
 */
internal data class OverviewBand(
    val about: Float, val gallery: Float, val still: Float, val stillHeight: Float, val stillGap: Float,
    val thumbs: Int, val thumb: Float, val thumbHeight: Float, val thumbGap: Float,
)

/** The header's layout: its [side] margins, the cover's [cover] width × [coverHeight], the [column]'s width, App settings round. */
internal data class OverviewHeaderFit(
    val layout: OverviewHeaderLayout, val side: Float, val cover: Float, val coverHeight: Float, val column: Float, val roundSettings: Boolean,
    /** The tablet's About and gallery band; null in every other layout. */
    val band: OverviewBand? = null,
) {
    /** The compact sections (sides 72, About and Your streaming stacked where narrow, pictures × the compact scale) go with C. */
    val compact: Boolean get() = layout == OverviewHeaderLayout.C || layout == OverviewHeaderLayout.C2

    companion object {
        val Today = OverviewHeaderFit(OverviewHeaderLayout.TODAY, OverviewSize.SIDE, OverviewSize.COVER_W, OverviewSize.COVER_H,
            0f, roundSettings = false)
    }
}

internal object OverviewSize {
    const val SIDE = 150f
    const val COMPACT_SIDE = 72f
    const val COVER_W = 340f
    const val COVER_H = 510f
    const val COVER_GAP = 72f
    const val COMPACT_COVER_GAP = 40f
    /** The cover's least scale on a compact stage (L7). */
    const val COVER_MIN = .45f
    /** C's column never gets narrower than this. */
    const val COLUMN_MIN = 480f
    /** The round App settings button (C2 where the two buttons do not fit side by side). */
    const val ROUND_SETTINGS = 86f
    /** The header box: the stage less this, the cue 18 above its bottom. */
    const val HEADER_ROOM = 160f
    /** Compact sections: the facts card stacks under the summary below this summary width, Details keeps two columns of at least
     * [DETAILS_COLUMN_MIN], Your streaming stacks its three parts below [STREAMING_PART_MIN] each. */
    const val ABOUT_SUMMARY_MIN = 640f
    const val FACTS_W = 560f
    const val FACTS_STACKED_MAX = 760f
    const val ABOUT_GAP = 56f
    const val DETAILS_COLUMN_MIN = 380f
    const val DETAILS_GAP = 64f
    const val CARD_PAD = 40f
    const val STREAMING_PART_MIN = 420f
    const val STREAMING_GAP = 48f
    /** Tablet: the band's gap under the header, About's share of the band (beside the gallery, [BAND_COLUMNS_GAP] apart). */
    const val BAND_GAP = 56f
    const val ABOUT_SHARE = .55f
    const val BAND_COLUMNS_GAP = 64f
    /** Tablet: the gallery's thumbnails under the still, and the least share of the gallery's width they keep it before they drop. */
    const val THUMBS = 4
    const val GALLERY_MIN = .65f
    /** Tablet: the still alone is at least this high; lower, the tablet layout does not fit. */
    const val STILL_MIN = 240f
}

/**
 * The tablet's band (L12: smaller before a change): the gallery at its full width where the room under the header holds it, else
 * scaled down to [OverviewSize.GALLERY_MIN] of its width, else the still alone down to [OverviewSize.STILL_MIN] high; null where not even that fits
 * [room]. Gaps keep the focus air of the media tiles (L11).
 */
internal fun overviewBand(stageWidth: Float, room: Float): OverviewBand? = with(OverviewSize) {
    val width = stageWidth - 2 * SIDE - BAND_COLUMNS_GAP
    val about = width * ABOUT_SHARE
    val gallery = width - about
    val look = OverviewGaps.MEDIA.look
    val thumbGap = look.minGap(gallery / THUMBS)
    fun thumbs(still: Float) = (still - (THUMBS - 1) * thumbGap) / THUMBS
    val fullHeight = gallery * 9f / 16f
    val stillGap = look.minGap(fullHeight)
    val scale = min(1f, (room - stillGap) / (fullHeight + thumbs(gallery) * 9f / 16f))
    if (scale >= GALLERY_MIN) {
        // The still and its row of thumbnails scale together; the gaps keep their size
        var still = gallery * scale
        while (still > 0f && still * 9f / 16f + stillGap + thumbs(still) * 9f / 16f > room + .5f) still -= 1f
        val thumb = thumbs(still)
        return OverviewBand(about, gallery, still, still * 9f / 16f, stillGap, THUMBS, thumb, thumb * 9f / 16f, thumbGap)
    }
    val stillHeight = min(fullHeight, room)
    if (stillHeight < STILL_MIN) return null
    return OverviewBand(about, gallery, stillHeight * 16f / 9f, stillHeight, 0f, 0, 0f, 0f, 0f)
}

/**
 * The header on a stage [stageWidth] wide in a content area [areaHeight] high (stage px) for [need]: first the tablet's ([OverviewHeaderLayout.TABLET], on a
 * stage that is not [compact] with a content area clearly taller than the Odin's, [RoomShare.tablet]) where its column holds the buttons,
 * the ratings row and the title's longest word and its band fits under the header ([overviewBand]); then today while its column (the stage
 * less the sides, the cover and the gap) holds the buttons, the ratings row and the title's longest word and its header fits the area;
 * else C, then C2 (with the round App settings where Play and App settings do not fit side by side). The column fits with the gaps
 * around the focused buttons open ([OverviewGaps.HEADER_BREATH]: today above and below them, in C and C2 above them, the column's last part).
 */
internal fun overviewHeaderFit(stageWidth: Float, areaHeight: Float, need: OverviewHeaderNeed, compact: Boolean = false): OverviewHeaderFit = with(OverviewSize) {
    val breath = OverviewGaps.HEADER_BREATH
    fun columnHolds(column: Float) = column >= max(need.buttons, max(need.ratings, need.titleWord))
    // A tablet (its content area clearly taller than the Odin's): today's header with the cover × the room share, About and the gallery under it
    if (RoomShare.tablet(compact, areaHeight)) {
        val share = RoomShare.of(stageWidth, areaHeight, RoomShare.COVER_CAP)
        val cover = COVER_W * share
        val coverHeight = COVER_H * share
        val column = stageWidth - 2 * SIDE - cover - COVER_GAP
        val header = max(coverHeight, need.header(column) + 2 * breath)
        val band = overviewBand(stageWidth, areaHeight - need.cue - header - BAND_GAP)
        if (columnHolds(column) && band != null) {
            return OverviewHeaderFit(OverviewHeaderLayout.TABLET, SIDE, cover, coverHeight, column, roundSettings = false, band = band)
        }
    }
    val todayColumn = stageWidth - 2 * SIDE - COVER_W - COVER_GAP
    if (columnHolds(todayColumn) && max(COVER_H, need.header(todayColumn) + 2 * breath) + need.cue <= areaHeight) {
        return OverviewHeaderFit.Today.copy(column = todayColumn)
    }
    val width = stageWidth - 2 * COMPACT_SIDE
    fun build(layout: OverviewHeaderLayout): Pair<OverviewHeaderFit, Boolean> {
        val c2 = layout == OverviewHeaderLayout.C2
        val cueRoom = if (c2) 0f else need.cue
        // The cover: as tall as the first screen allows and the column needs, the column at least as wide as its widest row
        val most = max(COVER_H * COVER_MIN, min(COVER_H, areaHeight - cueRoom))
        val coverWidth = max(COVER_W * COVER_MIN, min(most * COVER_W / COVER_H, width - COMPACT_COVER_GAP - max(max(need.titleWord, need.buttons), COLUMN_MIN)))
        val column = width - coverWidth - COMPACT_COVER_GAP
        val columnHeight = if (c2) need.columnC2(column) else need.columnC(column)
        val coverHeight = max(COVER_H * COVER_MIN, min(coverWidth * COVER_H / COVER_W, columnHeight))
        val round = c2 && column < need.buttons
        val buttonsFit = column >= (if (round) need.buttonsRoundSettings else need.buttons)
        val fits = max(coverHeight, columnHeight + breath) + cueRoom <= areaHeight + .5f && buttonsFit
        return OverviewHeaderFit(layout, COMPACT_SIDE, coverHeight * COVER_W / COVER_H, coverHeight, column, round) to fits
    }
    val c = build(OverviewHeaderLayout.C)
    if (c.second) return c.first
    return build(OverviewHeaderLayout.C2).first
}

/**
 * Where a section comes to rest under the view's top (stage px): the content area's top, the status bar and the rule's 64 px under it,
 * so a heading never sits in the gap under the status bar.
 */
internal fun overviewSectionAnchor(stageHeight: Float, safeTop: Float, safeBottom: Float): Float =
    contentArea(stageHeight, safeTop, safeBottom, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top

/** About: the facts card stacks under the summary when the summary would get less than [OverviewSize.ABOUT_SUMMARY_MIN] beside it. */
internal fun overviewAboutStacked(width: Float): Boolean =
    width - OverviewSize.ABOUT_GAP - OverviewSize.FACTS_W < OverviewSize.ABOUT_SUMMARY_MIN

/** Details: two columns while each keeps [OverviewSize.DETAILS_COLUMN_MIN] inside the card, else one. */
internal fun overviewDetailsColumns(width: Float): Int =
    if ((width - 2 * OverviewSize.CARD_PAD - OverviewSize.DETAILS_GAP) / 2f >= OverviewSize.DETAILS_COLUMN_MIN) 2 else 1

/** Your streaming: its three parts stack when one would get less than [OverviewSize.STREAMING_PART_MIN]. */
internal fun overviewStreamingStacked(width: Float): Boolean =
    (width - 2 * OverviewSize.CARD_PAD - 2 * OverviewSize.STREAMING_GAP) / 3f < OverviewSize.STREAMING_PART_MIN
