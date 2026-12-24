package com.limelight.shell.companion

import androidx.compose.runtime.Immutable
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc

/*
 * The data and the pure decisions behind the PC pages of the companion (docs/DUAL_SCREEN.md, "PC and library pages"): what the page of a PC knows, which facts
 * it lists in which order, which touch buttons it offers for which status. No Compose and no resources here, so every rule is tested (CompanionPcPageTest);
 * [CompanionPcPage] draws the result and [PublishCompanionPc] hands it to the shell.
 */

/** How a PC is doing, as the PC screens of the main panel word it: online, asleep (offline but with a MAC address, so it can be woken) or offline. */
internal enum class PcStatus { ONLINE, ASLEEP, OFFLINE }

/** The streaming host software, as far as the host's own answers tell it. */
internal enum class HostSoftware { VIBEPOLLO, GEFORCE, SUNSHINE }

/** The screen a PC's page is published for: it decides the buttons (the library knows no default PC). */
internal enum class PcContext { START, DEVICES, PAIR, HOME }

/**
 * What the page of one PC knows, taken from what the shell already has (the PC snapshot, the library of the active PC, the stored link tests): nothing is
 * queried for it. What the app does not know stays null and is not shown.
 */
@Immutable
internal data class PcCardData(
    val uuid: String,
    val name: String,
    /** The name the PC reports itself. */
    val serverName: String,
    val status: PcStatus,
    /** A MAC address is saved: Wake-on-LAN is possible. */
    val canWake: Boolean,
    /** Whether this is the default PC; null where the screen does not know (the library). */
    val isDefault: Boolean?,
    val connected: Boolean,
    val software: HostSoftware?,
    /** The number of applications the library of this PC has, null when the shell holds no library of it. */
    val apps: Int?,
    /** The host says a game runs. */
    val busy: Boolean,
    /** The name of that game when the library knows it. */
    val runningGame: String?,
    /** What the last link test over this network found, in kbit/s; null without one. */
    val linkKbps: Int? = null,
) {
    val online: Boolean get() = status == PcStatus.ONLINE
}

/** The facts of an online PC's page in the order they are shown. */
internal enum class PcFactKind { SESSION, HOST, LIBRARY, LINK, DEFAULT, WAKE, HOST_NAME }

/** The touch buttons of a PC's page. */
internal enum class PcActionKind { LIBRARY, WAKE, SEARCH, RENAME, DEFAULT_ON, DEFAULT_OFF }

internal object PcCard {
    /** Two rows of three. */
    const val FACTS = 6

    fun status(pc: Pc): PcStatus = if (pc.online) PcStatus.ONLINE else if (pc.canWake) PcStatus.ASLEEP else PcStatus.OFFLINE

    /**
     * The host software from what the host's last /serverinfo said: GeForce Experience announces itself, a Vibepollo advertises its PyroWave fields to a
     * paired client, anything else that answered is Sunshine or built on it. Null for a PC that does not answer: nothing is asserted about it.
     */
    fun software(pc: Pc): HostSoftware? {
        if (!pc.online) return null
        val details: ComputerDetails = pc.details
        val pyro = details.pyroWave
        return when {
            details.nvidiaServer -> HostSoftware.GEFORCE
            pyro != null && (pyro.wireBudgetVersion > 0 || pyro.udpProbeVersion > 0 || pyro.udpHandshakeVersion > 0) -> HostSoftware.VIBEPOLLO
            else -> HostSoftware.SUNSHINE
        }
    }

    /** The page of [pc]; [library] is the library the shell holds (of the active PC), the source of the application count and the running game's name. */
    fun of(pc: Pc, defaultUuid: String?, library: Library, defaultKnown: Boolean = true, linkKbps: Int? = null): PcCardData {
        val ready = (library as? Library.Ready)?.takeIf { it.pc.uuid == pc.uuid }
        val libraryPc = when (library) {
            is Library.Ready -> library.pc
            is Library.Offline -> library.pc
            else -> null
        }
        return PcCardData(
            uuid = pc.uuid,
            name = pc.name,
            serverName = pc.serverName,
            status = status(pc),
            canWake = pc.canWake,
            isDefault = if (defaultKnown) pc.uuid == defaultUuid else null,
            connected = pc.online && libraryPc?.uuid == pc.uuid,
            software = software(pc),
            apps = ready?.apps?.size,
            busy = pc.online && pc.runningGameId != 0,
            runningGame = if (pc.online) ready?.apps?.firstOrNull { it.running }?.name else null,
            linkKbps = linkKbps,
        )
    }

    /** The facts of the page: only the ones the app knows, the most telling first, [FACTS] at most. The host name only when the user named the PC differently. */
    fun facts(d: PcCardData): List<PcFactKind> = PcFactKind.entries.filter { kind ->
        when (kind) {
            PcFactKind.SESSION -> d.online
            PcFactKind.HOST -> d.software != null
            PcFactKind.LIBRARY -> d.apps != null
            PcFactKind.LINK -> d.linkKbps != null
            PcFactKind.DEFAULT -> d.isDefault != null
            PcFactKind.WAKE -> true
            PcFactKind.HOST_NAME -> d.serverName.isNotBlank() && d.serverName != d.name
        }
    }.take(FACTS)

    /**
     * The buttons of the page: the way into the PC first (Library when it is online, Wake when it is offline with a MAC, else Search: no fake wake), Rename and,
     * where the main screen has a default PC, Set or Clear default. Unpairing and removing stay in the main screen's menu: a touch must not do them by accident.
     */
    fun actions(d: PcCardData, context: PcContext): List<PcActionKind> = buildList {
        add(if (d.online) PcActionKind.LIBRARY else if (d.canWake) PcActionKind.WAKE else PcActionKind.SEARCH)
        add(PcActionKind.RENAME)
        if (context != PcContext.HOME && d.online) add(if (d.isDefault == true) PcActionKind.DEFAULT_OFF else PcActionKind.DEFAULT_ON)
    }
}
