package com.limelight.shell

import android.animation.ValueAnimator
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.limelight.DelosStreamActivity
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.Stage
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.systemAccentHue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Plays the portal over [game] in a dialog window of its own, then brings the new UI back and runs [end] (disconnect or quit). */
fun StreamExit.play(game: DelosStreamActivity, quit: Boolean, end: Runnable) {
    val (title, pcName) = names(game.intent.getStringExtra(DelosStreamActivity.EXTRA_APP_NAME), game.intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME),
        game = (game.conn as? com.limelight.console.ConsoleConnection)?.leavingQuits == true)
    val label = label(game.resources, quit, title)
    val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
    // A console stream leaves in its side's theme as it arrived (StreamLoader)
    val colors = game.intent.streamSide().passageColors(appearance, systemAccentHue(game))
    val portal = portal(quit, label, pcName)
    val shown = mutableStateOf<Portal?>(null)
    val feedback = Feedback(game).also { it.hapticsEnabled = appearance.haptics; it.watchKishi(true) }
    val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && game.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
    val dialog = ComponentDialog(game, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
    dialog.setCancelable(false)
    dialog.setOnKeyListener { _, _, event -> VolumeHud.dispatch(game, event) }
    val view = ComposeView(dialog.context).apply {
        setContent {
            CompositionLocalProvider(LocalDelosColors provides colors) {
                Stage(appearance.stageSize) { Scene(appearance, colors, shown.value) }
            }
        }
    }
    // A toast raised while the stream blurs behind this window is drawn by this window's own host, on top and sharp
    val toastCover = DelosToastOverlay.coverView(game, dialog.context, appearance)
    val content = FrameLayout(dialog.context)
    content.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    if (toastCover != null) content.addView(toastCover.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    dialog.setContentView(content)
    dialog.setOnDismissListener { toastCover?.release?.invoke() }
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        attributes = attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            windowAnimations = 0
            dimAmount = 0f
        }
        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (blur) addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    }
    dialog.show()
    dialog.window?.let { w ->
        WindowCompat.getInsetsController(w, w.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Stronger than the portal's backdrop blur in the new UI (22 stage px): the stream is busier.
            // Eases in with the portal's .45 s fade.
            val metrics = game.resources.displayMetrics
            val radius = 50f * minOf(metrics.widthPixels / 1920f, metrics.heightPixels / 1080f)
            ValueAnimator.ofFloat(0f, radius).apply {
                duration = StreamExit.BLUR_IN_MS
                addUpdateListener { a -> w.attributes = w.attributes.apply { blurBehindRadius = (a.animatedValue as Float).toInt() } }
                start()
            }
        }
    }
    feedback.view = view
    shown.value = portal
    feedback.play(Cue.OPEN)
    // The stream behind zooms in a little, fast at first and then easing out
    if (!appearance.reducedMotion) game.surfaceController.streamSurface?.let { s ->
        s.pivotX = s.width / 2f
        s.pivotY = s.height / 2f
        s.animate().scaleX(s.scaleX * StreamExit.ZOOM).scaleY(s.scaleY * StreamExit.ZOOM).setDuration(StreamExit.ZOOM_MS)
            .setInterpolator(PathInterpolator(.16f, 1f, .3f, 1f)).start()
    }
    view.postDelayed({
        feedback.release()
        // Ended meanwhile, by itself or by the screen going off: what the player chose is done by the stream's own stop
        if (game.isFinishing) return@postDelayed
        arrive(StreamExit.Arrival(label, pcName))
        // As after any stream: on the main display after a stream on an external one, else a scale-up over the stream
        game.startActivity(StreamOutcome.homeIntent(game), StreamOutcome.homeOptions(game).toBundle())
        end.run()
        // Gone with the stream window anyway; closed once the new UI has faded in over it
        view.postDelayed({ runCatching { dialog.dismiss() } }, StreamExit.CLOSE_AFTER_MS)
    }, if (appearance.reducedMotion) StreamExit.REDUCED_HAND_OVER_MS else StreamExit.HAND_OVER_MS)
}
