package com.limelight.shell

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.shell.ui.Feedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The one dialog that names a console, whoever made it. */
@RunWith(RobolectricTestRunner::class)
class ConsoleRenameTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val res = context.resources
    private val shell = ShellState(Screen.Start)
    private val saved = ArrayList<String>()

    private fun dialog(name: String, given: String): DialogSpec {
        openConsoleRename(shell, FocusTracker(), res, Feedback(context), name, given) { saved += it }
        return (shell.layer as Layer.Dialog).dialog
    }

    @Test fun itStartsWithTheNameAndSaysTheConsolesOwn() {
        val spec = dialog("Attic", "Theirs")
        assertEquals(res.getString(R.string.ps_rename_note, "Theirs"), spec.note)
        assertEquals(listOf("Attic" to 24), spec.fields.map { it.initial to it.maxLength })
        assertTrue(spec.onConfirm(listOf(" Den ")))
        assertEquals(listOf(" Den "), saved)
        assertEquals(res.getString(R.string.devices_rename_done_toast, "Den"), shell.toast?.text)
    }

    @Test fun anEmptyNameIsTheConsolesOwn() {
        assertTrue(dialog("Attic", "Theirs").onConfirm(listOf("  ")))
        assertEquals(res.getString(R.string.devices_rename_done_toast, "Theirs"), shell.toast?.text)
    }
}
