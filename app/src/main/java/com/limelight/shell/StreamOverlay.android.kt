package com.limelight.shell

import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import com.limelight.shell.platform.StreamActivity

/**
 * Puts [content] over everything the stream [activity] shows (a view added to its content) and returns what takes it off again.
 * DELOS for Linux draws it as an overlay of the host's StreamSession.
 */
internal fun addStreamOverlay(activity: StreamActivity, content: @Composable () -> Unit): () -> Unit {
    val view = ComposeView(activity)
    view.setContent(content)
    activity.addContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    return { (view.parent as? ViewGroup)?.removeView(view) }
}
