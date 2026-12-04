package com.limelight.utils

/**
 * Pixel conversion without a Bitmap or the capture object's main-thread state: the screenshot's tone mapping, shared with DELOS for
 * Linux (its HDR stream window's screenshot, DELOS-STREAM/DELOS-linux#7).
 */
internal object ScreenshotPixels {
    fun argb(red: Float, green: Float, blue: Float, pq: Boolean): Int {
        var r = red; var g = green; var b = blue
        if (pq) {
            val lr = PQ_LUT[lutIndex(r)]; val lg = PQ_LUT[lutIndex(g)]; val lb = PQ_LUT[lutIndex(b)]
            val r7 = (1.6605f * lr - .5876f * lg - .0728f * lb).coerceAtLeast(0f)
            val g7 = (-.1246f * lr + 1.1329f * lg - .0083f * lb).coerceAtLeast(0f)
            val b7 = (-.0182f * lr - .1006f * lg + 1.1187f * lb).coerceAtLeast(0f)
            val y = .2126f * r7 + .7152f * g7 + .0722f * b7
            val k = if (y <= 0f) 0f else (y * (1f + y / WHITE2) / (1f + y)) / y
            r = srgb(r7 * k); g = srgb(g7 * k); b = srgb(b7 * k)
        }
        return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }
    private fun byte(v: Float) = (v.coerceIn(0f, 1f) * 255f + .5f).toInt()
    private fun lutIndex(v: Float) = (v.coerceIn(0f, 1f) * (LUT_SIZE - 1) + .5f).toInt()

    private fun srgb(linear: Float): Float {
        val v = linear.coerceIn(0f, 1f)
        return if (v <= .0031308f) v * 12.92f else 1.055f * Math.pow(v.toDouble(), 1 / 2.4).toFloat() - .055f
    }

    private const val LUT_SIZE = 4096
    /** Reinhard's white: 1000 nits over SDR white at 203. */
    private const val WHITE2 = (1000f / 203f) * (1000f / 203f)

    /** PQ code value (0..1) to linear light relative to SDR white (203 nits). */
    private val PQ_LUT = FloatArray(LUT_SIZE) { i ->
        val e = Math.pow(i / (LUT_SIZE - 1.0), 1 / 78.84375)
        val nits = 10000 * Math.pow(maxOf(e - .8359375, 0.0) / (18.8515625 - 18.6875 * e), 1 / .1593017578125)
        (nits / 203).toFloat()
    }
}
