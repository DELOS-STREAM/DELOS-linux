package com.limelight.shell.xbox

import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XboxHandOverTest {
    @Test fun whatKeepsAConsoleFromStarting() {
        val signedIn = XboxAccountState(signedIn = true)
        fun problem(status: XboxStatus, account: XboxAccountState = signedIn) = XboxHandOver.problem(status, account)
        assertNull(problem(XboxStatus.ON))
        assertNull("a sleeping console is woken", problem(XboxStatus.ASLEEP))
        assertNull("its state is still on the way", problem(XboxStatus.UNKNOWN))
        assertEquals(XboxProblem.OFF, problem(XboxStatus.OFF))
        assertEquals(XboxProblem.UNREACHABLE, problem(XboxStatus.UNREACHABLE))
        assertEquals(XboxProblem.SERVICE, problem(XboxStatus.UNKNOWN, signedIn.copy(failure = XboxFailure.SERVICE_DOWN)))
        val out = XboxAccountState(signedIn = false, failure = XboxFailure.SIGNED_OUT)
        assertTrue(XboxStatus.entries.all { problem(it, out) == XboxProblem.SIGN_IN })
    }
}
