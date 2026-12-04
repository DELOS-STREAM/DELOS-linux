package com.limelight.shell.screens

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.shell.platform.LocalContext

/** The profile's on-screen controls in their own view, reacting to touch with nothing sent anywhere; the gear edits the layout. */
@Composable
internal fun OscPreviewControls(modifier: Modifier) {
    val context = LocalContext.current
    val layout = remember { FrameLayout(context) }
    val controller = remember {
        // No controller handler: the presses go nowhere
        VirtualController(null, layout, context).apply {
            refreshLayout()
            show()
        }
    }
    DisposableEffect(controller) { onDispose { controller.hide() } }
    AndroidView(factory = { layout }, modifier = modifier)
}
