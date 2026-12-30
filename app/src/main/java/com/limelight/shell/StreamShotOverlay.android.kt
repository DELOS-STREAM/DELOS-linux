package com.limelight.shell

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Stage

/**
 * The stream menu's capture effect ([ScreenshotEffect]) over a stream whose menu is closed (owner, 2026-12-30): the whole picture, from its
 * middle, sharp. It is a view of the stream's own window under the toasts, there only while the effect runs: no window and no surface of its
 * own, so the video keeps the path it has under a toast. It takes no touch, key or focus. [parent]: what drives it instead of the window (tests).
 */
internal class StreamShotOverlay(private val activity: ComponentActivity, private val parent: CompositionContext? = null) {
    private var view: View? = null
    private var fx = ScreenshotEffect(everywhere = true)
    private var shots by mutableIntStateOf(0)

    val running: Boolean get() = view != null

    /** Runs the effect from the middle of [picture] (the video in the window, pixels); again while it runs: from the start, as the menu's. */
    fun play(picture: Rect, stageSize: Float) {
        fx.origin = Offset(picture.exactCenterX(), picture.exactCenterY())
        shots++
        if (view != null) return
        val compose = ComposeView(activity).apply {
            isFocusable = false
            this@StreamShotOverlay.parent?.let(::setParentCompositionContext)
            setContent {
                CompositionLocalProvider(LocalReducedMotion provides false) {
                    Stage(stageSize) {
                        Box(Modifier.fillMaxSize()) {
                            ScreenshotWarp(fx) { 0f }
                            ScreenshotBurst(fx)
                        }
                    }
                }
                LaunchedEffect(shots) {
                    fx.play()
                    end()
                }
            }
        }
        val host = object : FrameLayout(activity) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean = false
            override fun dispatchKeyEvent(event: KeyEvent): Boolean = false
        }.apply {
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        view = host
        // Right over the window's content, whose place in the window is the effect's; the toasts, added later, stay above it
        (activity.window.decorView as ViewGroup).addView(host, 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The copied frame, for the lens ([ScreenshotEffect.show]). */
    fun show(bitmap: Bitmap, where: Rect) { if (running) fx.show(bitmap, where) }

    /** Takes it off at once (the stream's window goes, the menu opens). */
    fun end() {
        val gone = view ?: return
        view = null
        (gone.parent as? ViewGroup)?.removeView(gone)
        fx = ScreenshotEffect(everywhere = true)
    }
}
