package com.limelight.shell.xbox

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.platform.ShellText
import com.limelight.shell.screens.ConsoleRow
import com.limelight.shell.ui.LiveEntry
import com.limelight.shell.ui.LocalRowPicker
import com.limelight.shell.ui.Reading
import com.limelight.shell.ui.RowPopup
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.xbox.CloudServers
import com.limelight.xbox.XboxServers
import java.util.Locale

/** The row's key. Not a setting of the file: the choice is kept for each account ([com.limelight.xbox.XboxPrefs.server]). */
internal const val SERVER = "xbox_server"

/** Where the service's server [name] stands, in the app's language [locale]; an unknown one by its own name, made readable. */
internal fun serverName(text: (Int) -> String, locale: Locale, name: String): String {
    val id = name.uppercase()
    PLACES[id]?.let { return text(it) }
    ELSEWHERE[id]?.let { place ->
        val country = Locale("", place.take(2)).getDisplayCountry(locale)
        return if (place.length > 2) "$country, ${place.substring(3)}" else country
    }
    return readable(name)
}

/** "MARSCENTRAL2" as "Mars Central 2". */
private fun readable(name: String): String {
    var rest = name.uppercase()
    val before = ArrayList<String>()
    val after = ArrayDeque<String>()
    Regex("[0-9]+$").find(rest)?.value?.let { after.addFirst(it); rest = rest.removeSuffix(it) }
    while (true) after.addFirst(WAYS.firstOrNull { rest.length > it.length && rest.endsWith(it) }?.also { rest = rest.removeSuffix(it) } ?: break)
    while (true) before += WAYS.firstOrNull { rest.length > it.length && rest.startsWith(it) }?.also { rest = rest.removePrefix(it) } ?: break
    return (before + rest + after).joinToString(" ") { if (it.length <= 2 || it == "UAE") it else it.lowercase().replaceFirstChar(Char::uppercase) }
}

private val WAYS = listOf("NORTH", "SOUTH", "EAST", "WEST", "CENTRAL")

/** Azure's other regions, which the cloud may use one day or did: the country, and the city where a country has several. */
private val ELSEWHERE = mapOf( // l10n-ignore
    "NORTHEUROPE" to "IE", "UKWEST" to "GB Cardiff", "FRANCECENTRAL" to "FR Paris", "FRANCESOUTH" to "FR Marseille", "GERMANYWESTCENTRAL" to "DE Frankfurt", "GERMANYNORTH" to "DE Berlin", // l10n-ignore
    "SWITZERLANDNORTH" to "CH Zürich", "SWITZERLANDWEST" to "CH Genève", "NORWAYEAST" to "NO Oslo", "NORWAYWEST" to "NO Stavanger", "SWEDENSOUTH" to "SE Malmö", "DENMARKEAST" to "DK", // l10n-ignore
    "POLANDCENTRAL" to "PL", "ITALYNORTH" to "IT", "SPAINCENTRAL" to "ES", "AUSTRIAEAST" to "AT", "BELGIUMCENTRAL" to "BE", "CANADACENTRAL" to "CA Toronto", "CANADAEAST" to "CA Québec", // l10n-ignore
    "BRAZILSOUTHEAST" to "BR Rio de Janeiro", "JAPANWEST" to "JP Osaka", "KOREASOUTH" to "KR Busan", "EASTASIA" to "HK", "SOUTHEASTASIA" to "SG", "WESTINDIA" to "IN Mumbai", // l10n-ignore
    "INDONESIACENTRAL" to "ID", "MALAYSIAWEST" to "MY", "TAIWANNORTH" to "TW", "NEWZEALANDNORTH" to "NZ", "AUSTRALIACENTRAL" to "AU Canberra", "UAENORTH" to "AE Dubai", // l10n-ignore
    "UAECENTRAL" to "AE Abu Dhabi", "QATARCENTRAL" to "QA", "ISRAELCENTRAL" to "IL", "SOUTHAFRICANORTH" to "ZA Johannesburg", "SOUTHAFRICAWEST" to "ZA Cape Town", // l10n-ignore
)

private fun ShellText.server(name: String): String = serverName(::getString, configuration.locales[0], name)

private val PLACES: Map<String, Int> = mapOf(
    "WESTEUROPE" to R.string.xbox_server_westeurope, "SWEDENCENTRAL" to R.string.xbox_server_swedencentral, "UKSOUTH" to R.string.xbox_server_uksouth,
    "EASTUS" to R.string.xbox_server_eastus, "EASTUS2" to R.string.xbox_server_eastus2, "NORTHCENTRALUS" to R.string.xbox_server_northcentralus,
    "SOUTHCENTRALUS" to R.string.xbox_server_southcentralus, "WESTUS" to R.string.xbox_server_westus, "WESTUS2" to R.string.xbox_server_westus2,
    "WESTUS3" to R.string.xbox_server_westus3, "CENTRALUS" to R.string.xbox_server_centralus, "WESTCENTRALUS" to R.string.xbox_server_westcentralus, "MEXICOCENTRAL" to R.string.xbox_server_mexicocentral, "BRAZILSOUTH" to R.string.xbox_server_brazilsouth,
    "CHILECENTRAL" to R.string.xbox_server_chilecentral, "JAPANEAST" to R.string.xbox_server_japaneast, "KOREACENTRAL" to R.string.xbox_server_koreacentral,
    "CENTRALINDIA" to R.string.xbox_server_centralindia, "SOUTHINDIA" to R.string.xbox_server_southindia, "AUSTRALIAEAST" to R.string.xbox_server_australiaeast,
    "AUSTRALIASOUTHEAST" to R.string.xbox_server_australiasoutheast,
)

private fun reading(res: ShellText, state: CloudServers, server: String?): Reading {
    val silent = res.getString(R.string.xbox_server_silent)
    val ms = server?.let(state.ms::get) ?: if (state.failed) CloudServers.SILENT else null
    return Reading(when (ms) { null -> null; CloudServers.SILENT -> silent; else -> "$ms ms" }, ms == CloudServers.SILENT, listOf(silent, "888 ms")) // l10n-ignore
}

/**
 * The list's entries: Automatic with the server Microsoft gives, the chosen one if it is not offered any more, then every server in the order of [state].
 * While the servers are not known (the login runs, or there is no network) the chosen one stands there alone.
 */
internal fun serverEntries(res: ShellText, state: CloudServers): List<LiveEntry> {
    fun name(server: String) = res.server(server)
    return listOf(LiveEntry(AUTOMATIC, res.getString(R.string.xbox_settings_resolution_auto), state.automatic?.let(::name), reading(res, state, state.automatic))) +
        listOfNotNull(state.chosen?.takeIf { state.gone }?.let { LiveEntry(it, name(it), res.getString(R.string.xbox_server_unavailable), enabled = false) }) +
        state.servers.ifEmpty { listOfNotNull(state.chosen) }.map { LiveEntry(it, name(it), if (it in state.refused) res.getString(R.string.xbox_server_refuses) else null, reading(res, state, it)) }
}

/** What the help says besides: why the chosen server does not play. */
@StringRes
internal fun serverNote(state: CloudServers): Int? = if (state.gone) R.string.xbox_server_gone else if (state.chosen != null && state.chosen in state.refused) R.string.xbox_server_refused else null

/** The row "Server" of the XBOX settings, which opens the list of [servers]. */
@Composable
internal fun serverRow(servers: XboxServers): ConsoleRow {
    val res = textResources()
    val state by servers.state.collectAsStateWithLifecycle()
    val picker = LocalRowPicker.current
    val label = res.getString(R.string.xbox_server)
    val help = res.getString(R.string.xbox_server_help)
    val note = serverNote(state)?.let { res.getString(it, res.server(state.chosen.orEmpty())) }
    // Automatic where the chosen one cannot play: the value is what plays
    val value = state.chosen?.takeIf { note == null }?.let(res::server) ?: res.getString(R.string.xbox_settings_resolution_auto)
    return ConsoleRow(SERVER, Symbols.CLOUD, label, help, listOfNotNull(note, help).joinToString("\n\n"), RowValue.Text(value, reading(res, state, state.plays)) {
        servers.arrange()
        picker?.invoke(RowPopup.Live(label, MOST, state.chosen ?: AUTOMATIC,
            entries = {
                val now by servers.state.collectAsStateWithLifecycle()
                serverEntries(res, now)
            },
            onPick = { servers.choose(it.ifEmpty { null }) }, whileOpen = { servers.opened() }))
    })
}

private const val AUTOMATIC = ""

/** As many as the login lists (19 on 2026-12-28), and Automatic: the card has its height before they are known. */
private const val MOST = 20
