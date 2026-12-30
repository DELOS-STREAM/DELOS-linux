// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.input.geranos.GeranosPresence
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.Looper

/**
 * DELOS Geranos over a running stream (Android: GeranosOnStream): brings its controls and takes them away as [GeranosPresence] decides, while
 * controllers come and go and the stream menu changes its rows. [make] builds the controls, [up] makes them player 1's or lets go of it,
 * [still]: reduced motion, [moved] hears that they came or went. UI thread.
 */
internal class TouchControlsOnStream(
    private val prefs: PreferenceConfiguration, private val make: () -> GeranosControls, private val up: (Boolean) -> Unit,
    private val still: Boolean, private val moved: () -> Unit, private val count: () -> Int = ::controllers,
) {
    private val main = Handler(Looper.getMainLooper())
    private var presence: GeranosPresence? = null

    /** The controls, also while they are on their way out; null until they first came. */
    var controls by mutableStateOf<GeranosControls?>(null)
        private set

    val isShown: Boolean get() = controls?.isShown == true

    private val settled = Runnable {
        presence?.settled()
        apply()
    }
    private val devices: (Int) -> Unit = { main.post { controllersMoved() } }

    fun start() {
        presence = GeranosPresence(prefs.geranos, prefs.geranosOnlyWithout, count())
        apply(animated = false)
        InputDevice.addListener(devices)
    }

    /** The stream is over: nothing brings them back. */
    fun end() {
        InputDevice.removeListener(devices)
        presence = null
        main.removeCallbacks(settled)
        controls?.hide()
    }

    private fun controllersMoved() {
        val presence = presence ?: return
        main.removeCallbacks(settled)
        if (presence.seen(count())) main.postDelayed(settled, GeranosPresence.SETTLE_MS)
        apply()
    }

    private fun apply(animated: Boolean = true) {
        val show = presence?.shown ?: return
        if (show == isShown) return
        if (show) {
            up(true)
            (controls ?: make().also { controls = it }).show(animated && !still)
        } else {
            // What they hold is let go as player 1 still
            controls?.hide(animated && !still)
            up(false)
        }
        moved()
    }

    /**
     * A row of the stream menu's page: its new [value], at once. The switch puts the controls over the stream, beside a controller too, or takes
     * them away; any other row lays them out again. False where the settings stay as they were ([GeranosPresence.choose]).
     */
    fun set(key: String, value: Any): Boolean {
        val presence = presence ?: return false
        val on = prefs.geranos
        if (key == GeranosPrefs.ENABLED) presence.choose(value as Boolean)
        prefs.setGeranos(prefs.geranosValues + (key to if (key == GeranosPrefs.ENABLED) presence.on else value))
        if (key == GeranosPrefs.ONLY_WITHOUT) presence.onlyWithout = prefs.geranosOnlyWithout
        controls?.update(prefs.geranosSettings, prefs.geranosOpacity)
        apply()
        return key != GeranosPrefs.ENABLED || prefs.geranos != on
    }
}
