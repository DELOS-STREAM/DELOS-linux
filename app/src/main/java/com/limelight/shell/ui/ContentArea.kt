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

    /** How far a hint bar's visible content (the hint glyphs' tops) starts under the bar's upper edge at interface scale 1 (stage y 1006 on 1080, measured on the Odin). */
    const val HINT_BAR_INSET = 18f

    /** How far a page's own hint bar stands above the bottom edge (its padding), before the interface scale zooms it. */
    const val PAGE_HINT_LIFT = 24f

    /** The header's lower edge from the top of the stage: the cutout, and the status bar zoomed by [textScale]. */
    fun header(header: ScreenHeader, textScale: Float, safeTop: Float): Float =
        safeTop + if (header == ScreenHeader.STATUS_BAR) Compact.STATUS_BAR * textScale else 0f

    /** The footer's upper edge from the bottom of the stage: the cutout, and the hint bar (and a page bar's lift) zoomed by [textScale]. */
    fun footer(footer: ScreenFooter, textScale: Float, safeBottom: Float): Float = safeBottom + when (footer) {
        ScreenFooter.HINT_BAR -> Compact.HINT_BAR * textScale
        ScreenFooter.PAGE_HINT_BAR -> (PAGE_HINT_LIFT + Compact.HINT_BAR) * textScale
        ScreenFooter.EDGE -> 0f
    }

    /** The lowest visible pixel of the header from the top of the stage: [header] less the bar's [STATUS_BAR_INSET], zoomed by [textScale]. */
    fun headerContent(header: ScreenHeader, textScale: Float, safeTop: Float): Float =
        header(header, textScale, safeTop) - if (header == ScreenHeader.STATUS_BAR) STATUS_BAR_INSET * textScale else 0f

    /** The highest visible pixel of the footer from the bottom of the stage: [footer] less the bar's [HINT_BAR_INSET], zoomed by [textScale]. */
    fun footerContent(footer: ScreenFooter, textScale: Float, safeBottom: Float): Float =
        footer(footer, textScale, safeBottom) - if (footer == ScreenFooter.EDGE) 0f else HINT_BAR_INSET * textScale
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
    stageHeight: Float, textScale: Float, safeTop: Float, safeBottom: Float,
    header: ScreenHeader, footer: ScreenFooter, reach: Float = 0f,
): ContentArea = ContentArea(
    top = ScreenInsets.headerContent(header, textScale, safeTop) + ScreenInsets.GAP_TOP + reach,
    bottom = ScreenInsets.footerContent(footer, textScale, safeBottom) + ScreenInsets.GAP_BOTTOM + reach,
    stageHeight = stageHeight,
)

/** This stage's [ContentArea]. */
fun StageMetrics.contentArea(header: ScreenHeader, footer: ScreenFooter, reach: Float = 0f): ContentArea =
    contentArea(stageHeight, textScale, safe.top, safe.bottom, header, footer, reach)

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
