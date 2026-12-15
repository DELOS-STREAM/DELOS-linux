package com.limelight.shell.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Back on the desktop: the window's host calls [BackDispatcher.back] for Escape, the pad's B and the mouse's back
 * button; the innermost enabled [BackHandler] gets it, as with Android's OnBackPressedDispatcher.
 */
class BackDispatcher {
    internal class Entry(var enabled: Boolean, var onBack: () -> Unit)
    private val entries = ArrayList<Entry>()

    internal fun add(entry: Entry) { entries += entry }
    internal fun remove(entry: Entry) { entries -= entry }

    /** Runs the innermost enabled handler; false when none is enabled (the host's own back then applies). */
    fun back(): Boolean {
        val entry = entries.lastOrNull { it.enabled } ?: return false
        entry.onBack()
        return true
    }
}

val LocalBackDispatcher = staticCompositionLocalOf { BackDispatcher() }

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val dispatcher = LocalBackDispatcher.current
    val current = rememberUpdatedState(onBack)
    val entry = remember { BackDispatcher.Entry(enabled) { current.value() } }
    SideEffect { entry.enabled = enabled }
    DisposableEffect(dispatcher) {
        dispatcher.add(entry)
        onDispose { dispatcher.remove(entry) }
    }
}

/** Whether the player has a system Back to press outside the app's own keys: a computer has none (Escape and B are the app's). */
const val SYSTEM_BACK = false
