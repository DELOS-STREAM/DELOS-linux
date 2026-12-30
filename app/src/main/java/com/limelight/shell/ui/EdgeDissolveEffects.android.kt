package com.limelight.shell.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BlendMode
import android.graphics.LinearGradient
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalContext

/** [EdgeDissolve] on Android: the shader from Android 13 (RuntimeShader), the stacked blurs on Android 12, nothing before (no RenderEffect). */
internal val dissolveBackend: DissolveBackend = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> DissolveBackend.SHADER
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> DissolveBackend.BANDS
    else -> DissolveBackend.NONE
}

/** The two passes of [EdgeDissolve.SHADER] (across the strip, then along it), or null below Android 13. */
internal fun dissolveShaderEffect(vertical: Boolean, inner: Float, outer: Float, sigma: Float): androidx.compose.ui.graphics.RenderEffect? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else DissolveShader.effect(vertical, inner, outer, sigma)

/** One of Android 12's stacked layers: a blur of [sigma] cut by a gradient from [rampFrom] (clear) to [rampTo] (whole), or null below 12. */
internal fun dissolveBandEffect(vertical: Boolean, rampFrom: Float, rampTo: Float, sigma: Float): androidx.compose.ui.graphics.RenderEffect? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null else DissolveBands.effect(vertical, rampFrom, rampTo, sigma)

/** Why this device draws the plain fade now ("off: TV", "off: Battery Saver", for the cost line), or null. */
internal fun CompositionLocalConsumerModifierNode.dissolveDeviceBlock(): String? {
    val context = currentValueOf(LocalContext)
    return when {
        DissolveDevice.tv(context) -> "off: TV" // l10n-ignore: debug cost line
        DissolveDevice.powerSave(context) -> "off: Battery Saver" // l10n-ignore: debug cost line
        else -> null
    }
}

/**
 * Everything that names [RuntimeShader] (Android 13+), in a class of its own loaded only behind the version check: a reference to the
 * class elsewhere ends the app on Android 10 to 12 (issue #160). One shader for every strip: a RenderEffect keeps the uniforms it was
 * made with.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object DissolveShader {
    private val shader by lazy { RuntimeShader(EdgeDissolve.SHADER) }

    fun effect(vertical: Boolean, inner: Float, outer: Float, sigma: Float): androidx.compose.ui.graphics.RenderEffect {
        val s = shader
        s.setFloatUniform("axis", if (vertical) 1f else 0f)
        s.setFloatUniform("inner", inner)
        s.setFloatUniform("outer", outer)
        s.setFloatUniform("sigma", sigma)
        s.setFloatUniform("dir", 1f, 0f)
        val across = RenderEffect.createRuntimeShaderEffect(s, "content")
        s.setFloatUniform("dir", 0f, 1f)
        val down = RenderEffect.createRuntimeShaderEffect(s, "content")
        return RenderEffect.createChainEffect(down, across).asComposeRenderEffect()
    }
}

/** Android 12's layer: RenderEffect's blur takes a radius, which Skia turns into σ = 0.57735 · r + 0.5. */
@RequiresApi(Build.VERSION_CODES.S)
private object DissolveBands {
    fun effect(vertical: Boolean, rampFrom: Float, rampTo: Float, sigma: Float): androidx.compose.ui.graphics.RenderEffect {
        val radius = ((sigma - .5f) / .57735f).coerceAtLeast(.5f)
        val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL)
        val ramp = if (vertical) LinearGradient(0f, rampFrom, 0f, rampTo, android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK, Shader.TileMode.CLAMP)
        else LinearGradient(rampFrom, 0f, rampTo, 0f, android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK, Shader.TileMode.CLAMP)
        return RenderEffect.createBlendModeEffect(blur, RenderEffect.createShaderEffect(ramp), BlendMode.DST_IN).asComposeRenderEffect()
    }
}

/** The device checks, read while drawing: a TV (the leanback feature, read once) and Battery Saver (kept current by its broadcast). */
private object DissolveDevice {
    private var tv: Boolean? = null
    private var saver: androidx.compose.runtime.MutableState<Boolean>? = null

    fun tv(context: Context): Boolean = tv ?: isTvDevice(context).also { tv = it }

    fun powerSave(context: Context): Boolean {
        val state = saver ?: run {
            val app = context.applicationContext
            val power = app.getSystemService(PowerManager::class.java)
            val state = mutableStateOf(power?.isPowerSaveMode == true)
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    state.value = power?.isPowerSaveMode == true
                }
            }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
            saver = state
            state
        }
        return state.value
    }
}

/** Whether Battery Saver is on: what only decorates stands still then ([LocalFocusWaves]). Snapshot state: whoever reads it follows. */
internal fun batterySaver(context: Context): Boolean = DissolveDevice.powerSave(context)

/**
 * Whether live backdrop blur may run now (the first-use hint's glass, [liquidGlass]): Android 12 or later (RenderEffect), not a TV and not
 * in Battery Saver; elsewhere the glass is its opaque plate.
 */
internal fun liveBlurAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !DissolveDevice.tv(context) && !DissolveDevice.powerSave(context)
