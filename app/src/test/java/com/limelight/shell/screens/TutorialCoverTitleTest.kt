package com.limelight.shell.screens

import com.limelight.shell.ui.CoverTitle
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tutorial's demo covers set "Your game" as Home's covers set a title (CoverTitle): at every size the tutorial uses and every
 * interface size, the longest word fits the cover's line, so the title breaks only between words (owner, 2026-12-15: it showed
 * "Your / gam / e" on every shape).
 */
class TutorialCoverTitleTest {
    /**
     * The words of tutorial_game in the languages Unbounded covers, in em: the advances of unbounded.ttf at weight 600 (fontTools,
     * no kerning). Japanese, Korean and Chinese fall back to the system font and break between characters.
     */
    private val wordEm = mapOf(
        "Your" to 3.002f, "game" to 3.544f, "Tvoje" to 3.383f, "hra" to 2.125f, "Dein" to 2.73f, "Spiel" to 2.979f, "Tu" to 1.576f,
        "juego" to 3.389f, "Ton" to 2.373f, "jeu" to 1.799f, "Seu" to 2.327f, "jogo" to 2.68f, "Твоя" to 3.071f, "гра" to 2.182f,
    )

    @Test
    fun noWordOfTheDemoCoverTitleIsBroken() {
        val widest = wordEm.values.max()
        for (scale in listOf(TutorialCovers.ROW, TutorialCovers.ROW * .5f / TutorialCovers.ROW)) for (textScale in listOf(1f, 1.1f, 1.2f, 1.3f)) {
            val title = CoverTitle.of(scale)
            val room = HomeCompact.TILE * scale - 2f * title.inset
            val full = title.size * textScale
            val size = if (title.fit) CoverTitle.fitSize(full, room, widest * full) else full
            assertTrue("cover at $scale, interface $textScale: a ${widest * size} px word in $room px", widest * size <= room)
        }
    }
}
