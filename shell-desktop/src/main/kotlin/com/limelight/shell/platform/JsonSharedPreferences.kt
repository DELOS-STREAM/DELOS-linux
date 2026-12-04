package com.limelight.shell.platform

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * DELOS for Linux's [SharedPreferences] (Android's API): one owner-only JSON file per name, written
 * atomically on apply/commit; listeners hear each changed key, as on Android.
 */
class JsonSharedPreferences(private val file: File) : SharedPreferences {
    private val values: MutableMap<String, Any?> = load()
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<OnSharedPreferenceChangeListener>()

    @Synchronized override fun getAll(): Map<String, *> = HashMap(values)
    @Synchronized override fun contains(key: String): Boolean = values.containsKey(key)
    @Synchronized override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
    @Synchronized override fun getInt(key: String, defValue: Int): Int = (values[key] as? Number)?.toInt() ?: defValue
    @Synchronized override fun getLong(key: String, defValue: Long): Long = (values[key] as? Number)?.toLong() ?: defValue
    @Synchronized override fun getFloat(key: String, defValue: Float): Float = (values[key] as? Number)?.toFloat() ?: defValue
    @Synchronized override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    @Suppress("UNCHECKED_CAST")
    @Synchronized override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = (values[key] as? Set<String>)?.toSet() ?: defValues

    override fun edit(): SharedPreferencesEditor = JsonEditor(this)
    override fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) { listeners += listener }
    override fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) { listeners -= listener }

    /**
     * Applies an editor's [changes] (null removes) after [clear], saves, and tells the listeners on the UI thread, as
     * Android does: a null key first when the file was cleared, then each key whose value really changed.
     */
    internal fun commit(changes: Map<String, Any?>, clear: Boolean): Boolean {
        val changed = ArrayList<String?>()
        synchronized(this) {
            if (clear && values.isNotEmpty()) { values.clear(); changed += null }
            for ((k, v) in changes) {
                val before = values[k]
                if (v == null) { if (values.containsKey(k)) { values.remove(k); changed += k } }
                else if (before != v || !values.containsKey(k)) { values[k] = v; changed += k }
            }
            save()
        }
        if (changed.isNotEmpty() && listeners.isNotEmpty()) {
            val tell = Runnable { changed.forEach { key -> listeners.forEach { it.onSharedPreferenceChanged(this, key) } } }
            if (java.awt.EventQueue.isDispatchThread()) tell.run() else java.awt.EventQueue.invokeLater(tell)
        }
        return true
    }

    private fun load(): MutableMap<String, Any?> {
        if (!file.isFile) return HashMap()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return HashMap()
        val out = HashMap<String, Any?>()
        for (key in json.keySet()) {
            val entry = json.getJSONObject(key)
            out[key] = when (entry.getString("t")) {
                "s" -> entry.getString("v")
                "i" -> entry.getInt("v")
                "l" -> entry.getLong("v")
                "f" -> entry.getDouble("v").toFloat()
                "b" -> entry.getBoolean("v")
                "set" -> entry.getJSONArray("v").let { a -> (0 until a.length()).map(a::getString).toSet() }
                else -> null
            }
        }
        return out
    }

    private fun save() {
        val json = JSONObject()
        for ((k, v) in values) {
            val (t, value) = when (v) {
                is String -> "s" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is Boolean -> "b" to v
                is Set<*> -> "set" to JSONArray(v.map { it.toString() })
                else -> continue
            }
            json.put(k, JSONObject().put("t", t).put("v", value))
        }
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        java.io.FileOutputStream(tmp).use { out ->
            out.write(json.toString().toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        runCatching { Files.setPosixFilePermissions(tmp.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

private class JsonEditor(private val prefs: JsonSharedPreferences) : SharedPreferencesEditor {
    private val changes = LinkedHashMap<String, Any?>()
    private var clear = false
    override fun putString(key: String, value: String?) = apply { changes[key] = value }
    override fun putInt(key: String, value: Int) = apply { changes[key] = value }
    override fun putLong(key: String, value: Long) = apply { changes[key] = value }
    override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
    override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
    override fun putStringSet(key: String, values: Set<String>?) = apply { changes[key] = values?.toSet() }
    override fun remove(key: String) = apply { changes[key] = null }
    override fun clear() = apply { clear = true }
    override fun commit(): Boolean = prefs.commit(changes, clear)
    override fun apply() { prefs.commit(changes, clear) }
}
