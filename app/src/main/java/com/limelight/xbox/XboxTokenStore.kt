package com.limelight.xbox

import com.limelight.online.SealedRecord
import com.limelight.online.TokenSeal
import com.limelight.online.platformSeal
import com.limelight.shell.platform.Context
import java.util.UUID

/** What stays on the device between starts (2.5): the refresh token, sealed. The profile has a store of its own ([XboxProfileCache]). */
internal interface XboxStore {
    /** The kept refresh token; null when signed out. */
    var refreshToken: String?
    /** A session the service was not yet told to end, as host and path (5.6): ended at the next start. */
    var pendingSession: String?
    /** Stands for the signed-in account where something of DELOS's own is kept per account: a hash, not its id. Null when signed out or not known yet. */
    var account: String?
    /** The cloud's server that account chose, by the service's name for it; null: the service's default. */
    var server: String?
    /** A random id of this installation, sent on the message channel (8.1). */
    val installId: String
}

/**
 * [XboxStore] in the app's private preferences, which every backup leaves out. The refresh token is sealed by the platform (Android: a
 * Keystore key of its own); a record that cannot be sealed or read counts as signed out, never as plain text.
 */
internal class XboxTokenStore(private val context: Context, private val log: XboxLog, seal: (() -> TokenSeal)? = null) : XboxStore {
    private val prefs = context.applicationContext.getSharedPreferences("xbox", Context.MODE_PRIVATE)
    private val record = SealedRecord(prefs, "sealed", seal ?: { platformSeal(context.applicationContext, "xbox_tokens") })

    override var refreshToken: String?
        @Synchronized get() = runCatching { record.open() }
            .onFailure { log.line("the kept sign-in cannot be read: signed out (${it.javaClass.simpleName})"); forget() }
            .getOrNull()?.also { log.hide(it) }
        @Synchronized set(value) {
            if (value == null) { forget(); return }
            log.hide(value)
            val edit = prefs.edit()
            runCatching { record.put(edit, value) }
                .onSuccess { edit.apply() }
                .onFailure { log.line("the sign-in cannot be sealed: not kept (${it.javaClass.simpleName})"); forget() }
        }

    private fun forget() = prefs.edit().also(record::remove).remove("account").apply()

    override var account: String?
        get() = prefs.getString("account", null)
        set(value) { if (value != account) prefs.edit().putString("account", value).apply() }

    private val settings by lazy { XboxPrefs.prefs(context) }
    override var server: String?
        get() = XboxPrefs.server(settings, account)
        set(value) = XboxPrefs.setServer(settings, account, value)

    override var pendingSession: String?
        get() = prefs.getString("pending_session", null)
        set(value) { prefs.edit().apply { if (value == null) remove("pending_session") else putString("pending_session", value) }.apply() }

    override val installId: String
        get() = prefs.getString("install_id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("install_id", it).apply() }
}
