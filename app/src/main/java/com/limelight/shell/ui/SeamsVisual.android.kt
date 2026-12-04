package com.limelight.shell.ui

import android.annotation.SuppressLint
import android.graphics.Paint
import android.os.Build
import android.provider.Settings
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalView
import com.limelight.shell.platform.Context

internal fun systemAnimatorsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

@SuppressLint("SuspiciousCompositionLocalModifierRead")
internal fun CompositionLocalConsumerModifierNode.rowNavigationWindow(): Any = currentValueOf(LocalView)

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal fun supportsHyperspaceTunnel() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal class TunnelShader(source: String) {
    private val shader = makeShader(source)
    fun setFloatUniform(name: String, vararg values: Float) = setUniform(shader, name, values)
    private val brush = ShaderBrush(shader)
    fun brush() = brush

    companion object {
        @SuppressLint("NewApi") // Constructed only after supportsHyperspaceTunnel().
        private fun makeShader(source: String) = android.graphics.RuntimeShader(source)

        @SuppressLint("NewApi") // Only a shader made after the API check reaches this call.
        private fun setUniform(shader: android.graphics.RuntimeShader, name: String, values: FloatArray) =
            shader.setFloatUniform(name, values)
    }
}

internal class PlateShadow {
    private val clip by lazy { Path() }
    private val paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK } }
    private var lastBlur = Float.NaN
    private var lastOffset = Float.NaN
    private var lastColor = 0

    fun draw(scope: DrawScope, radius: Float, innerRadius: Float, spread: Float, blur: Float, offset: Float, color: Color) = with(scope) {
        val argb = color.toArgb()
        if (blur != lastBlur || offset != lastOffset || argb != lastColor) {
            paint.setShadowLayer(blur, 0f, offset, argb)
            lastBlur = blur
            lastOffset = offset
            lastColor = argb
        }
        clip.asAndroidPath().apply {
            rewind()
            addRoundRect(0f, 0f, size.width, size.height, radius, radius, android.graphics.Path.Direction.CW)
        }
        clipPath(clip, ClipOp.Difference) {
            drawIntoCanvas {
                it.nativeCanvas.drawRoundRect(-spread, -spread, size.width + spread, size.height + spread, innerRadius, innerRadius, paint)
            }
        }
    }
}
