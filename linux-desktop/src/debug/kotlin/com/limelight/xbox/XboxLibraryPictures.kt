// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.xbox

import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** XboxLibraryFake's drawn pictures on the desktop: two hues of the game's own, a few shapes, and on a cover its name. */
internal fun drawFakePicture(file: File, address: String, kind: CloudPicture, names: List<String>) {
    val n = address.split(':')[1].toInt()
    val width = if (kind == CloudPicture.COVER) 320 else 960
    val height = if (kind == CloudPicture.COVER) 480 else 540
    val hue = n * 47f % 360
    // Every ninth is nearly white and every eleventh nearly black: what stands on a picture must be readable on them too
    val light = if (n % 9 == 4) .97f else if (n % 11 == 6) .12f else .8f
    val strong = if (n % 9 == 4) .12f else .7f
    fun colour(h: Float, s: Float, v: Float, alpha: Int = 255) = Color(Color.HSBtoRGB(h % 360 / 360, s, v)).let { Color(it.red, it.green, it.blue, alpha) }
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.paint = GradientPaint(0f, 0f, colour(hue, strong, light), width.toFloat(), height.toFloat(), colour(hue + 70, strong, light * .55f))
    g.fillRect(0, 0, width, height)
    val seed = java.util.Random(address.hashCode().toLong())
    repeat(6) {
        g.color = colour(hue + seed.nextInt(90), strong * .8f, minOf(1f, light * 1.2f), 60)
        val x = seed.nextInt(width)
        val y = seed.nextInt(height)
        val r = (width * (.08f + seed.nextFloat() * .25f)).toInt()
        g.fillOval(x - r, y - r, 2 * r, 2 * r)
    }
    if (kind == CloudPicture.COVER) {
        g.color = if (light > .9f) Color.BLACK else Color.WHITE
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 40)
        val lines = ArrayList<String>()
        for (word in "${names[n % names.size]}${if (n >= names.size) " ${n / names.size + 1}" else ""}".split(' ')) {
            val longer = lines.lastOrNull()?.let { "$it $word" }
            if (longer != null && g.fontMetrics.stringWidth(longer) <= width - 48) lines[lines.size - 1] = longer else lines += word
        }
        lines.forEachIndexed { i, line -> g.drawString(line, (width - g.fontMetrics.stringWidth(line)) / 2, (height * .62f).toInt() + (i + 1) * g.fontMetrics.height) }
    }
    g.dispose()
    file.parentFile?.mkdirs()
    ImageIO.write(image, "png", file)
}
