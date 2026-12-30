package com.limelight.shell.keyboard

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import com.limelight.shell.TestRecomposer
import com.limelight.shell.ps.playStationColors
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The text keyboard as it is drawn and touched: a finger types what the key under it shows, and the field gets its place back at the end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextKeyboardRenderTest {
    private val entry = TextEntry().apply { available = true; onlyKeyboard = true }
    private val time by lazy { TestRecomposer() }
    private var done = 0

    private fun show(text: String = "", language: String = "en", spec: TextFieldSpec = TextFieldSpec(maxLength = 24), reduced: Boolean = false, qualifiers: String = "w960dp-h540dp-xhdpi"): Pair<ComposeView, TextFieldState> {
        RuntimeEnvironment.setQualifiers("+$qualifiers")
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        view.setParentCompositionContext(time.recomposer)
        view.setContent {
            CompositionLocalProvider(LocalDelosColors provides playStationColors(dark = true), LocalReducedMotion provides reduced) { Stage(1f) { TextKeyboardLayer(entry) } }
        }
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val field = TextFieldState(text)
        entry.open(TextEntrySession(field, icon = "", label = "Name", spec, Rect(300f, 200f, 900f, 270f)) { done++ }, language)
        time.run(1500)
        return view to field
    }

    private fun root(view: View): RootForTest = generateSequence(listOf(view)) { level ->
        level.flatMap { v -> (v as? ViewGroup)?.let { g -> (0 until g.childCount).map(g::getChildAt) }.orEmpty() }.takeIf { it.isNotEmpty() }
    }.flatten().firstNotNullOf { it as? RootForTest }

    /** Every text drawn, with its box in the window. */
    private fun texts(view: View): List<Pair<String, Rect>> = root(view).semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).mapNotNull { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.let { it.joinToString("") to Rect(node.positionInRoot, node.size.toSize()) }
    }

    private fun at(view: View, text: String): Offset = texts(view).last { it.first == text }.second.center

    private var downAt = 0L

    private fun finger(view: View, action: Int, at: Offset) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val event = MotionEvent.obtain(downAt, now, action, at.x, at.y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(view: View, at: Offset) {
        finger(view, MotionEvent.ACTION_DOWN, at)
        time.run(40)
        finger(view, MotionEvent.ACTION_UP, at)
        time.run(200)
    }

    @Test
    fun aFingerTypesWhatTheKeyUnderItShows() {
        val (view, field) = show()
        for (letter in listOf("h", "e", "j")) tap(view, at(view, letter))
        assertEquals("hej", field.text.toString())
        // The bar shows it, and how much room is left
        val shown = texts(view).map { it.first }
        assertTrue("$shown", "hej" in shown && "3 / 24" in shown)
    }

    @Test
    fun aTouchBesideTheKeyboardClosesItWithoutTheFieldsActionAndGivesTheFieldBack() {
        val (view, field) = show("PC")
        assertTrue(entry.hides(field))
        tap(view, Offset(view.width / 2f, view.height * .1f))
        assertFalse(entry.isOpen)
        time.run(2500)
        assertNull("nothing of it is left on the screen", entry.session)
        assertFalse(entry.hides(field))
        assertEquals(emptyList<String>(), texts(view).map { it.first })
        assertEquals("PC" to 0, field.text.toString() to done)
    }

    /** The keys that leave take no touch, and neither does what is under them. */
    @Test
    fun whileItLeavesATouchDoesNothing() {
        val (view, field) = show()
        val h = at(view, "h")
        entry.cancel()
        time.run(30)
        tap(view, h)
        assertEquals("", field.text.toString())
    }

    @Test
    fun withReducedMotionTheFieldIsBackAtOnce() {
        val (_, field) = show("PC", reduced = true)
        entry.cancel()
        time.run(32)
        assertNotNull(entry.session)
        assertFalse(entry.hides(field))
    }

    @Test
    fun aPasswordIsDotsInTheBar() {
        val (view, _) = show("heslo", spec = TextFieldSpec(maxLength = 24, secret = true))
        val shown = texts(view).map { it.first }
        assertTrue("$shown", "\u2022\u2022\u2022\u2022\u2022" in shown && "heslo" !in shown)
    }

    @Test
    fun aHeldLetterOffersItsAccentsInsideTheWindowAndAFingerTakesOne() {
        val (view, field) = show(language = "cs")
        // The letter at the row's start: its strip has no room to its left
        val a = at(view, "a")
        finger(view, MotionEvent.ACTION_DOWN, a)
        time.run(TextInputState.HOLD_MS.toInt() + 400)
        val strip = requireNotNull(entry.state.strip)
        val drawn = texts(view).filter { it.first in strip.choices }
        assertTrue("$drawn", strip.choices.all { choice -> drawn.any { it.first == choice } })
        for ((choice, box) in drawn) assertTrue("$choice $box", box.left >= 0 && box.right <= view.width && box.top >= 0)
        finger(view, MotionEvent.ACTION_UP, a)
        time.run(50)
        if (entry.state.strip != null) tap(view, at(view, strip.choices.last()))
        assertEquals(1, field.text.length)
        assertTrue(field.text.toString() in strip.choices)
    }

    @Test
    fun everyKeyIsOnTheScreenOnEveryPanelAndLanguage() {
        for (shape in listOf("w960dp-h540dp-xhdpi", "w850dp-h390dp-420dpi", "w472dp-h411dp-420dpi", "w640dp-h465dp-320dpi")) for (language in listOf("en", "cs", "de", "uk")) {
            val (view, _) = show(language = language, qualifiers = shape)
            for ((text, box) in texts(view)) {
                assertTrue("$shape $language $text $box of ${view.width} x ${view.height}", box.left >= 0 && box.right <= view.width && box.top >= 0 && box.bottom <= view.height)
            }
            entry.cancel()
            time.run(2500)
        }
    }
}
