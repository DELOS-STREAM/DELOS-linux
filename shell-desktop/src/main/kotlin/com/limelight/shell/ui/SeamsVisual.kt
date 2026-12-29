package com.limelight.shell.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.platform.Context
import com.limelight.shell.screens.BlurredRoundRect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** Desktop has no common system animator scale; the app's reduced motion setting still applies. */
internal fun systemAnimatorsOff(context: Context) = false

internal fun CompositionLocalConsumerModifierNode.rowNavigationWindow(): Any = currentValueOf(LocalWindowInfo)
internal fun supportsHyperspaceTunnel() = true

internal class TunnelShader(source: String) {
    private val shader = RuntimeShaderBuilder(RuntimeEffect.makeForShader(source))
    fun setFloatUniform(name: String, vararg values: Float) {
        when (values.size) {
            1 -> shader.uniform(name, values[0])
            2 -> shader.uniform(name, values[0], values[1])
            3 -> shader.uniform(name, values[0], values[1], values[2])
            4 -> shader.uniform(name, values[0], values[1], values[2], values[3])
            else -> error("Unsupported tunnel uniform width")
        }
    }
    fun brush() = ShaderBrush(shader.makeShader().asComposeShader())
}

internal class PlateShadow {
    private val clip by lazy { Path() }
    private val shadow by lazy { BlurredRoundRect() }

    fun draw(scope: DrawScope, radius: Float, innerRadius: Float, spread: Float, blur: Float, offset: Float, color: Color) = with(scope) {
        clip.rewind()
        clip.addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(radius)))
        clipPath(clip, ClipOp.Difference) {
            shadow.draw(this, -spread, offset - spread, size.width + spread, size.height + spread + offset, innerRadius, color, blur)
        }
    }
}
