package com.limelight.shell.trailer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HlsVariantsTest {
    /** A Steam trailer's master playlist as Steam serves it (2026-12): four H.264 variants, the sound as a rendition of its own. */
    private val steam = """
        #EXTM3U
        #EXT-X-VERSION:7
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Default",AUTOSELECT=YES,DEFAULT=YES,URI="hls_264_4_audio.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=5800000,CODECS="avc1.640029,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=30,AUDIO="audio"
        hls_264_0_video.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2600000,CODECS="avc1.640029,mp4a.40.2",RESOLUTION=1280x720,FRAME-RATE=30,AUDIO="audio"
        hls_264_1_video.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=1400000,CODECS="avc1.640029,mp4a.40.2",RESOLUTION=854x480,FRAME-RATE=30,AUDIO="audio"
        hls_264_2_video.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=1000000,CODECS="avc1.640029,mp4a.40.2",RESOLUTION=640x360,FRAME-RATE=30,AUDIO="audio"
        hls_264_3_video.m3u8
    """.trimIndent()
    private val base = "https://video.akamai.steamstatic.com/store_trailers/1/2/abc/3/hls_264_master.m3u8?t=4"
    private val dir = "https://video.akamai.steamstatic.com/store_trailers/1/2/abc/3/"

    @Test
    fun `a Steam Deck screen plays the 720p variant, the smallest that fills it, with the sound rendition`() {
        val choice = HlsVariants.choose(steam, base, 1280, 800)
        assertEquals(HlsVariants.Choice("${dir}hls_264_1_video.m3u8", "${dir}hls_264_4_audio.m3u8"), choice)
    }

    @Test
    fun `a 1080p screen plays the 1080p variant`() {
        assertEquals("${dir}hls_264_0_video.m3u8", HlsVariants.choose(steam, base, 1920, 1080)?.video)
    }

    @Test
    fun `a screen held upright chooses as if turned, since Media3 lets the orientation change`() {
        assertEquals("${dir}hls_264_1_video.m3u8", HlsVariants.choose(steam, base, 800, 1280)?.video)
    }

    @Test
    fun `a screen larger than every variant plays the one with the most bandwidth`() {
        assertEquals("${dir}hls_264_0_video.m3u8", HlsVariants.choose(steam, base, 3840, 2160)?.video)
    }

    @Test
    fun `no known screen plays the one with the most bandwidth`() {
        assertEquals("${dir}hls_264_0_video.m3u8", HlsVariants.choose(steam, base, 0, 0)?.video)
    }

    @Test
    fun `a variant with its sound inside opens alone`() {
        val muxed = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720
            https://cdn.example/high/index.m3u8
        """.trimIndent()
        assertEquals(HlsVariants.Choice("https://cdn.example/high/index.m3u8", null), HlsVariants.choose(muxed, base, 1280, 800))
    }

    @Test
    fun `the default rendition of the variant's group wins over the others`() {
        val renditions = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Commentary",URI="commentary.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="Main",DEFAULT=YES,URI="main.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="b",NAME="Other",DEFAULT=YES,URI="other.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720,CODECS="avc1.640029,mp4a.40.2",AUDIO="a"
            v.m3u8
        """.trimIndent()
        assertEquals("${dir}main.m3u8", HlsVariants.choose(renditions, base, 1280, 800)?.audio)
    }

    @Test
    fun `a media playlist is no master and lists no variant`() {
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXTINF:3\nchunk-1.m4s\n#EXT-X-ENDLIST"
        assertFalse(HlsVariants.isMaster(media))
        assertTrue(HlsVariants.isMaster(steam))
        assertNull(HlsVariants.choose(media, base, 1280, 800))
    }
}
