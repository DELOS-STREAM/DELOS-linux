package com.limelight.xbox

import com.limelight.xbox.XboxMicrophone.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When an XBOX stream asks for the microphone, and that the device's is open only while it may be heard. */
class XboxMicrophoneTest {
    private val lines = ArrayList<String>()
    private var opened = 0
    private var open = 0
    private var refusals = 0
    private var cancelled = false
    /** What the microphone opened last says when it dies. */
    private var dies = {}
    private var pending: (() -> Unit)? = null
    private var offer: () -> String? = { null }
    private val microphone = XboxMicrophone({ offer() }, { failed -> opened++; open++; dies = failed; AutoCloseable { open-- } }, { refusals++ }, XboxLog { lines += it }) { work ->
        assertEquals("asked for once", null, pending)
        pending = work
        AutoCloseable { cancelled = true }
    }

    private fun taken() = microphone.apply { start(); pending!!() }

    @Test fun itIsOpenOnlyOnceTheServiceTookIt() {
        assertEquals(State.WAITING, microphone.state)
        microphone.start()
        microphone.start()
        assertEquals(State.ASKING to 0, microphone.state to opened)
        pending!!()
        assertEquals(State.ON to 1, microphone.state to open)
        assertEquals(0, refusals)
    }

    @Test fun mutedOrBehindAnotherAppItIsClosedNotOnlySilent() {
        taken()
        microphone.muted = true
        assertEquals(0, open)
        microphone.inFront = false
        microphone.muted = false
        assertEquals("the app is not in front", 0, open)
        microphone.inFront = true
        microphone.inFront = true
        assertEquals("open again, once", 1 to 2, open to opened)
        microphone.close()
        assertEquals(State.CLOSED to 0, microphone.state to open)
        microphone.muted = false
        microphone.start()
        assertEquals("never after the end", 2, opened)
    }

    @Test fun whatWasMutedOrLeftBeforeTheAnswerStaysClosed() {
        microphone.muted = true
        taken()
        assertEquals(State.ON to 0, microphone.state to opened)
    }

    @Test fun aMicrophoneThatDiesIsUnavailableAndNoRefusalOfTheService() {
        taken()
        dies()
        assertEquals(listOf(State.UNAVAILABLE, 0, 0), listOf(microphone.state, open, refusals))
        microphone.muted = true
        microphone.muted = false
        assertEquals("not tried again in this stream", 1, opened)
        assertTrue(lines.toString(), lines.any { "gives nothing" in it })
    }

    @Test fun oneThatWasClosedBeforeItDiedIsNoneOfTheNextOnes() {
        taken()
        val first = dies
        microphone.muted = true
        first()
        microphone.muted = false
        first()
        assertEquals(State.ON to 1, microphone.state to open)
        microphone.close()
        dies()
        assertEquals(State.CLOSED, microphone.state)
    }

    @Test fun aRefusalIsSaidOnceAndOpensNothing() {
        offer = { "audio_refused" }
        taken()
        microphone.start()
        microphone.muted = false
        assertEquals(listOf(State.UNAVAILABLE, 1, 0), listOf(microphone.state, refusals, opened))
        assertTrue(lines.toString(), lines.single().endsWith("audio_refused"))
    }

    @Test fun aServiceThatDoesNotAnswerIsARefusal() {
        offer = { throw XboxException(XboxFailure.TIMED_OUT, "microphone answer") }
        taken()
        assertEquals(State.UNAVAILABLE to 1, microphone.state to refusals)
    }

    @Test fun anEndWhileItAsksIsNoRefusal() {
        offer = { throw XboxException(XboxFailure.CANCELLED, "wait") }
        microphone.start()
        microphone.close()
        assertTrue(cancelled)
        pending!!()
        assertEquals(listOf(State.CLOSED, 0, 0), listOf(microphone.state, refusals, opened))
        assertFalse(lines.any { "not taken" in it })
    }
}
