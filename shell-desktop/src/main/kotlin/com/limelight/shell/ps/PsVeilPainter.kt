package com.limelight.shell.ps

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/** Draws [PsVeil] as on Android 13+ (PsVeilPainter.android.kt), its program run by Skia's RuntimeEffect. */
internal object PsVeilPainter {
    private val program by lazy {
        RuntimeShaderBuilder(RuntimeEffect.makeForShader(PsVeil.PROGRAM)).also { PsVeil.SHAPE.forEach { (name, value) -> it.uniform(name, value) } }
    }

    /** Draws the veil at [seconds] on a canvas in units, [width] × [height] of them, each [unit] pixels large. */
    fun draw(scope: DrawScope, width: Float, height: Float, unit: Float, seconds: Float) {
        program.uniform("size", width, height)
        program.uniform("unit", unit)
        program.uniform("time", seconds)
        scope.drawRect(ShaderBrush(program.makeShader().asComposeShader()), size = Size(width, height))
    }
}
