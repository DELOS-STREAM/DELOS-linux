package com.limelight.shell

import com.limelight.R
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.Symbols

/**
 * The dialog that names a console, a PlayStation or an XBOX: now [name], by itself [given]. The name is used in DELOS on this device only;
 * an empty one goes back to the console's own. [save] gets what was typed.
 */
internal fun openConsoleRename(shell: ShellState, tracker: FocusTracker, res: ShellText, feedback: Feedback, name: String, given: String, save: (String) -> Unit) {
    feedback.play(Cue.OPEN)
    shell.openLayer(Layer.Dialog(DialogSpec(
        res.getString(R.string.ps_rename_title),
        res.getString(R.string.ps_rename_note, given),
        listOf(DialogField(Symbols.EDIT, initial = name, maxLength = 24)),
        res.getString(R.string.devices_rename_action),
    ) { (typed) ->
        save(typed)
        feedback.play(Cue.SELECT)
        shell.showToast(res.getString(R.string.devices_rename_done_toast, typed.trim().ifEmpty { given }), Symbols.CHECK_CIRCLE)
        true
    }), tracker)
}
