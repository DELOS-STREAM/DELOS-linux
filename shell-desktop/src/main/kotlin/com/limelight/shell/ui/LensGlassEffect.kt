package com.limelight.shell.ui

import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** [LensGlass] always runs on the desktop: Skia has the same shaders as Android 13. */
internal val lensGlassRuns: Boolean = true

/**
 * Whether several passes are put together in a layer of their own first. The window has no alpha: on the Steam Deck the Darken pass of small
 * regular glass read it as transparent and left black corners round the pill (owner, 2026-12-31).
 */
internal val lensGlassJoins: Boolean = true

private val lensGlassRuntime by lazy { RuntimeEffect.makeForShader(LENS_GLASS_SHADER) }

/** [LENS_GLASS_SHADER] with [u] over a blur of [sigma] px (0: none). */
internal fun lensGlassEffect(u: LensUniforms, sigma: Float): RenderEffect? {
    val b = RuntimeShaderBuilder(lensGlassRuntime)
    b.uniform("origin", u.origin.x, u.origin.y)
    b.uniform("captured", u.captured.width, u.captured.height)
    b.uniform("size", u.size.width, u.size.height)
    b.uniform("radius", u.radius)
    b.uniform("lens", u.depth, u.pull)
    b.uniform("oblique", u.oblique)
    b.uniform("unit", u.unit)
    b.uniform("curve", u.curve[0], u.curve[1], u.curve[2], u.curve[3])
    b.uniform("chroma", u.chroma[0], u.chroma[1])
    b.uniform("edge", u.edge[0], u.edge[1], u.edge[2])
    b.uniform("axis", u.axis.x, u.axis.y)
    b.uniform("floor_", u.floor)
    b.uniform("tint", u.tint.red, u.tint.green, u.tint.blue, u.tint.alpha)
    b.uniform("over", u.over)
    b.uniform("soft", u.soft)
    b.uniform("press", u.press[0], u.press[1], u.press[2], u.press[3])
    val blurred = if (sigma > .55f) ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP) else null
    return ImageFilter.makeRuntimeShader(b, "content", blurred).asComposeRenderEffect()
}
