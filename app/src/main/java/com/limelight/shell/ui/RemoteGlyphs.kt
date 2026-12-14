package com.limelight.shell.ui

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.InputDevice
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

/** A key of a TV remote that a hint can name (issue #151): the keys of the shell's remote map ([com.limelight.shell.GlobalKeys.remoteButton]). */
enum class RemoteKey { OK, BACK, RED, GREEN, YELLOW, BLUE, MENU, PLAY_PAUSE, CHANNEL_UP, CHANNEL_DOWN }

/**
 * The keys the TV remote used last has ([InputDevice.hasKeys]): remotes differ per vendor (a Google TV remote has no colour keys and no
 * Channel, a Fire TV remote has Menu, Sony, Philips, Hisense and TCL remotes have the colour keys), so a hint names only a key the remote
 * really has. OK and Back every remote has.
 */
@Immutable
data class RemoteKeys(val keys: Set<RemoteKey>) {
    /** The remote as a device, rather than one of its individual keys. */
    val deviceIcon: String get() = Symbols.REMOTE_TV

    /**
     * The remote key for the pad button at [role], as the remote map turns the remote's keys into pad buttons; null: the remote has no
     * key for it and the hint is left out. X is the blue key, else Menu; the right menu button is the green key, else Play/Pause;
     * the left one the red key; Y the yellow key; L1 / R1 Channel down / up. The D-pad cues stay the pad's: a remote has the arrows.
     */
    fun forRole(role: GlyphRole): RemoteKey? = when (role) {
        GlyphRole.SOUTH -> RemoteKey.OK
        GlyphRole.EAST -> RemoteKey.BACK
        GlyphRole.WEST -> first(RemoteKey.BLUE, RemoteKey.MENU)
        GlyphRole.NORTH -> first(RemoteKey.YELLOW)
        GlyphRole.MENU_LEFT -> first(RemoteKey.RED)
        GlyphRole.MENU_RIGHT -> first(RemoteKey.GREEN, RemoteKey.PLAY_PAUSE)
        GlyphRole.LEFT_SHOULDER -> first(RemoteKey.CHANNEL_DOWN)
        GlyphRole.RIGHT_SHOULDER -> first(RemoteKey.CHANNEL_UP)
        else -> null
    }

    /** Whether a hint for [role] stays: the remote has a key for it, or it is a D-pad cue. */
    fun shows(role: GlyphRole): Boolean = forRole(role) != null || role == GlyphRole.DPAD_DOWN || role == GlyphRole.DPAD_HORIZONTAL || role == GlyphRole.DPAD_VERTICAL

    private fun first(vararg wanted: RemoteKey): RemoteKey? = wanted.firstOrNull { it in keys }

    companion object {
        /** The Android key codes of each [RemoteKey] (Channel also Page Up / Down, Play/Pause also the separate keys of some remotes). */
        private val CODES = mapOf(
            RemoteKey.RED to intArrayOf(ShellKeys.KEYCODE_PROG_RED),
            RemoteKey.GREEN to intArrayOf(ShellKeys.KEYCODE_PROG_GREEN),
            RemoteKey.YELLOW to intArrayOf(ShellKeys.KEYCODE_PROG_YELLOW),
            RemoteKey.BLUE to intArrayOf(ShellKeys.KEYCODE_PROG_BLUE),
            RemoteKey.MENU to intArrayOf(ShellKeys.KEYCODE_MENU),
            RemoteKey.PLAY_PAUSE to intArrayOf(ShellKeys.KEYCODE_MEDIA_PLAY_PAUSE),
            RemoteKey.CHANNEL_UP to intArrayOf(ShellKeys.KEYCODE_CHANNEL_UP, ShellKeys.KEYCODE_PAGE_UP),
            RemoteKey.CHANNEL_DOWN to intArrayOf(ShellKeys.KEYCODE_CHANNEL_DOWN, ShellKeys.KEYCODE_PAGE_DOWN),
        )

        /** [has]: whether the remote has a key code (InputDevice.hasKeys). */
        fun of(has: (Int) -> Boolean): RemoteKeys =
            RemoteKeys(setOf(RemoteKey.OK, RemoteKey.BACK) + CODES.filterValues { codes -> codes.any(has) }.keys)

        fun of(device: InputDevice): RemoteKeys {
            val codes = CODES.values.flatMap { it.asList() }.toIntArray()
            val present = device.hasKeys(*codes)
            val has = codes.indices.filter { present[it] }.map { codes[it] }.toSet()
            return of { it in has }
        }
    }
}

/** The colour keys' own colours, as printed on remotes. */
private val REMOTE_RED = Color(0xFFE5484D)
private val REMOTE_GREEN = Color(0xFF30A46C)
private val REMOTE_YELLOW = Color(0xFFF5C518)
private val REMOTE_BLUE = Color(0xFF3E8BFF)

/**
 * A TV remote's key in a hint (owner, 2026-12-01): a white disc like the other cues, [size] stage pixels. OK is the centre key inside the
 * ring of arrows (a dark ring with the four arrow tips, the centre left white); Back an arrow pointing left; a colour key a smaller disc
 * of its colour; Channel the letters CH over or under its arrow, so the tab hints read as the remote's channel keys; Menu and
 * Play/Pause their symbols.
 */
@Composable
fun RemoteCap(key: RemoteKey, size: Int = 38) {
    val colors = LocalDelosColors.current
    val scale = LocalStage.current.textScale
    val side = (size * scale).px
    Box(Modifier.size(side).clip(CircleShape).background(colors.text), contentAlignment = Alignment.Center) {
        when (key) {
            RemoteKey.OK -> Canvas(Modifier.size(side)) {
                val r = this.size.minDimension / 2f
                val c = center
                drawCircle(colors.bg, radius = r * .56f, center = c, style = Stroke(r * .1f))
                // The four arrow tips around the ring
                val tip = r * .14f
                val reach = r * .8f
                for (q in 0 until 4) {
                    val (dx, dy) = when (q) { 0 -> 0f to -1f; 1 -> 1f to 0f; 2 -> 0f to 1f; else -> -1f to 0f }
                    val apex = Offset(c.x + dx * reach, c.y + dy * reach)
                    val base = Offset(c.x + dx * (reach - tip * 1.2f), c.y + dy * (reach - tip * 1.2f))
                    val path = Path().apply {
                        moveTo(apex.x, apex.y)
                        lineTo(base.x - dy * tip, base.y + dx * tip)
                        lineTo(base.x + dy * tip, base.y - dx * tip)
                        close()
                    }
                    drawPath(path, colors.bg)
                }
            }
            RemoteKey.RED, RemoteKey.GREEN, RemoteKey.YELLOW, RemoteKey.BLUE -> Box(
                Modifier.size((size * scale * .52f).px).clip(CircleShape).background(
                    when (key) {
                        RemoteKey.RED -> REMOTE_RED
                        RemoteKey.GREEN -> REMOTE_GREEN
                        RemoteKey.YELLOW -> REMOTE_YELLOW
                        else -> REMOTE_BLUE
                    },
                ),
            )
            RemoteKey.CHANNEL_UP, RemoteKey.CHANNEL_DOWN -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val arrow = @Composable { Symbol(if (key == RemoteKey.CHANNEL_UP) Symbols.EXPAND_LESS else Symbols.EXPAND_MORE,
                    (12f * size / 38f).tpx, colors.bg, filled = true) }
                if (key == RemoteKey.CHANNEL_UP) arrow()
                BasicText("CH", style = TextStyle(color = colors.bg, fontFamily = Figtree, fontWeight = FontWeight.ExtraBold, // l10n-ignore: the key's printed label
                    fontSize = (11f * size / 38f).tpx, lineHeight = (11f * size / 38f).tpx))
                if (key == RemoteKey.CHANNEL_DOWN) arrow()
            }
            else -> Symbol(
                when (key) {
                    RemoteKey.BACK -> Symbols.ARROW_BACK
                    RemoteKey.MENU -> Symbols.MENU
                    else -> Symbols.RESUME
                },
                (24f * size / 38f).tpx, colors.bg, filled = true,
            )
        }
    }
}
