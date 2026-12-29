package com.limelight.xbox

/**
 * The best picture Cloud gaming gives a plan (decision of 2026-12-29): its [lines] and about how many [megabits] a second it gets. A console of the
 * player's own is not bound to a plan, so this is never said of one.
 *
 * Microsoft's table (support.xbox.com, "What stream quality can I expect", read 2026-12-28) names 1440p for Ultimate alone. The Starter Edition is
 * not in it: 1080p at about 12 is what DELOS measured with it.
 */
internal data class XboxPlanPicture(val lines: Int, val megabits: Int) {
    companion object {
        /** What the best plan gives. */
        const val MOST_LINES = 1440

        /** For a [plan] as [XboxLiveLibrary.plan] names it; null when it is not known, and then nothing is said. */
        fun of(plan: String?): XboxPlanPicture? = when {
            plan == null || !plan.startsWith("Game Pass ") -> null // l10n-ignore
            plan.endsWith(" Ultimate") -> XboxPlanPicture(MOST_LINES, 30) // l10n-ignore
            else -> XboxPlanPicture(1080, 12)
        }
    }
}
