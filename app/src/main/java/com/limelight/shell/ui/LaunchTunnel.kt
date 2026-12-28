package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import kotlin.random.Random

/** The tunnels a stream can start through (owner, 2026-12-28; prototype `build/loader-proto`). The names are kept on the device. */
enum class LaunchTunnel { CLASSIC, GATES, HONEYCOMB, COASTER, EQUALIZER, SPIRAL }

/**
 * Which tunnel comes next: drawn at random for each start of a stream, on every side alike, never the same twice in a row, also not after
 * a restart of the app. The next one is known ahead ([next]), so that it can be made ready before the player starts something.
 */
object LaunchTunnels {
    private const val LAST = "last"
    private const val NEXT = "next"

    internal fun pick(last: LaunchTunnel?, random: Random): LaunchTunnel = LaunchTunnel.entries.filter { it != last }.random(random)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("launch_tunnel", Context.MODE_PRIVATE)

    private fun named(name: String?) = LaunchTunnel.entries.firstOrNull { it.name == name }

    /** The tunnel of the next start; the same until [take]. */
    @Synchronized
    fun next(context: Context, random: Random = Random): LaunchTunnel {
        val prefs = prefs(context)
        val last = named(prefs.getString(LAST, null))
        named(prefs.getString(NEXT, null))?.takeIf { it != last }?.let { return it }
        return pick(last, random).also { prefs.edit().putString(NEXT, it.name).apply() }
    }

    /** The tunnel of the start that begins now. */
    @Synchronized
    fun take(context: Context, random: Random = Random): LaunchTunnel =
        next(context, random).also { prefs(context).edit().putString(LAST, it.name).remove(NEXT).apply() }
}
