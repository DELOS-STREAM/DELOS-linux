package com.limelight.shell.ui

/**
 * A panel as the window sees it (pixels and the density Android reports, dpi), for the layout fit tests: its stage at an interface size,
 * planned by the dp rule (no physical size), as [StagePlanner] does on a panel of unknown size.
 */
internal data class TestPanel(val name: String, val widthPx: Float, val heightPx: Float, val dpi: Float) {
    fun plan(size: Float = 1f): StagePlan {
        val density = dpi / 160f
        return StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(size = size))
    }

    fun metrics(size: Float = 1f, safe: StageInsets = StageInsets.None): StageMetrics {
        return plan(size).metrics(safe)
    }

    override fun toString() = name
}

/** The shapes the fit tests check (docs/HANDHELD_DEVICES.md); stages at the Automatic size in the comments. */
internal object TestPanels {
    /** Settings → Appearance → Interface size: the smallest, Automatic and the largest. A larger interface is a smaller stage. */
    val SIZES = listOf(.8f, 1f, 1.2f)

    /** 1920 × 1080. */
    val ODIN = TestPanel("16:9", 1920f, 1080f, 369f)

    /** 1920 × 1200. */
    val SIXTEEN_TEN = TestPanel("16:10", 1920f, 1200f, 320f)

    /** 2400 × 1080. */
    val TWENTY_NINE = TestPanel("20:9", 2400f, 1080f, 369f)

    /** 1452 × 1089. */
    val FOUR_THREE = TestPanel("4:3", 1440f, 1080f, 369f)

    /** 1634 × 1089 (a 3:2 tablet at 492 dpi); not in [ALL]. */
    val THREE_TWO = TestPanel("3:2", 2160f, 1440f, 492f)

    /** The full-size shapes that never scroll a screen at the Automatic size (16:9, 3:2, 16:10, 20:9). */
    val NEVER_SCROLL = listOf(ODIN, THREE_TWO, SIXTEEN_TEN, TWENTY_NINE)

    /** 1080 × 1080 (the smallest stage's width). */
    val SQUARE = TestPanel("1:1", 720f, 720f, 255f)

    /** 1099 × 957. */
    val THOR = TestPanel("Thor bottom", 1240f, 1080f, 420f)

    /** 1108 × 831. */
    val RETROID_MINI = TestPanel("Retroid Mini", 1280f, 960f, 430f)

    /** 1082 × 722. */
    val MICRO = TestPanel("Pocket Micro", 960f, 640f, 330f)

    /** A TV's stage at the interface size [size]: 960 × 540 dp at every resolution, 2807 × 1579 stage px. */
    fun tv(size: Float = 1f): StageMetrics = StagePlanner.plan(960f, 540f, StageSizing(size = size, tv = true)).metrics()

    val STANDARD = listOf(ODIN, SIXTEEN_TEN, TWENTY_NINE, FOUR_THREE)
    val SMALL = listOf(SQUARE, THOR, RETROID_MINI, MICRO)
    val ALL = STANDARD + SMALL

    /** A phone in a grip, 2400 × 1080 at 400 dpi: 1920 × 864. */
    val PHONE = TestPanel("phone", 2400f, 1080f, 400f)

    /**
     * The tablet stages of the prototype (`build/tablet-proto`): the 11 in iPad Pro at 120 % and at 145 % of the Odin's size, stage px.
     * Each screen takes its tablet variant there.
     */
    val TABLETS = listOf(2405f to 1680f, 1990f to 1390f)

    /**
     * Where no screen takes its tablet variant (RoomShare.tablet), with the interface sizes: the Odin at Automatic and larger (at 80 % its
     * 2400 × 1350 stage has a tablet's room), 16:10 at 1920 × 1200 and 20:9 likewise, a phone, Thor's lower screen, 1:1 and the Pocket Micro at every size.
     */
    val notTablet = listOf(ODIN to listOf(1f, 1.2f), SIXTEEN_TEN to listOf(1f, 1.2f), TWENTY_NINE to listOf(1f, 1.2f), PHONE to SIZES, THOR to SIZES,
        SQUARE to SIZES, MICRO to SIZES)
}
