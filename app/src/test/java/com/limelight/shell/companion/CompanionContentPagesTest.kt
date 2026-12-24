package com.limelight.shell.companion

import com.limelight.shell.settings.GameSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** The pure parts of the artwork, filter and profile pages: what they cut, count and fit. */
class CompanionContentPagesTest {
    private val chipMetrics = SizedMetrics(36)
    private val width = PAGE_WIDTH - 2 * MessageFit.PAD_X

    // ---- Filters ----
    private fun rows(items: List<String>, max: Int = 2) = ChipFit.rows(items, width, max, chipMetrics, 36f, 18f) { "+$it" }

    @Test fun filtersThatFitAreAllShown() {
        assertEquals(listOf(listOf("Action", "Native HDR", "10\u201330 h")), rows(listOf("Action", "Native HDR", "10\u201330 h")))
        assertEquals(emptyList<List<String>>(), rows(emptyList()))
    }

    @Test fun filtersPastTwoRowsAreCountedAndNoRowIsWiderThanTheBox() {
        val items = List(14) { "Role-playing ${it + 1}" }
        val rows = rows(items)
        assertEquals(2, rows.size)
        rows.forEach { row -> assertTrue("$row", row.sumOf { (chipMetrics.width(it) + 72f).toDouble() } + 18f * (row.size - 1) <= width) }
        val named = rows.flatten().dropLast(1)
        assertEquals(items.take(named.size), named)
        assertEquals("+${items.size - named.size}", rows.last().last())
        assertTrue("a second row is used", rows[1].size > 1)
    }

    @Test fun theFilterPageFitsTheLowestPanelWithTwoRowsOfChips() {
        val used = 230f + 2 * MessageFit.TEXT * MessageFit.TEXT_LINE + chipsHeight(2) + 2 * MessageFit.GAP
        assertTrue("$used", used <= messageRoom(LOW_PAGE))
    }

    @Test fun theCountSentenceFollowsTheFiltersAndWhatIsKnown() {
        assertEquals(FilterCount.All(48), filterCount(48, 48, active = false))
        // Without a filter the count is what is shown, whatever the total says
        assertEquals(FilterCount.All(36), filterCount(36, null, active = false))
        assertEquals(FilterCount.Of(7, 48), filterCount(7, 48, active = true))
        assertEquals(FilterCount.Of(0, 48), filterCount(0, 48, active = true))
        // An artwork list whose unfiltered total was never loaded can only say how many match
        assertEquals(FilterCount.Some(12), filterCount(12, null, active = true))
    }

    @Test fun filterPagesAreModalAndIndependent() {
        val library = FilterPage(true, emptyList(), null, FilterUnit.GAMES) {}
        val art = FilterPage(false, emptyList(), null, FilterUnit.IMAGES) {}
        assertEquals(PagePriority.MODAL, library.priority)
        assertTrue(library.priority > PagePriority.SCREEN)
        assertTrue(library.key != art.key)
    }

    // ---- Artwork ----

    @Test fun thePictureKeepsItsRatioAndLeavesTheFactsTheirRoom() {
        for (height in listOf(LOW_PAGE, THOR_PAGE).map { it - 150f - CompanionCanvas.GAP }) for (facts in 0..ArtworkFit.FACTS) {
            for (ratio in listOf(2f / 3f, 1f, 1f / 4f, 460f / 215f, 1920f / 620f, 4f)) {
                val place = ArtworkFit.place(PAGE_WIDTH, height, ratio, facts)
                val what = "$ratio in $height with $facts facts: $place"
                assertEquals(what, ratio, place.width / place.height, ratio * 1e-4f)
                val factsWidth = PAGE_WIDTH - ArtworkFit.GAP - place.width
                val factsHeight = height - place.height
                assertTrue(what, place.width <= PAGE_WIDTH + .01f && place.height <= height + .01f)
                if (facts > 0) assertTrue(what, if (place.beside) factsWidth >= ArtworkFit.FACTS_WIDTH - .01f else factsHeight >= (facts + 1) / 2 * (ArtworkFit.FACTS_ROW + 18f) - .01f)
            }
        }
    }

    @Test fun aCoverStandsBesideItsFactsAndAWideImageOverThem() {
        val height = THOR_PAGE - 168f
        assertTrue(ArtworkFit.place(PAGE_WIDTH, height, 2f / 3f, 4).beside)
        assertFalse(ArtworkFit.place(PAGE_WIDTH, height, 1920f / 620f, 4).beside)
        // A cover uses all the height there is
        assertEquals(height, ArtworkFit.place(PAGE_WIDTH, height, 2f / 3f, 4).height, .01f)
    }

    @Test fun anEmptyAreaOrABadRatioGivesAnEmptyBox() {
        for (place in listOf(ArtworkFit.place(0f, 100f, 1f, 4), ArtworkFit.place(100f, -1f, 1f, 4), ArtworkFit.place(100f, 100f, 0f, 4), ArtworkFit.place(100f, 100f, Float.NaN, 4))) {
            assertEquals(0f, place.width, 0f)
            assertEquals(0f, place.height, 0f)
        }
    }

    // ---- Profile ----

    @Test fun customSettingsAreThoseThatDifferFromTheirDefault() {
        val defaults = mapOf("a" to 1, "b" to "x", "c" to true, "d" to 5)
        val stored = mapOf("a" to 1, "b" to "y", "c" to false, "unrelated" to 9)
        assertEquals(2, customSettingCount(stored, defaults))
        assertEquals(0, customSettingCount(emptyMap<String, Any>(), defaults))
    }

    @Test fun gamesWithOverridesAreCountedOncePerGame() {
        val pc = UUID.randomUUID()
        val other = UUID.randomUUID()
        val all = mapOf(
            "ui_game_${pc}_11_list_resolution" to "1080",
            "ui_game_${pc}_11_list_fps" to "60",
            "ui_game_${pc}_12_checkbox_enable_hdr" to true,
            "ui_game_${other}_11_list_fps" to "30",
            // Not a per-game setting key: only a private codec bitrate slot
            "ui_game_${pc}_13_codec_bitrate_hevc" to 1000,
            "ui_theme" to "dark",
        )
        assertEquals(3, GameSettingsStore.overriddenGameCount(all))
        assertEquals(0, GameSettingsStore.overriddenGameCount(emptyMap<String, Any>()))
    }
}
