// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.LaunchArrival
import com.limelight.desktop.nativeapi.LaunchArrivalPass

/**
 * The end of the launch tunnel in an HDR stream (DELOS-STREAM/DELOS-linux#7): Android's arrival over the first pictures, drawn by
 * the HDR presenter over the HDR picture itself (hdr_presenter.cpp's arrival pass, the same pose maths as the DELOS window's
 * [LaunchArrivalPass]), so the game arrives once, in HDR. The loader drives it as on Android ([setProgress], 0 while the tunnel still
 * hides the picture, then the opening to 1; once ready it rests until [LaunchArrival.DRAWN_FROM]): each step [push]es the pose to the window and gets the change's serial; it is ready once the
 * window drew a picture with the first pose ([drawn] is the serial of the last change drawn over a picture) and complete once it
 * drew one plainly after the end. UI thread.
 */
internal class HdrArrival(
    private val push: (Pose?) -> Long,
    private val drawn: () -> Long,
    private val log: (String) -> Unit,
) {
    /** LaunchArrival's pose, its blur as a Gaussian's standard deviation in picture pixels ([LaunchArrivalPass.blurSigma]). */
    class Pose(val scaleX: Float, val scaleY: Float, val skew: Float, val warp: Float, val blurSigma: Float, val chromatic: Float)

    private val values = FloatArray(LaunchArrival.POSE_FLOATS)
    private var posed = false
    private var startSerial = 0L
    private var endSerial = 0L

    /** A picture was drawn through the arrival. */
    val ready: Boolean get() = startSerial > 0 && drawn() >= startSerial

    /** A picture was drawn plainly after the arrival's end. */
    val complete: Boolean get() = endSerial > 0 && drawn() >= endSerial

    /** From the loader: 0 to 1, negative to stop. Ignored once the arrival has ended (as Android's). */
    fun setProgress(value: Float) {
        if (value.isNaN() || value < 0f) {
            if (endSerial == 0L) startSerial = 0
            if (posed) push(null)
            posed = false
            return
        }
        if (endSerial > 0) return
        if (value >= 1f) {
            posed = false
            endSerial = push(null)
            return
        }
        if (ready && value < LaunchArrival.DRAWN_FROM) {
            if (posed) push(null)
            posed = false
            return
        }
        LaunchArrival.writePose(value, values)
        val serial = push(Pose(values[LaunchArrival.SCALE_X], values[LaunchArrival.SCALE_Y], values[LaunchArrival.SKEW],
            values[LaunchArrival.WARP], LaunchArrivalPass.blurSigma(values[LaunchArrival.BLUR]), values[LaunchArrival.CHROMATIC]))
        posed = true
        if (startSerial == 0L) startSerial = serial
    }

    /** The loader gave up on the effect: the stream goes on without it (Android's StreamSurfaceController). */
    fun reportError(message: String) {
        log("Launch image effect unavailable: $message")
        setProgress(-1f)
    }
}
