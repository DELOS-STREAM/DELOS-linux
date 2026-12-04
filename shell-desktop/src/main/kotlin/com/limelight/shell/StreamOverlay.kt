package com.limelight.shell

import androidx.compose.runtime.Composable
import com.limelight.shell.platform.StreamActivity

/**
 * Puts [content] over everything the stream shows and returns what takes it off again (Android: a view added to the stream
 * activity's content). On the desktop it is an overlay of the host's [StreamSession], at the loader's place in the stack.
 */
internal fun addStreamOverlay(activity: StreamActivity, content: @Composable () -> Unit): () -> Unit =
    activity.addOverlay(StreamSession.Z_LOADER, content)
