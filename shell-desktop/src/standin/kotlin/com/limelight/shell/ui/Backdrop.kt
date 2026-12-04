// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.shell.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import kotlin.math.min

/** SkSL is shared with Android's AGSL; the only translation is the uniform API. */
internal class DesktopBackgroundShader(kind: BackgroundKind) : AutoCloseable {
    private val effect = compileRuntimeEffect(kind)
    private val builder = RuntimeShaderBuilder(effect)

    fun shader(width: Float, height: Float, time: Float, colors: DelosColors): org.jetbrains.skia.Shader {
        builder.uniform("res", width, height)
        builder.uniform("t", time)
        val contour = kindIsContour
        val light = if (colors.dark) 68f else 40f
        val c1 = if (contour) hsl(colors.accentHue, 80f, light) else hsl(colors.accentHue, if (colors.dark) 85f else 80f, if (colors.dark) 56f else 58f)
        val c2 = if (contour) hsl(colors.accent2Hue, 80f, light) else hsl(colors.accent2Hue, if (colors.dark) 85f else 80f, if (colors.dark) 56f else 58f)
        val c3 = hsl(colors.accent3Hue, if (colors.dark) 85f else 80f, 62f)
        builder.uniform("c1", c1.red, c1.green, c1.blue)
        builder.uniform("c2", c2.red, c2.green, c2.blue)
        builder.uniform("c3", c3.red, c3.green, c3.blue)
        builder.uniform("glow", if (contour) 1f else if (colors.dark) .62f else .5f)
        builder.uniform("dark", if (colors.dark) 1f else 0f)
        return builder.makeShader()
    }

    private val kindIsContour = kind == BackgroundKind.CONTOUR
    override fun close() { builder.close(); effect.close() }

    private fun compileRuntimeEffect(kind: BackgroundKind): RuntimeEffect {
        val started = System.nanoTime()
        return RuntimeEffect.makeForShader(BackgroundShaderSources.PRELUDE + BackgroundShaderSources.SOURCES.getValue(kind))
            .also {
                val elapsedMs = (System.nanoTime() - started) / 1_000_000
                System.err.println("[DELOS startup] Skia background RuntimeEffect compiled for ${kind.name} in ${elapsedMs}ms")
            }
    }
}

/** Time-based original DELOS shader backgrounds; stopped while the window is inactive. */
@Composable
fun DesktopBackdrop(appearance: Appearance, colors: DelosColors, modifier: Modifier = Modifier, animate: Boolean = true) {
    val kind = appearance.background
    require(kind == BackgroundKind.STILL || kind in BackgroundShaderSources.SOURCES) { "Background $kind has not been ported" }
    val program = remember(kind) { if (kind == BackgroundKind.STILL) null else DesktopBackgroundShader(kind) }
    DisposableEffect(program) { onDispose { program?.close() } }
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animate, appearance.reducedMotion, kind) {
        if (!animate || appearance.reducedMotion || program == null) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last == 0L) last = now
            if (now - last >= 15_000_000L) {
                time.floatValue += min((now - last) / 1e9f, .1f) * .96f
                last = now
            }
        }
    }
    Canvas(modifier.fillMaxSize().background(colors.bg)) {
        val unit = min(size.width / 960f, size.height / 540f)
        val w = size.width / unit
        val h = size.height / unit
        scale(unit, unit, pivot = Offset.Zero) {
            val base = if (colors.dark) Brush.verticalGradient(0f to hsl(colors.baseHue, 40f, 8f), 1f to hsl(colors.baseHue, 38f, 5f), endY = h)
                else Brush.verticalGradient(0f to hsl(colors.baseHue, 45f, 96f), 1f to hsl(colors.baseHue, 38f, 90f), endY = h)
            drawRect(base, size = Size(w, h))
            if (kind == BackgroundKind.CONTOUR) {
                drawRect(Brush.radialGradient(
                    0f to hsl(colors.accentHue, 80f, if (colors.dark) 50f else 70f, if (colors.dark) .14f else .2f),
                    1f to Color.Transparent, center = Offset(w * .66f, h * .5f), radius = w * .55f,
                ), size = Size(w, h), blendMode = if (colors.dark) BlendMode.Plus else BlendMode.SrcOver)
            }
            program?.shader(w, h, time.floatValue, colors)?.use { shader ->
                drawRect(ShaderBrush(shader.asComposeShader()), size = Size(w, h), blendMode = if (colors.dark) BlendMode.Plus else BlendMode.SrcOver)
            }
        }
        // Original DELOS vignette: radial-gradient(120% 90% at 50% 40%, transparent 55%, scrim 100%).
        val center = Offset(size.width * .5f, size.height * .4f)
        val rx = size.width * 1.2f
        val ry = size.height * .9f
        scale(1f, ry / rx, pivot = center) {
            drawCircle(Brush.radialGradient(.55f to colors.scrim.copy(alpha = 0f), 1f to colors.scrim, center = center, radius = rx),
                radius = rx * 2f, center = center)
        }
    }
}
