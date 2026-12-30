package com.limelight.shell

import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import com.limelight.DelosStreamActivity
import com.limelight.R
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.HintBox
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Stage
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue

/**
 * [InputOnlyMessage] on the stream's window: over the empty picture and under everything else that is drawn on it, the on-screen controls
 * first of all. Touches and keys go past it to the stream.
 */
internal class InputOnlyOverlay(private val game: DelosStreamActivity) {
    /** The stream menu is open: the message leaves and enters again when it closes. */
    var menuOpen by mutableStateOf(false)
    private var controls by mutableStateOf(emptyList<android.graphics.RectF>())
    private var added = false

    fun show() {
        if (added) return
        added = true
        val prefs = ProfileStore.currentSettings(game)
        val appearance = AppearanceStore { prefs }.appearance.value
        val colors = overVideoColors(appearance, systemAccentHue(game), game.intent.streamSide())
        controlsMoved()
        val view = ComposeView(game).apply {
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setContent {
                CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion) {
                    Stage(appearance.stageSize) {
                        val k = LocalStage.current.dpPerPx * LocalDensity.current.density
                        val boxes = remember(controls, k) { controls.map { HintBox(it.left / k, it.top / k, it.right / k, it.bottom / k) } }
                        InputOnlyMessage(!menuOpen, boxes, streamHint(game.resources, currentTutorialInput(), rememberTutorialDevice().copy(menuSwipe = game.isMenuSwipeOn)))
                    }
                }
            }
        }
        // Showing, hiding and laying out the on-screen controls is a layout of the window
        val moved = ViewTreeObserver.OnGlobalLayoutListener { controlsMoved() }
        view.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = v.viewTreeObserver.addOnGlobalLayoutListener(moved)
            override fun onViewDetachedFromWindow(v: android.view.View) = v.viewTreeObserver.removeOnGlobalLayoutListener(moved)
        })
        val root = game.findViewById<ViewGroup>(android.R.id.content)
        root.addView(view, root.indexOfChild(game.findViewById(R.id.ambientView)) + 1,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The on-screen controls were laid out again, which not every change of theirs tells the window. */
    fun controlsMoved() { controls = game.onScreenControlBounds() }
}
