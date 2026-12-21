package com.limelight.shell

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.LayoutCoordinates
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mock

/** Where a menu opens ([FocusTracker.bounds]): beside the element it belongs to, also when an earlier menu's row opened it. */
class FocusTrackerAnchorTest {
    private val cover = FocusRequester()
    private val coverAt = mock(LayoutCoordinates::class.java)
    private val rowAt = mock(LayoutCoordinates::class.java)
    private val tracker = FocusTracker()
    private val shell = ShellState(Screen.Start)

    private fun menu(title: String) = Layer.Context(ContextMenu(title, emptyList()), null)

    /** The cover has the focus, its menu opens and the focus goes to the menu's row. */
    private fun openCoverMenuAndFocusARow() {
        tracker.focused(cover, coverAt, null, adjustable = false)
        shell.openLayer(menu("Game"), tracker)
        tracker.focused(FocusRequester(), rowAt, null, adjustable = false)
    }

    @Test
    fun aMenuOpenedFromAMenuRowSitsBesideTheCoverNotTheRow() {
        openCoverMenuAndFocusARow()
        // The row's action (Metadata): the menu closes and the next one opens in the same step, the focus still on the row
        shell.closeLayer()
        shell.openLayer(menu("Metadata"), tracker)
        assertSame(coverAt, tracker.anchor())
    }

    @Test
    fun theCoverStaysTheAnchorThroughEveryFollowUpMenu() {
        openCoverMenuAndFocusARow()
        shell.closeLayer()
        shell.openLayer(menu("Metadata"), tracker)
        // Search IGDB, from the Metadata menu's row
        tracker.focused(FocusRequester(), rowAt, null, adjustable = false)
        shell.closeLayer()
        shell.openLayer(menu("Matches"), tracker)
        assertSame(coverAt, tracker.anchor())
    }

    @Test
    fun withNothingHeldTheFocusedElementIsTheAnchor() {
        openCoverMenuAndFocusARow()
        shell.closeLayer()
        // The focus came back to the cover (its hold ends), then moved on to the next cover
        tracker.focused(cover, coverAt, null, adjustable = false)
        tracker.focused(FocusRequester(), rowAt, null, adjustable = false)
        assertSame(rowAt, tracker.anchor())
    }

    @Test
    fun aReleasedHoldNoLongerAnchors() {
        openCoverMenuAndFocusARow()
        tracker.release()
        assertSame(rowAt, tracker.anchor())
    }
}
