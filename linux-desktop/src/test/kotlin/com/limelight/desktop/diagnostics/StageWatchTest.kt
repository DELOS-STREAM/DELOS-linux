package com.limelight.desktop.diagnostics

import kotlin.test.*

class StageWatchTest {
    @Test fun idleAndClosedWatchesAreSilent() {
        var now = 0L
        val watch = StageWatch { now }
        now = 99_000
        assertNull(watch.sample())
        watch.enter("sdl-poll")
        watch.close()
        now += 99_000
        assertNull(watch.sample())
    }
    @Test fun blockedStagesAreIdentifiedAndWarningsAreRateLimitedAcrossTransitions() {
        var now = 0L
        val watch = StageWatch { now }
        watch.enter("sdl-poll")
        now = 1999
        assertNull(watch.sample())
        now = 2000
        assertTrue(watch.sample()!!.contains("stage=sdl-poll ageMs=2000"))
        watch.enter("awt-queue")
        now = 5000
        assertNull(watch.sample())
        now = 12000
        assertTrue(watch.sample()!!.contains("stage=awt-queue"))
        watch.enter("idle")
        now = 22000
        assertTrue(watch.sample()!!.contains("progress resumed"))
        now = 33000
        assertNull(watch.sample())
    }
    @Test fun advancingFramesAndNativeReturnDoNotLookLikeAStall() {
        var now = 0L
        val watch = StageWatch { now }
        repeat(100) {
            watch.enter("native-submit")
            now += 16
            watch.enter("await-frame")
            assertNull(watch.sample())
        }
        now += 2000
        assertTrue(watch.sample()!!.contains("await-frame"))
    }
}
