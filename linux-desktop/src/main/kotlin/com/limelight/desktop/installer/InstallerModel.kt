// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.installer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.R

/** The three ways DELOS for Linux is installed, by the installer script's `--mode` name. */
enum class InstallKind(val mode: String) {
    STANDARD("portable"), FLATPAK("flatpak"), ARCH("pacman");

    companion object {
        fun ofMode(mode: String): InstallKind? = entries.firstOrNull { it.mode == mode }
    }
}

/**
 * What the installer script's `--status` reported (DELOS-STREAM/DELOS-linux#45): the system, what is installed with its version
 * (null when it cannot be read), the ways this system offers (the standard package always), whether Steam is there, whether the
 * Razer Kishi rule is installed, and the newest release's tag (null when GitHub could not be reached).
 */
data class InstallerStatus(
    val pretty: String,
    val installed: Map<InstallKind, String?>,
    val offers: Set<InstallKind>,
    val steam: Boolean,
    val kishiRule: Boolean,
    val newest: String?,
) {
    /** The newest version without its `v`. */
    val newestVersion: String? get() = newest?.removePrefix("v")?.takeIf { it.isNotEmpty() }

    /** The install an update or repair replaces: the standard package first, as the script removes all of them. */
    val primary: InstallKind? get() = InstallKind.entries.firstOrNull { it in installed }

    /** The installed version of [primary]. */
    val installedVersion: String? get() = primary?.let { installed[it] }

    /** Whether the installed DELOS is the newest (unknown counts as not newest, so Update stays offered). */
    val upToDate: Boolean get() = installedVersion != null && installedVersion == newestVersion

    companion object {
        /** Reads `key=value` lines; unknown keys and lines are ignored. */
        fun parse(text: String): InstallerStatus {
            var pretty = "Linux"
            val installed = LinkedHashMap<InstallKind, String?>()
            val offers = linkedSetOf(InstallKind.STANDARD)
            var steam = false
            var kishi = false
            var newest: String? = null
            for (line in text.lineSequence()) {
                val key = line.substringBefore('=', "")
                val value = line.substringAfter('=', "").trim()
                when {
                    key == "pretty" && value.isNotEmpty() -> pretty = value
                    key == "installed" -> InstallKind.ofMode(value)?.let { installed.putIfAbsent(it, null) }
                    key.startsWith("version.") -> InstallKind.ofMode(key.removePrefix("version."))?.let { installed[it] = value.ifEmpty { null } }
                    key == "offer" -> InstallKind.ofMode(value)?.let(offers::add)
                    key == "steam" -> steam = value == "1"
                    key == "kishi_rule" -> kishi = value == "1"
                    key == "newest" -> newest = value.takeIf { it.matches(TAG) }
                }
            }
            return InstallerStatus(pretty, installed, offers, steam, kishi, newest)
        }

        private val TAG = Regex("v[0-9]+\\.[0-9]+\\.[0-9]+[A-Za-z0-9.-]*")
    }
}

/** One line of the script's `--ui machine` output. */
sealed interface InstallerEvent {
    data class Progress(val percent: Int, val text: String) : InstallerEvent
    data class Note(val text: String) : InstallerEvent
    data class Error(val text: String) : InstallerEvent
    data class Done(val removed: Boolean) : InstallerEvent

    companion object {
        /** The event of [line]; null for anything else (`say` lines and stray output). */
        fun parse(line: String): InstallerEvent? {
            val word = line.substringBefore(' ')
            val rest = line.substringAfter(' ', "").trim()
            return when (word) {
                "progress" -> rest.substringBefore(' ').toIntOrNull()?.let { Progress(it.coerceIn(0, 100), rest.substringAfter(' ', "").trim()) }
                "note" -> Note(rest)
                "error" -> Error(rest)
                "done" -> Done(rest == "removed")
                else -> null
            }
        }

        /** The script's step texts (its `progress` lines) in the app's languages; a text not listed shows no step line. */
        val STEPS: Map<String, Int> = mapOf(
            "Reading the DELOS release" to R.string.installer_step_read,
            "Downloading DELOS" to R.string.installer_step_download,
            "Installing DELOS" to R.string.installer_step_install,
            "Installing the Arch package (your password may be asked)" to R.string.installer_step_install_arch,
            "Installing the Flatpak (the Freedesktop runtime may be downloaded too)" to R.string.installer_step_install_flatpak,
            "Adding the Razer Kishi rule (your password may be asked)" to R.string.installer_step_kishi,
            "Adding DELOS to Steam" to R.string.installer_step_steam,
            "Removing DELOS" to R.string.installer_step_remove,
            "Removing the Arch package (your password may be asked)" to R.string.installer_step_remove_arch,
            "Removing the Razer Kishi rule (your password may be asked)" to R.string.installer_step_remove_kishi,
            "Removing DELOS from Steam" to R.string.installer_step_remove_steam,
            "Done" to R.string.installer_step_done,
        )

        /** The script's notes after an install or removal, in the app's languages; a note not listed is left out. */
        val NOTES: Map<String, Int> = mapOf(
            "The Razer Kishi rule was not installed, so a Kishi will not vibrate; run the installer again to retry." to R.string.installer_note_kishi_failed,
            "Steam has no signed-in account on this computer, so DELOS was not added to it." to R.string.installer_note_steam_no_account,
            "Python 3 is missing, so DELOS was not added to Steam." to R.string.installer_note_steam_no_python,
            "Steam did not close, so DELOS was not added to it. Run the installer again with Steam closed." to R.string.installer_note_steam_not_closed,
            "DELOS could not be added to Steam." to R.string.installer_note_steam_failed,
            "Steam did not close, so the DELOS entry stays in Steam." to R.string.installer_note_steam_entry_stays,
        )
    }
}

/** The pages of the installer window (prototype `installer-proto` variant B, owner 2026-12-18). */
enum class InstallerPage { WELCOME, EXISTING, PACKAGE, EXTRAS, PROGRESS, DONE, ERROR }

/** What the user does with an installed DELOS. */
enum class InstallerAction { UPDATE, REPAIR, REMOVE }

/**
 * The installer window's flow, without the UI: which pages there are, the choices on them, and the script command they become.
 * [from] is the folder with the already downloaded and checked standard package (the window was opened from it), if any.
 */
class InstallerFlow(val status: InstallerStatus, private val from: String?) {
    val existing: Boolean get() = status.installed.isNotEmpty()

    // Observable, so every part of the window that shows a choice (the cards, the footer's main button) follows it
    var action: InstallerAction by mutableStateOf(if (status.upToDate) InstallerAction.REPAIR else InstallerAction.UPDATE)
    var kind: InstallKind by mutableStateOf(InstallKind.STANDARD)
    var steam: Boolean by mutableStateOf(status.steam)
    var kishi: Boolean by mutableStateOf(false)

    /** The actions offered for an installed DELOS: no Update when it is the newest. */
    val actions: List<InstallerAction>
        get() = if (status.upToDate) listOf(InstallerAction.REPAIR, InstallerAction.REMOVE) else InstallerAction.entries.toList()

    /** The ways offered for a new install. */
    val kinds: List<InstallKind> get() = InstallKind.entries.filter { it in status.offers }

    /** Whether the Kishi rule is offered: not for the Arch package (it brings the rule), not when it is there already. */
    val offersKishi: Boolean get() = kind != InstallKind.ARCH && !status.kishiRule

    /** The pages before the progress, in order. */
    val choicePages: List<InstallerPage>
        get() = if (existing) listOf(InstallerPage.EXISTING) else buildList {
            add(InstallerPage.WELCOME)
            if (kinds.size > 1) add(InstallerPage.PACKAGE)
            if (status.steam || offersKishi) add(InstallerPage.EXTRAS)
        }

    /** Every page the dots count: the choices, the progress and the end. */
    val pages: List<InstallerPage> get() = choicePages + InstallerPage.PROGRESS + InstallerPage.DONE

    /** The page after [page] among the choices; null for the last, whose button starts the work. */
    fun next(page: InstallerPage): InstallerPage? = choicePages.getOrNull(choicePages.indexOf(page) + 1)

    /** The page before [page] among the choices; null for the first. */
    fun back(page: InstallerPage): InstallerPage? = choicePages.indexOf(page).takeIf { it > 0 }?.let { choicePages[it - 1] }

    /** Whether the work removes DELOS. */
    val removing: Boolean get() = existing && action == InstallerAction.REMOVE

    /** Whether the work at [percent] can still be cancelled: only an install's download; what follows finishes (the script's no_way_back). */
    fun cancellable(percent: Int): Boolean = !removing && percent < INSTALL_PERCENT

    /** The arguments after the script's path for the chosen work. */
    fun scriptArgs(): List<String> {
        if (removing) return listOf("--ui", "machine", "--uninstall")
        val mode = if (existing) status.primary ?: InstallKind.STANDARD else kind
        val extras = if (existing) listOf("--no-steam", "--no-kishi")
        else listOf(if (steam && status.steam) "--steam" else "--no-steam", if (kishi && offersKishi) "--kishi" else "--no-kishi")
        val source = if (from != null && mode == InstallKind.STANDARD) listOf("--from", from) else emptyList()
        return listOf("--ui", "machine", "--yes", "--mode", mode.mode) + extras + "--no-launch" + source
    }

    private companion object {
        /** The script's `progress` once the package is there and its installation begins. */
        const val INSTALL_PERCENT = 50
    }
}
