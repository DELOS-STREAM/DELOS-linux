package com.limelight.shell.screens

import com.limelight.R
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.settings.StreamMenuKeyboard
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.GlyphRole
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.Symbols

/**
 * The tutorial remaster (owner, 2026-12-16; prototype `build/tutorial-remaster-proto`, variant A): five short lessons chosen by the input
 * in hand, every page with a way out, the rest taught by one-time hints where it is first met ([com.limelight.shell.ui.HintKind]).
 * Everything here is pure: which inputs a device offers, which lessons an input gets, what each lesson asks for and says, and where Back
 * goes. The screen ([TutorialScreen]) draws it and wires the real input.
 */

/** How the player plays: the cards of "How do you play?". */
internal enum class TutorialInput { CONTROLLER, TOUCH, KEYBOARD, REMOTE }

/**
 * The controller in hand, for the lessons' wording and the stream menu's button: an Xbox-style pad ([XBOX], also a pad that is neither
 * PlayStation nor Xbox: [OTHER]), a DualSense or DualShock ([PLAYSTATION]), a handheld's built-in controls with the device's own Back
 * key ([HANDHELD], the Odin), the Steam Deck's ([DECK]: R4 opens the stream menu, L4 is its Guide, the Steam button is Steam's).
 */
internal enum class PadKind { XBOX, PLAYSTATION, OTHER, HANDHELD, DECK }

/** Why the tutorial runs: the first launch, an existing player meeting a new tutorial once ([RETURNING]), or Settings › About ([REPLAY]). */
enum class TutorialRun { FIRST, RETURNING, REPLAY }

/**
 * The device the tutorial runs on: a TV ([tv]), whether it has a touch screen and a keyboard or mouse, the controller kind ([pad]),
 * whether the player has a system Back to press (a phone's gesture, a handheld's key: [deviceBack]), the Windows Back preference
 * ([windowsBack]: Back is the Game Bar's, the stream menu buttons alone open the menu) and the stream menu buttons ([menuButtons],
 * Select + Start unless the player recorded others or turned them off).
 */
internal data class TutorialDevice(
    val tv: Boolean = false,
    val touchscreen: Boolean = true,
    val keyboard: Boolean = false,
    /** A real keyboard or mouse is connected now (not only one the firmware makes up): the K + M card's badge. */
    val keyboardConnected: Boolean = false,
    val pad: PadKind = PadKind.XBOX,
    val deviceBack: Boolean = true,
    val windowsBack: Boolean = false,
    val menuButtons: Set<Int> = setOf(ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_START),
)

/** The five lessons, in their order. */
internal enum class LessonId(val group: Int) {
    MOVE(R.string.tutorial_chapter_navigate),
    BACK(R.string.tutorial_chapter_navigate),
    INFO(R.string.tutorial_chapter_navigate),
    STREAM(R.string.tutorial_chapter_play),
    LEAVE(R.string.tutorial_chapter_play),
}

/**
 * What a step completes on: [FOCUS_MOVE] another cover focused; [SELECT] the focused cover started; [CLOSE_MENU] the open menu closed;
 * [INFO] Game info opened; [OPTIONS] the game's options opened; [STREAM_MENU] the stream menu opened; [DISCONNECT] Disconnect chosen.
 */
internal enum class StepGoal { FOCUS_MOVE, SELECT, CLOSE_MENU, INFO, OPTIONS, STREAM_MENU, DISCONNECT }

/**
 * One thing to do on a lesson page: its [goal], the glyphs of the controls that do it ([glyphs]: alternatives, each a chord of one or more
 * glyphs), and what the try pill says ([action], formatted with [arg] when set). A step whose control is A (or a tap or a click) itself
 * never offers Continue ([selfConfirming]).
 */
internal data class LessonStep(val goal: StepGoal, val glyphs: List<List<Glyph>>, val action: Int, val arg: String? = null) {
    val selfConfirming: Boolean get() = goal == StepGoal.SELECT || goal == StepGoal.DISCONNECT
}

/** A lesson as the input in hand gets it: its title, its text ([body] with [bodyArg], and [extra] appended) and its steps. */
internal data class LessonText(val title: Int, val body: Int, val steps: List<LessonStep>, val bodyArg: String? = null, val extra: Int? = null)

/** The tutorial's pages: the intro (a replay only), "How do you play?", one lesson per page, the end. */
internal sealed interface Page {
    data object Intro : Page
    data object Input : Page
    data class Learn(val lesson: LessonId, val index: Int, val count: Int) : Page
    data object End : Page
}

/** A page's name for the debug screen previews: intro, input, lesson_<lesson>, end (lower case). */
internal fun Page.previewKey(): String = when (this) {
    Page.Intro -> "intro"
    Page.Input -> "input"
    is Page.Learn -> "lesson_" + lesson.name.lowercase()
    Page.End -> "end"
}

/** The device's Back key (the Odin's lower right one, a phone's gesture) and Guide. */
internal val BACK_KEY = Glyph.Icon(Symbols.ARROW_BACK)

/** The handheld's own Back button as its pad glyph (the AYN cap on an AYN, the arrow elsewhere: GlyphButton). */
internal val PAD_BACK = Glyph.Pad(GlyphRole.BACK)
internal val GUIDE = Glyph.Pad(GlyphRole.GUIDE)

/** A touch control: the finger's gesture as the hint discs draw it. */
private val SWIPE = Glyph.Icon(Symbols.TOUCH_GESTURES)
private val PULL = Glyph.Icon(Symbols.SWIPE_UP)

internal object TutorialPlan {
    /** How long a lesson waits for its control before it offers Continue, and how many wrong presses do the same (rule 1, no dead end). */
    const val CONTINUE_AFTER_MS = 6000L
    const val CONTINUE_AFTER_WRONG = 2

    /** How long Y (or F) is held to skip the whole tutorial, the stream's hold (GuideTapHold.HOLD_MS). */
    const val SKIP_HOLD_MS = TUTORIAL_HOLD_MS

    /**
     * The cards of "How do you play?": a TV offers its remote and a controller (never touch); any other device a controller, touch where
     * it has a touch screen and the keyboard and mouse where one is connected (owner, 2026-12-16: only the inputs the device has).
     */
    fun inputCards(device: TutorialDevice): List<TutorialInput> =
        if (device.tv) listOf(TutorialInput.REMOTE, TutorialInput.CONTROLLER)
        else listOfNotNull(TutorialInput.CONTROLLER, TutorialInput.TOUCH.takeIf { device.touchscreen }, TutorialInput.KEYBOARD.takeIf { device.keyboard })

    /** The input the tutorial starts with: the kind used last where the device offers it, else the first card. */
    fun startInput(device: TutorialDevice, used: TutorialInput): TutorialInput = inputCards(device).let { if (used in it) used else it.first() }

    /** The lessons [input] gets on [device]: all five, the stream menu only where the input can open it. */
    fun lessons(input: TutorialInput, device: TutorialDevice): List<LessonId> =
        LessonId.entries.filter { it != LessonId.STREAM || streamControl(input, device) != null }

    /**
     * The pages: the intro on a replay and for a returning player (1.7.0's full experience, owner 2026-12-15; the first run saw it before
     * creating the profile), "How do you play?" where there is a choice, the lessons, the end.
     */
    fun pages(input: TutorialInput, device: TutorialDevice, run: TutorialRun): List<Page> = buildList {
        if (run != TutorialRun.FIRST) add(Page.Intro)
        if (inputCards(device).size > 1) add(Page.Input)
        val lessons = lessons(input, device)
        lessons.forEachIndexed { i, lesson -> add(Page.Learn(lesson, i, lessons.size)) }
        add(Page.End)
    }

    /** The page Back goes to from [index], or null on the first page (Back there points at the way out, or leaves a replay). */
    fun backTarget(index: Int): Int? = (index - 1).takeIf { it >= 0 }

    /** What a card of "How do you play?" says about its input on this device. */
    enum class Presence { CONNECTED, AVAILABLE }

    /**
     * The badge of [input]'s card: every input the device has right now wears one at once, not just the one used last (owner,
     * 2026-12-15): a controller or a keyboard and mouse that is [CONNECTED][Presence.CONNECTED], a touch screen that is
     * [AVAILABLE][Presence.AVAILABLE]. On a TV, whose own input devices can report a gamepad, the controller and the remote are badged
     * only while they are the input in use ([current]).
     */
    fun presence(input: TutorialInput, device: TutorialDevice, padConnected: Boolean, current: TutorialInput): Presence? = when (input) {
        TutorialInput.CONTROLLER -> Presence.CONNECTED.takeIf { if (device.tv) current == TutorialInput.CONTROLLER else padConnected }
        TutorialInput.KEYBOARD -> Presence.CONNECTED.takeIf { device.keyboardConnected }
        TutorialInput.TOUCH -> Presence.AVAILABLE.takeIf { device.touchscreen }
        TutorialInput.REMOTE -> Presence.CONNECTED.takeIf { current == TutorialInput.REMOTE }
    }

    /** The first lesson after "How do you play?" (or the first page where there is none). */
    fun firstLesson(pages: List<Page>): Int = pages.indexOfFirst { it is Page.Learn }.coerceAtLeast(0)

    /** The end page's index: where Skip the tutorial goes. */
    fun end(pages: List<Page>): Int = pages.indexOfFirst { it is Page.End }

    /**
     * How [input] opens the stream menu on [device]: the try's glyphs and texts; null where it cannot (a keyboard on a device whose
     * system has no Back to fall back on is never without: Ctrl+Shift+M works on every platform).
     */
    fun streamControl(input: TutorialInput, device: TutorialDevice): StreamControl? = when (input) {
        TutorialInput.REMOTE -> StreamControl(listOf(listOf(Glyph.B)), R.string.tutorial_stream_body_remote, R.string.tutorial_stream_try_remote, R.string.hint_stream_remote, backIsAction = true)
        TutorialInput.TOUCH -> StreamControl(listOf(listOf(PULL)) + if (device.deviceBack) listOf(listOf(BACK_KEY)) else emptyList(),
            if (device.deviceBack) R.string.tutorial_stream_touch_body else R.string.hint_stream_touch, R.string.tutorial_stream_touch_try, R.string.hint_stream_touch,
            backIsAction = device.deviceBack)
        TutorialInput.KEYBOARD -> StreamControl(listOf(StreamMenuKeyboard.caps()), R.string.tutorial_stream_body_keys, R.string.tutorial_stream_try_keys,
            R.string.hint_stream_keys, arg = StreamMenuKeyboard.label())
        TutorialInput.CONTROLLER -> when {
            // The Deck: R4, as in a stream (DELOS for Linux's PadMenuButtons; Steam keeps its own Steam button, L4 is Guide). No glyph
            // draws a back button, so the texts name it
            !device.tv && device.pad == PadKind.DECK ->
                StreamControl(emptyList(), R.string.tutorial_stream_body_deck, R.string.tutorial_stream_try_deck, R.string.hint_stream_deck,
                    key = ShellKeys.KEYCODE_DECK_R4)
            // Every other pad: the stream menu buttons held together (Guide is the PC's, DELOS-android#320), else nothing (no lesson
            // that asks for a shortcut the player turned off); the device's Back opens it too (not with the Windows Back preference)
            device.menuButtons.isEmpty() -> null
            else -> {
                val back = !device.tv && (device.pad == PadKind.HANDHELD || device.deviceBack) && !device.windowsBack
                StreamControl(emptyList(), R.string.tutorial_stream_chord_body, R.string.tutorial_stream_chord_try, R.string.hint_stream_chord,
                    chord = device.menuButtons, extra = if (back) R.string.tutorial_stream_back_gesture else null, backIsAction = back)
            }
        }
    }

    /** What lesson [id] says and asks for with [input] on [device]. */
    fun lesson(id: LessonId, input: TutorialInput, device: TutorialDevice): LessonText {
        val ps = input == TutorialInput.CONTROLLER && device.pad == PadKind.PLAYSTATION
        fun pick(pad: Int, playStation: Int, touch: Int, keys: Int, remote: Int) = when (input) {
            TutorialInput.TOUCH -> touch
            TutorialInput.KEYBOARD -> keys
            TutorialInput.REMOTE -> remote
            TutorialInput.CONTROLLER -> if (ps) playStation else pad
        }
        return when (id) {
            LessonId.MOVE -> LessonText(R.string.tutorial_move_pick_title,
                pick(R.string.tutorial_move_body_pad, R.string.tutorial_move_body_ps, R.string.tutorial_move_body_touch, R.string.tutorial_move_body_keys, R.string.tutorial_move_body_remote),
                listOf(
                    LessonStep(StepGoal.FOCUS_MOVE, listOf(listOf(if (input == TutorialInput.TOUCH) SWIPE else if (input == TutorialInput.KEYBOARD) Glyph.Cap(InputCap.ARROWS) else Glyph.DPAD_HORIZONTAL)),
                        when (input) { TutorialInput.TOUCH -> R.string.tutorial_swipe_try; TutorialInput.KEYBOARD -> R.string.tutorial_move_try_keys; else -> R.string.tutorial_move_try }),
                    LessonStep(StepGoal.SELECT, when (input) {
                        TutorialInput.TOUCH -> listOf(listOf(Glyph.TAP))
                        TutorialInput.KEYBOARD -> listOf(listOf(Glyph.Cap(InputCap.RETURN)), listOf(Glyph.CLICK))
                        else -> listOf(listOf(Glyph.A))
                    }, pick(R.string.tutorial_choose_try, R.string.tutorial_choose_try_ps, R.string.tutorial_tap_try, R.string.tutorial_choose_try_keys, R.string.tutorial_choose_try_remote)),
                ))
            LessonId.BACK -> LessonText(R.string.tutorial_back_title,
                pick(R.string.tutorial_back_body, R.string.tutorial_back_body_ps, R.string.tutorial_back_body_touch, R.string.tutorial_back_body_keys, R.string.tutorial_back_body_remote),
                listOf(LessonStep(StepGoal.CLOSE_MENU, when (input) {
                    TutorialInput.TOUCH -> (if (device.deviceBack) listOf(listOf(BACK_KEY)) else emptyList()) + listOf(listOf(Glyph.TAP))
                    TutorialInput.KEYBOARD -> listOf(listOf(Glyph.Cap(InputCap.ESCAPE)))
                    else -> listOf(listOf(Glyph.B))
                }, pick(R.string.tutorial_back_try, R.string.tutorial_back_try_ps, R.string.tutorial_back_try_touch, R.string.tutorial_back_try_keys, R.string.tutorial_back_try_remote))))
            LessonId.INFO -> LessonText(R.string.tutorial_info_options_title,
                pick(R.string.tutorial_info_body_pad, R.string.tutorial_info_body_ps, R.string.tutorial_info_body_touch, R.string.tutorial_info_body_keys, R.string.tutorial_info_body_remote),
                listOf(
                    LessonStep(StepGoal.INFO, when (input) {
                        TutorialInput.TOUCH -> listOf(listOf(PULL))
                        TutorialInput.KEYBOARD -> listOf(listOf(Glyph.Cap(InputCap.ARROW_DOWN)), listOf(Glyph.Cap(InputCap.SCROLL_DOWN)))
                        else -> listOf(listOf(Glyph.DPAD_DOWN))
                    }, when (input) { TutorialInput.TOUCH -> R.string.tutorial_pull_try; TutorialInput.KEYBOARD -> R.string.tutorial_info_try_keys; else -> R.string.tutorial_info_try }),
                    LessonStep(StepGoal.OPTIONS, when (input) {
                        TutorialInput.TOUCH -> listOf(listOf(Glyph.TAP))
                        TutorialInput.KEYBOARD -> listOf(listOf(Glyph.SECONDARY_CLICK), listOf(Glyph.Cap(InputCap.LETTER_O)))
                        TutorialInput.REMOTE -> listOf(listOf(Glyph.A))
                        else -> listOf(listOf(Glyph.MENU_RIGHT))
                    }, pick(R.string.tutorial_options_try, R.string.tutorial_options_try_ps, R.string.tutorial_hold_touch_try, R.string.tutorial_options_try_keys, R.string.tutorial_options_try_remote)),
                ))
            LessonId.STREAM -> {
                val control = requireNotNull(streamControl(input, device))
                LessonText(R.string.tutorial_stream_title, control.body,
                    listOf(LessonStep(StepGoal.STREAM_MENU, control.glyphs, control.action, control.arg)), bodyArg = control.arg, extra = control.extra)
            }
            LessonId.LEAVE -> LessonText(R.string.tutorial_leave_title, R.string.tutorial_leave_body,
                listOf(LessonStep(StepGoal.DISCONNECT, when (input) {
                    TutorialInput.TOUCH -> listOf(listOf(Glyph.TAP))
                    TutorialInput.KEYBOARD -> listOf(listOf(Glyph.Cap(InputCap.RETURN)), listOf(Glyph.CLICK))
                    else -> listOf(listOf(Glyph.A))
                }, if (input == TutorialInput.TOUCH || input == TutorialInput.KEYBOARD) R.string.tutorial_leave_touch_try else R.string.tutorial_leave_try)))
        }
    }

    /** Whether Back is what [id]'s page teaches with [input] (so it does not step back a page): the Back lesson, and the stream lesson where Back opens the menu. */
    fun backIsLesson(id: LessonId?, input: TutorialInput, device: TutorialDevice): Boolean = when (id) {
        LessonId.BACK -> true
        LessonId.STREAM -> streamControl(input, device)?.backIsAction == true
        else -> false
    }

    /** The way out of every page for [input] (rule 2): Y skips a page and a held Y the tutorial; a remote has no Y, it focuses a pill. */
    fun wayOut(input: TutorialInput): WayOut = when (input) {
        TutorialInput.REMOTE -> WayOut.SKIP_PILL
        TutorialInput.TOUCH -> WayOut.TAP_PILLS
        else -> WayOut.HOLD_Y
    }
}

/** How a page is left without its lesson ([TutorialPlan.wayOut]). */
internal enum class WayOut {
    /** Y skips the page, a held Y (F on a keyboard) the tutorial. */
    HOLD_Y,
    /** The remote's focusable "Skip the tutorial" pill in the hint bar, reached with Up. */
    SKIP_PILL,
    /** Tap pills: Skip and Skip the tutorial. */
    TAP_PILLS,
}

/**
 * How the input opens the stream menu: the try's [glyphs] (alternatives of chords), the lesson's [body] ([arg] formats it and [action]),
 * the first stream's hint ([hint]), the stream menu buttons ([chord], held together and let go), whether Back is how ([backIsAction]: a remote's
 * Back, a handheld's key, a phone's gesture), a sentence appended to the body ([extra]) and a button of its own that opens it when let
 * go ([key]: the Steam Deck's R4).
 */
internal data class StreamControl(
    val glyphs: List<List<Glyph>>, val body: Int, val action: Int, val hint: Int,
    val arg: String? = null, val chord: Set<Int> = emptySet(), val backIsAction: Boolean = false, val extra: Int? = null,
    val key: Int? = null,
)

/**
 * The stream lesson's [buttons] (the stream menu buttons, Select + Start by default), held together in any order and let go: [onKey]
 * says when a key completes them, and the tutorial's key handling opens the stream with the lesson it is on at that key. One instance
 * lives for the whole tutorial, so it holds no callback: a callback made with the page that created it (the intro) never opened the
 * stream on the stream lesson (owner, 2026-12-21: Select + Start did nothing in the tutorial).
 */
internal class TutorialChord(val buttons: Set<Int>) {
    private var completed = false
    private val shortcut = com.limelight.shell.ButtonShortcut(buttons) { completed = true }

    /** A key of [buttons]; true when it completes the chord (the last of them let go after all were held together). */
    fun onKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        shortcut.onKey(keyCode, action, repeatCount)
        return completed.also { completed = false }
    }
}
