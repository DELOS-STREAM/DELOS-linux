package com.limelight.shell.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.limelight.shell.platform.Log
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.ui.BackgroundShaderSources.PRELUDE
import com.limelight.shell.ui.BackgroundShaderSources.SOURCES
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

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
        scope.drawRect(ShaderBrush(shader.makeShader().asComposeShader()), size = Size(w, h), blendMode = blend)
        return true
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
