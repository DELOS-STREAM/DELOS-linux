package com.limelight.shell.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect

/** The shockwave's lens ([Shockwave.SHADER] with these uniforms), or null below Android 13 (no RuntimeShader). */
internal fun shockwaveEffect(center: Offset, radius: Float, lensWidth: Float, strength: Float, light: Float, size: Size): androidx.compose.ui.graphics.RenderEffect? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else Warp.effect(center, radius, lensWidth, strength, light, size)

/**
 * Everything that names [RuntimeShader] (Android 13+), in a class of its own that is loaded only behind the version check: a
 * reference to the class in [Shockwave] itself, even a cast of a null shader, ends the app on Android 10 to 12 (issue #160).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object Warp {
    private val shader = RuntimeShader(Shockwave.SHADER)

    fun effect(center: Offset, radius: Float, lensWidth: Float, strength: Float, light: Float, size: Size): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("center", center.x, center.y)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("width", lensWidth)
        shader.setFloatUniform("strength", strength)
        shader.setFloatUniform("light", light)
        return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}
