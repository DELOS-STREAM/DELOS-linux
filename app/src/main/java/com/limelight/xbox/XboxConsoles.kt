package com.limelight.xbox

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What DELOS knows about whether a console can be played now. */
internal enum class XboxStatus {
    ON,

    /** In its sleep mode: DELOS can wake it. */
    ASLEEP,

    /** Shut down: only its button turns it on. */
    OFF,

    /** Not connected to the XBOX service, or its remote features are off: the last list left it out, or a start said so. */
    UNREACHABLE,

    /** Not asked yet, or a state the service does not name. */
    UNKNOWN;

    companion object {
        /** The service's `powerState` (4.1). */
        fun of(power: String): XboxStatus = when (power) {
            "On" -> ON
            "ConnectedStandby" -> ASLEEP
            "Off" -> OFF
            else -> UNKNOWN
        }
    }
}

/** What the service warns about on a console (4.1). */
internal enum class XboxWarning { WIRELESS, AWAY }

/** A console the player put on the start screen. [id] and [name] are personal: shown, never logged. */
internal class XboxKept(val id: String, val name: String, val type: String) {
    override fun equals(other: Any?) = other is XboxKept && id == other.id && name == other.name && type == other.type
    override fun hashCode() = id.hashCode()

    /** Everything about it that may be logged. */
    override fun toString() = type
}

/** A kept console as the start screen shows it. */
internal class XboxEntry(val console: XboxKept, val status: XboxStatus, val warnings: Set<XboxWarning>) {
    val id get() = console.id
    val name get() = console.name
    val model get() = xboxModel(console.type)
}

/** The product name of a `consoleType` (4.1); the family's name for one DELOS does not know. Names are not translated. */
internal fun xboxModel(type: String): String = when (type) {
    "XboxSeriesX" -> "XBOX Series X"
    "XboxSeriesS" -> "XBOX Series S"
    "XboxOneX" -> "XBOX One X"
    "XboxOneS" -> "XBOX One S"
    "XboxOne" -> "XBOX One"
    else -> "XBOX"
}

internal val XboxConsole.warnings: Set<XboxWarning>
    get() = buildSet { if (wirelessWarning) add(XboxWarning.WIRELESS); if (awayWarning) add(XboxWarning.AWAY) }

/** [kept] with what the last list ([listed]; null: none yet) says of them; [unreachable]: consoles a start did not reach since. */
internal fun xboxEntries(kept: List<XboxKept>, listed: List<XboxConsole>?, unreachable: Set<String>): List<XboxEntry> = kept.map { console ->
    val now = listed?.firstOrNull { it.id == console.id }
    XboxEntry(console, when {
        listed == null -> XboxStatus.UNKNOWN
        now == null || console.id in unreachable -> XboxStatus.UNREACHABLE
        else -> XboxStatus.of(now.power)
    }, now?.warnings.orEmpty())
}

/**
 * The consoles the player put on the start screen, in his order, so that they are there before Microsoft's list is. They live in the same
 * private file as the sign-in, which no backup holds, and go with it.
 */
internal class XboxConsoleStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("xbox", Context.MODE_PRIVATE))

    private val flow = MutableStateFlow(load())
    val consoles: StateFlow<List<XboxKept>> get() = flow

    /** Adds [console] at the end; one that is there stays where it is. */
    fun add(console: XboxConsole) {
        if (flow.value.none { it.id == console.id }) save(flow.value + console.kept())
    }

    /** The consoles are those of [account] ([XboxStore.account]) from now on: another one's leave the start screen. */
    fun belongTo(account: String?) {
        val owner = prefs.getString(OWNER, null)
        if (account == null || account == owner) return
        if (owner != null && flow.value.isNotEmpty()) save(emptyList())
        prefs.edit().putString(OWNER, account).apply()
    }

    /** Takes a console off the start screen; the returned function puts it back where it was. */
    fun remove(id: String): () -> Unit {
        val index = flow.value.indexOfFirst { it.id == id }
        if (index < 0) return {}
        val gone = flow.value[index]
        save(flow.value - gone)
        return { if (flow.value.none { it.id == id }) save(flow.value.toMutableList().apply { add(index.coerceAtMost(size), gone) }) }
    }

    /** Takes all of them off; the returned function puts them back, unless others were added since. */
    fun clear(): () -> Unit {
        val gone = flow.value
        save(emptyList())
        prefs.edit().remove(OWNER).apply()
        return { if (flow.value.isEmpty()) save(gone) }
    }

    /** A new list from the service: a console renamed on the console itself has its new name here too. */
    fun update(listed: List<XboxConsole>) {
        val next = flow.value.map { old -> listed.firstOrNull { it.id == old.id }?.kept() ?: old }
        if (next != flow.value) save(next)
    }

    private fun XboxConsole.kept() = XboxKept(id, name, type)

    private fun save(list: List<XboxKept>) {
        val array = JsonArray()
        for (c in list) array.add(json("id" to c.id, "name" to c.name, "type" to c.type))
        prefs.edit().putString(KEY, array.toString()).apply()
        flow.value = list
    }

    private fun load(): List<XboxKept> = runCatching {
        JsonParser.parseString(prefs.getString(KEY, null) ?: return emptyList()).asJsonArray.map { it.asJsonObject }
            .map { XboxKept(it.text("id")!!, it.text("name")!!, it.text("type")!!) }
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY = "consoles"
        const val OWNER = "consoles_account"
    }
}
