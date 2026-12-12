package com.limelight.binding.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Reports [SurroundAuto.current] now and after every output or spatial audio change, until [close]. */
class AutoAudioWatch(context: Context, private val onChange: (AudioReading) -> Unit) : AutoCloseable {
    private val context = context.applicationContext
    private val am = context.getSystemService(AudioManager::class.java)
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = update()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = update()
    }
    private val spatial: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) object : Spatializer.OnSpatializerStateChangedListener {
        override fun onSpatializerEnabledChanged(spat: Spatializer, enabled: Boolean) = update()
        override fun onSpatializerAvailableChanged(spat: Spatializer, available: Boolean) = update()
    } else null
    // AudioManager.getSpatializer() returns a new Spatializer each call, and a listener can only be removed from the instance
    // it was added to: keep that one.
    private val spatializer: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) am.spatializer else null

    init {
        update()
        am.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            (spatializer as Spatializer).addOnSpatializerStateChangedListener(this.context.mainExecutor, spatial as Spatializer.OnSpatializerStateChangedListener)
    }

    fun update() = onChange(SurroundAuto.current(context))

    override fun close() {
        am.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            (spatializer as Spatializer).removeOnSpatializerStateChangedListener(spatial as Spatializer.OnSpatializerStateChangedListener)
    }
}
