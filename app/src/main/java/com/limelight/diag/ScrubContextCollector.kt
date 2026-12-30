package com.limelight.diag

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.shell.data.ProfileStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The system's own identifiers and names of the device ([systemScrubValues]): the Android id and the device name on Android. */
internal class ScrubSystemValues(val identifiers: List<String>, val names: List<String>)

/**
 * Gathers the values [LogScrubber] must remove by value: the PCs in the stored list (their own names, the names
 * given in Delos, their addresses), the profile names, this install's client id, the stored API key, and the
 * PlayStation consoles (names, addresses, MAC, registration key, RP key), the PSN account id and the XBOX consoles. Called at
 * export time, on a worker thread, so a PC added or renamed a minute ago is covered.
 */
object ScrubContextCollector {
    fun collect(context: Context): ScrubContext {
        val app = context.applicationContext
        val pcNames = LinkedHashSet<String>()
        val hosts = LinkedHashSet<String>()
        val identifiers = LinkedHashSet<String>()
        val names = LinkedHashSet<String>()
        val secrets = LinkedHashSet<String>()

        runCatching {
            val database = ComputerDatabaseManager(app)
            try {
                database.allComputers.forEach { pc ->
                    pc.name?.let(pcNames::add)
                    pc.uuid?.let(identifiers::add)
                    pc.macAddress?.let(hosts::add)
                    listOf(pc.localAddress, pc.remoteAddress, pc.manualAddress, pc.ipv6Address).forEach { tuple -> tuple?.address?.let(hosts::add) }
                }
            } finally {
                database.close()
            }
        }

        val defaults = PreferenceManager.getDefaultSharedPreferences(app)
        defaults.getString("sgdb_api_key", null)?.let(secrets::add)
        runCatching {
            val profiles = JSONArray(defaults.getString("ui_profiles", "[]"))
            for (i in 0 until profiles.length()) {
                val profile = profiles.getJSONObject(i)
                names += profile.optString("name")
                identifiers += profile.optString("id")
                // The names given to PCs in Delos live in each profile's own preferences
                app.getSharedPreferences("ui_profile_${profile.optString("id")}", Context.MODE_PRIVATE).all
                    .filterKeys { it.startsWith("ui_pc_name_") }.values.forEach { (it as? String)?.let(pcNames::add) }
            }
        }
        ProfileStore.currentSettings(app).all.filterKeys { it.startsWith("ui_pc_name_") }.values.forEach { (it as? String)?.let(pcNames::add) }

        // The PlayStation consoles (shell/ps/PsShell.kt, PsConsoleStore) and the PSN account: read from the stored values, not the store's cache
        val decoder = java.util.Base64.getDecoder()
        fun bytes(base64: String?) = base64?.takeIf { it.isNotBlank() }?.let { runCatching { decoder.decode(it) }.getOrNull() }
        fun hex(data: ByteArray, separator: String = "") = data.joinToString(separator) { "%02x".format(it.toInt() and 0xFF) }
        for (file in listOf("ps_consoles", "ps_debug")) {
            val ps = app.getSharedPreferences(file, Context.MODE_PRIVATE)
            ps.getString("account", null)?.takeIf { it.isNotBlank() }?.let { account ->
                identifiers += account
                bytes(account)?.let { raw ->
                    identifiers += hex(raw)
                    if (raw.size == 8) identifiers += java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).long.toULong().toString()
                }
            }
            val consoles = runCatching { JSONArray(ps.getString("list", null) ?: "[]") }.getOrDefault(JSONArray())
            // The debug bench (ps_debug) keeps one console as top-level values
            val entries = (0 until consoles.length()).map { consoles.getJSONObject(it) } +
                listOfNotNull(ps.getString("regist", null)?.let { JSONObject(ps.all.mapValues { (_, v) -> v?.toString() }) })
            for (o in entries) {
                listOf("name", "nickname").forEach { key -> o.optString(key).takeIf { it.isNotBlank() }?.let(pcNames::add) }
                o.optString("address").takeIf { it.isNotBlank() }?.let(hosts::add)
                o.optString("id").takeIf { it.isNotBlank() }?.let(identifiers::add)
                bytes(o.optString("mac"))?.let { identifiers += hex(it); hosts += hex(it, ":") }
                bytes(o.optString("regist"))?.let { raw ->
                    secrets += o.optString("regist")
                    secrets += hex(raw)
                    String(raw, Charsets.US_ASCII).trim { it <= ' ' }.takeIf { t -> t.length >= 4 && t.all { it in ' '..'~' } }?.let(secrets::add)
                }
                bytes(o.optString("morning"))?.let { raw -> secrets += o.optString("morning"); secrets += hex(raw) }
            }
        }

        // The XBOX consoles on the start screen (XboxConsoleStore); a release has none
        runCatching {
            val consoles = JSONArray(app.getSharedPreferences("xbox", Context.MODE_PRIVATE).getString("consoles", null) ?: "[]")
            for (i in 0 until consoles.length()) {
                listOf("name", "own").forEach { key -> pcNames += consoles.getJSONObject(i).optString(key) }
                identifiers += consoles.getJSONObject(i).optString("id")
            }
        }

        runCatching { File(app.filesDir, "uniqueid").bufferedReader().use { it.readText().trim() } }.getOrNull()?.let(identifiers::add)
        val system = systemScrubValues(app)
        identifiers += system.identifiers
        names += system.names

        return ScrubContext(
            pcNames = pcNames.filter { it.isNotBlank() },
            hostAddresses = hosts.filter { it.isNotBlank() },
            names = names.filter { it.isNotBlank() },
            identifiers = identifiers.filter { it.isNotBlank() },
            secrets = secrets.filter { it.isNotBlank() },
        )
    }
}
