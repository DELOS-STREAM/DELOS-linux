// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Original procedural offline illustration: no downloaded game art or real metadata. */
internal fun artworkFixture(kind: String, title: String = "ASTER VALLEY"): ByteArray {
    val (w, h) = when (kind) { "cover" -> 600 to 900; "logo" -> 900 to 240; else -> 1920 to 900 }
    val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    if (kind != "logo") {
        g.paint = GradientPaint(0f, 0f, Color(17, 40, 69), w.toFloat(), h.toFloat(), Color(148, 68, 92)); g.fillRect(0, 0, w, h)
        g.color = Color(247, 204, 138); g.fillOval(w * 2 / 3, h / 8, h / 4, h / 4)
        for (i in 0..35) { g.color = Color(255,255,255,150);g.fillOval((i * 137 + 41) % w, (i * 67 + 21) % (h / 2), 3,3) }
        for (i in 0..4) {
            g.color = Color(14 + i * 5, 31 + i * 7, 52 + i * 9)
            val y = h / 2 + i * h / 14
            g.fillPolygon(intArrayOf(-w/4, w/4, w/2,w*3/4,w+w/4),intArrayOf(h,y,h*3/4,y-80,h),5)
        }
    }
    g.color = Color(247, 224, 180);g.font = Font("SansSerif", Font.BOLD, if (kind == "logo") 85 else if (kind == "cover") 44 else 75)
    if (kind != "hero") g.drawString(title, if (kind == "logo") 12 else 32, if (kind == "logo") 130 else h - 72)
    if (kind != "logo" && kind != "hero") { g.font = Font("SansSerif",Font.PLAIN,if (kind == "cover") 16 else 25);g.drawString("OFFLINE ARTWORK FIXTURE",32,h-32) }
    g.dispose()
    return ByteArrayOutputStream().use { out -> ImageIO.write(image,"png",out);out.toByteArray() }
}
