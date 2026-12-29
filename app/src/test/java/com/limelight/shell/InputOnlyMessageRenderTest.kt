package com.limelight.shell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.HintBox
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage
import com.limelight.shell.ui.overVideoColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The message of an input-only stream as it is drawn: whole on every panel and language length, out of the way of touches, the menu and the controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InputOnlyMessageRenderTest {
    private var shown by mutableStateOf(true)
    private lateinit var time: TestRecomposer
    private var controls by mutableStateOf(emptyList<HintBox>())

    private fun show(qualifiers: String): View {
        RuntimeEnvironment.setQualifiers("+$qualifiers")
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        time = TestRecomposer()
        view.setParentCompositionContext(time.recomposer)
        view.setContent {
            CompositionLocalProvider(LocalDelosColors provides overVideoColors(Appearance(), null, PlatformSide.PC), LocalReducedMotion provides false) {
                Stage(1f) { InputOnlyMessage(shown, controls, HintContent(activity.getString(com.limelight.R.string.hint_stream_touch))) }
            }
        }
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        settle(view)
        return view
    }

    /** Past the entrance or the exit; the test's window has no display that asks for frames, so each is drawn here. */
    private fun settle(view: View) {
        var picture: Canvas? = null
        time.run(1200) { (picture ?: Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)).also { picture = it }).let(view::draw) }
    }

    private fun root(view: View): RootForTest = generateSequence(listOf(view)) { level ->
        level.flatMap { v -> (v as? ViewGroup)?.let { g -> (0 until g.childCount).map(g::getChildAt) }.orEmpty() }.takeIf { it.isNotEmpty() }
    }.flatten().firstNotNullOf { it as? RootForTest }

    /** The boxes of the icon and the three texts that are placed, in px, not cut by what clips them. */
    private fun texts(view: View): List<Rect> = root(view).semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
        .filter { it.config.getOrNull(SemanticsProperties.Text) != null && it.layoutInfo.isPlaced }.map { Rect(it.positionInRoot, it.size.toSize()) }

    @Test fun theMessageIsWholeOnEveryPanel() {
        for (shape in listOf("w960dp-h540dp-xhdpi", "en-w850dp-h390dp-420dpi", "de-w472dp-h411dp-420dpi", "uk-w640dp-h465dp-320dpi")) {
            val view = show(shape)
            val boxes = texts(view)
            assertEquals(shape, 4, boxes.size)
            for (box in boxes) assertTrue("$shape $box", box.width > 0 && box.left >= 0 && box.top >= 0 && box.right <= view.width && box.bottom <= view.height)
            boxes.sortedBy { it.top }.zipWithNext { a, b -> assertTrue("$shape $a over $b", a.bottom <= b.top) }
        }
    }

    @Test fun aTouchGoesPastTheMessageToTheStream() {
        val view = show("w960dp-h540dp-xhdpi")
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, view.width / 2f, view.height / 2f, 0)
        assertFalse(view.dispatchTouchEvent(down))
        down.recycle()
    }

    @Test fun theMessageLeavesForTheOpenMenuAndForControlsThatNeedItsPlace() {
        val view = show("w960dp-h540dp-xhdpi")
        assertEquals(4, texts(view).size)
        shown = false
        settle(view)
        assertEquals(0, texts(view).size)
        shown = true
        settle(view)
        assertEquals(4, texts(view).size)
        controls = listOf(HintBox(600f, 0f, 1300f, 500f), HintBox(600f, 560f, 1300f, 1080f))
        settle(view)
        assertEquals(0, texts(view).size)
    }
}
