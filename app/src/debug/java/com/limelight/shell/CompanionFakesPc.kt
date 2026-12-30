package com.limelight.shell

import android.util.Log
import com.limelight.shell.companion.CodePage
import com.limelight.shell.companion.CompanionHostLine
import com.limelight.shell.companion.CompanionPage
import com.limelight.shell.companion.CompanionState
import com.limelight.shell.companion.ConsoleCallbacks
import com.limelight.shell.companion.ConsoleCardData
import com.limelight.shell.companion.ConsolePage
import com.limelight.shell.companion.HostSoftware
import com.limelight.shell.companion.LibraryNotice
import com.limelight.shell.companion.LibraryNoticePage
import com.limelight.shell.companion.PairHostPage
import com.limelight.shell.companion.PairInfo
import com.limelight.shell.companion.PairInfoPage
import com.limelight.shell.companion.PairResultPage
import com.limelight.shell.companion.PcCallbacks
import com.limelight.shell.companion.PcCardData
import com.limelight.shell.companion.PcContext
import com.limelight.shell.companion.PcPage
import com.limelight.shell.companion.PcStatus
import com.limelight.shell.companion.PinPage
import com.limelight.shell.companion.ShellContext

/**
 * Debug builds only: made-up companion states of the PC screens and the library states (`--es companion_fake <name>` / `--es preview_state <name>`):
 * `start_online`, `start_plain`, `start_asleep`, `start_offline`, `devices`, `worst_pc`, `pair_list`, `pair_offline`, `pair_address`, `pair_search`, `pair_pin`,
 * `pair_code`, `pair_result`, `home_offline`, `home_empty`, `home_loading`, `home_no_pc`, `ps_console`, `ps4_console` (the other PlayStation pages come from the
 * real screens: `preview_screen pair_ps` and `ps_settings` with a second display). The buttons log what they would run (`adb logcat -s CompanionPreview`); nothing reaches a PC.
 */
internal object CompanionFakesPc {
    private fun log(what: String): () -> Unit = { Log.i("CompanionPreview", what) }

    private val calls = PcCallbacks(
        connect = log("connect (Library)"), wake = log("wake"), rescan = log("rescan (Search)"), rename = log("rename"),
        setDefault = log("setDefault"), clearDefault = log("setDefault(null)"),
    )

    private val online = PcCardData(
        uuid = "gaming-pc-7c2a", name = "GAMING-PC", serverName = "GAMING-PC", status = PcStatus.ONLINE, canWake = true, isDefault = true, connected = true,
        software = HostSoftware.VIBEPOLLO, apps = 48, busy = true, runningGame = "Asterfall", linkKbps = 460_000,
    )
    private val asleep = PcCardData(
        uuid = "living-room-pc-1f09", name = "LIVING-ROOM-PC", serverName = "LIVING-ROOM-PC", status = PcStatus.ASLEEP, canWake = true, isDefault = false, connected = false,
        software = null, apps = 31, busy = false, runningGame = null,
    )
    private val offline = PcCardData(
        uuid = "attic-pc-93bd", name = "ATTIC-PC", serverName = "ATTIC-PC", status = PcStatus.OFFLINE, canWake = false, isDefault = false, connected = false,
        software = null, apps = null, busy = false, runningGame = null,
    )
    private val worst = online.copy(
        uuid = "worst-pc-7c2a", name = "The extraordinarily long living-room gaming workstation for the entire household and all our shared adventures \u2014 primary desktop PC",
        serverName = "DESKTOP-9KQ2L7M",
    )

    private fun shell(page: CompanionPage, side: com.limelight.shell.side.PlatformSide = com.limelight.shell.side.PlatformSide.PC): CompanionState =
        CompanionState.Shell("GAMING-PC", listOf(page), ShellContext(CompanionHostLine("GAMING-PC", "Online", "Asterfall"), welcome = false, side = side))

    private fun pc(data: PcCardData, context: PcContext = PcContext.START) = shell(PcPage(data, context, calls))

    private val console = ConsoleCardData("02000000", "PS5-Obyvak", ps5 = true, resolution = "1080p", fps = "60 FPS", codec = "HEVC", hdr = true, internet = false)
    private val consoleCalls = ConsoleCallbacks(play = log("play"), settings = log("settings"), rename = log("rename"))

    fun state(name: String): CompanionState? = when (name) {
        "start_online" -> pc(online)
        "start_plain" -> pc(online.copy(apps = null, busy = false, runningGame = null, linkKbps = null, connected = false, isDefault = false))
        "start_asleep" -> pc(asleep)
        "start_offline" -> pc(offline)
        "devices" -> pc(online.copy(serverName = "DESKTOP-9KQ2L7M", isDefault = false), PcContext.DEVICES)
        "worst_pc" -> pc(worst, PcContext.DEVICES)
        "pair_list" -> shell(PairHostPage("living-room-pc-1f09", "LIVING-ROOM-PC", online = true, onPin = log("pair(pc, screen)"), onCode = log("pairWithCode(pc, screen)")))
        "pair_offline" -> shell(PairHostPage("living-room-pc-1f09", "LIVING-ROOM-PC", online = false, onPin = log("pair(pc, screen)"), onCode = log("pairWithCode(pc, screen)")))
        "pair_address" -> shell(PairInfoPage(PairInfo.ADDRESS, log("addByAddress(screen)")))
        "pair_search" -> shell(PairInfoPage(PairInfo.SEARCH, log("rescan")))
        "pair_pin" -> shell(PinPage("living-room-pc-1f09", "LIVING-ROOM-PC", "4826", log("cancel pairing")))
        "pair_code" -> shell(CodePage("living-room-pc-1f09", "LIVING-ROOM-PC", log("cancel pairing")))
        "pair_result" -> shell(PairResultPage("living-room-pc-1f09", "LIVING-ROOM-PC", log("paired(uuid) (Open library)"), log("navigate(back) (Back to hosts)")))
        "home_offline" -> pc(asleep, PcContext.HOME)
        "home_empty" -> shell(LibraryNoticePage(LibraryNotice.EMPTY, log("connect (Reconnect PC)"), log("navigate(Devices) (PC details)")))
        "home_loading" -> shell(LibraryNoticePage(LibraryNotice.LOADING, {}, log("navigate(Start) (Back to PCs)")))
        "home_no_pc" -> shell(LibraryNoticePage(LibraryNotice.NO_PC, {}, log("navigate(Start) (Back to PCs)")))
        "ps_console" -> shell(ConsolePage(console, consoleCalls), side = com.limelight.shell.side.PlatformSide.PLAYSTATION)
        "xbox_console" -> shell(com.limelight.shell.companion.XboxConsolePage("demo-living", "Obývák", com.limelight.shell.ui.Symbols.CONSOLE_XBOX, "XBOX Series X", "Zapnutá", online = true, listOf(
            com.limelight.shell.companion.CompanionAction("Hrát", com.limelight.shell.ui.Symbols.PLAY_ARROW, {}, primary = true),
            com.limelight.shell.companion.CompanionAction("Nastavení", com.limelight.shell.ui.Symbols.SETTINGS, {}),
            com.limelight.shell.companion.CompanionAction("Přejmenovat", com.limelight.shell.ui.Symbols.EDIT, {}))), side = com.limelight.shell.side.PlatformSide.XBOX)
        "xbox_card" -> shell(com.limelight.shell.companion.XboxCardPage(XboxFakes("ready").player.value!!), side = com.limelight.shell.side.PlatformSide.XBOX)
        "xbox_step" -> shell(com.limelight.shell.companion.XboxStepPage("Konzole neodpovídá", "Ložnice není připojená ke službám XBOX, nebo má vypnuté vzdálené funkce.", com.limelight.shell.ui.Symbols.SENTIMENT_DISSATISFIED,
            listOf(com.limelight.shell.companion.CompanionAction("Zkusit znovu", com.limelight.shell.ui.Symbols.REFRESH, {}, primary = true))), side = com.limelight.shell.side.PlatformSide.XBOX)
        "ps4_console" -> shell(ConsolePage(ConsoleCardData("02000001", "PS4-Pro", ps5 = false, resolution = "720p", fps = "60 FPS", codec = "H.264", hdr = false, internet = null), consoleCalls), side = com.limelight.shell.side.PlatformSide.PLAYSTATION)
        else -> null
    }
}
