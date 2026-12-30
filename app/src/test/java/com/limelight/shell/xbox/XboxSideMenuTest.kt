package com.limelight.shell.xbox

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.limelight.shell.TestRecomposer
import com.limelight.shell.XboxFakes
import com.limelight.shell.screens.SideAside
import com.limelight.shell.screens.SideLead
import com.limelight.shell.screens.SideStats
import com.limelight.shell.screens.sideMenuHeaderNeed
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.px
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The side menu over the XBOX side: what its header says of the player, and its own rows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class XboxSideMenuTest {
    private val time by lazy { TestRecomposer() }
    private var stats = SideStats(null, null)
    private var need = 0f

    private fun show(source: XboxSource, language: String = "en"): View {
        RuntimeEnvironment.setQualifiers("+$language-w960dp-h540dp-xhdpi")
        XboxDebug.on = true
        XboxDebug.cloud = true
        XboxWorld.preview = source
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        view.setParentCompositionContext(time.recomposer)
        view.setContent {
            CompositionLocalProvider(LocalDelosColors provides xboxColors(dark = true), LocalReducedMotion provides true) {
                Stage(1f) {
                    stats = xboxSideStats()
                    need = sideMenuHeaderNeed(stats)
                    Box(Modifier.width(600.px)) { XboxSideHeader(stats) }
                }
            }
        }
        activity.setContentView(view)
        time.run(100)
        return view
    }

    @After
    fun tearDown() {
        XboxWorld.preview = null
        XboxDebug.on = false
    }

    private fun spoken(view: View): String {
        val root = generateSequence(listOf(view)) { level ->
            level.flatMap { v -> (v as? ViewGroup)?.let { g -> (0 until g.childCount).map(g::getChildAt) }.orEmpty() }.takeIf { it.isNotEmpty() }
        }.flatten().firstNotNullOf { it as? RootForTest }
        return root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).firstNotNullOf { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() }
    }

    @Test
    fun theCardHasOnlyWhatTheServiceGave() {
        fun card(state: String): Pair<SideLead?, SideAside?> { show(XboxFakes(state)); return stats.lead to stats.aside }
        val (time, score) = card("ready")
        assertEquals(listOf("11" to "h", "20" to "min"), time!!.amount.map { it.number to it.unit })
        assertEquals(true to "48,250", score!!.score to score.text)
        assertEquals(null to score, card("no_hours"))
        assertEquals("no plan, no hours", null to score, card("no_plan"))
        assertEquals(time to null, card("no_score"))
        assertEquals(null to null, card("bare"))
        assertEquals("nobody is signed in", null to null, card("setup"))
    }

    @Test
    fun theWidthIsForTheReadingsThatAreThere() {
        show(XboxFakes("ready")); val both = need
        show(XboxFakes("no_hours")); val score = need
        show(XboxFakes("no_score")); val hours = need
        show(XboxFakes("bare")); assertEquals(0f, need, 0f)
        // The card's margins once, the gap between the readings once
        assertEquals(both, score + hours - 80f + 28f, 1f)
    }

    /** They can come while the menu is open. */
    @Test
    fun aReadingThatComesLaterIsShown() {
        val source = XboxFakes("bare")
        val view = show(source)
        assertEquals("NocniMeiton, Microsoft account", spoken(view))
        source.player.value = XboxFakes("ready").player.value
        time.run(100)
        assertEquals("Klára Dvořáková, Game Pass Starter Edition, Cloud time left 11 h 20 min, Gamerscore 48,250", spoken(view))
        source.signOut()
        time.run(100)
        assertEquals("XBOX, No Microsoft account signed in", spoken(view))
    }

    @Test
    fun everyLanguagesTimeIsNumbersWithTheirUnits() {
        for (language in listOf("en", "cs", "de", "es", "fr", "ja", "ko", "pt-rBR", "uk", "zh-rCN")) {
            show(XboxFakes("ready"), language)
            assertEquals(language, listOf("11", "20"), stats.lead!!.amount.map { it.number })
            assertTrue(language, stats.lead!!.amount.all { it.unit.isNotBlank() })
        }
        assertEquals(listOf("45" to "min"), amountsOf("45 min").map { it.number to it.unit })
    }

    @Test
    fun signingInOrOutIsTheLastRow() {
        assertEquals(listOf(XboxSideRow.REFRESH, XboxSideRow.SETTINGS, XboxSideRow.SIGN_OUT), XboxSideRow.of(signedIn = true))
        assertEquals(listOf(XboxSideRow.SETTINGS, XboxSideRow.SIGN_IN), XboxSideRow.of(signedIn = false))
    }
}
