package com.limelight.shell.ui

import android.app.Instrumentation
import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.Bundle
import android.util.Log
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The tunnels at given moments as PNG files, to hold them against the prototype's pixel by pixel. Draws with the app's own [TunnelRenderer],
 * every particle, 1920 × 1080; no screen and no stream is started. The moments, one a line in the app's files as `tunnel-frames.txt`:
 * `name tunnel side clock travel progress opening [text x y halfWidth halfHeight]`. The pictures go to `tunnel-frames/` beside it.
 */
class TunnelPictureInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    private class Shown : TunnelProbe {
        val pixels: ByteBuffer = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4)
        @Volatile var done = CountDownLatch(1)

        override fun begin() = Unit
        override fun end() {
            pixels.clear()
            GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        }
        override fun presented() = done.countDown()
    }

    override fun onStart() {
        val report = StringBuilder()
        val files = targetContext.filesDir
        val out = File(files, "tunnel-frames").apply { deleteRecursively(); mkdirs() }
        val shown = Shown()
        var ok = false
        try {
            TunnelRenderer.probe = shown
            TunnelRenderer.wholeDust = true
            for (line in File(files, "tunnel-frames.txt").readLines().filter { it.isNotBlank() }) {
                val part = line.trim().split(Regex("\\s+"))
                val number = part.drop(3).map(String::toFloat)
                val side = PlatformSide.valueOf(part[2].uppercase())
                val colors = side.passageColors(Appearance(), null, tunnel = true)
                val text = if (number.size >= 8) TunnelText(number[4], number[5], number[6], number[7]) else TunnelText(9f, 9f, .2f, .1f)
                val output = TunnelRenderer.open(LaunchTunnel.valueOf(part[1].uppercase()), side.tunnelColours(colors), WIDTH, HEIGHT, TunnelText.ceiling(colors.text2))
                shown.done = CountDownLatch(1)
                output.draw(TunnelFrame(number[0], number[1], number[2], number[3], text))
                check(shown.done.await(20, TimeUnit.SECONDS)) { "no frame of $line" }
                output.release()
                // GL counts its rows from below; the colours are premultiplied, as a picture over black
                val row = ByteArray(WIDTH * 4)
                val turned = ByteBuffer.allocate(WIDTH * HEIGHT * 4)
                for (y in HEIGHT - 1 downTo 0) {
                    shown.pixels.position(y * WIDTH * 4)
                    shown.pixels.get(row)
                    for (x in 3 until row.size step 4) row[x] = -1
                    turned.put(row)
                }
                turned.rewind()
                val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(turned) }
                File(out, "${part[0]}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                report.append(part[0]).append('\n')
            }
            ok = true
        } catch (e: Exception) {
            report.append("FAIL: ").append(Log.getStackTraceString(e))
        } finally {
            TunnelRenderer.probe = null
            TunnelRenderer.wholeDust = false
        }
        finish(if (ok) -1 else 0, Bundle().apply { putString("stream", report.toString()) })
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
    }
}
