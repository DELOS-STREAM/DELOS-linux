package com.limelight.shell.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.ui.BackgroundShaderSources.PRELUDE
import com.limelight.shell.ui.BackgroundShaderSources.SOURCES

/**
 * The animated backgrounds drawn by a shader on the GPU (Android 13+), on the same 960 × 540 canvas as
 * the others. Each one mixes the palette's main color ([c1]), the secondary one or the focused game's
 * ([c2]) and the accent ([c3]); [glow] scales how strongly they light the theme color.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object BackgroundShaders {
    private val cache = HashMap<BackgroundKind, RuntimeShader>()
    private val broken = HashSet<BackgroundKind>()

    /** Draws [kind]; false if it has no shader or its shader does not compile here (the caller falls back). */
    fun draw(scope: DrawScope, kind: BackgroundKind, w: Float, h: Float, t: Float, c1: Color, c2: Color, c3: Color, glow: Float, blend: BlendMode, dark: Boolean = true): Boolean {
        val shader = shader(kind) ?: return false
        shader.setFloatUniform("res", w, h)
        shader.setFloatUniform("t", t)
        shader.setFloatUniform("c1", c1.red, c1.green, c1.blue)
        shader.setFloatUniform("c2", c2.red, c2.green, c2.blue)
        shader.setFloatUniform("c3", c3.red, c3.green, c3.blue)
        shader.setFloatUniform("glow", glow)
        shader.setFloatUniform("dark", if (dark) 1f else 0f)
        scope.drawRect(ShaderBrush(shader), size = Size(w, h), blendMode = blend)
        return true
    }

    private fun shader(kind: BackgroundKind): RuntimeShader? {
        cache[kind]?.let { return it }
        if (kind in broken) return null
        val source = SOURCES[kind] ?: return null
        return try {
            RuntimeShader(PRELUDE + source).also { cache[kind] = it }
        } catch (e: IllegalArgumentException) {
            com.limelight.LimeLog.warning("Background ${kind.name} does not compile: ${e.message}") // l10n-ignore
            broken += kind
            null
        }
    }

    /** Compiles every background once and logs the ones that fail (debug builds, at start). */
    fun verify() {
        SOURCES.keys.forEach { kind -> if (shader(kind) != null) com.limelight.LimeLog.info("Background ${kind.name} compiles") } // l10n-ignore
    }

}
