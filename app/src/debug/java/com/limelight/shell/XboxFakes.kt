package com.limelight.shell

import android.os.Handler
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.Symbols
import com.limelight.shell.xbox.XboxPlayer
import com.limelight.shell.xbox.XboxPlaytime
import com.limelight.shell.xbox.XboxSource
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxDeviceCode
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxSignInState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Debug builds only: the XBOX side with invented people, consoles, codes and games, one fixed [state] per preview; nothing asks the network and
 * nothing is kept. Adding, removing and signing out work on the fixtures, so the flow can be walked through; with [walk] a new sign-in shows a code and is approved by itself after a few seconds.
 */
internal class XboxFakes(state: String?, private val walk: Boolean = false) : XboxSource {
    override val account = MutableStateFlow(accountOf(state))
    override val kept = MutableStateFlow(when (state) {
        "setup", "sign_in", "code", "expired", "refused", "no_network", "searching", "found", "none", "no_console" -> emptyList()
        "many" -> (CONSOLES + MORE).map(::keep)
        "six" -> (CONSOLES + MORE.take(3)).map(::keep)
        "one" -> CONSOLES.take(1).map(::keep)
        "four" -> (CONSOLES + MORE.first()).map(::keep)
        "loading" -> emptyList()
        else -> CONSOLES.map(::keep)
    })
    override val player = MutableStateFlow(if (state == "loading") null else playerOf(state))

    private val approve = Handler(Looper.getMainLooper())

    override fun signIn() {
        if (!walk) return
        cancelSignIn()
        account.value = accountOf("code")
        approve.postDelayed({ account.value = accountOf("found"); player.value = playerOf("ready") }, 6_000)
    }
    override fun cancelSignIn() {
        if (!walk) return
        approve.removeCallbacksAndMessages(null)
        if (account.value.signedIn == false) account.value = accountOf("setup")
    }
    override fun refresh() = Unit
    override fun signOut(): () -> Unit {
        val before = Triple(account.value, kept.value, player.value)
        account.value = XboxAccountState(signedIn = false)
        kept.value = emptyList()
        return { account.value = before.first; kept.value = before.second; player.value = before.third }
    }
    override fun add(console: XboxConsole) { if (kept.value.none { it.id == console.id }) kept.value += keep(console) }
    override fun remove(id: String): () -> Unit = kept.value.let { before -> kept.value = before.filter { it.id != id }; { kept.value = before } }

    companion object {
        private val CONSOLES = listOf(
            XboxConsole("demo-living", "Obývák", "XboxSeriesX", "On", awayWarning = false, wirelessWarning = false),
            XboxConsole("demo-den", "Herna", "XboxSeriesS", "ConnectedStandby", awayWarning = false, wirelessWarning = false),
            XboxConsole("demo-bed", "Ložnice", "XboxOneX", "Off", awayWarning = false, wirelessWarning = false),
        )
        private val MORE = listOf("Pracovna", "Chalupa", "Dílna", "Konzole po bratrovi ve sklepě").mapIndexed { i, name -> XboxConsole("demo-more-$i", name, "XboxSeriesX", "On", false, false) }
        private val TROUBLE = listOf(
            XboxConsole("demo-living", "Obývák", "XboxSeriesX", "On", awayWarning = false, wirelessWarning = true),
            XboxConsole("demo-den", "Herna", "XboxSeriesS", "On", awayWarning = true, wirelessWarning = false),
        )

        /** A code as Microsoft gives one, but none of theirs. */
        private val CODE = XboxDeviceCode("demo", "UKAZKA24", "https://microsoft.com/link", "https://example.com/demo?otc=UKAZKA24", expiresAt = 872_000, intervalMs = 5_000)

        private fun keep(c: XboxConsole) = XboxKept(c.id, c.name, c.type)

        fun accountOf(state: String?): XboxAccountState = when (state) {
            "setup", "sign_in" -> XboxAccountState(signedIn = false)
            "code" -> XboxAccountState(signedIn = false, signIn = XboxSignInState.Waiting(CODE))
            "asking" -> XboxAccountState(signedIn = false, signIn = XboxSignInState.Asking)
            "expired" -> XboxAccountState(signedIn = false, signIn = XboxSignInState.Expired)
            "refused" -> XboxAccountState(signedIn = false, signIn = XboxSignInState.Refused(null))
            "no_network" -> XboxAccountState(signedIn = false, signIn = XboxSignInState.Failed(XboxFailure.NO_NETWORK))
            "loading", "searching" -> XboxAccountState(signedIn = true, loading = true)
            "none" -> XboxAccountState(signedIn = true, listed = emptyList())
            "trouble" -> XboxAccountState(signedIn = true, listed = TROUBLE)
            "found" -> XboxAccountState(signedIn = true, listed = CONSOLES)
            "expired_account" -> XboxAccountState(signedIn = false, failure = XboxFailure.SIGNED_OUT)
            else -> XboxAccountState(signedIn = true, listed = CONSOLES + MORE)
        }

        private fun art(id: String, hue: Float, hue2: Float, icon: String) = GameArt(id, hue, hue2, icon)
        private val COVERS = listOf(art("demo-1", 210f, 172f, Symbols.IMAGE), art("demo-2", 22f, 45f, Symbols.SPORTS_ESPORTS), art("demo-3", 200f, 255f, Symbols.PUBLIC))

        private fun playerOf(state: String?): XboxPlayer {
            val player = XboxPlayer("NocniMeiton", picture(), 48_250, "Game Pass Premium", subscribed = true, playtime = XboxPlaytime(680, 900), games = 10, covers = COVERS)
            return when (state) {
                "no_picture" -> player.copy(picture = null)
                "no_recent" -> player.copy(covers = COVERS.reversed(), played = false)
                "no_hours" -> player.copy(playtime = null)
                "no_plan" -> player.copy(subscribed = false, plan = null)
                "bare" -> XboxPlayer("NocniMeiton")
                else -> player
            }
        }

        /** A drawn sunset in the place of the profile's picture. */
        private fun picture(): ImageBitmap = ImageBitmap(208, 208).also { bitmap ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(208f, 208f)) {
                drawRect(Brush.linearGradient(0f to Color(0xFFFF9A5A), .55f to Color(0xFFD8407A), 1f to Color(0xFF4B1F8F), start = Offset.Zero, end = Offset(208f, 208f)))
                drawCircle(Color(0xFFFFE9B8), 24f, Offset(148f, 66f))
                fun hill(color: Color, vararg p: Float) = drawPath(Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }, color)
                hill(Color(0xFF2A1152), 0f, 160f, 52f, 98f, 86f, 134f, 120f, 86f, 208f, 178f, 208f, 208f, 0f, 208f)
                hill(Color(0xFF180A33), 0f, 182f, 70f, 138f, 118f, 176f, 160f, 150f, 208f, 190f, 208f, 208f, 0f, 208f)
            }
        }
    }
}
