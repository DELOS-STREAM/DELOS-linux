package com.limelight.shell.ui

import android.content.ContextWrapper
import android.graphics.Rect as AndroidRect
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context

/** The Android window the on-screen keyboard covers: its root view, visible display frame and root window insets. */
internal class ImeWindow(private val view: View) {
    /** Reads every source the system gives for the keyboard ([ImeAvoidance.measure]). */
    fun read(): ImeWindowReading {
        val decor = view.rootView
        val onScreen = IntArray(2).also { decor.getLocationOnScreen(it) }
        val frame = AndroidRect().also { view.getWindowVisibleDisplayFrame(it) }
        val insets = ViewCompat.getRootWindowInsets(view)
        return ImeWindowReading(
            windowHeight = decor.height,
            windowWidth = decor.width,
            visibleBottom = frame.bottom - onScreen[1],
            insetBottom = insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0,
            insetVisible = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true,
        )
    }

    /** The window's soft input mode for the debug log: `softInput=0x… adjust=…`. */
    @Suppress("DEPRECATION") // the adjust flags are deprecated, and still what the window reports
    fun softInputText(): String {
        val mode = activityOf(view.context)?.window?.attributes?.softInputMode
        val adjust = when (mode?.and(WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)) {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE -> "resize"
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN -> "pan"
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING -> "nothing"
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED -> "unspecified"
            else -> "?"
        }
        return "softInput=0x${(mode ?: 0).toString(16)} adjust=$adjust"
    }
}

/** The shell's window; [onLayout] runs whenever its layout changes, until it leaves the composition. */
@Composable
internal fun rememberImeWindow(onLayout: () -> Unit): ImeWindow? {
    val view = LocalView.current
    val window = remember(view) { ImeWindow(view) }
    DisposableEffect(view) {
        // A keyboard that is shown without an inset event still changes the layout or the visible frame
        val listener = ViewTreeObserver.OnGlobalLayoutListener { onLayout() }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    return window
}

private fun activityOf(context: Context): Activity? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
