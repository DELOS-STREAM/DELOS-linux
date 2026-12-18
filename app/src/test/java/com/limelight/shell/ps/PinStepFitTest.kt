package com.limelight.shell.ps

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageSizing
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The PIN step's compact layouts (audit P1 #20, prototype variant B with fallback C, build/audit-protos/ps-pin): today on the standard
 * shapes, one column on 1:1, Thor and the Retroid Mini, the scrolling text beside the pad on the Pocket Micro; every interface size keeps
 * the keys whole. Texts wrap as Figtree (≈ .5 em a character, line 1.2) and Unbounded (≈ .68 em, line 1.24) do.
 */
class PinStepFitTest {
    private class Lang(val title: String, val note: String, val eyebrow: String, val hint: String, val steps: List<String>)

    private val en = Lang("Enter the PIN from your PS5", "On the PS5: Settings › System › Remote Play › Pair Device. Enter the 8 digits shown on the TV.",
        "PS5 · ACCOUNT LINKED", "Use the D-pad and A, or type the digits. The eighth digit pairs.", listOf("Find console", "Sign in", "Enter PIN"))
    private val cs = Lang("Zadej PIN ze své PS5", "Na PS5: Nastavení › Systém › Remote Play › Spárovat zařízení. Zadej 8 číslic z televize.",
        "PS5 · ÚČET PROPOJEN", "Ovládej D-padem a A, nebo čísla napiš. Osmou číslicí se spáruje.", listOf("Najít konzoli", "Přihlásit se", "Zadat PIN"))
    private val de = Lang("Gib die PIN deiner PS5 ein", "Auf der PS5: Einstellungen › System › Remote Play › Gerät koppeln. Gib die 8 Ziffern vom Fernseher ein.",
        "PS5 · KONTO VERKNÜPFT", "Steuerkreuz und A oder die Ziffern tippen. Die achte Ziffer koppelt.", listOf("Konsole finden", "Anmelden", "PIN eingeben"))

    /** A panel: pixels and the density Android reports. [at] plans its stage at an interface size. */
    private class Panel(val widthPx: Float, val heightPx: Float, val dpi: Float) {
        fun at(size: Float): Shape {
            val density = dpi / 160f
            val plan = StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(size = size))
            return Shape(plan.stageHeight, plan.stageWidth - 2 * 72f)
        }
    }

    /** Stage px from StagePlanner; [width] the content width (the stage less the sides). */
    private class Shape(val height: Float, val width: Float)

    // At the Automatic size: 16:9 1920 x 1080, 16:10 1920 x 1200, 20:9 2400 x 1080, 4:3 1452 x 1089
    private val standard = mapOf(
        "16:9" to Panel(1920f, 1080f, 369f), "16:10" to Panel(1920f, 1200f, 320f), "20:9" to Panel(2400f, 1080f, 369f), "4:3" to Panel(1440f, 1080f, 369f),
    )

    // At the Automatic size: 1080 x 1080 (the smallest stage's width), 1099 x 957, 1082 x 722, 1108 x 831
    private val square = Panel(720f, 720f, 255f)
    private val thor = Panel(1240f, 1080f, 420f)
    private val micro = Panel(960f, 640f, 330f)
    private val retroid = Panel(1280f, 960f, 430f)

    private val sizes = listOf(.8f, 1f, 1.2f)

    private fun wrap(chars: Int, em: Float, size: Float, line: Float, width: Float): Float {
        val one = chars * em * size
        return ceil(one / width).coerceAtLeast(1f) * line * size
    }

    private fun texts(lang: Lang, status: String? = null): PinTexts {
        val labels = lang.steps.map { it.length * .5f * 23f }
        val line = status ?: lang.hint
        return PinTexts(
            stepsWidth = 3 * 54f + labels.sum() + 56f,
            stepsMiniWidth = 3 * 42f + 28f + 12f + labels[2],
            eyebrow = 1.2f * 20f,
            title = { wrap(lang.title.length, .68f, 40f, 1.24f, it) },
            note = { wrap(lang.note.length, .5f, 26f, 1.2f, it) },
            line = { wrap(line.length, .5f, 22f, 1.2f, it) },
            status = status != null,
        )
    }

    private fun fit(panel: Panel, size: Float = 1f, lang: Lang = en, status: String? = null): PinFit {
        val shape = panel.at(size)
        val area = contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        return pinStepFit(shape.width, area.height, texts(lang, status))
    }

    @Test
    fun standardShapesKeepToday() {
        // At the Automatic size and the smaller one; the largest makes their stages compact (the keys keep their least size there)
        for ((name, panel) in standard) for (size in listOf(.8f, 1f)) for (lang in listOf(en, cs, de)) {
            val f = fit(panel, size, lang)
            assertEquals("$name $size", PinLayout.TODAY, f.layout)
            assertEquals(PinKey.WIDTH, f.keyWidth)
            assertEquals(PinKey.HEIGHT, f.keyHeight)
        }
    }

    @Test
    fun squareTakesOneColumnWithFullHeightKeysAtEverySize() {
        for (size in sizes) {
            val f = fit(square, size)
            assertEquals("1:1 $size", PinLayout.ONE_COLUMN, f.layout)
            assertTrue("1:1 $size keys ${f.keyHeight}", f.keyHeight >= 80f)
        }
        // The 1:1 stage is held at the smallest stage's 1080 width, so its keys are wider than on the old 1051 stage
        assertEquals(132f, fit(square).keyWidth)
    }

    @Test
    fun thorTakesOneColumn() {
        // With the zoomed bars the keys give up 10 px of their height
        val f = fit(thor)
        assertEquals(PinLayout.ONE_COLUMN, f.layout)
        assertEquals(135f, f.keyWidth)
        assertEquals(82f, f.keyHeight)
        assertFalse(f.titleBesideSteps)
    }

    @Test
    fun retroidMiniScrollsWithThePadSizedToTheArea() {
        // With the zoomed bars one column no longer holds the keys over 64: the text scrolls beside the pad
        val f = fit(retroid)
        assertEquals(PinLayout.SCROLL, f.layout)
        assertTrue("Retroid keys ${f.keyHeight}", f.keyHeight >= PinStepSize.KEY_MIN)
    }

    @Test
    fun pocketMicroScrollsWithThePadSizedToTheArea() {
        val f = fit(micro)
        assertEquals(PinLayout.SCROLL, f.layout)
        assertEquals(75f, f.keyHeight)
        assertEquals(111f, f.keyWidth)
        assertTrue(f.boxGrid)
        assertFalse(f.stepsAtEnd)
    }

    @Test
    fun keysNeverGoUnder64AndTheChainHoldsInCzechAndGerman() {
        for (panel in listOf(square, thor, micro, retroid) + standard.values) for (size in sizes) for (lang in listOf(en, cs, de)) {
            val f = fit(panel, size, lang)
            assertTrue("${panel.widthPx} x ${panel.heightPx} at $size keys ${f.keyHeight}", f.keyHeight >= PinStepSize.KEY_MIN)
        }
        for (panel in listOf(square, thor, micro, retroid)) for (lang in listOf(en, cs, de)) assertTrue(fit(panel, lang = lang).layout != PinLayout.TODAY)
        for (lang in listOf(cs, de)) {
            assertEquals(PinLayout.ONE_COLUMN, fit(thor, lang = lang).layout)
            assertEquals(PinLayout.ONE_COLUMN, fit(square, lang = lang).layout)
            assertEquals(PinLayout.SCROLL, fit(micro, lang = lang).layout)
        }
    }

    @Test
    fun pairingAndAnErrorLineStillFit() {
        for (size in sizes) {
            val pairing = fit(thor, size, cs, status = "Párování…")
            assertTrue("thor at $size keys ${pairing.keyHeight}", pairing.keyHeight >= PinStepSize.KEY_MIN)
            val error = fit(micro, size, de, status = "Die Konsole hat nicht geantwortet.")
            assertTrue("micro at $size keys ${error.keyHeight}", error.keyHeight >= PinStepSize.KEY_MIN)
        }
        assertEquals(PinLayout.ONE_COLUMN, fit(thor, lang = cs, status = "Párování…").layout)
        assertEquals(PinLayout.SCROLL, fit(micro, lang = de, status = "Die Konsole hat nicht geantwortet.").layout)
    }
}
