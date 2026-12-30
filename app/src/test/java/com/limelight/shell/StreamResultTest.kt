package com.limelight.shell

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StreamFailureTextTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources

    private fun start(code: Int, ports: String? = null, blocked: Boolean = false, decoder: Boolean = false, stage: String = "RTSP handshake") =
        describeStreamFailure(res, stage, code, ports, blocked, decoder)

    private fun lost(code: Int, ports: String? = null, blocked: Boolean = false) = describeStreamFailure(res, null, code, ports, blocked)

    @Test
    fun aFailedStageNamesTheStageAndCodeInTheDetailsOnly() {
        val text = start(-1)
        assertEquals("Couldn't start the stream", text.title)
        assertEquals("Something went wrong while connecting to the PC.", text.sentence)
        assertEquals("Failed to start RTSP handshake (error -1)", text.details)
        assertFalse("RTSP" in text.sentence || "-1" in text.sentence)
    }

    @Test
    fun permissionDeniedAndTimeoutKeepTheirHints() {
        val denied = start(403)
        assertEquals("The PC didn't allow DELOS to start the app.", denied.sentence)
        assertTrue(denied.details.endsWith("Permission Denied (Launch Apps)"))

        val timeout = start(-408)
        assertEquals("The PC didn't answer in time.", timeout.sentence)
        assertTrue(timeout.details.endsWith("Connection Timeout"))
    }

    @Test
    fun aLaunchTheHostRefusesForThePairingSaysToCheckThePairing() {
        // Vibepollo/Apollo/Sunshine answer 401 when the device's certificate matches no enabled pairing (#184)
        val text = start(401, stage = "Desktop")
        assertEquals("The PC no longer accepts this device.", text.sentence)
        assertTrue(text.details, text.details.startsWith("Failed to start Desktop (error 401)\n\nThe PC refused this device's pairing"))
        assertTrue(text.details, "paired clients" in text.details && "pair this device with the PC again" in text.details)
    }

    @Test
    fun aVideoStageThatCannotStartBlamesTheDecoder() {
        val text = start(-1, stage = "video stream", decoder = true)
        assertEquals("This device couldn't start the video decoder.", text.sentence)
        assertTrue("Your device may not support the selected resolution or frame rate." in text.details)
        // Without a valid surface it is an ordinary failure
        assertEquals("Something went wrong while connecting to the PC.", start(-1, stage = "video stream").sentence)
    }

    @Test
    fun aConnectionWithoutAnyShownFrameFailsToStartAsTheDecoder() {
        val text = describeNoVideoFrame(res, "video stream")
        assertEquals("Couldn't start the stream", text.title)
        assertEquals("This device couldn't start the video decoder.", text.sentence)
        assertTrue(text.details.startsWith("Failed to start video stream (error ${MoonBridge.ML_ERROR_NO_VIDEO_FRAME})"))
    }

    @Test
    fun theFrameWatchdogEndsAStreamWithoutAPictureButNeverAnInputOnlyOne() {
        fun ends(inputOnly: Boolean = false, connected: Boolean = true, covered: Boolean = true, ended: Boolean = false, finishing: Boolean = false, shown: Boolean = false) =
            noFrameEndsStream(inputOnly, connected, covered, ended, finishing, shown)
        assertTrue(ends())
        assertFalse(ends(inputOnly = true))
        assertFalse(ends(shown = true))
        assertTrue("the surface was lost behind the loader", ends(connected = false))
        assertTrue("nor does an input-only one connect again", ends(inputOnly = true, connected = false))
        assertFalse("lost after the picture was seen", ends(connected = false, covered = false))
        assertTrue("no loader, as on an external display", ends(covered = false))
        assertFalse(ends(ended = true))
        assertFalse(ends(finishing = true))
    }

    @Test
    fun portsAndABlockedNetworkAreHintsInTheDetails() {
        val text = start(-1, ports = "TCP 47984\nUDP 47998", blocked = true)
        assertEquals("This network seems to block DELOS.", text.sentence)
        assertTrue("Streaming over the Internet may not work while connected to this network." in text.details)
        assertTrue(text.details.endsWith("Check your firewall and port forwarding rules for port(s):\nTCP 47984\nUDP 47998"))
        // A permission error is more specific than a network that may be blocking
        assertEquals("The PC didn't allow DELOS to start the app.", start(403, blocked = true).sentence)
    }

    @Test
    fun noVideoAndSlowNetworkMeanTheConnectionWasLost() {
        val none = lost(MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC)
        assertEquals("Connection lost", none.title)
        assertEquals("No video arrived from the PC.", none.sentence)
        assertEquals("No video received from host.", none.details)

        val slow = lost(MoonBridge.ML_ERROR_NO_VIDEO_FRAME)
        assertEquals("Connection lost", slow.title)
        assertEquals("The network connection isn't keeping up.", slow.sentence)
        assertTrue("Reduce your video bitrate setting" in slow.details)
    }

    @Test
    fun hostSideErrorsSayThePcClosedTheStream() {
        for (code in intArrayOf(MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION, MoonBridge.ML_ERROR_PROTECTED_CONTENT)) {
            val text = lost(code)
            assertEquals("The PC closed the stream", text.title)
            assertEquals("Something went wrong on the PC while starting the stream.", text.sentence)
            assertTrue("DRM-protected content" in text.details)
        }
        val encoding = lost(MoonBridge.ML_ERROR_FRAME_CONVERSION)
        assertEquals("The PC closed the stream", encoding.title)
        assertEquals("The PC reported a video encoding error.", encoding.sentence)
        assertTrue("Try disabling HDR mode" in encoding.details)
    }

    @Test
    fun anUnknownTerminationShowsSmallCodesInDecimalAndLargeOnesInHex() {
        val small = lost(-7)
        assertEquals("Connection lost", small.title)
        assertEquals("The connection to the PC ended unexpectedly.", small.sentence)
        assertEquals("The connection was terminated.\n\nError code: -7", small.details)
        assertTrue(lost(0x1234).details.endsWith("Error code: 1234"))
        assertTrue(lost(-0x2000).details.endsWith("Error code: ffffe000"))
    }

    @Test
    fun aBlockedNetworkSupersedesAnyOtherTerminationReason() {
        val text = lost(MoonBridge.ML_ERROR_NO_VIDEO_FRAME, ports = "UDP 47998", blocked = true)
        assertEquals("Connection lost", text.title)
        assertEquals("This network seems to block DELOS.", text.sentence)
        assertTrue("is blocking DELOS" in text.details)
        assertFalse("Reduce your video bitrate" in text.details)
        assertTrue(text.details.endsWith("port(s):\nUDP 47998"))
    }

    @Test
    fun noH264DecoderAndShortcutFailuresHaveTheirOwnWords() {
        val decoder = describeNoH264Decoder(res)
        assertEquals("Couldn't start the stream", decoder.title)
        assertTrue("H.264" in decoder.details)

        val offline = describeShortcutFailure(res, "Desk", ShortcutFailure.OFFLINE)
        assertEquals("Desk is offline.", offline.sentence)
        assertEquals("Computer is offline", offline.details)
        val unpaired = describeShortcutFailure(res, "Desk", ShortcutFailure.NOT_PAIRED)
        assertEquals("Desk isn't paired with this device.", unpaired.sentence)
        assertEquals("PC not paired", unpaired.details)
    }

    @Test
    fun playStationRefusalsExplainTheActionAndKeepTheReasonInDetails() {
        val expected = mapOf(
            0x80108b10L to "Stop Remote Play on the other device (PS Portal, the PS app or another DELOS) or wait a minute, then try again.",
            0x80108b15L to "The console's Remote Play stopped; restart the console.",
            0x80108b11L to "The console uses a Remote Play version DELOS does not support yet. Update the console's system software or DELOS.",
        )
        for ((reason, sentence) in expected) {
            val error = com.limelight.ps.PsException("ctrl refused", reason, 403)
            val text = describePlayStationStreamFailure(res, "Remote Play session", error.stageErrorCode, "Living room PS5")
            assertEquals(sentence, text.sentence)
            assertEquals(
                if (reason == 0x80108b10L) "Another device is using Remote Play on Living room PS5" else "Couldn't start the stream",
                text.title,
            )
            assertTrue(text.details.contains("Remote Play session"))
            assertTrue(text.details.contains("RP-Application-Reason: 0x${reason.toString(16)}"))
            assertFalse(text.sentence.contains(reason.toString(16)))
        }
    }

    @Test
    fun unknownPlayStationFailuresKeepTheGenericPath() {
        assertEquals(
            ResultText("Couldn't start the stream", "Something went wrong while connecting to the console.", "Failed to start Remote Play session (error -1)"),
            describePlayStationStreamFailure(res, "Remote Play session", -1, "PS5"),
        )
        val unknownCode = 0x80108b99L.toInt()
        val generic = describeConsoleStreamFailure(res, "Remote Play session", unknownCode)
        val unknown = describePlayStationStreamFailure(res, "Remote Play session", unknownCode, "PS5")
        assertEquals(generic.title, unknown.title)
        assertEquals(generic.sentence, unknown.sentence)
        assertTrue(unknown.details.contains("0x80108b99"))
        assertEquals(
            describeStreamFailure(res, "video stream", -1, null, false, true),
            describePlayStationStreamFailure(res, "video stream", -1, "PS5", true),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StreamResultIntentTest {
    private val result = StreamResult(
        StreamResultKind.CONNECTION_LOST, "Connection lost", "The connection to the PC ended unexpectedly.", "Error code: -7",
        "pc-uuid", "Desk", 1234, "Game", product = "PRODUCT",
    )

    @Test
    fun aResultReachesTheShellOnceAndIsClearedFromTheIntent() {
        val intent = result.putInto(Intent())
        val taken = StreamResult.take(intent)
        assertNotNull(taken)
        assertEquals(result.copy(id = taken!!.id), taken)
        // The intent stays with the activity (recreation, resume): the result is gone from it
        assertNull(StreamResult.take(intent))
    }

    @Test
    fun anIntentWithoutAResultOrWithAnUnknownKindGivesNothing() {
        assertNull(StreamResult.take(null))
        assertNull(StreamResult.take(Intent()))
        assertNull(StreamResult.take(result.putInto(Intent()).putExtra("DelosResultKind", "SOMETHING_ELSE")))
    }

    @Test
    fun aResultWithoutDetailsKeepsThemNull() {
        val closed = StreamResult(StreamResultKind.HOST_CLOSED, hostClosedToast(ApplicationProvider.getApplicationContext<Context>().resources, "Desk"), "", null, "pc-uuid", "Desk", -1, "")
        val taken = StreamResult.take(closed.putInto(Intent()))!!
        assertEquals(StreamResultKind.HOST_CLOSED, taken.kind)
        assertNull(taken.details)
        assertEquals("Desk ended the stream", taken.title)
    }
}
