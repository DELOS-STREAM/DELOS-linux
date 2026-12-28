package com.limelight.shell.xbox

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.limelight.shell.platform.Log
import java.awt.image.BufferedImage
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** [XboxWave.PROGRAM] on the GPU, as on Android (XboxWaveShader.android.kt), run by Skia's RuntimeEffect. */
internal object XboxWaveShader {
    private val program: RuntimeShaderBuilder? by lazy {
        try {
            RuntimeShaderBuilder(RuntimeEffect.makeForShader(XboxWave.PROGRAM)).also { it.set(XboxWave.SHAPE) }
        } catch (e: RuntimeException) {
            Log.w("XboxWaveShader", "The XBOX background does not compile: ${e.message}") // l10n-ignore
            null
        }
    }

    private val frame = XboxWave.Frame()

    /** Whether this device can draw it. */
    val available: Boolean get() = program != null

    /** Draws the wave [seconds] into its clock on a canvas in stage px, [width] × [height] of them. */
    fun draw(scope: DrawScope, width: Float, height: Float, seconds: Float, greens: XboxWave.Greens) {
        val program = program ?: return
        program.set(greens.uniforms)
        program.uniform("light", if (greens.dark) 0f else 1f)
        program.uniform("size", width, height)
        program.set(frame.at(seconds, greens))
        scope.drawRect(ShaderBrush(program.makeShader().asComposeShader()), size = Size(width, height))
    }

    private fun RuntimeShaderBuilder.set(uniforms: Map<String, FloatArray>) = uniforms.forEach { (name, value) -> uniform(name, value) }
}

/** The picture of [width] × [height] [pixels] (ARGB). */
internal fun waveBitmap(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, width, height, pixels, 0, width) }.toComposeImageBitmap()
