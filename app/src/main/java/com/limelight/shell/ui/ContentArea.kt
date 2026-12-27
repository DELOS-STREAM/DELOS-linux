package com.limelight.shell.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The content area (docs/DESIGN_SYSTEM.md, "Content area and responsive layout", rules L1–L3): the window minus the header, the
 * footer and the display cutout, with [ScreenInsets.GAP_TOP] of clear space under the header's visible content and
 * [ScreenInsets.GAP_BOTTOM] above the footer's, less the focused element's reach. Every screen, page, layer and card takes its
 * vertical limits from here; none computes its own insets.
 */

/** What is above a screen's content: the status bar, or only the top edge (immersive pages: the intro, the tutorial, the benchmark). */
enum class ScreenHeader { STATUS_BAR, EDGE }

/**
 * The tallest thing a screen's status bar can show, which sets how far its visible content reaches (L1; owner, 2026-12-19): [inset] is
 * how far that thing stops above the bar's lower edge at interface scale 1. Taken per screen from what its bar CAN show, never from what
 * it shows this frame, so a pill or the back button coming and going (a controller taken up or put down) never moves the content.
 */
enum class BarReach(val inset: Float) {
    /** The navigation, the connected PC's pill or a settings badge (and the start screen's mode pill): [ScreenInsets.STATUS_BAR_INSET]. */
    PILLS(ScreenInsets.STATUS_BAR_INSET),

    /** At most the round back button, [StatusBarLayout.BACK_SIZE] centred in the bar (a desktop window's smaller buttons included). */
    BACK((Compact.STATUS_BAR - StatusBarLayout.BACK_SIZE) / 2f),

    /** Only the brand and the status icons: the logo's 40 px ring centred in the bar, its moon 1 px past it (measured on the Odin, 2026-12-19). */
    BRAND((Compact.STATUS_BAR - 40f) / 2f - 1f),
}

/**
 * What is below a screen's content: the shell's hint bar, a page's own hint bar lifted [ScreenInsets.PAGE_HINT_LIFT] (the tutorial,
 * the benchmark), or only the bottom edge.
 */
enum class ScreenFooter { HINT_BAR, PAGE_HINT_BAR, EDGE }

object ScreenInsets {
    /**
     * The clear space between the header's visible content (the status bar's pills and icons, or the top edge) and the content (L1;
     * owner, 2026-12-14: the original start screen's heading stands 64 under the mode pill).
     */
    const val GAP_TOP = 64f

    /** The clear space between the content and the footer's visible content (the hint glyphs, or the bottom edge) (L1; owner, 2026-12-14). */
    const val GAP_BOTTOM = 56f

    /**
     * How far the status bar's visible content stops above the bar's lower edge at interface scale 1: measured on the Odin, 2026-12-14: the mode pill's lowest pixel is 94 from the top in its
     * [Compact.STATUS_BAR].
     */
    const val STATUS_BAR_INSET = 10f

    /** How far a hint bar's visible content (the hint glyphs' tops) starts under the bar's upper edge (stage y 1006 on 1080, measured on the Odin). */
    const val HINT_BAR_INSET = 18f

    /** How far a page's own hint bar stands above the bottom edge (its padding). */
    const val PAGE_HINT_LIFT = 24f

    /**
     * How far a quiet info pill in the bottom corner (the start screen's version) stands above the hint glyphs: with its height it stays
     * within [GAP_BOTTOM], so it never meets the content.
     */
    const val CORNER_PILL_LIFT = 12f

    /** The header's lower edge from the top of the stage: the cutout and the status bar zoomed by [BarZoom]. */
    fun header(header: ScreenHeader, safeTop: Float): Float =
        safeTop + if (header == ScreenHeader.STATUS_BAR) Compact.STATUS_BAR * BarZoom.factor else 0f

    /** The footer's upper edge from the bottom of the stage: the cutout and the hint bar (and a page bar's lift) zoomed by [BarZoom]. */
    fun footer(footer: ScreenFooter, safeBottom: Float): Float = safeBottom + when (footer) {
        ScreenFooter.HINT_BAR -> Compact.HINT_BAR * BarZoom.factor
        ScreenFooter.PAGE_HINT_BAR -> (PAGE_HINT_LIFT + Compact.HINT_BAR) * BarZoom.factor
        ScreenFooter.EDGE -> 0f
    }

    /** The lowest visible pixel of the header from the top of the stage: [header] less the [bar]'s inset ([BarReach.inset]), zoomed. */
    fun headerContent(header: ScreenHeader, safeTop: Float, bar: BarReach = BarReach.PILLS): Float =
        header(header, safeTop) - if (header == ScreenHeader.STATUS_BAR) bar.inset * BarZoom.factor else 0f

    /** The highest visible pixel of the footer from the bottom of the stage: [footer] less the bar's [HINT_BAR_INSET], zoomed. */
    fun footerContent(footer: ScreenFooter, safeBottom: Float): Float =
        footer(footer, safeBottom) - if (footer == ScreenFooter.EDGE) 0f else HINT_BAR_INSET * BarZoom.factor
}

/**
 * Where content may go, as distances from the stage's top and bottom edges (stage px), for a block whose focused element reaches
 * [reach] past its edge: [top] and [bottom] already hold the header's or footer's visible content, the cutout, the rule's gap
 * ([ScreenInsets.GAP_TOP], [ScreenInsets.GAP_BOTTOM]) and that reach.
 */
data class ContentArea(val top: Float, val bottom: Float, val stageHeight: Float) {
    /** The height left for content. */
    val height: Float get() = (stageHeight - top - bottom).coerceAtLeast(0f)

    /** Whether a block [blockHeight] high fits with full gaps (L4): otherwise the screen switches to another layout variant (L6). */
    fun fits(blockHeight: Float): Boolean = blockHeight <= height
}

/** The [ContentArea] of a stage [stageHeight] high with [header] and [footer], for content whose focused element reaches [reach]. */
fun contentArea(
    stageHeight: Float, safeTop: Float, safeBottom: Float,
    header: ScreenHeader, footer: ScreenFooter, reach: Float = 0f, bar: BarReach = BarReach.PILLS,
): ContentArea = ContentArea(
    top = ScreenInsets.headerContent(header, safeTop, bar) + ScreenInsets.GAP_TOP + reach,
    bottom = ScreenInsets.footerContent(footer, safeBottom) + ScreenInsets.GAP_BOTTOM + reach,
    stageHeight = stageHeight,
)

/** This stage's [ContentArea], under what this screen's status bar can show ([StageMetrics.barReach]). */
fun StageMetrics.contentArea(header: ScreenHeader, footer: ScreenFooter, reach: Float = 0f): ContentArea =
    contentArea(stageHeight, safe.top, safe.bottom, header, footer, reach, barReach)

/**
 * Pads a full-size host to this stage's content area: its top and bottom limits for content whose focused element reaches [reach] (a
 * centred column, card or dialog between the status bar and the hint bar).
 */
@Composable
fun Modifier.contentAreaPadding(
    header: ScreenHeader = ScreenHeader.STATUS_BAR, footer: ScreenFooter = ScreenFooter.HINT_BAR, reach: Float = 0f,
): Modifier {
    val area = LocalStage.current.contentArea(header, footer, reach)
    return padding(top = area.top.px, bottom = area.bottom.px)
}
