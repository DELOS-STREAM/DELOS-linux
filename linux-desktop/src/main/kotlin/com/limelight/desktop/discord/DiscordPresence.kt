// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discord

import com.limelight.diag.DiagLog
import com.limelight.shell.settings.DiscordPlace
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * What the player's Discord profile shows of DELOS (DELOS-private#8; owner, 2026-12-20): nothing ([Off]), where in DELOS the player is
 * ([Menu]: "Playing DELOS · Adjusting the settings") or the game streamed ([Streaming]: "Playing Elden Ring · via DELOS", its cover
 * and the time since the stream started).
 */
internal sealed interface PresenceState {
    data object Off : PresenceState
    data class Menu(val place: DiscordPlace) : PresenceState
    /** [steamAppId] picks the game's cover on Steam's CDN; [startedAtMs] is the stream's start (epoch milliseconds). */
    data class Streaming(val game: String, val startedAtMs: Long, val steamAppId: Long?) : PresenceState
}

/** The texts the presence shows, in DELOS's language: each place's line and the stream's "via DELOS". */
internal data class PresenceTexts(val places: Map<DiscordPlace, String>, val via: String)

/**
 * The activity Discord shows for [state], or null to clear it. The member list shows the game itself (status_display_type 2: the
 * details line), so friends read "Playing Elden Ring"; the profile adds "via DELOS", the cover (Steam's 600x900 capsule, else the
 * DELOS icon) and the elapsed time.
 */
internal fun presenceActivity(state: PresenceState, texts: PresenceTexts): JSONObject? = when (state) {
    PresenceState.Off -> null
    is PresenceState.Menu -> JSONObject()
        .put("type", 0)
        .put("details", texts.places.getValue(state.place))
        .put("assets", JSONObject().put("large_image", DELOS_ICON).put("large_text", "DELOS")) // l10n-ignore: product name
    is PresenceState.Streaming -> JSONObject()
        .put("type", 0)
        .put("status_display_type", 2)
        .put("details", state.game.take(MAX_TEXT))
        .put("state", texts.via)
        .put("timestamps", JSONObject().put("start", state.startedAtMs / 1000))
        .put("assets", JSONObject()
            .put("large_image", state.steamAppId?.let(::steamCover) ?: DELOS_ICON)
            .put("large_text", state.game.take(MAX_TEXT))
            .apply { if (state.steamAppId != null) put("small_image", DELOS_ICON).put("small_text", "DELOS") }) // l10n-ignore: product name
        .put("buttons", JSONArray().put(JSONObject().put("label", "DELOS").put("url", SITE))) // l10n-ignore: product name
}

private fun steamCover(appId: Long) = "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/library_600x900.jpg" // l10n-ignore

private const val DELOS_ICON = "https://delos-stream.com/assets/icons/icon-512.png" // l10n-ignore
private const val SITE = "https://delos-stream.com" // l10n-ignore
/** Discord's limit for the details and state lines. */
private const val MAX_TEXT = 128

/**
 * Keeps Discord's presence at the last [update]: a background thread connects to the local client (again every [RETRY_MS] while
 * Discord does not run), sends the activity when it changed and again every [REFRESH_MS] (a Discord that restarted gets it back), and
 * clears it on [close]. Any thread.
 */
internal class DiscordPresence(
    clientId: String,
    private val texts: () -> PresenceTexts,
    private val ipc: DiscordIpc = DiscordIpc(clientId),
    private val pid: Long = ProcessHandle.current().pid(),
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var wanted: PresenceState = PresenceState.Off
    private var running = true
    private val thread = Thread(::loop, "DELOS Discord presence").apply { isDaemon = true; start() }

    fun update(state: PresenceState) = lock.withLock {
        if (state == wanted) return
        wanted = state
        changed.signalAll()
    }

    /** Clears the presence and stops (DELOS quits). */
    fun close() {
        lock.withLock {
            running = false
            changed.signalAll()
        }
        thread.join(CLOSE_MS)
    }

    private fun loop() {
        var sent: PresenceState? = null
        var sentAt = 0L
        var lastLog: Boolean? = null
        while (true) {
            val (state, stop) = lock.withLock { wanted to !running }
            if (stop) {
                if (ipc.connected && sent != null && sent != PresenceState.Off) ipc.setActivity(null, pid)
                ipc.close()
                return
            }
            val stale = state != PresenceState.Off && System.nanoTime() - sentAt > REFRESH_MS * 1_000_000
            if (state != sent || stale) {
                if (state == PresenceState.Off && !ipc.connected) {
                    sent = state
                } else if (ipc.connected || ipc.connect()) {
                    if (lastLog != true) DiagLog.i("Discord", "Discord found: the presence follows DELOS") // l10n-ignore
                    lastLog = true
                    sent = if (ipc.setActivity(presenceActivity(state, texts()), pid)) state else null
                    sentAt = System.nanoTime()
                } else if (lastLog != false) {
                    DiagLog.i("Discord", "Discord is not running: no presence for now") // l10n-ignore
                    lastLog = false
                }
            }
            lock.withLock {
                if (running && wanted == sent && sent == PresenceState.Off) changed.await()
                else if (running) changed.awaitNanos((if (wanted == sent) REFRESH_MS else RETRY_MS) * 1_000_000)
            }
        }
    }

    private companion object {
        const val RETRY_MS = 15_000L
        const val REFRESH_MS = 60_000L
        const val CLOSE_MS = 2_000L
    }
}
