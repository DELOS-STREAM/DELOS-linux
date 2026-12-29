package com.limelight.xbox

import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What stands between the transport and the parts every stream shares: the decoder, the controller, the motors and the sound's frames. */
class XboxStreamPartsTest {
    /** Writes down what the decoder is asked. */
    internal class Renderer(private val setupResult: Int = 0) : VideoDecoderRenderer() {
        val calls = ArrayList<String>()
        var answer = MoonBridge.DR_OK
        /** The most lines this decoder takes. */
        var lines = Int.MAX_VALUE
        override fun setup(format: Int, width: Int, height: Int, redrawRate: Int): Int { calls += "setup $width×$height@$redrawRate"; return if (height > lines) -1 else setupResult }
        override fun start() { calls += "start" }
        /** Whether the thread that stopped it could wait for the decoder's own threads. */
        var stopCouldWait = true
        override fun stop() { calls += "stop"; stopCouldWait = !Thread.currentThread().isInterrupted }
        /** Set: the decoder hangs with the next picture until the stream gives up. */
        @Volatile var hanging: java.util.concurrent.CountDownLatch? = null
        /** Set: what the decoder throws from now on. */
        @Volatile var broken: RuntimeException? = null
        override fun prepareForStop() { super.prepareForStop(); hanging?.countDown() }
        override fun submitDecodeUnit(data: ByteArray, length: Int, type: Int, number: Int, frameType: Int, latency: Char, firstUs: Long, completeUs: Long): Int {
            val kind = when (type) { MoonBridge.BUFFER_TYPE_SPS -> "sps"; MoonBridge.BUFFER_TYPE_PPS -> "pps"; else -> "data" }
            broken?.let { throw it }
            hanging?.await()
            calls += "$kind $number ${if (frameType == MoonBridge.FRAME_TYPE_IDR) "key" else "delta"} $length"
            return answer
        }
        override fun setFrameTimesAreNanoTime() { calls += "nanoTime" }
        override fun followArrivalRate() { calls += "arrivalRate" }
        override fun changeSize(width: Int, height: Int) { calls += "size $width×$height" }
        override fun cleanup() { calls += "cleanup" }
        var asked: Pair<Int, Int>? = null
        override fun askedSize(width: Int, height: Int) { if ("start" !in calls) asked = width to height }
        override fun getCapabilities() = 0
        override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {}
        fun take() = calls.toList().also { calls.clear() }
    }

    private val sizes = ArrayList<Pair<Int, Int>>()
    private fun video(renderer: Renderer) = XboxVideo(renderer, { 60 }, XboxLog {}) { w, h -> sizes += w to h }

    @Test fun theDecoderSideKnowsTheSizeAskedForBeforeItIsSetUp() {
        val renderer = Renderer()
        XboxVideo(renderer, { 60 }, XboxLog {}, wanted = { XboxWantedPicture(1280, 720, 60, "720HQ") }) { _, _ -> }.picture(key(1, 1920, 1080))
        assertEquals(1280 to 720, renderer.asked)
        val own = Renderer()
        video(own).picture(key(1, 1920, 1080))
        assertEquals("the console's own choice", 0 to 0, own.asked)
    }

    @Test fun theFirstKeyframeSetsTheDecoderUpAndAnotherSizeChangesItBeforeItsPicture() {
        val renderer = Renderer()
        val video = video(renderer)
        assertFalse("without a keyframe there is nothing to start with", video.picture(delta(1)))
        assertEquals(emptyList<String>(), renderer.take())
        assertTrue(video.picture(key(2, 1920, 1080)))
        assertEquals(listOf("nanoTime", "arrivalRate", "setup 1920×1080@60", "start", "sps 2 key 4", "pps 2 key 2", "data 2 key 9"), renderer.take())
        assertTrue(video.picture(delta(3)))
        assertTrue("a keyframe of the same size is only a picture", video.picture(key(4, 1920, 1080)))
        assertEquals(listOf("data 3 delta 9", "sps 4 key 4", "pps 4 key 2", "data 4 key 9"), renderer.take())
        assertTrue(video.picture(key(5, 2560, 1440)))
        assertEquals(listOf("size 2560×1440", "sps 5 key 4", "pps 5 key 2", "data 5 key 9"), renderer.take())
        assertEquals("the stream starts once", listOf(1920 to 1080), sizes)
        video.close()
        video.close()
        assertEquals(listOf("stop", "cleanup"), renderer.take())
    }

    @Test fun aDecoderThatWantsAKeyframeOrCannotStartSaysSo() {
        val renderer = Renderer()
        val video = video(renderer)
        video.picture(key(1, 1280, 720))
        renderer.answer = MoonBridge.DR_NEED_IDR
        assertFalse(video.picture(delta(2)))
        val refused = video(Renderer(setupResult = -1))
        assertEquals(XboxFailure.DECODER, assertThrows(XboxException::class.java) { refused.picture(key(1, 1280, 720)) }.failure)
        assertFalse(refused.running)
    }

    @Test fun aPictureTooLargeForTheDecoderIsLetGoUntilASmallerOneComes() {
        val renderer = Renderer().apply { lines = 1080 }
        val asked = ArrayList<Pair<Int, Int>>()
        val video = XboxVideo(renderer, { 60 }, XboxLog {}, { w, h -> asked += w to h; 1920L * 1080 }) { w, h -> sizes += w to h }
        assertFalse(video.picture(key(1, 2560, 1440, 1_000_000)))
        assertFalse(video.picture(key(2, 2560, 1440, 2_000_000)))
        assertFalse("no decoder yet", video.picture(delta(3)))
        assertTrue(video.picture(key(4, 1920, 1080, 3_000_000)))
        assertEquals("asked once, and the large ones never reach the decoder", listOf(2560 to 1440), asked)
        assertEquals(listOf("setup 2560×1440@60", "setup 1920×1080@60"), renderer.take().filter { it.startsWith("setup") })
        assertEquals(listOf(1920 to 1080), sizes)
        // A larger one in the middle of the stream: the pictures around it go on, and its time is counted anew
        assertFalse(video.picture(key(5, 2560, 1440, 50_000_000)))
        assertTrue(video.picture(key(6, 1920, 1080, 51_000_000)))
        assertFalse(video.picture(key(7, 2560, 1440, 70_000_000)))
        assertTrue(renderer.take().none { it.startsWith("size") })
        val failure = assertThrows(XboxException::class.java) { video.picture(key(8, 2560, 1440, 70_000_001 + XboxVideo.SMALLER_LIMIT_US)) }
        assertEquals(XboxFailure.DECODER to "no_smaller_picture", failure.failure to failure.code)
    }

    @Test fun everyButtonAndTheEndsOfEveryAxisArriveAsTheConsoleTakesThem() {
        val pairs = mapOf(
            ControllerPacket.A_FLAG to XboxButton.A, ControllerPacket.B_FLAG to XboxButton.B, ControllerPacket.X_FLAG to XboxButton.X, ControllerPacket.Y_FLAG to XboxButton.Y,
            ControllerPacket.UP_FLAG to XboxButton.UP, ControllerPacket.DOWN_FLAG to XboxButton.DOWN, ControllerPacket.LEFT_FLAG to XboxButton.LEFT,
            ControllerPacket.RIGHT_FLAG to XboxButton.RIGHT, ControllerPacket.LB_FLAG to XboxButton.LB, ControllerPacket.RB_FLAG to XboxButton.RB,
            ControllerPacket.LS_CLK_FLAG to XboxButton.LS, ControllerPacket.RS_CLK_FLAG to XboxButton.RS, ControllerPacket.PLAY_FLAG to XboxButton.MENU,
            ControllerPacket.BACK_FLAG to XboxButton.VIEW, ControllerPacket.SPECIAL_BUTTON_FLAG to XboxButton.XBOX, ControllerPacket.TOUCHPAD_FLAG to 0,
        )
        for ((flag, button) in pairs) assertEquals(XboxPad(buttons = button), XboxPads.of(flag, 0, 0, 0, 0, 0, 0))
        assertEquals(pairs.values.sum(), XboxPads.of(pairs.keys.reduce(Int::or), 0, 0, 0, 0, 0, 0).buttons)
        val ends = XboxPads.of(0, -1, 1, Short.MIN_VALUE, Short.MAX_VALUE, -5, 0)
        assertEquals(XboxPad(0, 65535, 257, -32767, 32767, -5, 0), ends)
    }

    private val clock = FakeClock()
    private val played = ArrayList<String>()
    private val start = clock.now()
    private val rumbles = XboxRumblePlayer(clock) { pad, l, r, lt, rt -> played += "${clock.now() - start}: $pad $l $r $lt $rt" }

    @Test fun aRumbleEndsByItselfAndRepeatsAfterItsPause() {
        rumbles.rumble(XboxRumble(0, 100, 50, 0, 10, durationMs = 200, delayMs = 100, repeat = 1))
        clock.sleep(5_000)
        assertEquals(listOf("0: 0 65535 32767 0 6553", "200: 0 0 0 0 0", "300: 0 65535 32767 0 6553", "500: 0 0 0 0 0"), played)
    }

    @Test fun aRumbleUntilTheNextOneIsHeldWithoutStartingAnewEveryTime() {
        rumbles.rumble(XboxRumble(0, 40, 0, 0, 0, 2550, 0, 235))
        clock.sleep(700_000)
        val on = played.dropLast(1)
        assertEquals("once in 26 s, before the app's motors stop by themselves", 24, on.size)
        assertTrue(on.toString(), on.all { it.endsWith(": 0 26214 0 0 0") } && on.zipWithNext { a, b -> b.substringBefore(':').toInt() - a.substringBefore(':').toInt() }.all { it in 2550..60_000 })
        assertEquals("and over after all its repeats", "${2550 * 236}: 0 0 0 0 0", played.last())
    }

    @Test fun aNewRumbleTakesThePlaceOfTheOldAndZeroStops() {
        rumbles.rumble(XboxRumble(1, 100, 0, 0, 0, 2550, 0, 235))
        clock.sleep(1500)
        rumbles.rumble(XboxRumble(1, 0, 0, 0, 0, 2550, 0, 235))
        clock.sleep(5_000)
        assertEquals("a stop with a duration is still a stop", listOf("0: 1 65535 0 0 0", "1500: 1 0 0 0 0"), played)
        played.clear()
        rumbles.rumble(XboxRumble(9, 100, 0, 0, 0, 1000, 0, 0))
        rumbles.rumble(XboxRumble(0, 100, 0, 0, 0, 1000, 0, 0))
        rumbles.close()
        rumbles.rumble(XboxRumble(0, 100, 0, 0, 0, 1000, 0, 0))
        clock.sleep(5_000)
        assertEquals("the end stops the motors, and an unknown controller has none", listOf("6500: 0 65535 0 0 0", "6500: 0 0 0 0 0"), played)
    }

    @Test fun theFirstOpusPacketTellsTheLengthOfAFrame() {
        fun samples(vararg bytes: Int) = XboxSound.samples(ByteArray(bytes.size) { bytes[it].toByte() })
        assertEquals("CELT 20 ms, as the console sends", 960, samples(31 shl 3))
        assertEquals("CELT 2.5 ms", 120, samples(16 shl 3))
        assertEquals("SILK 60 ms", 2880, samples(3 shl 3))
        assertEquals("hybrid 10 ms, two frames", 960, samples((12 shl 3) or 1))
        assertEquals("three frames of 5 ms", 720, samples((29 shl 3) or 3, 3))
        assertNull(samples())
        assertNull("a count is missing", samples(3))
        assertNull("more than a packet may hold", samples((3 shl 3) or 3, 48))
    }

    companion object {
        internal fun key(number: Int, width: Int, height: Int, us: Long = 2) =
            XboxVideoFrame(ByteArray(20), 9, ByteArray(4), ByteArray(2), width, height, number, 1, us)
        internal fun delta(number: Int) = XboxVideoFrame(ByteArray(20), 9, null, null, 0, 0, number, 1, 2)
    }
}
