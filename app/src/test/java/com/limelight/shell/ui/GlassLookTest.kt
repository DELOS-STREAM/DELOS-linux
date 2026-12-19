package com.limelight.shell.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Glass by size (G1): what a glass surface draws where, its fills, and the caret part of a caret card's glass. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassLookTest {
    @Test fun aTvNeverDrawsLiveGlassEvenWithASource() {
        assertEquals(GlassLook.PLATE, glassLook(tv = true, hasSource = true, live = true))
        assertEquals(GlassLook.PLATE, glassLook(tv = true, hasSource = false, live = false))
    }

    @Test fun withoutASourceTheTintStaysAsItIsNeverGlassInGlass() {
        assertEquals(GlassLook.TINT, glassLook(tv = false, hasSource = false, live = true))
        assertEquals(GlassLook.TINT, glassLook(tv = false, hasSource = false, live = false))
    }

    @Test fun aSourceWithoutLiveEffectsGetsTheDenserTintElseGlass() {
        assertEquals(GlassLook.DENSE, glassLook(tv = false, hasSource = true, live = false))
        assertEquals(GlassLook.GLASS, glassLook(tv = false, hasSource = true, live = true))
    }

    @Test fun theDenserTintIs35PointsDenserButNeverOpaque() {
        assertEquals(.6f, denseTint(Color.Black.copy(alpha = .25f)).alpha, .005f)
        assertEquals(.92f, denseTint(Color.Black.copy(alpha = .8f)).alpha, .005f)
        assertEquals(.92f, denseTint(Color.Black).alpha, .005f)
    }

    @Test fun everyGlassGetsTheSameLightTint() {
        val tint = Color(10, 20, 40).copy(alpha = .8f)
        // One share for every role, never a covering tint (owner, 2026-12-19)
        GlassRole.entries.forEach { assertEquals(.8f * GLASS_TINT_SHARE, it.overTint(tint).alpha, .005f) }
        assertEquals(.5f, GLASS_TINT_SHARE, 0f)
        // Only the alpha changes: the glass keeps the surface's colour
        assertEquals(tint.copy(alpha = 1f), GlassRole.PANEL.overTint(tint).copy(alpha = 1f))
    }

    @Test fun aDarkPaletteTintIsLiftedInItsOwnHueALightOneStaysAsItIs() {
        // The iPad calibration: a dark navy surface over Haze glass is laid lighter and quieter, same hue and share
        val dark = hsl(222f, 20f, 14f, .72f)
        val over = GlassRole.CONTROL.paletteOverTint(dark)
        assertEquals(.72f * GLASS_TINT_SHARE, over.alpha, .005f)
        val up = lifted(dark, GLASS_LIFT_SMALL).copy(alpha = 1f)
        val expected = hsl(222f, 20f * GLASS_LIFT_SATURATION, GLASS_LIFT_SMALL * 100f)
        assertEquals(expected.red, up.red, .01f)
        assertEquals(expected.blue, up.blue, .01f)
        assertEquals(up, over.copy(alpha = 1f))
        // A light theme's surface is lighter than any lift and keeps its colour
        val light = hsl(222f, 60f, 99f, .74f)
        assertEquals(light.copy(alpha = 1f), GlassRole.PANEL.paletteOverTint(light).copy(alpha = 1f))
        // A grey keeps no hue
        val grey = lifted(Color(30, 30, 30), .5f)
        assertEquals(grey.red, grey.blue, .005f)
    }

    @Test fun theCaretPartIsTheCaretAloneReachingUnderTheBodysEdge() {
        // A 400 x 300 card with a caret under it, in a 400 x 330 box (30 px of room for the caret), 1 px per dp
        val depth = 30f
        val card = GenericShape { size, _ ->
            addPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height - depth, 34f, 34f)) })
            moveTo(170f, size.height - depth); lineTo(200f, size.height - 2f); lineTo(230f, size.height - depth); close()
        }
        val part = CaretPart(card, PaddingValues(bottom = depth.dp), RoundedCornerShape(34.dp))
        val outline = part.createOutline(Size(400f, 330f), LayoutDirection.Ltr, Density(1f)) as Outline.Generic
        val region = android.graphics.Region().apply { setPath(outline.path.asAndroidPath(), android.graphics.Region(0, 0, 400, 330)) }
        // The caret is in it, the card's body is not (the body is the regular glass: no second glass over it)
        assertTrue(region.contains(200, 315))
        assertFalse(region.contains(200, 150))
        assertFalse(region.contains(20, 280))
        // It reaches a little under the body's bottom edge, so no seam shows between caret and body
        assertTrue(region.contains(200, 298))
        // Beside the caret, below the body, there is nothing
        assertFalse(region.contains(60, 315))
    }

    @Test fun theContextMenusCaretGlassLiesOnTheCaretsSide() {
        // The context menu's card (menuCardPath): a 400 x 300 body in a box CARET_DEPTH larger on every side, the caret 150 along its edge
        val d = ContextMenuLayout.CARET_DEPTH
        val box = Size(400f + 2 * d, 300f + 2 * d)
        val out = 18
        val tips = mapOf(
            CaretSide.Top to Pair((d + 150f).toInt(), (d - out).toInt()),
            CaretSide.Bottom to Pair((d + 150f).toInt(), (d + 300f + out).toInt()),
            CaretSide.Left to Pair((d - out).toInt(), (d + 150f).toInt()),
            CaretSide.Right to Pair((d + 400f + out).toInt(), (d + 150f).toInt()),
        )
        for ((side, tip) in tips) {
            val card = GenericShape { _, _ -> addPath(menuCardPath(side, 150f, 400f, 300f, 1f).card) }
            val part = CaretPart(card, PaddingValues(d.dp), RoundedCornerShape(ContextMenuLayout.CORNER.dp))
            val outline = part.createOutline(box, LayoutDirection.Ltr, Density(1f)) as Outline.Generic
            val region = android.graphics.Region().apply {
                setPath(outline.path.asAndroidPath(), android.graphics.Region(0, 0, box.width.toInt(), box.height.toInt()))
            }
            assertTrue("$side tip", region.contains(tip.first, tip.second))
            assertFalse("$side body", region.contains((box.width / 2).toInt(), (box.height / 2).toInt()))
            // No caret on the other sides
            tips.filterKeys { it != side }.values.forEach { assertFalse("$side elsewhere", region.contains(it.first, it.second)) }
        }
        // Without a caret nothing stands out of the body
        val none = GenericShape { _, _ -> addPath(menuCardPath(CaretSide.None, 150f, 400f, 300f, 1f).card) }
        val outline = CaretPart(none, PaddingValues(d.dp), RoundedCornerShape(ContextMenuLayout.CORNER.dp))
            .createOutline(box, LayoutDirection.Ltr, Density(1f)) as Outline.Generic
        val region = android.graphics.Region().apply { setPath(outline.path.asAndroidPath(), android.graphics.Region(0, 0, box.width.toInt(), box.height.toInt())) }
        tips.values.forEach { assertFalse(region.contains(it.first, it.second)) }
    }

    @Test fun theHintBubblesCaretGlassIsItsPointerDownOrAtTheStart() {
        // As HintGlassBody lays it out: a full pill 120 high, the pointer HintSize.CARET / 2 out of it, under it or at its start
        val tip = HintSize.CARET / 2f
        val down = Size(600f, 120f + tip)
        val downPart = CaretPart(HintCaretShape(999f, 300f, tip), PaddingValues.Absolute(bottom = tip.dp), androidx.compose.foundation.shape.CircleShape)
        val downRegion = regionOf(downPart, down)
        assertTrue(downRegion.contains(300, (120f + tip * .6f).toInt()))
        assertFalse(downRegion.contains(300, 60))
        val start = Size(600f + tip, 120f)
        val startPart = CaretPart(HintCaretShape(999f, 300f, tip, start = true), PaddingValues.Absolute(left = tip.dp), androidx.compose.foundation.shape.CircleShape)
        val startRegion = regionOf(startPart, start)
        assertTrue(startRegion.contains((tip * .75f).toInt(), 60))
        assertFalse(startRegion.contains(300, 60))
    }

    private fun regionOf(part: CaretPart, size: Size): android.graphics.Region {
        val outline = part.createOutline(size, LayoutDirection.Ltr, Density(1f)) as Outline.Generic
        return android.graphics.Region().apply { setPath(outline.path.asAndroidPath(), android.graphics.Region(0, 0, size.width.toInt(), size.height.toInt())) }
    }
}
