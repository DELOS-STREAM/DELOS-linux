package com.limelight.shell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A small segmented switch between two or three views of one thing (the device benchmark's SDR | HDR; prototype
 * `build/bench-fit-proto/a.html`): a glass track with a line, its segments 54 px pills with 22 px semibold labels in text2, the selected
 * one `text` on `bg`, crossfading in [Motion.FADE]. A tap on a segment selects it ([onSelect]); the button that switches it ([glyph], the
 * page handles it) stands before the track for the kinds of input that have it. It never takes the focus. [keepGlyphRoom] draws the glyph
 * whatever the input, for a layout that measures the switch at its widest.
 */
@Composable
fun SegmentedSwitch(
    options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null,
    keepGlyphRoom: Boolean = false,
) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) {
            if (keepGlyphRoom) {
                GlyphButton(glyph, GLYPH)
                Spacer(Modifier.width(GLYPH_GAP.px))
            } else PillGlyph(glyph, GLYPH, before = 0.dp, after = GLYPH_GAP.px)
        }
        Row(
            Modifier.glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface, CircleShape).border(1.px, colors.line, CircleShape).padding(TRACK_PADDING.px),
            horizontalArrangement = Arrangement.spacedBy(SEGMENT_GAP.px), verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { i, label ->
                val on = i == selected
                val fade = if (reduced) snap<Color>() else tween(Motion.FADE, easing = Motion.Ease)
                val fill by animateColorAsState(if (on) colors.text else colors.text.copy(alpha = 0f), fade, label = "segmentFill")
                val ink by animateColorAsState(if (on) colors.bg else colors.text2, fade, label = "segmentInk")
                Box(
                    Modifier.heightIn(min = SEGMENT_HEIGHT.px).clip(CircleShape).background(fill)
                        .pointerTap(999f, key = on, cue = if (on) null else Cue.TAB) { if (!on) onSelect(i) }
                        .semantics {
                            role = Role.Tab
                            this.selected = on
                        }
                        .padding(horizontal = SEGMENT_PADDING.px),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(label, style = TextStyle(color = ink, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx),
                        maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private const val GLYPH = 34
private const val GLYPH_GAP = 14f
private const val TRACK_PADDING = 5f
private const val SEGMENT_GAP = 4f
private const val SEGMENT_HEIGHT = 54f
private const val SEGMENT_PADDING = 26f
