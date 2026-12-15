package com.limelight.shell

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * [LiveBackdrop] on Android: the stream's SurfaceView copied with `PixelCopy` (as Ambient mode samples it, AmbientRenderer) at
 * 1/[DOWNSCALE] of its size, one copy at a time, at most every [INTERVAL_MS], on its own thread (before Android 14 a request blocks
 * the calling thread while the copy is made). Two bitmaps take turns: the one drawn is never the one being written.
 * A picture that cannot be copied (no surface yet, a protected or stage-drawn frame) leaves the last copy or none: the glass then
 * shows the window blur behind the menu alone.
 */
internal class StreamPictureCopy(private val picture: () -> SurfaceView?, private val window: () -> View?) : LiveBackdrop {
    override var frame by mutableStateOf<BackdropFrame?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var running = false
    private val bitmaps = arrayOfNulls<Bitmap>(2)
    private val frames = arrayOfNulls<BackdropFrame>(2)
    private var turn = 0
    private val at = IntArray(2)
    private val windowAt = IntArray(2)

    override fun run(on: Boolean) {
        if (on == running) return
        running = on
        if (on) {
            val t = HandlerThread("DelosGlassCopy", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
            thread = t
            handler = Handler(t.looper)
            main.post(copy)
        } else {
            main.removeCallbacks(copy)
            thread?.quitSafely()
            thread = null
            handler = null
            frame = null
        }
    }

    /** Main thread: where the picture is and its next bitmap, then the copy on the copy thread. */
    private val copy: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val view = picture()
            val worker = handler
            if (view == null || worker == null || !view.isLaidOut || view.width == 0 || !view.holder.surface.isValid) {
                main.postDelayed(this, INTERVAL_MS)
                return
            }
            val bounds = windowBounds(view, window())
            val w = max(1, (view.width / DOWNSCALE).roundToInt())
            val h = max(1, (view.height / DOWNSCALE).roundToInt())
            val i = turn
            val bitmap = bitmaps[i]?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmaps[i]?.recycle(); bitmaps[i] = it; frames[i] = null }
            val shown = frames[i]?.takeIf { it.bounds == bounds } ?: BackdropFrame(bitmap.asImageBitmap(), bounds).also { frames[i] = it }
            val started = SystemClock.uptimeMillis()
            worker.post {
                try {
                    PixelCopy.request(view, bitmap, { result -> main.post { done(result == PixelCopy.SUCCESS, shown, started) } }, worker)
                } catch (e: IllegalArgumentException) {
                    // The surface went away between the check and the copy
                    main.post { done(false, shown, started) }
                }
            }
        }
    }

    private fun done(copied: Boolean, shown: BackdropFrame, started: Long) {
        if (!running) return
        if (copied) {
            frame = shown
            turn = 1 - turn
        }
        main.postDelayed(copy, (INTERVAL_MS - (SystemClock.uptimeMillis() - started)).coerceAtLeast(1))
    }

    /**
     * The picture's place in the menu's window ([into], its root view), with any scale its parents give it (the stream's zoom):
     * the picture lies in the stream's window, so both are measured on the screen.
     */
    private fun windowBounds(view: View, into: View?): Rect {
        view.getLocationOnScreen(at)
        if (into != null) {
            into.getLocationOnScreen(windowAt)
            at[0] -= windowAt[0]
            at[1] -= windowAt[1]
        }
        var sx = 1f
        var sy = 1f
        var v: View? = view
        while (v != null) {
            sx *= v.scaleX
            sy *= v.scaleY
            v = v.parent as? View
        }
        return Rect(at[0].toFloat(), at[1].toFloat(), at[0] + view.width * sx, at[1] + view.height * sy)
    }

    private companion object {
        /** The copy's size against the picture's: the glass blurs it far more than the lost detail. */
        const val DOWNSCALE = 8f
        /** About 30 copies a second: the glass follows the game without costing the stream. */
        const val INTERVAL_MS = 33L
    }
}
