package com.limelight.shell.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer

/**
 * The classic tunnel as one shader for the window's own renderer: DELOS for Linux shows it, Android measures its six against it
 * ([LaunchTunnelScene]). Tunnel only: the soft aperture exposes the real surface below, without sampling or deforming it.
 * The caller owns the shared clock (seconds), first-frame gating and reduced-motion/API fallback.
 */
@Composable
internal fun HyperspaceTunnel(
    progress: () -> Float,
    opening: () -> Float,
    clock: () -> Float,
    colours: TunnelColours,
    modifier: Modifier = Modifier,
    ink: Color = Color.White,
    text: () -> TunnelText? = { null },
) {
    // Composition-scoped ownership: no global shader/brush cache survives overlay disposal.
    // Deliberately let AGSL compilation errors surface instead of hiding a broken port.
    val shader = remember { TunnelShader(TunnelScenes.single()) }
    // Draw-phase state (not Compose state): the travel integral and the smoothed progress, taken over from the other window
    val ceiling = remember(ink) { TunnelText.ceiling(ink) }
    val run = remember { TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress) }
    Box(modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        Canvas(
            Modifier
                // Box does not propagate its minimum constraints: this is a genuinely smaller
                // raster (1152 x 648 at 1920 x 1080), not a full-resolution shader scaled afterward.
                .fillMaxSize(HyperspaceConfig.RENDER_SCALE)
                .graphicsLayer {
                    scaleX = 1f / HyperspaceConfig.RENDER_SCALE
                    scaleY = 1f / HyperspaceConfig.RENDER_SCALE
                    transformOrigin = TransformOrigin(0f, 0f)
                    compositingStrategy = CompositingStrategy.Offscreen
                },
        ) {
            val o = opening()
            if (o >= 1f || size.width <= 0f || size.height <= 0f) return@Canvas
            // State reads and every uniform mutation belong to drawing, not composition/layout.
            shader.setFloatUniform("uResolution", size.width, size.height)
            val frame = run.step(clock(), progress(), o, text())
            shader.setFloatUniform("uTime", frame.time)
            shader.setFloatUniform("uTravel", frame.travel)
            shader.setFloatUniform("uProgress", frame.progress)
            shader.setFloatUniform("uOpening", o)
            shader.setFloatUniform("uText", frame.text.x, frame.text.y, frame.text.halfWidth, frame.text.halfHeight)
            shader.setFloatUniform("uCeiling", ceiling)
            shader.setFloatUniform("uPace", recipe.pace)
            shader.setFloatUniform("uGain", recipe.gain * colours.gain)
            colours.shades.run { shader.colour("P0", deep); shader.colour("P1", main); shader.colour("P2", accent); shader.colour("P3", third); shader.colour("PW", white); shader.colour("PG", glint) }
            drawRect(shader.brush())
        }
    }
}

private val recipe = TunnelScenes.recipe(LaunchTunnel.CLASSIC)

private fun TunnelShader.colour(name: String, c: Color) = setFloatUniform(name, c.red, c.green, c.blue)
