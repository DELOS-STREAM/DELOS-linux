package com.limelight.shell

import com.limelight.shell.screens.CoverGeometry
import com.limelight.shell.screens.GameSettingsLayout
import com.limelight.shell.screens.HomeStandard
import com.limelight.shell.screens.SettingsFit
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.SideMenuStyle
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageSizing
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.zoomed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A TV has exactly Apple TV's stage (owner, 2026-12-24): the numbers are those DELOS for Apple's own layout code gives for a 1920 × 1080
 * point Apple TV (`StageSizing.tvFitShare`, `Stage.tvTitleSafeArea`, `Stage.tvMinimumText`), stage px.
 */
class TvStageTest {
    private val tv = TestPanels.tv()

    private fun at(expected: Float, actual: Float, what: String) = assertEquals(what, expected, actual, .02f)

    @Test fun theStageItsFrameAndItsSmallestText() {
        at(2807.02f, tv.stageWidth, "width")
        at(1578.95f, tv.stageHeight, "height")
        assertEquals(tv.frame, tv.safe)
        at(131.58f, tv.safe.left, "left"); at(131.58f, tv.safe.right, "right")
        at(87.72f, tv.safe.top, "top"); at(87.72f, tv.safe.bottom, "bottom")
        at(24f, tv.textPx(14f), "a caption"); at(26f, tv.textPx(26f), "a larger text")
    }

    @Test fun theFrameAndTheTextKeepTheirSizeOnTheScreenAtEveryInterfaceSize() {
        for (size in TestPanels.SIZES) {
            val s = TestPanels.tv(size)
            assertEquals("$size", 45f, s.frame.left * s.dpPerPx, .001f)
            assertEquals("$size", 30f, s.frame.top * s.dpPerPx, .001f)
            assertEquals("$size", 24f * .684f * .5f, s.textPx(0f) * s.dpPerPx, .001f)
        }
    }

    /** A TV that reports another density has the same stage: the frame and the text are shares of the window. */
    @Test fun anotherDensityGivesTheSameStage() {
        val s = StagePlanner.plan(1280f, 720f, StageSizing(tv = true)).metrics()
        at(tv.stageWidth, s.stageWidth, "width"); at(tv.frame.left, s.frame.left, "left"); at(tv.frame.top, s.frame.top, "top"); at(24f, s.textPx(0f), "text")
    }

    @Test fun theBarsAndTheContentBetweenThem() {
        at(207.32f, ScreenInsets.header(ScreenHeader.STATUS_BAR, tv.safe.top), "status bar")
        at(1385.43f, tv.stageHeight - ScreenInsets.footer(ScreenFooter.HINT_BAR, tv.safe.bottom), "hint bar")
        val area = tv.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        at(259.82f, area.top, "area top")
        at(1350.13f, tv.stageHeight - area.bottom, "area bottom")
        // The zoomed bars stand inside the same frame
        val bar = tv.zoomed(1.15f)
        at(131.58f, bar.safe.left * 1.15f, "bar left"); at(131.58f, bar.frame.left * 1.15f, "bar frame")
    }

    private val home get() = HomeStandard.tablet(tv.stageWidth - tv.frame.left - tv.frame.right, tv.stageHeight, tv.safe.top, tv.safe.bottom, tv.textPx(0f))!!

    @Test fun home() {
        val t = home
        val start = HomeStandard.SIDE + tv.frame.left
        val covers = CoverGeometry(t.coverScale, start)
        at(1f, t.coverScale, "cover scale")
        at(281.58f, start, "left edge")
        at(259.82f, t.bandTop, "band top"); at(550.46f, t.band, "band")
        at(200f, t.titleBox, "title box")
        assertEquals(3, t.lines)
        at(1359.86f, t.column, "left column"); at(788f, t.details, "right column")
        at(1737.44f, tv.stageWidth - tv.frame.right - HomeStandard.SIDE - t.details, "right column's left edge")
        at(235.49f, covers.endPadding, "the row's end")
        at(877.20f, HomeStandard.rowTop(tv.stageHeight, tv.safe.bottom, t.coverScale) + HomeStandard.ROW_PAD, "covers' top")
    }

    @Test fun theSettingsFamily() {
        at(281.58f, SettingsLayout.margin(tv), "left edge")
        at(271.50f, SettingsLayout.top(tv), "header"); at(377.50f, SettingsLayout.listTop(tv), "list")
        at(1350.13f, tv.stageHeight - SettingsLayout.bottom(tv), "list's end")
        assertEquals(1003f, SettingsFit.widePanel(tv), 0f)
        val a = GameSettingsLayout.arrangement(tv, hideDescription = false)
        at(263.58f, a.listX, "app list"); at(1220.86f, a.listWidth, "app list's width")
        at(78.70f, GameSettingsLayout.headHeight(tv), "app header"); at(364.20f, GameSettingsLayout.listTop(tv), "app list's top")
    }

    @Test fun theSideMenuFloatsInsideTheFrame() {
        val box = SideMenuStyle.of(tv = true, tv).frame(tv, need = 0f)
        at(179.58f, box.left, "left"); at(179.58f, box.top, "top"); at(179.58f, tv.stageHeight - box.bottom, "bottom")
    }

    @Test fun theStreamMenu() {
        val g = DockGeometry.forStage(tv)
        at(6.12f, g.lift, "lift")
        at(1120.83f, tv.stageHeight - g.dockHeight, "tiles")
        at(911.43f, dockHeadTop(tv.stageHeight, g), "head")
        at(251.58f, g.popoverMinLeft, "card's left limit"); at(tv.stageWidth - 251.58f, g.popoverMaxRight, "card's right limit")
        // The tiles stand in the middle of the screen, the caption 16 px above the frame
        at(tv.stageWidth / 2f, g.tilesLeft + g.tilesWidth / 2f, "middle")
        at(tv.stageHeight - tv.frame.bottom - 16f, tv.stageHeight - g.dockHeight + captionTop(g) + captionHeight(), "caption")
    }

    /** L1 on a TV: nothing of a screen's content lies in the status bar's or the hint bar's area, nor outside the frame at the sides. */
    @Test fun noContentEntersTheBarsOrTheFrame() {
        for (size in TestPanels.SIZES) {
            val s = TestPanels.tv(size)
            val header = ScreenInsets.header(ScreenHeader.STATUS_BAR, s.safe.top)
            val footer = s.stageHeight - ScreenInsets.footer(ScreenFooter.HINT_BAR, s.safe.bottom)
            val room = s.stageWidth - s.frame.left - s.frame.right
            val home = HomeStandard.layout(s.safe.top, s.stageHeight, s.safe.bottom, room, s.textPx(0f))
            val scale = home.tablet?.coverScale ?: 1f
            assertTrue("$size: Home's title", home.titleTop >= header)
            val ringEnd = 2f * (HomeStandard.rowTop(s.stageHeight, s.safe.bottom, scale) + HomeStandard.ROW_PAD) + CoverGeometry(scale, 0f).height -
                HomeStandard.ringTop(s.stageHeight, s.safe.bottom, scale)
            assertTrue("$size: the focused cover's ring", ringEnd <= footer)
            home.tablet?.let { assertTrue("$size: Home's columns", it.column + it.details + 2f * HomeStandard.SIDE <= room + .01f) }
            assertTrue("$size: Settings", SettingsLayout.top(s) >= header && s.stageHeight - SettingsLayout.bottom(s) <= footer)
            val a = GameSettingsLayout.arrangement(s, hideDescription = false)
            assertTrue("$size: app settings", GameSettingsLayout.headTop(s) >= header && a.listX >= s.frame.left)
        }
    }

    @Test fun everyOtherDeviceHasNoFrameAndNoSmallestText() {
        for (panel in TestPanels.ALL + TestPanels.PHONE + TestPanels.THREE_TWO) for (size in TestPanels.SIZES) {
            val cutout = StageInsets(left = 40f, top = 12f)
            val plan = panel.plan(size)
            assertEquals("$panel", StageMetrics(plan.dpPerPx, plan.stageWidth, plan.stageHeight, plan.shape, cutout), plan.metrics(cutout))
            assertEquals("$panel", 14f, plan.metrics().textPx(14f), 0f)
        }
        // A cutout deeper than a TV's frame wins on its edge
        val wide = StagePlanner.plan(960f, 540f, StageSizing(tv = true)).metrics(StageInsets(left = 200f))
        assertEquals(200f, wide.safe.left, 0f)
        at(131.58f, wide.safe.right, "right"); at(131.58f, wide.frame.left, "frame")
    }
}
