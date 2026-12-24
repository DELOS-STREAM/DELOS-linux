package com.limelight.shell.companion

/**
 * What the page-fit tests share: text measured at a flat width per character that grows with its size (a little wider than Figtree's and Unbounded's
 * average), and the lowest and the usual canvas of the companion ([CompanionCanvas]).
 */
internal class SizedMetrics(size: Int, display: Boolean = false) : TextMetrics {
    private val char = size * if (display) .78f else .54f

    override fun lines(text: String, width: Float, kind: FitText): Int {
        // Greedy word wrap; a word wider than a line counts as impossible (a huge number)
        var lines = 1
        var current = 0f
        for (word in text.split(' ')) {
            val w = word.length * char
            if (w > width) return 1000
            val next = if (current == 0f) w else current + char + w
            if (next > width) {
                lines++
                current = w
            } else current = next
        }
        return lines
    }

    override fun width(text: String, kind: FitText): Float = text.length * char
}

/** The width inside the page's margins, and the page's height on the lowest canvas and on the AYN Thor's lower panel. */
internal const val PAGE_WIDTH = CompanionCanvas.WIDTH - 2 * CompanionCanvas.MARGIN
internal const val LOW_PAGE = CompanionCanvas.MIN_HEIGHT - 2 * CompanionCanvas.MARGIN
internal const val THOR_PAGE = 1080f - 2 * CompanionCanvas.MARGIN

/** What a message box has inside on a page [height] high with the row of actions under it, and with a device's head over it too. */
internal fun messageRoom(height: Float, head: Boolean = false): Float =
    height - 150f - CompanionCanvas.GAP - (if (head) 290f + CompanionCanvas.GAP else 0f) - 2 * MessageFit.PAD_Y

/** The height a message box needs for what [ProseFit] and [MessageFit] chose. */
internal fun messageHeight(height: Float, titleLines: Int, textLines: Int, extra: Float): Float {
    val icon = MessageFit.icon(height, titleLines, textLines, extra)
    val blocks = listOf(icon, titleLines * MessageFit.TITLE * MessageFit.TITLE_LINE, textLines * MessageFit.TEXT * MessageFit.TEXT_LINE, extra).filter { it > 0f }
    return blocks.sum() + MessageFit.GAP * (blocks.size - 1)
}
