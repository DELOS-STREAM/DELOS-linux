package com.limelight.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.settings.FirstUseHintStore
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintKeyStep
import com.limelight.shell.ui.HintKind
import com.limelight.shell.ui.HintPlace

/** The first-use hint a screen shows over itself ([ShellState.hint]): what it says, where, and what closing it does. */
class ShellHint(val kind: HintKind, val content: HintContent, val place: HintPlace, val close: () -> Unit)

/** Debug screen previews only: the hint shown whatever the store says (`preview_hint`); [off]: none of the others (`preview_film`). */
object FirstUseHintPreview {
    var kind: HintKind? = null
    var off = false
}

/** A screen's first-use hint: [shown] while it is on the screen; [finish] when the player did what it teaches. */
@Stable
class FirstUseHint internal constructor(private val kind: HintKind, private val store: FirstUseHintStore) {
    var shown by mutableStateOf(false)
        internal set

    /** The feature was used (or the hint closed): the hint goes and never comes back. */
    fun finish() {
        if (!shown) return
        shown = false
        if (FirstUseHintPreview.kind != kind) store.finish(kind)
    }
}

/**
 * The screen's hint of [kind]: [com.limelight.shell.ui.Motion.HINT_DELAY] after the screen is [ready] (its element laid out, its entrance
 * settled; owner, 2026-12-19: so the bubble's entrance is seen), it shows if the store lets it ([FirstUseHints]),
 * counted as one showing, and stays until [FirstUseHint.finish] or B closes it. [content] and [place] may change while it shows (the
 * focused cover moves); null hides it for now without ending it.
 */
@Composable
fun rememberFirstUseHint(kind: HintKind, ready: Boolean, content: HintContent?, place: HintPlace?): FirstUseHint {
    val shell = LocalShell.current
    val context = LocalContext.current
    val store = remember(context) { FirstUseHintStore(context) }
    val hint = remember(kind, store) { FirstUseHint(kind, store) }
    var decided by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready || decided) return@LaunchedEffect
        kotlinx.coroutines.delay(com.limelight.shell.ui.Motion.HINT_DELAY)
        decided = true
        if (FirstUseHintPreview.kind == kind || !FirstUseHintPreview.off && store.shows(kind)) {
            if (FirstUseHintPreview.kind != kind) store.shown(kind)
            hint.shown = true
        }
    }
    val show = hint.shown && content != null && place != null
    SideEffect {
        val now = shell.hint
        if (show) {
            if (now == null || now.kind != kind || now.content != content || now.place != place) shell.hint = ShellHint(kind, content!!, place!!) { hint.finish() }
        } else if (now?.kind == kind) shell.hint = null
    }
    DisposableEffect(shell, kind) { onDispose { if (shell.hint?.kind == kind) shell.hint = null } }
    return hint
}

/**
 * While [shell] shows a hint, B closes it first and does nothing else; the system's Back too, unless Back is what the hint teaches
 * ([HintContent.backIsAction]). Both edges are consumed, so no Back is made of the B.
 */
@Composable
internal fun HintKeys(shell: ShellState, keys: GlobalKeys) {
    val current by rememberUpdatedState(shell.hint)
    DisposableEffect(keys) {
        keys.hint = handler@{ event ->
            val hint = current ?: return@handler false
            when (FirstUseHints.key(event.keyCode, event.flags, hint.content.backIsAction)) {
                HintKeyStep.CLOSE -> {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) hint.close()
                    true
                }
                HintKeyStep.ACT, HintKeyStep.PASS -> false
            }
        }
        onDispose { keys.hint = null }
    }
}
