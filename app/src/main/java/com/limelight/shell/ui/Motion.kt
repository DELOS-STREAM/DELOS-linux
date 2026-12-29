package com.limelight.shell.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/** The prototype's --ease-out: fast start, long soft landing. */
val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** The prototype's --ease-spring: overshoots a little, used for focus scaling. */
val EaseSpring = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

/**
 * The motion language of Delos, in one place: the durations, delays, easings and the pure arithmetic behind every
 * animation (docs/GUI.md, "Motion"). It started as the stream menu's `--d-*` / `--ease-*` variables of the prototype
 * (`docs/prototype/delos-gui.html`, `#quickmenu`) and is now what every screen animates with, so one press feels the
 * same everywhere: focus and press are springs, things enter by rising a little and fading in one after the other,
 * leave faster than they came, a menu grows out of its anchor, a changed value slides in from the side the key came
 * from. With reduced motion only fades remain (see [rise], [scaleIn], [slide]).
 *
 * The building blocks that use these numbers (modifiers, switch, glide ring, transitions) are in `MotionKit.kt`; this
 * file has no Compose runtime in it, so the arithmetic is unit tested (`MotionTest`).
 */
object Motion {
    // Easings
    /** `--ease-glide`: the ring's glide, overshoots a little. */
    val Glide: Easing = CubicBezierEasing(.3f, 1.22f, .42f, 1f)

    /** `--ease-in`: everything that leaves. */
    val In: Easing = CubicBezierEasing(.5f, 0f, .75f, 0f)

    /** CSS `ease`: colors and opacities. */
    val Ease: Easing = CubicBezierEasing(.25f, .1f, .25f, 1f)

    /** CSS `ease-in`: the rows of a page that is replaced. */
    val EaseIn: Easing = CubicBezierEasing(.42f, 0f, 1f, 1f)

    /** CSS `ease-out`: the labels' entrance. */
    val EaseOutCss: Easing = CubicBezierEasing(0f, 0f, .58f, 1f)

    /** CSS `ease-in-out`: the ring's breathing. */
    val EaseInOut: Easing = CubicBezierEasing(.42f, 0f, .58f, 1f)

    // Durations, milliseconds
    /** One element's entrance (the stream menu's tiles; a screen's headline). */
    const val ENTER = 620

    /** What leaves does so quickly: every exit (layer, menu, popover, screen) takes this long. */
    const val EXIT = 240

    /** Focus: the spring of a scale, a ring, a knob, a lifted element. */
    const val FOCUS = 420

    /** A focused element's ring and glow fade in over [FOCUS_RING_IN] and out over [FOCUS_RING_OUT] ([EaseOut]; ui/Focus.kt · focusEffects). */
    const val FOCUS_RING_IN = 140
    const val FOCUS_RING_OUT = 110

    /**
     * The press of an activation (A, Enter, a tap, a click): the element's lift (focus, hover) drops to 1 and it squeezes to [PRESS_SCALE]
     * of its size at rest in [PRESS] ms on the spring, stays [PRESS_HOLD] ms and springs back in the focus's [FOCUS] ms, while its glow's
     * blur pulses to [PRESS_GLOW] times.
     * A tap's or a click's action runs once the squeeze has landed ([pressLandsIn]), so the press is seen before the screen changes.
     */
    const val PRESS = 120
    const val PRESS_HOLD = 130L
    const val PRESS_GLOW = 1.6f

    /** Colors and opacities (`ease`). */
    const val FADE = 280

    /**
     * Home's info row changing to another game (owner, 2026-12-15; prototype `build/home-info-proto`): a fade-through on [Ease], the old
     * streaming time and badges leave in [INFO_OUT], the new ones fade in over [FADE] from [INFO_IN_DELAY] (two texts at half strength
     * would read as one garbled line). What moves (the badges' x, the title box's width) follows the geometry spring.
     */
    const val INFO_OUT = 120
    const val INFO_IN_DELAY = 80

    /**
     * Along with that fade-through the info row and the title slide [INFO_SLIDE] stage pixels in the direction of the move (owner,
     * 2026-12-15): to the next cover the old row leaves sliding left and the new one (and the title) arrive from the right, to the previous
     * one mirrored ([infoTravel]); on [TitleEase], the title's own entrance curve (it settles over [TITLE_IN]). Reduced motion keeps the
     * fade only; on a TV the title and the row change on their place and fade in over [FADE] ([titleEntrance]).
     */
    const val INFO_SLIDE = 32f

    /** A grid that takes another number of tiles a row scales by this share of the real change of size while it fades through ([SheetThrough]; owner, 2026-12-29). */
    const val ZOOM_SHARE = 1f / 3f

    /** How far a leaving sheet scales when its tiles become [ratio] times as large; the arriving one starts at the inverse. */
    fun zoomScale(ratio: Float): Float = if (ratio >= 1f) 1f + (ratio - 1f) * ZOOM_SHARE else 1f / (1f + (1f / ratio - 1f) * ZOOM_SHARE)
    const val TITLE_IN = 800

    /** The title's and the info row's slide: ease-out without overshoot, a long soft landing. */
    val TitleEase: Easing = CubicBezierEasing(.3f, 0f, .2f, 1f)

    /**
     * On a TV a focus step this soon after the one before (ms) belongs to a run (a held D-pad repeats every 50 ms): Home's info block keeps
     * the game it shows and takes the focused one once no step has come for [INFO_HOLD_SETTLE] ms, so a run lays the block out once, not
     * at every cover it passes (Apple `Motion.infoHoldStep`, `infoHoldSettle`; docs/gui/PERFORMANCE.md).
     */
    const val INFO_HOLD_STEP = 200L
    const val INFO_HOLD_SETTLE = 120L

    /**
     * How long Home's info block waits before it shows the newly focused game, [sinceStepMs] after the focus step before this one: 0 the
     * next frame (every step off a [tv], and a single step on one), else [INFO_HOLD_SETTLE] ms.
     */
    fun infoHold(sinceStepMs: Long, tv: Boolean): Long = if (tv && sinceStepMs < INFO_HOLD_STEP) INFO_HOLD_SETTLE else 0L

    /** How Home's title comes in: over [ms] on [easing], from the side ([slides], [INFO_SLIDE]) or fading in on its place. */
    data class TitleEntrance(val ms: Int, val easing: Easing, val slides: Boolean)

    /** The title's slide over [TITLE_IN]; a TV fades it in over [FADE]: the slide kept the screen redrawing for 0.8 s after every focus step. */
    fun titleEntrance(tv: Boolean): TitleEntrance = if (tv) TitleEntrance(FADE, Ease, slides = false) else TitleEntrance(TITLE_IN, TitleEase, slides = true)

    /**
     * Which way Home's title and info row slide when the focus goes from cover [from] to cover [to] (their places in the row; -1:
     * unknown): 1 the new one comes in from the right (a cover further on), -1 from the left, 0 no slide (the same cover, an unknown
     * one, or no [slides]: reduced motion, a TV).
     */
    fun infoTravel(from: Int, to: Int, slides: Boolean): Int = if (!slides || from < 0 || to < 0) 0 else Integer.signum(to - from)

    /**
     * The leaving half of Home's info change [elapsedMs] after the game changed, for what leaves outside an `AnimatedContent` (the old
     * title, which takes no room): its opacity, fading out over [INFO_OUT] on [Ease], and its offset in stage px, sliding [INFO_SLIDE]
     * against the move ([travel], [infoTravel]) on [TitleEase] over the same time; `FadeThrough`'s exit in numbers.
     */
    fun infoLeave(elapsedMs: Float, travel: Int): InfoLeave {
        val t = (elapsedMs / INFO_OUT).coerceIn(0f, 1f)
        return InfoLeave(1f - Ease.transform(t), -INFO_SLIDE * travel * TitleEase.transform(t))
    }

    /** What leaves in Home's info change at one moment ([infoLeave]): its [alpha] and its sideways offset [dx] in stage px. */
    data class InfoLeave(val alpha: Float, val dx: Float)

    /**
     * The opacity of a face of Home's title that another face of the same game replaces (the name for the logo, the logo for the name
     * while new artwork downloads), [elapsedMs] after: out over [FADE] on [Ease] while the new face makes its entrance (Apple
     * `GameTitle.faceChange`).
     */
    fun faceLeave(elapsedMs: Float): Float = 1f - Ease.transform((elapsedMs / FADE).coerceIn(0f, 1f))

    /** The focus ring gliding to the next element. */
    const val RING = 560

    /**
     * A settings-style list row gaining or losing the focus while one ring glides between the rows ([RowGlideHost]): the ring's
     * glide (with [Glide]), the row's glass, glow, scale and icon / arrow colors all take this long, so the old row lets go
     * as the ring leaves it and the new one is lit as the ring arrives. Calmer than [FOCUS] (the quick fade of a row that
     * draws its own ring).
     */
    const val ROW_FOCUS = 520

    /** At most this long after a gliding ring appears it reads its element's bounds every frame (the screen may still be moving it). */
    const val RING_FOLLOW_MS = 900

    /** A popover or menu growing out of its anchor, and shrinking back into it. */
    const val POP_IN = 560
    const val POP_OUT = EXIT

    /**
     * A tip bubble ([bubble], Motion table "Bubble"; owner, 2026-12-19, prototype `build/bubble-proto` variant 6 "tap onto the cover"):
     * it taps into place out of its pointer's tip from [BUBBLE_FROM] on a quick spring ([BUBBLE_STIFFNESS], [BUBBLE_DAMPING]: a short
     * overshoot that settles), opaque after [BUBBLE_ALPHA_IN]. As it lands a ripple runs out from the tip (two accent2 rings, each
     * [RIPPLE_MS] out to [RIPPLE_REACH], the second [RIPPLE_DELAY] later) and a soap-film shimmer runs once round its rim ([SHIMMER_MS]).
     * It shrinks to [BUBBLE_OUT_TO] and fades over [BUBBLE_OUT] on [In]. The Android TV look fades in and out in [BUBBLE_TV], no ripple
     * and no shimmer; so does reduced motion.
     */
    const val BUBBLE_FROM = .82f
    // Slower and softer than a pop, so it is seen (owner, 2026-12-19: "too fast to notice")
    const val BUBBLE_STIFFNESS = 200f
    const val BUBBLE_DAMPING = .45f
    const val BUBBLE_ALPHA_IN = 160
    const val BUBBLE_OUT = 200
    const val BUBBLE_OUT_TO = .88f
    const val BUBBLE_TV = 160
    const val RIPPLE_MS = 1000
    const val RIPPLE_DELAY = 120
    const val RIPPLE_REACH = 320f
    const val SHIMMER_MS = 1000

    /** A first-use hint shows this long after its screen is ready (its entrance settled), so its own entrance is seen (owner, 2026-12-19). */
    const val HINT_DELAY = 500L

    /** The glass of a card that grows fades in faster than the card grows. */
    const val CARD_FADE_IN = (POP_IN * .6f).toInt()

    /** The rows of a page or a menu rise one after the other: the first after [ROW_DELAY], then [STAGGER_ROW] apart. */
    const val ROW_DELAY = 120
    const val STAGGER_ROW = 46
    const val ROW_IN = 420

    /** The items of a context menu, a dialog or the side menu start sooner: they are what the user just asked for. */
    const val MENU_DELAY = 60

    /** A caption or a help text changing. */
    const val CAPTION = 420

    /** A gradient (the stream's backdrop) and a scrim. */
    const val GRADIENT = 460
    const val SCRIM = 420

    /** The ring's breathing. */
    const val BREATHE = 2600

    /** A pill whose text changes, and a badge that appears, pops in from [POP_FROM_PILL]. */
    const val PILL_POP = 460

    /** A choice's new value slides in, the chevron it went toward nudges. */
    const val CHOICE_BUMP = 320
    const val CHOICE_SLIDE = 300

    /** A slider's fill following a new value. */
    const val SLIDER_FILL = 160

    /** A screen replaced by another one: the new one settles in, the old one leaves ([EXIT]). */
    const val SCREEN_IN = 560

    // Distances and scales
    /** Stage pixels a row rises while it enters. */
    const val RISE = 18f

    /** Stage pixels a new value slides in, and a chevron nudges. */
    const val VALUE_SLIDE = 22f
    const val CHEVRON_BUMP = 7f

    /** A pressed element stands at this share of its size at rest, below every focus scale, focused or not ([PressPulse], [pressLook]). */
    const val PRESS_SCALE = .96f

    /** A card grows out of its anchor from this scale. */
    const val POP_FROM_SCALE = .86f

    /** A badge or pill that pops in. */
    const val POP_FROM_PILL = .6f

    /** A dialog settles in from this scale; a screen from [SCREEN_FROM_SCALE]. */
    const val DIALOG_FROM_SCALE = .96f
    const val SCREEN_FROM_SCALE = 1.035f

    /** The knob of a focused slider grows to this. */
    const val KNOB_FOCUS_SCALE = 1.18f

    /** At most this many rows of a screen or a menu wait for the ones before them: the rest rise with the last one. */
    const val STAGGER_CAP = 8

    /** A screen's elements enter in this window after the screen is composed; later arrivals just appear. */
    const val STAGGER_WINDOW = 700L

    // A geometry that follows its target uses a slightly under-damped spring
    const val GEO_STIFFNESS = 190f
    const val GEO_DAMPING = .8f

    /**
     * An inset group opening and closing (`InsetGroup`; the stream menu's DELOS Pearl rows, owner's variant D, 2026-12-14): the group's
     * height follows the geometry spring; its rows rise [INSET_RISE] and fade in over [INSET_ROW_IN] on [EaseOut], the first
     * [INSET_ROW_DELAY] after it starts opening, then [STAGGER_ROW] apart. Closing, they fade out over [INSET_ROW_OUT] on [In] and the
     * group starts closing [INSET_CLOSE_DELAY] after them.
     */
    const val INSET_ROW_DELAY = 110
    const val INSET_ROW_IN = 340
    const val INSET_ROW_OUT = 140
    const val INSET_CLOSE_DELAY = 90
    const val INSET_RISE = 12f

    // A progress that moves on step by step (the device benchmark's ring, owner 2026-12-14): slow, overshooting and settling back, so
    // each step reads as a bounce
    const val STEP_STIFFNESS = 25f
    const val STEP_DAMPING = .65f

    // The desktop's mouse wheel (owner, 2026-12-14; the Mac's `Motion.swift` wheelStiffness, wheelDamping, wheelLine, the DELOS
    // website's SCROLL_STIFFNESS / SCROLL_DAMPING): each notch moves the scroll target WHEEL_LINE stage pixels and the content
    // follows on a spring of this stiffness and damping (mass 1, a little below critical damping). The acceleration follows the
    // wheel's smoothed speed (owner, 2026-12-14: a slow roll was slow and a little faster jumped): up to WHEEL_BOOST_FROM lines a
    // second a plain notch, every WHEEL_BOOST_PER lines a second more one notch's worth more, up to WHEEL_BOOST_MAX times; a pause
    // of WHEEL_BOOST_RESET s starts again at one (`WheelSpring`, `WheelBoost` in shell-desktop). Android has no wheel smoothing.
    const val WHEEL_STIFFNESS = 56.0
    const val WHEEL_DAMPING = 12.0
    const val WHEEL_LINE = 64.0
    const val WHEEL_BOOST_FROM = 10.0
    const val WHEEL_BOOST_PER = 12.0
    const val WHEEL_BOOST_MAX = 3.5
    const val WHEEL_BOOST_RESET = .25

    /**
     * A box that rolls up to its header and unrolls again (the Full statistics under the stream menu, #162): its second part (the box
     * after the readings sank, or the readings after the box grew) starts this long after the first. The box takes [POP_IN], the readings
     * [ROW_IN] [STAGGER_ROW] apart, all on [EaseSpring].
     */
    const val ROLL_STEP = 260

    /** Stage pixels a rolling box springs past its end height: taller when it unrolls, shorter when it rolls up. */
    const val ROLL_BOUNCE = 8f

    /** The most [EaseSpring] overshoots, as a share of its distance (about .098); a rolling box is [ROLL_BOUNCE] past its end there. */
    val SPRING_PEAK: Float = (1 until 200).maxOf { EaseSpring.transform(it / 200f) } - 1f

    /** [easing] of how far an animation that starts at [delay] and lasts [duration] has come at [time]: 0 before it, 1 after it (the easing may overshoot between). */
    fun progress(time: Float, delay: Int, duration: Int, easing: Easing): Float {
        val linear = ((time - delay) / duration).coerceIn(0f, 1f)
        return easing.transform(linear)
    }

    /** Linear progress of an animation (no easing). */
    fun linear(time: Float, delay: Int, duration: Int): Float = ((time - delay) / duration).coerceIn(0f, 1f)

    fun lerp(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

    /** When element [index] of a staggered entrance starts: [base] for the first one, then [step] apart. */
    fun staggerDelay(index: Int, base: Int, step: Int): Int = base + index.coerceAtLeast(0) * step

    /** When element [index] of [count] leaves in a staggered exit that starts with the last one. */
    fun reverseStaggerDelay(index: Int, count: Int, step: Int): Int = (count - 1 - index).coerceAtLeast(0) * step

    /** How long a staggered entrance of [count] elements takes in all, milliseconds (0 for none). */
    fun staggerTotal(count: Int, base: Int, step: Int, duration: Int): Int =
        if (count <= 0) 0 else staggerDelay(count - 1, base, step) + duration

    /** How far a rising element still has to go at [progress]; reduced motion: it does not move, it only fades. */
    fun rise(distance: Float, progress: Float, reduced: Boolean): Float = if (reduced) 0f else distance * (1f - progress)

    /** The scale of an element growing from [from] to 1 at [progress]; reduced motion: no scaling. */
    fun scaleIn(from: Float, progress: Float, reduced: Boolean): Float = if (reduced) 1f else lerp(from, 1f, progress)

    /** The offset of a value sliding in from the side [direction] (-1 left, 1 right) came from; reduced motion: none. */
    fun slide(direction: Int, distance: Float, progress: Float, reduced: Boolean): Float =
        if (reduced) 0f else direction.coerceIn(-1, 1) * distance * (1f - progress)

    /** The nudge of the chevron on [side] (-1 left, 1 right) while a choice stepped in [direction]: only the chevron that was pressed. */
    fun chevronBump(side: Int, direction: Int, bump: Float, reduced: Boolean): Float =
        if (reduced || Integer.signum(direction) != side) 0f else side * CHEVRON_BUMP * bump

    /** The focus lift an element aims for: [focusScale] while focused and not pressed; a press drops it to 1 (the squeeze is [pressLook]'s). */
    fun scaleTarget(focused: Boolean, pressed: Boolean, focusScale: Float): Float = if (focused && !pressed) focusScale else 1f

    /** How long a tap's action still waits for the squeeze to land, [sinceDownMs] after the finger or the button went down (0: it has). */
    fun pressLandsIn(sinceDownMs: Long): Long = (PRESS - sinceDownMs).coerceIn(0L, PRESS.toLong())
}

/**
 * Counts the elements of one screen, menu or page as they are composed, so each knows its place in the staggered
 * entrance ([take]). Without [enabled] (a menu that is already open) nothing animates. [cap] is the last place
 * anyone waits for; an element composed more than [lateAfterMs] after the counter was made (a row that shows up later)
 * is not part of the entrance at all, and neither is one that lazy lists compose while scrolling. [now] is the clock.
 */
class EntranceStagger(
    val enabled: Boolean,
    private val cap: Int = Int.MAX_VALUE,
    private val lateAfterMs: Long = Long.MAX_VALUE,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val created = now()
    private var next = 0

    /**
     * The next place in the entrance, or -1 when this element does not take part in it. A TV has no staggered entrance: rows and
     * covers stepping in one after another re-recorded the whole screen in every frame of the first second (docs/gui/PERFORMANCE.md)
     */
    fun take(): Int {
        if (!enabled || TvLook.on || now() - created > lateAfterMs) return -1
        return minOf(next++, cap)
    }
}

/**
 * The live entrance layers around a focus target. A shared ring reads only the layers below its
 * host: layers above the host already fade both its content and its ring. No second clock or fade.
 */
internal class EntranceVisibility(private val progress: () -> Float) {
    var parent: EntranceVisibility? = null

    fun alphaSince(host: EntranceVisibility?): Float {
        var alpha = 1f
        var layer: EntranceVisibility? = this
        while (layer != null && layer !== host) {
            alpha *= layer.progress().coerceIn(0f, 1f)
            layer = layer.parent
        }
        return alpha
    }
}

/**
 * The bring-into-view scroll of the focus-driven lists ([MarginBringIntoView]): a critically damped spring whose rate
 * follows the distance still to go, so a one-row step settles in about [SETTLE_NEAR_MS] and a long jump in
 * [SETTLE_FAR_MS] (Compose's own default is a spring with stiffness 1500, which settles in ~150 ms and reads as a jump).
 * Distances are stage pixels.
 */
object ListScrollMotion {
    /** Settle time (to 2 %) of a step of one row or less, milliseconds. */
    const val SETTLE_NEAR_MS = 600f

    /** Settle time of a jump of [FAR_PX] or more, milliseconds. */
    const val SETTLE_FAR_MS = 950f

    /** Up to this distance the settle time is [SETTLE_NEAR_MS] (about one row plus its gap). */
    const val NEAR_PX = 90f

    /** From this distance on the settle time is [SETTLE_FAR_MS]. */
    const val FAR_PX = 700f

    /** `ωt` at which a critically damped spring `(1 + ωt)·e^(−ωt)` is within 2 % of its target. */
    private const val SETTLE_TURNS = 5.83f

    /** The fastest rate allowed when braking a retarget that arrives fast and close, 1/s (stiffness 3600). */
    const val MAX_OMEGA = 60f

    /** Below this remaining distance a retarget needs no extra braking. */
    private const val BRAKE_MIN_PX = .5f

    fun settleMillis(distance: Float): Float {
        val t = ((distance - NEAR_PX) / (FAR_PX - NEAR_PX)).coerceIn(0f, 1f)
        return SETTLE_NEAR_MS + (SETTLE_FAR_MS - SETTLE_NEAR_MS) * t
    }

    /**
     * The spring rate ω (1/s) for a segment that starts [distance] from its target moving [speed] toward it (negative: away).
     * Normally the one of [settleMillis]; a retarget that arrives fast and close (a key repeat catching a row early) gets
     * `speed / distance` so the continuing velocity cannot overshoot the new target, at most [MAX_OMEGA].
     * Because a retarget keeps the velocity, holding the D-pad glides on at a steady pace instead of restarting per row.
     */
    fun omega(distance: Float, speed: Float): Float {
        val base = SETTLE_TURNS / (settleMillis(distance) / 1000f)
        if (distance < BRAKE_MIN_PX || speed <= 0f) return base
        return maxOf(base, minOf(speed / distance, MAX_OMEGA))
    }

    /** Stage-pixel offset from the target after [seconds] of the spring: start [x0] from target, velocity [v0] (positive: away from it). */
    fun offset(x0: Float, v0: Float, omega: Float, seconds: Float): Float =
        (x0 + (v0 + omega * x0) * seconds) * kotlin.math.exp(-omega * seconds)

    /** Velocity belonging to [offset]. */
    fun velocity(x0: Float, v0: Float, omega: Float, seconds: Float): Float {
        val a = v0 + omega * x0
        return (a - omega * (x0 + a * seconds)) * kotlin.math.exp(-omega * seconds)
    }
}

/**
 * The spring state of one list's bring-into-view scroll: [remaining] pixels to go (forward positive) and the
 * [velocity] they are closing at. Pure, so it can be stepped in tests; [FocusScroller] runs it on a real scrollable.
 */
class ListScrollDriver(private val stagePx: Float) {
    var remaining = 0f
        private set
    var velocity = 0f
        private set

    val active: Boolean get() = remaining != 0f || velocity != 0f

    /** Adds [distance] to what is left; the velocity carries on, so a retarget neither restarts nor stutters. */
    fun retarget(distance: Float) {
        remaining += distance
    }

    fun stop() {
        remaining = 0f
        velocity = 0f
    }

    /** Advances [seconds] and returns how far to scroll for it; at rest (within [REST_PX] and [REST_SPEED]) it lands exactly and stops. */
    fun step(seconds: Float): Float {
        val x0 = remaining
        val v0 = velocity
        val toward = if (x0 > 0f) -v0 else v0
        val omega = ListScrollMotion.omega(kotlin.math.abs(x0) / stagePx, toward / stagePx)
        val x1 = ListScrollMotion.offset(x0, v0, omega, seconds)
        val v1 = ListScrollMotion.velocity(x0, v0, omega, seconds)
        if (kotlin.math.abs(x1) < REST_PX && kotlin.math.abs(v1) < REST_SPEED * stagePx) {
            stop()
            return x0
        }
        remaining = x1
        velocity = v1
        return x0 - x1
    }

    /**
     * Runs until at rest: each frame [nextFrameNanos] gives the frame time and [scrollBy] applies the step and returns what
     * it consumed (less than asked: the end of the list, the scroll stops there). [aim], when it knows better each frame, says
     * how far the target really is now (an anchored row's item that was out of layout when it was aimed at, its place
     * estimated): the glide carries on towards it with the velocity it has, so the correction is a change of course, never a jump.
     */
    suspend fun run(scrollBy: (Float) -> Float, nextFrameNanos: suspend () -> Long, aim: (() -> Float?)? = null) {
        var last = nextFrameNanos()
        while (active) {
            val now = nextFrameNanos()
            val seconds = ((now - last) / 1e9f).coerceIn(0f, MAX_FRAME_SECONDS)
            last = now
            aim?.invoke()?.let { if (kotlin.math.abs(it - remaining) > AIM_SLACK_PX) remaining = it }
            val asked = step(seconds)
            if (asked == 0f) continue
            if (kotlin.math.abs(asked - scrollBy(asked)) > REST_PX) stop()
        }
    }

    companion object {
        /** Within this many pixels of the target (device pixels) and slower than [REST_SPEED] the scroll has landed. */
        const val REST_PX = .5f

        /** Stage pixels per second. */
        const val REST_SPEED = 20f

        /** A long frame (a hitch) advances the spring by at most this much. */
        const val MAX_FRAME_SECONDS = .05f

        /** An [run] aim this close to what is left (device pixels: a lazy list's whole-pixel offsets) changes nothing. */
        const val AIM_SLACK_PX = 1f
    }
}

/**
 * The arithmetic of the ring that glides between the rows of a scrolling list ([RowGlideHost]). The ring is not animated
 * in window space (a list that scrolls while the ring glides would leave it behind): it is drawn at the focused row's
 * *current* edges plus a [carry] that starts as the distance from the new row back to where the ring was and shrinks to
 * nothing as the glide goes on, so a scroll moves the ring with the row it is heading for and at rest it lies exactly on it.
 */
internal object RowGlideMotion {
    /** The ring counts as shown, and so is glided away from by the next focus, while it is at least this opaque. */
    const val VISIBLE_FROM = .5f

    /**
     * Whether a focus change glides from where the ring is, or the ring just appears on the new row (it was not on
     * screen, so it has no place to glide from; reduced motion jumps).
     */
    fun glides(ringAlpha: Float, reduced: Boolean): Boolean = !reduced && ringAlpha >= VISIBLE_FROM

    /** One edge of the ring: the row's current [edge] plus what is left of the [carry] at the eased [progress] (1 = arrived, may overshoot). */
    fun edge(edge: Float, carry: Float, progress: Float): Float = edge + carry * (1f - progress)

    /** The carry that puts the ring on [from] while the row's edge is [edge]. */
    fun carry(from: Float, edge: Float): Float = from - edge

    /** An edge of the ring grown around its center to [scale] times the element's size: [near] is the left or top edge, [far] the right or bottom one. */
    fun grownNear(near: Float, far: Float, scale: Float): Float = near - (far - near) * (scale - 1f) / 2f

    fun grownFar(near: Float, far: Float, scale: Float): Float = far + (far - near) * (scale - 1f) / 2f

    /**
     * The scale the plate is drawn at around its row: [focusScale], squeezed with the row's press ([press]: its [PressPulse.amount])
     * to [Motion.PRESS_SCALE], so the plate, its ring and the row press as one, on the same curve.
     */
    fun pressedScale(focusScale: Float, press: Float): Float = Motion.lerp(focusScale, Motion.PRESS_SCALE, press)
}
