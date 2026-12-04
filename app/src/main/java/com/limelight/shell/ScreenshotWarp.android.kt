package com.limelight.shell

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import com.limelight.shell.platform.StreamBitmap
import com.limelight.shell.platform.StreamRect

/** The capture effect's lens ([SCREENSHOT_WARP]), or null below Android 13 (no RuntimeShader): older devices get the flash and the motes. */
internal fun screenshotLens(): ScreenshotLens? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else RuntimeLens()

/** The lens over a copied stream picture. */
internal interface ScreenshotLens {
    /** The copied [bitmap] (the video at [rect] in the window) bent by a wave at [center] with these uniforms. */
    fun brush(bitmap: StreamBitmap, rect: StreamRect, center: Offset, radius: Float, width: Float, strength: Float, light: Float, appear: Float): Brush
}

/** Everything that names [RuntimeShader] (Android 13+), in a class loaded only behind the version check (as Shockwave's lens, issue #160). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class RuntimeLens : ScreenshotLens {
    private val shader = RuntimeShader(SCREENSHOT_WARP)

    override fun brush(bitmap: StreamBitmap, rect: StreamRect, center: Offset, radius: Float, width: Float, strength: Float, light: Float, appear: Float): Brush {
        shader.setInputShader("picture", BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setFloatUniform("center", center.x, center.y)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("width", width)
        shader.setFloatUniform("strength", strength)
        shader.setFloatUniform("light", light)
        shader.setFloatUniform("video", rect.left.toFloat(), rect.top.toFloat(), rect.width().toFloat(), rect.height().toFloat())
        shader.setFloatUniform("pictureSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        shader.setFloatUniform("appear", appear)
        return ShaderBrush(shader)
    }
}
