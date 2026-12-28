package com.limelight.online

import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.SharedPreferencesEditor
import java.util.Base64

/** Seals an account's tokens at rest: [seal] gives bytes only [open] can read back; both throw when the key is not usable. */
interface TokenSeal {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * One text kept sealed under [key] in [prefs] (an app-private file outside every backup), never as plain text. The owner decides what a
 * record that cannot be read or sealed means; for a sign-in it is "signed out". Not thread-safe: the owner guards it with its own lock.
 */
class SealedRecord(private val prefs: SharedPreferences, private val key: String, private val seal: () -> TokenSeal) {
    /** Whether a record is there (it may still prove unreadable). */
    val kept: Boolean get() = prefs.contains(key)

    /** The kept text, or null without one; throws when it cannot be read. */
    fun open(): String? =
        prefs.getString(key, null)?.let { String(seal().open(Base64.getDecoder().decode(it)), Charsets.UTF_8) }

    /** Puts [text] sealed into [edit]; throws, with [edit] untouched, when the key is not usable. */
    fun put(edit: SharedPreferencesEditor, text: String) {
        val sealed = Base64.getEncoder().encodeToString(seal().seal(text.toByteArray(Charsets.UTF_8)))
        edit.putString(key, sealed)
    }

    fun remove(edit: SharedPreferencesEditor) {
        edit.remove(key)
    }
}
