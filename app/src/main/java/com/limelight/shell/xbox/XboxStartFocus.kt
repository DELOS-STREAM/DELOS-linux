package com.limelight.shell.xbox

import com.limelight.shell.screens.StartFocus
import com.limelight.xbox.XboxStartContent
import com.limelight.xbox.XboxStartContent.Phase

/**
 * What the XBOX side of the start screen has to focus, by the keys of [StartFocus] and the consoles' ids, and where the focus goes. [halves]:
 * the side has the switch between the consoles and the cloud, whose half is on show ([cloud]); on a TV ([tv]) the switch takes the focus.
 */
internal class XboxStartFocus(private val content: XboxStartContent, private val halves: Boolean, val cloud: Boolean, tv: Boolean) {
    /** The circles of the consoles' half, in order: the consoles and "Add console", or without an account the ways to sign in. */
    val circles: List<String> = when (content.phase) {
        Phase.LOADING -> emptyList()
        Phase.SETUP -> listOfNotNull(StartFocus.ENTRY, StartFocus.ENTRY_CLOUD.takeIf { content.cloud })
        Phase.READY -> content.consoles.map { it.id } + StartFocus.ADD
    }
    val switch: List<String> = if (halves && tv) listOf(StartFocus.HALF_CONSOLES, StartFocus.HALF_CLOUD) else emptyList()

    /** What the half on show has to focus, in the line's order. */
    val line: List<String> = if (cloud) listOf(StartFocus.CARD) else circles

    /** There in either half. */
    val always: List<String> = switch + StartFocus.SETTINGS

    /** While the list loads the focus waits on the settings, which is no choice of the player's. */
    val waiting: Boolean get() = content.phase == Phase.LOADING && !cloud

    /** Where the focus goes in the line of a half: the account, or the console left last ([console]). */
    fun landing(cloud: Boolean, console: String?): String =
        if (cloud) StartFocus.CARD else console?.takeIf(circles::contains) ?: circles.firstOrNull() ?: StartFocus.SETTINGS

    /** Where the focus begins: back where the player was ([last]), or in the line. */
    fun first(last: String?, console: String?): String = last?.takeIf { it in line || it in always } ?: landing(cloud, console)

    /** [focused] when it is in neither half any more, so that the focus needs a new place; null while it is fine. */
    fun gone(focused: String?): String? = focused?.takeUnless { it in circles || it in always || it == StartFocus.CARD && halves }

    /** The neighbour of [key] in the line, [step] places on; null at its ends. */
    fun beside(key: String, step: Int): String? = line.indexOf(key).takeIf { it >= 0 }?.let { line.getOrNull(it + step) }

    /** Up from the line: the switch's half on show, where it takes the focus. */
    val over: String? get() = switch.getOrNull(if (cloud) 1 else 0)

    /** Up from the settings: the element of the line left last, else where the line begins; null while the line is empty. */
    fun fromSettings(lastInLine: String?, console: String?): String? =
        (lastInLine?.takeIf(line::contains) ?: landing(cloud, console)).takeIf { it != StartFocus.SETTINGS }
}
