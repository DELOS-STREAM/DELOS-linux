package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class OverviewVideoTest {
    @Test fun `times read m ss and h mm ss`() {
        assertEquals("0:00", videoTime(0f))
        assertEquals("0:09", videoTime(9.9f))
        assertEquals("2:05", videoTime(125f))
        assertEquals("1:00:01", videoTime(3601f))
        assertEquals("0:00", videoTime(-3f))
    }
}
