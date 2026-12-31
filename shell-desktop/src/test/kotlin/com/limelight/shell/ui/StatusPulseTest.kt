package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Density
import com.limelight.shell.settings.Appearance
import kotlin.test.Test
import kotlin.test.assertEquals

/** The dot of a check that runs pulses while it is drawn; nothing is composed for it (docs/gui/PERFORMANCE.md, rule 21). */
class StatusPulseTest {
    @Test
    fun `a pulsing dot is composed once`() {
        var composed = 0
        val scene = ImageComposeScene(60, 60, Density(1f)) {
            CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null), LocalStage provides StageMetrics(dpPerPx = 1f), LocalReducedMotion provides false) {
                Box { ToneDot(StatusTone.BUSY, Modifier.composed { SideEffect { composed++ }; Modifier }) }
            }
        }
        try {
            val pictures = (0L until 40).map { scene.render(it * 16_666_667L).encodeToData()!!.bytes.toList() }
            assertEquals(1, composed)
            assert(pictures.toSet().size > 10) { "it pulses" }
        } finally {
            scene.close()
        }
    }
}
