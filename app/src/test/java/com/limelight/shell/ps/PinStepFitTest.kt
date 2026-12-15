package com.limelight.shell.ps

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The PIN step's compact layouts (audit P1 #20, prototype variant B with fallback C, build/audit-protos/ps-pin): today on the standard
 * shapes, one column on 1:1, Thor and the Retroid Mini at 100 %, the scrolling text beside the pad on the Pocket Micro and the Retroid
 * Mini at 120 / 130 %. Texts wrap as Figtree (≈ .5 em a character, line 1.2) and Unbounded (≈ .68 em, line 1.24) do at each size.
 */
class PinStepFitTest {
    private class Lang(val title: String, val note: String, val eyebrow: String, val hint: String, val steps: List<String>)

    private val en = Lang("Enter the PIN from your PS5", "On the PS5: Settings › System › Remote Play › Pair Device. Enter the 8 digits shown on the TV.",
        "PS5 · ACCOUNT LINKED", "Use the D-pad and A, or type the digits. The eighth digit pairs.", listOf("Find console", "Sign in", "Enter PIN"))
    private val cs = Lang("Zadej PIN ze své PS5", "Na PS5: Nastavení › Systém › Remote Play › Spárovat zařízení. Zadej 8 číslic z televize.",
        "PS5 · ÚČET PROPOJEN", "Ovládej D-padem a A, nebo čísla napiš. Osmou číslicí se spáruje.", listOf("Najít konzoli", "Přihlásit se", "Zadat PIN"))
    private val de = Lang("Gib die PIN deiner PS5 ein", "Auf der PS5: Einstellungen › System › Remote Play › Gerät koppeln. Gib die 8 Ziffern vom Fernseher ein.",
        "PS5 · KONTO VERKNÜPFT", "Steuerkreuz und A oder die Ziffern tippen. Die achte Ziffer koppelt.", listOf("Konsole finden", "Anmelden", "PIN eingeben"))

    /** Stage px from StagePlanner; [width] the content width (the stage less the sides). */
    private class Shape(val height: Float, val width: Float)

    private val standard = mapOf("16:9" to Shape(1080f, 1776f), "16:10" to Shape(1200f, 1776f), "20:9" to Shape(1080f, 2256f), "4:3" to Shape(1089f, 1308f))
    private val square = Shape(1050.7f, 906.7f)
    private val thor = Shape(956.8f, 954.6f)
    private val micro = Shape(721.6f, 938.4f)
    private val retroid = Shape(830.7f, 963.6f)

    private fun wrap(chars: Int, em: Float, size: Float, line: Float, s: Float, width: Float): Float {
        val one = chars * em * size * s
        return ceil(one / width).coerceAtLeast(1f) * line * size * s
    }

    private fun texts(lang: Lang, s: Float, status: String? = null): PinTexts {
        val labels = lang.steps.map { it.length * .5f * 23f * s }
        val line = status ?: lang.hint
        return PinTexts(
            stepsWidth = 3 * 54f + labels.sum() + 56f,
            stepsMiniWidth = 3 * 42f + 28f + 12f + labels[2],
            eyebrow = 1.2f * 20f * s,
            title = { wrap(lang.title.length, .68f, 40f, 1.24f, s, it) },
            note = { wrap(lang.note.length, .5f, 26f, 1.2f, s, it) },
            line = { wrap(line.length, .5f, 22f, 1.2f, s, it) },
            status = status != null,
        )
    }

    private fun fit(shape: Shape, s: Float, lang: Lang = en, status: String? = null): PinFit {
        val area = contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        return pinStepFit(shape.width, area.height, texts(lang, s, status))
    }

    private val scales = listOf(1f, 1.2f, 1.3f)

    @Test
    fun standardShapesKeepToday() {
        for ((name, shape) in standard) for (s in scales) for (lang in listOf(en, cs, de)) {
            val f = fit(shape, s, lang)
            assertEquals("$name $s", PinLayout.TODAY, f.layout)
            assertEquals(PinKey.WIDTH, f.keyWidth)
            assertEquals(PinKey.HEIGHT, f.keyHeight)
        }
    }

    @Test
    fun squareTakesOneColumnWithFullHeightKeysAtEverySize() {
        for (s in scales) {
            val f = fit(square, s)
            assertEquals("1:1 $s", PinLayout.ONE_COLUMN, f.layout)
            assertEquals(127f, f.keyWidth)
            assertTrue("1:1 $s keys ${f.keyHeight}", f.keyHeight >= 80f)
        }
    }

    @Test
    fun thorTakesOneColumnAndTheTitleJoinsTheStepsFrom120() {
        val f100 = fit(thor, 1f)
        assertEquals(PinLayout.ONE_COLUMN, f100.layout)
        assertEquals(135f, f100.keyWidth)
        assertEquals(PinKey.HEIGHT, f100.keyHeight)
        assertFalse(f100.titleBesideSteps)
        val f120 = fit(thor, 1.2f)
        assertEquals(PinLayout.ONE_COLUMN, f120.layout)
        assertTrue(f120.titleBesideSteps)
        assertEquals(PinKey.HEIGHT, f120.keyHeight)
        val f130 = fit(thor, 1.3f)
        assertEquals(PinLayout.ONE_COLUMN, f130.layout)
        assertTrue(f130.titleBesideSteps)
        assertTrue("Thor 130 keys ${f130.keyHeight}", f130.keyHeight in 80f..88f)
    }

    @Test
    fun retroidMiniTakesOneColumnAt100AndScrollsAbove() {
        val f100 = fit(retroid, 1f)
        assertEquals(PinLayout.ONE_COLUMN, f100.layout)
        assertEquals(136f, f100.keyWidth)
        assertTrue(f100.titleBesideSteps)
        assertTrue("Retroid 100 keys ${f100.keyHeight}", f100.keyHeight in 64f..74f)
        for (s in listOf(1.2f, 1.3f)) {
            val f = fit(retroid, s)
            assertEquals(PinLayout.SCROLL, f.layout)
            assertEquals(PinKey.HEIGHT, f.keyHeight)
            assertFalse(f.stepsAtEnd)
        }
    }

    @Test
    fun pocketMicroScrollsWithThePadSizedToTheArea() {
        val f100 = fit(micro, 1f)
        assertEquals(PinLayout.SCROLL, f100.layout)
        assertEquals(81f, f100.keyHeight)
        assertEquals(120f, f100.keyWidth)
        assertTrue(f100.boxGrid)
        assertFalse(f100.stepsAtEnd)
        val f120 = fit(micro, 1.2f)
        assertEquals(73f, f120.keyHeight)
        assertEquals(108f, f120.keyWidth)
        assertTrue(f120.stepsAtEnd)
        val f130 = fit(micro, 1.3f)
        assertEquals(69f, f130.keyHeight)
        assertEquals(102f, f130.keyWidth)
        assertTrue(f130.stepsAtEnd)
    }

    @Test
    fun keysNeverGoUnder64AndTheChainHoldsInCzechAndGerman() {
        for (shape in listOf(square, thor, micro, retroid)) for (s in scales) for (lang in listOf(en, cs, de)) {
            val f = fit(shape, s, lang)
            assertTrue(f.keyHeight >= PinStepSize.KEY_MIN)
            assertTrue(f.layout != PinLayout.TODAY)
        }
        for (lang in listOf(cs, de)) {
            assertEquals(PinLayout.ONE_COLUMN, fit(thor, 1.2f, lang).layout)
            assertEquals(PinLayout.ONE_COLUMN, fit(square, 1.2f, lang).layout)
            assertEquals(PinLayout.SCROLL, fit(micro, 1.2f, lang).layout)
        }
    }

    @Test
    fun pairingAndAnErrorLineStillFit() {
        val pairing = fit(thor, 1.2f, cs, status = "Párování…")
        assertEquals(PinLayout.ONE_COLUMN, pairing.layout)
        assertTrue(pairing.keyHeight >= PinStepSize.KEY_MIN)
        val error = fit(micro, 1.3f, de, status = "Die Konsole hat nicht geantwortet.")
        assertEquals(PinLayout.SCROLL, error.layout)
        assertTrue(error.stepsAtEnd)
    }
}
