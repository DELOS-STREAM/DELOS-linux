// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.StreamMenuSwipeGesture.Decision
import com.limelight.desktop.streaming.StreamTouchSwipe.Kind
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamTouchSwipeTest {
    // A Steam Deck screen: 800 px high at 1 px per dp; the band is 656..776 (18 % of the height, above a 24 dp dead strip)
    private val height = 800
    private val swipe = StreamTouchSwipe()

    private fun touch(kind: Kind, x: Float, y: Float, fingers: Int = if (kind == Kind.RELEASE) 0 else 1) =
        swipe.onTouch(kind, fingers, x, y, height, 1f)

    @Test fun aSwipeUpFromTheBandOpensTheMenuAndKeepsTheGesture() {
        assertEquals(Decision.Pass, touch(Kind.PRESS, 400f, 700f))
        // 12 % of the height (96 px) up is needed
        assertEquals(Decision.Pass, touch(Kind.MOVE, 400f, 605f))
        assertEquals(Decision.Capture, touch(Kind.MOVE, 400f, 604f))
        assertEquals(Decision.Consume, touch(Kind.MOVE, 400f, 500f))
        assertEquals(Decision.Consume, touch(Kind.RELEASE, 400f, 500f))
    }

    @Test fun startsAboveTheBandOrInTheDeadStripPass() {
        touch(Kind.PRESS, 400f, 655f)
        assertEquals(Decision.Pass, touch(Kind.MOVE, 400f, 300f))
        touch(Kind.RELEASE, 400f, 300f)
        touch(Kind.PRESS, 400f, 776f)
        assertEquals(Decision.Pass, touch(Kind.MOVE, 400f, 300f))
        touch(Kind.RELEASE, 400f, 300f)
    }

    @Test fun aSidewaysOrTwoFingerSwipePasses() {
        touch(Kind.PRESS, 400f, 700f)
        assertEquals(Decision.Pass, touch(Kind.MOVE, 600f, 600f))
        touch(Kind.RELEASE, 600f, 600f)
        touch(Kind.PRESS, 400f, 700f)
        assertEquals(Decision.Pass, touch(Kind.PRESS, 500f, 700f, fingers = 2))
        assertEquals(Decision.Pass, touch(Kind.MOVE, 400f, 500f, fingers = 2))
    }
}
