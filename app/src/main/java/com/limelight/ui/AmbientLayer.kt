package com.limelight.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewTreeObserver
import com.limelight.binding.video.AmbientBars
import com.limelight.binding.video.AmbientRect
import com.limelight.binding.video.AmbientRenderer
import com.limelight.binding.video.AmbientSettings

/**
 * Ambient mode in the stream activity (#174): [view] is a transparent TextureView over the stream container that covers the
 * screen (the picture is seen through it), and [picture] the stream's SurfaceView. The layer follows where the picture is (its
 * fit, alignment and zoom) before every drawing of the window, shows [view] only while the mode is on and the picture leaves
 * bars, or Remove letterboxing may find some inside it (#289), and hands all of it to [AmbientRenderer]. [reducedMotion]: the
 * letterbox trim jumps instead of easing. UI thread only.
 */
class AmbientLayer @JvmOverloads constructor(
    private val view: TextureView, private val picture: View, settings: AmbientSettings, reducedMotion: Boolean = false,
) :
    TextureView.SurfaceTextureListener, ViewTreeObserver.OnPreDrawListener {
    private val renderer = AmbientRenderer()
    private var settings = settings
    private var width = 0
    private var height = 0
    private var rect: AmbientRect? = null
    private val location = IntArray(2)
    private val origin = IntArray(2)

    init {
        view.isOpaque = false
        view.surfaceTextureListener = this
        view.viewTreeObserver.addOnPreDrawListener(this)
        renderer.setSettings(settings)
        renderer.setReducedMotion(reducedMotion)
    }

    /** The mode as Settings or the stream menu's More → Visuals set it, drawn from the next copy on. */
    fun setSettings(next: AmbientSettings) {
        settings = next
        renderer.setSettings(next)
        follow()
    }

    /** The stream's surface while it has one. */
    fun setSource(surface: Surface?) = renderer.setSource(surface)

    fun release() {
        view.viewTreeObserver.removeOnPreDrawListener(this)
        view.surfaceTextureListener = null
        renderer.release()
    }

    override fun onPreDraw(): Boolean {
        follow()
        return true
    }

    /** Where the picture is now on the layer's screen (its parent's room): moved, scaled by the zoom, or not laid out yet. */
    private fun follow() {
        val room = view.parent as? View ?: return
        val w = room.width
        val h = room.height
        var next: AmbientRect? = null
        if (picture.isLaidOut && picture.width > 0 && picture.height > 0) {
            picture.getLocationInWindow(location)
            room.getLocationInWindow(origin)
            var scaleX = 1f
            var scaleY = 1f
            var v: View? = picture
            while (v != null && v !== room) {
                scaleX *= v.scaleX
                scaleY *= v.scaleY
                v = v.parent as? View
            }
            next = AmbientRect((location[0] - origin[0]).toFloat(), (location[1] - origin[1]).toFloat(),
                picture.width * scaleX, picture.height * scaleY)
        }
        val shown = settings.enabled && next != null &&
            (settings.removeLetterbox || AmbientBars.of(next, w.toFloat(), h.toFloat()) != null)
        val visibility = if (shown) View.VISIBLE else View.GONE
        if (view.visibility != visibility) view.visibility = visibility
        if (w != width || h != height || next != rect) {
            width = w
            height = h
            rect = next
            renderer.setLayout(w, h, next)
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = renderer.setOutput(texture)

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        renderer.setOutput(null)
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
