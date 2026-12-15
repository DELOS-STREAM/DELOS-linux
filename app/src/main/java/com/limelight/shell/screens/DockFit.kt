package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import kotlin.math.min

/**
 * The overview viewer's dock (audit P1 #10, owner 2026-12-15: prototype `build/audit-protos/viewer-dock` variant B "title as caption").
 * [TODAY]: the count and the name in the dock's title column. [CAPTION]: they move into a glass caption at the top left, in Close's row;
 * the dock keeps its height, the seek row and the centred transport.
 */
internal enum class DockLayout { TODAY, CAPTION }

/**
 * The dock's layout; [muteOnly]: the volume slider folds into Mute (focused, Left / Right change the volume); [bottom]: the dock's lower
 * edge from the stage's bottom; [closeTop]: Close's top from the stage's top (stage px).
 */
internal data class DockFit(val layout: DockLayout, val muteOnly: Boolean, val bottom: Float, val closeTop: Float)

/** The least room the name keeps beside the count in the dock (stage px). */
internal const val DOCK_NAME_MIN = 120f

/** How far a dock button's focus ring reaches past its unscaled bounds ([ringRect]): its 1.08 growth and the ring (stage px). */
internal fun dockRingReach(size: Float): Float = size * .04f + 4f

/** Forward's least distance to the sound controls: two focus rings (4 px band, half outside) and the 8 px of clear space. */
internal val DOCK_FORWARD_GAP = 2f * (dockRingReach(92f) + 2f) + 8f

/** The distance from Forward (centre + 88, 92 wide) to the sound controls (width − 364) on a stage [width] wide (stage px). */
internal fun dockForwardToSound(width: Float): Float = (width - 364f) - (width / 2f + 180f)

/** Whether the volume folds into Mute: Mute with its slider would come within [DOCK_FORWARD_GAP] of Forward. */
internal fun dockMuteOnly(width: Float): Boolean = dockForwardToSound(width) < DOCK_FORWARD_GAP

/** The dock's title column on a stage [width] wide with [items] page dots' worth of media: it ends before the transport (stage px). */
internal fun dockTitleColumn(width: Float, items: Int): Float {
    val dots = 74f + 26f * min(items, PAGE_DOTS) + 28f
    return min((width - 128f - 564f) / 2f - 74f, width / 2f - dots / 2f - 102f - 24f - 172f).coerceAtLeast(0f)
}

/**
 * The dock on a stage [stageWidth] wide: TODAY while Forward keeps [DOCK_FORWARD_GAP] to the sound ([forwardToSound]) and the name keeps
 * [nameMin] beside the count ([nameRoom]); else CAPTION. [bottom] and [closeTop] come from the content area ([dockBottom], [dockCloseTop]).
 */
internal fun dockFit(stageWidth: Float, bottom: Float, closeTop: Float, forwardToSound: Float, nameRoom: Float, nameMin: Float = DOCK_NAME_MIN): DockFit {
    val today = forwardToSound >= DOCK_FORWARD_GAP && nameRoom >= nameMin
    return DockFit(if (today) DockLayout.TODAY else DockLayout.CAPTION, dockMuteOnly(stageWidth), bottom, closeTop)
}

/** The dock's bottom: the content area above the hint bar, Play's ring counted (stage px from the bottom). */
internal fun dockBottom(stageHeight: Float, textScale: Float, safeTop: Float, safeBottom: Float): Float =
    contentArea(stageHeight, textScale, safeTop, safeBottom, ScreenHeader.EDGE, ScreenFooter.HINT_BAR, dockRingReach(124f)).bottom

/** Close's top: the content area under the top edge, its focus ring counted (stage px from the top). */
internal fun dockCloseTop(stageHeight: Float, textScale: Float, safeTop: Float, safeBottom: Float, closeSize: Float): Float =
    contentArea(stageHeight, textScale, safeTop, safeBottom, ScreenHeader.EDGE, ScreenFooter.EDGE, dockRingReach(closeSize)).top
