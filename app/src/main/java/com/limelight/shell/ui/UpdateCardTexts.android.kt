package com.limelight.shell.ui

import com.limelight.R

/** The update card's sentences that name the system that installs (Android here; desktop: UpdateCardTexts.kt). */
internal object UpdateCardTexts {
    /** The offer's question. */
    val question: Int get() = R.string.update_card_question

    /** While the verified file is being installed. */
    val installing: Int get() = R.string.update_card_installing

    /** The install failed. */
    val failedInstall: Int get() = R.string.update_card_failed_install
}
