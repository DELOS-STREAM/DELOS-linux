package com.limelight.shell.ui

import com.limelight.shell.platform.shellKeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Focus order for a small, eagerly laid out list. Scrolling may lag behind held navigation;
 * neither the visible viewport nor the animated row geometry determines the next focus target.
 */
class FocusedListNavigation<K : Any> internal constructor() {
    private val requesters = mutableMapOf<K, FocusRequester>()
    internal var keys: List<K> = emptyList()
        private set
    internal var focused: K? = null
    internal var hasFocus = false
    internal var deliberateUpExit = false
    internal var allowUpExit = true
    internal var horizontal = false

    /**
     * Where the deliberate Up from the first row goes: a settings header's circle (Search, Reset all), which stands at the content's
     * right edge, out of the list's beam, so the row-first search would pass it for the navigation above. Null, or a circle that
     * cannot take the focus (Reset all with nothing to reset): the row-first target.
     */
    var exitUp: FocusRequester? = null

    /** On a TV, where a header's tabs take the focus: its selected tab, which goes before [exitUp] (as on Apple TV). */
    var tabs: FocusRequester? = null

    internal fun update(next: List<K>): K? {
        val restore = retainedFocusedListKey(keys, next, focused)
            .takeIf { hasFocus && focused != null && focused !in next }
        keys = next
        requesters.keys.retainAll(next)
        next.forEach { requesters.getOrPut(it) { FocusRequester() } }
        return restore
    }

    /**
     * A row that is animating out is still composed after [update] dropped its key; it gets its own
     * requester until the next update, and [neighbour] already treats it as outside the list.
     */
    fun requester(key: K): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    /** Where Down from a header's circle over the list goes: the row focused last ([last], when still in the list), else the first. */
    fun downTarget(last: K?): FocusRequester =
        (last?.takeIf { it in keys } ?: keys.firstOrNull())?.let(::requester) ?: FocusRequester.Default

    /** [downTarget] from a header's tab: the row this list had focused last. */
    fun returnTarget(): FocusRequester = downTarget(focused)

    internal fun neighbour(key: K, direction: Int): FocusRequester {
        val index = keys.indexOf(key)
        return if (index >= 0) keys.getOrNull(index + direction)?.let(::requester) ?: FocusRequester.Cancel
        else FocusRequester.Cancel
    }
}

/** Keeps surviving rows' requesters stable when debug rows expand, collapse or disconnect. */
@Composable
fun <K : Any> rememberFocusedListNavigation(
    keys: List<K>, allowUpExit: Boolean = true, horizontal: Boolean = false,
): FocusedListNavigation<K> {
    val navigation = remember { FocusedListNavigation<K>() }
    navigation.allowUpExit = allowUpExit && !horizontal
    navigation.horizontal = horizontal
    val restore = remember(keys) { navigation.update(keys) }
    LaunchedEffect(keys) {
        if (restore != null) navigation.requester(restore).requestFocus()
    }
    return navigation
}

/** Failed searches along the list axis stay inside, except a settings list's deliberate initial Up. */
fun <K : Any> Modifier.focusedListBoundary(navigation: FocusedListNavigation<K>): Modifier =
    onFocusChanged { navigation.hasFocus = it.hasFocus }.focusProperties {
        onExit = {
            val alongAxis = if (navigation.horizontal) {
                requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right
            } else {
                requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down
            }
            if (alongAxis && !navigation.deliberateUpExit) cancelFocusChange()
        }
    }.focusGroup()

/**
 * Apply before the row's focusable modifier. Native D-pad repeats and Android's joystick-generated
 * navigation keys use the same policy. Semantic moveFocus calls have explicit neighbours and cannot
 * escape vertically: they do not carry the initial/repeat information required to allow an exit.
 */
fun <K : Any> Modifier.focusedListRow(navigation: FocusedListNavigation<K>, key: K): Modifier = composed {
    val focusManager = LocalFocusManager.current
    this
        .focusRequester(navigation.requester(key))
        .onFocusChanged { if (it.isFocused) navigation.focused = key }
        .focusProperties {
            if (navigation.horizontal) {
                left = navigation.neighbour(key, -1)
                right = navigation.neighbour(key, 1)
            } else {
                // During the deliberate exit Up is left unset, so the row-first target (RowNav) applies
                if (!navigation.deliberateUpExit) up = navigation.neighbour(key, -1)
                down = navigation.neighbour(key, 1)
            }
        }
        .onPreviewKeyEvent { event ->
            val direction = if (navigation.horizontal) when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            } else when (event.key) {
                Key.DirectionUp -> -1
                Key.DirectionDown -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) {
                val index = navigation.keys.indexOf(key)
                when (focusedListMove(index, navigation.keys.size, direction, event.shellKeyEvent.repeatCount, navigation.allowUpExit)) {
                    FocusedListMove.PREVIOUS, FocusedListMove.NEXT -> navigation.neighbour(key, direction).requestFocus()
                    FocusedListMove.EXIT_UP -> {
                        navigation.deliberateUpExit = true
                        try {
                            if ((navigation.tabs ?: navigation.exitUp)?.let { runCatching { it.requestFocus() }.getOrDefault(false) } != true) {
                                RowNav.moveFocus(focusManager, down = false)
                            }
                        } finally {
                            navigation.deliberateUpExit = false
                        }
                    }
                    FocusedListMove.STOP -> Unit
                }
            }
            // Consume both edges; never let a repeat fall back to spatial focus search.
            true
        }
}
