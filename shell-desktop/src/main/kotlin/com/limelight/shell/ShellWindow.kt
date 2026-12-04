package com.limelight.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.LocalBackDispatcher

/** A Linux window manager shows no snapshot or starting window of the app's window: there is no background to set. */
@Suppress("UnusedReceiverParameter")
internal fun Activity.setTaskBackground(@Suppress("UNUSED_PARAMETER") color: Int) = Unit

/** Opens the stream ([intent]) through DELOS for Linux's host, which starts it in the same window (one screen, no animation options). */
internal fun startStreamActivity(activity: Activity?, intent: Intent) {
    activity?.startActivity(intent)
}

/** A desktop window has no system back gesture on its edge: nothing to keep off the side menu's swipe. */
internal fun Modifier.excludeSystemGestures(@Suppress("UNUSED_PARAMETER") exclusion: (LayoutCoordinates) -> Rect): Modifier = this

/** Does what Escape and the pad's B do: the same back dispatch ([LocalBackDispatcher]), so a screen's own handler wins. */
@Composable
internal fun rememberSystemBack(): () -> Unit {
    val dispatcher = LocalBackDispatcher.current
    return remember(dispatcher) { { dispatcher.back(); Unit } }
}
