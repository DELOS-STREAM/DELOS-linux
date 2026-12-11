// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameCompletionTimesTest {
    @Test fun reorderedPicturesKeepTheirOwnCompletionAndDroppedPicturesAreBounded() {
        val times = FrameCompletionTimes(3)
        for (id in 1L..4L) times.remember(id, id * 100)
        assertEquals(0L, times.take(1))
        assertEquals(400L, times.take(4))
        assertEquals(200L, times.take(2))
        assertEquals(300L, times.take(3))
        assertEquals(0L, times.take(4))
    }

    @Test fun unknownCompletionCannotReuseAnEarlierPictureWithTheSameTimestamp() {
        val times = FrameCompletionTimes()
        times.remember(1, 100)
        times.remember(1, 0)
        assertEquals(0L, times.take(1))
        times.remember(2, 200)
        times.clear()
        assertEquals(0L, times.get(2))
    }
}
