package com.limelight.shell.ui

import com.limelight.R
import com.limelight.update.Updates

/** The update card's sentences for DELOS for Linux, which installs its own package and starts again (Android: UpdateCardTexts.android.kt). */
internal object UpdateCardTexts {
    /** The offer's question; the Arch package names the system's password prompt. */
    val question: Int get() = if (Updates.asksPassword) R.string.update_card_question_desktop_password else R.string.update_card_question_desktop

    /** While the verified file is being installed. */
    val installing: Int get() = R.string.update_card_installing_desktop

    /** The install failed. */
    val failedInstall: Int get() = R.string.update_card_failed_install_desktop
}
