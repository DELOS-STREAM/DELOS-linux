package com.limelight.shell.ps

import com.limelight.shell.platform.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Legibility
import com.limelight.shell.ui.StatusInks
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.legible
import com.limelight.shell.ui.TunnelColours
import com.limelight.shell.ui.overVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * The blue DELOS theme of the PlayStation mode, whatever the user's palette, in the player's [dark] or light theme. Dark (prototype F):
 * deep navy backgrounds, PlayStation blue as the main color, a lighter blue as the second one. Light (owner, 2026-12-27, prototype
 * `ps-light-proto`): the same hues on a pale blue ground, the blues deep enough to carry white and to read as text.
 */
fun playStationColors(dark: Boolean): DelosColors = if (dark) DARK else LIGHT

/** These colours in the PlayStation side's two blues, without its gold: the Companion Screen's (docs/DUAL_SCREEN.md, "Look"). */
internal fun DelosColors.inPlayStationBlues(): DelosColors = copy(
    accent2Hue = PALE_HUE, accent = PANEL_BLUE, accent2 = PALE_BLUE, accentText = PANEL_BLUE, accent2Text = PALE_BLUE,
    onAccent = Legibility.inkOn(PANEL_BLUE, Color.White, PANEL_INK), onAccent2 = Legibility.markOn(listOf(PANEL_BLUE, PALE_BLUE), Color.White, PANEL_INK),
    fill = PANEL_BLUE, onFill = Legibility.inkOn(PANEL_BLUE, Color.White, PANEL_INK), gradientEnd = PALE_BLUE, progress = PALE_BLUE,
)

/** The second colour of the palette in the dark theme, and the tunnel's glint and calm light. */
private val GOLD = Color(0xFFF7CF78)

private const val PALE_HUE = 205f
private val PALE_BLUE = hsl(PALE_HUE, 100f, 72f)

/** The palette's blue on the Companion Screen's black panel, a little lighter than on the navy. */
private val PANEL_BLUE = hsl(212f, 100f, 62f)
private const val PANEL_INK = 222f

private val DARK = DelosColors(
    dark = true, materialYou = false, baseHue = 220f, accentHue = 212f, accent2Hue = 41f, accent3Hue = 212f,
    bg = hsl(220f, 85f, 7f), bg2 = hsl(218f, 80f, 12f),
    surface = hsl(216f, 60f, 16f, .72f), surface2 = hsl(214f, 62f, 21f, .84f), surface3 = hsl(214f, 58f, 25f, .94f),
    line = hsl(210f, 80f, 75f, .16f), text = hsl(210f, 40f, 97f), text2 = hsl(212f, 45f, 80f), text3 = hsl(214f, 30f, 62f),
    accent = hsl(212f, 100f, 59f), accent2 = GOLD, accent3 = hsl(212f, 60f, 94f),
    onAccent = Color.White,
    glow = hsl(212f, 100f, 58f, .5f),
    scrim = hsl(222f, 80f, 3f, .62f),
    // Orange: a yellow warning would read as the gold
    status = StatusInks(warn = Color(0xFFFF9F5A)),
    // From the blue to the gold a gradient would turn grey half way
    gradientEnd = PALE_BLUE,
    tintHue = 220f,
).legible()

/** The launch tunnel: the theme's blues, and the shades of the scenes (owner, 2026-12-28; prototype `build/loader-proto`). */
internal val PLAYSTATION_TUNNEL = TunnelColours(ground = DARK.bg, body = PALE_BLUE, accent = DARK.accent, calm = GOLD, gain = 1.28f, glints = .46f,
    shades = TunnelColours.Shades(deep = hsl(220f, 90f, 24f), main = hsl(212f, 100f, 59f), accent = hsl(200f, 100f, 70f),
        third = hsl(238f, 90f, 68f), white = Color(.90f, .96f, 1f), glint = GOLD))

private val LIGHT = DelosColors(
    dark = false, materialYou = false, baseHue = 212f, accentHue = 212f, accent2Hue = 41f, accent3Hue = 216f,
    bg = hsl(212f, 78f, 96f), bg2 = hsl(213f, 70f, 91f),
    surface = hsl(212f, 80f, 99f, .76f), surface2 = hsl(212f, 80f, 99.5f, .92f), surface3 = hsl(212f, 70f, 99f, .97f),
    line = hsl(214f, 60f, 30f, .15f), text = hsl(218f, 62f, 12f), text2 = hsl(216f, 36f, 29f), text3 = hsl(214f, 24f, 40f),
    accent = hsl(212f, 100f, 40f), accent2 = Color(0xFFB5851A), accent3 = hsl(216f, 90f, 26f),
    accentText = hsl(212f, 100f, 38f), accent2Text = Color(0xFF5D440E),
    onAccent = Color.White,
    glow = hsl(212f, 100f, 50f, .34f),
    scrim = hsl(213f, 58f, 34f, .3f),
    status = StatusInks(
        online = hsl(150f, 78f, 29f), ok = hsl(150f, 78f, 29f), warn = Color(0xFF9A4300), bad = hsl(3f, 80f, 34f),
        high = Color(0xFF8A5200), over = hsl(3f, 80f, 34f),
    ),
    offEdge = hsl(214f, 24f, 40f), track = hsl(214f, 24f, 40f, .38f).compositeOver(hsl(212f, 70f, 99f)),
    restShadow = Color(0xFF0A2A55),
    gradientEnd = hsl(203f, 100f, 34f),
    tintHue = 222f,
).legible()

/**
 * The statistics overlays' colours in a PlayStation stream: the PlayStation theme on a calmer plate, the same deep background
 * with a quarter of the navy's saturation (owner, 2026-12-06: the navy plate read too blue over the game). Over the video, so always dark.
 */
fun playStationStatsColors(): DelosColors = playStationColors(dark = true).copy(bg = hsl(220f, 25f, 7f)).overVideo()

/** A paired console as the shell lists it. */
data class PsConsole(val id: String, val name: String, val address: String, val console: PsRegisteredConsole)

/**
 * The consoles registered with DELOS (pairing result plus where it was found). The registration key and the morning are
 * credentials; they are kept in the app's private preferences for now [Keystore-backed storage is a follow-up step of #25].
 * Consoles paired on the debug bench are picked up once.
 */
class PsConsoleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE)
    private val bench = context.applicationContext.getSharedPreferences("ps_debug", Context.MODE_PRIVATE)
    private val flow = MutableStateFlow(load())
    val consoles: StateFlow<List<PsConsole>> get() = flow

    /** The PSN account id (base64) of the last sign-in, reused for the next pairing. */
    var accountId: String?
        get() = prefs.getString("account", null) ?: bench.getString("account", null)
        set(value) { prefs.edit().putString("account", value).apply() }

    fun add(name: String, address: String, console: PsRegisteredConsole) {
        val id = PsHexId.of(console.mac)
        val next = flow.value.filter { it.id != id } + PsConsole(id, name, address, console)
        save(next)
    }

    /** Removes the console immediately and returns the undo action for the toast. */
    fun remove(id: String): (() -> Unit)? {
        val before = flow.value
        val index = before.indexOfFirst { it.id == id }
        if (index < 0) return null
        val removed = before[index]
        save(before.toMutableList().apply { removeAt(index) })
        return {
            val current = flow.value
            // A newly paired registration for the same console takes precedence.
            if (current.none { it.id == id }) {
                save(current.toMutableList().apply { add(index.coerceAtMost(size), removed) })
            }
        }
    }

    /** Names the console [id] in DELOS; a blank name goes back to the console's own name (its nickname from pairing). */
    fun rename(id: String, name: String) = save(flow.value.map { c ->
        if (c.id != id) c else c.copy(name = name.trim().ifEmpty { c.console.nickname ?: c.name })
    })

    /** The console [id] answered from [address] (another network interface, a new lease): it is found there from now on. */
    fun moved(id: String, address: String) {
        if (flow.value.none { it.id == id && it.address != address }) return
        save(flow.value.map { c -> if (c.id != id) c else c.copy(address = address) })
    }

    private fun save(list: List<PsConsole>) {
        val enc = Base64.getEncoder()
        val array = JSONArray()
        for (c in list) array.put(JSONObject().put("id", c.id).put("name", c.name).put("address", c.address).put("target", c.console.target.name)
            .put("regist", enc.encodeToString(c.console.registKey)).put("morning", enc.encodeToString(c.console.morning)).put("mac", enc.encodeToString(c.console.mac))
            .put("nickname", c.console.nickname ?: JSONObject.NULL)
            .put("keyType", c.console.keyType ?: JSONObject.NULL))
        prefs.edit().putString("list", array.toString()).apply()
        flow.value = list
    }

    private fun load(): List<PsConsole> {
        val dec = Base64.getDecoder()
        val text = prefs.getString("list", null)
        if (text == null) {
            // A console paired on the debug bench before the shell could pair one
            val address = bench.getString("address", null) ?: return emptyList()
            val target = runCatching { PsTarget.valueOf(bench.getString("target", "")!!) }.getOrNull() ?: return emptyList()
            val console = PsRegisteredConsole(target, dec.decode(bench.getString("regist", "")), dec.decode(bench.getString("morning", "")),
                dec.decode(bench.getString("mac", "")), bench.getString("nickname", null), null)
            return listOf(PsConsole(PsHexId.of(console.mac), console.nickname ?: "PlayStation", address, console))
        }
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                PsConsole(o.getString("id"), o.getString("name"), o.getString("address"), PsRegisteredConsole(
                    PsTarget.valueOf(o.getString("target")), dec.decode(o.getString("regist")), dec.decode(o.getString("morning")),
                    dec.decode(o.getString("mac")),
                    if (o.has("nickname") && o.isNull("nickname")) null else o.optString("nickname", o.getString("name")),
                    if (o.isNull("keyType")) null else o.getInt("keyType")))
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        @Volatile private var instance: PsConsoleStore? = null
        fun get(context: Context): PsConsoleStore = instance ?: synchronized(this) { instance ?: PsConsoleStore(context).also { instance = it } }
    }
}

internal object PsHexId {
    fun of(mac: ByteArray): String = mac.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
