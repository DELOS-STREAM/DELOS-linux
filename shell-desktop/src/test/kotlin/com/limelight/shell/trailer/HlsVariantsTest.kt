package com.limelight.shell.trailer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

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
    fun `a Steam trailer's ladder runs from 1080p down to 360p, each variant with the sound rendition`() {
        val audio = "${dir}hls_264_4_audio.m3u8"
        assertEquals(
            listOf(0, 1, 2, 3).map { HlsVariants.Choice("${dir}hls_264_${it}_video.m3u8", audio) },
            HlsVariants.ladder(steam, base),
        )
    }

    @Test
    fun `the best variant leads even when the playlist lists it last`() {
        val lowFirst = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720
            https://cdn.example/high/index.m3u8
        """.trimIndent()
        assertEquals(
            listOf(HlsVariants.Choice("https://cdn.example/high/index.m3u8", null), HlsVariants.Choice("${dir}low/index.m3u8", null)),
            HlsVariants.ladder(lowFirst, base),
        )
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
        assertEquals("${dir}main.m3u8", HlsVariants.ladder(renditions, base).single().audio)
    }

    @Test
    fun `a media playlist is no master and lists no variant`() {
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXTINF:3\nchunk-1.m4s\n#EXT-X-ENDLIST"
        assertFalse(HlsVariants.isMaster(media))
        assertTrue(HlsVariants.isMaster(steam))
        assertTrue(HlsVariants.ladder(media, base).isEmpty())
    }

    @Test
    fun `a trailer's qualities are read once and a step past the lowest stays at the lowest`() {
        var fetches = 0
        val variants = TrailerVariants(base) { fetches++; steam }
        assertEquals(1, variants.size)
        assertEquals(listOf("${dir}hls_264_0_video.m3u8", "${dir}hls_264_4_audio.m3u8"), variants.inputs(0))
        assertEquals(4, variants.size)
        assertEquals("${dir}hls_264_1_video.m3u8", variants.inputs(1).first())
        assertEquals("${dir}hls_264_3_video.m3u8", variants.inputs(9).first())
        assertEquals(1, fetches)
    }

    @Test
    fun `a progressive file is its only quality and needs no playlist`() {
        val file = "https://video.akamai.steamstatic.com/store_trailers/1/movie_max.mp4?t=4"
        val variants = TrailerVariants(file) { fail("no playlist") }
        assertEquals(listOf(file), variants.inputs(1))
        assertEquals(1, variants.size)
    }
}
