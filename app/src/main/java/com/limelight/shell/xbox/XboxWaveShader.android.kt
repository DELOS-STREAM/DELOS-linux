package com.limelight.shell.xbox

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope

/** [XboxWave.PROGRAM] on the GPU (Android 13+). */
internal object XboxWaveShader {
    private val program: Program? by lazy { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) compiled() else null }

    /** Whether this device can draw it. */
    val available: Boolean get() = program != null

    /** Draws the wave [seconds] into its clock on a canvas in stage px, [width] × [height] of them. */
    fun draw(scope: DrawScope, width: Float, height: Float, seconds: Float, dark: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) program?.draw(scope, width, height, seconds, dark)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun compiled(): Program? = try {
        Program(RuntimeShader(XboxWave.PROGRAM))
    } catch (e: IllegalArgumentException) {
        com.limelight.LimeLog.warning("The XBOX background does not compile: ${e.message}") // l10n-ignore
        null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class Program(private val shader: RuntimeShader) {
        private val brush = ShaderBrush(shader)
        private val frame = XboxWave.Frame()
        private var colours: Map<String, FloatArray>? = null

        init { set(XboxWave.SHAPE) }

        private fun set(uniforms: Map<String, FloatArray>) = uniforms.forEach { (name, value) -> shader.setFloatUniform(name, value) }

        fun draw(scope: DrawScope, width: Float, height: Float, seconds: Float, dark: Boolean) {
            val theme = XboxWave.colours(dark)
            if (colours !== theme) {
                colours = theme
                set(theme)
                shader.setFloatUniform("light", if (dark) 0f else 1f)
            }
            shader.setFloatUniform("size", width, height)
            set(frame.at(seconds, dark))
            scope.drawRect(brush, size = Size(width, height))
        }
    }
}

/** The picture of [width] × [height] [pixels] (ARGB). */
internal fun waveBitmap(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
