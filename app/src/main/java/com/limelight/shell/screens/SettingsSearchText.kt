package com.limelight.shell.screens

import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusRing
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.SETTING_ROWS
import kotlin.math.ceil
import kotlin.math.floor
import java.text.Normalizer
import java.util.Locale

/**
 * How the settings search compares text, so that the letter picker of every language can find every title
 * (the keys of `settings_screen_search_letters`):
 *
 * * **Latin, Cyrillic**: lower-cased substring, as before.
 * * **Japanese**: the picker has the 46 basic hiragana. Both the query and the text are folded to a kana skeleton ([fold]:
 *   katakana become hiragana, dakuten and small kana are dropped, the long-vowel mark is dropped) so that `ひつとれと` finds
 *   ビットレート; the kanji of titles are replaced by their readings ([JapaneseReadings]) before folding.
 * * **Korean**: the picker has the 14 initial consonants (choseong). A query of them finds the titles whose syllables start
 *   with those consonants in that order ([initials]): `ㅎㅅㄷ` finds 해상도.
 * * **Chinese**: the picker has A-Z; besides matching Latin text, a letter sequence also finds the titles whose characters
 *   have these pinyin initials ([PinyinInitials]): `sz` finds 设置.
 */
internal object SearchText {
    /** A test of one word of the query against one row; see [matcher]. */
    fun interface Matcher { fun matches(word: String): Boolean }

    /**
     * The matcher of one row. [text] is everything the row is searched by, [titles] the short names (label, section, tab,
     * extra search terms) that readings and initials are made of, [language] the language of the texts (`ja`, `zh`, ...).
     */
    fun matcher(text: String, titles: String, language: String): Matcher {
        val plain = text.lowercase(Locale.ROOT)
        val folded by lazy(LazyThreadSafetyMode.NONE) {
            fold(text) + " " + if (language == "ja") fold(JapaneseReadings.read(titles)) else ""
        }
        val titleInitials by lazy(LazyThreadSafetyMode.NONE) { initials(titles, pinyin = language == "zh") }
        return Matcher { word ->
            plain.contains(word) || folded.contains(fold(word)) ||
                (word.all { it.isLetterOrDigit() } && titleInitials?.contains(word.map { plainJamo(it) }.joinToString("")) == true)
        }
    }

    /** Lower case; kana as hiragana without dakuten, small forms and the long-vowel mark. Text without kana is only lower-cased. */
    fun fold(text: String): String {
        val out = StringBuilder(text.length)
        for (original in text.lowercase(Locale.ROOT)) {
            if (original == '\u30FC' || original == '\u3099' || original == '\u309A') continue
            val ch = if (original in '\u30A1'..'\u30F6') (original.code - 0x60).toChar() else original
            if (ch in '\u3041'..'\u3096') {
                val base = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)[0]
                out.append(SMALL_KANA[base] ?: base)
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    /**
     * The initials of [text] with the spaces and punctuation removed: the initial consonant of every Hangul syllable, the
     * pinyin initial of every Han character when [pinyin] (a placeholder for one that has none), letters and digits as they
     * are. Null when the text has no Hangul and no pinyin Han, so that other languages never match by initials.
     */
    fun initials(text: String, pinyin: Boolean): String? {
        var any = false
        val out = StringBuilder()
        for (ch in text.lowercase(Locale.ROOT)) {
            when {
                ch in '\uAC00'..'\uD7A3' -> { out.append(plainJamo(CHOSEONG[(ch.code - 0xAC00) / (21 * 28)])); any = true }
                ch in '\u3131'..'\u314E' -> { out.append(plainJamo(ch)); any = true }
                ch in '\u4E00'..'\u9FFF' -> {
                    out.append(if (pinyin) PinyinInitials.of(ch) ?: NO_INITIAL else NO_INITIAL)
                    if (pinyin) any = true
                }
                ch.isLetterOrDigit() -> out.append(ch)
            }
        }
        return if (any) out.toString() else null
    }

    /** A double consonant as its plain one: the picker offers 14, an input method also types ㄲ ㄸ ㅃ ㅆ ㅉ. */
    fun plainJamo(ch: Char): Char = DOUBLE_JAMO[ch] ?: ch

    private const val NO_INITIAL = '\uFFFF'
    private const val CHOSEONG = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private val DOUBLE_JAMO = mapOf('ㄲ' to 'ㄱ', 'ㄸ' to 'ㄷ', 'ㅃ' to 'ㅂ', 'ㅆ' to 'ㅅ', 'ㅉ' to 'ㅈ')
    private val SMALL_KANA = mapOf(
        'ぁ' to 'あ', 'ぃ' to 'い', 'ぅ' to 'う', 'ぇ' to 'え', 'ぉ' to 'お', 'っ' to 'つ', 'ゃ' to 'や', 'ゅ' to 'ゆ', 'ょ' to 'よ',
        'ゎ' to 'わ', 'ゕ' to 'か', 'ゖ' to 'け',
    )
}

/**
 * The geometry of the on-screen letter picker: nine keys to a row, and more columns of slightly smaller keys when six rows are not enough.
 * The compact stage does not squeeze that grid: its keys keep the 64 px target in [COMPACT_ROWS] rows that scroll sideways together.
 */
internal object LetterPicker {
    const val COLUMNS = 9
    const val MAX_ROWS = 6
    const val KEY = 74
    const val GAP = 12
    const val WIDTH = 820

    const val COMPACT_ROWS = 2
    const val COMPACT_KEY = 64
    const val COMPACT_GAP = 26

    /**
     * The keys are a dense grid (docs/GUI.md, "Focus spacing"): a focused key neither grows nor glows, and its accent ring lies inside its
     * edge, so nothing of its look reaches a neighbour and the gaps need only [FocusSpacing.CLEAR].
     */
    val KEY_RING = FocusRing(width = 4f, gap = -4f, drops = .45f)
    val KEY_LOOK = FocusLook(1f, outset = KEY_RING.gap, band = KEY_RING.width, drops = KEY_RING.drops)

    /** Between two keys, across and down; the compact keys' rows and the compact Space key too. */
    val KEYS = FocusGap(KEY_LOOK, KEY.toFloat(), GAP.toFloat())
    val COMPACT_KEYS = FocusGap(KEY_LOOK, COMPACT_KEY.toFloat(), COMPACT_GAP.toFloat())

    /** The search field ([com.limelight.shell.ui.TextFieldPill], 84 px high): 1.05 and a 4 px band 4 px outside, inside its scaled layer. */
    private val FIELD_LOOK = FocusLook(1.05f, outset = 4f, band = 4f, drops = .32f)
    private const val FIELD_HEIGHT = 84f

    /**
     * Under the field to the keys (18 + 16 px on the 16:9 stage, 29 on the compact one): the gap breathes, it opens under the focused field
     * (docs/DESIGN_SYSTEM.md, "Breathing row"); a key's look reaches nothing, so the keys never open it.
     */
    val FIELD_TO_KEYS = BreathingPair(FIELD_LOOK, FIELD_HEIGHT, KEY_LOOK, KEY.toFloat(), 34f)
    val COMPACT_FIELD_TO_KEYS = BreathingPair(FIELD_LOOK, FIELD_HEIGHT, KEY_LOOK, COMPACT_KEY.toFloat(), 29f)

    /** From the last row of keys down to the 76 px Space / Delete / Clear pills (16:9); it opens over the focused pills. */
    val KEYS_TO_PILLS = BreathingPair(KEY_LOOK, KEY.toFloat(), FocusSpacing.PILL, 76f, 32f)

    /**
     * Between the pills (side by side, a breathing [com.limelight.shell.ui.FocusRow] resting at the focus air), and between the compact
     * Delete / Clear circles (a breathing column).
     */
    const val PILL_GAP = 14f
    val COMPACT_CIRCLES = BreathingPair(FocusSpacing.PILL, COMPACT_KEY.toFloat(), FocusSpacing.PILL, COMPACT_KEY.toFloat(), 31f)

    /**
     * The most the column opens, under the focused field ([FIELD_BREATH]; beside the field it has no pills) or over the focused pills
     * (never both: the keys stand between them): room it keeps for its breath, so it never runs past its area.
     */
    val FIELD_BREATH: Float = Breathing.target(FIELD_LOOK, FIELD_HEIGHT, FIELD_TO_KEYS.rest)
    val BREATH_ROOM: Float = maxOf(FIELD_BREATH, Breathing.target(FocusSpacing.PILL, 76f, KEYS_TO_PILLS.rest))

    /** From the compact keys down to the first result row (a [SETTING_ROWS] row): 15 px and the list's own 14 px at its top. */
    val COMPACT_KEYS_TO_RESULTS = FocusGap(SETTING_ROWS.look, SETTING_ROWS.size, 29f)

    /** The faded ends of the compact picker's scrolling layer, and its room above and below the keys (the layer never ends on a key). */
    const val COMPACT_EDGE = 24f
    const val COMPACT_RING_ROOM = 12f

    fun columns(keys: Int): Int = if (keys <= COLUMNS * MAX_ROWS) COLUMNS else (keys + MAX_ROWS - 1) / MAX_ROWS

    /**
     * How the picker's column fits the height its row leaves it on a non-compact stage (owner, 2026-12-15; prototype
     * `build/audit-protos/search/index.html`, "B, then C"): [Mode.TODAY] while the field, the keys and the Space / Delete / Clear pills fit
     * (with the pills' focus reach); else Delete and Clear stand as circles beside the field, Space is the last key and the keys take
     * what the height allows down to the [MIN_KEY] target ([Mode.BESIDE]); below that today's keys scroll up and down in a box of whole
     * rows and a [PEEK] of the next, the pills under it ([Mode.SCROLL]). The compact stage keeps its own picker.
     */
    enum class Mode { TODAY, BESIDE, SCROLL }

    /** A [Mode] with its [key] edge, its [rows] of keys (Space's own row included), the [visible] rows of a scrolling box and whether Space has a row of its own. */
    data class Fit(val mode: Mode, val key: Int, val rows: Int, val visible: Int, val spaceRow: Boolean) {
        /** The height of the keys' box: all rows, or the visible ones and the peek of the next when they scroll. */
        val keysHeight: Float get() = if (mode == Mode.SCROLL && visible < rows) visible * (key + GAP) - GAP + PEEK else rows * (key + GAP) - GAP.toFloat()
    }

    /** The least key (a touch target), the padding at both ends of a wide key's word (Space). */
    const val MIN_KEY = 64
    const val WIDE_PADDING = 24f

    /** [Mode.BESIDE]: the Delete and Clear circles (the pills' height), their gaps to the field and to each other (both focus reaches and 8 px), the narrower field. */
    const val CIRCLE = 76f
    const val CIRCLE_TO_FIELD = 48f
    const val CIRCLE_GAP = 32f
    const val BESIDE_FIELD = WIDTH - 2f * CIRCLE - CIRCLE_TO_FIELD - CIRCLE_GAP

    /** [Mode.SCROLL]: the part of the next row that shows under the last whole one, and the fade at a cut edge. */
    const val PEEK = 30f
    const val SCROLL_FADE = 24f

    /** The Space / Delete / Clear pills' focus reach under the column. */
    private val PILL_REACH = FocusSpacing.PILL.reach(PILL_HEIGHT)

    /** Today's column: the field, [rows] of keys [key] high, the pills, their focus reach and the room of the column's breath. */
    fun columnHeight(rows: Int, key: Int): Float =
        FIELD_HEIGHT + FIELD_TO_KEYS.rest + rows * key + (rows - 1) * GAP + KEYS_TO_PILLS.rest + PILL_HEIGHT + PILL_REACH + BREATH_ROOM

    /** The picker for [keys] keys in a column [height] stage px high, whose Space key's word and padding are [space] wide. */
    fun fit(keys: Int, height: Float, space: Float): Fit {
        val columns = columns(keys)
        val key = keySize(columns)
        val rows = (keys + columns - 1) / columns
        if (columnHeight(rows, key) <= height + .5f) return Fit(Mode.TODAY, key, rows, rows, false)
        // Space follows the last letter, or starts a row of its own when the last row has no room for it
        val last = keys - (rows - 1) * columns
        fun spaceRow(k: Int): Boolean = last + ceil((maxOf(space, k.toFloat()) + GAP) / (k + GAP)).toInt() > columns
        fun keyFor(r: Int): Int = floor((height - FIELD_HEIGHT - FIELD_TO_KEYS.rest - FIELD_BREATH - (r - 1) * GAP) / r).toInt()
        var own = spaceRow(key)
        var k = minOf(key, keyFor(rows + if (own) 1 else 0))
        own = spaceRow(maxOf(k, MIN_KEY))
        k = minOf(key, keyFor(rows + if (own) 1 else 0))
        if (k >= MIN_KEY) return Fit(Mode.BESIDE, k, rows + if (own) 1 else 0, rows + if (own) 1 else 0, own)
        val box = height - FIELD_HEIGHT - FIELD_TO_KEYS.rest - KEYS_TO_PILLS.rest - PILL_HEIGHT - PILL_REACH - BREATH_ROOM
        val visible = floor((box - PEEK + GAP) / (key + GAP)).toInt().coerceIn(1, rows)
        return Fit(Mode.SCROLL, key, rows, visible, false)
    }

    /** Between the picker's column and the results' column on a non-compact stage. */
    const val RESULTS_GAP = 70f

    /** The results' column on the Odin's 16:9 stage at 100 % (the side margins, the picker and [RESULTS_GAP] taken off): 730. */
    const val RESULTS_REFERENCE = 1920f - 2f * SettingsLayout.TITLE_X - WIDTH - RESULTS_GAP

    /** A result's chevron (the action row's 30 px glyph). */
    const val RESULT_CHEVRON = 30f

    /**
     * What a result row takes besides its widest text: the list's padding on both sides, the row's padding, its icon, the gaps after the icon
     * and before the chevron, and the chevron.
     */
    const val RESULT_CHROME = 2f * (18f + com.limelight.shell.ui.SETTING_LIST_ROOM) + 2f * com.limelight.shell.ui.RowValueFit.PADDING +
        com.limelight.shell.ui.RowValueFit.ICON + 2f * com.limelight.shell.ui.RowValueFit.GAP + RESULT_CHEVRON

    /**
     * Whether a non-compact stage [stageWidth] wide with side margins [margin] keeps the picker and the results side by side: while the
     * results' column holds every result's name and its place on one line ([widestText]: the widest of them as drawn, stage px), or is at
     * least the Odin's ([RESULTS_REFERENCE]). Otherwise the search takes the compact arrangement, the results under the picker at the full
     * width (owner, 2026-12-18: on the Steam Deck at 120 % the results' column cut the names and wrapped their places).
     */
    fun beside(stageWidth: Float, margin: Float, widestText: Float): Boolean =
        stageWidth - 2f * margin - WIDTH - RESULTS_GAP + .5f >= minOf(RESULT_CHROME + widestText, RESULTS_REFERENCE)

    /** The key edge in stage px: [KEY] up to nine columns, else what fits the 820 px of the picker. */
    fun keySize(columns: Int): Int = ((WIDTH - GAP * (columns - 1)) / columns).coerceAtMost(KEY)

    /** The keys of one of the compact picker's rows: the alphabet runs on from the first row into the second. */
    fun compactColumns(keys: Int): Int = ((keys + COMPACT_ROWS - 1) / COMPACT_ROWS).coerceAtLeast(1)
}
