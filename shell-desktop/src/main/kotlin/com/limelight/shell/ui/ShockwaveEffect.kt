package com.limelight.shell.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** The shockwave's lens on the desktop: the same shader as Android's RuntimeShader ([Shockwave.SHADER]), run by Skia. */
private val lens by lazy { RuntimeShaderBuilder(RuntimeEffect.makeForShader(Shockwave.SHADER)) }

internal fun shockwaveEffect(center: Offset, radius: Float, lensWidth: Float, strength: Float, light: Float, size: Size): RenderEffect? {
    lens.uniform("size", size.width, size.height)
    lens.uniform("center", center.x, center.y)
    lens.uniform("radius", radius)
    lens.uniform("width", lensWidth)
    lens.uniform("strength", strength)
    lens.uniform("light", light)
    return ImageFilter.makeRuntimeShader(lens, "content", null).asComposeRenderEffect()
}
