// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.screens.HomeCompact
import com.limelight.shell.screens.HomeCompactLayout
import com.limelight.shell.screens.HomeStandard
import com.limelight.shell.ui.*

/** Use Android's standard shelf on TV/desktop and its compact solver on handhelds. */
internal fun libraryLayout(stage: StageMetrics): HomeCompactLayout {
    if (stage.compact) return HomeCompact.layout(stage.stageWidth, stage.stageHeight, 1f, stage.safe.top, stage.safe.bottom)
    val info = HomeStandard.layout(1f, stage.safe.top)
    return HomeCompactLayout(1f, info.titleTop, info.titleBox, HomeStandard.infoTop(1f),
        info.infoHeight, false, HomeStandard.rowTop(1f) + HomeStandard.ROW_PAD,
        HomeCompact.COVER_HEIGHT, HomeCompact.ringReach(HomeCompact.COVER_HEIGHT),
        stage.safe.top + Compact.STATUS_BAR, stage.stageHeight - Compact.HINT_BAR - stage.safe.bottom)
}
