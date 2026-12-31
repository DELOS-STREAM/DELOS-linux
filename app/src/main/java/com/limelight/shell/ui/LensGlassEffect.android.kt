package com.limelight.shell.ui

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

/** Whether [LensGlass] can run: runtime shaders came with Android 13; 12 keeps Haze's glass ([glassStyle]). */
internal val lensGlassRuns: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Whether several passes are put together in a layer of their own first. Not here: Android blends them in the window as they are. */
internal val lensGlassJoins: Boolean = false

/** [LENS_GLASS_SHADER] with [u] over a blur of [sigma] px (0: none), or null below Android 13. */
internal fun lensGlassEffect(u: LensUniforms, sigma: Float): RenderEffect? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else LensGlassShader.effect(u, sigma)

/** All that names [RuntimeShader], in a class loaded only behind the version check, as [DissolveShader]; an effect keeps the uniforms it was made with. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object LensGlassShader {
    private val shader by lazy { RuntimeShader(LENS_GLASS_SHADER) }

    fun effect(u: LensUniforms, sigma: Float): RenderEffect {
        val s = shader
        s.setFloatUniform("origin", u.origin.x, u.origin.y)
        s.setFloatUniform("captured", u.captured.width, u.captured.height)
        s.setFloatUniform("size", u.size.width, u.size.height)
        s.setFloatUniform("radius", u.radius)
        s.setFloatUniform("lens", u.depth, u.pull)
        s.setFloatUniform("oblique", u.oblique)
        s.setFloatUniform("unit", u.unit)
        s.setFloatUniform("curve", u.curve)
        s.setFloatUniform("chroma", u.chroma)
        s.setFloatUniform("edge", u.edge)
        s.setFloatUniform("axis", u.axis.x, u.axis.y)
        s.setFloatUniform("floor_", u.floor)
        s.setFloatUniform("tint", u.tint.red, u.tint.green, u.tint.blue, u.tint.alpha)
        s.setFloatUniform("over", u.over)
        s.setFloatUniform("soft", u.soft)
        s.setFloatUniform("press", u.press)
        val glass = android.graphics.RenderEffect.createRuntimeShaderEffect(s, "content")
        // The platform's blur takes a radius: sigma = .57735 radius + .5
        val radius = (sigma - .5f) / .57735f
        if (radius <= .1f) return glass.asComposeRenderEffect()
        return android.graphics.RenderEffect.createChainEffect(glass, android.graphics.RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)).asComposeRenderEffect()
    }
}
