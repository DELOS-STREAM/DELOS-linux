package com.limelight.shell.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AynDetectionPlatformTest {
    @Test
    fun anAynMakerOrBrandIsAnAynHandheld() {
        assertTrue(isAynMaker("AYN", "Thor"))
        assertTrue(isAynMaker("ayn", null))
        assertTrue(isAynMaker("Qualcomm", "AYN"))
        assertFalse(isAynMaker("Retroid", "Retroid"))
        assertFalse(isAynMaker(null, null))
    }

    @Test
    fun builtInIsKnownOnlyFromAndroid10() {
        assertEquals(true, builtInFromExternal(29) { false })
        assertEquals(false, builtInFromExternal(34) { true })
        assertNull(builtInFromExternal(28) { error("not asked before Android 10") })
    }
}
