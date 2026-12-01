// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent

enum class DesktopDirection { LEFT, RIGHT, UP, DOWN }

/** Logical rows, stable identities and one owner per screen/layer; never discovery/registration order. */
class DesktopFocusRegistry(private val clearWhenEmpty: Boolean = false) {
    private data class Item(val id: String, val row: Int, val column: Int, val preferred: Boolean, val vertical: Boolean,
                            val request: () -> Boolean, val activate: () -> Unit)
    private val items = linkedMapOf<Any, Item>()
    private val rowMemory = mutableMapOf<Int, String>()
    private var sequence = 0
    private var focused: Any? = null
    private var restoredId: String? = null
    val focusedId: String? get() = items[focused]?.id

    fun register(token: Any, id: String, row: Int, column: Int?, preferred: Boolean,
                 request: () -> Boolean, activate: () -> Unit, vertical: Boolean = false) {
        items[token] = Item(id, row, column ?: items[token]?.column ?: sequence++, preferred, vertical, request, activate)
    }

    fun unregister(token: Any) {
        items.remove(token)
        if (focused == token) focused = null
        if (clearWhenEmpty && items.isEmpty()) { restoredId = null; rowMemory.clear(); sequence = 0 }
    }

    fun focus(token: Any, value: Boolean) {
        if (value) {
            val item = items[token] ?: return
            focused = token
            restoredId = item.id
            rowMemory[item.row] = item.id
            trace("focus row=${item.row} column=${item.column}")
        } else if (focused == token) focused = null
    }

    private fun ordered() = items.entries.sortedWith(compareBy({ it.value.row }, { it.value.column }))
    private fun request(entry: Map.Entry<Any, Item>?): Boolean {
        if (entry == null) return false
        if (!entry.value.request()) return false
        focus(entry.key, true)
        return true
    }

    fun restore(): Boolean {
        val ordered = ordered()
        return request(ordered.firstOrNull { it.value.id == restoredId }
            ?: ordered.firstOrNull { it.value.preferred } ?: ordered.firstOrNull())
    }

    fun ensureFocus(): Boolean = focused in items || restore()
    fun first(): Boolean = request(ordered().firstOrNull { it.value.preferred } ?: ordered().firstOrNull())
    fun last(): Boolean = request(ordered().lastOrNull())

    fun move(direction: DesktopDirection): Boolean {
        val ordered = ordered()
        val current = ordered.indexOfFirst { it.key == focused }
        // No focus means acquire it, not silently skip the first PC.
        if (current < 0) return restore()
        val item = ordered[current].value
        val target = when (direction) {
            DesktopDirection.LEFT -> ordered.getOrNull(current - 1) ?: ordered[current]
            DesktopDirection.RIGHT -> ordered.getOrNull(current + 1) ?: ordered[current]
            DesktopDirection.UP, DesktopDirection.DOWN -> {
                val delta = if (direction == DesktopDirection.UP) -1 else 1
                val adjacent = ordered.getOrNull(current + delta)
                val rows = ordered.map { it.value.row }.distinct()
                val rowIndex = rows.indexOf(item.row) + if (direction == DesktopDirection.UP) -1 else 1
                val row = rows.getOrNull(rowIndex) ?: item.row
                val candidates = ordered.filter { it.value.row == row }
                if ((item.vertical || rows.size == 1) && adjacent?.value?.row == item.row) adjacent
                else candidates.firstOrNull { it.value.id == rowMemory[row] } ?: candidates.first()
            }
        }
        trace("move=$direction row=${item.row} column=${item.column} -> row=${target.value.row} column=${target.value.column}")
        return request(target)
    }

    fun activate(): Boolean {
        if (!ensureFocus()) return false
        val item = items[focused] ?: return false
        trace("activate row=${item.row} column=${item.column}")
        item.activate()
        return true
    }

    private fun trace(message: String) {
        if (System.getenv("DELOS_TRACE_FOCUS") == "1") System.err.println("[DELOS focus] $message")
    }
}

val LocalDesktopFocus = staticCompositionLocalOf { LocalPillFocusOrder.fallback }
val LocalDesktopFocusVertical = staticCompositionLocalOf { false }
val LocalDesktopFocusRow = staticCompositionLocalOf { 0 }

/** SDL dispatch goes to the topmost layer only. Keyboard events use the same registry at the focused control. */
object LocalPillFocusOrder {
    internal val fallback = DesktopFocusRegistry(clearWhenEmpty = true)
    private data class Scope(val registry: DesktopFocusRegistry, val dismiss: (() -> Unit)?)
    private val scopes = mutableListOf<Scope>()
    private val active get() = scopes.lastOrNull()?.registry ?: fallback
    val modalVisible get() = scopes.lastOrNull()?.dismiss != null
    internal fun enter(registry: DesktopFocusRegistry, dismiss: (() -> Unit)?) { scopes += Scope(registry, dismiss) }
    internal fun leave(registry: DesktopFocusRegistry) {
        val wasActive = active === registry
        scopes.removeAll { it.registry === registry }
        if (wasActive) active.restore()
    }
    fun dismiss(): Boolean = scopes.lastOrNull()?.dismiss?.let { it(); true } ?: false
    fun move(direction: DesktopDirection) = active.move(direction)
    fun move(direction: Int) = move(if (direction < 0) DesktopDirection.LEFT else DesktopDirection.RIGHT)
    fun activate() = active.activate()
    fun focusFirst() = active.first()
    fun focusLast() = active.last()
}

@Composable
fun DesktopFocusScope(registry: DesktopFocusRegistry = remember { DesktopFocusRegistry() },
                      onDismiss: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(registry) {
        LocalPillFocusOrder.enter(registry, if (onDismiss != null) ({ dismiss?.invoke(); Unit }) else null)
        onDispose { LocalPillFocusOrder.leave(registry) }
    }
    CompositionLocalProvider(LocalDesktopFocus provides registry, LocalDesktopFocusRow provides 0, content = content)
}

/** Registration updates callbacks, but only a lost focus is restored; async data never steals an existing focus. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.desktopFocus(id: String, onActivate: () -> Unit, row: Int = LocalDesktopFocusRow.current,
                          column: Int? = null, preferred: Boolean = false,
                          onFocus: (Boolean) -> Unit = {}): Modifier {
    val registry = LocalDesktopFocus.current
    val requester = remember { FocusRequester() }
    val vertical = LocalDesktopFocusVertical.current
    SideEffect {
        registry.register(requester, id, row, column, preferred, { requester.requestFocus() }, onActivate, vertical)
    }
    DisposableEffect(registry, requester) { onDispose { registry.unregister(requester) } }
    LaunchedEffect(registry, requester) {
        withFrameNanos { }
        registry.ensureFocus()
    }
    return focusRequester(requester).onFocusChanged {
        registry.focus(requester, it.isFocused)
        onFocus(it.isFocused)
    }.onPointerEvent(PointerEventType.Move) { requester.requestFocus() }.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
            Key.DirectionLeft -> registry.move(DesktopDirection.LEFT)
            Key.DirectionRight -> registry.move(DesktopDirection.RIGHT)
            Key.DirectionUp -> registry.move(DesktopDirection.UP)
            Key.DirectionDown -> registry.move(DesktopDirection.DOWN)
            else -> false // clickable owns Enter/Space, including their release.
        }
    }
}
