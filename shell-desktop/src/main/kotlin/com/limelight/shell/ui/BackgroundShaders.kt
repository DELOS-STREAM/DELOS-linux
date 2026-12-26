package com.limelight.shell.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import com.limelight.shell.platform.Log
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.ui.BackgroundShaderSources.PRELUDE
import com.limelight.shell.ui.BackgroundShaderSources.SOURCES
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode

/**
 * The animated backgrounds drawn by a shader, as on Android (BackgroundShaders.android.kt): the same SkSL sources, run by Skia's
 * RuntimeEffect. Each one mixes the palette's main color ([c1]), the secondary one or the focused game's ([c2]) and the accent
 * ([c3]); [glow] scales how strongly they light the theme color.
 */
internal object BackgroundShaders {
    private val cache = HashMap<BackgroundKind, RuntimeShaderBuilder>()
    private val broken = HashSet<BackgroundKind>()

    /** Draws [kind]; false if it has no shader or its shader does not compile here (the caller falls back). */
    fun draw(scope: DrawScope, kind: BackgroundKind, w: Float, h: Float, t: Float, c1: Color, c2: Color, c3: Color, glow: Float, blend: BlendMode, dark: Boolean = true): Boolean {
        val shader = shader(kind) ?: return false
        shader.uniform("res", w, h)
        shader.uniform("t", t)
        shader.uniform("c1", c1.red, c1.green, c1.blue)
        shader.uniform("c2", c2.red, c2.green, c2.blue)
        shader.uniform("c3", c3.red, c3.green, c3.blue)
        shader.uniform("glow", glow)
        shader.uniform("dark", if (dark) 1f else 0f)
        if (kind in HALF_SIZE) scope.drawHalfSize(shader, w, h, blend)
        else scope.drawRect(ShaderBrush(shader.makeShader().asComposeShader()), size = Size(w, h), blendMode = blend)
        return true
    }

    /**
     * The backgrounds Backdrop.kt draws in a layer of half the size (SMALL_CANVAS). A Compose layer is a texture of its own size on
     * Android; here Skia replays it at the screen's pixels, so the shader would still run for every one of them ([drawHalfSize]).
     */
    private val HALF_SIZE = setOf(BackgroundKind.NEBULA, BackgroundKind.BOKEH)

    /** The shader run for every second pixel each way and scaled up: an image filter's input is rendered at the size it is needed in. */
    private fun DrawScope.drawHalfSize(shader: RuntimeShaderBuilder, w: Float, h: Float, blend: BlendMode) = clipRect(0f, 0f, w, h) {
        val small = ImageFilter.makeShader(shader.makeShader(Matrix33.makeScale(.5f)), dither = false, crop = null)
        val paint = Paint().apply {
            imageFilter = ImageFilter.makeMatrixTransform(Matrix33.makeScale(2f), SamplingMode.LINEAR, small)
            blendMode = if (blend == BlendMode.Plus) org.jetbrains.skia.BlendMode.PLUS else org.jetbrains.skia.BlendMode.SRC_OVER
        }
        drawContext.canvas.nativeCanvas.drawRect(Rect.makeWH(w, h), paint)
    }

    private fun shader(kind: BackgroundKind): RuntimeShaderBuilder? {
        cache[kind]?.let { return it }
        if (kind in broken) return null
        val source = SOURCES[kind] ?: return null
        return try {
            RuntimeShaderBuilder(RuntimeEffect.makeForShader(PRELUDE + source)).also { cache[kind] = it }
        } catch (e: RuntimeException) {
            Log.w("BackgroundShaders", "Background ${kind.name} does not compile: ${e.message}") // l10n-ignore
            broken += kind
            null
        }
    }

    /** Compiles every background once and logs the ones that fail (debug builds, at start). */
    fun verify() {
        SOURCES.keys.forEach { kind -> if (shader(kind) != null) Log.i("BackgroundShaders", "Background ${kind.name} compiles") } // l10n-ignore
    }
}
