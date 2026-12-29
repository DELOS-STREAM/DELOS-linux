package com.limelight.shell.ui

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Which sheet leaves when a grid changes, also in the middle of a change ([SheetThrough]). */
class SheetTurnTest {
    private val turn = SheetTurn("a1")
    private fun show(target: String, move: SheetMove = SheetMove(zoom = 1.6f, leaves = Offset(1f, 2f), comes = Offset(3f, 4f))) = turn.show(target, { it.first() }, { _, _ -> move }, 10f)

    @Test fun theZoomIsAThirdOfTheRealChangeBothWays() {
        assertEquals(1f, Motion.zoomScale(1f), 0f)
        assertEquals(1.2f, Motion.zoomScale(1.6f), 1e-5f)
        assertEquals("smaller tiles mirror it", 1f / 1.2f, Motion.zoomScale(1f / 1.6f), 1e-5f)
    }

    @Test fun theSameSheetWithNewContentDoesNotLeave() {
        val first = turn.now
        show("a2")
        assertSame(first, turn.now)
        assertEquals("a2", first.value)
        assertNull(turn.leaving)
    }

    @Test fun anotherSheetArrivesWhileTheOldOneLeavesRoundItsOwnPivot() {
        val first = turn.now
        show("b")
        assertSame(first, turn.leaving)
        assertEquals(1.2f, first.scaleTo, 1e-5f)
        assertEquals(Offset(1f, 2f) to Offset(3f, 4f), first.pivot to turn.now.pivot)
        assertEquals(0f, turn.now.alpha.value, 0f)
        show("c", SheetMove(travel = 1))
        assertSame("the one never seen is dropped, the first goes on leaving", first, turn.leaving)
        assertEquals("on its way as before", 1.2f, first.scaleTo, 1e-5f)
    }

    @Test fun theSheetThatIsSeenMoreIsTheOneThatLeaves() = runBlocking {
        val first = turn.now
        show("b")
        val second = turn.now
        first.alpha.snapTo(.1f)
        second.alpha.snapTo(.6f)
        second.scale.snapTo(.9f)
        show("c", SheetMove(travel = 1))
        assertSame(second, turn.leaving)
        assertEquals("from the scale it has", .9f, second.scaleTo, 1e-5f)
        assertEquals("against the travel", -10f, second.slideTo, 0f)
    }
}
