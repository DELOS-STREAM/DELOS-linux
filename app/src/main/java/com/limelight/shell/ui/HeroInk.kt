package com.limelight.shell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import com.limelight.shell.screens.BackdropDepth
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The game background that is shown right now and at which opacity (0 to 1); null where none is. [picture]: false for the placeholder art of an app
 * without one. [deep]: under Game info's scrolled page, whose copy of it is darker and hides what lies below ([BackdropDepth.DARK]).
 */
class ShownHero(val key: String, val opacity: Float, val picture: Boolean, val deep: Boolean = false)

/** What the interface over the game background follows ([overHero]); null where there is none. */
val LocalShownHero = androidx.compose.runtime.staticCompositionLocalOf<() -> ShownHero?> { { null } }

/**
 * How much of the theme color the fades lay over a point of the game background, both ways 0 to 1 of the stage: what the eye gets behind a
 * tag is the picture under them. The values are the ones the fades are drawn with ([Backdrop], the overview's backdrop at the top of its page).
 */
internal object HeroShade {
    /** The stage's own fades over every game background: the bottom from .42 down, the left up to .38. */
    fun stage(x: Float, y: Float): Float = STAGE * (1f - (1f - bottom(y)) * (1f - left(x)))

    /** Those and Game info's: the bottom one again, and the left one that begins under the top bar. [stageHeight] in stage px. */
    fun overview(x: Float, y: Float, stageHeight: Float): Float {
        val shade = BackdropDepth.SHADE * OVERVIEW
        val below = ((y * stageHeight - OVERVIEW_TOP) / (OVERVIEW_SOLID - OVERVIEW_TOP)).coerceIn(0f, 1f)
        return 1f - (1f - stage(x, y)) * (1f - shade * bottom(y)) * (1f - shade * below * left(x))
    }

    private fun bottom(y: Float) = ((y - BOTTOM) / (1f - BOTTOM)).coerceIn(0f, 1f)
    private fun left(x: Float) = (1f - x / LEFT).coerceIn(0f, 1f)

    const val STAGE = .9f
    const val BOTTOM = .42f
    const val LEFT = .38f
    const val OVERVIEW = .7f

    /** The overview's left shade starts under the top bar here and is whole from [OVERVIEW_SOLID] down (stage px). */
    const val OVERVIEW_TOP = 140f
    const val OVERVIEW_SOLID = 260f
}

/** Which ink stands over the picture, kept while the next picture is measured. */
private class InkChoice { var other = false; var ink: Color? = null }

/**
 * These colors for signs that stand on the game background itself, in the stage's rectangle [left]…[right] × [top]…[bottom] (stage px): where
 * the theme's text would melt into the picture there, texts and icons take the opposite ink in the picture's own hue ([Legibility.otherInk];
 * owner, 2026-12-30), and glide between the two as the picture changes.
 */
@Composable
internal fun DelosColors.overHero(left: Float, top: Float, right: Float, bottom: Float): DelosColors {
    val stage = LocalStage.current
    val hero = LocalShownHero.current()
    val choice = remember(dark) { InkChoice() }
    val area = HeroArea.of(stage)
    val luma = hero?.takeIf { it.picture }?.let { HeroBitmaps.luma(it.key, area) }
    if (hero?.picture != true) choice.other = false
    else if (luma != null) {
        // The hero area is the stage with a margin round it, centred on it
        val dx = (area.width - stage.stageWidth) / 2f
        val dy = (area.height - stage.stageHeight) / 2f
        val l = (left + dx) / area.width; val t = (top + dy) / area.height; val r = (right + dx) / area.width; val b = (bottom + dy) / area.height
        val behind = if (hero.deep) luma.over(l, t, r, b, under = bg.luminance(), opacity = 1f) * DEEP_LIGHT
        else luma.over(l, t, r, b, under = bg.luminance(), opacity = hero.opacity)
        choice.other = Legibility.givesWay(text, behind, choice.other)
        if (choice.other) choice.ink = luma.color(l, t, r, b)?.let { Legibility.otherInk(it, behind, dark) }
    }
    val to = choice.ink?.takeIf { choice.other } ?: text
    val ink by animateColorAsState(to, if (TvLook.on || LocalReducedMotion.current) snap() else tween(INK_MS, easing = Motion.Ease), label = "heroInk")
    return if (ink == text) this else copy(text = ink, text2 = ink, text3 = ink)
}

/**
 * The words of a tag that lies on the game background, [content], as far as they have to change to read there ([Legibility.readable]): measured
 * against what the pill shows, the picture under its fades ([HeroShade]; [overview]: Game info's too) through the glass under [surface] and [fill]. Put the modifier on the pill. Outside a game
 * background, over an app's placeholder art, on a TV (its tags are plates) and until the first picture is measured it is [content] itself.
 */
@Composable
internal fun rememberTagInk(content: Color, surface: Color, fill: Color = Color.Transparent, overview: Boolean = false): Pair<Modifier, Color> {
    if (TvLook.on) return Modifier to content
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val hero = LocalShownHero.current()
    val k = stage.dpPerPx * LocalDensity.current.density
    // Where the pill is, in steps: a row that scrolls by itself asks again a few times on its way, not in every frame
    var at by remember { mutableStateOf<IntOffset?>(null) }
    var wide by remember { mutableIntStateOf(0) }
    val choice = remember(content, colors.dark) { InkChoice() }
    val area = HeroArea.of(stage)
    val luma = hero?.takeIf { it.picture }?.let { HeroBitmaps.luma(it.key, area) }
    val place = at
    if (hero?.picture != true) { choice.ink = null; choice.other = false }
    else if (luma != null && place != null) {
        val x = place.x * STEP + (area.width - stage.stageWidth) / 2f
        val y = place.y * STEP + (area.height - stage.stageHeight) / 2f
        val picture = luma.seen(x / area.width, y / area.height, (x + wide * STEP) / area.width, (y + PILL) / area.height, colors.bg, hero.opacity)
        val cx = (place.x + wide / 2f) * STEP / stage.stageWidth
        val cy = (place.y * STEP + PILL / 2f) / stage.stageHeight
        val shade = if (overview) HeroShade.overview(cx, cy, stage.stageHeight) else HeroShade.stage(cx, cy)
        val shown = fill.compositeOver(surface.copy(alpha = surface.alpha * GLASS_TINT_SHARE).compositeOver(LensGlass.clear(colors.bg.copy(alpha = shade).compositeOver(picture))))
        val ink = Legibility.readable(content, shown.luminance(), colors.dark, choice.other)
        choice.other = colors.dark == (ink.luminance() < shown.luminance())
        choice.ink = ink
    }
    val ink by animateColorAsState(choice.ink ?: content, if (LocalReducedMotion.current) snap() else tween(INK_MS, easing = Motion.Ease), label = "tagInk")
    return Modifier.onGloballyPositioned {
        val p = it.positionInRoot()
        at = IntOffset((p.x / k / STEP).roundToInt(), (p.y / k / STEP).roundToInt())
        wide = (it.size.width / k / STEP).roundToInt().coerceAtLeast(1)
    } to ink
}

/** A tag's rim ([rim], the look's own) with its words in [ink]: where they turned to the opposite ink the rim turns with them, a quiet line of the same ink. */
@Composable
internal fun tagRim(rim: Color, ink: Color): Color {
    val turned = !TvLook.on && if (LocalDelosColors.current.dark) ink.luminance() < TURNED else ink.luminance() > 1f - TURNED
    val shown by animateColorAsState(if (turned) ink.copy(alpha = RIM) else rim, if (LocalReducedMotion.current) snap() else tween(INK_MS / 2, easing = Motion.Ease), label = "tagRim")
    return shown
}

/** The luminance under which a dark theme's words have turned dark, and the rim's share of the ink then. */
private const val TURNED = .2f
private const val RIM = .32f

/** The steps in which a tag's place counts, and a tag's height, stage px. */
private const val STEP = 48f
private const val PILL = 40f

/** What [BackdropDepth.DARK] leaves of a color's light. */
private val DEEP_LIGHT = BackdropDepth.DARK.pow(2.2f)

/** As long as one game background takes to give way to the next, about. */
private const val INK_MS = 600
