// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.ps

import kotlin.test.Test
import kotlin.test.assertEquals

/** A recording device that is busy for a moment is asked once more, one that is not there no more than that. */
class MicrophoneOpeningTest {
    private var asked = 0

    @Test fun aBusyDeviceIsAskedOnceMore() {
        assertEquals("line", openOrOnceMore { if (++asked == 1) error("busy") else "line" })
        assertEquals(2, asked)
    }

    @Test fun noneIsNone() {
        assertEquals(null, openOrOnceMore<String> { asked++; error("none") })
        assertEquals(2, asked)
    }
}
