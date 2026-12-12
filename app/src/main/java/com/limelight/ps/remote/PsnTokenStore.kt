package com.limelight.ps.remote

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.limelight.ps.PsLog
import com.limelight.shell.platform.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals the token record at rest: [seal] gives bytes only [open] can read back; both throw when the key is not usable. */
interface PsnSeal {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * AES-GCM with a non-exportable key in the Android Keystore. No user authentication: a stream start must not ask for a fingerprint.
 * The sealed form is the IV's length, the IV, then the ciphertext with its tag.
 */
object PsnKeystoreSeal : PsnSeal {
    private const val ALIAS = "delos_psn_tokens"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return generator.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val ivLength = sealed[0].toInt()
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, ivLength)) }
        return cipher.doFinal(sealed, 1 + ivLength, sealed.size - 1 - ivLength)
    }
}

/** Where a PSN session id waits until its leave is confirmed: a crash or a failed leave leaves it for the next start (9.12). */
interface PsnSessionRecord {
    var pendingSession: String?
}

/**
 * What internet play keeps (opt-in: only while it is on): the PSN tokens, sealed with [seal] (Android Keystore; a key that cannot be
 * used counts as signed out, never plain text), which PSN console (duid) each paired console is, and a PSN session not yet left.
 * All in the app's private preferences, excluded from backup.
 */
class PsnTokenStore private constructor(context: Context) : PsnSessionRecord {
    private val prefs = context.applicationContext.getSharedPreferences("ps_psn", Context.MODE_PRIVATE)
    private val signedIn = MutableStateFlow(prefs.contains(SEALED))

    init {
        // Builds before the tokens were sealed kept them as plain preferences: they go
        if (LEGACY.any(prefs::contains)) prefs.edit().apply { LEGACY.forEach { remove(it) } }.apply()
    }

    /** Whether internet play is on: a sign-in is kept. */
    val signedInFlow: StateFlow<Boolean> get() = signedIn

    /** The kept tokens; null without a sign-in, or when the sealed record cannot be read (then it is forgotten). */
    var tokens: PsnTokens?
        @Synchronized get() {
            val sealed = prefs.getString(SEALED, null) ?: return null
            return runCatching { decode(String(seal.open(Base64.decode(sealed, Base64.NO_WRAP)), Charsets.UTF_8)) }
                .onFailure { PsLog.w(TAG, "the kept PSN sign-in cannot be read: signed out (${it.javaClass.simpleName})") }
                .getOrNull() ?: run { forget(); null }
        }
        @Synchronized set(value) {
            if (value == null) { forget(); return }
            val sealed = runCatching { Base64.encodeToString(seal.seal(encode(value).toByteArray(Charsets.UTF_8)), Base64.NO_WRAP) }
                .onFailure { PsLog.w(TAG, "the PSN sign-in cannot be sealed: not kept (${it.javaClass.simpleName})") }
                .getOrNull() ?: run { forget(); return }
            val edit = prefs.edit().putString(SEALED, sealed).putString(ACCOUNT, value.account)
            // Another PSN account has other consoles: the matches of the old one go (they would never work again)
            if (prefs.getString(ACCOUNT, null)?.let { it != value.account } == true) consoleKeys().forEach { edit.remove(it) }
            edit.apply()
            signedIn.value = true
        }

    /** Forgets the tokens only (PSN refused them); the console matches stay for a sign-in with the same account. */
    private fun forget() {
        prefs.edit().remove(SEALED).apply()
        signedIn.value = false
    }

    /**
     * A fresh access token, refreshed first through [refresh] when it is near its end (9.2 step 5); null without a sign-in. A
     * refusal by PSN forgets the tokens; any other failure (no network) keeps them for the next try.
     */
    @Synchronized
    fun validTokens(refresh: (PsnTokens) -> PsnTokens = PsnAuth::refresh): PsnTokens? {
        val t = tokens ?: return null
        if (t.fresh()) return t
        return try { refresh(t).also { tokens = it } }
        catch (e: PsnSignInNeeded) { tokens = null; throw e }
    }

    /** The PSN duid of the paired console [consoleId], once matched. */
    fun consoleDuid(consoleId: String): String? = prefs.getString("$CONSOLE$consoleId", null)

    fun setConsoleDuid(consoleId: String, duid: String) = prefs.edit().putString("$CONSOLE$consoleId", duid).apply()

    /** Forgets the match of [consoleId]: the next start looks the console up on PSN again. */
    fun forgetConsoleDuid(consoleId: String) = prefs.edit().remove("$CONSOLE$consoleId").apply()

    override var pendingSession: String?
        get() = prefs.getString(PENDING, null)
        set(value) { prefs.edit().apply { if (value == null) remove(PENDING) else putString(PENDING, value) }.apply() }

    /** Turns internet play off: the tokens, the account, every console match and a session id not left yet. */
    @Synchronized
    fun signOut() {
        prefs.edit().clear().apply()
        signedIn.value = false
    }

    /** The console [consoleId] was removed: its match goes, and the sign-in too when no PlayStation is left ([anyLeft]). */
    fun consoleRemoved(consoleId: String, anyLeft: Boolean) {
        if (anyLeft) forgetConsoleDuid(consoleId) else signOut()
    }

    private fun consoleKeys() = prefs.all.keys.filter { it.startsWith(CONSOLE) }

    companion object {
        private const val TAG = "PsRemote"
        private const val SEALED = "sealed"
        private const val ACCOUNT = "account"
        private const val PENDING = "pending_session"
        private const val CONSOLE = "console/"
        /** The plain keys of builds before sealing. */
        private val LEGACY = listOf("access", "refresh", "expires", "duid")

        /** How the record is sealed; tests replace the Keystore, which Robolectric does not have. */
        @Volatile internal var seal: PsnSeal = PsnKeystoreSeal

        @Volatile private var instance: PsnTokenStore? = null
        fun get(context: Context): PsnTokenStore = instance ?: synchronized(this) { instance ?: PsnTokenStore(context).also { instance = it } }

        internal fun encode(t: PsnTokens): String = JsonObject().apply {
            addProperty("access", t.access); addProperty("refresh", t.refresh); addProperty("expires", t.expiresAtMs)
            addProperty("duid", t.duid); addProperty("account", t.account)
        }.toString()

        internal fun decode(s: String): PsnTokens {
            val o = JsonParser.parseString(s).asJsonObject
            return PsnTokens(o.get("access").asString, o.get("refresh").asString, o.get("expires").asLong, o.get("duid").asString,
                o.get("account")?.asString.orEmpty())
        }
    }
}
