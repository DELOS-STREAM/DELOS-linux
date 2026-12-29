package com.limelight.shell

import android.media.MediaPlayer
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.limelight.shell.side.PlatformSide
import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.video.SharpenCost
import com.limelight.binding.video.StageSummary
import com.limelight.shell.data.ProfileStore
import java.io.File
import kotlin.math.sin

/**
 * Debug builds only: the real statistics overlay ([StreamStatsPanel.attach], with Compact's own blurred window) over a SurfaceView
 * that MediaCodec fills with a looping video, as the stream's decoder does. For measuring what the overlay costs per frame (gfxinfo,
 * the main and render threads' CPU time, SurfaceFlinger's). Push a video to the app's files folder first:
 * `adb push clip.mp4 /sdcard/Android/data/io.github.meitoncz.delos.debug/files/statsbench.mp4`, then
 * `adb shell am start -n io.github.meitoncz.delos.debug/com.limelight.shell.StatsBenchActivity --es overlay <none|full|compact>`.
 * The readings change once a second, as a stream's do. For the place of the statistics: `--es geranos <clean|action|gamepad>` shows DELOS
 * Geranos, `--ei geranos_size <80..130>`, `--es geranos_side <PC|PLAYSTATION|XBOX>` (PLAYSTATION with the touchpad's button), `--ei size <80..120>` (the statistics') and
 * `--es position <TOP_LEFT|TOP_RIGHT|BOTTOM_LEFT|BOTTOM_RIGHT>` (kept in the profile).
 */
class StatsBenchActivity : ComponentActivity() {
    private var player: MediaPlayer? = null
    private var panel: StreamStatsPanel? = null
    private var tick = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val root = FrameLayout(this)
        val surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val container = FrameLayout(this)
        root.addView(container, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                val clip = File(getExternalFilesDir(null), "statsbench.mp4")
                if (!clip.exists()) return
                player = MediaPlayer().apply {
                    setDataSource(clip.path)
                    setSurface(holder.surface)
                    isLooping = true
                    setOnPreparedListener { it.start() }
                    prepareAsync()
                }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                player?.release()
                player = null
            }
        })
        intent.getStringExtra("position")?.let { ProfileStore.currentSettings(this).edit().putString(StatsPosition.KEY, it).commit() }
        when (intent.getStringExtra("overlay")) {
            "full", "compact" -> {
                val compact = intent.getStringExtra("overlay") == "compact"
                panel = StreamStatsPanel.attach(this, container, compact, enabled = true, size = intent.getIntExtra("size", StatsSize.DEFAULT)).also { it.onStreamArrived() }
                feed()
            }
        }
        intent.getStringExtra("geranos")?.let { touchControls(root, it) }
    }

    /** DELOS Geranos as the stream activity has it, sending nothing. */
    private fun touchControls(root: FrameLayout, layout: String) {
        val settings = GeranosPrefs.read(GeranosPrefs.DEFAULTS + mapOf(GeranosPrefs.LAYOUT to layout, GeranosPrefs.SIZE to intent.getIntExtra("geranos_size", 100)))
        val controls = GeranosControls(null, root, this, settings, false, PlatformSide.valueOf(intent.getStringExtra("geranos_side") ?: "PC"), GeranosPrefs.OPACITY_DEFAULT, null)
        panel?.let {
            controls.watch(it::setControls)
            it.setRoomMaker(controls::makeRoom)
        }
        controls.show()
    }

    /** New readings once a second, as the decoder's statistics. */
    private fun feed() {
        val panel = panel ?: return
        tick++
        val wobble = (tick % 7) * .3f
        val stats = StreamStats(
            width = 1920, height = 1080, fps = 60f, incomingFps = 59.9f - wobble, renderingFps = 59.8f - wobble, codec = "HEVC",
            hdr = false, decoder = "c2.qti.hevc.decoder", scaleDescription = null, lossPercent = .12f * (tick % 3), networkMs = 11 + tick % 4,
            networkVarianceMs = 3, decodeMs = 4.2f + wobble, processingMs = 1.4f, hostMinMs = 3.1f, hostMaxMs = 9.8f,
            hostMs = 5.4f + wobble, bandwidthKb = 9800f, onePercentLowFps = 57f,
            sharpen = SharpenCost(true, .42f, .9f, .31f, .5f, "copy", 60), renderLatency = StageSummary(60, 6.1f, 9.2f, 14.8f),
        )
        stats.measurements = StreamMeasurements(59.9f, 4.1f + wobble, 1.2f, .4f, 7.5f, 57f, 38.2f + wobble, .8f, 60f,
            FloatArray(42) { 16.67f + 2f * sin((it + tick) * .7f) }, .5f, 1.1f, .9f)
        panel.update(stats)
        window.decorView.postDelayed({ feed() }, 1000)
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
