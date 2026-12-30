package com.limelight.binding.input.geranos

import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import com.limelight.binding.input.ControllerHandler
import com.limelight.preferences.PreferenceConfiguration

/**
 * DELOS Geranos over a running stream: brings its controls and takes them away as [GeranosPresence] decides, while controllers come and go and the
 * stream menu changes its rows. [make] builds the controls over the stream, [still]: reduced motion, [moved] hears that they came or went.
 */
class GeranosOnStream(
    private val prefs: PreferenceConfiguration, private val pads: ControllerHandler, private val make: () -> GeranosControls,
    private val still: Boolean, private val moved: Runnable,
) {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var presence: GeranosPresence
    private var controls: GeranosControls? = null

    /** Picture-in-Picture: the controls wait for its end, whatever comes or goes. */
    private var waits = false
    private val settled = Runnable {
        presence.settled()
        apply(true)
    }

    val isShown: Boolean get() = controls?.isShown == true

    /** [awaited]: a controller only our USB driver can run is attached and not there yet; it counts until the driver had its time. */
    fun start(awaited: Boolean) {
        presence = GeranosPresence(prefs.geranos, prefs.geranosOnlyWithout, if (awaited) 1 else pads.controllers)
        // Under what is laid over the stream later, though they may come after it
        if (prefs.geranos) controls = make().also { it.attach() }
        apply(false)
        pads.setControllersListener(::controllersMoved)
        if (awaited) controllersMoved()
    }

    /** The stream is over: nothing brings them back. */
    fun end() {
        pads.setControllersListener(null)
        main.removeCallbacks(settled)
        controls?.hide(false)
    }

    private fun controllersMoved() {
        main.removeCallbacks(settled)
        if (presence.seen(pads.controllers)) main.postDelayed(settled, GeranosPresence.SETTLE_MS)
        apply(true)
    }

    private fun apply(animated: Boolean) {
        val show = presence.shown
        if (waits || show == isShown) return
        if (show) {
            pads.setTouchControlsUp(true)
            (controls ?: make().also { controls = it }).show(animated && !still)
        } else {
            // What they hold is let go as player 1 still
            controls?.hide(false, animated && !still)
            pads.setTouchControlsUp(false)
        }
        moved.run()
    }

    /**
     * A row of the stream menu's page: its new [value], at once. The switch puts the controls over the stream, beside a controller too, or takes them
     * away; any other row lays them out again. False where the settings stay as they were ([GeranosPresence.choose]).
     */
    fun set(key: String, value: Any): Boolean {
        val on = prefs.geranos
        if (key == GeranosPrefs.ENABLED) presence.choose(value as Boolean)
        prefs.setGeranos(prefs.geranosValues + (key to if (key == GeranosPrefs.ENABLED) presence.on else value))
        if (key == GeranosPrefs.ONLY_WITHOUT) presence.onlyWithout = prefs.geranosOnlyWithout
        controls?.update(prefs.geranosSettings, prefs.geranosHaptics, prefs.geranosOpacity)
        apply(true)
        pads.refreshDeviceRumble()
        return key != GeranosPrefs.ENABLED || prefs.geranos != on
    }

    fun pictureInPicture(entered: Boolean) {
        waits = entered
        if (entered) controls?.hide(true)
        else {
            if (isShown && presence.shown) controls?.show()
            apply(false)
        }
    }

    fun refreshLayout() { controls?.refreshLayout() }
    fun addBounds(out: MutableList<RectF>) { controls?.addBounds(out) }

    /** [GeranosControls.beginsMenuSwipe]; null without the controls. */
    fun beginsMenuSwipe(x: Float, y: Float, dead: Float): Boolean? = controls?.beginsMenuSwipe(x, y, dead)
}
