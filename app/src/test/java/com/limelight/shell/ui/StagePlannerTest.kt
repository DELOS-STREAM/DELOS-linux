package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.min

class StagePlannerTest {
    /** A panel as the window sees it: pixels and the density (dpi) Android reports for it. */
    private class Panel(val name: String, val widthPx: Int, val heightPx: Int, val dpi: Int) {
        val density get() = dpi / 160f
        val plan get() = StagePlanner.plan(widthPx / density, heightPx / density)
    }

    // dpi: the reference's reported 369; the others are the computed ppi (diagonal and resolution from docs/HANDHELD_DEVICES.md) rounded to 10
    private val odin = Panel("Odin 2 Portal", 1920, 1080, 369)
    private val thorTop = Panel("Thor top 6.0 in", 1920, 1080, 370)
    private val thorBottom = Panel("Thor bottom 3.92 in", 1240, 1080, 420)
    private val ddsTop = Panel("RG DDS top 4.7 in", 1200, 720, 300)
    private val ddsBottom = Panel("RG DDS bottom 4 in", 960, 720, 300)

    // Shapes of no particular device, at the Odin's density
    private val tenEighteen = Panel("16:10", 1920, 1200, 369)
    private val threeTwo = Panel("3:2", 1620, 1080, 369)
    private val fourThree = Panel("4:3", 1440, 1080, 369)
    private val square = Panel("1:1", 720, 720, 369)
    private val twentyNine = Panel("20:9", 2400, 1080, 369)
    private val twentyOneNine = Panel("21:9", 2520, 1080, 369)
    private val splitHalf = Panel("split-screen half of the Odin", 960, 1080, 369)

    private val all = listOf(odin, thorTop, thorBottom, ddsTop, ddsBottom, tenEighteen, threeTwo, fourThree, square, twentyNine, twentyOneNine, splitHalf)

    private fun check(panel: Panel, shape: StageShape, stageWidth: Float, stageHeight: Float) {
        val plan = panel.plan
        assertEquals("${panel.name} shape", shape, plan.shape)
        assertEquals("${panel.name} stage width", stageWidth, plan.stageWidth, 1f)
        assertEquals("${panel.name} stage height", stageHeight, plan.stageHeight, 1f)
    }

    @Test
    fun theReferenceDeviceKeepsTodaysScaleExactly() {
        val w = odin.widthPx / odin.density
        val h = odin.heightPx / odin.density
        val plan = odin.plan
        assertEquals(min(w / 1920f, h / 1080f), plan.dpPerPx, 0f)
        assertEquals(1920f, plan.stageWidth, 0f)
        assertEquals(1080f, plan.stageHeight, 0f)
        assertEquals(StageShape.STANDARD, plan.shape)
        // 832.5 / 1920 = 0.4336: the floor sits just below it
        assertEquals(0.4336f, plan.dpPerPx, 0.0001f)
        assertTrue(StagePlanner.MIN_DP_PER_PX < plan.dpPerPx)
    }

    @Test
    fun everySixteenByNineWindowAtLeastAsLargeAsTheFloorRequiresIsIdentical() {
        // 826 dp wide is just above where 16:9 meets the floor (1920 * 0.43 = 825.6)
        for (width in listOf(826f, 832.5f, 900f, 960f, 1024f, 1280f, 1920f, 2560f)) {
            val height = width * 9f / 16f
            val plan = StagePlanner.plan(width, height)
            assertEquals("$width dp", min(width / 1920f, height / 1080f), plan.dpPerPx, 0f)
            assertEquals(1920f, plan.stageWidth, 0f)
            assertEquals(1080f, plan.stageHeight, 0f)
            assertEquals(StageShape.STANDARD, plan.shape)
        }
        check(thorTop, StageShape.STANDARD, 1920f, 1080f)
        assertEquals(min(1920f / thorTop.density / 1920f, 1080f / thorTop.density / 1080f), thorTop.plan.dpPerPx, 0f)
    }

    @Test
    fun aSixteenByNineWindowBelowTheFloorShrinksTheStageAndStaysStandardWhileItHoldsEnoughStagePixels() {
        val plan = StagePlanner.plan(800f, 450f)
        assertEquals(StagePlanner.MIN_DP_PER_PX, plan.dpPerPx, 0f)
        assertEquals(800f / 0.43f, plan.stageWidth, 0.01f)
        assertEquals(450f / 0.43f, plan.stageHeight, 0.01f)
        assertEquals(StageShape.STANDARD, plan.shape)
    }

    @Test
    fun theFloorNeverLetsTheScaleGoBelowItAndNeverRaisesAWindowThatHasMore() {
        for (panel in all) {
            val fit = min(panel.widthPx / panel.density / 1920f, panel.heightPx / panel.density / 1080f)
            val plan = panel.plan
            // The floor gives way only to the smallest stage (MIN_STAGE_WIDTH × MIN_STAGE_HEIGHT)
            val smallest = minOf(panel.widthPx / panel.density / StagePlanner.MIN_STAGE_WIDTH, panel.heightPx / panel.density / StagePlanner.MIN_STAGE_HEIGHT)
            assertTrue("${panel.name} floor", plan.dpPerPx >= minOf(StagePlanner.MIN_DP_PER_PX, smallest) - 1e-6f)
            assertTrue("${panel.name} smallest stage", plan.stageWidth >= StagePlanner.MIN_STAGE_WIDTH - .01f && plan.stageHeight >= StagePlanner.MIN_STAGE_HEIGHT - .01f)
            if (fit >= StagePlanner.MIN_DP_PER_PX) assertEquals("${panel.name} untouched", fit, plan.dpPerPx, 0f)
            // The stage always covers exactly the window
            assertEquals("${panel.name} width", panel.widthPx / panel.density, plan.stageWidth * plan.dpPerPx, 0.1f)
            assertEquals("${panel.name} height", panel.heightPx / panel.density, plan.stageHeight * plan.dpPerPx, 0.1f)
        }
    }

    @Test
    fun deviceTable() {
        check(odin, StageShape.STANDARD, 1920f, 1080f)
        check(thorTop, StageShape.STANDARD, 1920f, 1080f)
        // 1240 x 1080 at 420 dpi is 472 x 411 dp: well below the floor
        check(thorBottom, StageShape.COMPACT, 1099f, 957f)
        // 1200 x 720 at 300 dpi is 640 x 384 dp: 1488 x 893 stage px, just under 1500 wide
        check(ddsTop, StageShape.COMPACT, 1488f, 893f)
        check(ddsBottom, StageShape.COMPACT, 1191f, 893f)
        check(tenEighteen, StageShape.TALL, 1920f, 1200f)
        // 1620 px wide is 702 dp: the floor shrinks the stage to 1634 x 1089
        check(threeTwo, StageShape.TALL, 1634f, 1089f)
        check(fourThree, StageShape.COMPACT, 1452f, 1089f)
        // 720 × 720 at 369 dpi is 312 dp: the floor would leave 726 × 726, under the smallest stage (1080 wide), so the text gets smaller instead
        check(square, StageShape.COMPACT, 1080f, 1080f)
        check(twentyNine, StageShape.WIDE, 2400f, 1080f)
        check(twentyOneNine, StageShape.WIDE, 2520f, 1080f)
        // 960 × 1080 at 369 dpi is 416 dp wide: the floor would leave 968 across, under the smallest stage's 1080
        check(splitHalf, StageShape.COMPACT, 1080f, 1215f)
    }

    @Test
    fun shapesAreClassedByAspectOnceTheStageIsWideEnough() {
        // Tablet-sized windows (no floor): 4:3 down to 16:9 is Tall, 16:9 Standard, wider Wide
        val fourThreeTablet = StagePlanner.plan(1024f, 768f)
        assertEquals(1920f, fourThreeTablet.stageWidth, 0f)
        assertEquals(1440f, fourThreeTablet.stageHeight, 0.01f)
        assertEquals(StageShape.TALL, fourThreeTablet.shape)
        assertEquals(StageShape.TALL, StagePlanner.plan(1000f, 625f).shape) // 16:10
        assertEquals(StageShape.TALL, StagePlanner.plan(1000f, 600f).shape) // 5:3
        assertEquals(StageShape.COMPACT, StagePlanner.plan(1000f, 1000f).shape) // 1:1 holds 1920 x 1920 but is squarish
        assertEquals(StageShape.COMPACT, StagePlanner.plan(1000f, 800f).shape) // 5:4, narrower than 4:3
        assertEquals(StageShape.WIDE, StagePlanner.plan(1100f, 470f).shape)
    }

    @Test
    fun theClassBoundaries() {
        assertEquals(StageShape.STANDARD, StagePlanner.classify(1920f, 1080f))
        // 1920 x 1056 (a window with a bar) and 1.83:1 are still the prototype
        assertEquals(StageShape.STANDARD, StagePlanner.classify(1920f, 1056f))
        assertEquals(StageShape.STANDARD, StagePlanner.classify(1976f, 1080f))
        assertEquals(StageShape.WIDE, StagePlanner.classify(2100f, 1080f))
        assertEquals(StageShape.TALL, StagePlanner.classify(1920f, 1200f))
        assertEquals(StageShape.TALL, StagePlanner.classify(1920f, 1440f))
        assertEquals(StageShape.COMPACT, StagePlanner.classify(1920f, 1600f))
        assertEquals(StageShape.COMPACT, StagePlanner.classify(1499f, 1080f))
        // Too low for the standard header and tabs: a phone in landscape (owner, 2026-12-18)
        assertEquals(StageShape.COMPACT, StagePlanner.classify(1706f, 959f))
        assertEquals(StageShape.STANDARD, StagePlanner.classify(1707f, 960f))
        assertEquals(StageShape.COMPACT, StagePlanner.classify(2128f, 956f))
    }

    @Test
    fun anUnmeasuredWindowGetsTheStageAsItIs() {
        val plan = StagePlanner.plan(0f, 0f)
        assertEquals(1f, plan.dpPerPx, 0f)
        assertEquals(StageShape.STANDARD, plan.shape)
    }

    @Test
    fun cutoutInsetsConvertToStagePixelsAndStayZeroWithoutACutout() {
        assertEquals(0f, StagePlanner.insetToStage(0, 2.3f, 0.43f), 0f)
        assertEquals(0f, StagePlanner.insetToStage(-4, 2.3f, 0.43f), 0f)
        // 100 px at 2 px per dp is 50 dp; one stage pixel is 0.5 dp
        assertEquals(100f, StagePlanner.insetToStage(100, 2f, 0.5f), 0f)
        // The Odin: 90 px at 369 dpi, one stage pixel 0.4336 dp
        assertEquals(90f / (369f / 160f) / 0.4336f, StagePlanner.insetToStage(90, 369f / 160f, 0.4336f), 0.001f)
    }

    /** A panel of known physical size: its pixels, its real dots per inch and the density Android reports. */
    private fun physical(widthPx: Int, heightPx: Int, xdpi: Float, ydpi: Float, dpi: Float, size: Float = 1f): Pair<StagePlan, Float> {
        val density = dpi / 160f
        val mmPerDp = assertNotNullAndGet(PanelSize.fromDpi(widthPx, heightPx, xdpi, ydpi, density))
        return StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(mmPerDp, size)) to mmPerDp
    }

    private fun assertNotNullAndGet(value: Float?): Float {
        assertNotNull(value)
        return value!!
    }

    /** A stage pixel's physical size against the Odin's. */
    private fun physicalShare(plan: StagePlan, mmPerDp: Float) = plan.dpPerPx * mmPerDp / StagePlanner.REFERENCE_MM_PER_PX

    @Test
    fun theOdinKeepsItsStageExactlyWithItsRealPanelSize() {
        // The real Odin 2 Portal: 369 dpi reported, xdpi 318.976 and ydpi 320.842 (their average makes its dp a hair larger)
        val (plan, _) = physical(1920, 1080, 318.976f, 320.842f, 369f)
        assertEquals(1920f, plan.stageWidth, 0f)
        assertEquals(1080f, plan.stageHeight, 0f)
        assertEquals(StageShape.STANDARD, plan.shape)
    }

    @Test
    fun aSmallHandheldGetsTheOdinsTextSizeDownToTheSmallestStage() {
        // A 3.5 in 960 × 640 panel at 330 ppi that reports 330 dpi: the Odin's stage pixel would leave a stage of about 928 × 619, under
        // the compact layouts' room, so the stage stops at its least height and the text is smaller there (86 % of the Odin's)
        val (plan, mmPerDp) = physical(960, 640, 330f, 330f, 330f)
        assertEquals(StagePlanner.MIN_STAGE_HEIGHT, plan.stageHeight, .01f)
        assertTrue("width ${plan.stageWidth}", plan.stageWidth >= StagePlanner.MIN_STAGE_WIDTH)
        assertEquals(1080f, plan.stageWidth, .5f)
        assertEquals(.86f, physicalShare(plan, mmPerDp), .01f)
        assertEquals(StageShape.COMPACT, plan.shape)
    }

    @Test
    fun aHandheldWithRoomGetsTheOdinsTextSize() {
        // A 6 in 1920 × 1080 panel (367 ppi) that reports 480 dpi: by dp alone its 640 × 360 dp make the 1920 × 1080 stage with text
        // smaller than the Odin's; physically the text is the Odin's size and the stage holds fewer stage pixels
        val xdpi = hypot(1920f, 1080f) / 6f
        val (plan, mmPerDp) = physical(1920, 1080, xdpi, xdpi, 480f)
        assertEquals(StagePlanner.PHYSICAL_TOLERANCE, physicalShare(plan, mmPerDp), .001f)
        assertTrue("width ${plan.stageWidth}", plan.stageWidth < StagePlanner.STAGE_WIDTH)
        assertTrue(plan.stageWidth >= StagePlanner.MIN_STAGE_WIDTH && plan.stageHeight >= StagePlanner.MIN_STAGE_HEIGHT)
    }

    @Test
    fun aTabletsTextGrowsAtMostToTheTabletCap() {
        // An 11 in 2560 × 1600 tablet that reports 320 dpi: the window fits 1920 × 1080 with room to spare; the stage pixel stops at
        // MAX_PHYSICAL_TABLET of the Odin's (a tablet is held further away) and the stage holds more stage pixels: 2052 × 1283
        val xdpi = hypot(2560f, 1600f) / 11f
        val (plan, mmPerDp) = physical(2560, 1600, xdpi, xdpi, 320f)
        assertEquals(StagePlanner.MAX_PHYSICAL_TABLET, physicalShare(plan, mmPerDp), .001f)
        assertEquals(2052f, plan.stageWidth, 1f)
        assertEquals(2560f / 1600f, plan.stageWidth / plan.stageHeight, .001f)
        // The 11 in iPad Pro (2388 × 1668 at 264 ppi): the prototype's 1990 × 1390
        val (ipad, _) = physical(2388, 1668, 264f, 264f, 320f)
        assertEquals(1990f, ipad.stageWidth, 2f)
        assertEquals(1390f, ipad.stageHeight, 2f)
    }

    @Test
    fun aHandheldKeepsItsCapAndTheTabletCapRampsInWithoutAJump() {
        assertEquals(StagePlanner.MAX_PHYSICAL, StagePlanner.maxPhysical(6.9f), 0f)
        assertEquals(StagePlanner.MAX_PHYSICAL, StagePlanner.maxPhysical(StagePlanner.TABLET_RAMP_FROM), 0f)
        assertEquals((StagePlanner.MAX_PHYSICAL + StagePlanner.MAX_PHYSICAL_TABLET) / 2f, StagePlanner.maxPhysical(8.5f), 1e-5f)
        assertEquals(StagePlanner.MAX_PHYSICAL_TABLET, StagePlanner.maxPhysical(StagePlanner.TABLET_INCHES), 0f)
        assertEquals(StagePlanner.MAX_PHYSICAL_TABLET, StagePlanner.maxPhysical(13f), 0f)
        // Rising and continuous: a tenth of an inch never moves the cap by more than a tenth of the step
        var inches = 7f
        while (inches < 10f) {
            val step = StagePlanner.maxPhysical(inches + .1f) - StagePlanner.maxPhysical(inches)
            assertTrue("$inches in", step >= 0f && step <= (StagePlanner.MAX_PHYSICAL_TABLET - StagePlanner.MAX_PHYSICAL) / 10f + 1e-5f)
            inches += .1f
        }
        // The cap follows the panel's diagonal: the same window in dp on a smaller panel keeps the handheld's
        assertEquals(StagePlanner.automatic(10f, .1f, 13f) / StagePlanner.MAX_PHYSICAL_TABLET,
            StagePlanner.automatic(10f, .1f, 6f) / StagePlanner.MAX_PHYSICAL, 1e-5f)
    }

    @Test
    fun aTvOrAnUnknownPanelKeepsTheDpRule() {
        // A 55 in TV is no handheld: no physical size, the stage of dp alone
        assertNull(PanelSize.fromDpi(3840, 2160, 80f, 80f, 2f))
        for (panel in all) {
            val w = panel.widthPx / panel.density
            val h = panel.heightPx / panel.density
            assertEquals(panel.name, StagePlanner.plan(w, h), StagePlanner.plan(w, h, StageSizing(mmPerDp = null)))
        }
    }

    @Test
    fun theInterfaceSizeScalesTheStagePixel() {
        // The dp rule on a large window, and the Odin with its physical size: 80 % and 120 % scale dp per stage pixel by as much
        val auto = StagePlanner.plan(1280f, 720f)
        for (size in listOf(.8f, 1.2f)) {
            val plan = StagePlanner.plan(1280f, 720f, StageSizing(size = size))
            assertEquals("dp at $size", auto.dpPerPx * size, plan.dpPerPx, 1e-5f)
            assertEquals("dp at $size", 1920f / size, plan.stageWidth, .05f)
        }
        val (odin, _) = physical(1920, 1080, 318.976f, 320.842f, 369f)
        for (size in listOf(.8f, 1.2f)) {
            val (plan, _) = physical(1920, 1080, 318.976f, 320.842f, 369f, size)
            assertEquals("Odin at $size", odin.dpPerPx * size, plan.dpPerPx, 1e-5f)
        }
        // A larger interface is a smaller stage: the Odin at 120 % is 1600 × 900, a compact stage
        val large = TestPanels.ODIN.plan(1.2f)
        assertEquals(1600f, large.stageWidth, .5f)
        assertEquals(900f, large.stageHeight, .5f)
        assertEquals(StageShape.COMPACT, large.shape)
        // Never under the smallest stage: the Pocket Micro at 120 % keeps its 720 stage pixels down
        assertEquals(StagePlanner.MIN_STAGE_HEIGHT, TestPanels.MICRO.plan(1.2f).stageHeight, .01f)
    }

    /** Text is never under 11 points of 1/160 inch on a device in the hands, whatever density its vendor reports (docs/DESIGN_SYSTEM.md, L18). */
    @Test
    fun theSmallestTextIsElevenPointsOnThePanel() {
        fun mm(plan: StagePlan, mmPerDp: Float, text: Float) = plan.metrics().textPx(text) * plan.dpPerPx * mmPerDp
        val points = 11f * 25.4f / 160f
        val (odin, odinMm) = physical(1920, 1080, 318.976f, 320.842f, 369f)
        assertEquals(points, mm(odin, odinMm, 14f), .001f)
        assertEquals(21.9f, odin.metrics().textPx(14f), .1f)
        // What was large enough keeps its size
        for (text in listOf(22f, 24f, 28f, 52f)) assertEquals(text, odin.metrics().textPx(text), 0f)
        // A 6.7 in phone at two densities a vendor may report: the same size on the glass
        for (dpi in listOf(400f, 480f)) {
            val (phone, phoneMm) = physical(2400, 1080, 393f, 393f, dpi)
            assertEquals("$dpi", points, mm(phone, phoneMm, 14f), .001f)
        }
        // A tablet is held further away: its smallest text grows as its interface does, to 11 of an iPad's points (132 to the inch)
        val (tablet, tabletMm) = physical(2388, 1668, 264f, 264f, 320f)
        assertEquals(11f * 25.4f / 132f, mm(tablet, tabletMm, 14f), .02f)
    }

    @Test
    fun theSmallestTextNeverOutgrowsTheRowsItBelongsTo() {
        // A 3.5 in panel and the smallest interface size have smaller stage pixels: the text stops at 26 of them
        val (micro, _) = physical(960, 640, 330f, 330f, 330f)
        val (small, _) = physical(1920, 1080, 318.976f, 320.842f, 369f, size = .8f)
        for (plan in listOf(micro, small)) assertTrue(plan.metrics().textPx(0f) in 24f..StagePlanner.MAX_MIN_TEXT)
        // A panel of unknown size: 11 dp
        assertEquals(11f, StagePlanner.plan(1920f, 1080f).minTextDp, 0f)
    }
}
