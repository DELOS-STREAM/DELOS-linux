package com.limelight.shell

import android.content.Intent
import androidx.compose.runtime.Composable

/** Release builds have no screen previews: the debug build's ones are in `src/debug` (docs/GUI.md). */
internal object ScreenPreviews {
    fun from(@Suppress("UNUSED_PARAMETER") intent: Intent, @Suppress("UNUSED_PARAMETER") shell: ShellState): (@Composable () -> Unit)? = null

    /** The debug build's `preview_interface_size` and `preview_locale`; a release draws [content] at the profile's interface size and language. */
    @Composable
    fun Variant(@Suppress("UNUSED_PARAMETER") intent: Intent, content: @Composable () -> Unit) = content()
}
