@file:JvmName("ShellWindow")

package com.limelight.shell

import android.app.ActivityManager
import android.app.ActivityOptions
import android.os.Build
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.limelight.display.DualScreen
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Intent

/**
 * The color of the plain starting window the system shows while the shell's window comes back to the front. Android 13+ (the
 * same versions that can switch the snapshot off, see ShellActivity).
 */
internal fun Activity.setTaskBackground(color: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        setTaskDescription(ActivityManager.TaskDescription.Builder().setBackgroundColor(color).build())
    }
}

/**
 * Opens the stream ([intent], DelosStreamActivity) from [activity] with a scale-up from the whole screen, on the main panel of a
 * dual-screen device ([DualScreen.placeOnMain]). The stream opens in a task of its own, where the system ignores custom activity
 * animations and slides the window in; a scale-up is honoured there, and from the whole screen it only fades the new window in
 * over the same launch scene. An `art://launch` link takes this way twice: the shell opens ShortcutTrampoline (also in another
 * task) with it, and the trampoline opens the stream with it (DELOS-android #182: without it a link launch slid in).
 */
internal fun startStreamActivity(activity: Activity?, intent: Intent) {
    val options = activity?.window?.decorView?.let { root ->
        DualScreen.placeOnMain(root.context, ActivityOptions.makeScaleUpAnimation(root, 0, 0, root.width, root.height)).toBundle()
    }
    activity?.startActivity(intent, options)
}

/** Keeps the system's back gesture off the band [exclusion] returns, so the side menu's edge swipe gets it. */
internal fun Modifier.excludeSystemGestures(exclusion: (LayoutCoordinates) -> Rect): Modifier = systemGestureExclusion(exclusion)

/** Does what the system's back does: the same back dispatch, so a screen's own handler wins. */
@Composable
internal fun rememberSystemBack(): () -> Unit {
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    return remember(backDispatcher) { { backDispatcher?.onBackPressed(); Unit } }
}
