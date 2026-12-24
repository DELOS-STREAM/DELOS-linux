package com.limelight.shell.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import kotlin.math.ceil
import kotlin.math.floor

/*
 * Long lists on the companion (the special keys, the PC's commands, More): they never scroll. The rows share the height of the page; when they do not all
 * fit, the page's heading gets large Previous and Next buttons with "2 / 3" between them, so the pager costs the list no room. The arithmetic is pure
 * ([GridPaging], tested in CompanionPagingTest).
 */

/** The pages of a list: how many [rows] one page has, its [perPage] entries and the number of [pages]. */
internal data class GridPlan(val rows: Int, val perPage: Int, val pages: Int) {
    val columns: Int get() = perPage / rows

    /** The entries of [page] in a list of [count]. */
    fun range(page: Int, count: Int): IntRange = (page * perPage).coerceAtMost(count) until ((page + 1) * perPage).coerceAtMost(count)
}

internal object GridPaging {
    /**
     * The pages of [count] entries in a room of [height] with rows of at least [rowHeight] and [gap] between them, [columns] to a row: one page with as many
     * rows as needed when they fit, else as many full pages as it takes. At least one row, however low the room.
     */
    fun plan(height: Float, rowHeight: Float, gap: Float, columns: Int, count: Int): GridPlan {
        val cols = columns.coerceAtLeast(1)
        val needed = ceil(count / cols.toFloat()).toInt().coerceAtLeast(1)
        val rows = floor((height + gap) / (rowHeight + gap)).toInt().coerceIn(1, needed)
        return GridPlan(rows, rows * cols, ceil(needed / rows.toFloat()).toInt())
    }

    /** The most columns, [max] at most, that give every label its room ([fits]); one when none does. A label never breaks inside a word to save a column. */
    fun columns(max: Int, fits: (columns: Int) -> Boolean): Int = (max downTo 2).firstOrNull(fits) ?: 1
}

/**
 * A page of the Controls whose [count] entries are paged: [columns] to a row (from the width of a row), the rows at least [rowHeight] high and [gap] apart. [cells] draws the entries of
 * one page into its column; [fixed]: they keep [rowHeight], and full pages spread them over the room. [end] is the heading's own control, right of the pager.
 */
@Composable
internal fun PagedSheet(
    title: String, icon: String, onBack: () -> Unit, count: Int, columns: @Composable (width: Float) -> Int, rowHeight: Int, gap: Int = CompanionCanvas.GAP, fixed: Boolean = false,
    end: (@Composable () -> Unit)? = null, empty: (@Composable ColumnScope.() -> Unit)? = null, cells: @Composable ColumnScope.(GridPlan, IntRange) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dpPerPx = LocalStage.current.dpPerPx
        val room = maxHeight.value / dpPerPx - SHEET_CHROME
        val plan = GridPaging.plan(room, rowHeight.toFloat(), gap.toFloat(), columns(maxWidth.value / dpPerPx - 2 * SHEET_PADDING), count)
        val between = if (fixed && plan.pages > 1 && plan.rows > 1) (room - plan.rows * rowHeight) / (plan.rows - 1) else gap.toFloat()
        var chosen by remember { mutableIntStateOf(0) }
        val page = chosen.coerceIn(0, plan.pages - 1)
        CompanionColumnBox(Modifier.fillMaxSize()) {
            CompanionHeading(title, icon, onBack) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.px), verticalAlignment = Alignment.CenterVertically) {
                    if (plan.pages > 1) Pager(page, plan.pages) { chosen = it }
                    end?.invoke()
                }
            }
            if (count == 0 && empty != null) empty()
            else CompanionPages(page, Modifier.weight(1f).fillMaxWidth(), direction = { from, to -> to.compareTo(from) }) { shown ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(between.px)) { cells(plan, plan.range(shown, count)) }
            }
        }
    }
}

/** A box's padding, its heading and the gap under it: what a page's content does not get of the height ([CompanionColumnBox], [CompanionHeading]). */
private const val SHEET_PADDING = 30f
private const val SHEET_CHROME = 2 * SHEET_PADDING + 104f + 24f

/** The rows of [range] as cells of equal size. A paged list keeps the empty cells of its last page, so its tiles are the same size on every page. */
@Composable
internal fun ColumnScope.GridCells(plan: GridPlan, range: IntRange, cell: @Composable (Int, Modifier) -> Unit) {
    repeat(plan.rows) { r ->
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
            repeat(plan.columns) { c ->
                val index = range.first + r * plan.columns + c
                if (index in range) cell(index, Modifier.weight(1f).fillMaxHeight()) else Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Pager(page: Int, pages: Int, onPage: (Int) -> Unit) {
    val previous = stringResource(R.string.companion_pager_previous)
    val next = stringResource(R.string.companion_pager_next)
    Row(horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) {
        CompanionRoundButton(Symbols.CHEVRON_LEFT, { if (page > 0) onPage(page - 1) }, Modifier.pagerButton(previous, page > 0))
        CompanionText("${page + 1} / $pages", 34, color = LocalDelosColors.current.text2) // l10n-ignore
        CompanionRoundButton(Symbols.CHEVRON_RIGHT, { if (page < pages - 1) onPage(page + 1) }, Modifier.pagerButton(next, page < pages - 1))
    }
}

private fun Modifier.pagerButton(label: String, enabled: Boolean) =
    graphicsLayer { alpha = if (enabled) 1f else .4f }.semantics { contentDescription = label; if (!enabled) disabled() }
