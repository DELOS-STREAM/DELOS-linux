package com.limelight.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader

/** The capture effect's lens on the desktop: the same shader as Android's RuntimeShader ([SCREENSHOT_WARP]), run by Skia. */
internal fun screenshotLens(): ScreenshotLens? = SkiaLens()

/** The lens over a copied stream picture. */
internal interface ScreenshotLens {
    /** The copied [bitmap] (the video at [rect] in the window) bent by a wave at [center] with these uniforms. */
    fun brush(bitmap: StreamBitmap, rect: StreamRect, center: Offset, radius: Float, width: Float, strength: Float, light: Float, appear: Float): Brush
}

private class SkiaLens : ScreenshotLens {
    private val builder = RuntimeShaderBuilder(RuntimeEffect.makeForShader(SCREENSHOT_WARP))
    private var source: StreamBitmap? = null
    private var picture: Shader? = null

    override fun brush(bitmap: StreamBitmap, rect: StreamRect, center: Offset, radius: Float, width: Float, strength: Float, light: Float, appear: Float): Brush {
        // One image shader per copied picture (Android makes a BitmapShader per frame; Skia's would copy the pixels each time)
        if (source !== bitmap) {
            source = bitmap
            picture = Image.makeFromBitmap(bitmap.asSkiaBitmap()).makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
        }
        builder.child("picture", picture!!)
        builder.uniform("center", center.x, center.y)
        builder.uniform("radius", radius)
        builder.uniform("width", width)
        builder.uniform("strength", strength)
        builder.uniform("light", light)
        builder.uniform("video", rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(), rect.height().toFloat())
        builder.uniform("pictureSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        builder.uniform("appear", appear)
        return ShaderBrush(builder.makeShader().asComposeShader())
    }
}
