package com.limelight.shell.side

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.screens.StartWorldSwipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Which [PlatformSide] the start screen shows, and with it the palette and the background of the whole shell. The switch at the top of the
 * start screen, a swipe and L1 / R1 change it; a console's pairing screens keep theirs on.
 */
object ShellSide {
    private val state = MutableStateFlow(PlatformSide.PC)
    val active: StateFlow<PlatformSide> get() = state
    private var committed by mutableStateOf(PlatformSide.PC)

    /** A finger moves the pages. [preview] then crosses halfway between two sides without committing the side or its feedback. */
    internal var swiping by mutableStateOf(false)
        private set

    /** Where the pages stand, in pages of [PlatformSide.shown], which go round: past the last one it counts on. */
    internal var swipePosition by mutableFloatStateOf(0f)
        private set

    /** The side was last changed by a swipe, which moved the backgrounds itself: they do not fade again. */
    internal var swipeTransition by mutableStateOf(false)
        private set

    /** The side whose palette shows. */
    internal val preview by derivedStateOf {
        if (swiping) PlatformSide.shown.let { it[StartWorldSwipe.page(swipePosition, it.size)] } else committed
    }

    internal fun beginSwipe(position: Float) { swipePosition = position; swiping = true }
    internal fun followSwipe(position: Float) { swipePosition = position }
    internal fun endSwipe() { if (swiping) { swipeTransition = true; swiping = false } }
    fun set(side: PlatformSide) { swipeTransition = swiping; committed = side; state.value = side }
}
