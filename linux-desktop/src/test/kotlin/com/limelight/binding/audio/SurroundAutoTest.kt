// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Android's SurroundAutoTest cases for the shared rule, plus the Linux output-only use of it. */
class SurroundAutoTest {
    @Test fun aMultichannelOutputGetsItsChannels() {
        assertEquals(AudioReading(8, false), SurroundAuto.decide(8, false, false))
        assertEquals(AudioReading(8, false), SurroundAuto.decide(12, false, false))
        assertEquals(AudioReading(6, false), SurroundAuto.decide(6, false, false))
        assertEquals(AudioReading(6, false), SurroundAuto.decide(7, false, false))
    }

    @Test fun anythingElseStaysStereo() {
        assertEquals(AudioReading(2, false), SurroundAuto.decide(2, false, false))
        // No sound server known yet (the default sink's channels unknown): stereo
        assertEquals(AudioReading(2, false), SurroundAuto.current(0))
    }

    @Test fun theReadingShowsOnlyWhileSoundPlays() {
        assertNull(SurroundAuto.reading(0))
        assertEquals("7.1", SurroundAuto.reading(8)?.text("spatial"))
        assertEquals("2.0", SurroundAuto.reading(2)?.text("spatial"))
    }

    @Test fun theSettingsPreviewFollowsTheSinkAndStaysEmptyWithoutOne() {
        assertNull(SurroundAuto.preview(0))
        assertEquals("7.1", SurroundAuto.preview(8)?.text("spatial"))
        assertEquals("5.1", SurroundAuto.preview(6)?.text("spatial"))
        assertEquals("2.0", SurroundAuto.preview(2)?.text("spatial"))
    }
}
