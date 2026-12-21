package com.limelight.shell.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.fillMaxSize

/**
 * Text that names buttons (owner, 2026-12-16): a button in a hint or lesson text is the app's glyph for the input in use, inline at the
 * text's size, never its letter; a gesture or a key word is bold. In the string a button is a token, `{B}`, and a bold word `**word**`
 * ([parse]); the tokens are the same in every language.
 */
object GlyphText {
    /**
     * An inline glyph's circle in the text's em: about the text's line (owner, 2026-12-18: at ≈ 1.15 × the cap height the glyphs in a hint
     * were too small to read on a handheld). Its placeholder is as tall, centred on the text (docs/DESIGN_SYSTEM.md "Input glyphs in
     * text").
     */
    const val GLYPH_EM = 1.25f

    /** The air between an inline glyph's circle and the text beside it, in the text's em (owner, 2026-12-19). */
    const val AIR_EM = .35f

    /**
     * The air between an inline glyph's circle and the next line's circle, in the text's em (owner, 2026-12-19: the bigger glyphs
     * crowded the lines above and below, and .35 em down still read tight): a text with a glyph has lines at least [LINE_EM] apart.
     */
    const val LINE_AIR_EM = .55f

    /** The least line height of a text with a glyph, in its em: the circle and [LINE_AIR_EM] (1.8 em). */
    const val LINE_EM = GLYPH_EM + LINE_AIR_EM

    /** A piece of the text: plain, bold, or a button's glyph. */
    sealed interface Part {
        data class Plain(val text: String) : Part
        data class Bold(val text: String) : Part
        data class Button(val glyph: Glyph) : Part
    }

    /** The buttons a token names: the pad's places (drawn for the pad in use, a keyboard's key, a remote's key), Guide and the system's Back. */
    val TOKENS: Map<String, Glyph> = mapOf(
        "A" to Glyph.A, "B" to Glyph.B, "X" to Glyph.X, "Y" to Glyph.Y,
        "MENU_L" to Glyph.MENU_LEFT, "MENU_R" to Glyph.MENU_RIGHT, "DOWN" to Glyph.DPAD_DOWN, "MOVE" to Glyph.DPAD_HORIZONTAL,
        "GUIDE" to Glyph.Pad(GlyphRole.GUIDE), "BACK" to Glyph.Icon(Symbols.ARROW_BACK),
    )

    private val PATTERN = Regex("""\{([A-Z_]+)\}|\*\*(.+?)\*\*""")

    /** [text] in parts: `{B}` a button (unknown tokens stay as written), `**word**` bold, the rest plain. */
    fun parse(text: String): List<Part> = buildList {
        var at = 0
        for (match in PATTERN.findAll(text)) {
            if (match.range.first > at) add(Part.Plain(text.substring(at, match.range.first)))
            val token = match.groupValues[1]
            when {
                token.isNotEmpty() -> add(TOKENS[token]?.let { Part.Button(it) } ?: Part.Plain(match.value))
                else -> add(Part.Bold(match.groupValues[2]))
            }
            at = match.range.last + 1
        }
        if (at < text.length) add(Part.Plain(text.substring(at)))
    }

    /** [text] without its markup, the buttons as [name] calls them (for measuring and for screen readers). */
    fun plain(text: String, name: (Glyph) -> String = { "" }): String = parse(text).joinToString("") {
        when (it) {
            is Part.Plain -> it.text
            is Part.Bold -> it.text
            is Part.Button -> name(it.glyph)
        }
    }
}

/**
 * [text] ([GlyphText.parse]) in [style]: each button as its glyph for the input in use ([forKind]: a keyboard's key cap, a touch
 * player's tap), inline at the text's size, each `**word**` bold.
 */
@Composable
fun GlyphTextView(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val kind = ControllerGlyphs.kind
    val parts = remember(text) { GlyphText.parse(text) }
    val annotated = remember(parts) {
        buildAnnotatedString {
            parts.forEachIndexed { i, part ->
                when (part) {
                    is GlyphText.Part.Plain -> append(part.text)
                    is GlyphText.Part.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part.text) }
                    is GlyphText.Part.Button -> appendInlineContent("g$i", "\u25A1")
                }
            }
        }
    }
    // Each glyph's circle is about the text's line ([GlyphText.GLYPH_EM]), centred on the text, with [GlyphText.AIR_EM] of air on each side
    // and [GlyphText.LINE_AIR_EM] to the next line's circle
    val stage = LocalStage.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val k = stage.dpPerPx * density.density
    val fontPx = with(density) { style.fontSize.toPx() }
    val glyphStage = fontPx * GlyphText.GLYPH_EM / k
    val inline = parts.withIndex().filter { it.value is GlyphText.Part.Button }.associate { (i, part) ->
        val glyph = (part as GlyphText.Part.Button).glyph
        val shown = glyph.forKind(kind) ?: glyph
        val caps = (shown as? Glyph.Cap)?.cap?.let { it.symbols.size + it.alternative.size } ?: 1
        // The caps' boxes are 1 / BUTTON_INK_FRACTION of their circles wide: the first and the last circle's outer edges, then the air
        val width = GlyphText.GLYPH_EM * ((caps - 1) / BUTTON_INK_FRACTION + 1f) + 2 * GlyphText.AIR_EM
        "g$i" to InlineTextContent(Placeholder(width.em, GlyphText.GLYPH_EM.em, PlaceholderVerticalAlign.TextCenter)) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                GlyphButton(shown, glyphStage.toInt().coerceAtLeast(12))
            }
        }
    }
    val lineEm = when {
        style.lineHeight.isEm -> style.lineHeight.value
        style.lineHeight.isSp -> with(density) { style.lineHeight.toPx() } / fontPx
        else -> 0f
    }
    val spaced = if (inline.isNotEmpty() && lineEm < GlyphText.LINE_EM) style.copy(lineHeight = GlyphText.LINE_EM.em) else style
    BasicText(annotated, modifier, style = spaced, inlineContent = inline)
}
