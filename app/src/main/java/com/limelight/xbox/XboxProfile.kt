package com.limelight.xbox

import androidx.compose.ui.graphics.ImageBitmap
import com.google.gson.JsonParser
import com.limelight.online.SealedRecord
import com.limelight.online.TokenSeal
import com.limelight.online.platformSeal
import com.limelight.shell.data.decodeImageBytes
import com.limelight.shell.platform.Context
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI

/** The player as XBOX knows him, each value null where the service gave none. Personal: shown, never logged. */
internal data class XboxProfile(val gamertag: String?, val gamerscore: Int? = null, val picture: ImageBitmap? = null, /** His real name, where it is another one than the gamertag. */ val name: String? = null)

/** A profile as it is kept: [at] is the wall clock's time of the answer, 0 when it is to be asked for again; [picture] the image file's bytes,
 *  with the address they came from and the version the host gave them there, when it gave one. */
internal class XboxKeptProfile(val gamertag: String?, val gamerscore: Int?, val at: Long, val picture: ByteArray?, val address: String? = null, val version: String? = null,
                                val name: String? = null)

/** Where the profile stays between starts; it goes with the sign-in. */
internal interface XboxProfileStore {
    fun read(): XboxKeptProfile?

    /** Keeps [profile] instead of the one there; null removes everything of it. */
    fun write(profile: XboxKeptProfile?)
}

/**
 * [XboxProfileStore] on the device: name and Gamerscore sealed beside the sign-in ([XboxTokenStore]), the picture as a file in the app's
 * cache. A record that cannot be read or sealed is no profile, and nothing of it stays.
 */
internal class XboxProfileCache(context: Context, private val log: XboxLog, seal: (() -> TokenSeal)? = null) : XboxProfileStore {
    private val prefs = context.applicationContext.getSharedPreferences("xbox", Context.MODE_PRIVATE)
    private val record = SealedRecord(prefs, "profile", seal ?: { platformSeal(context.applicationContext, "xbox_tokens") })
    private val file = File(File(context.applicationContext.cacheDir, "xbox"), "player")

    @Synchronized
    override fun read(): XboxKeptProfile? = runCatching {
        val o = JsonParser.parseString(record.open() ?: return null).asJsonObject
        log.hide(o.text("name"), o.text("real"), o.text("address"))
        val picture = file.takeIf { it.isFile }?.readBytes()
        // The system may empty the cache: then the picture is asked for again
        val whole = picture != null || !o.flag("picture")
        XboxKeptProfile(o.text("name")?.ifEmpty { null }, o.text("score")?.toIntOrNull(), if (whole) o.long("at") ?: 0 else 0, picture,
            o.text("address")?.ifEmpty { null }, o.text("version")?.ifEmpty { null }, o.text("real")?.ifEmpty { null })
    }.onFailure { log.line("the kept profile cannot be read (${it.javaClass.simpleName})"); write(null) }.getOrNull()

    @Synchronized
    override fun write(profile: XboxKeptProfile?) {
        try {
            if (profile?.picture == null) file.delete() else {
                file.parentFile?.mkdirs()
                val part = File(file.path + ".part")
                part.writeBytes(profile.picture)
                if (!part.renameTo(file)) throw IOException("not renamed")
            }
            val edit = prefs.edit()
            if (profile == null) record.remove(edit)
            else record.put(edit, json("name" to profile.gamertag.orEmpty(), "score" to profile.gamerscore?.toString().orEmpty(), "at" to profile.at, "picture" to (profile.picture != null),
                "address" to profile.address.orEmpty(), "version" to profile.version.orEmpty(), "real" to profile.name.orEmpty()).toString())
            edit.apply()
        } catch (e: Exception) {
            log.line("the profile is not kept (${e.javaClass.simpleName})")
            file.delete()
            prefs.edit().also(record::remove).apply()
        }
    }
}

/** A picture's file and its [version] at its address (the host's ETag), null when the host names none. */
internal class XboxPictureFile(val bytes: ByteArray, val version: String?)

/** The host answered with HTTP [code] and has no picture to give. */
internal class XboxNoPicture(val code: Int) : IOException("HTTP $code")

/**
 * The port to the player's picture: the file at an address, or null when it is still the one of [version] there; IOException without an answer. No token goes
 * there. Blocking.
 */
internal fun interface XboxPictures {
    /** [XboxNoPicture] when the host answered without a picture; any other failure is the connection's. */
    @Throws(IOException::class)
    fun fetch(url: String, version: String?): XboxPictureFile?
}

/** [XboxPictures] over the shared account client. A redirect is not followed: it could lead away from Microsoft's hosts. */
internal object OkXboxPictures : XboxPictures {
    private const val LIMIT = 2L * 1024 * 1024
    private val client get() = xboxClient

    override fun fetch(url: String, version: String?): XboxPictureFile? = client.newCall(Request.Builder().url(url).build()).answer { answer ->
        if (!answer.isSuccessful) throw XboxNoPicture(answer.code)
        // The host does not know conditional requests (2026-12-28), but its answer names the version before the file: the rest is not fetched
        if (version != null && answer.header("ETag") == version) return@answer null
        val source = answer.body.source()
        if (source.request(LIMIT + 1)) throw XboxNoPicture(answer.code)
        XboxPictureFile(source.readByteArray(), answer.header("ETag"))
    }
}

/** Asks the service for the signed-in player's profile (4.4). Blocking. */
internal class XboxProfiles(
    private val http: XboxHttp, private val pictures: XboxPictures, private val log: XboxLog,
    private val decode: (ByteArray) -> ImageBitmap? = { decodeImageBytes(it, upload = true) },
) {
    fun shown(kept: XboxKeptProfile) = XboxProfile(kept.gamertag, kept.gamerscore, kept.picture?.let(decode), kept.name)

    /** The settings the service gives for the signed-in player at [url]. */
    private fun settings(web: XboxLiveToken, step: String, url: String): Map<String?, String?> {
        val user = http.call(XboxRequest(step, "GET", url, mapOf("Authorization" to web.authorization, "x-xbl-contract-version" to "2", "Accept" to XboxRequest.JSON)), log)
            .objectOrFail(step, log).children("profileUsers").firstOrNull() ?: throw XboxException(XboxFailure.UNREADABLE, step)
        log.hide(user.text("id"), user.text("hostId"))
        return user.children("settings").associate { it.text("id") to it.text("value") }
    }

    /** The display name is the gamertag where the player's privacy says so; then his own name for himself. Without an answer the one in [old] stays, if it was his. */
    private fun realName(web: XboxLiveToken, gamertag: String?, old: XboxKeptProfile?): String? = try {
        nameBeside(settings(web, NAME_STEP, XboxConstants.PROFILE_NAME_URL)["RealName"], gamertag)
    } catch (e: XboxException) {
        if (e.failure == XboxFailure.CANCELLED) throw e
        log.line("$NAME_STEP: not given (${e.message})")
        old?.name?.takeIf { old.gamertag == gamertag }
    }

    /** [name] in one line and hidden from the log; null where there is none or it is the [gamertag] again. */
    private fun nameBeside(name: String?, gamertag: String?): String? {
        log.hide(name)
        return name?.replace(BREAKS, " ")?.trim()?.take(LONGEST_NAME)?.takeIf { it.isNotEmpty() && !it.equals(gamertag?.trim(), ignoreCase = true) }?.also { log.hide(it) }
    }

    /**
     * The profile of the account of [tokens], answered at [now]. What of it did not come stays as in [old], and then it counts as not
     * fresh. [XboxException] when the service was not reached or refused.
     */
    fun load(tokens: XboxTokens, old: XboxKeptProfile?, now: Long): XboxKeptProfile {
        val web = tokens.web()
        val settings = settings(web, STEP, XboxConstants.PROFILE_URL)
        val name = settings["Gamertag"] ?: web.gamertag
        val real = nameBeside(settings["GameDisplayName"], name) ?: realName(web, name, old)
        val address = settings["GameDisplayPicRaw"]?.takeIf(String::isNotBlank)
        log.hide(name, address)
        val score = settings["Gamerscore"]?.toIntOrNull()
        if (address == null) return XboxKeptProfile(name, score, now, null, name = real)
        val url = pictureAddress(address)
        if (url == null) {
            log.line("player's picture: not at one of Microsoft's picture hosts")
            return XboxKeptProfile(name, score, now, old?.picture, old?.address, old?.version, name = real)
        }
        // Whether a new picture gets a new address is not known. So the host is asked each time, and sends the file again unless it is the same version
        val same = old?.takeIf { it.picture != null && it.address == url && it.version != null }
        val step = "player's picture"
        val file = try {
            pictures.fetch(url, same?.version)
        } catch (e: IOException) {
            if (Thread.currentThread().isInterrupted) throw XboxException(XboxFailure.CANCELLED, step)
            log.line("$step: not loaded (${e.javaClass.simpleName})")
            return XboxKeptProfile(name, score, 0, old?.picture, old?.address, old?.version, name = real)
        }
        if (file == null) return XboxKeptProfile(name, score, now, same?.picture, url, same?.version, name = real)
        if (decode(file.bytes) == null) {
            log.line("$step: cannot be read")
            return XboxKeptProfile(name, score, 0, old?.picture, old?.address, old?.version, name = real)
        }
        log.line("$step: ${file.bytes.size / 1024} KiB")
        return XboxKeptProfile(name, score, now, file.bytes, url, file.version, name = real)
    }

    companion object {
        private const val STEP = "profile"
        private const val NAME_STEP = "profile name"

        /** Longer than any name; more of it would only be measured and cut on the screen. */
        const val LONGEST_NAME = 100
        private val BREAKS = Regex("[\\s\\p{Cc}\\p{Cf}]+")

        /**
         * The size asked for: the largest the service makes. The circle is 220 px across on a 1080 line stage, more than the next smaller
         * size (208), and twice that on 4K.
         */
        const val SIDE = 424
        private val HOSTS = listOf(".xboxlive.com", ".s-microsoft.com")
        private val SHAPE = setOf("format", "w", "h")

        /** [address] over HTTPS and in the size of [SIDE]; null when its host is not one of Microsoft's picture hosts. */
        fun pictureAddress(address: String): String? {
            val uri = runCatching { URI(address) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            // The service still names some pictures with http://
            if (uri.scheme !in setOf("https", "http") || uri.userInfo != null || uri.port != -1 || HOSTS.none(host::endsWith)) return null
            // This name has no certificate of its own; the same pictures are at the other (2026-12-28)
            val safe = if (host == "images-eds.xboxlive.com") "images-eds-ssl.xboxlive.com" else host
            val kept = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() && it.substringBefore('=') !in SHAPE }
            return "https://$safe${uri.rawPath.orEmpty()}?" + (kept + listOf("format=png", "w=$SIDE", "h=$SIDE")).joinToString("&")
        }
    }
}
