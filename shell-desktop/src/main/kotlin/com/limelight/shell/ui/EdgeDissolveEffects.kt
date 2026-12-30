package com.limelight.shell.ui

import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/**
 * [EdgeDissolve] on the desktop: the same shader as Android 13's ([EdgeDissolve.SHADER]), run by Skia. Skiko's software renderer (no
 * GPU) draws the plain fade.
 */
internal val dissolveBackend: DissolveBackend =
    if (System.getProperty("skiko.renderApi").orEmpty().startsWith("SOFTWARE")) DissolveBackend.NONE else DissolveBackend.SHADER

private val dissolveRuntime by lazy { RuntimeEffect.makeForShader(EdgeDissolve.SHADER) }

/** The two passes of [EdgeDissolve.SHADER] (across the strip, then along it). */
internal fun dissolveShaderEffect(vertical: Boolean, inner: Float, outer: Float, sigma: Float): RenderEffect? {
    fun pass(dx: Float, dy: Float, input: ImageFilter?): ImageFilter {
        val builder = RuntimeShaderBuilder(dissolveRuntime)
        builder.uniform("dir", dx, dy)
        builder.uniform("axis", if (vertical) 1f else 0f)
        builder.uniform("inner", inner)
        builder.uniform("outer", outer)
        builder.uniform("sigma", sigma)
        return ImageFilter.makeRuntimeShader(builder, "content", input)
    }
    return pass(0f, 1f, pass(1f, 0f, null)).asComposeRenderEffect()
}

/** Android 12's stacked layers are never used here (the shader always runs). */
@Suppress("UNUSED_PARAMETER")
internal fun dissolveBandEffect(vertical: Boolean, rampFrom: Float, rampTo: Float, sigma: Float): RenderEffect? = null

/** Nothing: no desktop is a weak TV device ([isTvDevice]), and Battery Saver has no desktop counterpart. */
@Suppress("UnusedReceiverParameter")
internal fun CompositionLocalConsumerModifierNode.dissolveDeviceBlock(): String? = null

/** Battery Saver has no desktop counterpart. */
@Suppress("UNUSED_PARAMETER")
internal fun batterySaver(context: com.limelight.shell.platform.Context): Boolean = false

/** Whether live backdrop blur may run now ([liquidGlass]): not with Skiko's software renderer. */
@Suppress("UNUSED_PARAMETER")
internal fun liveBlurAllowed(context: com.limelight.shell.platform.Context): Boolean = dissolveBackend != DissolveBackend.NONE
